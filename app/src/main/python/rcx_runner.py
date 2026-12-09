# -*- coding: utf-8 -*-
"""
rcx_runner.py — Headless bridge between the Android app (Kotlin/Chaquopy)
and the original RCX GG BOT V2 engine (main.py + br_engine.py).

The engine files are shipped UNMODIFIED. This module:
  * points every module-level state-file path of main / br_engine /
    guest_generator at the app-private state dir passed from Kotlin
    (runtime attribute patching — the engine files themselves are untouched),
  * replaces the interactive terminal wizard with direct calls into the same
    helper functions the wizard / main() use,
  * runs the engine's asyncio loop in a dedicated thread,
  * exposes stats / logs in the same JSON shape as main.py's /api/stats.

All public functions return JSON strings and never raise into Kotlin.
"""

import asyncio
import json
import os
import re
import sys
import threading
import time
import traceback
from datetime import datetime

# --------------------------------------------------------------------------
# Runner state
# --------------------------------------------------------------------------

_LOCK = threading.Lock()
_STATE = {
    "main": None,          # imported main module
    "br": None,            # imported br_engine module
    "state_dir": None,
    "thread": None,
    "loop": None,
    "main_task": None,
    "running": False,
    "started_at": 0.0,
    "mode": None,
    "region": None,
    "clan_id": None,
    "bot_name": "",
    "last_error": "",
    "explicit_stop": False,   # v3: set by stop_engine(); read by the pool shutdown hook
}
_LOCAL_LOGS = []           # runner-level log lines (validation, start/stop)


def _rlog(msg, level="info"):
    try:
        _LOCAL_LOGS.append({
            "t": time.time(),
            "time": datetime.now().strftime("%H:%M:%S"),
            "message": str(msg),
            "level": level,
        })
        del _LOCAL_LOGS[:-300]
    except Exception:
        pass


def _ok(**kw):
    d = {"ok": True}
    d.update(kw)
    return json.dumps(d, default=str, ensure_ascii=False)


def _err(msg, **kw):
    d = {"ok": False, "error": str(msg)}
    d.update(kw)
    return json.dumps(d, default=str, ensure_ascii=False)


# --------------------------------------------------------------------------
# State-dir preparation / module path patching
# --------------------------------------------------------------------------

_STATE_FILES = (
    "accounts.json", "token_cache.json", "devices.json",
    "clan_history.json", "clan_state.json", "glory.json",
    "users.json", "coupons.json", "notices.json",
)


def _patch(mod, name, value):
    try:
        setattr(mod, name, value)
    except Exception:
        pass


def _prepare(state_dir):
    """Import the engine modules (once) and redirect all of their
    CURRENT_DIR-based state paths into `state_dir`. Returns (main, br)."""
    with _LOCK:
        if _STATE["main"] is not None and _STATE["state_dir"] == str(state_dir):
            return _STATE["main"], _STATE["br"]

        state_dir = str(state_dir)
        os.makedirs(state_dir, exist_ok=True)
        for sub in ("teams", "templates", "assets"):
            os.makedirs(os.path.join(state_dir, sub), exist_ok=True)
        # br_engine keeps one bare relative filename (CLAN_STATE_FILE =
        # "clan_state.json"); chdir makes every relative path land here too.
        os.chdir(state_dir)

        # Make sure the folder containing this file (the bundled .py sources)
        # is importable even if the host did not add it to sys.path.
        here = os.path.dirname(os.path.abspath(__file__))
        if here not in sys.path:
            sys.path.insert(0, here)

        import main as M
        import br_engine as BR

        def j(name):
            return os.path.join(state_dir, name)

        for mod in (M, BR):
            _patch(mod, "CURRENT_DIR", state_dir)
            _patch(mod, "ACCOUNTS_FILE", j("accounts.json"))
            _patch(mod, "TOKEN_CACHE_FILE", j("token_cache.json"))
            _patch(mod, "DEVICES_FILE", j("devices.json"))
            _patch(mod, "GLORY_FILE", j("glory.json"))
            _patch(mod, "TEAMS_DIR", j("teams"))
        _patch(M, "CLAN_HISTORY_FILE", j("clan_history.json"))
        _patch(M, "USERS_FILE", j("users.json"))
        _patch(M, "COUPONS_FILE", j("coupons.json"))
        _patch(M, "NOTICES_FILE", j("notices.json"))
        _patch(M, "TEMPLATES_DIR", j("templates"))
        _patch(M, "ASSETS_DIR", j("assets"))
        _patch(BR, "CLAN_STATE_FILE", j("clan_state.json"))

        try:
            import guest_generator as GG
            _patch(GG, "CURRENT_DIR", state_dir)
            _patch(GG, "ACCOUNTS_FILE", j("accounts.json"))
            _patch(GG, "DEVICES_FILE", j("devices.json"))
            try:
                _patch(GG.Config, "ACCOUNTS_FILE", j("accounts.json"))
            except Exception:
                pass
            _STATE["gg"] = GG
        except Exception:
            pass  # guest_generator is only needed by the create-team API path

        _STATE["main"] = M
        _STATE["br"] = BR
        _STATE["state_dir"] = state_dir
        return M, BR


def configure(state_dir):
    """Called by Kotlin right after Python starts. Imports the engine and
    redirects its state files. Does NOT start any bot."""
    try:
        _prepare(state_dir)
        _rlog("Engine modules loaded; state dir ready.")
        return _ok(state_dir=str(state_dir))
    except Exception as e:
        _STATE["last_error"] = traceback.format_exc()
        return _err(f"Engine failed to load: {e}")


# --------------------------------------------------------------------------
# Engine lifecycle
# --------------------------------------------------------------------------

def _parse_mode(count_or_mode):
    """Returns (kind, count) where kind is 'create', 'load' or 'pool'."""
    s = str(count_or_mode).strip().lower()
    if s in ("pool", "guilds", "wizard"):
        return "pool", 0
    if s in ("load", "existing", "saved", "skip", "3"):
        return "load", 0
    if s in ("8", "create8", "create_8", "2squads", "2"):
        return "create", 8
    if s in ("4", "create4", "create_4", "1squad", "1", ""):
        return "create", 4
    try:
        n = int(float(s))
        if n in (4, 8):
            return "create", n
    except Exception:
        pass
    return None, 0


def _validate(region, clan_id):
    region = str(region or "BD").strip().upper()
    if region not in ("BD", "IND"):
        return None, None, f"Unsupported region '{region}' (v1 supports BD / IND only)"
    clan_id = str(clan_id or "").strip()
    if clan_id in ("0",):
        clan_id = ""
    if clan_id and not clan_id.isdigit():
        return None, None, "Guild ID must contain numbers only (or be empty to skip)"
    return region, clan_id, None


# --------------------------------------------------------------------------
# Bot name (nickname prefix) — Salman's "set the bot name before creating"
#
# Traced naming points (engine files are NOT edited):
#   * Both app creation flows — Start create-4/8 and generate_accounts_only —
#     call main._mini_register_one() (main.py), which takes the nickname from
#     main._mini_make_name(): hardcoded  "RCX_" + 6 random digits, no
#     parameter. _mini_make_name is a module-level function, so the runner
#     patches it at runtime (same style as the state-path patching above):
#     the wrapper keeps the engine's own random suffix and swaps only the
#     leading tag. Squad rotation (_create_replacement_accounts_async) goes
#     through _mini_register_one too, so rotated-in bots keep the name.
#   * Empty name -> the original function is restored untouched (default).
# --------------------------------------------------------------------------

_NAME_STATE = {"prefix": None, "orig_make_name": None, "orig_gen_name": None}
_BOT_NAME_MAX = 10
_BOT_NAME_RE = re.compile(r"^[A-Za-z0-9_]+$")


def _sanitize_bot_name(bot_name):
    """Returns (prefix, error). prefix None = use the engine default.
    Rules: trimmed of surrounding spaces/underscores, <= 10 chars,
    letters/digits/underscore only."""
    s = str(bot_name or "").strip().strip("_").strip()
    if not s:
        return None, None
    if len(s) > _BOT_NAME_MAX:
        return None, (f"Bot name is too long ({len(s)} chars) — "
                      f"max {_BOT_NAME_MAX} characters")
    if not _BOT_NAME_RE.match(s):
        return None, ("Bot name may only contain letters, numbers and "
                      "underscore (no spaces or symbols)")
    return s, None


def _apply_bot_name(M, prefix):
    """Patch (or restore) main._mini_make_name for the given prefix.
    prefix None restores the engine's original default behaviour."""
    orig = _NAME_STATE["orig_make_name"]
    if orig is None:
        orig = getattr(M, "_mini_make_name", None)
        if orig is None:
            return  # engine has no patchable name maker — leave as-is
        _NAME_STATE["orig_make_name"] = orig
    _NAME_STATE["prefix"] = prefix
    if not prefix:
        M._mini_make_name = orig
    else:
        def _named_make_name(_orig=orig, _pfx=prefix):
            base = str(_orig())
            # Default shape is "RCX_" + 6 random digits: keep the engine's
            # own random suffix for this call, swap only the leading tag.
            suffix = base.rsplit("_", 1)[-1] if "_" in base else base[-6:]
            return f"{_pfx}_{suffix}"

        M._mini_make_name = _named_make_name

    # Bonus coverage: the New-squad button (create_team ->
    # main.create_four_accounts -> AccountGenerator.generate_batch(
    # prefix="rcx") -> create_one -> guest_generator.generate_random_name)
    # hardcodes its prefix inside main.py, but generate_random_name itself
    # is a module-level function — wrap it so a set bot name wins there too.
    GG = _STATE.get("gg")
    if GG is not None:
        gorig = _NAME_STATE["orig_gen_name"]
        if gorig is None:
            gorig = getattr(GG, "generate_random_name", None)
            if gorig is not None:
                _NAME_STATE["orig_gen_name"] = gorig
        if gorig is not None:
            if prefix:
                def _named_gen_name(_prefix=None, _orig=gorig, _pfx=prefix):
                    return _orig(_pfx)

                GG.generate_random_name = _named_gen_name
            else:
                GG.generate_random_name = gorig


async def _launch_accounts(M, BR, launch_list):
    """The launch half of main.main(): register meta + BotState rows and
    start one br_engine.account_loop_guest task per account, grouped into
    squads of 4. launch_list items are the same 7-tuples main() builds:
    (uid, password, region, fallback_clan, account_id, nickname, target_clan)"""
    for idx, (uid, password, region, fallback_clan, acc_id, nick, target_clan) in enumerate(launch_list):
        gid = f"squad_{(idx // 4) + 1}"
        M._register_worker_meta(uid, password, region, target_clan, gid)
        M.bot_state.register_account(
            uid=acc_id, nickname=nick, region=region,
            level=2, exp=48, likes=0, auth_uid=uid,
            group_id=gid, clan_id=target_clan or "",
        )
        M.bot_state.update_status(acc_id, "CONNECTING", 0)
        task = asyncio.create_task(BR.account_loop_guest(
            uid, password, region_override=region,
            clan_override=fallback_clan, group_id=gid,
        ))
        M.bot_state.account_workers[uid] = task
        await asyncio.sleep(0.35)


async def _create_via_wizard_helpers(M, BR, total, region, clan_id):
    """Replicates _mini_terminal_wizard()'s post-question sequence using its
    own helpers: _mini_check_version -> _mini_register_one xN ->
    _mini_join_sync per account -> _mini_save_json_only -> launch (main())."""
    bs = M.bot_state
    bs.creating = True
    bs.create_meta = {
        "active": True, "step": 1, "done": 0, "total": total,
        "region": region, "clan_id": clan_id or "",
        "started_at": time.time(),
        "stage_text": f"Checking live game version for {region}...",
    }
    try:
        vc = await asyncio.to_thread(M._mini_check_version, region)
        bs.create_meta["step"] = 2
        bs.create_meta["stage_text"] = f"Creating {total} verified {region} accounts..."
        bs.log(f"[RCX APP] Version locked for {region}; creating {total} accounts", "info")

        accounts = []
        fails = 0
        rl_rounds = 0
        cooldown_until = 0.0
        # Same stop conditions as the wizard worker: 20 consecutive failures
        # or >4 rate-limit rounds. (The wizard runs this in 1 thread despite
        # its banner saying 3 — replicated as-is, see BUILD_NOTES.)
        while len(accounts) < total:
            wait = cooldown_until - time.time()
            if wait > 0:
                await asyncio.sleep(min(wait, 1.0))
                continue
            res = await asyncio.to_thread(M._mini_register_one, region, vc)
            if isinstance(res, dict):
                fails = 0
                rl_rounds = 0
                accounts.append(res)
                bs.create_meta["done"] = len(accounts)
                bs.create_meta["stage_text"] = (
                    f"Created {len(accounts)}/{total} · "
                    f"BIO:{'OK' if res.get('bio_ok') else 'NO'} "
                    f"Banner:{'OK' if res.get('banner_ok') else 'NO'} "
                    f"Homer:{'OK' if res.get('homer_ok') else 'NO'}"
                )
                bs.log(f"[RCX APP] Account {len(accounts)}/{total} created: "
                       f"{res.get('name')} (UID {res.get('uid')})", "success")
            elif res == "RATE_LIMIT":
                now = time.time()
                if now >= cooldown_until:
                    rl_rounds += 1
                    if rl_rounds > 4:
                        bs.log("[RCX APP] Rate-limit limit reached; stopping creation", "error")
                        break
                    cooldown_until = now + min(15 * rl_rounds, 45)
                await asyncio.sleep(1.0)
            else:
                fails += 1
                if fails >= 20:
                    bs.log("[RCX APP] Too many creation failures; stopping", "error")
                    break
                await asyncio.sleep(0.3)

        if not accounts:
            bs.log("[RCX APP] Account creation failed — no verified accounts", "error")
            return

        failed_join_uids = set()
        if clan_id:
            bs.create_meta["step"] = 3
            bs.create_meta["stage_text"] = f"Joining guild {clan_id}..."
            for a in accounts:
                success, _nick = await asyncio.to_thread(
                    M._mini_join_sync, a["uid"], a["password"], clan_id, region)
                if not success:
                    failed_join_uids.add(str(a["uid"]))
                a["clan_id"] = str(clan_id)

        M._mini_save_json_only(accounts)
        bs.log(f"[RCX APP] Saved {len(accounts)} account(s); launching squads", "success")

        launch_list = [
            (a["uid"], a["password"], a.get("region", "BD"),
             a.get("clan_id") if str(a["uid"]) in failed_join_uids else None,
             str(a.get("account_id") or a["uid"]),
             str(a.get("name") or f"rcx_{str(a['uid'])[-4:]}"),
             a.get("clan_id"))
            for a in accounts
        ]
        await _launch_accounts(M, BR, launch_list)
    finally:
        bs.creating = False
        bs.create_meta["active"] = False


async def _engine_main(kind, count, region, clan_id):
    M, BR = _STATE["main"], _STATE["br"]
    _STATE["main_task"] = asyncio.current_task()
    supervisor = asyncio.create_task(M._squad_supervisor_loop())
    try:
        if kind == "pool":
            # v3 wizard mode: no legacy launch — the pool orchestrator
            # (rcx_pool) restores any mid-flight guilds and its monitor
            # drives acceptance polling / reconciliation from here.
            try:
                import rcx_pool
                await rcx_pool.recover_on_engine_start()
            except Exception:
                _STATE["last_error"] = traceback.format_exc()
                _rlog("Pool recovery failed", "error")
        elif kind == "load":
            started = await M._load_and_start_existing_bots()
            M.bot_state.log(f"[RCX APP] Loaded {started} saved bot(s)", "info")
            if started == 0:
                M.bot_state.log("[RCX APP] No saved accounts found — create a squad first", "warning")
        else:
            await _create_via_wizard_helpers(M, BR, count, region, clan_id or None)
        while True:
            await asyncio.sleep(1)
    except asyncio.CancelledError:
        pass
    finally:
        supervisor.cancel()
        _mon = None
        try:
            import rcx_pool
            _mon = rcx_pool.stop_monitor()
        except Exception:
            pass
        for t in list(M.bot_state.account_workers.values()):
            try:
                t.cancel()
            except Exception:
                pass
        await asyncio.gather(supervisor, *list(M.bot_state.account_workers.values()),
                             *([_mon] if _mon is not None else []),
                             return_exceptions=True)


def _engine_thread(kind, count, region, clan_id):
    loop = asyncio.new_event_loop()
    asyncio.set_event_loop(loop)
    _STATE["loop"] = loop
    try:
        loop.run_until_complete(_engine_main(kind, count, region, clan_id))
    except Exception:
        _STATE["last_error"] = traceback.format_exc()
        _rlog("Engine thread crashed", "error")
    finally:
        # v3: an explicit user stop retires pool guilds (bots freed,
        # guilds marked stopped); a crash leaves pool_state untouched
        # so recovery can relaunch farming guilds on the next start.
        if _STATE.get("explicit_stop"):
            try:
                import rcx_pool
                rcx_pool.mark_all_stopped_on_shutdown()
            except Exception:
                pass
        _STATE["running"] = False
        _STATE["loop"] = None
        _STATE["main_task"] = None
        try:
            loop.close()
        except Exception:
            pass
        _rlog("Engine stopped.")


def start_engine(count_or_mode, region, clan_id, state_dir, bot_name=""):
    """Start the bot engine. count_or_mode: 4 / 8 / 'load' (also accepts the
    wizard's 1 / 2 / 3). bot_name: optional nickname prefix for accounts
    created by this run (empty = engine default "RCX_…"). Returns
    immediately; creation runs in background."""
    try:
        region, clan_id, verr = _validate(region, clan_id)
        if verr:
            return _err(verr)
        name_prefix, nerr = _sanitize_bot_name(bot_name)
        if nerr:
            return _err(nerr)
        kind, count = _parse_mode(count_or_mode)
        if kind is None:
            return _err(f"Unknown mode '{count_or_mode}' (use 4, 8 or 'load')")
        if _STATE["running"]:
            return _err("Engine is already running — stop it first")
        M, _BR = _prepare(state_dir)
        _apply_bot_name(M, name_prefix)
        _STATE["running"] = True
        _STATE["explicit_stop"] = False
        _STATE["started_at"] = time.time()
        _STATE["mode"] = count_or_mode
        _STATE["region"] = region
        _STATE["clan_id"] = clan_id
        _STATE["bot_name"] = name_prefix or ""
        _STATE["last_error"] = ""
        t = threading.Thread(
            target=_engine_thread, args=(kind, count, region, clan_id),
            name="rcx-engine", daemon=True)
        _STATE["thread"] = t
        t.start()
        _rlog(f"Engine starting: mode={count_or_mode} region={region} "
              f"guild={clan_id or 'skip'} "
              f"bot_name={name_prefix or 'default'}")
        return _ok(mode=count_or_mode, region=region, clan_id=clan_id,
                   bot_name=name_prefix or "")
    except Exception as e:
        _STATE["running"] = False
        _STATE["last_error"] = traceback.format_exc()
        return _err(f"Failed to start engine: {e}")


def stop_engine():
    """Mirror of the terminal's Ctrl+C shutdown."""
    try:
        _STATE["explicit_stop"] = True
        loop = _STATE.get("loop")
        task = _STATE.get("main_task")
        if loop is None or task is None or not _STATE["running"]:
            _STATE["running"] = False
            return _ok(message="Engine was not running")
        loop.call_soon_threadsafe(task.cancel)
        _rlog("Stop requested; shutting down all bots...")
        return _ok(message="Stopping engine")
    except Exception as e:
        return _err(f"Failed to stop engine: {e}")


def is_running():
    return _ok(running=bool(_STATE["running"]))


def ping():
    """Health-check probe for the app: engine modules imported + run state.
    Never raises; used by the Home health check card."""
    try:
        return _ok(loaded=_STATE.get("main") is not None,
                   running=bool(_STATE["running"]))
    except Exception as e:
        return _err(str(e))


# --------------------------------------------------------------------------
# Stats / logs (same shape as main.py /api/stats)
# --------------------------------------------------------------------------

def _stats_dict():
    base = {
        "running": bool(_STATE["running"]),
        "engine_error": _STATE["last_error"][-2000:] if _STATE["last_error"] else "",
        "accounts": [], "logs": list(_LOCAL_LOGS[-150:]),
        "total_accounts": 0, "total_online": 0, "total_matches": 0,
        "total_matches_started": 0, "total_active_matches": 0,
        "total_gained_exp": 0, "total_glory": 0, "uptime": 0,
        "exp_per_hour": 0, "matches_per_hour": 0,
        "creating": False,
        "create_meta": {"active": False, "step": 0, "done": 0, "total": 4,
                        "region": _STATE["region"] or "BD",
                        "clan_id": _STATE["clan_id"] or "",
                        "started_at": 0.0, "stage_text": "Idle"},
        "create_progress": [], "team_size": 0,
        "max_concurrent_matches": 0, "clans": {},
        "pool": {"total": 0, "free": 0, "assigned": 0,
                 "farming": 0, "banned": 0, "gone": 0},
        "guilds": [],
    }
    M = _STATE.get("main")
    if M is None:
        return base
    bs = M.bot_state
    accs = list(bs.accounts.values())
    online = sum(
        1 for a in accs
        if not a.get("is_paused")
        and any(k in str(a.get("status", "")).upper()
                for k in ("ONLINE", "IN_MATCH", "SEARCHING", "IN_TEAM", "JOINING", "CONNECTING"))
    )
    active_matches = sum(int(a.get("active_matches", 0) or 0) for a in accs)
    uptime = max(1, int(time.time() - bs.start_time))
    uptime_h = max(0.016, uptime / 3600.0)

    clan_summaries = {}
    try:
        clan_hist = M._load_clan_history()
        teams_raw = M.load_all_team_files()
        for cid in {str(t.get("clan_id") or "") for t in teams_raw if t.get("clan_id")}:
            ch = clan_hist.get(cid, {})
            latest = dict(M._clan_info_cache.get(cid, {}).get("data") or ch.get("last_info") or {})
            if not latest:
                latest = {
                    "clan_id": cid, "clan_name": f"Guild {cid}", "level": 1,
                    "member_count": 0, "capacity": 55, "captain_uid": 0,
                    "slogan": "", "total_glory": 0, "weekly_glory": 0,
                    "initial_total_glory": 0, "initial_weekly_glory": 0,
                    "total_gained": 0, "weekly_gained": 0, "history": [],
                }
            else:
                init_t = int(ch.get("initial_total_glory", latest.get("total_glory", 0)) or 0)
                init_w = int(ch.get("initial_weekly_glory", latest.get("weekly_glory", 0)) or 0)
                cur_t = int(latest.get("total_glory", 0) or 0)
                cur_w = int(latest.get("weekly_glory", 0) or 0)
                latest["initial_total_glory"] = init_t
                latest["initial_weekly_glory"] = init_w
                latest["total_gained"] = max(0, cur_t - init_t)
                latest["weekly_gained"] = max(0, cur_w - init_w)
                latest["history"] = ch.get("history", [])[-40:]
            clan_summaries[cid] = latest
    except Exception:
        pass

    try:
        glory = M._load_glory()
    except Exception:
        glory = 0
    try:
        max_conc = _STATE["br"].MAX_CONCURRENT_MATCHES
    except Exception:
        max_conc = 0

    logs = list(bs.logs[-150:])
    if _LOCAL_LOGS:
        logs = sorted(logs + list(_LOCAL_LOGS), key=lambda x: x.get("t", 0))[-150:]

    base.update({
        "accounts": accs,
        "logs": logs,
        "total_accounts": len(accs),
        "total_online": online,
        "total_matches": bs.total_matches,
        "total_matches_started": bs.matches_started,
        "total_active_matches": active_matches,
        "total_gained_exp": bs.total_exp_gained,
        "total_glory": glory,
        "uptime": uptime,
        "exp_per_hour": int(bs.total_exp_gained / uptime_h),
        "matches_per_hour": int(bs.matches_started / uptime_h),
        "creating": bs.creating,
        "create_meta": bs.create_meta,
        "create_progress": bs.create_progress[-30:],
        "team_size": sum(len(ts.get("peers", [])) for ts in M._team_states.values())
        if hasattr(M, "_team_states") else 0,
        "max_concurrent_matches": max_conc,
        "clans": clan_summaries,
    })
    # v3: pool + guild cards for the wizard (Home) and Glory tab. Lazy
    # import — rcx_pool imports this module, so a top-level import here
    # would be circular. Any failure leaves the v2 payload untouched.
    try:
        import rcx_pool
        snap = rcx_pool.pool_snapshot()
        base["pool"] = snap["pool"]
        base["guilds"] = snap["guilds"]
    except Exception:
        base["pool"] = {"total": 0, "free": 0, "assigned": 0,
                        "farming": 0, "banned": 0, "gone": 0}
        base["guilds"] = []
    return base


def get_stats_json():
    try:
        return json.dumps(_stats_dict(), default=str, ensure_ascii=False)
    except Exception as e:
        return _err(f"stats failed: {e}", running=bool(_STATE["running"]))


def get_logs_json():
    try:
        M = _STATE.get("main")
        logs = list(M.bot_state.logs[-150:]) if M is not None else []
        if _LOCAL_LOGS:
            logs = sorted(logs + list(_LOCAL_LOGS), key=lambda x: x.get("t", 0))[-150:]
        creating = bool(M.bot_state.creating) if M is not None else False
        progress = list(M.bot_state.create_progress[-50:]) if M is not None else []
        return json.dumps({"ok": True, "logs": logs, "creating": creating,
                           "create_progress": progress},
                          default=str, ensure_ascii=False)
    except Exception as e:
        return _err(f"logs failed: {e}")


def clear_logs():
    try:
        M = _STATE.get("main")
        if M is not None:
            M.bot_state.logs = []
        _LOCAL_LOGS.clear()
        return _ok()
    except Exception as e:
        return _err(str(e))


# --------------------------------------------------------------------------
# Account actions (dispatched onto the engine loop when it is running)
# --------------------------------------------------------------------------

def _run_on_loop(coro_fn, timeout=20):
    loop = _STATE.get("loop")
    if loop is None or not _STATE["running"]:
        return None, "Engine is not running"
    fut = asyncio.run_coroutine_threadsafe(coro_fn(), loop)
    try:
        return fut.result(timeout=timeout), None
    except Exception as e:
        return None, str(e)


async def _act_pause(uid, paused):
    M = _STATE["main"]
    state = M.bot_state.toggle_pause(uid, paused)
    return {"is_paused": state}


async def _act_pause_all():
    M = _STATE["main"]
    bs = M.bot_state
    accs = list(bs.accounts.keys())
    all_paused = all(bs.is_paused(u) for u in accs) if accs else False
    new_state = not all_paused
    for u in accs:
        bs.toggle_pause(u, new_state)
    return {"all_paused": new_state, "count": len(accs)}


async def _act_set_all_paused(paused):
    M = _STATE["main"]
    bs = M.bot_state
    accs = list(bs.accounts.keys())
    for u in accs:
        bs.toggle_pause(u, bool(paused))
    return {"all_paused": bool(paused), "count": len(accs)}


def set_all_paused(paused):
    """Explicit pause/resume of EVERY bot (no toggle semantics).
    Used by the app's battery guard and break mode, which must be able to
    command a known state. Requires the engine loop to be running."""
    try:
        if _STATE.get("main") is None:
            return _err("Engine not loaded yet")
        if not _STATE["running"]:
            return _err("Engine is not running")
        res, err = _run_on_loop(lambda: _act_set_all_paused(bool(paused)))
        return _err(err) if err else _ok(**res)
    except Exception as e:
        return _err(str(e))


async def _act_delete(uid):
    M, BR = _STATE["main"], _STATE["br"]
    bs = M.bot_state
    auth_uid = str(bs.game_to_auth_id.get(uid) or "")
    for k in {uid, auth_uid, bs.auth_to_game_id.get(uid), bs.game_to_auth_id.get(uid)}:
        if not k:
            continue
        if k in bs.account_workers:
            bs.account_workers[k].cancel()
            bs.account_workers.pop(k, None)
        bs.accounts.pop(k, None)
        for mod in (M, BR):
            try:
                mod.cache_invalidate(k)
            except Exception:
                pass
    # Persist removal so "load existing" does not resurrect the bot.
    try:
        M._remove_accounts_from_json({uid, auth_uid} - {""})
    except Exception:
        pass
    return {"deleted": uid}


async def _act_refresh(uid):
    M, BR = _STATE["main"], _STATE["br"]
    asyncio.create_task(BR.refresh_account_profile(M.bot_state._resolve_uid(uid)))
    return {"refreshing": uid}


async def _act_restart(uid):
    """Same lookup chain as main.api_account_restart, except the saved-account
    lookup uses br_engine.load_accounts() — main.py's own handler calls a
    bare load_accounts() that does not exist in main.py (latent bug noted in
    STUDY.md §3); br_engine.load_accounts is the real function."""
    M, BR = _STATE["main"], _STATE["br"]
    bs = M.bot_state
    resolved_key = bs._resolve_uid(uid)
    alt_auth = bs.game_to_auth_id.get(resolved_key) or uid
    for k in {uid, resolved_key, alt_auth}:
        if k in bs.account_workers:
            try:
                bs.account_workers[k].cancel()
            except Exception:
                pass
            bs.account_workers.pop(k, None)

    pwd, reg, clan, gid, launch_uid = "", None, None, "default", alt_auth
    try:
        saved = BR.load_accounts()
    except Exception:
        saved = []
    for a in saved or []:
        if str(a.get("uid")) in (uid, alt_auth) or str(a.get("account_id")) in (uid, resolved_key):
            pwd = str(a.get("password", ""))
            launch_uid = str(a.get("uid") or launch_uid)
            reg = a.get("region") or reg
            clan = a.get("clan_id") or clan
            break
    if not pwd:
        for t in M.load_all_team_files():
            for a in t.get("accounts", []):
                if str(a.get("uid")) in (uid, alt_auth) or str(a.get("account_id")) in (uid, resolved_key):
                    pwd = str(a.get("password", ""))
                    reg = t.get("region")
                    clan = t.get("clan_id")
                    gid = str(t.get("group_id") or t.get("clan_id") or "default")
                    launch_uid = str(a.get("uid") or launch_uid)
                    break
            if pwd:
                break
    if not pwd:
        meta = getattr(M, "_WORKER_META", {}).get(launch_uid) or {}
        if meta.get("password"):
            pwd = str(meta["password"])
            reg = reg or meta.get("region")
            clan = clan if clan is not None else meta.get("clan_id")
            gid = str(meta.get("group_id") or gid)
    if not pwd:
        cred = bs.account_credentials.get(uid) or bs.account_credentials.get(resolved_key) or {}
        pwd = str(cred.get("auth_password") or cred.get("password") or "")
        launch_uid = str(cred.get("auth_uid") or cred.get("uid") or launch_uid)
        reg = reg or cred.get("region")

    if not pwd:
        return {"restarted": False, "error": "Saved password not found for this account"}
    M._register_worker_meta(launch_uid, pwd, reg or "BD", clan, gid)
    task = asyncio.create_task(BR.account_loop_guest(
        launch_uid, pwd, region_override=reg, clan_override=clan, group_id=gid))
    bs.account_workers[launch_uid] = task
    bs.update_status(resolved_key, "CONNECTING", 0)
    bs.log(f"[RCX APP] Restarted bot worker for UID {launch_uid}", "info")
    return {"restarted": True, "uid": launch_uid}


def account_action(action, uid):
    """action: pause | resume | pause_all | restart | delete | refresh"""
    try:
        action = str(action or "").strip().lower()
        uid = str(uid or "").strip()
        M = _STATE.get("main")
        if M is None:
            return _err("Engine not loaded yet — open the app again in a moment")
        if action == "pause_all":
            res, err = _run_on_loop(_act_pause_all)
            return _err(err) if err else _ok(**res)
        if not uid:
            return _err("UID is required")
        if action in ("pause", "resume"):
            # toggle_pause also works with no loop running (pure state change)
            if _STATE["running"]:
                res, err = _run_on_loop(lambda: _act_pause(uid, action == "pause"))
                return _err(err) if err else _ok(**res)
            state = M.bot_state.toggle_pause(uid, action == "pause")
            return _ok(is_paused=state)
        if action == "delete":
            if _STATE["running"]:
                res, err = _run_on_loop(lambda: _act_delete(uid))
                return _err(err) if err else _ok(**res)
            # Engine stopped: just drop state + saved record.
            M.bot_state.accounts.pop(uid, None)
            try:
                M._remove_accounts_from_json({uid})
            except Exception:
                pass
            return _ok(deleted=uid)
        if action == "refresh":
            res, err = _run_on_loop(lambda: _act_refresh(uid))
            return _err(err) if err else _ok(**res)
        if action == "restart":
            res, err = _run_on_loop(lambda: _act_restart(uid))
            if err:
                return _err(err)
            if not res.get("restarted"):
                return _err(res.get("error", "Account not found"))
            return _ok(**res)
        return _err(f"Unknown action '{action}'")
    except Exception as e:
        return _err(str(e))


# --------------------------------------------------------------------------
# Add account / create team / clan info
# --------------------------------------------------------------------------

async def _act_add_account(uid, password, region, clan_id):
    M, BR = _STATE["main"], _STATE["br"]
    gid = f"squad_manual_{int(time.time()) % 100000}"
    M._register_worker_meta(uid, password, region, clan_id or None, gid)
    M.bot_state.register_account(
        uid=uid, nickname=f"rcx_{uid[-4:]}", region=region, level=2, exp=48,
        likes=0, auth_uid=uid, group_id=gid, clan_id=clan_id or "")
    M.bot_state.update_status(uid, "CONNECTING", 0)
    task = asyncio.create_task(BR.account_loop_guest(
        uid, password, region_override=region,
        clan_override=clan_id or None, group_id=gid))
    M.bot_state.account_workers[uid] = task
    return {"added": uid, "group_id": gid}


def add_account(uid, password):
    """Start a worker for an existing guest account (UID + password), the
    /api/account/add equivalent, and persist it to accounts.json."""
    try:
        uid = str(uid or "").strip()
        password = str(password or "").strip()
        if not uid or not password:
            return _err("UID and password are both required")
        if not uid.isdigit():
            return _err("UID must contain numbers only")
        M = _STATE.get("main")
        if M is None:
            return _err("Engine not loaded yet")
        if not _STATE["running"]:
            return _err("Engine is not running — start it first, then add the account")
        # Reuse saved region/clan for this UID when known.
        region, clan_id = "BD", ""
        try:
            for a in M._mini_load_existing_accounts():
                if str(a.get("uid")) == uid:
                    region = str(a.get("region") or "BD").upper()
                    clan_id = str(a.get("clan_id") or "")
                    break
        except Exception:
            pass
        res, err = _run_on_loop(lambda: _act_add_account(uid, password, region, clan_id))
        if err:
            return _err(err)
        try:
            M._mini_save_json_only([{
                "uid": uid, "password": password, "region": region,
                "clan_id": clan_id, "name": f"rcx_{uid[-4:]}",
            }])
        except Exception:
            pass
        return _ok(**res)
    except Exception as e:
        return _err(str(e))


async def _spawn_create_team(region, clan_id, count):
    M = _STATE["main"]
    asyncio.create_task(M.create_four_accounts(
        region, clan_id or "", max(1, min(4, int(count))), "RCX"))
    return {"creating": True, "count": max(1, min(4, int(count)))}


def create_team(region, clan_id, count):
    """New-squad button: the /api/create_team path (main.create_four_accounts,
    AccountGenerator pipeline). NOTE: unlike the web handler, an empty clan_id
    here means *no guild* — the web handler's hardcoded default clan ID is
    deliberately not inherited (see BUILD_NOTES)."""
    try:
        region, clan_id, verr = _validate(region, clan_id)
        if verr:
            return _err(verr)
        try:
            count = int(count)
        except Exception:
            return _err("Count must be a number")
        if _STATE.get("main") is None:
            return _err("Engine not loaded yet")
        if not _STATE["running"]:
            return _err("Engine is not running — start it first, then create the squad")
        res, err = _run_on_loop(lambda: _spawn_create_team(region, clan_id, count))
        return _err(err) if err else _ok(**res)
    except Exception as e:
        return _err(str(e))


def get_clan_json(clan_id, region):
    """Guild info + glory for the Clan/Glory screen: live fetch via
    main.fetch_clan_info_live when the engine loop is up; otherwise the
    cached/history view, so the screen still shows data while stopped."""
    try:
        region, clan_id, verr = _validate(region, clan_id)
        if verr:
            return _err(verr)
        if not clan_id:
            return _err("No Guild ID set — add one on the Home or Settings screen")
        M = _STATE.get("main")
        if M is None:
            return _err("Engine not loaded yet")

        info = None
        if _STATE["running"]:
            async def _fetch():
                return await M.fetch_clan_info_live(clan_id, region=region, force=True)
            info, err = _run_on_loop(_fetch, timeout=25)
            if err:
                info = None
        hist = {}
        try:
            hist = M._load_clan_history().get(clan_id, {})
        except Exception:
            pass
        if not info:
            info = dict(M._clan_info_cache.get(clan_id, {}).get("data")
                        or hist.get("last_info") or {})
        if not info:
            info = {"clan_id": clan_id, "clan_name": f"Guild {clan_id}", "level": 1,
                    "member_count": 0, "capacity": 55, "captain_uid": 0,
                    "slogan": "", "total_glory": 0, "weekly_glory": 0}
        init_t = int(hist.get("initial_total_glory", info.get("total_glory", 0)) or 0)
        init_w = int(hist.get("initial_weekly_glory", info.get("weekly_glory", 0)) or 0)
        info["initial_total_glory"] = init_t
        info["initial_weekly_glory"] = init_w
        info["total_gained"] = max(0, int(info.get("total_glory", 0) or 0) - init_t)
        info["weekly_gained"] = max(0, int(info.get("weekly_glory", 0) or 0) - init_w)
        info["history"] = hist.get("history", [])[-60:]
        try:
            info["total_glory_counter"] = M._load_glory()
        except Exception:
            info["total_glory_counter"] = 0
        return json.dumps({"ok": True, "clan": info}, default=str, ensure_ascii=False)
    except Exception as e:
        return _err(str(e))


# --------------------------------------------------------------------------
# Account-only generator (v2): register fresh guest accounts WITHOUT
# launching bot workers. Reuses the wizard's own registration helpers
# (_mini_check_version -> _mini_register_one xN -> _mini_save_json_only),
# runs on its own thread, and reports progress via get_generate_status_json.
# --------------------------------------------------------------------------

_GEN = {
    "active": False, "done": 0, "total": 0, "region": "BD",
    "stage_text": "Idle", "accounts": [], "error": "",
}
_GEN_LOCK = threading.Lock()


def _gen_set(**kw):
    with _GEN_LOCK:
        _GEN.update(kw)


def _gen_thread(count, region, bot_name_prefix=None):
    M = _STATE["main"]
    try:
        _apply_bot_name(M, bot_name_prefix)
        _gen_set(stage_text=f"Checking live game version for {region}...")
        try:
            vc = M._mini_check_version(region)
        except Exception:
            vc = None  # _mini_register_one falls back to pinned defaults
        _gen_set(stage_text=f"Generating {count} guest account(s) ({region})...")
        accounts = []        # trimmed view for the app UI
        full_accounts = []   # full registration dicts, saved like the wizard does
        fails = 0
        rl_rounds = 0
        cooldown_until = 0.0
        # Same stop conditions as the wizard creation worker.
        while len(accounts) < count:
            wait = cooldown_until - time.time()
            if wait > 0:
                time.sleep(min(wait, 1.0))
                continue
            res = M._mini_register_one(region, vc)
            if isinstance(res, dict):
                fails = 0
                rl_rounds = 0
                full_accounts.append(res)
                accounts.append({
                    "uid": str(res.get("uid", "")),
                    "password": str(res.get("password", "")),
                    "name": str(res.get("name") or ""),
                    "region": str(res.get("region") or region),
                })
                _gen_set(done=len(accounts),
                         stage_text=f"Generated {len(accounts)}/{count}")
                _rlog(f"[GENERATOR] Account {len(accounts)}/{count} generated: "
                      f"UID {res.get('uid')}", "success")
            elif res == "RATE_LIMIT":
                now = time.time()
                if now >= cooldown_until:
                    rl_rounds += 1
                    if rl_rounds > 4:
                        _gen_set(error="Rate-limited by the game server too many times; "
                                       "generation stopped")
                        break
                    cooldown_until = now + min(15 * rl_rounds, 45)
                    _gen_set(stage_text=f"Rate-limited — cooling down "
                                        f"({int(cooldown_until - now)}s)...")
                time.sleep(1.0)
            else:
                fails += 1
                if fails >= 20:
                    _gen_set(error="Too many registration failures; generation stopped")
                    break
                time.sleep(0.3)
        if accounts:
            # Persist exactly like the wizard does: the FULL registration
            # dicts go to accounts.json (_mini_save_json_only dedupes by UID
            # and strips the bio/banner/homer flags itself).
            try:
                M._mini_save_json_only(full_accounts)
            except Exception:
                pass
            _gen_set(accounts=accounts,
                     stage_text=f"Done — {len(accounts)} account(s) generated and saved")
            _rlog(f"[GENERATOR] Saved {len(accounts)} generated account(s)", "success")
        elif not _GEN.get("error"):
            _gen_set(error="No accounts could be generated")
    except Exception as e:
        _gen_set(error=f"Generation failed: {e}")
        _rlog(f"[GENERATOR] Failed: {e}", "error")
    finally:
        _gen_set(active=False)


def generate_accounts_only(count, region, state_dir, bot_name=""):
    """Start background generation of `count` (1..16) fresh guest accounts
    for `region`. bot_name: optional nickname prefix (empty = engine
    default). They are saved to accounts.json but NO bot workers are
    launched. Poll get_generate_status_json() for progress + the list."""
    try:
        try:
            count = int(count)
        except Exception:
            return _err("Count must be a number")
        if count < 1 or count > 16:
            return _err("Count must be between 1 and 16")
        region, _clan, verr = _validate(region, "")
        if verr:
            return _err(verr)
        name_prefix, nerr = _sanitize_bot_name(bot_name)
        if nerr:
            return _err(nerr)
        with _GEN_LOCK:
            if _GEN["active"]:
                return _err("Generation is already in progress")
        _prepare(state_dir)
        M = _STATE.get("main")
        if M is None:
            return _err("Engine not loaded yet")
        try:
            if M.bot_state.creating:
                return _err("Engine is busy creating accounts — try again in a moment")
        except Exception:
            pass
        _apply_bot_name(M, name_prefix)
        _gen_set(active=True, done=0, total=count, region=region,
                 stage_text="Starting generator...", accounts=[], error="")
        t = threading.Thread(target=_gen_thread, args=(count, region, name_prefix),
                             name="rcx-generator", daemon=True)
        t.start()
        return _ok(started=True, count=count, region=region,
                   bot_name=name_prefix or "")
    except Exception as e:
        return _err(str(e))


def get_generate_status_json():
    try:
        with _GEN_LOCK:
            snap = dict(_GEN)
            snap["accounts"] = list(_GEN["accounts"])
        snap["ok"] = True
        return json.dumps(snap, default=str, ensure_ascii=False)
    except Exception as e:
        return _err(str(e))

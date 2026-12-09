# -*- coding: utf-8 -*-
"""
rcx_pool.py — v3 pool / multi-guild orchestrator for the RCX GG Bot app.

Implements V3_INVESTIGATION.md **Option A**: the original engine files
(main.py / br_engine.py / guest_generator.py) stay byte-identical; all
multi-guild behaviour is runner-side orchestration + runtime patching,
exactly like the state-path and bot-name patching in rcx_runner.py.

Model
-----
* **Account pool** — every account in accounts.json is a pool member.
  The runner owns `pool_state.json` (in the app state dir) with the
  overlay the engine never stores: per account `uid -> {account_id,
  guild_id | null, status, last_seen, member}` where status is one of
  free | assigned | farming | banned | gone. Passwords are NOT copied
  into pool_state.json — they are read from accounts.json at use time
  (kept in memory only, `_CREDS`).
* **Guilds** — one record per guild the user added: assignment of
  SQUAD_SIZE accounts, a wizard state (no_accounts | creating |
  request_sent | waiting_acceptance | accepted_farming | banned |
  stopped) and the last live guild info (real name/level from
  main.fetch_clan_info_live, flagged `live` only when the data is real —
  the engine's placeholder "Guild <id>" / level 1 is never presented
  as live data).
* **Acceptance gating** — workers for a guild are launched ONLY after
  server-side membership is confirmed for all assigned bots. v3.0 used
  exactly one signal — the guild roster (fetch_clan_info_live's
  member_glory, from /GetClanMembers) — and that path fails silently
  end-to-end (borrowed token, swallowed HTTP errors, placeholder
  fallback), which deadlocked OPEN guilds forever: the bots had joined
  instantly (no approval needed) yet the app waited for an "acceptance"
  that never appeared in the roster data it managed to fetch. v3.1
  confirms membership from TWO independent server signals (either is
  enough): the roster, OR the bot's OWN join state — re-sending
  /RequestJoinClan with the bot's own token makes the server answer
  ALREADY_IN for an account that is already in a clan, the exact
  signal br_engine's own worker treats as membership
  (br_engine.py:4408-4412). A 200 from that call means "request
  (re)sent", NOT membership, so approval-gated guilds keep waiting for
  real membership exactly as before. The guild's approvalMethod
  (infoClan_pb2 GuildInfo field 9 — parsed by the engine's fetch but
  dropped from its result dict) is read runner-side so the waiting
  state can be worded honestly, and every poll records WHY the guild
  is still waiting (which signal is missing) in the pool log.
* **Global-join neutralisation** — br_engine.account_loop_guest is
  wrapped (module attribute, seen by the supervisor and rotation too)
  so every launch/relaunch runs with clan_override=None: the process-
  wide CLAN_ID / AUTO_JOIN_CLAN globals stay inert forever, and all
  joins/leaves are explicit runner actions per account per guild
  (_mini_join_async with a br_engine.join_clan fallback; leaves via
  br_engine.leave_clan — the same calls rotation already uses).
* **Banned persistence** — the engine stores no banned flag, so the
  pool records verdicts itself: from the assignment health probe
  (br_engine.process_account_uid_pass -> "BANNED") and from a scan of
  BotState.logs for "[BANNED]" lines (br_engine.print_error writes
  them there). Banned accounts are also pruned from accounts.json
  (main._remove_accounts_from_json, the same call rotation uses) and
  are never assigned again.
* **Rotation reconciliation** — the engine supervisor may still rotate
  a squad (delete old accounts, mint fresh ones). The monitor detects
  the group's account-set change and reconciles pool_state: new uids
  inherit the guild assignment, vanished banned uids stay banned,
  other vanished uids are recorded "gone" (healthy teammates deleted
  by a rotation are NOT silently lost from the record).

All public functions return JSON strings and never raise into Kotlin.
"""

import asyncio
import json
import os
import re
import threading
import time
import traceback

import rcx_runner as R

SQUAD_SIZE = 4

# Monitor cadence (module-level so tests can shrink them).
POLL_TICK = 15.0          # seconds between monitor ticks
POLL_FETCH_EVERY = 30.0   # min seconds between live fetches per guild

ACTIVE_GUILD_STATES = (
    "creating", "request_sent", "waiting_acceptance",
    "accepted_farming", "stopping",
)

_PL = threading.RLock()
_POOL = {"accounts": {}, "guilds": {}}
_POOL_DIR = {"dir": None}
_CREDS = {}               # uid -> {password, jwt_token, account_id, name, region} (memory only)
_MONITOR = {"task": None, "loop": None}
_WRAPPER = {"installed": False, "orig": None}
_BAN_SEEN = set()         # (t, message) keys of BotState log lines already scanned
_ROSTER = {}              # cid -> set(game account ids) from the last roster fetch
_LAST_WHY = {}            # cid -> last wait diagnosis written to the pool log


def _ok(**kw):
    d = {"ok": True}
    d.update(kw)
    return json.dumps(d, default=str, ensure_ascii=False)


def _err(msg, **kw):
    d = {"ok": False, "error": str(msg)}
    d.update(kw)
    return json.dumps(d, default=str, ensure_ascii=False)


def _plog(msg, level="info"):
    R._rlog(f"[POOL] {msg}", level)
    try:
        M = R._STATE.get("main")
        if M is not None:
            M.bot_state.log(f"[RCX APP] {msg}", level)
    except Exception:
        pass


# --------------------------------------------------------------------------
# pool_state.json persistence
# --------------------------------------------------------------------------

def _pool_path():
    d = R._STATE.get("state_dir") or _POOL_DIR.get("dir")
    return os.path.join(d, "pool_state.json") if d else None


def _load_pool(state_dir=None):
    """Load pool_state.json if the state dir changed. Returns the pool dict."""
    with _PL:
        d = str(state_dir or R._STATE.get("state_dir") or "")
        if _POOL_DIR["dir"] == d and d:
            return _POOL
        _POOL["accounts"] = {}
        _POOL["guilds"] = {}
        _POOL_DIR["dir"] = d
        if d:
            p = os.path.join(d, "pool_state.json")
            try:
                if os.path.exists(p):
                    with open(p, "r", encoding="utf-8") as f:
                        data = json.load(f) or {}
                    if isinstance(data.get("accounts"), dict):
                        _POOL["accounts"] = data["accounts"]
                    if isinstance(data.get("guilds"), dict):
                        _POOL["guilds"] = data["guilds"]
            except Exception:
                pass  # corrupt pool file -> start clean; accounts.json is truth
        return _POOL


def _save_pool():
    with _PL:
        p = _pool_path()
        if not p:
            return
        try:
            os.makedirs(os.path.dirname(p), exist_ok=True)
            tmp = p + ".tmp"
            with open(tmp, "w", encoding="utf-8") as f:
                json.dump(_POOL, f, indent=2, ensure_ascii=False)
            os.replace(tmp, p)
        except Exception:
            pass


def _drop_cache_for_tests():
    """Test helper: forget the in-memory pool so the next load re-reads disk."""
    with _PL:
        _POOL["accounts"] = {}
        _POOL["guilds"] = {}
        _POOL_DIR["dir"] = None
        _CREDS.clear()
        _BAN_SEEN.clear()
        _ROSTER.clear()
        _LAST_WHY.clear()


# --------------------------------------------------------------------------
# Pool <-> accounts.json synchronisation
# --------------------------------------------------------------------------

def _sync_accounts(M):
    """Merge accounts.json (the engine's truth) into the pool overlay.
    New records become free pool members; free members that vanished
    from accounts.json are marked gone. Banned verdicts are sticky and
    never overwritten here. Returns the set of uids present in
    accounts.json."""
    with _PL:
        try:
            records = M._mini_load_existing_accounts()
        except Exception:
            records = []
        seen = set()
        dirty = False
        for a in records or []:
            if not isinstance(a, dict):
                continue
            uid = str(a.get("uid") or "").strip()
            if not uid:
                continue
            seen.add(uid)
            _CREDS[uid] = {
                "password": str(a.get("password") or ""),
                "jwt_token": str(a.get("jwt_token") or ""),
            }
            rec = _POOL["accounts"].get(uid)
            if rec is None:
                _POOL["accounts"][uid] = {
                    "uid": uid,
                    "account_id": str(a.get("account_id") or ""),
                    "name": str(a.get("name") or ""),
                    "region": str(a.get("region") or "BD").upper(),
                    "guild_id": None,
                    "group_id": None,
                    "status": "free",
                    "member": False,
                    "last_seen": time.time(),
                }
                dirty = True
            else:
                if a.get("account_id") and not rec.get("account_id"):
                    rec["account_id"] = str(a["account_id"])
                    dirty = True
                if a.get("name") and rec.get("name") != str(a["name"]):
                    rec["name"] = str(a["name"])
                    dirty = True
                if rec.get("status") == "gone":
                    # Reappeared (e.g. state import) — usable again,
                    # unless it carries a banned verdict (handled above:
                    # banned records are never in "gone").
                    rec["status"] = "free"
                    rec["guild_id"] = None
                    rec["group_id"] = None
                    dirty = True
        for uid, rec in _POOL["accounts"].items():
            if rec.get("status") == "free" and uid not in seen:
                rec["status"] = "gone"
                dirty = True
        if dirty:
            _save_pool()
        return seen


def _mark_banned(M, uid, why=""):
    """Persist a banned verdict: pool record + prune from accounts.json
    (the engine's own rotation does the same prune). Never raises."""
    uid = str(uid)
    with _PL:
        rec = _POOL["accounts"].get(uid)
        if rec is not None and rec.get("status") != "banned":
            rec["status"] = "banned"
            rec["guild_id"] = None
            rec["group_id"] = None
            rec["member"] = False
            rec["member_via"] = ""
            rec["last_seen"] = time.time()
            _save_pool()
            _plog(f"Bot {uid} marked BANNED ({why or 'verdict recorded'}) — "
                  f"it will never be assigned again", "error")
        try:
            M._remove_accounts_from_json({uid})
        except Exception:
            pass


# --------------------------------------------------------------------------
# Global-join neutralisation (the Option A wrapper)
# --------------------------------------------------------------------------

def _force_globals_inert(BR):
    try:
        BR.CLAN_ID = ""
        BR.AUTO_JOIN_CLAN = False
    except Exception:
        pass


def _install_wrapper(BR):
    """Wrap br_engine.account_loop_guest so NO launch or relaunch (ours,
    the supervisor's, rotation's, autoload's — all call the module
    attribute at call time) can ever set the process-wide clan globals.
    Joins/leaves become explicit runner actions only."""
    if _WRAPPER["installed"]:
        _force_globals_inert(BR)
        return
    orig = getattr(BR, "account_loop_guest", None)
    if orig is None:
        return

    async def _stripped(uid, password, region_override=None,
                        clan_override=None, group_id=None):
        _force_globals_inert(BR)
        return await orig(uid, password, region_override=region_override,
                          clan_override=None, group_id=group_id)

    BR.account_loop_guest = _stripped
    _WRAPPER["installed"] = True
    _WRAPPER["orig"] = orig
    _force_globals_inert(BR)


# --------------------------------------------------------------------------
# Engine helpers (probes, joins, leaves, creation)
# --------------------------------------------------------------------------

async def _probe(M, BR, rec):
    """Health probe at assignment time — the only honest health signal
    the engine exposes (investigation §2). Returns (verdict, ad) with
    verdict in ok | banned | fail. Side effect (engine's own): a healthy
    probe logs the account in and caches its token, which also feeds
    _pick_clan_auth for guild-info fetches."""
    uid = str(rec["uid"])
    pwd = (_CREDS.get(uid) or {}).get("password", "")
    if not pwd:
        return "fail", None
    try:
        ad = await BR.process_account_uid_pass(
            uid, pwd, region_hint=rec.get("region") or "BD")
    except Exception:
        return "fail", None
    if ad == "BANNED":
        return "banned", None
    if isinstance(ad, dict):
        return "ok", ad
    return "fail", None


async def _token_for(M, BR, rec):
    """Best available JWT for an account: engine token caches, the live
    BotState row, the saved registration token, finally a fresh login
    probe (the same lookup chain rotation's _leave_one uses)."""
    uid = str(rec["uid"])
    for getter in (getattr(BR, "cache_get", None), getattr(M, "cache_get", None)):
        if getter is None:
            continue
        try:
            e = getter(uid)
        except Exception:
            e = None
        if isinstance(e, dict) and e.get("token"):
            return str(e["token"])
    try:
        row = M.bot_state.get_account(uid)
        if isinstance(row, dict) and row.get("token"):
            return str(row["token"])
    except Exception:
        pass
    jwt = (_CREDS.get(uid) or {}).get("jwt_token", "")
    if jwt:
        return jwt
    verdict, ad = await _probe(M, BR, rec)
    if verdict == "ok" and ad and ad.get("token"):
        return str(ad["token"])
    return None


async def _join_one(M, BR, rec, cid, region):
    """Join one account to a guild: the wizard's third-party join API
    first (the path the shipped flows rely on), the engine's first-party
    /RequestJoinClan as fallback. Returns True when a join call
    succeeded — membership itself is only ever confirmed by the roster
    poll, never by this."""
    uid = str(rec["uid"])
    pwd = (_CREDS.get(uid) or {}).get("password", "")
    try:
        ok, _nick = await M._mini_join_async(uid, pwd, cid, region)
        if ok:
            return True
    except Exception:
        pass
    tok = await _token_for(M, BR, rec)
    if tok:
        try:
            ok2, _e = await BR.join_clan(tok, cid)
            return bool(ok2)
        except Exception:
            return False
    return False


async def _create_accounts(M, BR, count, region, name_prefix):
    """Create exactly `count` fresh accounts with the wizard's own
    registration helpers + stop conditions (same loop the create-4/8
    flow uses), save them to accounts.json, launch nothing."""
    bs = M.bot_state
    R._apply_bot_name(M, name_prefix)
    bs.creating = True
    bs.create_meta = {
        "active": True, "step": 2, "done": 0, "total": count,
        "region": region, "clan_id": "",
        "started_at": time.time(),
        "stage_text": f"Creating {count} bot(s) for the pool...",
    }
    accounts = []
    try:
        try:
            vc = await asyncio.to_thread(M._mini_check_version, region)
        except Exception:
            vc = None
        fails = 0
        rl_rounds = 0
        cooldown_until = 0.0
        while len(accounts) < count:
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
                    f"Created {len(accounts)}/{count} pool bot(s)")
            elif res == "RATE_LIMIT":
                now = time.time()
                if now >= cooldown_until:
                    rl_rounds += 1
                    if rl_rounds > 4:
                        break
                    cooldown_until = now + min(15 * rl_rounds, 45)
                await asyncio.sleep(1.0)
            else:
                fails += 1
                if fails >= 20:
                    break
                await asyncio.sleep(0.3)
        if accounts:
            try:
                M._mini_save_json_only(accounts)
            except Exception:
                pass
    finally:
        bs.creating = False
        bs.create_meta["active"] = False
    return accounts


# --------------------------------------------------------------------------
# Guild records + snapshots
# --------------------------------------------------------------------------

def _group_id(cid):
    return f"guild_{cid}"


def _guild_rec(cid, region="BD"):
    with _PL:
        grec = _POOL["guilds"].get(cid)
        if grec is None:
            grec = {
                "guild_id": cid,
                "region": str(region or "BD").upper(),
                "status": "no_accounts",
                "uids": [],
                "confirmed": 0,
                "created_at": time.time(),
                "request_sent_at": 0.0,
                "accepted_at": 0.0,
                "last_poll": 0.0,
                "last_fetch": 0.0,
                "approval_method": None,
                "wait_detail": "",
                "error": "",
                "info": {"name": "", "level": 0, "live": False,
                         "member_count": 0, "capacity": 0,
                         "total_glory": 0, "weekly_glory": 0,
                         "fetched_at": 0.0},
            }
            _POOL["guilds"][cid] = grec
            _save_pool()
        return grec


def _status_text(grec):
    """Plain-words per-guild status for the UI. The two waiting states
    are worded differently on purpose (v3.1): a guild whose
    approvalMethod says a leader must approve is 'waiting for leader
    approval'; an open guild's bots are already members, so it reads as
    joined/confirming — never as an approval wait that will never end."""
    st = grec.get("status", "stopped")
    am = grec.get("approval_method")
    if st == "creating":
        return "Creating bots…"
    if st == "request_sent":
        return "Join request sent — checking membership…"
    if st == "waiting_acceptance":
        if am is not None and int(am) != 0:
            return "Request sent — waiting for leader approval"
        if am is not None and int(am) == 0:
            return "Joined — confirming membership on the server…"
        return "Request sent — waiting for acceptance"
    if st == "accepted_farming":
        return "Joined — farming"
    if st == "banned":
        return "All bots in this guild were banned"
    if st == "no_accounts":
        return "Not enough healthy bots"
    if st == "stopping":
        return "Stopping…"
    return "Stopped"


def _snapshot_guild(grec, display_stopped=False):
    info = grec.get("info") or {}
    status = grec.get("status", "stopped")
    if display_stopped and status in ACTIVE_GUILD_STATES:
        # Engine is off: nothing is actually farming right now. The
        # stored status is kept for recovery; only the display changes.
        status = "stopped"
    return {
        "guild_id": grec["guild_id"],
        "region": grec.get("region", "BD"),
        "status": status,
        "status_text": _status_text(grec),
        "approval_method": grec.get("approval_method"),
        "wait_detail": grec.get("wait_detail", ""),
        "bots": len(grec.get("uids") or []),
        "uids": list(grec.get("uids") or []),
        "confirmed": int(grec.get("confirmed", 0) or 0),
        "name": info.get("name") or f"Guild {grec['guild_id']}",
        "level": int(info.get("level", 0) or 0),
        "live": bool(info.get("live")),
        "member_count": int(info.get("member_count", 0) or 0),
        "capacity": int(info.get("capacity", 0) or 0),
        "total_glory": int(info.get("total_glory", 0) or 0),
        "weekly_glory": int(info.get("weekly_glory", 0) or 0),
        "error": grec.get("error", ""),
    }


def _counts():
    c = {"total": 0, "free": 0, "assigned": 0, "farming": 0,
         "banned": 0, "gone": 0}
    for rec in _POOL["accounts"].values():
        st = rec.get("status", "free")
        if st in c:
            c[st] += 1
        if st != "gone":
            c["total"] += 1
    return c


def pool_snapshot():
    """Sync snapshot for the stats payload + pool UI: counts + guild
    cards. Never raises; empty when the engine isn't loaded yet."""
    try:
        M = R._STATE.get("main")
        if M is None or not R._STATE.get("state_dir"):
            return {"pool": _counts(), "guilds": []}
        _load_pool()
        with _PL:
            _sync_accounts(M)
            counts = _counts()
            running = bool(R._STATE.get("running"))
            if not running:
                # Display honesty while the engine is off (see
                # _snapshot_guild): assigned/farming bots are idle.
                counts["free"] += counts["assigned"] + counts["farming"]
                counts["assigned"] = 0
                counts["farming"] = 0
            return {
                "pool": counts,
                "guilds": [_snapshot_guild(g, display_stopped=not running)
                           for g in _POOL["guilds"].values()],
            }
    except Exception:
        return {"pool": _counts(), "guilds": []}


# --------------------------------------------------------------------------
# Guild info + membership (v3.1: two independent server signals)
#
# Signal 1 — roster: the bot's game account_id appears in
# /GetClanMembers (fetch_clan_info_live's member_glory). Authoritative
# when the fetch works, but the fetch fails SILENTLY end-to-end in the
# engine (borrowed token, swallowed exceptions, placeholder fallback —
# main.py:3336, 3431-3448, 3497), so on its own it deadlocked open
# guilds in v3.0.
# Signal 2 — the bot's OWN join state: re-sending /RequestJoinClan
# with the bot's own token (br_engine.join_clan) makes the server
# answer ALREADY_IN for an account that is already in a clan — the
# exact signal br_engine's own worker treats as membership
# (br_engine.py:4408-4412). A pool bot was guildless when assigned and
# only ever asked to join THIS guild, so ALREADY_IN here means
# "member of this guild". A 200 answer means "request (re)sent" —
# NOT membership — so approval-gated guilds are never fast-pathed:
# they keep waiting for a real membership signal, as in v3.0.
# --------------------------------------------------------------------------

def _info_is_live(info, cid):
    """fetch_clan_info_live returns ok=True even for its placeholder
    fallback, so liveness is judged from the data itself: a real roster
    or a real name + non-zero member count means the server answered;
    the placeholder ("Guild <id>", level 1, 0 members, empty roster)
    means it did not."""
    if not isinstance(info, dict):
        return False
    if info.get("member_glory"):
        return True
    name = str(info.get("clan_name") or "")
    return bool(name) and name != f"Guild {cid}" and int(info.get("member_count") or 0) > 0


async def _approval_method(M, cid, region):
    """Best-effort read of the guild's approvalMethod (infoClan_pb2
    GuildInfo field 9) via the same /GetClanMainPageInfo request
    fetch_clan_info_live makes — the engine parses that response but
    drops this field from its result dict (main.py:3399-3418), so the
    runner re-reads it with main's own helpers. Returns the raw int,
    or None when unreadable. Meaning: 0 (the proto3 default) = open
    join, no leader approval; any non-zero value = approval required.
    Used for status wording and poll behaviour only — acceptance
    itself is decided by the membership signals, never by this."""
    try:
        pb2 = getattr(M, "infoClan_pb2", None)
        pick = getattr(M, "_pick_clan_auth", None)
        httpx = getattr(M, "httpx", None)
        if pb2 is None or pick is None or httpx is None:
            return None
        from Crypto.Cipher import AES
        from Crypto.Util.Padding import pad
        tok, base_url = pick(region)
        if not tok:
            return None
        req_msg = pb2.GuildReq()
        req_msg.guildId = int(cid)
        req_msg.garena = 1
        payload = AES.new(M.AES_KEY, AES.MODE_CBC, M.AES_IV).encrypt(
            pad(req_msg.SerializeToString(), AES.block_size))
        now = time.time()
        hdrs = {
            "User-Agent": "UnityPlayer/2018.4.12f1 (UnityWebRequest/1.0, libcurl/8.5.0-DEV)",
            "Accept": "*/*",
            "Accept-Encoding": "deflate, gzip",
            "Authorization": f"Bearer {tok}",
            "Content-Type": "application/x-www-form-urlencoded",
            "X-GA": "v1 1",
            "X-GA-SV": str(int(now)),
            "ReleaseVersion": "OB55",
            "X-Unity-Version": "2018.4.12f1",
            "Host": base_url.replace("https://", "").replace("http://", "").split("/")[0],
        }
        async with httpx.AsyncClient(timeout=8.0, verify=False) as hc:
            r = await hc.post(f"{base_url}/GetClanMainPageInfo",
                              headers=hdrs, content=payload)
        if r.status_code == 200 and r.content and len(r.content) >= 10:
            resp_pb = pb2.GuildInfoResponse()
            resp_pb.ParseFromString(r.content)
            gi = resp_pb.guildInfo
            if gi and (gi.clanName or gi.clanId):
                return int(gi.approvalMethod or 0)
    except Exception:
        pass
    return None


async def _own_state_member(M, BR, rec, cid):
    """Ask the server about THIS bot's own join state: re-send
    /RequestJoinClan with the bot's own token (br_engine.join_clan).
    Returns (is_member, detail). ALREADY_IN in the server's answer =
    the account is already in a clan (br_engine.py:4408-4412 treats it
    exactly so); a successful (200) call only means the request was
    (re)sent — membership is NOT inferred from it."""
    tok = await _token_for(M, BR, rec)
    if not tok:
        return False, "no token available for the join-state check"
    try:
        ok, err = await BR.join_clan(tok, cid)
    except Exception as e:
        return False, f"join-state check error: {e}"
    if ok:
        return False, "server accepted the join request (not a member yet)"
    if "ALREADY_IN" in str(err or "").upper():
        return True, "server answered ALREADY_IN (already in the clan)"
    return False, f"server answered: {str(err or '')[:60]}"


async def _refresh_guild_info(M, grec):
    """One live fetch: update the guild record's display info and the
    cached roster set. A failed fetch keeps the previous roster —
    membership already confirmed is never revoked by a bad fetch."""
    cid = grec["guild_id"]
    try:
        info = await M.fetch_clan_info_live(
            cid, region=grec.get("region") or "BD", force=True)
    except Exception:
        info = None
    if not isinstance(info, dict):
        return
    live = _info_is_live(info, cid)
    with _PL:
        grec["info"] = {
            "name": str(info.get("clan_name") or ""),
            "level": int(info.get("level", 0) or 0),
            "live": live,
            "member_count": int(info.get("member_count", 0) or 0),
            "capacity": int(info.get("capacity", 0) or 0),
            "total_glory": int(info.get("total_glory", 0) or 0),
            "weekly_glory": int(info.get("weekly_glory", 0) or 0),
            "fetched_at": time.time(),
        }
        _ROSTER[cid] = {str(k) for k in (info.get("member_glory") or {}).keys()}
        _save_pool()


async def _poll_guild(M, BR, grec, force):
    """Check membership for a guild's assigned bots from BOTH server
    signals and update their pool records. The roster fetch itself is
    throttled (POLL_FETCH_EVERY, or immediate when force=True); the
    own-state check runs on every call for still-unconfirmed bots of a
    guild whose joins were sent, so an open guild confirms within one
    monitor tick instead of waiting on the roster path. Returns the
    number of assigned bots confirmed as guild members."""
    cid = grec["guild_id"]
    grec["last_poll"] = time.time()
    due = force or (time.time() - float(grec.get("last_fetch", 0) or 0)
                    >= POLL_FETCH_EVERY)
    if due:
        await _refresh_guild_info(M, grec)
        grec["last_fetch"] = time.time()
        if grec.get("approval_method") is None:
            am = await _approval_method(M, cid, grec.get("region") or "BD")
            if am is not None:
                with _PL:
                    grec["approval_method"] = am
                    _save_pool()
    roster = _ROSTER.get(cid) or set()
    probing = grec.get("status") in ("request_sent", "waiting_acceptance") \
        and bool(grec.get("request_sent_at"))
    confirmed = 0
    details = []
    for uid in list(grec.get("uids") or []):
        rec = _POOL["accounts"].get(uid)
        if rec is None:
            continue
        via = ""
        if rec.get("account_id") and str(rec["account_id"]) in roster:
            via = "roster"
        elif probing and not rec.get("member"):
            is_m, det = await _own_state_member(M, BR, rec, cid)
            if is_m:
                via = "already_in"
                _plog(f"Bot {uid}: membership in guild {cid} confirmed by "
                      f"its own join state ({det})")
            else:
                details.append(f"bot {uid}: {det}")
        elif rec.get("member"):
            # Already confirmed and not re-probing (e.g. farming):
            # a transient roster miss never revokes membership.
            via = rec.get("member_via") or "roster"
        with _PL:
            rec["member"] = bool(via)
            rec["member_via"] = via
            rec["last_seen"] = time.time()
        if via:
            confirmed += 1
    with _PL:
        grec["confirmed"] = confirmed
        total = len(grec.get("uids") or [])
        if confirmed < total:
            live = bool((grec.get("info") or {}).get("live"))
            why = (f"Guild {cid}: {confirmed}/{total} members confirmed — "
                   f"roster {'live' if live else 'unavailable'} "
                   f"({len(roster)} member(s) seen)"
                   + (("; " + "; ".join(details)) if details
                      else "; own-state: no signal yet"))
            grec["wait_detail"] = why
            if _LAST_WHY.get(cid) != why:
                _LAST_WHY[cid] = why
                _plog(why, "warning")
        else:
            grec["wait_detail"] = ""
            _LAST_WHY.pop(cid, None)
        _save_pool()
    return confirmed


# --------------------------------------------------------------------------
# Worker launch / stop for one guild group
# --------------------------------------------------------------------------

async def _launch_group(M, BR, grec):
    """Launch the guild's 4 workers (matchmaking is automatic inside
    the worker once it is running — investigation §5b). Workers are
    launched with clan_override=None; the wrapper guarantees it."""
    cid = grec["guild_id"]
    gid = _group_id(cid)
    region = grec.get("region") or "BD"
    bs = M.bot_state
    # Reconcile guard: launching is sequential (0.35 s stagger per bot),
    # so mid-launch the engine only shows part of the squad — the
    # rotation reconciler must not read that as a rotation and free
    # the not-yet-launched bots (it did exactly that in v3.0; the
    # roster signal used to heal the damage invisibly, the own-state
    # signal does not re-probe once farming, so v3.1 guards it).
    grec["launching"] = True
    try:
        await _launch_group_inner(M, BR, grec, gid, region)
    finally:
        grec["launching"] = False


async def _launch_group_inner(M, BR, grec, gid, region):
    cid = grec["guild_id"]
    bs = M.bot_state
    for uid in list(grec.get("uids") or []):
        rec = _POOL["accounts"].get(uid)
        if rec is None:
            continue
        existing = bs.account_workers.get(uid)
        if existing is not None and not existing.done():
            rec["status"] = "farming"
            rec["group_id"] = gid
            continue
        pwd = (_CREDS.get(uid) or {}).get("password", "")
        if not pwd:
            continue
        acc_id = str(rec.get("account_id") or uid)
        M._register_worker_meta(uid, pwd, region, cid, gid)
        bs.register_account(
            uid=acc_id, nickname=rec.get("name") or f"rcx_{uid[-4:]}",
            region=region, level=2, exp=48, likes=0,
            auth_uid=uid, group_id=gid, clan_id=cid,
        )
        bs.update_status(acc_id, "CONNECTING", 0)
        task = asyncio.create_task(BR.account_loop_guest(
            uid, pwd, region_override=region,
            clan_override=None, group_id=gid,
        ))
        bs.account_workers[uid] = task
        rec["status"] = "farming"
        rec["group_id"] = gid
        rec["last_seen"] = time.time()
        await asyncio.sleep(0.35)
    _save_pool()


async def _stop_guild_coro(cid):
    M, BR = R._STATE["main"], R._STATE["br"]
    bs = M.bot_state
    with _PL:
        grec = _POOL["guilds"].get(cid)
        if grec is None:
            return None
        if grec.get("status") in ("stopped", "no_accounts") and not grec.get("uids"):
            return _snapshot_guild(grec)
        grec["status"] = "stopping"
        _save_pool()
        uids = list(grec.get("uids") or [])
    gid = _group_id(cid)

    # 1. Cancel this guild's workers only (rotation's step-1 pattern).
    tasks = []
    for uid in uids:
        t = bs.account_workers.pop(uid, None)
        if t is not None and not t.done():
            t.cancel()
            tasks.append(t)
        try:
            M._WORKER_META.pop(uid, None)
        except Exception:
            pass
        try:
            bs.close_writers_for_account(uid)
        except Exception:
            pass
    if tasks:
        await asyncio.gather(*tasks, return_exceptions=True)
    try:
        M.SQUAD_CONFIGS.pop(gid, None)
    except Exception:
        pass
    try:
        BR._team_states.pop(gid, None)
    except Exception:
        pass

    # 2. Leave the guild on every account, then free it for reuse.
    for uid in uids:
        with _PL:
            rec = _POOL["accounts"].get(uid)
        if rec is None:
            continue
        if rec.get("status") != "banned":
            tok = await _token_for(M, BR, rec)
            if tok:
                try:
                    ok_lv, err_lv = await BR.leave_clan(
                        tok, clan_id=cid, auth_uid=uid)
                    if ok_lv:
                        _plog(f"Bot {uid} left guild {cid}")
                    else:
                        _plog(f"Bot {uid} leave attempt for guild {cid}: {err_lv}",
                              "warning")
                except Exception as e:
                    _plog(f"Bot {uid} leave error: {e}", "warning")
        with _PL:
            rec = _POOL["accounts"].get(uid)
            if rec is not None:
                if rec.get("status") != "banned":
                    rec["status"] = "free"
                rec["guild_id"] = None
                rec["group_id"] = None
                rec["member"] = False
                rec["member_via"] = ""
                rec["last_seen"] = time.time()
        try:
            bs.update_status(str(rec.get("account_id") or uid), "OFFLINE", 0)
        except Exception:
            pass

    with _PL:
        grec = _POOL["guilds"].get(cid)
        if grec is not None:
            grec["uids"] = []
            grec["confirmed"] = 0
            grec["status"] = "stopped"
            grec["wait_detail"] = ""
            grec["error"] = ""
            _save_pool()
            return _snapshot_guild(grec)
    return None


# --------------------------------------------------------------------------
# Guild start: pool-first assignment -> join -> (monitor) acceptance
# --------------------------------------------------------------------------

async def _start_guild_coro(cid, region, name_prefix):
    M, BR = R._STATE["main"], R._STATE["br"]
    _install_wrapper(BR)
    _ensure_monitor()
    with _PL:
        _sync_accounts(M)
        grec = _guild_rec(cid, region)
        grec["region"] = region
        if grec.get("status") in ("creating", "stopping", "request_sent",
                                  "waiting_acceptance", "accepted_farming"):
            return _snapshot_guild(grec)  # already in flight — idempotent
        grec["error"] = ""
        _save_pool()

    # --- Assignment: healthy free pool accounts first -------------------
    chosen = []
    with _PL:
        candidates = [rec for rec in _POOL["accounts"].values()
                      if rec.get("status") == "free"
                      and (rec.get("region") or "BD") == region]
    for rec in candidates:
        if len(chosen) >= SQUAD_SIZE:
            break
        verdict, ad = await _probe(M, BR, rec)
        if verdict == "banned":
            _mark_banned(M, rec["uid"], "assignment probe")
            continue
        if verdict != "ok":
            continue  # transient failure — skip this time, stays free
        if ad and ad.get("account_id"):
            with _PL:
                rec["account_id"] = str(ad["account_id"])
                if ad.get("nickname"):
                    rec["name"] = str(ad["nickname"])
        chosen.append(rec)

    # --- Shortfall: create exactly what's missing -----------------------
    shortfall = SQUAD_SIZE - len(chosen)
    if shortfall > 0:
        with _PL:
            grec["status"] = "creating"
            _save_pool()
        created = await _create_accounts(M, BR, shortfall, region, name_prefix)
        with _PL:
            _sync_accounts(M)
            for a in created:
                rec = _POOL["accounts"].get(str(a.get("uid") or ""))
                if rec is not None and rec.get("status") == "free":
                    if a.get("account_id"):
                        rec["account_id"] = str(a["account_id"])
                    chosen.append(rec)

    if len(chosen) < SQUAD_SIZE:
        with _PL:
            grec["status"] = "no_accounts" if not _counts()["total"] else "stopped"
            grec["error"] = (
                f"Only {len(chosen)} healthy bot(s) available — "
                f"a guild needs {SQUAD_SIZE}. Create more bots in Step 1.")
            _save_pool()
            return _snapshot_guild(grec)

    # --- Assign + send the join requests --------------------------------
    with _PL:
        for rec in chosen:
            rec["status"] = "assigned"
            rec["guild_id"] = cid
            rec["member"] = False
            rec["last_seen"] = time.time()
        grec["uids"] = [str(r["uid"]) for r in chosen]
        grec["confirmed"] = 0
        grec["status"] = "request_sent"
        grec["request_sent_at"] = time.time()
        _save_pool()
    _plog(f"Guild {cid}: {len(chosen)} bot(s) assigned; sending join requests")
    for rec in chosen:
        ok = await _join_one(M, BR, rec, cid, region)
        if not ok:
            _plog(f"Bot {rec['uid']} join call for guild {cid} did not "
                  f"confirm — the roster check will tell the truth", "warning")

    # --- First roster check: launch immediately if already accepted -----
    confirmed = await _poll_guild(M, BR, grec, force=True)
    with _PL:
        if confirmed >= SQUAD_SIZE:
            grec["status"] = "accepted_farming"
            grec["accepted_at"] = time.time()
            _save_pool()
            snap = None
        else:
            grec["status"] = "waiting_acceptance"
            _save_pool()
            snap = _snapshot_guild(grec)
    if snap is None:
        await _launch_group(M, BR, grec)
        with _PL:
            snap = _snapshot_guild(grec)
    _plog(f"Guild {cid}: {grec['status']} ({confirmed}/{SQUAD_SIZE} confirmed members)")
    return snap


# --------------------------------------------------------------------------
# Monitor: ban scan, acceptance polling, rotation reconciliation
# --------------------------------------------------------------------------

def _scan_ban_logs(M):
    """Persist banned verdicts the engine only reports as log lines
    (br_engine.print_error writes "[BANNED] Account <uid> ..." into
    BotState.logs). The pool records the verdict the first time it is
    observed — the engine itself stores none."""
    try:
        logs = list(M.bot_state.logs[-200:])
    except Exception:
        return
    for e in logs:
        if not isinstance(e, dict):
            continue
        msg = str(e.get("message") or "")
        if "[BANNED]" not in msg:
            continue
        key = (float(e.get("t") or 0), msg)
        if key in _BAN_SEEN:
            continue
        _BAN_SEEN.add(key)
        if len(_BAN_SEEN) > 5000:
            _BAN_SEEN.clear()
            _BAN_SEEN.add(key)
        m = re.search(r"Account (\d+)", msg)
        if not m:
            continue
        uid = m.group(1)
        with _PL:
            rec = _POOL["accounts"].get(uid)
            known = rec is not None and rec.get("status") == "banned"
        if not known and rec is not None:
            _mark_banned(M, uid, "engine log")


def _group_current_uids(M, gid):
    """Auth uids the engine currently associates with a group: worker
    meta + BotState rows. Empty + no rows at all means 'not launched'
    (e.g. after a restart), which is NOT a rotation."""
    uids = set()
    rows = 0
    try:
        for uid_k, meta in list(M._WORKER_META.items()):
            if str(meta.get("group_id") or "") == gid:
                uids.add(str(uid_k))
    except Exception:
        pass
    try:
        for row in list(M.bot_state.accounts.values()):
            if str(row.get("group_id") or "") == gid:
                rows += 1
                au = str(row.get("auth_uid") or row.get("uid") or "")
                if au:
                    uids.add(au)
    except Exception:
        pass
    return uids, rows


async def _reconcile_group(M, BR, grec):
    """Detect an engine rotation inside a farming guild (account-set
    change) and reconcile pool_state with the new reality."""
    cid = grec["guild_id"]
    gid = _group_id(cid)
    if grec.get("launching"):
        return  # squad is mid-launch — a partial set is not a rotation
    current, rows = _group_current_uids(M, gid)
    assigned = set(grec.get("uids") or [])
    if current == assigned:
        return
    if not current and rows == 0:
        # Workers not launched at all (engine restarted under us):
        # recover this guild instead of declaring everyone vanished.
        confirmed = await _poll_guild(M, BR, grec, force=True)
        if confirmed >= SQUAD_SIZE:
            await _launch_group(M, BR, grec)
        return
    _plog(f"Guild {cid}: squad changed by the engine "
          f"({len(assigned)} -> {len(current)} bots) — reconciling pool")
    in_json = set()
    try:
        in_json = {str(a.get("uid")) for a in M._mini_load_existing_accounts() or []}
    except Exception:
        pass
    with _PL:
        for uid in sorted(current - assigned):
            rec = _POOL["accounts"].get(uid)
            if rec is None:
                rec = {"uid": uid, "account_id": "", "name": "",
                       "region": grec.get("region") or "BD",
                       "guild_id": cid, "group_id": gid,
                       "status": "farming", "member": True,
                       "last_seen": time.time()}
                _POOL["accounts"][uid] = rec
            else:
                if rec.get("status") != "banned":
                    rec["status"] = "farming"
                rec["guild_id"] = cid
                rec["group_id"] = gid
                rec["last_seen"] = time.time()
            # Learn the game account id from the live BotState row.
            try:
                row = M.bot_state.get_account(uid)
                if isinstance(row, dict) and row.get("uid"):
                    rec["account_id"] = str(row["uid"])
            except Exception:
                pass
        banned_gone = 0
        for uid in sorted(assigned - current):
            rec = _POOL["accounts"].get(uid)
            if rec is None:
                continue
            rec["guild_id"] = None
            rec["group_id"] = None
            rec["member"] = False
            rec["last_seen"] = time.time()
            if rec.get("status") == "banned":
                banned_gone += 1  # verdict already persisted by the scan/probe
            elif uid in in_json:
                rec["status"] = "free"   # rotated out but kept on disk
            else:
                # Deleted by the engine's rotation. Recorded as gone —
                # a healthy teammate deleted because of someone else's
                # ban lands here too (documented v3 limitation).
                rec["status"] = "gone"
        grec["uids"] = [u for u in (grec.get("uids") or []) if u in current]
        grec["uids"] += sorted(current - set(grec["uids"]))
        if not grec["uids"] and banned_gone:
            grec["status"] = "banned"
            grec["error"] = "All bots in this guild were banned."
        _save_pool()


async def _monitor_tick():
    M, BR = R._STATE.get("main"), R._STATE.get("br")
    if M is None or BR is None or not R._STATE.get("running"):
        return
    with _PL:
        _sync_accounts(M)
    _scan_ban_logs(M)
    now = time.time()
    with _PL:
        guilds = list(_POOL["guilds"].values())
    for grec in guilds:
        st = grec.get("status")
        try:
            if st in ("request_sent", "waiting_acceptance"):
                # Every tick: _poll_guild throttles the roster fetch
                # internally (POLL_FETCH_EVERY) but runs the own-state
                # membership check each time, so an open guild whose
                # bots already joined confirms within one tick (v3.1).
                confirmed = await _poll_guild(M, BR, grec, force=False)
                if confirmed >= SQUAD_SIZE:
                    await _launch_group(M, BR, grec)
                    with _PL:
                        grec["status"] = "accepted_farming"
                        grec["accepted_at"] = time.time()
                        _save_pool()
                    _plog(f"Guild {grec['guild_id']}: joined — starting "
                          f"farming automatically")
            elif st == "accepted_farming":
                await _reconcile_group(M, BR, grec)
                if grec.get("status") == "accepted_farming" and \
                        now - float(grec.get("last_poll", 0) or 0) >= POLL_FETCH_EVERY:
                    await _poll_guild(M, BR, grec, force=False)
        except Exception:
            _plog(f"Monitor error for guild {grec.get('guild_id')}: "
                  f"{traceback.format_exc(limit=2)}", "warning")


async def _monitor_loop():
    while True:
        await asyncio.sleep(POLL_TICK)
        if not R._STATE.get("running"):
            break
        try:
            await _monitor_tick()
        except asyncio.CancelledError:
            raise
        except Exception:
            pass


def _ensure_monitor():
    """Start the pool monitor task on the current engine loop if it
    isn't already running there. Called from coroutines on that loop."""
    try:
        loop = asyncio.get_running_loop()
    except RuntimeError:
        return
    t = _MONITOR.get("task")
    if t is not None and not t.done() and _MONITOR.get("loop") is loop:
        return
    _MONITOR["task"] = asyncio.create_task(_monitor_loop())
    _MONITOR["loop"] = loop


def stop_monitor():
    """Cancel the monitor task (engine shutdown). Returns the task so
    the caller can await it alongside the other engine tasks."""
    t = _MONITOR.get("task")
    _MONITOR["task"] = None
    _MONITOR["loop"] = None
    if t is not None and not t.done():
        t.cancel()
        return t
    return None


# --------------------------------------------------------------------------
# Recovery / shutdown
# --------------------------------------------------------------------------

async def recover_on_engine_start():
    """Called by rcx_runner when the engine starts in pool mode (and is
    safe to call again): restore guilds that were mid-flight when the
    engine/process died. Complete squads whose membership still checks
    out are relaunched; the rest go back to waiting_acceptance."""
    M, BR = R._STATE.get("main"), R._STATE.get("br")
    if M is None or BR is None:
        return
    _install_wrapper(BR)
    _load_pool()
    with _PL:
        seen = _sync_accounts(M)
        # Transient states from a dead run are meaningless now.
        for grec in _POOL["guilds"].values():
            if grec.get("status") in ("creating", "stopping"):
                for uid in grec.get("uids") or []:
                    rec = _POOL["accounts"].get(uid)
                    if rec is not None and rec.get("status") not in ("banned",):
                        rec["status"] = "free"
                        rec["guild_id"] = None
                        rec["group_id"] = None
                grec["uids"] = []
                grec["confirmed"] = 0
                grec["status"] = "stopped"
        _save_pool()
    _ensure_monitor()
    with _PL:
        guilds = [g for g in _POOL["guilds"].values()
                  if g.get("status") in ("request_sent", "waiting_acceptance",
                                         "accepted_farming")]
    for grec in guilds:
        with _PL:
            uids = [u for u in (grec.get("uids") or [])
                    if u in seen
                    and _POOL["accounts"].get(u, {}).get("status") != "banned"]
            grec["uids"] = uids
            _save_pool()
        if len(uids) < SQUAD_SIZE:
            with _PL:
                grec["status"] = "waiting_acceptance"
                grec["error"] = ("Some bots are missing — stop this guild "
                                 "and start it again to refill the squad.")
                _save_pool()
            continue
        confirmed = await _poll_guild(M, BR, grec, force=True)
        if confirmed >= SQUAD_SIZE:
            await _launch_group(M, BR, grec)
            with _PL:
                grec["status"] = "accepted_farming"
                grec["accepted_at"] = time.time()
                _save_pool()
            _plog(f"Guild {grec['guild_id']}: farming restored after restart")
        else:
            with _PL:
                grec["status"] = "waiting_acceptance"
                _save_pool()


def mark_all_stopped_on_shutdown():
    """Sync hook called by rcx_runner when the user explicitly stops
    the engine: pool guilds are marked stopped and their bots freed
    locally (no leave is possible — the loop is going down; the proper
    leave path is the per-guild Stop button / Stop-all, which runs
    while the loop is alive). Crash deaths do NOT call this, so
    recovery can relaunch farming guilds after a crash."""
    try:
        _load_pool()
        with _PL:
            changed = False
            for grec in _POOL["guilds"].values():
                if grec.get("status") in ACTIVE_GUILD_STATES:
                    grec["status"] = "stopped"
                    grec["uids"] = []
                    grec["confirmed"] = 0
                    changed = True
            for rec in _POOL["accounts"].values():
                if rec.get("status") in ("assigned", "farming"):
                    rec["status"] = "free"
                    rec["guild_id"] = None
                    rec["group_id"] = None
                    rec["member"] = False
                    changed = True
            if changed:
                _save_pool()
    except Exception:
        pass


# --------------------------------------------------------------------------
# Public API (Kotlin bridge — JSON strings, never raise)
# --------------------------------------------------------------------------

def _ensure_engine(state_dir, region, bot_name=""):
    """Make sure the engine loop exists for pool work: start the pool
    engine thread when the engine is stopped. Returns error or None."""
    if R._STATE.get("running") and R._STATE.get("loop") is not None:
        return None
    if not R._STATE.get("running"):
        res = json.loads(R.start_engine("pool", region, "", state_dir, bot_name))
        if not res.get("ok"):
            return res.get("error", "Engine failed to start")
    deadline = time.time() + 20
    while time.time() < deadline:
        if R._STATE.get("loop") is not None and R._STATE.get("running"):
            return None
        time.sleep(0.1)
    return "Engine loop did not come up"


def pool_get_state_json(state_dir):
    try:
        R._prepare(state_dir)
        _load_pool(state_dir)
        snap = pool_snapshot()
        return _ok(pool=snap["pool"], guilds=snap["guilds"])
    except Exception as e:
        return _err(f"pool state failed: {e}")


def pool_start_guild(guild_id, region, state_dir, bot_name=""):
    """Wizard Step 2 action: assign 4 healthy pool bots to a guild
    (creating only the shortfall), send their join requests, and check
    the roster once. Farming starts by itself (monitor) the moment the
    guild accepts all 4. Blocks until assignment + joins are done."""
    try:
        region, cid, verr = R._validate(region, guild_id)
        if verr:
            return _err(verr)
        if not cid:
            return _err("Guild ID is required")
        name_prefix, nerr = R._sanitize_bot_name(bot_name)
        if nerr:
            return _err(nerr)
        R._prepare(state_dir)
        _load_pool(state_dir)
        err = _ensure_engine(state_dir, region, bot_name)
        if err:
            return _err(err)
        res, rerr = R._run_on_loop(
            lambda: _start_guild_coro(cid, region, name_prefix), timeout=600)
        if rerr:
            return _err(rerr)
        return _ok(guild=res, pool=_counts())
    except Exception as e:
        return _err(f"start guild failed: {e}")


def pool_stop_guild(guild_id, state_dir):
    """Stop ONE guild: cancel its workers, leave the guild on all its
    bots, return the bots to the free pool. Other guilds keep farming."""
    try:
        _region, cid, verr = R._validate("BD", guild_id)
        if verr:
            return _err(verr)
        if not cid:
            return _err("Guild ID is required")
        R._prepare(state_dir)
        _load_pool(state_dir)
        if not R._STATE.get("running") or R._STATE.get("loop") is None:
            # Engine down: nothing is farming; just free the assignment.
            with _PL:
                grec = _POOL["guilds"].get(cid)
                if grec is None:
                    return _err("Unknown guild")
                for uid in grec.get("uids") or []:
                    rec = _POOL["accounts"].get(uid)
                    if rec is not None and rec.get("status") != "banned":
                        rec["status"] = "free"
                        rec["guild_id"] = None
                        rec["group_id"] = None
                grec["uids"] = []
                grec["confirmed"] = 0
                grec["status"] = "stopped"
                _save_pool()
                return _ok(guild=_snapshot_guild(grec), pool=_counts())
        res, rerr = R._run_on_loop(lambda: _stop_guild_coro(cid), timeout=300)
        if rerr:
            return _err(rerr)
        if res is None:
            return _err("Unknown guild")
        return _ok(guild=res, pool=_counts())
    except Exception as e:
        return _err(f"stop guild failed: {e}")


def pool_stop_all(state_dir):
    """Stop every active guild properly (workers cancelled + guild
    left + bots freed). The caller stops the engine itself afterwards
    if it wants the whole app idle."""
    try:
        R._prepare(state_dir)
        _load_pool(state_dir)
        with _PL:
            cids = [cid for cid, g in _POOL["guilds"].items()
                    if g.get("status") in ACTIVE_GUILD_STATES or g.get("uids")]
        results = []
        for cid in cids:
            r = json.loads(pool_stop_guild(cid, state_dir))
            results.append({"guild_id": cid, "ok": r.get("ok", False)})
        return _ok(stopped=results, pool=_counts())
    except Exception as e:
        return _err(f"stop all failed: {e}")


def pool_remove_guild(guild_id, state_dir):
    """Remove a stopped guild's card from the wizard list."""
    try:
        _region, cid, verr = R._validate("BD", guild_id)
        if verr:
            return _err(verr)
        R._prepare(state_dir)
        _load_pool(state_dir)
        with _PL:
            grec = _POOL["guilds"].get(cid)
            if grec is None:
                return _err("Unknown guild")
            if grec.get("status") in ACTIVE_GUILD_STATES or grec.get("uids"):
                return _err("Stop this guild before removing it")
            del _POOL["guilds"][cid]
            _save_pool()
        return _ok(removed=cid, pool=_counts())
    except Exception as e:
        return _err(f"remove guild failed: {e}")

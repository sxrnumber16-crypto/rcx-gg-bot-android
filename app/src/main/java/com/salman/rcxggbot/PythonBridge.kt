package com.salman.rcxggbot

import android.content.Context
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import org.json.JSONObject
import java.io.File

/**
 * Thin, crash-proof wrapper around Chaquopy calls into rcx_runner.py.
 * Every method returns a JSONObject; failures come back as {"ok": false,
 * "error": "..."} so the UI can show a message instead of crashing.
 *
 * All calls are blocking — always invoke from a background dispatcher.
 */
object PythonBridge {

    const val STATE_DIR_NAME = "rcx_state"

    @Volatile
    private var configured = false

    fun stateDir(context: Context): File =
        File(context.filesDir, STATE_DIR_NAME).apply { mkdirs() }

    /** Start the embedded Python runtime (once) and configure the runner. */
    @Synchronized
    fun ensureStarted(context: Context): JSONObject {
        return try {
            if (!Python.isStarted()) {
                Python.start(AndroidPlatform(context.applicationContext))
            }
            if (!configured) {
                val dir = stateDir(context)
                StateFiles.seedIfNeeded(context, dir)
                val res = call("configure", dir.absolutePath)
                configured = res.optBoolean("ok", false)
                res
            } else {
                JSONObject().put("ok", true)
            }
        } catch (t: Throwable) {
            JSONObject().put("ok", false).put("error", t.message ?: t.toString())
        }
    }

    private fun module() = Python.getInstance().getModule("rcx_runner")

    private fun call(fn: String, vararg args: Any?): JSONObject {
        return try {
            val raw = module().callAttr(fn, *args)?.toString() ?: "{}"
            JSONObject(raw)
        } catch (t: Throwable) {
            JSONObject().put("ok", false).put("error", t.message ?: t.toString())
        }
    }

    // ------------------------------------------------------------------
    // v3: pool / multi-guild wizard (rcx_pool.py)
    // ------------------------------------------------------------------

    private fun poolModule() = Python.getInstance().getModule("rcx_pool")

    private fun poolCall(fn: String, vararg args: Any?): JSONObject {
        return try {
            val raw = poolModule().callAttr(fn, *args)?.toString() ?: "{}"
            JSONObject(raw)
        } catch (t: Throwable) {
            JSONObject().put("ok", false).put("error", t.message ?: t.toString())
        }
    }

    /** Pool counts + guild cards (same data the stats payload carries). */
    fun poolGetState(context: Context): JSONObject {
        val ready = ensureStarted(context)
        if (!ready.optBoolean("ok", false)) return ready
        return poolCall("pool_get_state_json", stateDir(context).absolutePath)
    }

    /**
     * Wizard Step 2: assign 4 healthy pool bots to a guild (creating only
     * the shortfall), send join requests. Farming starts automatically
     * once the guild accepts. BLOCKS while assignment/creation runs —
     * call from a background dispatcher; progress is visible via stats.
     */
    fun poolStartGuild(
        context: Context, guildId: String, region: String, botName: String = ""
    ): JSONObject {
        val ready = ensureStarted(context)
        if (!ready.optBoolean("ok", false)) return ready
        return poolCall(
            "pool_start_guild", guildId, region,
            stateDir(context).absolutePath, botName
        )
    }

    /** Stop ONE guild: workers cancelled, guild left, bots freed. */
    fun poolStopGuild(context: Context, guildId: String): JSONObject {
        val ready = ensureStarted(context)
        if (!ready.optBoolean("ok", false)) return ready
        return poolCall("pool_stop_guild", guildId, stateDir(context).absolutePath)
    }

    /** Stop every active guild properly (leave + free) before shutdown. */
    fun poolStopAll(context: Context): JSONObject {
        val ready = ensureStarted(context)
        if (!ready.optBoolean("ok", false)) return ready
        return poolCall("pool_stop_all", stateDir(context).absolutePath)
    }

    /** Remove a stopped guild's card from the wizard list. */
    fun poolRemoveGuild(context: Context, guildId: String): JSONObject {
        val ready = ensureStarted(context)
        if (!ready.optBoolean("ok", false)) return ready
        return poolCall("pool_remove_guild", guildId, stateDir(context).absolutePath)
    }

    fun startEngine(
        context: Context, mode: String, region: String, clanId: String,
        botName: String = ""
    ): JSONObject {
        val ready = ensureStarted(context)
        if (!ready.optBoolean("ok", false)) return ready
        return call("start_engine", mode, region, clanId, stateDir(context).absolutePath, botName)
    }

    /** v2 health-check probe: Python up + engine modules imported. */
    fun pingEngine(context: Context): JSONObject {
        val ready = ensureStarted(context)
        if (!ready.optBoolean("ok", false)) return ready
        return call("ping")
    }

    /** v2: explicit pause/resume of every bot (battery guard / break mode). */
    fun setAllPaused(paused: Boolean): JSONObject = call("set_all_paused", paused)

    /** v2 feature 23: start background account-only generation. */
    fun generateAccountsOnly(
        context: Context, count: Int, region: String, botName: String = ""
    ): JSONObject {
        val ready = ensureStarted(context)
        if (!ready.optBoolean("ok", false)) return ready
        return call("generate_accounts_only", count, region, stateDir(context).absolutePath, botName)
    }

    /** v2 feature 23: generation progress + finished account list. */
    fun getGenerateStatus(): JSONObject {
        return try {
            val raw = module().callAttr("get_generate_status_json")?.toString() ?: "{}"
            JSONObject(raw)
        } catch (t: Throwable) {
            JSONObject().put("ok", false).put("error", t.message ?: t.toString())
        }
    }

    fun stopEngine(): JSONObject = call("stop_engine")

    fun isRunning(): Boolean =
        try { call("is_running").optBoolean("running", false) } catch (t: Throwable) { false }

    fun getStats(): JSONObject =
        try {
            val raw = module().callAttr("get_stats_json")?.toString() ?: "{}"
            JSONObject(raw)
        } catch (t: Throwable) {
            JSONObject().put("ok", false).put("error", t.message ?: t.toString())
        }

    fun accountAction(action: String, uid: String): JSONObject =
        call("account_action", action, uid)

    fun addAccount(uid: String, password: String): JSONObject =
        call("add_account", uid, password)

    fun createTeam(region: String, clanId: String, count: Int): JSONObject =
        call("create_team", region, clanId, count)

    fun getClan(clanId: String, region: String): JSONObject =
        call("get_clan_json", clanId, region)

    fun clearLogs(): JSONObject = call("clear_logs")
}

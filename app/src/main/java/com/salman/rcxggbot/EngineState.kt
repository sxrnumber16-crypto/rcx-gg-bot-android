package com.salman.rcxggbot

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject

data class AccountRow(
    val uid: String,
    val authUid: String,
    val nickname: String,
    val region: String,
    val level: Int,
    val exp: Int,
    val gainedExp: Int,
    val matches: Int,
    val status: String,
    val paused: Boolean,
    val groupId: String,
    val clanId: String,
    // v2 feature 7 — extra real per-account fields the engine's BotState
    // account records carry (register_account in main.py).
    val likes: Int = 0,
    val activeMatches: Int = 0,
    val lastMatchTime: String = ""
)

data class LogRow(val time: String, val message: String, val level: String, val epoch: Double = 0.0)

data class StatsSnapshot(
    val running: Boolean = false,
    val loaded: Boolean = false,
    val accounts: List<AccountRow> = emptyList(),
    val logs: List<LogRow> = emptyList(),
    val totalAccounts: Int = 0,
    val totalOnline: Int = 0,
    val totalMatches: Int = 0,
    val matchesStarted: Int = 0,
    val activeMatches: Int = 0,
    val gainedExp: Int = 0,
    val glory: Int = 0,
    val uptimeSec: Int = 0,
    val expPerHour: Int = 0,
    val matchesPerHour: Int = 0,
    val creating: Boolean = false,
    val createDone: Int = 0,
    val createTotal: Int = 0,
    val createStage: String = "",
    val clans: JSONObject = JSONObject(),
    val error: String = ""
) {
    companion object {
        fun from(json: JSONObject): StatsSnapshot {
            val accs = mutableListOf<AccountRow>()
            val arr = json.optJSONArray("accounts")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val a = arr.optJSONObject(i) ?: continue
                    accs += AccountRow(
                        uid = a.optString("uid"),
                        authUid = a.optString("auth_uid"),
                        nickname = a.optString("nickname").ifBlank { "rcx" },
                        region = a.optString("region", "BD"),
                        level = a.optInt("level", 1),
                        exp = a.optInt("current_exp", a.optInt("exp", 0)),
                        gainedExp = a.optInt("gained_exp", 0),
                        matches = a.optInt("matches", 0),
                        status = a.optString("status", "OFFLINE"),
                        paused = a.optBoolean("is_paused", false),
                        groupId = a.optString("group_id"),
                        clanId = a.optString("clan_id"),
                        likes = a.optInt("likes", 0),
                        activeMatches = a.optInt("active_matches", 0),
                        lastMatchTime = a.optString("last_match_time", "")
                    )
                }
            }
            val logs = mutableListOf<LogRow>()
            val larr = json.optJSONArray("logs")
            if (larr != null) {
                for (i in 0 until larr.length()) {
                    val l = larr.optJSONObject(i) ?: continue
                    logs += LogRow(
                        time = l.optString("time"),
                        message = l.optString("message"),
                        level = l.optString("level", "info"),
                        epoch = l.optDouble("t", 0.0)
                    )
                }
            }
            val meta = json.optJSONObject("create_meta") ?: JSONObject()
            return StatsSnapshot(
                running = json.optBoolean("running", false),
                loaded = true,
                accounts = accs,
                logs = logs,
                totalAccounts = json.optInt("total_accounts", accs.size),
                totalOnline = json.optInt("total_online", 0),
                totalMatches = json.optInt("total_matches", 0),
                matchesStarted = json.optInt("total_matches_started", 0),
                activeMatches = json.optInt("total_active_matches", 0),
                gainedExp = json.optInt("total_gained_exp", 0),
                glory = json.optInt("total_glory", 0),
                uptimeSec = json.optInt("uptime", 0),
                expPerHour = json.optInt("exp_per_hour", 0),
                matchesPerHour = json.optInt("matches_per_hour", 0),
                creating = json.optBoolean("creating", false),
                createDone = meta.optInt("done", 0),
                createTotal = meta.optInt("total", 0),
                createStage = meta.optString("stage_text", ""),
                clans = json.optJSONObject("clans") ?: JSONObject(),
                error = json.optString("engine_error", "")
            )
        }
    }
}

/**
 * Live guard/automation state owned by EngineService (v2 features 1, 11,
 * 12, 13) and rendered by the Dashboard. All values are snapshots written
 * by the service's 5-second tick; the UI only reads.
 */
data class GuardInfo(
    val gloryTarget: Int = 0,          // 0 = no target this run
    val batteryGuardEnabled: Boolean = false,
    val batteryLevel: Int = -1,        // -1 = unknown
    val batteryCharging: Boolean = false,
    val batteryPaused: Boolean = false,
    val breakEnabled: Boolean = false,
    val breakPaused: Boolean = false,
    val nextBreakInSec: Int = -1,      // -1 = not scheduled / not running
    val breakEndsInSec: Int = -1       // valid while breakPaused
)

/** Single observable stats holder, refreshed by a poll loop in MainActivity
 *  and by EngineService's notification updater (same process). */
object EngineState {
    var stats by mutableStateOf(StatsSnapshot())
        private set

    var guard by mutableStateOf(GuardInfo())
        private set

    @Volatile
    var serviceRunning: Boolean = false

    fun refreshFrom(json: JSONObject) {
        stats = StatsSnapshot.from(json)
    }

    fun updateGuard(info: GuardInfo) {
        guard = info
    }
}

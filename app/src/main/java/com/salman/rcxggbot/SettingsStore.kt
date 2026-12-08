package com.salman.rcxggbot

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** A saved launch profile (v2 feature 27): one-tap setup on Home. */
data class BotProfile(
    val name: String,
    val mode: String,      // "4" | "8" | "load"
    val region: String,    // "BD" | "IND"
    val guildId: String,
    val gloryTarget: Int,  // 0 = no target
    val botName: String = ""  // nickname prefix; "" = engine default
)

/** Tiny SharedPreferences store for the Settings screen + v2 automation. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("rcx_settings", Context.MODE_PRIVATE)

    var defaultRegion: String
        get() = prefs.getString("default_region", "BD") ?: "BD"
        set(v) = prefs.edit().putString("default_region", v).apply()

    var defaultGuildId: String
        get() = prefs.getString("default_guild_id", "") ?: ""
        set(v) = prefs.edit().putString("default_guild_id", v).apply()

    /** Last-used bot name (nickname prefix) from Home / the generator.
     *  "" = leave empty and the engine uses its default "RCX_…" names.
     *  Also read by EngineService for auto-resume restarts. */
    var botName: String
        get() = prefs.getString("bot_name", "") ?: ""
        set(v) = prefs.edit().putString("bot_name", v).apply()

    var batteryPromptShown: Boolean
        get() = prefs.getBoolean("battery_prompt_shown", false)
        set(v) = prefs.edit().putBoolean("battery_prompt_shown", v).apply()

    /**
     * Which Private DNS hostname Salman marked as his pick in the DNS card:
     * "none" | "google" | "cloudflare". Reminder marker only — Android does
     * not let apps change the Private DNS setting itself, so the card copies
     * the hostname and opens the system settings page for him to paste it.
     */
    var selectedDns: String
        get() = prefs.getString("selected_dns", "none") ?: "none"
        set(v) = prefs.edit().putString("selected_dns", v).apply()

    // ------------------------------------------------------------------
    // v2: glory target + last start config (auto-resume / crash recovery)
    // ------------------------------------------------------------------

    /** Glory target of the most recent Start (0 = no target). */
    var lastGloryTarget: Int
        get() = prefs.getInt("last_glory_target", 0)
        set(v) = prefs.edit().putInt("last_glory_target", v).apply()

    /** True when the user wants the engine running (set on Start, cleared
     *  on an explicit Stop / target reached). Drives auto-resume. */
    var shouldRun: Boolean
        get() = prefs.getBoolean("should_run", false)
        set(v) = prefs.edit().putBoolean("should_run", v).apply()

    var lastMode: String
        get() = prefs.getString("last_mode", "") ?: ""
        set(v) = prefs.edit().putString("last_mode", v).apply()

    var lastRegion: String
        get() = prefs.getString("last_region", "BD") ?: "BD"
        set(v) = prefs.edit().putString("last_region", v).apply()

    var lastGuildId: String
        get() = prefs.getString("last_guild_id", "") ?: ""
        set(v) = prefs.edit().putString("last_guild_id", v).apply()

    /** Persist the full start config in one shot (called by EngineService). */
    fun saveLastStart(mode: String, region: String, guildId: String, gloryTarget: Int) {
        prefs.edit()
            .putString("last_mode", mode)
            .putString("last_region", region)
            .putString("last_guild_id", guildId)
            .putInt("last_glory_target", gloryTarget)
            .putBoolean("should_run", true)
            .apply()
    }

    // ------------------------------------------------------------------
    // v2: battery guard (feature 11) + break mode (feature 13)
    // ------------------------------------------------------------------

    var batteryGuardEnabled: Boolean
        get() = prefs.getBoolean("battery_guard_enabled", false)
        set(v) = prefs.edit().putBoolean("battery_guard_enabled", v).apply()

    var batteryThreshold: Int
        get() = prefs.getInt("battery_threshold", 20)
        set(v) = prefs.edit().putInt("battery_threshold", v).apply()

    var breakEnabled: Boolean
        get() = prefs.getBoolean("break_enabled", false)
        set(v) = prefs.edit().putBoolean("break_enabled", v).apply()

    var breakRunMinutes: Int
        get() = prefs.getInt("break_run_minutes", 50)
        set(v) = prefs.edit().putInt("break_run_minutes", v).apply()

    var breakLengthMinutes: Int
        get() = prefs.getInt("break_length_minutes", 10)
        set(v) = prefs.edit().putInt("break_length_minutes", v).apply()

    // ------------------------------------------------------------------
    // v2: setup wizard manual confirmations (feature 10)
    // ------------------------------------------------------------------

    var wizardAutostartConfirmed: Boolean
        get() = prefs.getBoolean("wizard_autostart_confirmed", false)
        set(v) = prefs.edit().putBoolean("wizard_autostart_confirmed", v).apply()

    var wizardBgDataConfirmed: Boolean
        get() = prefs.getBoolean("wizard_bgdata_confirmed", false)
        set(v) = prefs.edit().putBoolean("wizard_bgdata_confirmed", v).apply()

    // ------------------------------------------------------------------
    // v2: theme (feature 28) + guide hint (feature 34)
    // ------------------------------------------------------------------

    /** "cyan" | "green" | "purple" | "red" — see ui/RcxThemeChoice. */
    var themeChoice: String
        get() = prefs.getString("theme_choice", "cyan") ?: "cyan"
        set(v) = prefs.edit().putString("theme_choice", v).apply()

    var guideHintShown: Boolean
        get() = prefs.getBoolean("guide_hint_shown", false)
        set(v) = prefs.edit().putBoolean("guide_hint_shown", v).apply()

    // ------------------------------------------------------------------
    // v2: saved profiles (feature 27), stored as a JSON list
    // ------------------------------------------------------------------

    fun getProfiles(): List<BotProfile> {
        val raw = prefs.getString("profiles_json", "") ?: ""
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val name = o.optString("name").trim()
                if (name.isEmpty()) return@mapNotNull null
                BotProfile(
                    name = name,
                    mode = o.optString("mode", "4"),
                    region = o.optString("region", "BD"),
                    guildId = o.optString("guild", ""),
                    gloryTarget = o.optInt("target", 0),
                    // Profiles saved before the bot-name feature have no
                    // "botname" key — optString defaults them to "".
                    botName = o.optString("botname", "")
                )
            }
        } catch (t: Throwable) {
            emptyList()
        }
    }

    fun saveProfiles(profiles: List<BotProfile>) {
        val arr = JSONArray()
        profiles.forEach { p ->
            arr.put(
                JSONObject()
                    .put("name", p.name)
                    .put("mode", p.mode)
                    .put("region", p.region)
                    .put("guild", p.guildId)
                    .put("target", p.gloryTarget)
                    .put("botname", p.botName)
            )
        }
        prefs.edit().putString("profiles_json", arr.toString()).apply()
    }
}

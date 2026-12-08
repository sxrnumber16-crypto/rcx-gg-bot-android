package com.salman.rcxggbot

import android.content.Context

/** Tiny SharedPreferences store for the Settings screen. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("rcx_settings", Context.MODE_PRIVATE)

    var defaultRegion: String
        get() = prefs.getString("default_region", "BD") ?: "BD"
        set(v) = prefs.edit().putString("default_region", v).apply()

    var defaultGuildId: String
        get() = prefs.getString("default_guild_id", "") ?: ""
        set(v) = prefs.edit().putString("default_guild_id", v).apply()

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
}

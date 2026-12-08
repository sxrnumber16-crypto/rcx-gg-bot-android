package com.salman.rcxggbot.ui

import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.salman.rcxggbot.EngineState
import com.salman.rcxggbot.SettingsStore
import com.salman.rcxggbot.StateFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(notify: (String) -> Unit, goWizard: () -> Unit, goGuide: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { SettingsStore(context) }
    val scope = rememberCoroutineScope()
    val running = EngineState.stats.running || EngineState.serviceRunning

    var region by remember { mutableStateOf(settings.defaultRegion) }
    var guild by remember { mutableStateOf(settings.defaultGuildId) }
    var guildError by remember { mutableStateOf<String?>(null) }

    val pm = remember { context.getSystemService(PowerManager::class.java) }
    var batteryExempt by remember {
        mutableStateOf(pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false)
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        StateFiles.exportZip(context, out).getOrThrow()
                    } ?: throw IllegalStateException("Could not open the chosen file")
                }
            }
            notify(res.fold(
                onSuccess = { "State exported ($it files) — keep this ZIP safe, it contains your bot accounts" },
                onFailure = { "Export failed: ${it.message}" }
            ))
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (running) {
            notify("Stop the engine before importing state")
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        StateFiles.importZip(context, input).getOrThrow()
                    } ?: throw IllegalStateException("Could not open the chosen file")
                }
            }
            notify(res.fold(
                onSuccess = { "State imported ($it files restored)" },
                onFailure = { "Import failed: ${it.message}" }
            ))
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(RcxSpacing.page),
        verticalArrangement = Arrangement.spacedBy(RcxSpacing.cardGap)
    ) {
        // ---- Defaults ----
        NeonCard(accent = RcxCyan) {
            Column {
                SectionTitle("Defaults", RcxCyan)
                Spacer(Modifier.height(10.dp))
                Text("Default region", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(6.dp))
                NeonSegmented(listOf("BD", "IND"), region, { region = it }, Modifier.fillMaxWidth())
                Spacer(Modifier.height(12.dp))
                NeonField(
                    value = guild,
                    onValueChange = { guild = it.filter { c -> c.isDigit() }.take(12); guildError = null },
                    label = "Default Guild ID",
                    isError = guildError != null,
                    supportingText = guildError ?: "Pre-filled on Home and New Squad",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                NeonButton(
                    text = "SAVE DEFAULTS",
                    icon = Icons.Filled.Save,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        if (guild.isNotEmpty() && !guild.all { it.isDigit() }) {
                            guildError = "Guild ID must be numbers only"
                            return@NeonButton
                        }
                        settings.defaultRegion = region
                        settings.defaultGuildId = guild.trim()
                        notify("Defaults saved")
                    }
                )
            }
        }

        // ---- Saved profiles (feature 27) ----
        var profiles by remember { mutableStateOf(settings.getProfiles()) }
        NeonCard(accent = RcxCyan) {
            Column {
                SectionTitle("Saved profiles", RcxCyan)
                Spacer(Modifier.height(10.dp))
                if (profiles.isEmpty()) {
                    Text(
                        "No profiles yet — create one from the Home tab with \"Save current as profile\".",
                        style = MaterialTheme.typography.bodyMedium, color = RcxText
                    )
                } else {
                    profiles.forEach { p ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(p.name, style = MaterialTheme.typography.titleMedium, color = RcxText)
                                Text(
                                    "Mode ${p.mode.uppercase()} · ${p.region}" +
                                        (if (p.guildId.isNotBlank()) " · Guild ${p.guildId}" else "") +
                                        (if (p.gloryTarget > 0) " · Target ${p.gloryTarget}" else ""),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            GhostButton(
                                text = "Delete",
                                icon = Icons.Filled.Delete,
                                accent = RcxRed,
                                modifier = Modifier.width(104.dp),
                                onClick = {
                                    profiles = profiles.filter { it.name != p.name }
                                    settings.saveProfiles(profiles)
                                    notify("Profile deleted: ${p.name}")
                                }
                            )
                        }
                    }
                }
            }
        }

        // ---- Automation: battery guard + break mode (features 11 + 13) ----
        var guardEnabled by remember { mutableStateOf(settings.batteryGuardEnabled) }
        var threshold by remember { mutableStateOf(settings.batteryThreshold.toString()) }
        var breakEnabled by remember { mutableStateOf(settings.breakEnabled) }
        var breakRun by remember { mutableStateOf(settings.breakRunMinutes.toString()) }
        var breakLen by remember { mutableStateOf(settings.breakLengthMinutes.toString()) }
        NeonCard(accent = RcxEmerald) {
            Column {
                SectionTitle("Automation guards", RcxEmerald)
                Spacer(Modifier.height(10.dp))
                NeonSwitchRow(
                    title = "Battery guard",
                    subtitle = "Pause all bots at low battery (not charging); resume on charge or recovery",
                    checked = guardEnabled,
                    accent = RcxEmerald,
                    onCheckedChange = {
                        guardEnabled = it
                        settings.batteryGuardEnabled = it
                        notify(if (it) "Battery guard ON" else "Battery guard OFF")
                    }
                )
                if (guardEnabled) {
                    Spacer(Modifier.height(8.dp))
                    Text("Pause at battery %", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(6.dp))
                    NeonSegmented(
                        listOf("10", "15", "20", "25", "30"), threshold,
                        { threshold = it; settings.batteryThreshold = it.toIntOrNull() ?: 20 },
                        Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.height(14.dp))
                NeonSwitchRow(
                    title = "Break mode",
                    subtitle = "Pause all bots for a break after each run interval",
                    checked = breakEnabled,
                    accent = RcxEmerald,
                    onCheckedChange = {
                        breakEnabled = it
                        settings.breakEnabled = it
                        notify(if (it) "Break mode ON" else "Break mode OFF")
                    }
                )
                if (breakEnabled) {
                    Spacer(Modifier.height(8.dp))
                    Text("Play for (minutes)", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(6.dp))
                    NeonSegmented(
                        listOf("30", "40", "50", "60"), breakRun,
                        { breakRun = it; settings.breakRunMinutes = it.toIntOrNull() ?: 50 },
                        Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("Break length (minutes)", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(6.dp))
                    NeonSegmented(
                        listOf("5", "10", "15", "20"), breakLen,
                        { breakLen = it; settings.breakLengthMinutes = it.toIntOrNull() ?: 10 },
                        Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "Tip: the SAFE preset on Home turns both guards on; AGGRESSIVE turns both off.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        // ---- Appearance: theme picker (feature 28) ----
        var themeKey by remember { mutableStateOf(settings.themeChoice) }
        NeonCard(accent = RcxMagenta) {
            Column {
                SectionTitle("Theme", RcxMagenta)
                Spacer(Modifier.height(10.dp))
                RcxThemeChoice.entries.forEach { choice ->
                    val selected = themeKey == choice.key
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 5.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .size(26.dp)
                                .clip(androidx.compose.foundation.shape.CircleShape)
                                .background(choice.primary)
                                .border(
                                    2.dp,
                                    if (selected) RcxText else RcxBorder,
                                    androidx.compose.foundation.shape.CircleShape
                                )
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            choice.label,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (selected) RcxText else RcxMuted,
                            modifier = Modifier.weight(1f)
                        )
                        GhostButton(
                            text = if (selected) "ACTIVE" else "APPLY",
                            accent = choice.primary,
                            enabled = !selected,
                            modifier = Modifier.width(104.dp),
                            onClick = {
                                themeKey = choice.key
                                settings.themeChoice = choice.key
                                RcxThemeState.choice = choice
                                notify("Theme applied: ${choice.label}")
                            }
                        )
                    }
                }
            }
        }

        // ---- Help: setup wizard + Bangla guide (features 10 + 34) ----
        NeonCard(accent = RcxCyan) {
            Column {
                SectionTitle("Help & setup", RcxCyan)
                Spacer(Modifier.height(10.dp))
                GhostButton(
                    text = "PHONE SETUP WIZARD",
                    accent = RcxCyan,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = goWizard
                )
                Spacer(Modifier.height(10.dp))
                GhostButton(
                    text = "বাংলা গাইড (BANGLA GUIDE)",
                    accent = RcxMagenta,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = goGuide
                )
            }
        }

        // ---- Private DNS (required by the original RCX setup) ----
        DnsCard(notify)

        // ---- Battery / background run ----
        NeonCard(accent = if (batteryExempt) RcxEmerald else RcxAmber) {
            Column {
                SectionTitle("Background run", RcxAmber)
                Spacer(Modifier.height(10.dp))
                Text(
                    if (batteryExempt)
                        "Battery optimisation is OFF for RCX GG Bot — the engine can run for hours with the screen off."
                    else
                        "Android may kill the engine to save battery. Allow unrestricted background use so the bots keep playing.",
                    style = MaterialTheme.typography.bodyMedium, color = RcxText
                )
                Spacer(Modifier.height(12.dp))
                GhostButton(
                    text = if (batteryExempt) "BATTERY EXEMPTION ACTIVE" else "ALLOW BACKGROUND RUN",
                    icon = Icons.Filled.BatteryChargingFull,
                    accent = if (batteryExempt) RcxEmerald else RcxAmber,
                    enabled = !batteryExempt,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        try {
                            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                data = Uri.parse("package:${context.packageName}")
                            }
                            context.startActivity(intent)
                        } catch (t: Throwable) {
                            try {
                                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                            } catch (t2: Throwable) {
                                notify("Could not open battery settings: ${t2.message}")
                            }
                        }
                    }
                )
                Spacer(Modifier.height(8.dp))
                GhostButton(
                    text = "RE-CHECK STATUS",
                    accent = RcxCyan,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        batteryExempt = pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
                        notify(if (batteryExempt) "Exemption is active" else "Exemption not active yet")
                    }
                )
            }
        }

        // ---- State backup ----
        NeonCard(accent = RcxMagenta) {
            Column {
                SectionTitle("Bot state backup", RcxMagenta)
                Spacer(Modifier.height(10.dp))
                Text(
                    "Your bot fleet lives in ${StateFiles.STATE_JSONS.size} JSON files (accounts, devices, glory, clan history…). Export them before changing phones; import restores everything.",
                    style = MaterialTheme.typography.bodyMedium, color = RcxText
                )
                Spacer(Modifier.height(12.dp))
                NeonButton(
                    text = "EXPORT STATE (.ZIP)",
                    icon = Icons.Filled.FileUpload,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { exportLauncher.launch("rcx_state_export.zip") }
                )
                Spacer(Modifier.height(10.dp))
                GhostButton(
                    text = "IMPORT STATE (.ZIP)",
                    icon = Icons.Filled.FileDownload,
                    accent = RcxMagenta,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        if (running) notify("Stop the engine before importing state")
                        else importLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
                    }
                )
            }
        }

        // ---- About ----
        NeonCard(accent = RcxSlate) {
            Column {
                SectionTitle("About", RcxSlate)
                Spacer(Modifier.height(10.dp))
                Text(
                    "RCX GG Bot v2.0.0 · com.salman.rcxggbot\n" +
                        "The original RCX BR Rank Glory engine (Python) running inside the app — " +
                        "same accounts, same squads, same glory. No Termux, no terminal.",
                    style = MaterialTheme.typography.bodyMedium, color = RcxText
                )
            }
        }
    }
}

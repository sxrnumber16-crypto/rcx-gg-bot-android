package com.salman.rcxggbot.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.salman.rcxggbot.BotProfile
import com.salman.rcxggbot.EngineService
import com.salman.rcxggbot.EngineState
import com.salman.rcxggbot.SettingsStore

@Composable
private fun ModeCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    selected: Boolean,
    onClick: () -> Unit
) {
    val borderAlpha by animateFloatAsState(if (selected) 0.95f else 0.25f, tween(200), label = "modeBorder")
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RcxRadius.medium)
            .background(if (selected) accent.copy(alpha = 0.10f) else RcxSurface)
            .border(1.5.dp, accent.copy(alpha = borderAlpha), RcxRadius.medium)
            .clickable { onClick() }
            .padding(RcxSpacing.m),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(42.dp).clip(RcxRadius.field).background(accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) { Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(23.dp)) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = RcxText)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
        Box(
            Modifier.size(20.dp).clip(RcxRadius.pill)
                .border(2.dp, accent, RcxRadius.pill)
                .background(if (selected) accent else Color.Transparent)
        )
    }
}

@Composable
private fun ProfileChip(
    name: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val borderAlpha by animateFloatAsState(if (selected) 0.95f else 0.3f, tween(200), label = "profileBorder")
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .clip(RcxRadius.pill)
            .background(if (selected) RcxCyan.copy(alpha = 0.14f) else RcxSurface)
            .border(1.5.dp, RcxCyan.copy(alpha = borderAlpha), RcxRadius.pill)
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            name,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) RcxCyan else RcxMuted,
            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold
        )
    }
}

@Composable
fun HomeScreen(
    notify: (String) -> Unit,
    goDashboard: () -> Unit,
    goSettings: () -> Unit,
    goWizard: () -> Unit,
    goGuide: () -> Unit
) {
    val context = LocalContext.current
    val settings = remember { SettingsStore(context) }
    val stats = EngineState.stats
    val running = stats.running || EngineState.serviceRunning

    var mode by rememberSaveable { mutableStateOf("4") }
    var region by rememberSaveable { mutableStateOf(settings.defaultRegion) }
    var guild by rememberSaveable { mutableStateOf(settings.defaultGuildId) }
    var guildError by remember { mutableStateOf<String?>(null) }
    var botName by rememberSaveable { mutableStateOf(settings.botName) }
    var botNameError by remember { mutableStateOf<String?>(null) }
    var gloryTarget by rememberSaveable {
        mutableStateOf(if (settings.lastGloryTarget > 0) settings.lastGloryTarget.toString() else "")
    }

    // Feature 15 preset state — reflects the REAL guard/break toggles.
    var guardOn by remember { mutableStateOf(settings.batteryGuardEnabled) }
    var breakOn by remember { mutableStateOf(settings.breakEnabled) }
    val presetLabel = when {
        guardOn && breakOn -> "SAFE"
        !guardOn && !breakOn -> "AGGRESSIVE"
        else -> "CUSTOM"
    }

    // Feature 27 profiles.
    var profiles by remember { mutableStateOf(settings.getProfiles()) }
    var selectedProfile by remember { mutableStateOf<String?>(null) }
    var showSaveProfile by remember { mutableStateOf(false) }

    // Feature 34 first-run guide hint.
    var showGuideHint by remember { mutableStateOf(!settings.guideHintShown) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(RcxSpacing.page),
        verticalArrangement = Arrangement.spacedBy(RcxSpacing.cardGap)
    ) {
        // ---- First-run Bangla guide hint (feature 34) ----
        if (showGuideHint) {
            NeonCard(accent = RcxMagenta) {
                Column {
                    Text("নতুন এখানে?", style = MaterialTheme.typography.titleMedium, color = RcxText)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "বাংলা গাইডে ধাপে ধাপে সব বোঝানো আছে — DNS বসানো থেকে বট চালানো পর্যন্ত।",
                        style = MaterialTheme.typography.bodySmall, color = RcxText
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostButton(
                            text = "গাইড দেখুন",
                            accent = RcxMagenta,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                settings.guideHintShown = true
                                showGuideHint = false
                                goGuide()
                            }
                        )
                        GhostButton(
                            text = "বন্ধ করুন",
                            accent = RcxMuted,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                settings.guideHintShown = true
                                showGuideHint = false
                            }
                        )
                    }
                }
            }
        }

        // ---- Engine status banner ----
        NeonCard(accent = if (running) RcxEmerald else RcxSlate) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PulseDot(live = running, size = 12)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (running) "ENGINE ONLINE" else "ENGINE OFFLINE",
                        style = MaterialTheme.typography.titleMedium,
                        color = if (running) RcxEmerald else RcxMuted
                    )
                    Text(
                        if (running) "${stats.totalOnline}/${stats.totalAccounts} bots online · Glory ${stats.glory}"
                        else "Pick a launch mode and hit start — no terminal needed.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        // ---- Saved profiles (feature 27) ----
        SectionTitle("Saved profiles", RcxCyan)
        if (profiles.isEmpty()) {
            Text(
                "No profiles yet. Set up a run below, then save it as a profile for one-tap launches.",
                style = MaterialTheme.typography.bodySmall
            )
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                profiles.forEach { p ->
                    ProfileChip(p.name, selectedProfile == p.name) {
                        mode = p.mode
                        region = p.region
                        guild = p.guildId
                        botName = p.botName
                        gloryTarget = if (p.gloryTarget > 0) p.gloryTarget.toString() else ""
                        selectedProfile = p.name
                        notify("Profile applied: ${p.name}")
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton(
                text = "Save current as profile",
                icon = Icons.Filled.Save,
                accent = RcxCyan,
                modifier = Modifier.weight(1f),
                onClick = { showSaveProfile = true }
            )
            if (selectedProfile != null) {
                GhostButton(
                    text = "Delete profile",
                    icon = Icons.Filled.Delete,
                    accent = RcxRed,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val name = selectedProfile
                        profiles = profiles.filter { it.name != name }
                        settings.saveProfiles(profiles)
                        selectedProfile = null
                        notify("Profile deleted: $name")
                    }
                )
            }
        }

        // ---- Launch mode ----
        SectionTitle("Launch mode")
        ModeCard(
            "1 Squad — 4 Bots", "Create 4 fresh verified guest accounts",
            Icons.Filled.Groups, RcxCyan, mode == "4"
        ) { mode = "4"; selectedProfile = null }
        ModeCard(
            "2 Squads — 8 Bots", "Create 8 fresh verified guest accounts",
            Icons.Filled.Groups, RcxMagenta, mode == "8"
        ) { mode = "8"; selectedProfile = null }
        ModeCard(
            "Load Saved Accounts", "Restart the bots already saved on this phone",
            Icons.Filled.History, RcxAmber, mode == "load"
        ) { mode = "load"; selectedProfile = null }

        // ---- Region + guild (only relevant when creating) ----
        AnimatedVisibility(visible = mode != "load", enter = fadeIn(), exit = fadeOut()) {
            Column(verticalArrangement = Arrangement.spacedBy(RcxSpacing.cardGap)) {
                SectionTitle("Server region", RcxMagenta)
                NeonSegmented(listOf("BD", "IND"), region, { region = it }, Modifier.fillMaxWidth())
                NeonField(
                    value = guild,
                    onValueChange = { v ->
                        guild = v.filter { it.isDigit() }.take(12)
                        guildError = null
                    },
                    label = "Guild ID (optional)",
                    isError = guildError != null,
                    supportingText = guildError ?: "Empty = bots skip guild auto-join",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                NeonField(
                    value = botName,
                    onValueChange = { v ->
                        botName = v.take(16)
                        botNameError = null
                    },
                    label = "Bot name (optional)",
                    isError = botNameError != null,
                    supportingText = botNameError
                        ?: "New bots will be named ${botName.trim().trim('_').ifEmpty { "RCX" }}_123456 — leave empty for the default: RCX_123456",
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // ---- Glory target (feature 1) ----
        NeonField(
            value = gloryTarget,
            onValueChange = { v -> gloryTarget = v.filter { it.isDigit() }.take(7) },
            label = "Glory target (optional)",
            supportingText = "Empty = no target. When total glory reaches the target, the engine stops itself.",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth()
        )

        // ---- Safe / Aggressive preset (feature 15) ----
        NeonCard(accent = RcxMagenta) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        SectionTitle("Run preset", RcxMagenta)
                        Text(
                            "Current: $presetLabel",
                            style = MaterialTheme.typography.bodySmall,
                            color = when (presetLabel) {
                                "SAFE" -> RcxEmerald
                                "AGGRESSIVE" -> RcxRed
                                else -> RcxAmber
                            }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "SAFE = breaks + battery guard ON. AGGRESSIVE = both OFF, non-stop play. Changing a guard manually afterwards makes it CUSTOM.",
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton(
                        text = "SAFE",
                        accent = RcxEmerald,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            settings.batteryGuardEnabled = true
                            settings.breakEnabled = true
                            guardOn = true; breakOn = true
                            notify("SAFE preset applied — breaks + battery guard ON")
                        }
                    )
                    GhostButton(
                        text = "AGGRESSIVE",
                        accent = RcxRed,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            settings.batteryGuardEnabled = false
                            settings.breakEnabled = false
                            guardOn = false; breakOn = false
                            notify("AGGRESSIVE preset applied — guards OFF")
                        }
                    )
                }
            }
        }

        // ---- Creation progress (animated) ----
        AnimatedVisibility(visible = stats.creating, enter = fadeIn(), exit = fadeOut()) {
            NeonCard(accent = RcxMagenta) {
                Column {
                    Text("CREATING ACCOUNTS", style = MaterialTheme.typography.labelSmall, color = RcxMagenta)
                    Spacer(Modifier.height(8.dp))
                    val frac = if (stats.createTotal > 0)
                        (stats.createDone.toFloat() / stats.createTotal).coerceIn(0f, 1f) else 0f
                    val animated by animateFloatAsState(frac, tween(500), label = "createProgress")
                    LinearProgressIndicator(
                        progress = { animated },
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RcxRadius.extraSmall),
                        color = RcxMagenta,
                        trackColor = RcxSurfaceHi
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "${stats.createDone}/${stats.createTotal} · ${stats.createStage}",
                        style = MaterialTheme.typography.bodySmall, color = RcxText
                    )
                }
            }
        }

        // ---- Private DNS reminder (original setup requirement) ----
        DnsReminderRow(
            notify = notify,
            onOpenSettings = goSettings,
            modifier = Modifier.fillMaxWidth()
        )

        // ---- Health check (feature 9) ----
        HealthCheckCard(
            notify = notify,
            goSettings = goSettings,
            goWizard = goWizard,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(2.dp))

        // ---- Primary action: fixed, prominent, full-width ----
        if (!running) {
            NeonButton(
                text = when (mode) {
                    "8" -> "START ENGINE · 8 BOTS"
                    "load" -> "START ENGINE · SAVED ACCOUNTS"
                    else -> "START ENGINE · 4 BOTS"
                },
                icon = Icons.Filled.PlayArrow,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    if (mode != "load" && guild.isNotEmpty() && !guild.all { it.isDigit() }) {
                        guildError = "Guild ID must be numbers only"
                        return@NeonButton
                    }
                    val cleanBotName = botName.trim().trim('_')
                    if (mode != "load" && cleanBotName.isNotEmpty() &&
                        (cleanBotName.length > 10 ||
                            !cleanBotName.all { it.isLetterOrDigit() || it == '_' })
                    ) {
                        botNameError = "Max 10 characters — letters, numbers and _ only"
                        return@NeonButton
                    }
                    settings.botName = botName
                    EngineService.start(
                        context, mode, region, guild.trim(),
                        gloryTarget.toIntOrNull() ?: 0,
                        botName = botName.trim()
                    )
                    notify("Engine starting…")
                    goDashboard()
                }
            )
        } else {
            NeonButton(
                text = "STOP ENGINE",
                icon = Icons.Filled.Stop,
                danger = true,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    EngineService.stop(context)
                    notify("Stopping engine…")
                }
            )
        }
        Text(
            "The engine runs in the background with a live notification — you can close the app screen and the bots keep playing.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }

    // ---- Save profile dialog (feature 27) ----
    if (showSaveProfile) {
        var name by remember { mutableStateOf("") }
        var dlgError by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showSaveProfile = false },
            containerColor = RcxSurface,
            title = { Text("Save as profile", color = RcxText) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Saves the current setup: mode ${mode.uppercase()} · region $region" +
                            (if (guild.isNotBlank()) " · guild $guild" else "") +
                            (if (botName.isNotBlank()) " · bot name ${botName.trim()}" else "") +
                            (if (gloryTarget.isNotBlank()) " · target $gloryTarget" else ""),
                        style = MaterialTheme.typography.bodySmall
                    )
                    NeonField(
                        value = name,
                        onValueChange = { name = it.take(30); dlgError = null },
                        label = "Profile name",
                        isError = dlgError != null,
                        supportingText = dlgError,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val n = name.trim()
                    if (n.isEmpty()) {
                        dlgError = "Give the profile a name"
                        return@TextButton
                    }
                    val p = BotProfile(
                        name = n, mode = mode, region = region,
                        guildId = guild.trim(), gloryTarget = gloryTarget.toIntOrNull() ?: 0,
                        botName = botName.trim()
                    )
                    profiles = profiles.filter { it.name != n } + p
                    settings.saveProfiles(profiles)
                    selectedProfile = n
                    showSaveProfile = false
                    notify("Profile saved: $n")
                }) { Text("SAVE", color = RcxCyan) }
            },
            dismissButton = {
                TextButton(onClick = { showSaveProfile = false }) { Text("CANCEL", color = RcxMuted) }
            }
        )
    }
}

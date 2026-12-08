package com.salman.rcxggbot.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) accent.copy(alpha = 0.10f) else RcxSurface)
            .border(1.5.dp, accent.copy(alpha = borderAlpha), RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) { Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(23.dp)) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = RcxText)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
        Box(
            Modifier.size(20.dp).clip(RoundedCornerShape(50))
                .border(2.dp, accent, RoundedCornerShape(50))
                .background(if (selected) accent else Color.Transparent)
        )
    }
}

@Composable
fun HomeScreen(notify: (String) -> Unit, goDashboard: () -> Unit, goSettings: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { SettingsStore(context) }
    val stats = EngineState.stats
    val running = stats.running || EngineState.serviceRunning

    var mode by rememberSaveable { mutableStateOf("4") }
    var region by rememberSaveable { mutableStateOf(settings.defaultRegion) }
    var guild by rememberSaveable { mutableStateOf(settings.defaultGuildId) }
    var guildError by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(RcxSpacing.page),
        verticalArrangement = Arrangement.spacedBy(RcxSpacing.cardGap)
    ) {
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

        // ---- Launch mode ----
        SectionTitle("Launch mode")
        ModeCard(
            "1 Squad — 4 Bots", "Create 4 fresh verified guest accounts",
            Icons.Filled.Groups, RcxCyan, mode == "4"
        ) { mode = "4" }
        ModeCard(
            "2 Squads — 8 Bots", "Create 8 fresh verified guest accounts",
            Icons.Filled.Groups, RcxMagenta, mode == "8"
        ) { mode = "8" }
        ModeCard(
            "Load Saved Accounts", "Restart the bots already saved on this phone",
            Icons.Filled.History, RcxAmber, mode == "load"
        ) { mode = "load" }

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
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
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
                    EngineService.start(context, mode, region, guild.trim())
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
}

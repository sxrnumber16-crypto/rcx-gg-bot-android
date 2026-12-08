package com.salman.rcxggbot.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salman.rcxggbot.EngineService
import com.salman.rcxggbot.EngineState
import com.salman.rcxggbot.PythonBridge
import com.salman.rcxggbot.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun levelColor(level: String): Color = when (level.lowercase()) {
    "error" -> RcxRed
    "warning", "warn" -> RcxAmber
    "success", "ok" -> RcxEmerald
    else -> RcxCyan
}

@Composable
fun DashboardScreen(notify: (String) -> Unit) {
    val context = LocalContext.current
    val stats = EngineState.stats
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    // Auto-scroll the live log to the newest line.
    LaunchedEffect(stats.logs.size) {
        if (stats.logs.isNotEmpty()) {
            listState.animateScrollToItem(stats.logs.size - 1)
        }
    }

    Column(
        Modifier.fillMaxSize().padding(horizontal = RcxSpacing.page, vertical = RcxSpacing.page),
        verticalArrangement = Arrangement.spacedBy(RcxSpacing.cardGap)
    ) {
        // ---- Engine error banner ----
        AnimatedVisibility(visible = stats.error.isNotBlank(), enter = fadeIn(), exit = fadeOut()) {
            NeonCard(accent = RcxRed) {
                Column {
                    Text("ENGINE ERROR", style = MaterialTheme.typography.labelSmall, color = RcxRed)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stats.error.takeLast(400),
                        style = MaterialTheme.typography.bodySmall,
                        color = RcxText,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        // ---- Stat grid (2 x 3, even alignment on every screen size) ----
        Row(horizontalArrangement = Arrangement.spacedBy(RcxSpacing.cardGap), modifier = Modifier.fillMaxWidth()) {
            StatCard("Bots online", stats.totalOnline, Icons.Filled.Groups, RcxEmerald, Modifier.weight(1f))
            StatCard("Matches", stats.totalMatches, Icons.Filled.SportsEsports, RcxMagenta, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(RcxSpacing.cardGap), modifier = Modifier.fillMaxWidth()) {
            StatCard("Glory", stats.glory, Icons.Filled.EmojiEvents, RcxAmber, Modifier.weight(1f))
            StatCard("EXP gained", stats.gainedExp, Icons.Filled.Bolt, RcxCyan, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(RcxSpacing.cardGap), modifier = Modifier.fillMaxWidth()) {
            StatCard("EXP / hour", stats.expPerHour, Icons.Filled.Speed, RcxCyan, Modifier.weight(1f))
            StatCard("Uptime (min)", stats.uptimeSec / 60, Icons.Filled.Timer, RcxMagenta, Modifier.weight(1f))
        }

        // ---- Glory target progress (feature 1) ----
        val settings = remember { SettingsStore(context) }
        val guard = EngineState.guard
        val target = if (guard.gloryTarget > 0) guard.gloryTarget else settings.lastGloryTarget
        if (target > 0) {
            NeonCard(accent = RcxAmber) {
                Column {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        SectionTitle("Glory target", RcxAmber)
                        Spacer(Modifier.weight(1f))
                        Text(
                            "${stats.glory} / $target",
                            style = MaterialTheme.typography.titleMedium,
                            color = RcxText, fontWeight = FontWeight.ExtraBold
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    val frac = (stats.glory.toFloat() / target).coerceIn(0f, 1f)
                    val animated by animateFloatAsState(frac, tween(600), label = "targetProgress")
                    LinearProgressIndicator(
                        progress = { animated },
                        modifier = Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(5.dp)),
                        color = RcxAmber, trackColor = RcxSurfaceHi
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (stats.glory >= target) "Target reached — engine stops automatically."
                        else "${target - stats.glory} glory to go · the engine stops itself at the target",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        // ---- Guard status (features 11 + 13) ----
        if (guard.batteryGuardEnabled || guard.breakEnabled) {
            NeonCard(accent = if (guard.batteryPaused || guard.breakPaused) RcxAmber else RcxCyan) {
                Column {
                    SectionTitle("Automation guards", RcxCyan)
                    Spacer(Modifier.height(8.dp))
                    if (guard.batteryGuardEnabled) {
                        Text(
                            "Battery guard: " + when {
                                guard.batteryPaused -> "PAUSED — battery ${guard.batteryLevel}% " +
                                    if (guard.batteryCharging) "(charging)" else "(not charging)"
                                guard.batteryLevel >= 0 -> "watching · battery ${guard.batteryLevel}%" +
                                    if (guard.batteryCharging) " · charging" else ""
                                else -> "watching"
                            },
                            style = MaterialTheme.typography.bodyMedium, color = RcxText
                        )
                    }
                    if (guard.breakEnabled) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Break mode: " + when {
                                guard.breakPaused -> "ON BREAK — resumes in " +
                                    EngineService.formatUptime(guard.breakEndsInSec.coerceAtLeast(0))
                                guard.nextBreakInSec >= 0 -> "next break in " +
                                    EngineService.formatUptime(guard.nextBreakInSec)
                                else -> "armed"
                            },
                            style = MaterialTheme.typography.bodyMedium, color = RcxText
                        )
                    }
                }
            }
        }

        // ---- Creation progress ----
        AnimatedVisibility(visible = stats.creating, enter = fadeIn(), exit = fadeOut()) {
            NeonCard(accent = RcxMagenta) {
                Column {
                    Text(
                        "CREATING ACCOUNTS · ${stats.createDone}/${stats.createTotal}",
                        style = MaterialTheme.typography.labelSmall, color = RcxMagenta
                    )
                    Spacer(Modifier.height(8.dp))
                    val frac = if (stats.createTotal > 0)
                        (stats.createDone.toFloat() / stats.createTotal).coerceIn(0f, 1f) else 0f
                    val animated by animateFloatAsState(frac, tween(500), label = "dashCreateProgress")
                    LinearProgressIndicator(
                        progress = { animated },
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                        color = RcxMagenta, trackColor = RcxSurfaceHi
                    )
                    if (stats.createStage.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(stats.createStage, style = MaterialTheme.typography.bodySmall, color = RcxText)
                    }
                }
            }
        }

        // ---- Live log header + actions ----
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            SectionTitle("Live feed", RcxEmerald)
            Spacer(Modifier.weight(1f))
            GhostButton(
                text = "Clear",
                icon = Icons.Filled.ClearAll,
                accent = RcxMuted,
                modifier = Modifier.width(104.dp),
                onClick = {
                    scope.launch {
                        val res = withContext(Dispatchers.IO) { PythonBridge.clearLogs() }
                        notify(if (res.optBoolean("ok", false)) "Logs cleared" else "Clear failed: ${res.optString("error")}")
                    }
                }
            )
            Spacer(Modifier.width(8.dp))
            GhostButton(
                text = "Stop",
                icon = Icons.Filled.Stop,
                accent = RcxRed,
                enabled = stats.running || EngineState.serviceRunning,
                modifier = Modifier.width(104.dp),
                onClick = {
                    EngineService.stop(context)
                    notify("Stopping engine…")
                }
            )
        }

        // ---- Live log ----
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(16.dp))
                .background(RcxSurface)
                .padding(10.dp)
        ) {
            if (stats.logs.isEmpty()) {
                Text(
                    "No log lines yet. Start the engine from the Home tab.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(6.dp)
                )
            } else {
                LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    itemsIndexed(stats.logs) { _, row ->
                        Row {
                            Box(
                                Modifier
                                    .padding(top = 5.dp)
                                    .width(6.dp).height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(levelColor(row.level))
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                row.time,
                                fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = RcxSlate,
                                modifier = Modifier.padding(top = 1.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                row.message,
                                fontFamily = FontFamily.Monospace, fontSize = 11.5.sp,
                                color = RcxText, lineHeight = 15.sp
                            )
                        }
                    }
                }
            }
        }
        Text(
            "Session: ${EngineService.formatUptime(stats.uptimeSec)} · Matches started ${stats.matchesStarted} · Active now ${stats.activeMatches}",
            style = MaterialTheme.typography.bodySmall
        )
    }
}

package com.salman.rcxggbot.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.salman.rcxggbot.EngineState
import com.salman.rcxggbot.PythonBridge
import com.salman.rcxggbot.SettingsStore
import com.salman.rcxggbot.StateFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Composable
fun ClanScreen(notify: (String) -> Unit) {
    val context = LocalContext.current
    val settings = remember { SettingsStore(context) }
    val stats = EngineState.stats
    val scope = rememberCoroutineScope()

    var guildId by remember {
        mutableStateOf(
            settings.defaultGuildId.ifBlank {
                StateFiles.savedClanId(context).ifBlank {
                    stats.clans.keys().asSequence().firstOrNull() ?: ""
                }
            }
        )
    }
    var region by remember { mutableStateOf(settings.defaultRegion) }
    var clan by remember { mutableStateOf<JSONObject?>(null) }
    var loading by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }

    fun load() {
        val gid = guildId.trim()
        if (gid.isEmpty() || !gid.all { it.isDigit() }) {
            loadError = "Enter a numeric Guild ID first"
            return
        }
        loading = true
        loadError = null
        scope.launch {
            val res = withContext(Dispatchers.IO) { PythonBridge.getClan(gid, region) }
            loading = false
            if (res.optBoolean("ok", false)) {
                clan = res.optJSONObject("clan")
            } else {
                loadError = res.optString("error", "Could not load guild info")
            }
        }
    }

    // Auto-load once if we already know a guild id.
    LaunchedEffect(Unit) { if (guildId.isNotBlank() && clan == null) load() }

    val totalGlory = clan?.optInt("total_glory", 0) ?: 0
    val animatedGlory by animateFloatAsState(totalGlory.toFloat(), tween(700), label = "gloryCount")

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(RcxSpacing.page),
        verticalArrangement = Arrangement.spacedBy(RcxSpacing.cardGap)
    ) {
        // ---- v3: your guilds (same live name/level as the Home wizard) ----
        if (stats.guilds.isNotEmpty()) {
            SectionTitle("Your guilds", RcxMagenta)
            stats.guilds.forEach { g -> GuildSummaryRow(g) }
        }

        // ---- Lookup controls ----
        NeonCard(accent = RcxCyan) {
            Column {
                SectionTitle("Guild lookup", RcxCyan)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NeonField(
                        value = guildId,
                        onValueChange = { guildId = it.filter { c -> c.isDigit() }.take(12); loadError = null },
                        label = "Guild ID",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    Box(Modifier.width(130.dp).padding(top = 4.dp)) {
                        NeonSegmented(listOf("BD", "IND"), region, { region = it }, Modifier.fillMaxWidth())
                    }
                }
                if (loadError != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(loadError!!, color = RcxRed, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(12.dp))
                NeonButton(
                    text = if (loading) "LOADING…" else "LOAD GUILD INFO",
                    icon = Icons.Filled.Refresh,
                    enabled = !loading,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { load() }
                )
            }
        }

        // ---- Big glory counter (the headline metric) ----
        NeonCard(accent = RcxAmber) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Icon(
                        Icons.Filled.EmojiEvents, contentDescription = null,
                        tint = RcxAmber, modifier = Modifier.height(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("TOTAL GLORY", style = MaterialTheme.typography.labelSmall, color = RcxAmber)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    animatedGlory.toInt().toString(),
                    style = MaterialTheme.typography.displayMedium,
                    color = RcxText, fontWeight = FontWeight.Black
                )
                Text(
                    "Session counter: ${clan?.optInt("total_glory_counter", stats.glory) ?: stats.glory}",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        // ---- Guild details ----
        if (clan != null) {
            val c = clan!!
            NeonCard(accent = RcxMagenta) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Icon(
                            Icons.Filled.Shield, contentDescription = null, tint = RcxMagenta
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                c.optString("clan_name", "Guild"),
                                style = MaterialTheme.typography.titleLarge, color = RcxText
                            )
                            Text(
                                "ID ${c.optString("clan_id")} · Level ${c.optInt("level", 1)}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        StatusChip("LV ${c.optInt("level", 1)}")
                    }
                    // Honesty: the engine substitutes "Guild <id>" / level 1
                    // when the live fetch fails — never present that as real.
                    if (c.optString("clan_name") == "Guild ${c.optString("clan_id")}" &&
                        c.optInt("member_count", 0) == 0
                    ) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Live info could not be loaded (engine off, or no bot has logged in yet) — " +
                                "the name/level above are placeholders, not the guild's real values.",
                            style = MaterialTheme.typography.bodySmall, color = RcxAmber
                        )
                    }
                    if (c.optString("slogan").isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "“${c.optString("slogan")}”",
                            style = MaterialTheme.typography.bodyMedium, color = RcxMuted
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(RcxSpacing.cardGap), modifier = Modifier.fillMaxWidth()) {
                        StatCard("Members", c.optInt("member_count", 0), Icons.Filled.Groups, RcxCyan, Modifier.weight(1f))
                        StatCard("Weekly glory", c.optInt("weekly_glory", 0), Icons.AutoMirrored.Filled.TrendingUp, RcxEmerald, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(RcxSpacing.cardGap))
                    Row(horizontalArrangement = Arrangement.spacedBy(RcxSpacing.cardGap), modifier = Modifier.fillMaxWidth()) {
                        StatCard("Glory gained", c.optInt("total_gained", 0), Icons.Filled.EmojiEvents, RcxAmber, Modifier.weight(1f))
                        StatCard("Weekly gained", c.optInt("weekly_gained", 0), Icons.AutoMirrored.Filled.TrendingUp, RcxMagenta, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Captain UID: ${c.optLong("captain_uid", 0)} · Capacity: ${c.optInt("capacity", 0)}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            // ---- Glory history ----
            val history = c.optJSONArray("history")
            if (history != null && history.length() > 0) {
                SectionTitle("Glory history", RcxAmber)
                NeonCard(accent = RcxAmber) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (i in 0 until history.length()) {
                            val p = history.optJSONObject(i) ?: continue
                            val whenStr = p.optString("time", p.optString("ts", p.optString("timestamp", "")))
                            val tot = p.optInt("total_glory", p.optInt("total", 0))
                            val wk = p.optInt("weekly_glory", p.optInt("weekly", 0))
                            Row(Modifier.fillMaxWidth()) {
                                Text(
                                    whenStr.take(19).ifBlank { "—" },
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodySmall, color = RcxSlate,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    "Total $tot · Weekly $wk",
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodySmall, color = RcxText
                                )
                            }
                            if (i < history.length() - 1) {
                                Box(Modifier.fillMaxWidth().height(1.dp).background(RcxBorder.copy(alpha = 0.5f)))
                            }
                        }
                    }
                }
            }
        } else {
            NeonCard(accent = RcxSlate) {
                Text(
                    "No guild loaded yet. Enter the Guild ID above and tap Load — live info appears when the engine is running; saved history shows even when it is stopped.",
                    style = MaterialTheme.typography.bodyMedium, color = RcxMuted
                )
            }
        }

        // Spacer so the last card never hugs the bottom nav.
        Spacer(Modifier.height(4.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).clip(RoundedCornerShape(1.dp)).background(RcxBorder.copy(alpha = 0.35f)))
    }
}

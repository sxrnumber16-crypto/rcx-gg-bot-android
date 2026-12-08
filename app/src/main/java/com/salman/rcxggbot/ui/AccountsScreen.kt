package com.salman.rcxggbot.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.salman.rcxggbot.AccountRow
import com.salman.rcxggbot.EngineState
import com.salman.rcxggbot.PythonBridge
import com.salman.rcxggbot.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AccountsScreen(notify: (String) -> Unit) {
    val context = LocalContext.current
    val settings = remember { SettingsStore(context) }
    val stats = EngineState.stats
    val scope = rememberCoroutineScope()
    val running = stats.running || EngineState.serviceRunning

    var addUid by remember { mutableStateOf("") }
    var addPwd by remember { mutableStateOf("") }
    var addError by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<AccountRow?>(null) }
    var showSquadDialog by remember { mutableStateOf(false) }

    fun act(action: String, uid: String, label: String) {
        scope.launch {
            val res = withContext(Dispatchers.IO) { PythonBridge.accountAction(action, uid) }
            notify(
                if (res.optBoolean("ok", false) || res.optBoolean("status", "") == "ok") "$label done"
                else "$label failed: ${res.optString("error", "unknown error")}"
            )
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(RcxSpacing.page),
        verticalArrangement = Arrangement.spacedBy(RcxSpacing.cardGap)
    ) {
        // ---- Top actions: Pause all + New squad, evenly split ----
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(RcxSpacing.cardGap)) {
                GhostButton(
                    text = "Pause all",
                    icon = Icons.Filled.Pause,
                    accent = RcxAmber,
                    enabled = running && stats.accounts.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                    onClick = { act("pause_all", "", "Pause all") }
                )
                GhostButton(
                    text = "New squad",
                    icon = Icons.Filled.GroupAdd,
                    accent = RcxCyan,
                    enabled = running,
                    modifier = Modifier.weight(1f),
                    onClick = { showSquadDialog = true }
                )
            }
        }

        // ---- Add existing account ----
        item {
            NeonCard(accent = RcxCyan) {
                Column {
                    SectionTitle("Add existing account", RcxCyan)
                    Spacer(Modifier.height(10.dp))
                    NeonField(
                        value = addUid,
                        onValueChange = { addUid = it.filter { c -> c.isDigit() }.take(12); addError = null },
                        label = "Guest UID",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    NeonField(
                        value = addPwd,
                        onValueChange = { addPwd = it; addError = null },
                        label = "Password",
                        visualTransformation = PasswordVisualTransformation(),
                        isError = addError != null,
                        supportingText = addError,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(12.dp))
                    NeonButton(
                        text = "ADD & START BOT",
                        icon = Icons.Filled.Add,
                        enabled = running,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            if (addUid.isBlank() || addPwd.isBlank()) {
                                addError = "UID and password are both required"
                                return@NeonButton
                            }
                            val uid = addUid; val pwd = addPwd
                            scope.launch {
                                val res = withContext(Dispatchers.IO) { PythonBridge.addAccount(uid, pwd) }
                                if (res.optBoolean("ok", false)) {
                                    notify("Bot started for UID $uid")
                                    addUid = ""; addPwd = ""
                                } else {
                                    addError = res.optString("error", "Add failed")
                                }
                            }
                        }
                    )
                    if (!running) {
                        Spacer(Modifier.height(8.dp))
                        Text("Start the engine first (Home tab) — added accounts join the live session.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        item { SectionTitle("Bot accounts · ${stats.accounts.size}", RcxMagenta) }

        if (stats.accounts.isEmpty()) {
            item {
                NeonCard(accent = RcxSlate) {
                    Text(
                        "No bots yet. Create a squad from the Home tab, or add an existing account above.",
                        style = MaterialTheme.typography.bodyMedium, color = RcxMuted
                    )
                }
            }
        }

        items(stats.accounts, key = { it.uid + it.authUid }) { acc ->
            NeonCard(accent = if (acc.paused) RcxAmber else RcxEmerald) {
                Column {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        PulseDot(live = !acc.paused && acc.status.uppercase().contains("ONLINE"), size = 8)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(acc.nickname, style = MaterialTheme.typography.titleMedium, color = RcxText)
                            Text(
                                "UID ${acc.authUid.ifBlank { acc.uid }} · ${acc.region} · ${acc.groupId}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        StatusChip(if (acc.paused) "PAUSED" else acc.status)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Level ${acc.level} · EXP ${acc.exp} (+${acc.gainedExp}) · Matches ${acc.matches}" +
                            if (acc.clanId.isNotBlank()) " · Guild ${acc.clanId}" else "",
                        style = MaterialTheme.typography.bodySmall, color = RcxText
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostButton(
                            text = if (acc.paused) "Resume" else "Pause",
                            icon = if (acc.paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                            accent = RcxAmber,
                            modifier = Modifier.weight(1f),
                            onClick = { act(if (acc.paused) "resume" else "pause", acc.uid, if (acc.paused) "Resume" else "Pause") }
                        )
                        GhostButton(
                            text = "Restart",
                            icon = Icons.Filled.Refresh,
                            accent = RcxCyan,
                            enabled = running,
                            modifier = Modifier.weight(1f),
                            onClick = { act("restart", acc.uid, "Restart") }
                        )
                        GhostButton(
                            text = "Profile",
                            icon = Icons.Filled.Refresh,
                            accent = RcxMagenta,
                            enabled = running,
                            modifier = Modifier.weight(1f),
                            onClick = { act("refresh", acc.uid, "Profile refresh") }
                        )
                        GhostButton(
                            text = "Delete",
                            icon = Icons.Filled.Delete,
                            accent = RcxRed,
                            modifier = Modifier.weight(1f),
                            onClick = { deleteTarget = acc }
                        )
                    }
                }
            }
        }
    }

    // ---- Delete confirmation ----
    deleteTarget?.let { acc ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = RcxSurface,
            title = { Text("Delete this bot?", color = RcxText) },
            text = {
                Text(
                    "${acc.nickname} (UID ${acc.authUid.ifBlank { acc.uid }}) will be stopped and removed from saved accounts. This cannot be undone.",
                    color = RcxMuted
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    act("delete", acc.uid, "Delete")
                }) { Text("DELETE", color = RcxRed) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("CANCEL", color = RcxCyan) }
            }
        )
    }

    // ---- New squad dialog ----
    if (showSquadDialog) {
        var region by remember { mutableStateOf(settings.defaultRegion) }
        var guild by remember { mutableStateOf(settings.defaultGuildId) }
        var count by remember { mutableStateOf("4") }
        var dlgError by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showSquadDialog = false },
            containerColor = RcxSurface,
            title = { Text("New squad", color = RcxText) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    NeonSegmented(listOf("BD", "IND"), region, { region = it }, Modifier.fillMaxWidth())
                    NeonField(
                        value = guild,
                        onValueChange = { guild = it.filter { c -> c.isDigit() }.take(12); dlgError = null },
                        label = "Guild ID (optional)",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Bots in squad", style = MaterialTheme.typography.bodySmall)
                    NeonSegmented(listOf("1", "2", "3", "4"), count, { count = it }, Modifier.fillMaxWidth())
                    if (dlgError != null) Text(dlgError!!, color = RcxRed, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val g = guild.trim()
                    scope.launch {
                        val res = withContext(Dispatchers.IO) {
                            PythonBridge.createTeam(region, g, count.toIntOrNull() ?: 4)
                        }
                        if (res.optBoolean("ok", false)) {
                            notify("Creating a new squad of $count bot(s)…")
                            showSquadDialog = false
                        } else {
                            dlgError = res.optString("error", "Create failed")
                        }
                    }
                }) { Text("CREATE", color = RcxCyan) }
            },
            dismissButton = {
                TextButton(onClick = { showSquadDialog = false }) { Text("CANCEL", color = RcxMuted) }
            }
        )
    }
}

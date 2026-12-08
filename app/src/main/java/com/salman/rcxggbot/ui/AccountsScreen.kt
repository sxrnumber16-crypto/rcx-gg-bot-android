package com.salman.rcxggbot.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.draw.clip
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
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import kotlinx.coroutines.delay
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
    var showBulkDialog by remember { mutableStateOf(false) }

    fun act(action: String, uid: String, label: String) {
        scope.launch {
            val res = withContext(Dispatchers.IO) { PythonBridge.accountAction(action, uid) }
            notify(
                if (res.optBoolean("ok", false) || res.optString("status", "") == "ok") "$label done"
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
            Spacer(Modifier.height(10.dp))
            GhostButton(
                text = "Bulk add accounts",
                icon = Icons.Filled.GroupAdd,
                accent = RcxMagenta,
                enabled = running,
                modifier = Modifier.fillMaxWidth(),
                onClick = { showBulkDialog = true }
            )
            if (!running) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Bulk add joins the live session — start the engine first (Home tab).",
                    style = MaterialTheme.typography.bodySmall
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

        // ---- Account-only generator (feature 23) ----
        item {
            GeneratorCard(notify)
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
                    // Feature 7: per-bot performance — every value here is a
                    // real field of the engine's BotState account record.
                    Text(
                        "Level ${acc.level} · EXP ${acc.exp} (+${acc.gainedExp}) · Matches ${acc.matches} · Likes ${acc.likes}" +
                            if (acc.clanId.isNotBlank()) " · Guild ${acc.clanId}" else "",
                        style = MaterialTheme.typography.bodySmall, color = RcxText
                    )
                    if (acc.activeMatches > 0 || (acc.lastMatchTime.isNotBlank() && acc.lastMatchTime != "Ready")) {
                        Text(
                            "Active matches ${acc.activeMatches} · Last match ${acc.lastMatchTime}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (acc.exp > 0 && acc.gainedExp > 0) {
                        Spacer(Modifier.height(6.dp))
                        val frac = (acc.gainedExp.toFloat() / acc.exp).coerceIn(0f, 1f)
                        val animated by animateFloatAsState(
                            frac, tween(600), label = "botExpProgress"
                        )
                        LinearProgressIndicator(
                            progress = { animated },
                            modifier = Modifier.fillMaxWidth().height(6.dp)
                                .clip(RcxRadius.extraSmall),
                            color = RcxCyan, trackColor = RcxSurfaceHi
                        )
                        Text(
                            "Session EXP: +${acc.gainedExp} of ${acc.exp} total EXP earned by this bot",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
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

    // ---- Bulk add dialog (feature 24) ----
    if (showBulkDialog) {
        BulkAddDialog(
            notify = notify,
            onDismiss = { showBulkDialog = false }
        )
    }
}

// ---------------------------------------------------------------------------
// Feature 23: account-only generator. Registers fresh guest accounts via
// rcx_runner.generate_accounts_only (the wizard's own registration helpers)
// WITHOUT launching bot workers; results land in accounts.json and are
// listed here with copy / copy-all / export-.txt.
// ---------------------------------------------------------------------------

private data class GenAccount(val uid: String, val password: String, val name: String, val region: String)

@Composable
private fun GeneratorCard(notify: (String) -> Unit) {
    val context = LocalContext.current
    val settings = remember { SettingsStore(context) }
    val scope = rememberCoroutineScope()

    var count by remember { mutableStateOf("4") }
    var region by remember { mutableStateOf(settings.defaultRegion) }
    var botName by remember { mutableStateOf(settings.botName) }
    var active by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(0) }
    var total by remember { mutableStateOf(0) }
    var stage by remember { mutableStateOf("") }
    var genError by remember { mutableStateOf<String?>(null) }
    var generated by remember { mutableStateOf<List<GenAccount>>(emptyList()) }

    var pendingExport by remember { mutableStateOf("") }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri: android.net.Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = pendingExport
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(text.toByteArray(Charsets.UTF_8))
                    } ?: throw IllegalStateException("Could not open the chosen file")
                }
            }
            notify(res.fold(
                onSuccess = { "Accounts exported (.txt)" },
                onFailure = { "Export failed: ${it.message}" }
            ))
        }
    }

    // Poll generation progress while active.
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        while (true) {
            val st = withContext(Dispatchers.IO) { PythonBridge.getGenerateStatus() }
            done = st.optInt("done", 0)
            total = st.optInt("total", 0)
            stage = st.optString("stage_text", "")
            val err = st.optString("error", "")
            if (err.isNotBlank()) genError = err
            val arr = st.optJSONArray("accounts")
            if (arr != null && arr.length() > 0) {
                generated = (0 until arr.length()).mapNotNull { i ->
                    val a = arr.optJSONObject(i) ?: return@mapNotNull null
                    GenAccount(
                        uid = a.optString("uid"), password = a.optString("password"),
                        name = a.optString("name"), region = a.optString("region", region)
                    )
                }.filter { it.uid.isNotBlank() }
            }
            if (!st.optBoolean("active", false)) {
                active = false
                if (generated.isNotEmpty()) notify("Generated ${generated.size} account(s) — saved, not launched")
                break
            }
            delay(1500)
        }
    }

    NeonCard(accent = RcxMagenta) {
        Column {
            SectionTitle("Account generator · no bots launched", RcxMagenta)
            Spacer(Modifier.height(6.dp))
            Text(
                "Creates fresh guest accounts and saves them — nothing plays until you start or load them.",
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(10.dp))
            Text("How many", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(6.dp))
            NeonSegmented(listOf("1", "2", "4", "8", "12", "16"), count, { count = it }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            Text("Region", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(6.dp))
            NeonSegmented(listOf("BD", "IND"), region, { region = it }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            NeonField(
                value = botName,
                onValueChange = { v -> botName = v.take(16); genError = null },
                label = "Bot name (optional)",
                isError = genError != null && genError!!.contains("Bot name"),
                supportingText = "Accounts will be named ${botName.trim().trim('_').ifEmpty { "RCX" }}_123456 — leave empty for the default: RCX_123456",
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            NeonButton(
                text = if (active) "GENERATING…" else "GENERATE ONLY",
                icon = Icons.Filled.Add,
                enabled = !active,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    genError = null
                    generated = emptyList()
                    done = 0; total = count.toIntOrNull() ?: 4; stage = "Starting…"
                    val c = count.toIntOrNull() ?: 4
                    val r = region
                    val bn = botName.trim()
                    settings.botName = bn
                    scope.launch {
                        val res = withContext(Dispatchers.IO) {
                            PythonBridge.generateAccountsOnly(context, c, r, bn)
                        }
                        if (res.optBoolean("ok", false)) {
                            active = true
                        } else {
                            genError = res.optString("error", "Generator failed to start")
                        }
                    }
                }
            )
            if (active) {
                Spacer(Modifier.height(10.dp))
                val frac = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
                val animated by animateFloatAsState(
                    frac, tween(500), label = "genProgress"
                )
                LinearProgressIndicator(
                    progress = { animated },
                    modifier = Modifier.fillMaxWidth().height(7.dp)
                        .clip(RcxRadius.extraSmall),
                    color = RcxMagenta, trackColor = RcxSurfaceHi
                )
                Spacer(Modifier.height(6.dp))
                Text("$done/$total · $stage", style = MaterialTheme.typography.bodySmall, color = RcxText)
            }
            if (genError != null) {
                Spacer(Modifier.height(8.dp))
                Text(genError!!, color = RcxRed, style = MaterialTheme.typography.bodySmall)
            }
            if (generated.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                SectionTitle("Generated · ${generated.size}", RcxEmerald)
                Spacer(Modifier.height(8.dp))
                generated.forEach { acc ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${acc.name.ifBlank { "rcx" }} · ${acc.region}",
                                style = MaterialTheme.typography.titleMedium, color = RcxText
                            )
                            Text(
                                "UID ${acc.uid} · ${acc.password}",
                                style = MaterialTheme.typography.bodySmall,
                                color = RcxText
                            )
                        }
                        GhostButton(
                            text = "Copy",
                            icon = Icons.Filled.ContentCopy,
                            accent = RcxCyan,
                            modifier = Modifier.width(96.dp),
                            onClick = {
                                copyTextToClipboard(
                                    context, "RCX account", "${acc.uid}:${acc.password}", notify,
                                    "Copied UID:password for ${acc.uid}"
                                )
                            }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton(
                        text = "Copy all",
                        icon = Icons.Filled.ContentCopy,
                        accent = RcxCyan,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            copyTextToClipboard(
                                context, "RCX accounts",
                                generated.joinToString("\n") { "${it.uid}:${it.password}" },
                                notify, "Copied ${generated.size} account(s)"
                            )
                        }
                    )
                    GhostButton(
                        text = "Export .txt",
                        icon = Icons.Filled.FileDownload,
                        accent = RcxMagenta,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            pendingExport = generated.joinToString("\n") { "${it.uid}:${it.password}" }
                            exportLauncher.launch("rcx_accounts.txt")
                        }
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Feature 24: bulk add. Parses pasted UID:password lines (also comma /
// whitespace separated), shows valid/invalid counts, then adds each via
// the existing add-account bridge call, sequentially, with progress.
// ---------------------------------------------------------------------------

private fun parseBulkAccounts(text: String): Pair<List<Pair<String, String>>, Int> {
    val valid = mutableListOf<Pair<String, String>>()
    var invalid = 0
    val splitter = Regex("[:\\s,;]+")
    for (raw in text.lines()) {
        val line = raw.trim()
        if (line.isEmpty()) continue
        val parts = line.split(splitter).filter { it.isNotEmpty() }
        if (parts.size >= 2 && parts[0].all { it.isDigit() } && parts[0].length >= 5) {
            valid += parts[0] to parts[1]
        } else {
            invalid++
        }
    }
    return valid to invalid
}

@Composable
private fun BulkAddDialog(notify: (String) -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<String?>(null) }
    val (valid, invalid) = remember(text) { parseBulkAccounts(text) }

    AlertDialog(
        onDismissRequest = { if (!adding) onDismiss() },
        containerColor = RcxSurface,
        title = { Text("Bulk add accounts", color = RcxText) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Paste one account per line: UID:password (comma or space separators also work). Each bot joins the live session.",
                    style = MaterialTheme.typography.bodySmall
                )
                androidx.compose.material3.OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Accounts list") },
                    minLines = 5,
                    maxLines = 8,
                    enabled = !adding,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RcxRadius.field,
                    colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = RcxSurface,
                        unfocusedContainerColor = RcxSurface,
                        focusedBorderColor = RcxCyan,
                        unfocusedBorderColor = RcxBorder,
                        focusedLabelColor = RcxCyan,
                        unfocusedLabelColor = RcxMuted,
                        cursorColor = RcxCyan,
                        focusedTextColor = RcxText,
                        unfocusedTextColor = RcxText
                    )
                )
                Text(
                    "${valid.size} valid · $invalid invalid line(s)",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (invalid > 0) RcxAmber else RcxEmerald
                )
                if (progress != null) {
                    Text(progress!!, style = MaterialTheme.typography.bodySmall, color = RcxText)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !adding && valid.isNotEmpty(),
                onClick = {
                    adding = true
                    scope.launch {
                        var okCount = 0
                        var failCount = 0
                        valid.forEachIndexed { idx, (uid, pwd) ->
                            progress = "Adding ${idx + 1}/${valid.size} · UID $uid…"
                            val res = withContext(Dispatchers.IO) { PythonBridge.addAccount(uid, pwd) }
                            if (res.optBoolean("ok", false)) okCount++ else failCount++
                        }
                        adding = false
                        notify("Bulk add finished: $okCount added, $failCount failed")
                        onDismiss()
                    }
                }
            ) { Text("ADD ${valid.size} BOT(S)", color = RcxCyan) }
        },
        dismissButton = {
            TextButton(enabled = !adding, onClick = onDismiss) { Text("CANCEL", color = RcxMuted) }
        }
    )
}

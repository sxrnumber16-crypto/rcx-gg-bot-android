package com.salman.rcxggbot.ui

import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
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
fun SettingsScreen(notify: (String) -> Unit) {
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
                    "RCX GG Bot v1.0.0 · com.salman.rcxggbot\n" +
                        "The original RCX BR Rank Glory engine (Python) running inside the app — " +
                        "same accounts, same squads, same glory. No Termux, no terminal.",
                    style = MaterialTheme.typography.bodyMedium, color = RcxText
                )
            }
        }
    }
}

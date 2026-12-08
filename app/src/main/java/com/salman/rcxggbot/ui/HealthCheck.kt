package com.salman.rcxggbot.ui

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.salman.rcxggbot.PythonBridge
import com.salman.rcxggbot.SettingsStore
import com.salman.rcxggbot.StateFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// ---------------------------------------------------------------------------
// Health Check (v2 feature 9). Five REAL checks, all through Android APIs
// or the Python bridge — nothing is faked:
//   internet  -> ConnectivityManager capabilities of the active network
//   dns       -> the persisted Private DNS pick (SettingsStore)
//   battery   -> PowerManager.isIgnoringBatteryOptimizations
//   state     -> the 6 engine state JSONs exist in app-private storage
//   python    -> rcx_runner.ping() through Chaquopy (modules imported)
// Failures carry a fix action where one exists (battery settings intent,
// DNS card navigation, state re-seed).
// ---------------------------------------------------------------------------

data class HealthResult(
    val id: String,
    val title: String,
    val ok: Boolean,
    val detail: String,
    val fixLabel: String? = null
)

fun checkInternet(context: Context): HealthResult {
    return try {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        val hasInternet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val transport = when {
            caps == null -> "none"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile data"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "other"
        }
        when {
            caps == null -> HealthResult("internet", "Internet connection", false,
                "No active network. Connect to Wi-Fi or mobile data.")
            !hasInternet -> HealthResult("internet", "Internet connection", false,
                "Connected via $transport but the network reports no internet capability.")
            else -> HealthResult("internet", "Internet connection", true,
                "Online via $transport" + if (validated) " (validated)." else " (not yet validated).")
        }
    } catch (t: Throwable) {
        HealthResult("internet", "Internet connection", false, "Check failed: ${t.message}")
    }
}

fun checkDns(context: Context): HealthResult {
    val pick = SettingsStore(context).selectedDns
    val host = RcxDns.hostFor(pick)
    return if (host != null) {
        HealthResult("dns", "Private DNS", true, "Your pick is saved: $host")
    } else {
        HealthResult(
            "dns", "Private DNS", false,
            "No DNS pick saved. The original setup needs dns.google.com or one.one.one.one.",
            fixLabel = "SET UP DNS"
        )
    }
}

fun checkBattery(context: Context): HealthResult {
    val pm = context.getSystemService(PowerManager::class.java)
    val exempt = pm?.isIgnoringBatteryOptimizations(context.packageName) == true
    return if (exempt) {
        HealthResult("battery", "Battery exemption", true,
            "Unrestricted — the engine survives with the screen off.")
    } else {
        HealthResult(
            "battery", "Battery exemption", false,
            "Battery optimisation is ON for this app — Android may kill the engine.",
            fixLabel = "ALLOW"
        )
    }
}

fun checkStateFiles(context: Context): HealthResult {
    val dir = PythonBridge.stateDir(context)
    val missing = StateFiles.STATE_JSONS.filter { !File(dir, it).exists() }
    return if (missing.isEmpty()) {
        HealthResult("state", "Bot state files", true,
            "All ${StateFiles.STATE_JSONS.size} state files are present.")
    } else {
        HealthResult(
            "state", "Bot state files", false,
            "Missing: ${missing.joinToString(", ")}",
            fixLabel = "REPAIR"
        )
    }
}

suspend fun runHealthChecks(context: Context): List<HealthResult> {
    val local = listOf(
        checkInternet(context),
        checkDns(context),
        checkBattery(context),
        checkStateFiles(context)
    )
    val ping = withContext(Dispatchers.IO) { PythonBridge.pingEngine(context) }
    val pythonOk = ping.optBoolean("ok", false) && ping.optBoolean("loaded", false)
    val python = if (pythonOk) {
        HealthResult("python", "Python engine", true, "Engine modules imported and ready.")
    } else {
        HealthResult(
            "python", "Python engine", false,
            ping.optString("error", "Engine not loaded — restart the app.")
        )
    }
    return local + python
}

/** Opens the battery-exemption system flow; falls back gracefully. */
fun openBatteryExemption(context: Context, notify: (String) -> Unit) {
    try {
        context.startActivity(
            Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
            }
        )
    } catch (t: Throwable) {
        try {
            context.startActivity(Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        } catch (t2: Throwable) {
            notify("Could not open battery settings — open Settings → Battery manually")
        }
    }
}

/**
 * Expandable Health Check card for Home (above the Start button). "RUN
 * CHECK" executes all five checks live; each failing row shows its fix.
 */
@Composable
fun HealthCheckCard(
    notify: (String) -> Unit,
    goSettings: () -> Unit,
    goWizard: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<HealthResult>>(emptyList()) }

    fun runCheck() {
        checking = true
        expanded = true
        scope.launch {
            results = runHealthChecks(context)
            checking = false
        }
    }

    val passed = results.count { it.ok }
    NeonCard(modifier = modifier, accent = if (results.isNotEmpty() && passed == results.size) RcxEmerald else RcxCyan) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.HealthAndSafety, contentDescription = null, tint = RcxCyan, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f)) {
                    Text("HEALTH CHECK", style = MaterialTheme.typography.labelSmall, color = RcxCyan)
                    Text(
                        when {
                            checking -> "Running checks…"
                            results.isEmpty() -> "Internet, DNS, battery, state files, engine"
                            else -> "$passed/${results.size} checks passed"
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                GhostButton(
                    text = if (checking) "…" else "RUN CHECK",
                    icon = Icons.Filled.PlayArrow,
                    accent = RcxCyan,
                    modifier = Modifier.width(118.dp),
                    enabled = !checking,
                    onClick = { runCheck() }
                )
            }
            AnimatedVisibility(visible = expanded && results.isNotEmpty(), enter = fadeIn(), exit = fadeOut()) {
                Column {
                    Spacer(Modifier.height(12.dp))
                    val frac = if (results.isEmpty()) 0f else passed.toFloat() / results.size
                    val animated by animateFloatAsState(frac, tween(500), label = "healthProgress")
                    LinearProgressIndicator(
                        progress = { animated },
                        modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)),
                        color = if (passed == results.size) RcxEmerald else RcxAmber,
                        trackColor = RcxSurfaceHi
                    )
                    Spacer(Modifier.height(10.dp))
                    results.forEach { r ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                if (r.ok) Icons.Filled.CheckCircle else Icons.Filled.Error,
                                contentDescription = null,
                                tint = if (r.ok) RcxEmerald else RcxRed,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(9.dp))
                            Column(Modifier.weight(1f)) {
                                Text(r.title, style = MaterialTheme.typography.titleMedium, color = RcxText)
                                Text(r.detail, style = MaterialTheme.typography.bodySmall)
                            }
                            if (!r.ok && r.fixLabel != null) {
                                Spacer(Modifier.width(8.dp))
                                GhostButton(
                                    text = r.fixLabel,
                                    accent = RcxAmber,
                                    modifier = Modifier.width(104.dp),
                                    onClick = {
                                        when (r.id) {
                                            "battery" -> openBatteryExemption(context, notify)
                                            "dns" -> goSettings()
                                            "state" -> scope.launch {
                                                withContext(Dispatchers.IO) {
                                                    StateFiles.seedIfNeeded(context, PythonBridge.stateDir(context))
                                                }
                                                results = runHealthChecks(context)
                                                notify("State files repaired")
                                            }
                                            else -> goWizard()
                                        }
                                    }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    GhostButton(
                        text = "OPEN PHONE SETUP WIZARD",
                        accent = RcxMagenta,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = goWizard
                    )
                }
            }
        }
    }
}

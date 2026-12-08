package com.salman.rcxggbot

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.salman.rcxggbot.ui.AccountsScreen
import com.salman.rcxggbot.ui.ClanScreen
import com.salman.rcxggbot.ui.DashboardScreen
import com.salman.rcxggbot.ui.GuideScreen
import com.salman.rcxggbot.ui.HomeScreen
import com.salman.rcxggbot.ui.RcxThemeChoice
import com.salman.rcxggbot.ui.RcxThemeState
import com.salman.rcxggbot.ui.SetupWizardScreen
import com.salman.rcxggbot.ui.PulseDot
import com.salman.rcxggbot.ui.RcxBg
import com.salman.rcxggbot.ui.RcxCyan
import com.salman.rcxggbot.ui.RcxEmerald
import com.salman.rcxggbot.ui.RcxMagenta
import com.salman.rcxggbot.ui.RcxMuted
import com.salman.rcxggbot.ui.RcxSlate
import com.salman.rcxggbot.ui.RcxSurface
import com.salman.rcxggbot.ui.RcxText
import com.salman.rcxggbot.ui.RcxTheme
import com.salman.rcxggbot.ui.SettingsScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class Tab(val label: String, val icon: ImageVector)

private val TABS = listOf(
    Tab("Home", Icons.Filled.Home),
    Tab("Live", Icons.Filled.Dashboard),
    Tab("Bots", Icons.Filled.Groups),
    Tab("Glory", Icons.Filled.EmojiEvents),
    Tab("Settings", Icons.Filled.Settings)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { RcxTheme { RcxRoot() } }
    }
}

@Composable
private fun RcxRoot() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val settings = remember { SettingsStore(context) }

    var booted by remember { mutableStateOf(false) }
    var bootError by remember { mutableStateOf<String?>(null) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showBatteryPrompt by remember { mutableStateOf(false) }
    // v2: full-screen overlays — "wizard" (feature 10) / "guide" (feature 34).
    var overlay by rememberSaveable { mutableStateOf<String?>(null) }

    // v2 feature 28: seed the live theme from the persisted choice.
    remember { RcxThemeState.choice = RcxThemeChoice.fromKey(settings.themeChoice) }

    val notify: (String) -> Unit = { msg -> scope.launch { snackbar.showSnackbar(msg) } }

    // POST_NOTIFICATIONS runtime permission (Android 13+).
    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* result is non-critical; the service still runs without it */ }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Boot: start embedded Python + load engine modules (polished loading state).
    LaunchedEffect(Unit) {
        val res = withContext(Dispatchers.IO) { PythonBridge.ensureStarted(context) }
        if (res.optBoolean("ok", false)) {
            booted = true
            val pm = context.getSystemService(PowerManager::class.java)
            if (!settings.batteryPromptShown &&
                pm?.isIgnoringBatteryOptimizations(context.packageName) != true
            ) {
                showBatteryPrompt = true
            }
        } else {
            bootError = res.optString("error", "Engine failed to load")
        }
    }

    // Live stats polling while the UI is visible.
    LaunchedEffect(booted) {
        if (!booted) return@LaunchedEffect
        while (true) {
            val json = withContext(Dispatchers.IO) {
                runCatching { PythonBridge.getStats() }.getOrDefault(org.json.JSONObject())
            }
            if (json.length() > 0 && !json.has("error")) EngineState.refreshFrom(json)
            delay(2000)
        }
    }

    if (showBatteryPrompt) {
        AlertDialog(
            onDismissRequest = {
                showBatteryPrompt = false
                settings.batteryPromptShown = true
            },
            containerColor = RcxSurface,
            title = { Text("Keep the bots alive", color = RcxText) },
            text = {
                Text(
                    "Android's battery saver can kill the engine while the screen is off. " +
                        "Allow RCX GG Bot to run unrestricted in the background so matches keep playing.",
                    color = RcxMuted
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showBatteryPrompt = false
                    settings.batteryPromptShown = true
                    try {
                        context.startActivity(
                            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                data = Uri.parse("package:${context.packageName}")
                            }
                        )
                    } catch (t: Throwable) {
                        notify("Could not open battery settings")
                    }
                }) { Text("ALLOW", color = RcxCyan) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showBatteryPrompt = false
                    settings.batteryPromptShown = true
                }) { Text("LATER", color = RcxMuted) }
            }
        )
    }

    Scaffold(
        containerColor = RcxBg,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            Row(
                Modifier
                    .background(RcxSurface)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Terminal, contentDescription = null, tint = RcxCyan, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "RCX GG BOT",
                        style = MaterialTheme.typography.titleLarge,
                        color = RcxText,
                        fontWeight = FontWeight.Black
                    )
                    Text("BR RANK · GLORY ENGINE", style = MaterialTheme.typography.labelSmall, color = RcxMagenta)
                }
                PulseDot(live = EngineState.stats.running || EngineState.serviceRunning, size = 11)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (EngineState.stats.running || EngineState.serviceRunning) "LIVE" else "IDLE",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (EngineState.stats.running || EngineState.serviceRunning) RcxEmerald else RcxSlate
                )
            }
        },
        bottomBar = {
            NavigationBar(containerColor = RcxSurface, tonalElevation = 0.dp) {
                TABS.forEachIndexed { index, t ->
                    NavigationBarItem(
                        selected = tab == index,
                        onClick = { tab = index },
                        icon = { Icon(t.icon, contentDescription = t.label) },
                        label = { Text(t.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = RcxCyan,
                            selectedTextColor = RcxCyan,
                            unselectedIconColor = RcxSlate,
                            unselectedTextColor = RcxSlate,
                            indicatorColor = RcxCyan.copy(alpha = 0.14f)
                        )
                    )
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).background(com.salman.rcxggbot.ui.RcxScreenBrush)) {
            when {
                bootError != null -> Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("ENGINE FAILED TO LOAD", color = com.salman.rcxggbot.ui.RcxRed, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    Text(bootError!!, color = RcxMuted, style = MaterialTheme.typography.bodySmall)
                }

                !booted -> Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    PulseDot(live = true, size = 16)
                    Spacer(Modifier.height(18.dp))
                    CircularProgressIndicator(color = RcxCyan, modifier = Modifier.size(38.dp), strokeWidth = 3.dp)
                    Spacer(Modifier.height(16.dp))
                    Text("LOADING NEON ENGINE…", style = MaterialTheme.typography.labelSmall, color = RcxCyan)
                    Spacer(Modifier.height(6.dp))
                    Text("Preparing the original RCX Python core", color = RcxMuted, style = MaterialTheme.typography.bodySmall)
                }

                overlay == "wizard" -> SetupWizardScreen(notify, onBack = { overlay = null })

                overlay == "guide" -> GuideScreen(onBack = { overlay = null })

                else -> AnimatedContent(
                    targetState = tab,
                    transitionSpec = {
                        val dir = if (targetState > initialState) 1 else -1
                        (slideInHorizontally(tween(260)) { w -> dir * w / 4 } + fadeIn(tween(260)))
                            .togetherWith(slideOutHorizontally(tween(200)) { w -> -dir * w / 4 } + fadeOut(tween(200)))
                    },
                    label = "tabTransition"
                ) { target ->
                    when (target) {
                        0 -> HomeScreen(
                            notify,
                            goDashboard = { tab = 1 },
                            goSettings = { tab = 4 },
                            goWizard = { overlay = "wizard" },
                            goGuide = { overlay = "guide" }
                        )
                        1 -> DashboardScreen(notify)
                        2 -> AccountsScreen(notify)
                        3 -> ClanScreen(notify)
                        else -> SettingsScreen(
                            notify,
                            goWizard = { overlay = "wizard" },
                            goGuide = { overlay = "guide" }
                        )
                    }
                }
            }
        }
    }
}

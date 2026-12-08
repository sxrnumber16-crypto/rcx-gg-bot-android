package com.salman.rcxggbot.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.salman.rcxggbot.SettingsStore
import kotlinx.coroutines.delay

// ---------------------------------------------------------------------------
// Phone Setup Wizard (v2 feature 10). Four steps that keep a long-running
// bot engine alive on real phones:
//   1. Battery exemption     — detectable via PowerManager.
//   2. Autostart permission  — brand-aware intents (Xiaomi/Redmi/Poco,
//      Oppo/Realme, Vivo/iQOO, Samsung); Android exposes no API to read
//      this state, so the step completes via a persisted manual confirm.
//   3. Private DNS           — the existing DnsCard; done = a pick is saved.
//   4. Background data       — detectable via ConnectivityManager's
//      restrict-background status, with a manual confirm fallback.
// Every intent is try/catch with manual-path instructions as the fallback.
// ---------------------------------------------------------------------------

private fun brandKey(): String {
    val m = (Build.MANUFACTURER + " " + Build.BRAND).lowercase()
    return when {
        m.contains("xiaomi") || m.contains("redmi") || m.contains("poco") -> "xiaomi"
        m.contains("oppo") || m.contains("realme") || m.contains("oneplus") -> "oppo"
        m.contains("vivo") || m.contains("iqoo") -> "vivo"
        m.contains("samsung") -> "samsung"
        else -> "generic"
    }
}

private fun autostartIntents(context: Context): List<Intent> {
    val pkg = context.packageName
    fun comp(pkgName: String, cls: String) = Intent().apply {
        component = ComponentName(pkgName, cls)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val list = mutableListOf<Intent>()
    when (brandKey()) {
        "xiaomi" -> list += comp(
            "com.miui.securitycenter",
            "com.miui.permcenter.autostart.AutostartManagementActivity"
        )
        "oppo" -> {
            list += comp(
                "com.coloros.safecenter",
                "com.coloros.safecenter.permission.startup.StartupAppListActivity"
            )
            list += comp(
                "com.oplus.battery",
                "com.oplus.battery.BatteryActivity"
            )
        }
        "vivo" -> {
            list += comp(
                "com.vivo.permissionmanager",
                "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"
            )
            list += comp(
                "com.iqoo.secure",
                "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"
            )
        }
        "samsung" -> list += comp(
            "com.samsung.android.lool",
            "com.samsung.android.sm.ui.battery.BatteryActivity"
        )
    }
    list += Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.parse("package:$pkg")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return list
}

private fun autostartManualPath(): String = when (brandKey()) {
    "xiaomi" -> "Manual path: Settings → Apps → Manage apps → RCX GG Bot → Autostart ON. Also: Security app → Boost speed → lock RCX GG Bot in Recents."
    "oppo" -> "Manual path: Settings → Apps → RCX GG Bot → allow Auto-launch, Secondary launch and Run in background (Phone Manager → Privacy permissions → Startup manager on older models)."
    "vivo" -> "Manual path: Settings → Battery → Background power consumption management → RCX GG Bot → Don't restrict. Also enable Autostart in iManager → App manager."
    "samsung" -> "Manual path: Settings → Battery → Background usage limits → Never sleeping apps → add RCX GG Bot."
    else -> "Manual path: Settings → Apps → RCX GG Bot → Battery → Unrestricted, and enable Autostart if your phone offers it."
}

fun openAutostartSettings(context: Context, notify: (String) -> Unit) {
    for (intent in autostartIntents(context)) {
        try {
            context.startActivity(intent)
            return
        } catch (t: Throwable) {
            // try the next candidate
        }
    }
    notify("Could not open any autostart screen. " + autostartManualPath())
}

/** True when data-saver does not restrict this app (or it is whitelisted). */
fun backgroundDataAllowed(context: Context): Boolean {
    return try {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        cm.restrictBackgroundStatus != ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
    } catch (t: Throwable) {
        false
    }
}

fun openBackgroundDataSettings(context: Context, notify: (String) -> Unit) {
    val candidates = listOf(
        Intent("android.settings.IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS").apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        },
        Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    )
    for (intent in candidates) {
        try {
            context.startActivity(intent)
            return
        } catch (t: Throwable) { }
    }
    notify("Could not open settings. Manual path: Settings → Apps → RCX GG Bot → Mobile data → Allow background data usage")
}

@Composable
private fun WizardStep(
    number: Int,
    title: String,
    done: Boolean,
    accent: androidx.compose.ui.graphics.Color,
    content: @Composable () -> Unit
) {
    NeonCard(accent = if (done) RcxEmerald else accent) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (done) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (done) RcxEmerald else accent,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(9.dp))
                Text(
                    "STEP $number · $title".uppercase(),
                    style = MaterialTheme.typography.titleMedium,
                    color = RcxText,
                    fontWeight = FontWeight.ExtraBold
                )
                Spacer(Modifier.weight(1f))
                Text(
                    if (done) "DONE" else "TO DO",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (done) RcxEmerald else RcxAmber
                )
            }
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
fun SetupWizardScreen(notify: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { SettingsStore(context) }
    val pm = remember { context.getSystemService(PowerManager::class.java) }

    var batteryExempt by remember {
        mutableStateOf(pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false)
    }
    var bgDataOk by remember { mutableStateOf(backgroundDataAllowed(context)) }
    var autostartConfirmed by remember { mutableStateOf(settings.wizardAutostartConfirmed) }
    var bgDataConfirmed by remember { mutableStateOf(settings.wizardBgDataConfirmed) }
    var dnsPick by remember { mutableStateOf(settings.selectedDns) }

    // Re-read the detectable states while the wizard is open, so coming
    // back from a system settings screen updates the steps automatically.
    LaunchedEffect(Unit) {
        while (true) {
            batteryExempt = pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
            bgDataOk = backgroundDataAllowed(context)
            dnsPick = settings.selectedDns
            delay(2000)
        }
    }

    val dnsDone = dnsPick != RcxDns.NONE
    val bgDone = bgDataOk || bgDataConfirmed
    val doneCount = listOf(batteryExempt, autostartConfirmed, dnsDone, bgDone).count { it }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(RcxSpacing.page),
        verticalArrangement = Arrangement.spacedBy(RcxSpacing.cardGap)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GhostButton(
                text = "Back",
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                accent = RcxMuted,
                modifier = Modifier.width(104.dp),
                onClick = onBack
            )
            Spacer(Modifier.width(12.dp))
            Column {
                Text("PHONE SETUP WIZARD", style = MaterialTheme.typography.titleLarge, color = RcxText, fontWeight = FontWeight.Black)
                Text("$doneCount/4 steps done — keeps the engine alive for hours", style = MaterialTheme.typography.bodySmall)
            }
        }
        val frac by animateFloatAsState(doneCount / 4f, tween(500), label = "wizardProgress")
        LinearProgressIndicator(
            progress = { frac },
            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
            color = RcxEmerald, trackColor = RcxSurfaceHi
        )

        // Step 1 — battery exemption (API-detectable)
        WizardStep(1, "Battery exemption", batteryExempt, RcxAmber) {
            Text(
                "Without this, Android's battery saver can kill the engine while the screen is off.",
                style = MaterialTheme.typography.bodyMedium, color = RcxText
            )
            Spacer(Modifier.height(10.dp))
            GhostButton(
                text = if (batteryExempt) "EXEMPTION ACTIVE" else "ALLOW UNRESTRICTED BATTERY",
                accent = if (batteryExempt) RcxEmerald else RcxAmber,
                enabled = !batteryExempt,
                modifier = Modifier.fillMaxWidth(),
                onClick = { openBatteryExemption(context, notify) }
            )
        }

        // Step 2 — autostart (brand-aware, manual confirm)
        WizardStep(2, "Autostart permission", autostartConfirmed, RcxCyan) {
            Text(
                "Brands like Xiaomi, Oppo and Vivo block apps from restarting in the background unless Autostart is ON. Android gives apps no way to read this state — open the screen, allow RCX GG Bot, then confirm below.",
                style = MaterialTheme.typography.bodyMedium, color = RcxText
            )
            Spacer(Modifier.height(8.dp))
            Text(autostartManualPath(), style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(10.dp))
            GhostButton(
                text = "OPEN AUTOSTART SETTINGS",
                accent = RcxCyan,
                modifier = Modifier.fillMaxWidth(),
                onClick = { openAutostartSettings(context, notify) }
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = autostartConfirmed,
                    onCheckedChange = {
                        autostartConfirmed = it
                        settings.wizardAutostartConfirmed = it
                    },
                    colors = CheckboxDefaults.colors(
                        checkedColor = RcxCyan, uncheckedColor = RcxMuted,
                        checkmarkColor = RcxBg
                    )
                )
                Text("I enabled Autostart for RCX GG Bot", style = MaterialTheme.typography.bodyMedium, color = RcxText)
            }
        }

        // Step 3 — Private DNS (existing card)
        DnsCard(notify)

        // Step 4 — background data
        WizardStep(4, "Background data", bgDone, RcxMagenta) {
            Text(
                if (bgDataOk)
                    "Data Saver is not restricting this app — background data is allowed."
                else
                    "Data Saver is restricting background data for this app. Bots need background data to stay in matches.",
                style = MaterialTheme.typography.bodyMedium, color = RcxText
            )
            Spacer(Modifier.height(10.dp))
            GhostButton(
                text = "OPEN DATA SETTINGS",
                accent = RcxMagenta,
                modifier = Modifier.fillMaxWidth(),
                onClick = { openBackgroundDataSettings(context, notify) }
            )
            if (!bgDataOk) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = bgDataConfirmed,
                        onCheckedChange = {
                            bgDataConfirmed = it
                            settings.wizardBgDataConfirmed = it
                        },
                        colors = CheckboxDefaults.colors(
                            checkedColor = RcxMagenta, uncheckedColor = RcxMuted,
                            checkmarkColor = RcxBg
                        )
                    )
                    Text("I allowed background data usage", style = MaterialTheme.typography.bodyMedium, color = RcxText)
                }
            }
        }

        if (doneCount == 4) {
            NeonCard(accent = RcxEmerald) {
                Text(
                    "ALL SET — this phone is ready for long bot sessions. Head back to Home and hit Start.",
                    style = MaterialTheme.typography.bodyMedium, color = RcxText
                )
            }
        }
    }
}

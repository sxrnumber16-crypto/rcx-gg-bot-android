package com.salman.rcxggbot.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.salman.rcxggbot.SettingsStore

// ---------------------------------------------------------------------------
// Private DNS card. The ORIGINAL RCX GG BOT V2 setup post (Telegram) tells
// every user to set one of these two hostnames as the phone's Private DNS
// (Android Settings -> Network & internet -> Private DNS) before running the
// bot. Android does not allow apps to change that setting, so this card does
// the next best thing: one-tap copy of each hostname, a deep-link button to
// the system network settings, and a persisted "my pick" reminder marker.
// ---------------------------------------------------------------------------

object RcxDns {
    const val NONE = "none"
    const val GOOGLE = "google"
    const val CLOUDFLARE = "cloudflare"

    const val GOOGLE_HOST = "dns.google.com"
    const val CLOUDFLARE_HOST = "one.one.one.one"

    fun hostFor(selection: String): String? = when (selection) {
        GOOGLE -> GOOGLE_HOST
        CLOUDFLARE -> CLOUDFLARE_HOST
        else -> null
    }

    fun selectionFor(hostname: String): String = when (hostname) {
        GOOGLE_HOST -> GOOGLE
        CLOUDFLARE_HOST -> CLOUDFLARE
        else -> NONE
    }
}

/** Real clipboard copy with visible confirmation. Never throws into the UI. */
fun copyDnsHostname(context: Context, hostname: String, notify: (String) -> Unit) {
    try {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (clipboard == null) {
            notify("Clipboard is not available on this phone")
            return
        }
        clipboard.setPrimaryClip(ClipData.newPlainText("RCX Private DNS", hostname))
        notify("Copied: $hostname — paste it as the Private DNS hostname")
    } catch (t: Throwable) {
        notify("Copy failed: ${t.message ?: "unknown error"}")
    }
}

/**
 * Opens the phone's network settings (where Private DNS lives). Tries the
 * wireless/network settings screen first, then the top-level Settings app.
 * Never crashes: if nothing resolves, the user gets the manual path.
 */
fun openPrivateDnsSettings(context: Context, notify: (String) -> Unit) {
    val actions = listOf(
        AndroidSettings.ACTION_WIRELESS_SETTINGS,
        AndroidSettings.ACTION_SETTINGS
    )
    for (action in actions) {
        try {
            val intent = Intent(action)
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return
        } catch (t: Throwable) {
            // fall through to the next action
        }
    }
    notify("Could not open settings. Manual path: Settings → Network & internet → Private DNS")
}

@Composable
private fun DnsHostRow(
    hostname: String,
    provider: String,
    selected: Boolean,
    onSelect: () -> Unit,
    onCopy: () -> Unit
) {
    val borderAlpha by animateFloatAsState(
        if (selected) 0.95f else 0.25f, tween(200), label = "dnsBorder"
    )
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RcxRadius.field)
            .background(if (selected) RcxCyan.copy(alpha = 0.10f) else RcxSurface)
            .border(1.5.dp, RcxCyan.copy(alpha = borderAlpha), RcxRadius.field)
            .clickable { onSelect() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Filled.Dns, contentDescription = null, tint = RcxCyan, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                hostname,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold
                ),
                color = RcxText
            )
            Text(
                if (selected) "$provider · your pick — tap again to clear" else provider,
                style = MaterialTheme.typography.bodySmall,
                color = if (selected) RcxEmerald else RcxMuted
            )
        }
        if (selected) {
            Icon(
                Icons.Filled.CheckCircle, contentDescription = null,
                tint = RcxEmerald, modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
        }
        // Compact copy pill — its own click target, so it copies without
        // changing the selection on the row around it.
        Row(
            Modifier
                .heightIn(min = 48.dp)
                .clip(RcxRadius.pill)
                .background(RcxCyan.copy(alpha = 0.10f))
                .border(1.dp, RcxCyan.copy(alpha = 0.6f), RcxRadius.pill)
                .clickable { onCopy() }
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Filled.ContentCopy, contentDescription = "Copy $hostname",
                tint = RcxCyan, modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(5.dp))
            Text("COPY", style = MaterialTheme.typography.labelSmall, color = RcxCyan)
        }
    }
}

/** Full DNS card — used on the Settings screen. */
@Composable
fun DnsCard(notify: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { SettingsStore(context) }
    var selected by remember { mutableStateOf(settings.selectedDns) }

    fun pick(selection: String) {
        val next = if (selected == selection) RcxDns.NONE else selection
        selected = next
        settings.selectedDns = next
        val host = RcxDns.hostFor(next)
        notify(
            if (host != null) "DNS pick saved: $host"
            else "DNS pick cleared"
        )
    }

    NeonCard(modifier = modifier, accent = RcxCyan) {
        Column {
            SectionTitle("Private DNS", RcxCyan)
            Spacer(Modifier.height(10.dp))
            Text(
                "The original RCX setup requires one of these as your phone's Private DNS before running the bot. Copy one, open the settings, and paste it as the Private DNS hostname.",
                style = MaterialTheme.typography.bodyMedium, color = RcxText
            )
            Spacer(Modifier.height(12.dp))
            DnsHostRow(
                hostname = RcxDns.GOOGLE_HOST, provider = "Google",
                selected = selected == RcxDns.GOOGLE,
                onSelect = { pick(RcxDns.GOOGLE) },
                onCopy = { copyDnsHostname(context, RcxDns.GOOGLE_HOST, notify) }
            )
            Spacer(Modifier.height(10.dp))
            DnsHostRow(
                hostname = RcxDns.CLOUDFLARE_HOST, provider = "Cloudflare",
                selected = selected == RcxDns.CLOUDFLARE,
                onSelect = { pick(RcxDns.CLOUDFLARE) },
                onCopy = { copyDnsHostname(context, RcxDns.CLOUDFLARE_HOST, notify) }
            )
            Spacer(Modifier.height(12.dp))
            NeonButton(
                text = "OPEN PRIVATE DNS SETTINGS",
                icon = Icons.Filled.Dns,
                modifier = Modifier.fillMaxWidth(),
                onClick = { openPrivateDnsSettings(context, notify) }
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Android does not let apps change this setting directly — the button opens Settings → Network & internet, where Private DNS lives.",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

/**
 * Compact DNS reminder row for Home, placed above the Start button.
 * Shows the saved pick (or a "not set" prompt) and navigates to Settings,
 * where the full card lives. The copy pill copies without navigating.
 */
@Composable
fun DnsReminderRow(
    notify: (String) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val settings = remember { SettingsStore(context) }
    val host = RcxDns.hostFor(settings.selectedDns)
    val accent = if (host != null) RcxEmerald else RcxAmber

    NeonCard(modifier = modifier, accent = accent) {
        Row(
            Modifier.fillMaxWidth().clickable { onOpenSettings() },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(38.dp).clip(RcxRadius.field)
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.Dns, contentDescription = null, tint = accent, modifier = Modifier.size(21.dp))
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (host != null) "PRIVATE DNS · $host" else "PRIVATE DNS NOT SET",
                    style = MaterialTheme.typography.labelSmall,
                    color = accent
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    if (host != null)
                        "Your pick is saved — make sure it matches the phone's Private DNS hostname."
                    else
                        "Original setup needs dns.google.com or one.one.one.one — tap to set it up.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (host != null) {
                Row(
                    Modifier
                        .heightIn(min = 48.dp)
                        .clip(RcxRadius.pill)
                        .background(RcxCyan.copy(alpha = 0.10f))
                        .border(1.dp, RcxCyan.copy(alpha = 0.6f), RcxRadius.pill)
                        .clickable { copyDnsHostname(context, host, notify) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Filled.ContentCopy, contentDescription = "Copy $host",
                        tint = RcxCyan, modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text("COPY", style = MaterialTheme.typography.labelSmall, color = RcxCyan)
                }
                Spacer(Modifier.width(4.dp))
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Open DNS setup",
                tint = RcxMuted, modifier = Modifier.size(20.dp)
            )
        }
    }
}

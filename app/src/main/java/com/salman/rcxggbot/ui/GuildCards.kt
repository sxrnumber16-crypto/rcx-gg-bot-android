package com.salman.rcxggbot.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.salman.rcxggbot.PoolGuild

// ---------------------------------------------------------------------------
// v3 guild cards — shared by the Home wizard (Step 2) and the Glory tab.
// Name/level honesty rule: the guild's real name and level are shown ONLY
// when PoolGuild.live is true (the pool got them from the game server).
// Otherwise the card says the info could not be loaded yet — the engine's
// placeholder ("Guild <id>", level 1) is never dressed up as real data.
// ---------------------------------------------------------------------------

/** Plain-words status for non-technical users (no engine jargon). */
fun guildStatusText(g: PoolGuild): String = when (g.status) {
    "no_accounts" -> "No bots yet — create bots in Step 1 first"
    "creating" -> "Creating bots for this guild…"
    "request_sent" -> "Join request sent — checking if the guild accepted…"
    "waiting_acceptance" -> "Waiting for the guild to accept (${g.confirmed}/4 bots in)"
    "accepted_farming" -> "Farming now — bots are playing matches"
    "banned" -> "Bots banned — create fresh bots in Step 1"
    "stopping" -> "Stopping…"
    "stopped" -> "Stopped"
    else -> g.status
}

fun guildStatusColor(status: String): Color = when (status) {
    "accepted_farming" -> RcxEmerald
    "creating", "request_sent", "waiting_acceptance", "stopping" -> RcxAmber
    "banned" -> RcxRed
    "no_accounts" -> RcxRed
    else -> RcxMuted
}

@Composable
fun GuildStatusPill(status: String) {
    val color = guildStatusColor(status)
    Row(
        Modifier
            .clip(RcxRadius.pill)
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.55f), RcxRadius.pill)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(5.dp))
        Text(
            when (status) {
                "accepted_farming" -> "FARMING"
                "waiting_acceptance" -> "WAITING"
                "request_sent" -> "REQUEST SENT"
                "creating" -> "CREATING"
                "stopping" -> "STOPPING"
                "banned" -> "BANNED"
                "no_accounts" -> "NO BOTS"
                else -> "STOPPED"
            },
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = color
        )
    }
}

/** The guild's display name: real name when live, an honest fallback otherwise. */
fun guildDisplayName(g: PoolGuild): String =
    if (g.live && g.name.isNotBlank()) g.name else "Guild ${g.guildId}"

@Composable
private fun GuildHeadline(g: PoolGuild) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Shield, contentDescription = null, tint = RcxMagenta)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                guildDisplayName(g),
                style = MaterialTheme.typography.titleMedium,
                color = RcxText,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                if (g.live) "ID ${g.guildId} · Level ${g.level} · ${g.memberCount}/${g.capacity} members"
                else "ID ${g.guildId} · Level: not loaded yet",
                style = MaterialTheme.typography.bodySmall
            )
        }
        GuildStatusPill(g.status)
    }
}

/**
 * Full guild card for the Home wizard: headline (real name + level when
 * live), plain-words status, per-guild glory when live, and the per-guild
 * Stop (active) / Remove (stopped) actions.
 */
@Composable
fun GuildCard(
    g: PoolGuild,
    busy: Boolean,
    onStop: () -> Unit,
    onRemove: () -> Unit
) {
    NeonCard(accent = if (g.status == "accepted_farming") RcxEmerald else RcxMagenta) {
        Column {
            GuildHeadline(g)
            Spacer(Modifier.height(8.dp))
            Text(
                guildStatusText(g),
                style = MaterialTheme.typography.bodyMedium,
                color = guildStatusColor(g.status)
            )
            if (g.error.isNotBlank() && g.status != "accepted_farming") {
                Spacer(Modifier.height(4.dp))
                Text(g.error, style = MaterialTheme.typography.bodySmall, color = RcxRed)
            }
            if (g.live && (g.totalGlory > 0 || g.weeklyGlory > 0)) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Guild glory: ${g.totalGlory} total · ${g.weeklyGlory} this week",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Spacer(Modifier.height(10.dp))
            when {
                g.isActive -> GhostButton(
                    text = if (busy) "WORKING…" else "STOP THIS GUILD",
                    icon = Icons.Filled.Stop,
                    accent = RcxRed,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onStop
                )
                else -> GhostButton(
                    text = "REMOVE FROM LIST",
                    icon = Icons.Filled.Delete,
                    accent = RcxMuted,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onRemove
                )
            }
        }
    }
}

/** Compact read-only guild row for the Glory tab (same live name/level). */
@Composable
fun GuildSummaryRow(g: PoolGuild) {
    NeonCard(accent = RcxMagenta) {
        Column {
            GuildHeadline(g)
            Spacer(Modifier.height(6.dp))
            Text(
                guildStatusText(g),
                style = MaterialTheme.typography.bodySmall,
                color = guildStatusColor(g.status)
            )
            if (g.live) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "Glory ${g.totalGlory} total · ${g.weeklyGlory} this week · ${g.bots} of your bots here",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

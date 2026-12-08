package com.salman.rcxggbot.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Standard spacing scale (8dp grid, v2.1) — the only spacing values screens
 *  may use. Legacy names kept: [page] screen padding, [cardGap] between cards,
 *  [inner] inside groups. */
object RcxSpacing {
    val xs = 4.dp
    val s = 8.dp
    val inner = 8.dp
    val m = 16.dp
    val page = 16.dp
    val cardGap = 16.dp
    val l = 24.dp
    val section = 28.dp
    val xl = 32.dp
}

/** Flat card with a defined edge — the base surface of the whole UI.
 *  v2.1: border-based surface treatment (no glow shadow); separation comes
 *  from the card tone + a 1dp border tinted by the accent. */
@Composable
fun NeonCard(
    modifier: Modifier = Modifier,
    accent: Color = RcxCyan,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RcxRadius.card)
            .background(RcxCardBrush)
            .border(1.dp, accent.copy(alpha = 0.22f), RcxRadius.card)
            .padding(RcxSpacing.m)
    ) { content() }
}

@Composable
fun SectionTitle(text: String, accent: Color = RcxCyan) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(width = 4.dp, height = 16.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(accent)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = RcxMuted,
            letterSpacing = 2.sp
        )
    }
}

/** Big neon stat card with icon and animated (tweened) number. */
@Composable
fun StatCard(
    label: String,
    value: Int,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier,
    suffix: String = ""
) {
    val animated by animateFloatAsState(
        targetValue = value.toFloat(),
        animationSpec = tween(durationMillis = 650),
        label = "statCount"
    )
    NeonCard(modifier = modifier, accent = accent) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text(label.uppercase(), style = MaterialTheme.typography.labelSmall, color = RcxMuted)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "${animated.toInt()}$suffix",
                style = MaterialTheme.typography.displaySmall,
                color = RcxText,
                fontWeight = FontWeight.Black
            )
        }
    }
}

/** Pulsing live dot (infinite transition) — green when live, slate when idle. */
@Composable
fun PulseDot(live: Boolean, size: Int = 10) {
    if (!live) {
        Box(Modifier.size(size.dp).clip(CircleShape).background(RcxSlate))
        return
    }
    val transition = rememberInfiniteTransition(label = "pulse")
    val scale by transition.animateFloat(
        initialValue = 1f, targetValue = 1.9f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "pulseScale"
    )
    val alpha by transition.animateFloat(
        initialValue = 0.85f, targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "pulseAlpha"
    )
    Box(Modifier.size(size.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(size.dp)
                .scale(scale)
                .clip(CircleShape)
                .background(RcxEmerald.copy(alpha = alpha * 0.5f))
        )
        Box(Modifier.size(size.dp).clip(CircleShape).background(RcxEmerald))
    }
}

/** Small status pill, colour-coded by bot status, mono font (terminal vibe). */
@Composable
fun StatusChip(status: String) {
    val s = status.uppercase()
    val color = when {
        s.contains("IN_MATCH") -> RcxMagenta
        s.contains("ONLINE") -> RcxEmerald
        s.contains("SEARCH") || s.contains("TEAM") || s.contains("CONNECT") || s.contains("JOIN") -> RcxCyan
        s.contains("PAUSED") -> RcxAmber
        s.contains("ERROR") || s.contains("BAN") -> RcxRed
        else -> RcxMuted
    }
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
            s.ifBlank { "OFFLINE" },
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = color
        )
    }
}

/** Primary neon button: gradient fill, press-scale + glow feedback. */
@Composable
fun NeonButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    danger: Boolean = false,
    icon: ImageVector? = null
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, tween(120), label = "btnScale")
    val brush = when {
        !enabled -> Brush_off
        danger -> androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(RcxRed, RcxMagenta))
        else -> RcxAccentBrush
    }
    Box(
        modifier = modifier
            .scale(scale)
            .height(52.dp)
            .shadow(if (pressed) 2.dp else 8.dp, RcxRadius.button, spotColor = RcxCyan.copy(alpha = 0.35f))
            .clip(RcxRadius.button)
            .background(brush)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = RcxOnAccent, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text,
                style = MaterialTheme.typography.labelLarge,
                color = RcxOnAccent,
                fontWeight = FontWeight.ExtraBold
            )
        }
    }
}

private val Brush_off = androidx.compose.ui.graphics.Brush.horizontalGradient(
    listOf(RcxSurfaceHi, RcxSurfaceHi)
)

/** Dark neon text field used by every form in the app. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun NeonField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    supportingText: String? = null,
    keyboardOptions: androidx.compose.foundation.text.KeyboardOptions =
        androidx.compose.foundation.text.KeyboardOptions.Default,
    visualTransformation: androidx.compose.ui.text.input.VisualTransformation =
        androidx.compose.ui.text.input.VisualTransformation.None
) {
    androidx.compose.material3.OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        isError = isError,
        supportingText = supportingText?.let { { Text(it) } },
        keyboardOptions = keyboardOptions,
        visualTransformation = visualTransformation,
        modifier = modifier,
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
            unfocusedTextColor = RcxText,
            errorBorderColor = RcxRed,
            errorLabelColor = RcxRed
        )
    )
}

/** Segmented pill selector (region, squad size, counts) with animated highlight. */
@Composable
fun NeonSegmented(
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier
            .clip(RcxRadius.field)
            .background(RcxSurface)
            .border(1.dp, RcxBorder, RcxRadius.field)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEach { opt ->
            val isSel = opt == selected
            val bgAlpha by animateFloatAsState(if (isSel) 1f else 0f, tween(220), label = "segBg")
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(RcxCyan.copy(alpha = bgAlpha * 0.9f))
                    .clickable { onSelect(opt) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    opt,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isSel) RcxOnAccent else RcxMuted,
                    fontWeight = if (isSel) FontWeight.ExtraBold else FontWeight.SemiBold
                )
            }
        }
    }
}

/** Secondary outlined button with the same press feedback. */
@Composable
fun GhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: Color = RcxCyan,
    icon: ImageVector? = null
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, tween(120), label = "ghostScale")
    Box(
        modifier = modifier
            .scale(scale)
            .height(48.dp)
            .clip(RcxRadius.field)
            .background(accent.copy(alpha = if (enabled) 0.08f else 0.03f))
            .border(1.dp, accent.copy(alpha = if (enabled) 0.6f else 0.25f), RcxRadius.field)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(7.dp))
            }
            Text(text, style = MaterialTheme.typography.labelLarge, color = if (enabled) accent else RcxSlate)
        }
    }
}

/** Label + neon switch row used by every Settings toggle (v2). */
@Composable
fun NeonSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    accent: Color = RcxCyan
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = RcxText)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.width(10.dp))
        androidx.compose.material3.Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = androidx.compose.material3.SwitchDefaults.colors(
                checkedThumbColor = RcxOnAccent,
                checkedTrackColor = accent,
                checkedBorderColor = accent,
                uncheckedThumbColor = RcxMuted,
                uncheckedTrackColor = RcxSurfaceHi,
                uncheckedBorderColor = RcxBorder
            )
        )
    }
}

/** Real clipboard copy with visible confirmation. Never throws. Shared by
 *  the generator / bulk-add / DNS surfaces. */
fun copyTextToClipboard(
    context: android.content.Context,
    label: String,
    text: String,
    notify: (String) -> Unit,
    confirmMessage: String
) {
    try {
        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
            as? android.content.ClipboardManager
        if (clipboard == null) {
            notify("Clipboard is not available on this phone")
            return
        }
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText(label, text))
        notify(confirmMessage)
    } catch (t: Throwable) {
        notify("Copy failed: ${t.message ?: "unknown error"}")
    }
}

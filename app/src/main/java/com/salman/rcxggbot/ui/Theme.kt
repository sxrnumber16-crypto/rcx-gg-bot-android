package com.salman.rcxggbot.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ---------------------------------------------------------------------------
// RCX NEON CYBER palette — near-black base, neon accents, matching the
// original code's "NEON CYBER TERMINAL" identity.
//
// v2 (feature 28): the two accent colours are THEME-DRIVEN. RcxCyan /
// RcxMagenta / RcxAccentBrush are custom getters over RcxThemeState, so
// switching the theme in Settings recolours the whole app immediately
// (every screen reads the accents through these getters during composition).
// Status colours (emerald/amber/red) stay fixed — they are semantic.
// ---------------------------------------------------------------------------

/** Selectable accent themes (v2 feature 28). Keys match SettingsStore. */
enum class RcxThemeChoice(
    val key: String,
    val label: String,
    val primary: Color,
    val secondary: Color
) {
    CYAN("cyan", "Neon Cyan", Color(0xFF33E5FF), Color(0xFFFF3DF2)),
    MATRIX("green", "Matrix Green", Color(0xFF3DFF62), Color(0xFFB6FF3D)),
    PURPLE("purple", "Royal Purple", Color(0xFFB26BFF), Color(0xFF5E8BFF)),
    CRIMSON("red", "Crimson Red", Color(0xFFFF4757), Color(0xFFFF8A3D));

    companion object {
        fun fromKey(key: String): RcxThemeChoice =
            entries.firstOrNull { it.key == key } ?: CYAN
    }
}

/** Live theme holder — writing [choice] recomposes everything that reads
 *  the accent getters below. Seeded from SettingsStore at app start and
 *  updated by the Settings theme picker. */
object RcxThemeState {
    var choice by mutableStateOf(RcxThemeChoice.CYAN)
}

val RcxBg = Color(0xFF05070D)
val RcxBgDeep = Color(0xFF03040A)
val RcxSurface = Color(0xFF0B1120)
val RcxSurfaceHi = Color(0xFF111A30)
val RcxBorder = Color(0xFF1E2B4A)

/** Primary neon accent (theme-driven). */
val RcxCyan: Color get() = RcxThemeState.choice.primary

/** Secondary neon accent (theme-driven). */
val RcxMagenta: Color get() = RcxThemeState.choice.secondary

val RcxEmerald = Color(0xFF2DFFA6)
val RcxAmber = Color(0xFFFFC44D)
val RcxRed = Color(0xFFFF5470)
val RcxText = Color(0xFFE8F4FF)
val RcxMuted = Color(0xFF8FA3C8)
val RcxSlate = Color(0xFF5B6B8C)

val RcxScreenBrush = Brush.verticalGradient(
    colors = listOf(Color(0xFF070B16), RcxBg, RcxBgDeep)
)
val RcxCardBrush = Brush.linearGradient(
    colors = listOf(Color(0xFF101A33), Color(0xFF0A1122))
)

/** Accent gradient (theme-driven — buttons, highlights). */
val RcxAccentBrush: Brush
    get() = Brush.horizontalGradient(colors = listOf(RcxCyan, RcxMagenta))

// Bold display typography for headings/stats (gaming feel), clean body text.
private val RcxTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Black,
        fontSize = 30.sp, letterSpacing = 0.5.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.ExtraBold,
        fontSize = 21.sp, letterSpacing = 0.4.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold,
        fontSize = 18.sp, letterSpacing = 0.3.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold,
        fontSize = 15.sp, letterSpacing = 0.3.sp
    ),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.5.sp, lineHeight = 17.sp, color = RcxMuted),
    labelLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 14.sp, letterSpacing = 0.6.sp),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
        fontSize = 10.5.sp, letterSpacing = 1.2.sp
    )
)

private val RcxShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp)
)

@Composable
fun RcxTheme(content: @Composable () -> Unit) {
    // Reading RcxThemeState.choice here re-derives the Material scheme when
    // the theme changes, so Material components follow the accents too.
    val choice = RcxThemeState.choice
    val colors = darkColorScheme(
        primary = choice.primary,
        onPrimary = Color(0xFF02131A),
        secondary = choice.secondary,
        onSecondary = Color(0xFF1A0218),
        tertiary = RcxEmerald,
        background = RcxBg,
        onBackground = RcxText,
        surface = RcxSurface,
        onSurface = RcxText,
        surfaceVariant = RcxSurfaceHi,
        onSurfaceVariant = RcxMuted,
        outline = RcxBorder,
        error = RcxRed,
        onError = Color.White
    )
    MaterialTheme(colorScheme = colors, typography = RcxTypography, shapes = RcxShapes) {
        content()
    }
}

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

/** Text/icons drawn ON an accent fill (buttons, selected segments). */
val RcxOnAccent = Color(0xFF04121A)

// v2.1 redesign: the screen brush is flattened to near-solid tones — the dark
// identity stays, the gradient-glow treatment goes. (Symbol kept: MainActivity
// paints the root with it.)
val RcxScreenBrush = Brush.verticalGradient(
    colors = listOf(Color(0xFF060912), RcxBg, RcxBg)
)
// Card fill: two close surface tones (flat, border-defined — no glow shadow).
val RcxCardBrush = Brush.linearGradient(
    colors = listOf(Color(0xFF0D1526), Color(0xFF0B1120))
)

/** Corner-radius tokens — the ONLY radii screens/components may use. */
object RcxRadius {
    val extraSmall = RoundedCornerShape(6.dp)
    val small = RoundedCornerShape(10.dp)
    val field = RoundedCornerShape(12.dp)
    val button = RoundedCornerShape(14.dp)
    val medium = RoundedCornerShape(16.dp)
    val card = RoundedCornerShape(20.dp)
    val extraLarge = RoundedCornerShape(28.dp)
    val pill = RoundedCornerShape(percent = 50)
}

/** Accent gradient (theme-driven — buttons, highlights). */
val RcxAccentBrush: Brush
    get() = Brush.horizontalGradient(colors = listOf(RcxCyan, RcxMagenta))

// Complete M3 type scale (v2.1): bold display type for headings/stats
// (gaming feel), clean body text, monospace reserved for labels/data.
private val RcxTypography = Typography(
    displayMedium = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Black,
        fontSize = 45.sp, lineHeight = 52.sp, letterSpacing = 0.5.sp
    ),
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Black,
        fontSize = 30.sp, lineHeight = 38.sp, letterSpacing = 0.5.sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.ExtraBold,
        fontSize = 26.sp, lineHeight = 34.sp, letterSpacing = 0.4.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.ExtraBold,
        fontSize = 21.sp, lineHeight = 28.sp, letterSpacing = 0.4.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold,
        fontSize = 18.sp, lineHeight = 24.sp, letterSpacing = 0.3.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold,
        fontSize = 15.sp, lineHeight = 21.sp, letterSpacing = 0.3.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold,
        fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.3.sp
    ),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.5.sp, lineHeight = 17.sp, color = RcxMuted),
    labelLarge = TextStyle(
        fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.6.sp
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Bold, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.6.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
        fontSize = 10.5.sp, lineHeight = 14.sp, letterSpacing = 1.2.sp
    )
)

private val RcxShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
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

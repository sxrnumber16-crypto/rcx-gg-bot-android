package com.salman.rcxggbot.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ---------------------------------------------------------------------------
// RCX NEON CYBER palette — near-black base, cyan + magenta neon accents,
// matching the original code's "NEON CYBER TERMINAL" identity.
// ---------------------------------------------------------------------------
val RcxBg = Color(0xFF05070D)
val RcxBgDeep = Color(0xFF03040A)
val RcxSurface = Color(0xFF0B1120)
val RcxSurfaceHi = Color(0xFF111A30)
val RcxBorder = Color(0xFF1E2B4A)
val RcxCyan = Color(0xFF33E5FF)
val RcxMagenta = Color(0xFFFF3DF2)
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
val RcxAccentBrush = Brush.horizontalGradient(
    colors = listOf(RcxCyan, RcxMagenta)
)

private val RcxColors = darkColorScheme(
    primary = RcxCyan,
    onPrimary = Color(0xFF02131A),
    secondary = RcxMagenta,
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
    MaterialTheme(colorScheme = RcxColors, typography = RcxTypography, shapes = RcxShapes) {
        content()
    }
}

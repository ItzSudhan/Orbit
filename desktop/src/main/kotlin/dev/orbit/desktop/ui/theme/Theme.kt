package dev.orbit.desktop.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** "Periwinkle" tokens (design/DESIGN.md). */
@Immutable
data class OrbitColors(
    val canvas: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val surfaceSunken: Color,
    val primary: Color,
    val primarySoft: Color,
    val primaryInk: Color,
    val accent: Color,
    val accentInk: Color,
    val ink: Color,
    val inkMuted: Color,
    val inkFaint: Color,
    val danger: Color,
    val success: Color,
    val chartRed: Color,
    val chartGrey: Color,
    val shadow: Color,
    val isDark: Boolean,
)

val LightColors = OrbitColors(
    canvas = Color(0xFFE3E8F6), surface = Color(0xFFF7F8FD), surfaceRaised = Color(0xFFFFFFFF), surfaceSunken = Color(0xFFECEFF9),
    primary = Color(0xFF5B7FDB), primarySoft = Color(0xFF9DB2EC), primaryInk = Color.White,
    accent = Color(0xFFF4F3A6), accentInk = Color(0xFF1A1A1A),
    ink = Color(0xFF16171C), inkMuted = Color(0xFF8A90A6), inkFaint = Color(0xFFB9BED0),
    danger = Color(0xFFF0453A), success = Color(0xFF3CC48A), chartRed = Color(0xFFE8473F), chartGrey = Color(0xFFC9CDDA),
    shadow = Color(0x1628376E), isDark = false,
)

val DarkColors = OrbitColors(
    canvas = Color(0xFF12141C), surface = Color(0xFF1B1E2A), surfaceRaised = Color(0xFF252938), surfaceSunken = Color(0xFF161924),
    primary = Color(0xFF6E8FE6), primarySoft = Color(0xFF3E4F86), primaryInk = Color.White,
    accent = Color(0xFFE8E69A), accentInk = Color(0xFF1A1A1A),
    ink = Color(0xFFF1F2F7), inkMuted = Color(0xFF8C92A8), inkFaint = Color(0xFF4A5068),
    danger = Color(0xFFF0453A), success = Color(0xFF3CC48A), chartRed = Color(0xFFE8473F), chartGrey = Color(0xFF4A5068),
    shadow = Color(0x00000000), isDark = true,
)

private fun fontBytes(name: String): ByteArray =
    OrbitColors::class.java.getResourceAsStream("/fonts/$name")?.readBytes() ?: error("missing font $name")

val Outfit: FontFamily by lazy {
    FontFamily(
        Font("Outfit-Regular", fontBytes("Outfit-Regular.ttf"), FontWeight.Normal),
        Font("Outfit-Medium", fontBytes("Outfit-Medium.ttf"), FontWeight.Medium),
        Font("Outfit-SemiBold", fontBytes("Outfit-SemiBold.ttf"), FontWeight.SemiBold),
        Font("Outfit-Bold", fontBytes("Outfit-Bold.ttf"), FontWeight.Bold),
    )
}

/** Type scale ×1.05 for desktop (DESIGN.md allows 1.0–1.1). */
@Immutable
data class OrbitType(
    val display: TextStyle,
    val title1: TextStyle,
    val title2: TextStyle,
    val headline: TextStyle,
    val body: TextStyle,
    val label: TextStyle,
    val caption: TextStyle,
)

fun orbitType(): OrbitType {
    val f = Outfit
    return OrbitType(
        display = TextStyle(fontFamily = f, fontSize = 36.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp, lineHeight = 40.sp),
        title1 = TextStyle(fontFamily = f, fontSize = 27.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp, lineHeight = 32.sp),
        title2 = TextStyle(fontFamily = f, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp, lineHeight = 26.sp),
        headline = TextStyle(fontFamily = f, fontSize = 16.5.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp),
        body = TextStyle(fontFamily = f, fontSize = 15.5.sp, fontWeight = FontWeight.Normal, lineHeight = 22.sp),
        label = TextStyle(fontFamily = f, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, lineHeight = 18.sp),
        caption = TextStyle(fontFamily = f, fontSize = 12.5.sp, fontWeight = FontWeight.Normal, lineHeight = 17.sp),
    )
}

object Radii {
    val xl = 32.dp
    val lg = 26.dp
    val md = 18.dp
}

object Space {
    val gap = 16.dp
    val pad = 24.dp
}

val LocalOrbitColors = staticCompositionLocalOf { LightColors }
val LocalOrbitType = staticCompositionLocalOf<OrbitType> { error("no type") }

object Orbit {
    val colors: OrbitColors @Composable get() = LocalOrbitColors.current
    val type: OrbitType @Composable get() = LocalOrbitType.current
}

@Composable
fun OrbitTheme(dark: Boolean, content: @Composable () -> Unit) {
    val c = if (dark) DarkColors else LightColors
    val type = orbitType()
    val scheme = if (dark) darkColorScheme(primary = c.primary, background = c.canvas, surface = c.surface, onSurface = c.ink, onBackground = c.ink)
    else lightColorScheme(primary = c.primary, background = c.canvas, surface = c.surface, onSurface = c.ink, onBackground = c.ink)
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalOrbitColors provides c,
            LocalOrbitType provides type,
            LocalTextSelectionColors provides TextSelectionColors(c.primary, c.primary.copy(alpha = 0.3f)),
            content = content,
        )
    }
}

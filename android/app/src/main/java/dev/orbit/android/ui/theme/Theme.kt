package dev.orbit.android.ui.theme

import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.orbit.android.data.LinkKind

/** Light, airy palette from the reference design (periwinkle accent, navy ink, mint battery). */
object OrbitColors {
    val Bg = Color(0xFFF5F6FD)
    val Card = Color(0xFFFFFFFF)
    val CardBorder = Color(0xFFEDEFFA)
    val Ink = Color(0xFF1B1E3C)
    val Sub = Color(0xFF8A8FA8)
    val Faint = Color(0xFFDADDF2)
    val Accent = Color(0xFF6E7BF2)
    val AccentSoft = Color(0xFFEEF0FE)
    val AccentDeep = Color(0xFF4F5BD5)
    val Teal = Color(0xFF14C4A0)
    val Mint = Color(0xFF6FE7C1)
    val Green = Color(0xFF22C55E)
    val Blue = Color(0xFF4C8DF6)
    val Pink = Color(0xFFF2508A)
    val Purple = Color(0xFF9B6CF2)
    val Orange = Color(0xFFFF9F43)
    val Red = Color(0xFFEF4565)
    val Amber = Color(0xFFF5A524)

    // Legacy names used across screens.
    val TextHi = Ink
    val TextLo = Sub
    val Violet = Accent
    val Cyan = Blue
    val Magenta = Pink
    val Lime = Green
    val Indigo = AccentDeep
    val Void = Bg
    val Night = Card

    fun link(kind: LinkKind?): Color = when (kind) {
        LinkKind.WIFI -> Blue
        LinkKind.TAILSCALE -> Teal
        LinkKind.BLUETOOTH -> Purple
        LinkKind.RELAY -> Orange
        null -> Sub
    }
}

fun LinkKind.label(): String = when (this) {
    LinkKind.WIFI -> "Wi-Fi / LAN"
    LinkKind.TAILSCALE -> "Tailscale"
    LinkKind.BLUETOOTH -> "Bluetooth"
    LinkKind.RELAY -> "Relay"
}

/** Background wash colors; follow dynamic color when enabled. */
@Immutable
data class AuroraPalette(val a: Color, val b: Color, val c: Color, val d: Color, val bg: Color)

val LocalAurora = staticCompositionLocalOf {
    AuroraPalette(Color(0xFFDDE1FF), Color(0xFFE9E3FF), Color(0xFFDDF6EE), Color(0xFFFBE6F2), OrbitColors.Bg)
}

private val OrbitLight = lightColorScheme(
    primary = OrbitColors.Accent,
    onPrimary = Color.White,
    primaryContainer = OrbitColors.AccentSoft,
    onPrimaryContainer = OrbitColors.AccentDeep,
    secondary = OrbitColors.Teal,
    tertiary = OrbitColors.Pink,
    background = OrbitColors.Bg,
    onBackground = OrbitColors.Ink,
    surface = OrbitColors.Card,
    onSurface = OrbitColors.Ink,
    surfaceVariant = Color(0xFFF0F1FA),
    onSurfaceVariant = OrbitColors.Sub,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color(0xFFF3F4FC),
    outline = Color(0xFFD5D8EE),
    outlineVariant = OrbitColors.CardBorder,
    error = OrbitColors.Red,
)

private val OrbitType = Typography().let { t ->
    t.copy(
        displaySmall = t.displaySmall.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp, color = OrbitColors.Ink),
        headlineLarge = t.headlineLarge.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.6).sp),
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.4).sp),
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = t.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = t.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        labelSmall = t.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp),
    )
}

val MonoDigits = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)

@Composable
fun OrbitTheme(dynamic: Boolean = false, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val scheme: ColorScheme = if (dynamic && Build.VERSION.SDK_INT >= 31) {
        dynamicLightColorScheme(ctx).copy(background = OrbitColors.Bg, surface = OrbitColors.Card)
    } else OrbitLight
    val aurora = if (dynamic && Build.VERSION.SDK_INT >= 31)
        AuroraPalette(scheme.primaryContainer, scheme.secondaryContainer, scheme.tertiaryContainer, scheme.primaryContainer, OrbitColors.Bg)
    else LocalAurora.current
    CompositionLocalProvider(LocalAurora provides aurora) {
        MaterialTheme(colorScheme = scheme, typography = OrbitType, content = content)
    }
}

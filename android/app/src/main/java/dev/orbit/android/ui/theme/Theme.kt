package dev.orbit.android.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.orbit.android.R
import dev.orbit.android.data.LinkKind

/** "Periwinkle" design tokens (design/DESIGN.md). */
@Immutable
data class OrbitPalette(
    val canvas: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val surfaceSunken: Color,
    val primary: Color,
    val primarySoft: Color,
    val primaryInk: Color = Color.White,
    val accent: Color,
    val accentInk: Color = Color(0xFF1A1A1A),
    val ink: Color,
    val inkMuted: Color,
    val inkFaint: Color,
    val danger: Color = Color(0xFFF0453A),
    val success: Color = Color(0xFF3CC48A),
    val chartRed: Color = Color(0xFFE8473F),
    val chartGrey: Color = Color(0xFFC9CDDA),
    val isDark: Boolean = false,
    /** Card shadow tint (rgba(40,55,110,0.06) on light; none on dark). */
    val shadow: Color = Color(0x0F28376E),
)

val LightPalette = OrbitPalette(
    canvas = Color(0xFFE3E8F6),
    surface = Color(0xFFF7F8FD),
    surfaceRaised = Color(0xFFFFFFFF),
    surfaceSunken = Color(0xFFECEFF9),
    primary = Color(0xFF5B7FDB),
    primarySoft = Color(0xFF9DB2EC),
    accent = Color(0xFFF4F3A6),
    ink = Color(0xFF16171C),
    inkMuted = Color(0xFF8A90A6),
    inkFaint = Color(0xFFB9BED0),
)

val DarkPalette = OrbitPalette(
    canvas = Color(0xFF12141C),
    surface = Color(0xFF1B1E2A),
    surfaceRaised = Color(0xFF252938),
    surfaceSunken = Color(0xFF161924),
    primary = Color(0xFF6E8FE6),
    primarySoft = Color(0xFF3E4F86),
    accent = Color(0xFFE8E69A),
    ink = Color(0xFFF1F2F7),
    inkMuted = Color(0xFF8C92A8),
    inkFaint = Color(0xFF4A5068),
    chartGrey = Color(0xFF4A5068),
    isDark = true,
    shadow = Color.Transparent,
)

val Outfit = FontFamily(
    Font(R.font.outfit_regular, FontWeight.Normal),
    Font(R.font.outfit_medium, FontWeight.Medium),
    Font(R.font.outfit_semibold, FontWeight.SemiBold),
    Font(R.font.outfit_bold, FontWeight.Bold),
)

/** Type scale from DESIGN.md. Colors are applied at the call site. */
@Immutable
object OrbitType {
    val display = TextStyle(fontFamily = Outfit, fontSize = 34.sp, lineHeight = 38.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp)
    val title1 = TextStyle(fontFamily = Outfit, fontSize = 26.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp)
    val title2 = TextStyle(fontFamily = Outfit, fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp)
    val headline = TextStyle(fontFamily = Outfit, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
    val body = TextStyle(fontFamily = Outfit, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Normal)
    val label = TextStyle(fontFamily = Outfit, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium)
    val caption = TextStyle(fontFamily = Outfit, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal)
}

object OrbitShapes {
    val xl = 32.dp
    val lg = 26.dp
    val md = 18.dp
}

val LocalPalette = staticCompositionLocalOf { LightPalette }

/** Accessor: `Orbit.colors.primary`, `Orbit.type.title1`. */
object Orbit {
    val colors: OrbitPalette
        @Composable @ReadOnlyComposable get() = LocalPalette.current
    val type get() = OrbitType
}

fun LinkKind.label(): String = when (this) {
    LinkKind.WIFI -> "Wi-Fi"
    LinkKind.TAILSCALE -> "Tailscale"
    LinkKind.BLUETOOTH -> "Bluetooth"
    LinkKind.RELAY -> "Relay"
}

private val MaterialType = Typography().let { t ->
    fun TextStyle.o() = copy(fontFamily = Outfit)
    Typography(
        displayLarge = t.displayLarge.o(), displayMedium = t.displayMedium.o(), displaySmall = t.displaySmall.o(),
        headlineLarge = t.headlineLarge.o(), headlineMedium = t.headlineMedium.o(), headlineSmall = t.headlineSmall.o().copy(fontWeight = FontWeight.SemiBold),
        titleLarge = t.titleLarge.o().copy(fontWeight = FontWeight.SemiBold), titleMedium = t.titleMedium.o().copy(fontWeight = FontWeight.SemiBold), titleSmall = t.titleSmall.o(),
        bodyLarge = t.bodyLarge.o(), bodyMedium = t.bodyMedium.o(), bodySmall = t.bodySmall.o(),
        labelLarge = t.labelLarge.o(), labelMedium = t.labelMedium.o(), labelSmall = t.labelSmall.o(),
    )
}

/**
 * Orbit theme. Follows the system dark mode. With [dynamic] (Android 12+) the periwinkle primary
 * is swapped for the wallpaper accent; everything else stays on the Periwinkle tokens.
 */
@Composable
fun OrbitTheme(dynamic: Boolean = false, dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val palette = remember(dynamic, dark) {
        val base = if (dark) DarkPalette else LightPalette
        if (dynamic && Build.VERSION.SDK_INT >= 31) {
            val dyn = if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
            base.copy(primary = if (dark) dyn.primary else dyn.primary, primarySoft = if (dark) dyn.primaryContainer.copy(alpha = 1f) else dyn.inversePrimary)
        } else base
    }
    val scheme = remember(palette) {
        val p = palette
        if (p.isDark) darkColorScheme(
            primary = p.primary, onPrimary = p.primaryInk, primaryContainer = p.primarySoft, onPrimaryContainer = p.ink,
            secondary = p.primary, background = p.canvas, onBackground = p.ink, surface = p.surface, onSurface = p.ink,
            surfaceVariant = p.surfaceSunken, onSurfaceVariant = p.inkMuted, surfaceContainer = p.surface,
            surfaceContainerLow = p.surface, surfaceContainerHigh = p.surfaceRaised, surfaceContainerHighest = p.surfaceRaised,
            surfaceContainerLowest = p.surfaceSunken, outline = p.inkFaint, outlineVariant = p.surfaceSunken, error = p.danger,
            inverseSurface = p.ink, inverseOnSurface = p.canvas,
        ) else lightColorScheme(
            primary = p.primary, onPrimary = p.primaryInk, primaryContainer = p.primarySoft, onPrimaryContainer = p.ink,
            secondary = p.primary, background = p.canvas, onBackground = p.ink, surface = p.surface, onSurface = p.ink,
            surfaceVariant = p.surfaceSunken, onSurfaceVariant = p.inkMuted, surfaceContainer = p.surface,
            surfaceContainerLow = p.surface, surfaceContainerHigh = p.surfaceRaised, surfaceContainerHighest = p.surfaceRaised,
            surfaceContainerLowest = p.surfaceRaised, outline = p.inkFaint, outlineVariant = p.surfaceSunken, error = p.danger,
            inverseSurface = p.ink, inverseOnSurface = p.canvas,
        )
    }
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = scheme, typography = MaterialType, content = content)
    }
}

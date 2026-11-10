package dev.orbit.android.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.orbit.android.ui.theme.OrbitColors

/** The background registers as the haze source; the floating nav bar frosts it (RenderEffect on 31+). */
val LocalHaze = staticCompositionLocalOf<HazeState?> { null }

private val frostStyle = HazeStyle(
    backgroundColor = OrbitColors.Bg,
    tint = HazeTint(Color.White.copy(alpha = 0.72f)),
    blurRadius = 24.dp,
    noiseFactor = 0f,
    fallbackTint = HazeTint(Color.White.copy(alpha = 0.96f)),
)

/** White card with a large, soft, periwinkle-tinted shadow. */
@Composable
fun Modifier.glass(shape: Shape = RoundedCornerShape(26.dp), borderAlpha: Float = 1f, tint: Color = Color.Transparent, elevation: Dp = 14.dp): Modifier =
    this
        .shadow(elevation, shape, clip = false, ambientColor = OrbitColors.Accent.copy(alpha = 0.10f), spotColor = OrbitColors.Accent.copy(alpha = 0.16f))
        .clip(shape)
        .background(OrbitColors.Card)
        .background(tint)
        .border(1.dp, OrbitColors.CardBorder.copy(alpha = borderAlpha), shape)

/** Frosted translucent white (floating bars). */
@Composable
fun Modifier.frosted(shape: Shape = RoundedCornerShape(30.dp)): Modifier {
    val haze = LocalHaze.current
    val base = this
        .shadow(24.dp, shape, clip = false, ambientColor = OrbitColors.Accent.copy(alpha = 0.14f), spotColor = OrbitColors.Accent.copy(alpha = 0.22f))
        .clip(shape)
    return (if (haze != null) base.hazeEffect(state = haze, style = frostStyle) else base.background(Color.White.copy(alpha = 0.96f)))
        .border(1.dp, Color.White, shape)
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(26.dp),
    padding: PaddingValues = PaddingValues(20.dp),
    tint: Color = Color.Transparent,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.98f else 1f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow), label = "press")
    val haptic = LocalHapticFeedback.current
    Column(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .glass(shape, tint = tint)
            .then(if (onClick != null) Modifier.clickable(interaction, ripple(color = OrbitColors.Accent)) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick()
            } else Modifier)
            .padding(padding),
        content = content,
    )
}

/** Pastel circular badge (used for icons). */
@Composable
fun Glow(color: Color, size: Dp, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier.clip(CircleShape).background(Brush.radialGradient(listOf(color.copy(alpha = 0.22f), color.copy(alpha = 0.08f)))),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

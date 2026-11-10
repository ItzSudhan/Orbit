package dev.orbit.android.ui.components

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.orbit.android.data.LinkKind
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.ui.theme.OrbitColors
import dev.orbit.android.ui.theme.label
import uniffi.orbit_core.DeviceInfo

// ---------- shared element plumbing ----------

val LocalSharedScope = compositionLocalOf<SharedTransitionScope?> { null }
val LocalNavScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

@Composable
fun Modifier.sharedBoundsKey(key: String): Modifier {
    val shared = LocalSharedScope.current ?: return this
    val nav = LocalNavScope.current ?: return this
    return with(shared) {
        this@sharedBoundsKey.sharedBounds(
            rememberSharedContentState(key), nav,
            boundsTransform = { _, _ -> spring(dampingRatio = 0.82f, stiffness = 380f) },
        )
    }
}

@Composable
fun Modifier.sharedElementKey(key: String): Modifier {
    val shared = LocalSharedScope.current ?: return this
    val nav = LocalNavScope.current ?: return this
    return with(shared) {
        this@sharedElementKey.sharedElement(
            rememberSharedContentState(key), nav,
            boundsTransform = { _, _ -> spring(dampingRatio = 0.8f, stiffness = 380f) },
        )
    }
}

// ---------- feature metadata ----------

data class Feature(val route: String, val title: String, val subtitle: String, val icon: ImageVector, val colors: List<Color>)

@Composable
fun FeatureIcon(f: Feature, size: Dp = 46.dp, modifier: Modifier = Modifier) {
    val c = f.colors.first()
    Box(
        modifier.size(size).clip(CircleShape)
            .background(Brush.linearGradient(listOf(c.copy(alpha = 0.20f), c.copy(alpha = 0.10f)))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(f.icon, null, tint = c, modifier = Modifier.size(size * 0.5f))
    }
}

/** Quick action tile: white card, pastel circular badge, label. */
@Composable
fun FeatureTile(f: Feature, modifier: Modifier = Modifier, badge: String? = null, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.93f else 1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium), label = "tile")
    val haptic = LocalHapticFeedback.current
    Box(modifier.graphicsLayer { scaleX = scale; scaleY = scale }) {
        Column(
            Modifier
                .fillMaxWidth()
                .sharedBoundsKey("feature-${f.route}")
                .glass(RoundedCornerShape(22.dp), elevation = 8.dp)
                .clickable(interaction, ripple(color = f.colors.first())) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick()
                }
                .padding(vertical = 16.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FeatureIcon(f, 44.dp)
            Text(f.title, style = MaterialTheme.typography.labelLarge, color = OrbitColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (badge != null) {
            Text(
                badge, style = MaterialTheme.typography.labelSmall, color = Color.White, fontSize = 9.sp,
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).clip(CircleShape).background(f.colors.first()).padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

// ---------- screen scaffold ----------

/** Screen chrome: optional back button, a shared-bounds header with the feature badge, scrolling body. */
@Composable
fun OrbitScreen(
    title: String,
    onBack: (() -> Unit)?,
    feature: Feature? = null,
    subtitle: String? = null,
    scroll: Boolean = true,
    bottomInset: Dp = 0.dp,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                IconButton(onClick = onBack, modifier = Modifier.glass(CircleShape, elevation = 6.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = OrbitColors.Ink)
                }
            }
            Spacer(Modifier.weight(1f))
            actions()
        }
        val body = Modifier.fillMaxWidth().weight(1f).let { if (scroll) it.verticalScroll(rememberScrollState()) else it }
        Column(body.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(
                Modifier.fillMaxWidth().then(if (feature != null) Modifier.sharedBoundsKey("feature-${feature.route}") else Modifier).padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (feature != null) { FeatureIcon(feature, 52.dp); Spacer(Modifier.width(16.dp)) }
                Column {
                    Text(title, style = MaterialTheme.typography.headlineMedium, color = OrbitColors.Ink)
                    if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = OrbitColors.Sub)
                }
            }
            content()
            if (scroll) {
                Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
                Spacer(Modifier.height(16.dp + bottomInset))
            }
        }
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, color = OrbitColors.TextLo, modifier = modifier.padding(start = 4.dp, top = 6.dp))
}

// ---------- buttons ----------

@Composable
fun GradientButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    colors: List<Color> = listOf(OrbitColors.Accent, Color(0xFF8C97F7)),
    enabled: Boolean = true,
    height: Dp = 54.dp,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, spring(dampingRatio = 0.5f), label = "btn")
    val haptic = LocalHapticFeedback.current
    Row(
        modifier
            .height(height)
            .graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (enabled) 1f else 0.4f }
            .shadow(12.dp, RoundedCornerShape(height / 2), clip = false, ambientColor = colors.first().copy(alpha = 0.3f), spotColor = colors.first().copy(alpha = 0.4f))
            .clip(RoundedCornerShape(height / 2))
            .background(Brush.horizontalGradient(colors))
            .clickable(interaction, ripple(color = Color.White), enabled = enabled) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress); onClick()
            }
            .padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(10.dp)) }
        Text(text, color = Color.White, style = MaterialTheme.typography.labelLarge, fontSize = 15.sp)
    }
}

@Composable
fun GlassButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, tint: Color = OrbitColors.Ink, enabled: Boolean = true, onClick: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    Row(
        modifier
            .height(46.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .glass(RoundedCornerShape(23.dp), elevation = 6.dp)
            .clickable(enabled = enabled) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick() }
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) { Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, color = tint, style = MaterialTheme.typography.labelLarge)
    }
}

// ---------- device bits ----------

fun linkIcon(kind: LinkKind?): ImageVector = when (kind) {
    LinkKind.WIFI -> Icons.Rounded.Wifi
    LinkKind.BLUETOOTH -> Icons.Rounded.Bluetooth
    LinkKind.RELAY -> Icons.Rounded.Cloud
    LinkKind.TAILSCALE -> Icons.Rounded.Hub
    null -> Icons.Rounded.LinkOff
}

@Composable
fun TransportChips(d: DeviceInfo, modifier: Modifier = Modifier) {
    val active = OrbitRepository.linkKind(d)
    val kinds = d.transports.mapNotNull { OrbitRepository.linkKind(d, it) }.distinct()
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (kinds.isEmpty()) TransportChip(null, false, if (d.connected) "Linked" else "Offline")
        kinds.forEach { k -> TransportChip(k, k == active) }
    }
}

@Composable
fun TransportChip(kind: LinkKind?, active: Boolean, text: String? = null) {
    val c = OrbitColors.link(kind)
    Row(
        Modifier
            .clip(CircleShape)
            .background(if (active) OrbitColors.AccentSoft else Color(0xFFF4F5FB))
            .border(1.dp, if (active) OrbitColors.Accent.copy(alpha = 0.25f) else Color.Transparent, CircleShape)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(linkIcon(kind), null, tint = c, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(6.dp))
        Text(text ?: kind!!.label(), color = OrbitColors.Ink, style = MaterialTheme.typography.labelMedium)
        if (active) { Spacer(Modifier.width(2.dp)); Icon(Icons.Rounded.KeyboardArrowDown, null, tint = OrbitColors.Accent, modifier = Modifier.size(16.dp)) }
    }
}

/** Animated battery ring with a teal → mint gradient; a soft comet runs around the arc while charging. */
@Composable
fun BatteryRing(level: Int?, charging: Boolean, size: Dp = 88.dp, stroke: Dp = 8.dp, modifier: Modifier = Modifier) {
    val target = (level ?: 0) / 100f
    val sweep by animateFloatAsState(target, spring(dampingRatio = 0.8f, stiffness = 40f), label = "battery")
    val time = rememberAnimTime(charging && LocalAnimationsEnabled.current)
    val low = level != null && level < 20
    val c1 = if (low) OrbitColors.Red else OrbitColors.Teal
    val c2 = if (low) OrbitColors.Orange else OrbitColors.Mint
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val s = stroke.toPx()
            val tl = Offset(s / 2, s / 2)
            val sz = Size(this.size.width - s, this.size.height - s)
            drawArc(Color(0xFFEFF1F8), 0f, 360f, false, tl, sz, style = Stroke(s))
            rotate(-90f) {
                drawArc(
                    Brush.sweepGradient(0f to c1, sweep.coerceAtLeast(0.01f) to c2, 1f to c1),
                    0f, 360f * sweep, false, tl, sz, style = Stroke(s, cap = StrokeCap.Round),
                )
            }
            if (charging && sweep > 0.02f) {
                val a = (time.value * 90f) % (360f * sweep)
                rotate(-90f + a) {
                    val p = Offset(this.size.width - s / 2, this.size.height / 2)
                    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.95f), Color.White.copy(alpha = 0f)), p, s * 1.2f), s * 1.2f, p)
                }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (charging) Icon(Icons.Rounded.Bolt, null, tint = OrbitColors.Teal, modifier = Modifier.size(size * 0.2f))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(if (level == null) "—" else "$level", color = OrbitColors.Ink, fontWeight = FontWeight.ExtraBold, fontSize = (size.value * 0.24f).sp)
                if (level != null) Text("%", color = OrbitColors.Ink, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.11f).sp, modifier = Modifier.padding(bottom = (size.value * 0.03f).dp))
            }
        }
    }
}

@Composable
fun StatusDot(on: Boolean, color: Color = OrbitColors.Lime) {
    val time = rememberAnimTime(on && LocalAnimationsEnabled.current)
    Canvas(Modifier.size(14.dp)) {
        val p = (time.value % 1.6f) / 1.6f
        if (on) drawCircle(color.copy(alpha = (1 - p) * 0.5f), size.minDimension / 2 * (0.4f + p * 0.6f))
        drawCircle(if (on) color else OrbitColors.Faint, size.minDimension / 4.5f)
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    GlassCard(modifier.fillMaxWidth(), padding = PaddingValues(28.dp)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Glow(OrbitColors.Accent, 76.dp, Modifier.size(76.dp)) { Icon(icon, null, tint = OrbitColors.Accent, modifier = Modifier.size(34.dp)) }
            Text(title, style = MaterialTheme.typography.titleLarge, color = OrbitColors.Ink)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = OrbitColors.TextLo, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            action?.invoke()
        }
    }
}

@Composable
fun SettingRow(title: String, subtitle: String? = null, icon: ImageVector? = null, onClick: (() -> Unit)? = null, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).then(if (onClick != null) Modifier.clickable { onClick() } else Modifier).padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.size(38.dp).clip(CircleShape).background(OrbitColors.AccentSoft), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = OrbitColors.Accent, modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = OrbitColors.Ink)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = OrbitColors.TextLo)
        }
        Spacer(Modifier.width(8.dp))
        trailing()
    }
}

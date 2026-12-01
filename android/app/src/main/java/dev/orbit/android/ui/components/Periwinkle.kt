package dev.orbit.android.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.orbit.android.ui.theme.Orbit
import dev.orbit.android.ui.theme.OrbitPalette
import dev.orbit.android.ui.theme.OrbitShapes
import dev.orbit.android.ui.theme.OrbitType

// ---------------------------------------------------------------- motion

/** Spring from DESIGN.md: damping ~0.8, ~0.35 s response. */
fun <T> orbitSpring() = spring<T>(dampingRatio = 0.8f, stiffness = 320f)

/** Press feedback: scales to [pressedScale] with a spring, light haptic, ripple. */
@Composable
fun Modifier.pressable(
    onClick: (() -> Unit)?,
    enabled: Boolean = true,
    pressedScale: Float = 0.97f,
    shape: Shape? = null,
    rippleColor: Color = Color.Unspecified,
    haptic: Boolean = true,
): Modifier {
    if (onClick == null) return this
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) pressedScale else 1f, spring(dampingRatio = 0.8f, stiffness = 600f), label = "press")
    val h = LocalHapticFeedback.current
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .then(if (shape != null) Modifier.clip(shape) else Modifier)
        .clickable(interaction, ripple(color = rippleColor), enabled = enabled) {
            if (haptic) h.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        }
}

/** Practically flat card shadow (light theme only). */
fun Modifier.cardShadow(p: OrbitPalette, shape: Shape, elevation: Dp = 10.dp): Modifier =
    if (p.isDark) this else shadow(elevation, shape, clip = false, ambientColor = Color(0x1428376E), spotColor = Color(0x2628376E))

// ---------------------------------------------------------------- content colors

/** Secondary text color for the current surface (inkMuted, or translucent white on primary). */
val LocalMutedColor = compositionLocalOf { Color.Gray }

enum class Tone { Surface, Raised, Primary, Accent, Sunken }

@Composable
fun toneColors(tone: Tone): Triple<Color, Color, Color> {
    val c = Orbit.colors
    return when (tone) {
        Tone.Surface -> Triple(c.surface, c.ink, c.inkMuted)
        Tone.Raised -> Triple(c.surfaceRaised, c.ink, c.inkMuted)
        Tone.Primary -> Triple(c.primary, c.primaryInk, c.primaryInk.copy(alpha = 0.72f))
        Tone.Accent -> Triple(c.accent, c.accentInk, c.accentInk.copy(alpha = 0.6f))
        Tone.Sunken -> Triple(c.surfaceSunken, c.ink, c.inkMuted)
    }
}

@Composable
fun ProvideContent(color: Color, muted: Color, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalContentColor provides color, LocalMutedColor provides muted, content = content)

// ---------------------------------------------------------------- cards

@Composable
fun OrbitCard(
    modifier: Modifier = Modifier,
    tone: Tone = Tone.Surface,
    radius: Dp = OrbitShapes.lg,
    padding: PaddingValues = PaddingValues(20.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(radius)
    val (bg, fg, muted) = toneColors(tone)
    Column(
        modifier
            .pressable(onClick, shape = null)
            .cardShadow(Orbit.colors, shape, if (tone == Tone.Primary) 14.dp else 8.dp)
            .clip(shape)
            .background(bg)
            .padding(padding),
    ) { ProvideContent(fg, muted) { content() } }
}

/**
 * Primary hero card: yellow chip, eyebrow, big title, stat line, white ↗ circle, an optional glyph
 * on the right and an optional `primarySoft` band at the bottom.
 */
@Composable
fun HeroCard(
    title: String,
    modifier: Modifier = Modifier,
    chip: String? = null,
    chipIcon: ImageVector? = null,
    eyebrow: String? = null,
    stat: String? = null,
    glyph: ImageVector? = null,
    onOpen: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    bandLabel: String? = null,
    band: (@Composable RowScope.() -> Unit)? = null,
    extra: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val c = Orbit.colors
    val shape = RoundedCornerShape(OrbitShapes.xl)
    Column(
        modifier.pressable(onClick).cardShadow(c, shape, 16.dp).clip(shape).background(c.primary)
            .drawBehind { orbitArcs(c.primaryInk.copy(alpha = 0.10f)) },
    ) {
        ProvideContent(c.primaryInk, c.primaryInk.copy(alpha = 0.75f)) {
            Box(Modifier.fillMaxWidth()) {
                if (glyph != null) {
                    Icon(glyph, null, tint = c.primaryInk.copy(alpha = 0.14f), modifier = Modifier.align(Alignment.BottomEnd).offset(x = 30.dp, y = 14.dp).size(140.dp))
                }
                Column(Modifier.fillMaxWidth().padding(start = 22.dp, top = 20.dp, end = 20.dp, bottom = if (band != null) 16.dp else 22.dp)) {
                    Row(verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f)) {
                            if (chip != null) { StatusChip(chip, chipIcon); Spacer(Modifier.height(14.dp)) }
                            if (eyebrow != null) Text(eyebrow, style = OrbitType.label, color = LocalMutedColor.current, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (onOpen != null) CircleButton(Icons.Rounded.NorthEast, "Open", onOpen, size = 50.dp, container = Color.White, tint = Color(0xFF16171C))
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(title, style = OrbitType.title1, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth(0.78f))
                    if (stat != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(stat, style = OrbitType.headline.copy(fontWeight = FontWeight.Medium), color = LocalMutedColor.current.copy(alpha = 0.95f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    extra?.invoke(this)
                }
            }
            if (band != null) {
                Column(
                    Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 10.dp)
                        .clip(RoundedCornerShape(OrbitShapes.lg)).background(c.primaryInk.copy(alpha = 0.12f))
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                ) {
                    if (bandLabel != null) {
                        Text(bandLabel, style = OrbitType.label, color = c.primaryInk.copy(alpha = 0.85f), modifier = Modifier.padding(start = 6.dp, bottom = 8.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = band)
                }
            }
        }
    }
}

/** Soft decorative orbit lines (the reference's scribbles), drawn behind hero content. */
fun androidx.compose.ui.graphics.drawscope.DrawScope.orbitArcs(color: Color) {
    val w = size.width
    val h = size.height
    val s = Stroke(1.4.dp.toPx())
    drawOval(color, Offset(w * 0.35f, -h * 0.35f), Size(w * 0.95f, h * 0.95f), style = s)
    drawOval(color, Offset(w * 0.52f, -h * 0.12f), Size(w * 0.70f, h * 0.70f), style = s)
}

// ---------------------------------------------------------------- buttons & chips

@Composable
fun CircleButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    container: Color = Orbit.colors.surfaceRaised,
    tint: Color = Orbit.colors.ink,
    badge: Int? = null,
    dot: Boolean = false,
    enabled: Boolean = true,
) {
    Box(modifier.size(size)) {
        Box(
            Modifier.fillMaxSize().pressable(onClick, enabled, 0.92f, CircleShape).background(container, CircleShape)
                .graphicsLayer { alpha = if (enabled) 1f else 0.45f },
            contentAlignment = Alignment.Center,
        ) { Icon(icon, contentDescription, tint = tint, modifier = Modifier.size(size * 0.44f)) }
        if (badge != null && badge > 0) CountBadge(badge, Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp))
        else if (dot) Box(Modifier.align(Alignment.TopEnd).offset(x = (-9).dp, y = 9.dp).size(9.dp).background(Orbit.colors.danger, CircleShape))
    }
}

@Composable
fun CountBadge(n: Int, modifier: Modifier = Modifier) {
    Box(
        modifier.heightIn(min = 22.dp).widthIn(min = 22.dp).background(Orbit.colors.danger, CircleShape).padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center,
    ) { Text(if (n > 99) "99+" else "$n", color = Color.White, style = OrbitType.caption.copy(fontWeight = FontWeight.SemiBold, fontSize = 11.sp)) }
}

/** Circle button with a label underneath (feature shortcut). */
@Composable
fun IconTile(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, badge: Int? = null, size: Dp = 62.dp) {
    Column(modifier.width(size + 22.dp).pressable(onClick, pressedScale = 0.94f, haptic = true, rippleColor = Color.Transparent), horizontalAlignment = Alignment.CenterHorizontally) {
        CircleButton(icon, null, null, size = size, badge = badge)
        Spacer(Modifier.height(8.dp))
        Text(label, style = OrbitType.label, color = Orbit.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

@Composable
fun Pill(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tone: Tone = Tone.Raised,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    height: Dp = 36.dp,
) {
    val c = Orbit.colors
    val (bg0, fg0, _) = toneColors(tone)
    val bg by animateColorAsState(if (selected) c.primary else bg0, orbitSpring(), label = "pill")
    val fg = if (selected) c.primaryInk else fg0
    Row(
        modifier.height(height).pressable(onClick, pressedScale = 0.94f, shape = CircleShape).background(bg, CircleShape).padding(horizontal = if (icon != null) 12.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, tint = fg, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)) }
        Text(text, style = OrbitType.label, color = fg, maxLines = 1)
    }
}

/** Yellow accent chip (status, link type). */
@Composable
fun StatusChip(text: String, icon: ImageVector? = null, modifier: Modifier = Modifier, dotColor: Color? = null) {
    val c = Orbit.colors
    Row(modifier.height(30.dp).background(c.accent, CircleShape).padding(horizontal = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        if (dotColor != null) { Box(Modifier.size(7.dp).background(dotColor, CircleShape)); Spacer(Modifier.width(6.dp)) }
        if (icon != null) { Icon(icon, null, tint = c.accentInk, modifier = Modifier.size(15.dp)); Spacer(Modifier.width(5.dp)) }
        Text(text, style = OrbitType.label.copy(fontWeight = FontWeight.SemiBold), color = c.accentInk, maxLines = 1)
    }
}

/** Translucent pill for use on primary surfaces (hero bands). */
@Composable
fun BandPill(text: String, icon: ImageVector?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Orbit.colors
    Column(
        modifier.pressable(onClick, pressedScale = 0.93f, shape = RoundedCornerShape(22.dp))
            .background(c.primaryInk.copy(alpha = 0.22f), RoundedCornerShape(22.dp)).padding(horizontal = 6.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (icon != null) Icon(icon, null, tint = c.primaryInk, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(4.dp))
        Text(text, style = OrbitType.caption.copy(fontWeight = FontWeight.Medium), color = c.primaryInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Tall rounded pill: small caption on top, number/label below. Selected = primary. */
@Composable
fun DayPill(
    top: String?,
    main: String,
    selected: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    unselectedColor: Color = Orbit.colors.surfaceRaised,
    mainStyle: TextStyle = OrbitType.headline,
    height: Dp = 66.dp,
) {
    val c = Orbit.colors
    val bg by animateColorAsState(if (selected) c.primary else unselectedColor, orbitSpring(), label = "day")
    val fg = if (selected) c.primaryInk else c.ink
    Column(
        modifier.height(height).widthIn(min = 46.dp).pressable(onClick, pressedScale = 0.93f, shape = CircleShape).background(bg, CircleShape).padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        if (top != null) Text(top, style = OrbitType.caption, color = if (selected) fg.copy(alpha = 0.8f) else c.inkMuted, maxLines = 1)
        Text(main, style = mainStyle, color = fg, maxLines = 1)
    }
}

/** Row of equal-width DayPills inside a sunken track (segmented choice). */
@Composable
fun SegmentPills(
    options: List<Pair<String?, String>>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 60.dp,
) {
    Row(modifier.fillMaxWidth().background(Orbit.colors.surfaceSunken, CircleShape).padding(5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEachIndexed { i, (top, main) ->
            DayPill(top, main, i == selected, { onSelect(i) }, Modifier.weight(1f), unselectedColor = Color.Transparent, height = height, mainStyle = OrbitType.label.copy(fontWeight = FontWeight.SemiBold))
        }
    }
}

/** Dark pill with circular options; the selected one is white (view toggle). */
@Composable
fun FloatingSwitch(icons: List<Pair<ImageVector, String>>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val c = Orbit.colors
    Row(
        modifier.cardShadow(c, CircleShape, 12.dp).background(if (c.isDark) c.surfaceRaised else Color(0xFF9EA4B8), CircleShape).padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        icons.forEachIndexed { i, (icon, label) ->
            val sel = i == selected
            val bg by animateColorAsState(if (sel) Color.White else Color.Transparent, orbitSpring(), label = "fs")
            Box(Modifier.size(50.dp).pressable({ onSelect(i) }, pressedScale = 0.92f, shape = CircleShape).background(bg, CircleShape), contentAlignment = Alignment.Center) {
                Icon(icon, label, tint = if (sel) Color(0xFF16171C) else Color.White, modifier = Modifier.size(22.dp))
            }
        }
    }
}

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    tone: Tone = Tone.Primary,
    danger: Boolean = false,
    height: Dp = 54.dp,
) {
    val c = Orbit.colors
    val (bg0, fg0, _) = toneColors(tone)
    val bg = if (danger) c.danger else bg0
    val fg = if (danger) Color.White else fg0
    Row(
        modifier.height(height).graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .pressable(onClick, enabled, 0.96f, CircleShape).background(bg, CircleShape).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) { Icon(icon, null, tint = fg, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = OrbitType.headline.copy(fontSize = 15.sp), color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ---------------------------------------------------------------- data tiles

/**
 * Small square-ish card: icon in a sunken circle top-left, value top-right, a free middle slot
 * (mini chart, ring, text), label at the bottom. Optional danger count badge.
 */
@Composable
fun StatTile(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    value: String? = null,
    caption: String? = null,
    badge: Int? = null,
    tone: Tone = Tone.Surface,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val c = Orbit.colors
    OrbitCard(modifier, tone = tone, padding = PaddingValues(16.dp), onClick = onClick) {
        Row(verticalAlignment = Alignment.Top) {
            val iconBg = when (tone) { Tone.Primary -> Color.White; Tone.Accent -> Color.White.copy(alpha = 0.6f); else -> c.surfaceSunken }
            val iconFg = if (tone == Tone.Primary) Color(0xFF16171C) else c.ink
            Box(Modifier.size(42.dp).background(iconBg, CircleShape), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = if (tone == Tone.Accent) c.accentInk else iconFg, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.weight(1f))
            when {
                trailing != null -> trailing()
                badge != null && badge > 0 -> CountBadge(badge)
                value != null -> Text(value, style = OrbitType.headline, maxLines = 1, modifier = Modifier.padding(top = 10.dp, start = 6.dp))
            }
        }
        if (content != null) { Spacer(Modifier.height(12.dp)); content() } else Spacer(Modifier.height(28.dp))
        Spacer(Modifier.height(10.dp))
        Text(label, style = OrbitType.headline, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (caption != null) Text(caption, style = OrbitType.caption, color = LocalMutedColor.current, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Thin rounded vertical bars that grow in with a stagger. [values] are 0..1. */
@Composable
fun MiniBars(values: List<Float>, modifier: Modifier = Modifier, color: (Int, Float) -> Color, barWidth: Dp = 4.dp) {
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, tween(900)) }
    Canvas(modifier.fillMaxWidth().height(64.dp)) {
        if (values.isEmpty()) return@Canvas
        val n = values.size
        val bw = barWidth.toPx()
        val gap = ((size.width - bw * n) / (n - 1).coerceAtLeast(1)).coerceAtLeast(1f)
        val g = grow.value
        values.forEachIndexed { i, v ->
            val local = ((g * (n + 6) - i) / 6f).coerceIn(0f, 1f)
            val h = (size.height * v.coerceIn(0.06f, 1f)) * local
            if (h <= 0f) return@forEachIndexed
            val x = i * (bw + gap)
            drawRoundRect(color(i, v), Offset(x, size.height - h), Size(bw, h), CornerRadius(bw / 2))
        }
    }
}

@Composable
fun ProgressRing(
    progress: Float,
    modifier: Modifier = Modifier,
    size: Dp = 68.dp,
    stroke: Dp = 6.dp,
    color: Color = Orbit.colors.primary,
    track: Color = Orbit.colors.surfaceSunken,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val p by animateFloatAsState(progress.coerceIn(0f, 1f), spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessLow), label = "ring")
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val s = stroke.toPx()
            val tl = Offset(s / 2, s / 2)
            val sz = Size(this.size.width - s, this.size.height - s)
            drawArc(track, 0f, 360f, false, tl, sz, style = Stroke(s))
            if (p > 0.001f) drawArc(color, -90f, 360f * p, false, tl, sz, style = Stroke(s, cap = StrokeCap.Round))
        }
        content()
    }
}

// ---------------------------------------------------------------- lists

/** White rounded container for [ListRow]s. */
@Composable
fun ListContainer(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    OrbitCard(modifier.fillMaxWidth(), padding = PaddingValues(vertical = 6.dp), content = content)
}

@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    divider: Boolean = false,
    onClick: (() -> Unit)? = null,
    subtitleLines: Int = 2,
    titleColor: Color = Color.Unspecified,
) {
    val c = Orbit.colors
    Row(
        modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .drawBehind {
                if (divider) drawLine(c.surfaceSunken, Offset(if (leading != null) 74.dp.toPx() else 20.dp.toPx(), 0f), Offset(size.width - 20.dp.toPx(), 0f), 1.dp.toPx())
            }
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) { leading(); Spacer(Modifier.width(14.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = OrbitType.headline, color = if (titleColor != Color.Unspecified) titleColor else c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = OrbitType.caption, color = c.inkMuted, maxLines = subtitleLines, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) { Spacer(Modifier.width(10.dp)); trailing() }
    }
}

/** Leading icon circle for rows. */
@Composable
fun IconCircle(icon: ImageVector, filled: Boolean = false, size: Dp = 42.dp, tint: Color? = null) {
    val c = Orbit.colors
    Box(Modifier.size(size).background(if (filled) c.primary else c.surfaceSunken, CircleShape), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint ?: if (filled) c.primaryInk else c.ink, modifier = Modifier.size(size * 0.48f))
    }
}

/** Round checkbox like the reference medication list. */
@Composable
fun CheckCircle(checked: Boolean, size: Dp = 26.dp) {
    val c = Orbit.colors
    Box(
        Modifier.size(size).then(if (checked) Modifier.background(c.primary, CircleShape) else Modifier.border(1.5.dp, c.inkFaint, CircleShape)),
        contentAlignment = Alignment.Center,
    ) { if (checked) Icon(Icons.Rounded.Check, null, tint = c.primaryInk, modifier = Modifier.size(size * 0.62f)) }
}

@Composable
fun OrbitSwitch(checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    val c = Orbit.colors
    Switch(
        checked, onChange, enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedTrackColor = c.primary, checkedThumbColor = Color.White, checkedBorderColor = Color.Transparent,
            uncheckedTrackColor = c.surfaceSunken, uncheckedThumbColor = c.inkFaint, uncheckedBorderColor = Color.Transparent,
        ),
    )
}

@Composable
fun orbitSliderColors() = SliderDefaults.colors(
    thumbColor = Orbit.colors.primary, activeTrackColor = Orbit.colors.primary, inactiveTrackColor = Orbit.colors.surfaceSunken,
    activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent,
)

// ---------------------------------------------------------------- inputs

@Composable
fun SearchField(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    val c = Orbit.colors
    BasicTextField(
        value, onChange, singleLine = true,
        textStyle = OrbitType.body.copy(color = c.ink),
        cursorBrush = SolidColor(c.primary),
        modifier = modifier.fillMaxWidth().height(56.dp).background(c.surfaceRaised, CircleShape).padding(horizontal = 20.dp),
        decorationBox = { inner ->
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Search, null, tint = c.ink, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(placeholder, style = OrbitType.body, color = c.inkFaint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    inner()
                }
            }
        },
    )
}

@Composable
fun OrbitTextField(
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    label: String? = null,
    leading: ImageVector? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val c = Orbit.colors
    TextField(
        value, onChange, modifier.fillMaxWidth(), singleLine = singleLine, minLines = minLines,
        textStyle = OrbitType.body,
        label = label?.let { { Text(it) } },
        placeholder = placeholder?.let { { Text(it, color = c.inkFaint) } },
        leadingIcon = leading?.let { { Icon(it, null, tint = c.inkMuted) } },
        keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
        visualTransformation = VisualTransformation.None,
        shape = RoundedCornerShape(OrbitShapes.md),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = c.surfaceRaised, unfocusedContainerColor = c.surfaceSunken, disabledContainerColor = c.surfaceSunken,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent,
            cursorColor = c.primary, focusedTextColor = c.ink, unfocusedTextColor = c.ink,
            focusedLabelColor = c.primary, unfocusedLabelColor = c.inkMuted,
        ),
    )
}

// ---------------------------------------------------------------- headers

/** Back circle on the left, centered headline title, action circle on the right. */
@Composable
fun TopBar(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onPrimary: Boolean = false,
    action: (@Composable () -> Unit)? = null,
) {
    val c = Orbit.colors
    val fg = if (onPrimary) c.primaryInk else c.ink
    val muted = if (onPrimary) c.primaryInk.copy(alpha = 0.75f) else c.inkMuted
    if (onBack == null) {
        // Top-level screens: left-aligned title.
        Row(modifier.fillMaxWidth().statusBarsPadding().padding(start = 22.dp, end = 16.dp, top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                if (subtitle != null) Text(subtitle, style = OrbitType.label, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(title, style = OrbitType.title1, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (action != null) action()
        }
        return
    }
    Row(modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        CircleButton(
            Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack, size = 50.dp,
            container = if (onPrimary) Color.White else c.surfaceRaised, tint = if (onPrimary) Color(0xFF16171C) else c.ink,
        )
        Column(Modifier.weight(1f).padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = OrbitType.headline, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = OrbitType.caption, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.size(50.dp), contentAlignment = Alignment.Center) { action?.invoke() }
    }
}

@Composable
fun GreetingHeader(name: String, avatar: ImageVector, unread: Boolean, onBell: () -> Unit, onAvatar: () -> Unit, modifier: Modifier = Modifier, caption: String = "Welcome back 👋") {
    val c = Orbit.colors
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(56.dp).pressable(onAvatar, pressedScale = 0.92f, shape = CircleShape).background(c.primary, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(avatar, null, tint = c.primaryInk, modifier = Modifier.size(26.dp)) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(caption, style = OrbitType.label, color = c.inkMuted)
            Text(name, style = OrbitType.title2, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        CircleButton(Icons.Outlined.NotificationsNone, "Notifications", onBell, size = 52.dp, dot = unread)
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    val c = Orbit.colors
    Row(modifier.fillMaxWidth().padding(start = 4.dp, end = 2.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = OrbitType.title2, color = c.ink, modifier = Modifier.weight(1f))
        if (action != null && onAction != null) {
            Text(action, style = OrbitType.label, color = c.primary, modifier = Modifier.clip(CircleShape).clickable { onAction() }.padding(horizontal = 10.dp, vertical = 6.dp))
        }
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    val c = Orbit.colors
    OrbitCard(modifier.fillMaxWidth(), padding = PaddingValues(28.dp)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(72.dp).background(c.surfaceSunken, CircleShape), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = c.primary, modifier = Modifier.size(32.dp))
            }
            Text(title, style = OrbitType.title2, color = c.ink, textAlign = TextAlign.Center)
            Text(text, style = OrbitType.body, color = c.inkMuted, textAlign = TextAlign.Center)
            action?.invoke()
        }
    }
}

/** Rounded container look for one row of a lazily rendered grouped list (first/last rows get the corners). */
fun Modifier.groupedRow(index: Int, lastIndex: Int, color: Color, radius: Dp = OrbitShapes.lg): Modifier {
    val top = if (index == 0) radius else 0.dp
    val bottom = if (index == lastIndex) radius else 0.dp
    val shape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
    return clip(shape).background(color, shape)
        .padding(top = if (index == 0) 4.dp else 0.dp, bottom = if (index == lastIndex) 4.dp else 0.dp)
}

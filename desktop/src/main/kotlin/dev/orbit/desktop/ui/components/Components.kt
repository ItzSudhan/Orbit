package dev.orbit.desktop.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.orbit.desktop.ui.OrbitIcons
import dev.orbit.desktop.ui.theme.Orbit
import dev.orbit.desktop.ui.theme.Radii
import kotlinx.coroutines.delay

enum class Tone { Surface, Primary, Accent, Raised, Sunken }

/** Press = scale 0.97 with a soft spring (DESIGN.md motion). */
@Composable
fun Modifier.pressable(onClick: (() -> Unit)?, shape: Shape? = null, scaleTo: Float = 0.97f): Modifier {
    if (onClick == null) return this
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) scaleTo else 1f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow))
    return this.scale(s).then(if (shape != null) Modifier.clip(shape) else Modifier)
        .clickable(interactionSource = src, indication = null, onClick = onClick)
        .pointerHoverIcon(PointerIcon.Hand)
}

@Composable
fun toneBg(t: Tone): Color = when (t) {
    Tone.Surface -> Orbit.colors.surface
    Tone.Primary -> Orbit.colors.primary
    Tone.Accent -> Orbit.colors.accent
    Tone.Raised -> Orbit.colors.surfaceRaised
    Tone.Sunken -> Orbit.colors.surfaceSunken
}

@Composable
fun toneInk(t: Tone): Color = when (t) {
    Tone.Primary -> Orbit.colors.primaryInk
    Tone.Accent -> Orbit.colors.accentInk
    else -> Orbit.colors.ink
}

@Composable
fun toneMuted(t: Tone): Color = when (t) {
    Tone.Primary -> Orbit.colors.primaryInk.copy(alpha = 0.72f)
    Tone.Accent -> Orbit.colors.accentInk.copy(alpha = 0.6f)
    else -> Orbit.colors.inkMuted
}

@Composable
fun Modifier.cardShadow(shape: Shape): Modifier =
    if (Orbit.colors.isDark) this else this.shadow(14.dp, shape, clip = false, ambientColor = Orbit.colors.shadow, spotColor = Orbit.colors.shadow)

@Composable
fun OrbitCard(
    modifier: Modifier = Modifier,
    tone: Tone = Tone.Surface,
    radius: Dp = Radii.lg,
    padding: PaddingValues = PaddingValues(22.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(radius)
    Column(
        modifier
            .pressable(onClick, scaleTo = 0.985f)
            .cardShadow(shape)
            .clip(shape)
            .background(toneBg(tone))
            .padding(padding),
        content = content,
    )
}

@Composable
fun Label(text: String, style: TextStyle, color: Color = Orbit.colors.ink, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE, align: TextAlign? = null) {
    Text(text, modifier = modifier, style = style, color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis, textAlign = align)
}

@Composable
fun OIcon(name: String, tint: Color = Orbit.colors.ink, size: Dp = 21.dp, modifier: Modifier = Modifier) {
    Icon(OrbitIcons.of(name), contentDescription = name, tint = tint, modifier = modifier.size(size))
}

@Composable
fun OIcon(vector: ImageVector, tint: Color = Orbit.colors.ink, size: Dp = 21.dp, modifier: Modifier = Modifier) {
    Icon(vector, contentDescription = null, tint = tint, modifier = modifier.size(size))
}

/** Round button with a line icon; optional danger count badge or dot. */
@Composable
fun CircleButton(
    icon: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    tone: Tone = Tone.Raised,
    badge: Int? = null,
    dot: Boolean = false,
    iconSize: Dp = if (size >= 46.dp) 21.dp else 18.dp,
    tint: Color? = null,
    enabled: Boolean = true,
    fill: Color? = null,
) {
    val bg = fill ?: when (tone) {
        Tone.Raised -> Orbit.colors.surfaceRaised
        Tone.Surface -> Orbit.colors.surface
        else -> toneBg(tone)
    }
    val hoverSrc = remember { MutableInteractionSource() }
    val hovered by hoverSrc.collectIsHoveredAsState()
    Box(modifier.size(size)) {
        Box(
            Modifier
                .size(size)
                .pressable(if (enabled) onClick else null, CircleShape, 0.92f)
                .hoverable(hoverSrc)
                .clip(CircleShape)
                .background(if (hovered && enabled && onClick != null) lerpColor(bg, Orbit.colors.primary, 0.08f) else bg),
            contentAlignment = Alignment.Center,
        ) {
            OIcon(icon, tint = (tint ?: toneInk(tone)).copy(alpha = if (enabled) 1f else 0.35f), size = iconSize)
        }
        if (badge != null && badge > 0) {
            Box(
                Modifier.align(Alignment.TopEnd).offset(4.dp, (-3).dp).size(20.dp).clip(CircleShape).background(Orbit.colors.danger),
                contentAlignment = Alignment.Center,
            ) { Label(if (badge > 9) "9+" else "$badge", Orbit.type.caption.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold), Color.White) }
        } else if (dot) {
            Box(Modifier.align(Alignment.TopEnd).offset((-6).dp, 6.dp).size(9.dp).clip(CircleShape).background(Orbit.colors.danger))
        }
    }
}

fun lerpColor(a: Color, b: Color, t: Float) = Color(a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, a.alpha + (b.alpha - a.alpha) * t)

/** Circle button with a label underneath (feature shortcuts). */
@Composable
fun IconTile(icon: String, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, badge: Int? = null, selected: Boolean = false) {
    Column(modifier.width(84.dp).pressable(onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        CircleButton(icon, onClick = onClick, size = 58.dp, badge = badge, tone = if (selected) Tone.Primary else Tone.Raised, iconSize = 24.dp)
        Spacer(Modifier.height(9.dp))
        Label(label, Orbit.type.label, Orbit.colors.ink, maxLines = 1, align = TextAlign.Center)
    }
}

/** Pill / StatusChip: accent, raised or primary (selected). */
@Composable
fun Pill(
    text: String,
    modifier: Modifier = Modifier,
    tone: Tone = Tone.Raised,
    icon: String? = null,
    dotColor: Color? = null,
    onClick: (() -> Unit)? = null,
    height: Dp = 34.dp,
    textColor: Color? = null,
) {
    Row(
        modifier.height(height).pressable(onClick, RoundedCornerShape(50)).clip(RoundedCornerShape(50)).background(toneBg(tone))
            .padding(horizontal = if (icon != null || dotColor != null) 12.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dotColor != null) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
            Spacer(Modifier.width(7.dp))
        }
        if (icon != null) {
            OIcon(icon, textColor ?: toneInk(tone), 16.dp)
            Spacer(Modifier.width(6.dp))
        }
        Label(text, Orbit.type.label, textColor ?: toneInk(tone), maxLines = 1)
    }
}

/** Tall rounded pill: small caption on top, value below. Selected = primary. */
@Composable
fun SegmentPill(caption: String?, value: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, onPrimary: Boolean = false, width: Dp = 64.dp) {
    val bg = when {
        selected && onPrimary -> Orbit.colors.surfaceRaised
        selected -> Orbit.colors.primary
        onPrimary -> Color.White.copy(alpha = 0.22f)
        else -> Orbit.colors.surfaceRaised
    }
    val ink = when {
        selected && onPrimary -> Orbit.colors.ink
        selected || onPrimary -> Color.White
        else -> Orbit.colors.ink
    }
    Column(
        modifier.widthIn(min = width).height(if (caption != null) 64.dp else 44.dp).pressable(onClick, RoundedCornerShape(50)).clip(RoundedCornerShape(50)).background(bg)
            .padding(horizontal = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (caption != null) Label(caption, Orbit.type.caption.copy(fontSize = 11.5.sp), ink.copy(alpha = 0.7f), maxLines = 1)
        Label(value, Orbit.type.headline, ink, maxLines = 1)
    }
}

@Composable
fun <T> SegmentRow(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier, captions: List<String>? = null) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, (v, label) ->
            SegmentPill(captions?.getOrNull(i), label, v == selected, { onSelect(v) })
        }
    }
}

/** Icon in a sunken circle (StatTile / ListRow leading). */
@Composable
fun IconCircle(icon: String, modifier: Modifier = Modifier, size: Dp = 42.dp, tone: Tone = Tone.Sunken, tint: Color? = null) {
    Box(modifier.size(size).clip(CircleShape).background(toneBg(tone)), contentAlignment = Alignment.Center) {
        OIcon(icon, tint ?: toneInk(tone), if (size > 40.dp) 20.dp else 17.dp)
    }
}

/** Small square-ish card: icon circle top-left, value top-right, label at the bottom, optional chart. */
@Composable
fun StatTile(
    icon: String,
    value: String?,
    label: String,
    modifier: Modifier = Modifier,
    caption: String? = null,
    badge: Int? = null,
    tone: Tone = Tone.Surface,
    onClick: (() -> Unit)? = null,
    topRight: (@Composable () -> Unit)? = null,
    chart: (@Composable BoxScope.() -> Unit)? = null,
) {
    OrbitCard(modifier, tone = tone, onClick = onClick, padding = PaddingValues(18.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            IconCircle(icon, tone = if (tone == Tone.Primary) Tone.Raised else Tone.Sunken)
            Spacer(Modifier.weight(1f))
            when {
                topRight != null -> topRight()
                badge != null && badge > 0 -> Box(Modifier.size(26.dp).clip(CircleShape).background(Orbit.colors.danger), contentAlignment = Alignment.Center) {
                    Label("$badge", Orbit.type.label.copy(fontWeight = FontWeight.SemiBold), Color.White)
                }
                value != null -> Label(value, Orbit.type.headline.copy(fontSize = 18.sp), toneInk(tone), maxLines = 1)
            }
        }
        if (chart != null) {
            Box(Modifier.fillMaxWidth().weight(1f).padding(vertical = 10.dp), content = chart)
        } else Spacer(Modifier.weight(1f))
        Label(label, Orbit.type.headline, toneInk(tone), maxLines = 1)
        if (caption != null) Label(caption, Orbit.type.caption, toneMuted(tone), maxLines = 2)
    }
}

/** Thin rounded vertical bars that grow in with a stagger. */
@Composable
fun MiniBars(values: List<Float>, modifier: Modifier = Modifier, colors: List<Color>? = null, barWidth: Dp = 4.dp) {
    val anim = remember { Animatable(0f) }
    LaunchedEffect(Unit) { anim.animateTo(1f, tween(900)) }
    val c = Orbit.colors
    val palette = colors ?: listOf(c.primary, c.primary, c.chartRed, c.primary, c.chartGrey)
    Canvas(modifier) {
        if (values.isEmpty()) return@Canvas
        val n = values.size
        val bw = barWidth.toPx()
        val gap = if (n > 1) (size.width - bw * n) / (n - 1) else 0f
        values.forEachIndexed { i, v ->
            val stagger = ((anim.value * (1f + n * 0.04f)) - i * 0.04f).coerceIn(0f, 1f)
            val h = (size.height * v.coerceIn(0.05f, 1f)) * stagger
            val x = i * (bw + gap)
            drawRoundRect(palette[i % palette.size], Offset(x, size.height - h), Size(bw, h), CornerRadius(bw / 2, bw / 2))
        }
    }
}

/** Thin arc ring with text inside. */
@Composable
fun ProgressRing(progress: Float, modifier: Modifier = Modifier, size: Dp = 64.dp, stroke: Dp = 5.dp, color: Color = Orbit.colors.primary, track: Color = Orbit.colors.surfaceSunken, center: @Composable BoxScope.() -> Unit = {}) {
    val p by animateFloatAsState(progress.coerceIn(0f, 1f), spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessLow))
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val sw = stroke.toPx()
            val inset = sw / 2
            val arcSize = Size(this.size.width - sw, this.size.height - sw)
            drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(sw, cap = StrokeCap.Round))
            if (p > 0f) drawArc(color, -90f, 360f * p, false, Offset(inset, inset), arcSize, style = Stroke(sw, cap = StrokeCap.Round))
        }
        center()
    }
}

/** Row inside a list container: leading, title/subtitle, trailing. */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    selected: Boolean = false,
    titleMaxLines: Int = 1,
    subtitleMaxLines: Int = 1,
) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(Radii.md))
            .then(if (selected) Modifier.background(Orbit.colors.surfaceSunken) else Modifier)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick).pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .padding(horizontal = 10.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) { leading(); Spacer(Modifier.width(14.dp)) }
        Column(Modifier.weight(1f)) {
            Label(title, Orbit.type.headline, maxLines = titleMaxLines)
            if (subtitle != null) Label(subtitle, Orbit.type.caption, Orbit.colors.inkMuted, maxLines = subtitleMaxLines)
        }
        if (trailing != null) { Spacer(Modifier.width(10.dp)); Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), content = trailing) }
    }
}

@Composable
fun Divider(inset: Dp = 66.dp) {
    Box(Modifier.padding(start = inset, end = 10.dp).fillMaxWidth().height(1.dp).background(Orbit.colors.surfaceSunken))
}

/** Pill text field (search, composer, settings). */
@Composable
fun PillField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    icon: String? = null,
    tone: Tone = Tone.Raised,
    height: Dp = 50.dp,
    singleLine: Boolean = true,
    onSubmit: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = Orbit.colors
    Row(
        modifier.height(height).clip(RoundedCornerShape(50)).background(toneBg(tone)).padding(start = if (icon != null) 18.dp else 20.dp, end = if (trailing != null) 6.dp else 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { OIcon(icon, c.ink, 21.dp); Spacer(Modifier.width(12.dp)) }
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Label(placeholder, Orbit.type.body, c.inkFaint, maxLines = 1)
            BasicTextField(
                value, onChange,
                singleLine = singleLine,
                textStyle = Orbit.type.body.copy(color = c.ink),
                cursorBrush = SolidColor(c.primary),
                keyboardOptions = KeyboardOptions(imeAction = if (onSubmit != null) ImeAction.Send else ImeAction.Default),
                keyboardActions = KeyboardActions(onAny = { onSubmit?.invoke() }),
                modifier = Modifier.fillMaxWidth().onPreviewKeyEvent {
                    if (onSubmit != null && it.type == KeyEventType.KeyDown && (it.key == Key.Enter || it.key == Key.NumPadEnter)) { onSubmit(); true } else false
                },
            )
        }
        if (trailing != null) trailing()
    }
}

/** Screen header: optional back circle, title, actions on the right. */
@Composable
fun TopBar(title: String, subtitle: String? = null, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) { CircleButton("back", onBack); Spacer(Modifier.width(14.dp)) }
        Column(Modifier.weight(1f)) {
            Label(title, Orbit.type.title1, maxLines = 1)
            if (subtitle != null) Label(subtitle, Orbit.type.caption, Orbit.colors.inkMuted, maxLines = 1)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

/** On/off switch in the Periwinkle style. */
@Composable
fun Toggle(on: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true, onPrimary: Boolean = false) {
    val c = Orbit.colors
    val onColor = if (onPrimary) c.accent else c.primary
    val offColor = if (onPrimary) Color.White.copy(alpha = 0.3f) else c.inkFaint.copy(alpha = if (c.isDark) 0.9f else 0.6f)
    val x by animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium))
    Box(
        Modifier.width(48.dp).height(28.dp).clip(RoundedCornerShape(50))
            .background(lerpColor(offColor, onColor, x).copy(alpha = if (enabled) 1f else 0.4f))
            .then(if (enabled) Modifier.clickable { onChange(!on) }.pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .padding(3.dp),
    ) {
        Box(Modifier.offset(x = 20.dp * x).size(22.dp).clip(CircleShape).background(Color.White))
    }
}

@Composable
fun SettingRow(icon: String, title: String, subtitle: String? = null, trailing: @Composable RowScope.() -> Unit) {
    ListRow(title, subtitle = subtitle, leading = { IconCircle(icon, size = 38.dp) }, trailing = trailing, subtitleMaxLines = 2)
}

/** Primary/secondary text buttons as pills. */
@Composable
fun PillButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: String? = null, tone: Tone = Tone.Primary, height: Dp = 44.dp, enabled: Boolean = true, onPrimary: Boolean = false) {
    // On a primary card the button is always white with ink text (DESIGN: CircleButton on primary), in both themes.
    val bg = if (onPrimary) Color.White else toneBg(tone)
    val ink = if (onPrimary) Color(0xFF16171C) else toneInk(tone)
    Row(
        modifier.height(height).pressable(if (enabled) onClick else null, RoundedCornerShape(50)).clip(RoundedCornerShape(50)).background(bg.copy(alpha = if (enabled) 1f else 0.5f))
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) { OIcon(icon, ink, 18.dp); Spacer(Modifier.width(8.dp)) }
        Label(text, Orbit.type.label.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold), ink, maxLines = 1)
    }
}

/** Two circles in a dark pill; the selected one is white (view toggle). */
@Composable
fun FloatingSwitch(left: String, right: String, rightSelected: Boolean, onChange: (Boolean) -> Unit, leftLabel: String? = null, rightLabel: String? = null) {
    val c = Orbit.colors
    Row(
        Modifier.height(52.dp).clip(RoundedCornerShape(50)).background(if (c.isDark) c.surfaceRaised else Color(0xFFA9AFC2)).padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(false to (left to leftLabel), true to (right to rightLabel)).forEach { (isRight, pair) ->
            val sel = isRight == rightSelected
            Row(
                Modifier.height(44.dp).clip(RoundedCornerShape(50)).background(if (sel) Color.White else Color.Transparent)
                    .clickable { onChange(isRight) }.pointerHoverIcon(PointerIcon.Hand).padding(horizontal = if (pair.second != null) 16.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OIcon(pair.first, if (sel) Color(0xFF16171C) else Color.White, 20.dp)
                if (pair.second != null) { Spacer(Modifier.width(8.dp)); Label(pair.second!!, Orbit.type.label, if (sel) Color(0xFF16171C) else Color.White) }
            }
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(bottom = 10.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(text, Orbit.type.title2, modifier = Modifier.weight(1f))
        action?.invoke()
    }
}

@Composable
fun EmptyState(icon: String, title: String, subtitle: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        IconCircle(icon, size = 64.dp)
        Spacer(Modifier.height(14.dp))
        Label(title, Orbit.type.title2, align = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Label(subtitle, Orbit.type.body, Orbit.colors.inkMuted, align = TextAlign.Center)
        if (action != null) { Spacer(Modifier.height(16.dp)); action() }
    }
}

/** A small live clock that re-composes every second (only while shown). */
@Composable
fun rememberTicker(periodMs: Long = 1000): Long {
    val state = androidx.compose.runtime.produceState(System.currentTimeMillis()) {
        while (true) { delay(periodMs); value = System.currentTimeMillis() }
    }
    return state.value
}

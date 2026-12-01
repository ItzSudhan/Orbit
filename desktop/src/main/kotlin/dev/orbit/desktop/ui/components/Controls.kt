package dev.orbit.desktop.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.orbit.desktop.ui.theme.Orbit
import dev.orbit.desktop.ui.theme.Radii

/**
 * Thin pill slider (volume, seek). [onChange] fires while dragging; [onCommit] once on release
 * so callers can send a single packet.
 */
@Composable
fun OrbitSlider(
    value: Float,
    onCommit: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onChange: ((Float) -> Unit)? = null,
    onPrimary: Boolean = false,
    height: Dp = 26.dp,
) {
    val c = Orbit.colors
    var drag by remember { mutableStateOf<Float?>(null) }
    val shown = (drag ?: value).coerceIn(0f, 1f)
    val commit by rememberUpdatedState(onCommit)
    val change by rememberUpdatedState(onChange)
    val track = if (onPrimary) Color.White.copy(alpha = 0.28f) else c.surfaceSunken
    val fill = if (onPrimary) Color.White else c.primary
    val knob = if (onPrimary) Color.White else c.surfaceRaised
    Canvas(
        modifier.fillMaxWidth().height(height).pointerHoverIcon(PointerIcon.Hand)
            .pointerInput(Unit) {
                detectTapGestures { o -> val v = (o.x / size.width).coerceIn(0f, 1f); commit(v) }
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { o -> drag = (o.x / size.width).coerceIn(0f, 1f); change?.invoke(drag!!) },
                    onDragEnd = { drag?.let { commit(it) }; drag = null },
                    onDragCancel = { drag = null },
                ) { ch, _ -> drag = (ch.position.x / size.width).coerceIn(0f, 1f); change?.invoke(drag!!) }
            },
    ) {
        val th = 6.dp.toPx()
        val y = size.height / 2 - th / 2
        drawRoundRect(track, Offset(0f, y), Size(size.width, th), CornerRadius(th / 2))
        drawRoundRect(fill, Offset(0f, y), Size(size.width * shown, th), CornerRadius(th / 2))
        val r = 9.dp.toPx()
        val cx = (size.width * shown).coerceIn(r, size.width - r)
        drawCircle(Color(0x22000000), r + 1.5f, Offset(cx, size.height / 2 + 1.5f))
        drawCircle(knob, r, Offset(cx, size.height / 2))
        if (!onPrimary) drawCircle(c.primary, r * 0.38f, Offset(cx, size.height / 2))
    }
}

/** White rounded container that holds ListRows (the "medication list" pattern). */
@Composable
fun ListCard(modifier: Modifier = Modifier, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    OrbitCard(modifier, padding = androidx.compose.foundation.layout.PaddingValues(10.dp), content = content)
}

/** A key/value line used for system info and transport details. */
@Composable
fun InfoLine(key: String, value: String, modifier: Modifier = Modifier, onPrimary: Boolean = false) {
    Row(modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(key, Orbit.type.body, if (onPrimary) Color.White.copy(alpha = 0.72f) else Orbit.colors.inkMuted, modifier = Modifier.width(130.dp), maxLines = 1)
        Label(value, Orbit.type.body, if (onPrimary) Color.White else Orbit.colors.ink, modifier = Modifier.weight(1f), maxLines = 2)
    }
}

/** A horizontal chip row that wraps to new lines. */
@Composable
fun ChipRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = content)
}

/** The primary-soft rounded band at the bottom of a HeroCard (the reference "Slots" strip). */
@Composable
fun HeroBand(title: String, modifier: Modifier = Modifier, trailing: String? = null, content: @Composable RowScope.() -> Unit) {
    val c = Orbit.colors
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(Radii.lg)).background(c.primarySoft.copy(alpha = if (c.isDark) 0.9f else 0.75f)).padding(14.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
            Label(title, Orbit.type.label, Color.White, modifier = Modifier.weight(1f))
            if (trailing != null) Label(trailing, Orbit.type.label, Color.White.copy(alpha = 0.8f))
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

/** Quick-action pill inside a HeroBand: icon over label in a translucent white capsule. */
@Composable
fun RowScope.BandPill(icon: String, label: String, onClick: () -> Unit, enabled: Boolean = true) {
    Column(
        Modifier.weight(1f).height(74.dp).pressable(if (enabled) onClick else null, RoundedCornerShape(50))
            .clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = if (enabled) 0.24f else 0.12f)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        OIcon(icon, Color.White.copy(alpha = if (enabled) 1f else 0.5f), 20.dp)
        Spacer(Modifier.height(5.dp))
        Label(label, Orbit.type.label, Color.White.copy(alpha = if (enabled) 1f else 0.5f), maxLines = 1)
    }
}

/** Signal strength as 4 rising rounded bars (0..4). */
@Composable
fun SignalBars(level: Int?, modifier: Modifier = Modifier) {
    val c = Orbit.colors
    Canvas(modifier) {
        val n = 4
        val bw = size.width / (n * 1.8f)
        val gap = (size.width - bw * n) / (n - 1)
        for (i in 0 until n) {
            val h = size.height * (0.35f + 0.65f * (i + 1) / n)
            val on = level != null && i < level
            drawRoundRect(if (on) c.primary else c.chartGrey, Offset(i * (bw + gap), size.height - h), Size(bw, h), CornerRadius(bw / 2))
        }
    }
}

@Composable
fun Hairline(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(Orbit.colors.surfaceSunken))
}

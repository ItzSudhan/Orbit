package dev.orbit.android.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import dev.orbit.android.ui.InputSender
import dev.orbit.android.ui.theme.Orbit
import kotlin.math.hypot

data class TrailPoint(val pos: Offset, val time: Long, val pointer: Long)

/** Shared touchpad gesture logic: move with acceleration, tap / 2-finger tap / 3-finger tap, 2-finger scroll, long-press drag. */
suspend fun PointerInputScope.touchpadGestures(sensitivity: Float, haptic: HapticFeedback, onPoint: (TrailPoint) -> Unit) {
    var lastTapUp = 0L
    val slop = viewConfiguration.touchSlop
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val t0 = down.uptimeMillis
        val wallStart = System.currentTimeMillis()
        var maxPointers = 1
        var moved = 0f
        var dragging = false
        onPoint(TrailPoint(down.position, System.currentTimeMillis(), down.id.value))
        while (true) {
            val canLongPress = !dragging && moved < slop && maxPointers == 1
            val ev = if (canLongPress) {
                val remaining = 420L - (System.currentTimeMillis() - wallStart)
                withTimeoutOrNull(remaining.coerceAtLeast(1)) { awaitPointerEvent() }
            } else awaitPointerEvent()
            if (ev == null) {
                dragging = true
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                InputSender.drag(true)
                continue
            }
            val pressed = ev.changes.filter { it.pressed }
            maxPointers = maxOf(maxPointers, pressed.size)
            if (pressed.isEmpty()) {
                val dur = ev.changes.first().uptimeMillis - t0
                if (dragging) InputSender.drag(false)
                else if (moved < slop * 1.5f && dur < 260) {
                    when {
                        maxPointers >= 3 -> InputSender.click("middle")
                        maxPointers == 2 -> { InputSender.click("right"); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                        else -> {
                            val now = System.currentTimeMillis()
                            InputSender.click("left", if (now - lastTapUp < 300) 2 else 1)
                            lastTapUp = now
                        }
                    }
                }
                ev.changes.forEach { it.consume() }
                break
            }
            if (pressed.size == 1) {
                val c = pressed[0]
                val d = c.position - c.previousPosition
                val dt = (c.uptimeMillis - c.previousUptimeMillis).coerceAtLeast(1)
                val dist = hypot(d.x, d.y)
                moved += dist
                if (dist > 0f && (moved >= slop || dragging)) {
                    val speed = dist / dt
                    val gain = (0.7f + speed * 0.75f).coerceIn(0.7f, 3.4f) * sensitivity
                    InputSender.move((d.x / density * gain).toDouble(), (d.y / density * gain).toDouble())
                }
                onPoint(TrailPoint(c.position, System.currentTimeMillis(), c.id.value))
            } else {
                var dx = 0f; var dy = 0f
                pressed.forEach { val d = it.position - it.previousPosition; dx += d.x; dy += d.y; onPoint(TrailPoint(it.position, System.currentTimeMillis(), it.id.value)) }
                dx /= pressed.size; dy /= pressed.size
                moved += hypot(dx, dy)
                if (moved >= slop) InputSender.scroll((dx / density).toDouble(), (dy / density).toDouble())
            }
            ev.changes.forEach { it.consume() }
        }
    }
}

/** Touch surface with soft glowing finger trails. */
@Composable
fun TouchpadSurface(modifier: Modifier = Modifier, sensitivity: Float = 1f, light: Boolean = true) {
    val haptic = LocalHapticFeedback.current
    val trail = remember { mutableStateListOf<TrailPoint>() }
    val time = rememberAnimTime()
    val col = Orbit.colors.primary
    Canvas(
        modifier.fillMaxSize().pointerInput(sensitivity) {
            touchpadGestures(sensitivity, haptic) { p -> trail.add(p); if (trail.size > 160) trail.removeRange(0, trail.size - 160) }
        },
    ) {
        if (trail.isNotEmpty()) time.value // redraw each frame only while a trail is fading
        val now = System.currentTimeMillis()
        trail.removeAll { now - it.time > 450 }
        trail.groupBy { it.pointer }.values.forEach { pts ->
            pts.zipWithNext().forEach { (a, b) ->
                val f = 1f - ((now - b.time) / 450f).coerceIn(0f, 1f)
                drawLine(col.copy(alpha = 0.18f * f), a.pos, b.pos, (26f * f + 4f), StrokeCap.Round)
                drawLine(col.copy(alpha = 0.85f * f), a.pos, b.pos, (6f * f + 1f), StrokeCap.Round)
            }
            pts.lastOrNull()?.let { p ->
                val f = 1f - ((now - p.time) / 450f).coerceIn(0f, 1f)
                drawCircle(Brush.radialGradient(listOf(col.copy(alpha = 0.45f * f), Color.Transparent), p.pos, 70f), 70f, p.pos)
            }
        }
    }
}

package dev.orbit.android.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.TabletAndroid
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.ui.theme.OrbitColors
import dev.orbit.android.ui.theme.label
import uniffi.orbit_core.DeviceInfo
import uniffi.orbit_core.DeviceType
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

private data class Sparkle(val x: Float, val y: Float, val s: Float, val phase: Float, val speed: Float)

/**
 * Home hero: thin light elliptical orbits, this phone as a glowing white orb at the center,
 * paired Macs as white orbs with a mint ring and a name pill, discovered devices further out.
 * Periwinkle dots travel the orbits; a pulse runs to a device whenever data flows.
 */
@Composable
fun OrbitScene(
    devices: List<DeviceInfo>,
    activity: Map<String, Long>,
    modifier: Modifier = Modifier,
    height: Dp = 340.dp,
    onDeviceTap: (DeviceInfo) -> Unit = {},
) {
    val time = rememberAnimTime()
    val measurer = rememberTextMeasurer(cacheSize = 32)
    val textCache = remember { HashMap<String, TextLayoutResult>() }
    val sparkles = remember {
        val r = Random(11)
        List(16) { Sparkle(r.nextFloat(), r.nextFloat(), 2.5f + r.nextFloat() * 3.5f, r.nextFloat() * 6.28f, 0.6f + r.nextFloat() * 1.2f) }
    }
    val hits = remember { HashMap<String, Offset>() }
    val laptop = rememberVectorPainter(Icons.Rounded.Laptop)
    val desktop = rememberVectorPainter(Icons.Rounded.Computer)
    val phone = rememberVectorPainter(Icons.Rounded.PhoneAndroid)
    val tablet = rememberVectorPainter(Icons.Rounded.TabletAndroid)

    Canvas(
        modifier
            .fillMaxWidth()
            .height(height)
            .pointerInput(devices) {
                detectTapGestures { p ->
                    val hit = hits.entries.minByOrNull { (_, o) -> hypot(o.x - p.x, o.y - p.y) }
                    if (hit != null && hypot(hit.value.x - p.x, hit.value.y - p.y) < 52.dp.toPx()) {
                        devices.firstOrNull { it.id == hit.key }?.let(onDeviceTap)
                    }
                }
            },
    ) {
        val t = time.value
        val c = Offset(size.width / 2, size.height * 0.56f)
        val rx = size.width * 0.47f
        val ry = size.height * 0.40f
        val now = System.currentTimeMillis()
        val ring = Color(0xFFD9DCF3)

        // concentric elliptical orbits
        val scales = listOf(0.30f, 0.55f, 0.78f, 1.0f)
        scales.forEach { k ->
            drawOval(ring.copy(alpha = 0.55f + 0.3f * (1 - k)), Offset(c.x - rx * k, c.y - ry * k), Size(rx * 2 * k, ry * 2 * k), style = Stroke(1.1.dp.toPx()))
        }
        // travelling periwinkle dots
        listOf(Triple(1.0f, 0.10f, 0f), Triple(0.78f, -0.14f, 2.2f), Triple(0.55f, 0.18f, 4.1f), Triple(1.0f, 0.10f, 3.4f)).forEach { (k, sp, ph) ->
            val a = ph + t * sp
            val p = Offset(c.x + cos(a) * rx * k, c.y + sin(a) * ry * k)
            drawCircle(OrbitColors.Accent.copy(alpha = 0.18f), 9.dp.toPx(), p)
            drawCircle(OrbitColors.Accent.copy(alpha = 0.75f), 4.dp.toPx(), p)
        }
        // sparkles
        sparkles.forEach { s ->
            val a = 0.25f + 0.55f * (0.5f + 0.5f * sin(t * s.speed + s.phase))
            sparkle(Offset(s.x * size.width, s.y * size.height * 0.95f), s.s.dp.toPx() * (0.8f + 0.3f * a), OrbitColors.Accent.copy(alpha = a * 0.7f))
        }

        hits.clear()
        val paired = devices.filter { it.paired }
        val others = devices.filterNot { it.paired }
        fun place(list: List<DeviceInfo>, k: Float, speed: Float, start: Float) = list.mapIndexed { i, d ->
            val ang = start + (i.toFloat() / list.size.coerceAtLeast(1)) * 2f * PI.toFloat() + t * speed
            d to Offset(c.x + cos(ang) * rx * k, c.y + sin(ang) * ry * k)
        }
        val placed = place(paired, 0.62f, 0.012f, -PI.toFloat() / 2 - 0.15f) + place(others, 1.0f, -0.025f, 0.5f)

        // data link + pulses
        placed.forEach { (d, pos) ->
            if (!d.connected) return@forEach
            val col = OrbitColors.link(OrbitRepository.linkKind(d))
            drawLine(Brush.linearGradient(listOf(OrbitColors.Accent.copy(alpha = 0.0f), col.copy(alpha = 0.35f)), c, pos), c, pos, 1.5.dp.toPx(), StrokeCap.Round)
            val age = (now - (activity[d.id] ?: 0L)) / 900f
            if (age in 0f..1f) {
                val pt = Offset(c.x + (pos.x - c.x) * age, c.y + (pos.y - c.y) * age)
                drawCircle(col.copy(alpha = 0.25f), 10.dp.toPx(), pt)
                drawCircle(col, 4.5.dp.toPx(), pt)
                drawCircle(col.copy(alpha = (1f - age) * 0.6f), 34.dp.toPx() + age * 24.dp.toPx(), pos, style = Stroke(2.dp.toPx()))
            }
        }

        // center phone orb
        val pr = 34.dp.toPx()
        val breathe = 1f + 0.04f * sin(t * 1.6f)
        drawCircle(Brush.radialGradient(listOf(OrbitColors.Accent.copy(alpha = 0.22f), Color.Transparent), c, pr * 2.4f * breathe), pr * 2.4f * breathe, c)
        orb(c, pr, OrbitColors.Accent)
        icon(phone, c, pr * 0.95f, OrbitColors.Ink)

        // device orbs
        placed.forEach { (d, pos) ->
            hits[d.id] = pos
            val r = (if (d.paired) 32.dp else 22.dp).toPx()
            val glow = if (d.connected) OrbitColors.Mint else if (d.paired) OrbitColors.Faint else OrbitColors.Pink.copy(alpha = 0.5f)
            drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = 0.45f), Color.Transparent), pos, r * 2.1f), r * 2.1f, pos)
            orb(pos, r, glow)
            if (d.connected) drawCircle(Brush.sweepGradient(listOf(OrbitColors.Mint, OrbitColors.Teal, OrbitColors.Mint), pos), r + 3.dp.toPx(), pos, style = Stroke(2.5.dp.toPx()))
            val painter = when (d.deviceType) { DeviceType.DESKTOP -> desktop; DeviceType.PHONE -> phone; DeviceType.TABLET -> tablet; else -> laptop }
            icon(painter, pos, r * 1.0f, OrbitColors.Ink.copy(alpha = if (d.connected || !d.paired) 1f else 0.45f))
            if (d.connected) {
                val dot = Offset(pos.x + r * 0.72f, pos.y - r * 0.72f)
                drawCircle(Color.White, 6.dp.toPx(), dot)
                drawCircle(OrbitColors.Green, 4.2.dp.toPx(), dot)
            }
            // name pill
            val title = textCache.getOrPut("t" + d.name) {
                measurer.measure(d.name.take(22), TextStyle(color = OrbitColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.Bold))
            }
            val subText = buildString {
                append(if (d.connected) OrbitRepository.linkKind(d)?.label() ?: "Linked" else if (d.paired) "Offline" else "Tap to pair")
                d.battery?.let { append(" • ${it.level}%") }
            }
            val sub = textCache.getOrPut("s$subText") {
                measurer.measure(subText, TextStyle(color = OrbitColors.Sub, fontSize = 10.sp, fontWeight = FontWeight.Medium))
            }
            val w = maxOf(title.size.width, sub.size.width) + 22.dp.toPx()
            val h = title.size.height + sub.size.height + 10.dp.toPx()
            val cx = pos.x.coerceIn(w / 2 + 4.dp.toPx(), size.width - w / 2 - 4.dp.toPx())
            val above = pos.y + r + 8.dp.toPx() + h > size.height
            val tl = Offset(cx - w / 2, if (above) pos.y - r - 8.dp.toPx() - h else pos.y + r + 8.dp.toPx())
            drawRoundRect(OrbitColors.Accent.copy(alpha = 0.06f), tl + Offset(0f, 3.dp.toPx()), Size(w, h), CornerRadius(h / 2))
            drawRoundRect(Color.White, tl, Size(w, h), CornerRadius(h / 2))
            drawRoundRect(OrbitColors.CardBorder, tl, Size(w, h), CornerRadius(h / 2), style = Stroke(1.dp.toPx()))
            drawText(title, topLeft = Offset(cx - title.size.width / 2f, tl.y + 5.dp.toPx()))
            drawText(sub, topLeft = Offset(cx - sub.size.width / 2f, tl.y + 5.dp.toPx() + title.size.height))
        }
    }
}

/** White glossy orb with a soft colored shadow. */
private fun DrawScope.orb(c: Offset, r: Float, tint: Color) {
    drawCircle(tint.copy(alpha = 0.18f), r * 1.08f, c + Offset(0f, r * 0.12f))
    drawCircle(Brush.linearGradient(listOf(Color.White, Color(0xFFF1F2FB)), c - Offset(r, r), c + Offset(r, r)), r, c)
    drawCircle(Color(0xFFE6E8F7), r, c, style = Stroke(1.dp.toPx()))
}

private fun DrawScope.sparkle(c: Offset, s: Float, color: Color) {
    val p = Path().apply {
        moveTo(c.x, c.y - s); quadraticTo(c.x, c.y, c.x + s, c.y)
        quadraticTo(c.x, c.y, c.x, c.y + s); quadraticTo(c.x, c.y, c.x - s, c.y)
        quadraticTo(c.x, c.y, c.x, c.y - s); close()
    }
    drawPath(p, color)
}

private fun DrawScope.icon(p: Painter, center: Offset, s: Float, tint: Color) {
    translate(center.x - s / 2, center.y - s / 2) {
        with(p) { draw(Size(s, s), colorFilter = ColorFilter.tint(tint)) }
    }
}

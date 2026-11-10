package dev.orbit.android.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DesktopMac
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mouse
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.data.StreamState
import dev.orbit.android.ui.Features
import dev.orbit.android.ui.InputSender
import dev.orbit.android.ui.components.EmptyState
import dev.orbit.android.ui.components.OrbitScreen
import dev.orbit.android.ui.components.TouchpadSurface
import dev.orbit.android.ui.components.glass
import dev.orbit.android.ui.theme.OrbitColors
import org.json.JSONObject
import kotlin.math.hypot

/** Live view of the Mac screen (channel-1 JPEG frames) with direct control. */
@Composable
fun MacScreenScreen(back: () -> Unit) {
    val primary by OrbitRepository.primaryDevice.collectAsStateWithLifecycle()
    val frame by OrbitRepository.liveFrame.collectAsStateWithLifecycle()
    val state by OrbitRepository.streamState.collectAsStateWithLifecycle()
    var touchpadMode by remember { mutableStateOf(false) }
    var keyboard by remember { mutableStateOf(false) }
    val d = primary
    val widthPx = with(LocalDensity.current) { LocalConfiguration.current.screenHeightDp.dp.roundToPx() }.coerceIn(720, 1920)

    DisposableEffect(d?.id, d?.connected) {
        if (d?.connected == true) {
            OrbitRepository.streamState.value = StreamState(requested = true)
            OrbitRepository.send(d.id, "screen.stream.start", JSONObject().put("maxWidth", widthPx).put("fps", 12).put("quality", 60).toString())
        }
        onDispose {
            if (d?.connected == true) OrbitRepository.send(d.id, "screen.stream.stop", quiet = true)
            OrbitRepository.streamState.value = StreamState()
            OrbitRepository.liveFrame.value = null
        }
    }

    OrbitScreen("Mac screen", back, feature = Features.MacScreen, subtitle = when {
        d == null -> "No Mac paired"
        state.error != null -> state.error
        frame != null -> "Live · ${frame!!.width}×${frame!!.height}"
        else -> "Connecting to ${d.name}…"
    }, scroll = false) {
        Box(Modifier.fillMaxWidth().weight(1f).glass(RoundedCornerShape(24.dp)).background(Color(0xFF0E1022)), contentAlignment = Alignment.Center) {
            val f = frame
            if (f != null && f.deviceId == d?.id) {
                LiveImage(f.bitmap, touchpadMode)
            } else if (state.error != null) {
                Box(Modifier.padding(16.dp)) {
                    EmptyState(Icons.Rounded.DesktopMac, "Can't show the screen", state.error ?: "", )
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = OrbitColors.Accent)
                    Spacer(Modifier.height(12.dp))
                    Text("Waiting for the first frame…", color = Color.White.copy(alpha = 0.7f), textAlign = TextAlign.Center)
                }
            }
            if (touchpadMode) TouchpadSurface(Modifier.fillMaxSize())
        }
        if (keyboard) {
            Column(Modifier.height(260.dp)) { KeyboardPane() }
        }
        Row(Modifier.fillMaxWidth().glass(CircleShape, elevation = 6.dp).padding(6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            ToolButton(if (touchpadMode) Icons.Rounded.TouchApp else Icons.Rounded.Mouse, if (touchpadMode) "Touchpad" else "Direct", touchpadMode) { touchpadMode = !touchpadMode }
            ToolButton(Icons.Rounded.Keyboard, "Keys", keyboard) { keyboard = !keyboard }
            ToolButton(Icons.Rounded.Screenshot, "Shot", false) { d?.let { OrbitRepository.send(it.id, "screen.capture"); OrbitRepository.emit("Screenshot requested") } }
        }
        Spacer(Modifier.navigationBarsPadding().height(4.dp))
    }
}

@Composable
private fun ToolButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.clip(CircleShape).background(if (on) OrbitColors.Accent else Color.Transparent).clickable { onClick() }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (on) Color.White else OrbitColors.Ink, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = if (on) Color.White else OrbitColors.Ink, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun LiveImage(bmp: android.graphics.Bitmap, touchpadMode: Boolean) {
    val img = remember(bmp) { bmp.asImageBitmap() }
    val haptic = LocalHapticFeedback.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val bw = constraints.maxWidth.toFloat()
        val bh = constraints.maxHeight.toFloat()
        val scale = minOf(bw / img.width, bh / img.height)
        val w = img.width * scale
        val h = img.height * scale
        val left = (bw - w) / 2
        val top = (bh - h) / 2
        fun norm(p: Offset) = Offset(((p.x - left) / w).coerceIn(0f, 1f), ((p.y - top) / h).coerceIn(0f, 1f))
        Canvas(
            Modifier.fillMaxSize().then(if (touchpadMode) Modifier else Modifier.pointerInput(w, h) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val start = System.currentTimeMillis()
                    var moved = 0f
                    var maxPointers = 1
                    var dragging = false
                    val n0 = norm(down.position)
                    InputSender.pointer(n0.x.toDouble(), n0.y.toDouble())
                    while (true) {
                        val ev = awaitPointerEvent()
                        val pressed = ev.changes.filter { it.pressed }
                        maxPointers = maxOf(maxPointers, pressed.size)
                        if (pressed.isEmpty()) {
                            if (dragging) InputSender.drag(false)
                            else if (moved < viewConfiguration.touchSlop) {
                                val long = System.currentTimeMillis() - start > 450
                                InputSender.click(if (maxPointers >= 2 || long) "right" else "left")
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            break
                        }
                        if (pressed.size >= 2) {
                            var dx = 0f; var dy = 0f
                            pressed.forEach { val dd = it.position - it.previousPosition; dx += dd.x; dy += dd.y }
                            moved += hypot(dx, dy)
                            InputSender.scroll((dx / pressed.size / density).toDouble(), (dy / pressed.size / density).toDouble())
                        } else {
                            val c = pressed[0]
                            moved += hypot((c.position - c.previousPosition).x, (c.position - c.previousPosition).y)
                            if (moved > viewConfiguration.touchSlop && maxPointers == 1) {
                                if (!dragging && System.currentTimeMillis() - start > 350) { dragging = true; InputSender.drag(true); haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                                val n = norm(c.position)
                                InputSender.pointer(n.x.toDouble(), n.y.toDouble())
                            }
                        }
                        ev.changes.forEach { it.consume() }
                    }
                }
            }),
        ) {
            drawImage(img, srcSize = IntSize(img.width, img.height), dstOffset = IntOffset(left.toInt(), top.toInt()), dstSize = IntSize(w.toInt(), h.toInt()))
            drawRect(Color.White.copy(alpha = 0.06f), Offset(left, top), Size(w, h), style = androidx.compose.ui.graphics.drawscope.Stroke(1f))
        }
    }
}

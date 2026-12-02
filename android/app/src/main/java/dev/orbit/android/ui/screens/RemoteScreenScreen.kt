package dev.orbit.android.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CallEnd
import androidx.compose.material.icons.outlined.DesktopAccessDisabled
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Mouse
import androidx.compose.material.icons.outlined.Screenshot
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.data.OrbitSettings
import dev.orbit.android.data.StreamState
import dev.orbit.android.ui.InputSender
import dev.orbit.android.ui.components.CircleButton
import dev.orbit.android.ui.components.OrbitCard
import dev.orbit.android.ui.components.SegmentPills
import dev.orbit.android.ui.components.orbitSliderColors
import dev.orbit.android.ui.components.TopBar
import dev.orbit.android.ui.components.TouchpadSurface
import dev.orbit.android.ui.components.cardShadow
import dev.orbit.android.ui.components.peerNoun
import dev.orbit.android.ui.formatDuration
import dev.orbit.android.ui.theme.Orbit
import dev.orbit.android.ui.theme.OrbitShapes
import dev.orbit.android.ui.theme.OrbitType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.math.hypot

/**
 * Live view of the computer's screen (channel-1 JPEG frames) with direct control, styled after
 * the reference video call: a primary frame, the stream in a big rounded card, a live chip and a
 * floating control bar. The stream runs only while this screen is started (stops in background).
 */
@Composable
fun RemoteScreenScreen(back: () -> Unit) {
    val primary by OrbitRepository.primaryDevice.collectAsStateWithLifecycle()
    val frame by OrbitRepository.liveFrame.collectAsStateWithLifecycle()
    val state by OrbitRepository.streamState.collectAsStateWithLifecycle()
    var touchpadMode by remember { mutableStateOf(false) }
    var keyboard by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var startedAt by remember { mutableLongStateOf(0L) }
    val d = primary
    val c = Orbit.colors

    LifecycleStartEffect(d?.id, d?.connected) {
        if (d?.connected == true) {
            OrbitRepository.streamState.value = StreamState(requested = true)
            OrbitRepository.send(d.id, "screen.stream.start", streamParams(OrbitRepository.cfg).toString())
            startedAt = System.currentTimeMillis()
        }
        onStopOrDispose {
            if (d?.connected == true) OrbitRepository.send(d.id, "screen.stream.stop", quiet = true)
            OrbitRepository.streamState.value = StreamState()
            OrbitRepository.liveFrame.value = null
        }
    }

    Column(Modifier.fillMaxSize().background(c.primary)) {
        TopBar(
            d?.name ?: "Screen", back, onPrimary = true,
            subtitle = when {
                d == null -> noPeer(null)
                state.error != null -> state.error
                frame != null -> "Live · ${frame!!.width}×${frame!!.height}"
                else -> "Connecting…"
            },
            action = {
                CircleButton(Icons.Outlined.Screenshot, "Screenshot", {
                    d?.let { OrbitRepository.send(it.id, "screen.capture"); OrbitRepository.emit("Screenshot requested") }
                }, size = 50.dp, container = Color.White, tint = Color(0xFF16171C))
            },
        )
        Box(
            Modifier.fillMaxWidth().weight(1f).padding(horizontal = 12.dp).padding(top = 8.dp)
                .clip(RoundedCornerShape(OrbitShapes.xl)).background(Color(0xFF0E1022)),
            contentAlignment = Alignment.Center,
        ) {
            val f = frame
            if (f != null && f.deviceId == d?.id) {
                LiveImage(f.bitmap, touchpadMode)
            } else {
                Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (state.error != null || d?.connected != true) {
                        Icon(Icons.Outlined.DesktopAccessDisabled, null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(40.dp))
                        Spacer(Modifier.height(12.dp))
                        Text(
                            state.error ?: if (d == null) noPeer(null) else "${d.name} is offline",
                            color = Color.White.copy(alpha = 0.8f), style = OrbitType.body, textAlign = TextAlign.Center,
                        )
                    } else {
                        CircularProgressIndicator(color = Color.White, trackColor = Color.White.copy(alpha = 0.15f))
                        Spacer(Modifier.height(12.dp))
                        Text("Waiting for the first frame…", color = Color.White.copy(alpha = 0.7f), style = OrbitType.body, textAlign = TextAlign.Center)
                    }
                }
            }
            if (touchpadMode) TouchpadSurface(Modifier.fillMaxSize())
            if (frame != null) LiveChip(startedAt, Modifier.align(Alignment.TopStart).padding(14.dp))
        }
        if (showSettings) StreamSettingsCard { n ->
            // Applied live: a running stream switches in place (screen.stream.config), no restart.
            if (d?.connected == true && OrbitRepository.streamState.value.requested) {
                OrbitRepository.send(d.id, "screen.stream.config", streamParams(n).toString(), quiet = true)
            }
        }
        if (keyboard) {
            OrbitCard(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 10.dp).heightIn(max = 300.dp)) {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) { KeyboardPane(d, inCard = true) }
            }
        }
        // Floating control bar.
        Row(
            Modifier.align(Alignment.CenterHorizontally).navigationBarsPadding().padding(vertical = 14.dp)
                .cardShadow(c, CircleShape, 14.dp).background(Color(0xE616171C), CircleShape).padding(7.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val on = Color.White
            val off = Color.White.copy(alpha = 0.14f)
            CircleButton(if (touchpadMode) Icons.Outlined.TouchApp else Icons.Outlined.Mouse, if (touchpadMode) "Touchpad mode" else "Direct mode",
                { touchpadMode = !touchpadMode }, size = 54.dp, container = if (touchpadMode) on else off, tint = if (touchpadMode) Color(0xFF16171C) else Color.White)
            CircleButton(Icons.Outlined.Tune, "Stream settings", { showSettings = !showSettings; if (showSettings) keyboard = false }, size = 54.dp,
                container = if (showSettings) on else off, tint = if (showSettings) Color(0xFF16171C) else Color.White)
            CircleButton(Icons.Outlined.Keyboard, "Keyboard", { keyboard = !keyboard; if (keyboard) showSettings = false }, size = 54.dp,
                container = if (keyboard) on else off, tint = if (keyboard) Color(0xFF16171C) else Color.White)
            CircleButton(Icons.Outlined.Screenshot, "Screenshot", {
                d?.let { OrbitRepository.send(it.id, "screen.capture"); OrbitRepository.emit("Screenshot of your ${peerNoun(it)} requested") }
            }, size = 54.dp, container = off, tint = Color.White)
            CircleButton(Icons.Outlined.CallEnd, "Stop viewing", back, size = 54.dp, container = c.danger, tint = Color.White)
        }
    }
}

private val Resolutions = listOf(480 to "480p", 720 to "720p", 1080 to "1080p", 0 to "Native")
private val FrameRates = listOf(10, 15, 20, 30)

/** Longest edge the computer may send for a resolution choice (0 = native, capped at 4096). */
private fun maxWidthFor(res: Int) = when (res) { 480 -> 854; 720 -> 1280; 1080 -> 1920; else -> 4096 }

private fun streamParams(s: OrbitSettings) =
    JSONObject().put("maxWidth", maxWidthFor(s.streamResolution)).put("fps", s.streamFps).put("quality", s.streamQuality)

/** Resolution, frame rate and quality for the live view. Sits under the stream (never over it). */
@Composable
private fun StreamSettingsCard(onChange: (OrbitSettings) -> Unit) {
    val s by OrbitRepository.settingsState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val c = Orbit.colors
    var quality by remember(s.streamQuality) { mutableFloatStateOf(s.streamQuality.toFloat()) }
    fun set(f: (OrbitSettings) -> OrbitSettings) {
        val n = f(OrbitRepository.cfg)
        scope.launch { OrbitRepository.settings.update(f) }
        onChange(n)
    }
    OrbitCard(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 10.dp), padding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Resolution", style = OrbitType.label, color = c.inkMuted)
            SegmentPills(Resolutions.map { null to it.second }, Resolutions.indexOfFirst { it.first == s.streamResolution }, { i ->
                set { it.copy(streamResolution = Resolutions[i].first) }
            }, height = 40.dp)
            Text("Frame rate", style = OrbitType.label, color = c.inkMuted, modifier = Modifier.padding(top = 4.dp))
            SegmentPills(FrameRates.map { null to "$it fps" }, FrameRates.indexOf(s.streamFps), { i ->
                set { it.copy(streamFps = FrameRates[i]) }
            }, height = 40.dp)
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Quality", style = OrbitType.label, color = c.inkMuted)
                Slider(quality, { quality = it }, Modifier.weight(1f).padding(horizontal = 12.dp), valueRange = 10f..95f,
                    onValueChangeFinished = { val q = quality.toInt(); set { it.copy(streamQuality = q) } }, colors = orbitSliderColors())
                Text("${quality.toInt()}%", style = OrbitType.label, color = c.ink, modifier = Modifier.width(40.dp), textAlign = TextAlign.End)
            }
        }
    }
}

/** "● 03:12" white pill: elapsed viewing time (ticks once a second, only while shown). */
@Composable
private fun LiveChip(startedAt: Long, modifier: Modifier) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    val c = Orbit.colors
    Row(modifier.background(Color.White, CircleShape).padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(c.danger, CircleShape))
        Spacer(Modifier.width(7.dp))
        Text(formatDuration(if (startedAt > 0) now - startedAt else 0), style = OrbitType.label, color = Color(0xFF16171C))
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
                            val ch = pressed[0]
                            moved += hypot((ch.position - ch.previousPosition).x, (ch.position - ch.previousPosition).y)
                            if (moved > viewConfiguration.touchSlop && maxPointers == 1) {
                                if (!dragging && System.currentTimeMillis() - start > 350) { dragging = true; InputSender.drag(true); haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                                val n = norm(ch.position)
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

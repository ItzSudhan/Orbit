package dev.orbit.desktop.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import dev.orbit.desktop.features.StreamOptions
import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.ui.NeedsDevice
import dev.orbit.desktop.ui.can
import dev.orbit.desktop.ui.components.CircleButton
import dev.orbit.desktop.ui.components.Label
import dev.orbit.desktop.ui.components.OIcon
import dev.orbit.desktop.ui.components.OrbitCard
import dev.orbit.desktop.ui.components.OrbitSlider
import dev.orbit.desktop.ui.components.PhoneControls
import dev.orbit.desktop.ui.components.Pill
import dev.orbit.desktop.ui.components.PillButton
import dev.orbit.desktop.ui.components.PillField
import dev.orbit.desktop.ui.components.SectionTitle
import dev.orbit.desktop.ui.components.SegmentPill
import dev.orbit.desktop.ui.components.Toggle
import dev.orbit.desktop.ui.components.Tone
import dev.orbit.desktop.ui.components.TopBar
import dev.orbit.desktop.ui.components.rememberTicker
import dev.orbit.desktop.ui.theme.Orbit
import dev.orbit.desktop.ui.theme.Radii
import dev.orbit.desktop.ui.theme.Space

@Composable
fun PhoneScreen(model: AppModel) {
    val d = model.primaryDevice
    if (d == null || !d.paired) { NeedsDevice(model, "the phone screen"); return }
    val p = model.phone
    val live = p.streaming && p.frameDevice == d.id
    // Never keep a phone stream running while nobody is looking at it.
    DisposableEffect(d.id) { onDispose { if (p.streaming && !model.demo) p.stopStream(d.id) } }
    val subtitle = when {
        live && p.fps > 0 && p.frameW > 0 -> "${p.frameW}×${p.frameH} · ${"%.0f".format(p.fps)} fps · tap, swipe and scroll to control"
        live -> "Waiting for the first frame…"
        else -> "Phone screen"
    }
    ScreenFrame(scroll = false) {
        TopBar(d.name, subtitle) {
            if (live) LiveTimer(p.streamStartedAt)
            if (d.can("screen")) {
                if (live) PillButton("Stop", { p.stopStream(d.id) }, icon = "stop", tone = Tone.Raised)
                else PillButton("Start live view", { p.startStream(d.id) }, icon = "play", enabled = d.connected)
            }
        }
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
            Stage(model, d.id, live, Modifier.weight(1f).fillMaxHeight())
            Column(Modifier.width(380.dp).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                OrbitCard(Modifier.fillMaxWidth()) {
                    SectionTitle("Capture")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillButton("Screenshot", { p.requestScreenshot(d.id) }, Modifier.weight(1f), icon = "screenshot", tone = Tone.Sunken, enabled = d.connected && d.can("screen"))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillButton("Photo", { p.takePhoto(d.id, false) }, Modifier.weight(1f), icon = "camera", tone = Tone.Sunken, enabled = d.connected && d.can("camera"))
                        PillButton("Selfie", { p.takePhoto(d.id, true) }, Modifier.weight(1f), icon = "selfie", tone = Tone.Sunken, enabled = d.connected && d.can("camera"))
                    }
                    p.awaiting?.let {
                        Spacer(Modifier.height(10.dp))
                        Label("Waiting for the $it from ${d.name}…", Orbit.type.caption, Orbit.colors.inkMuted)
                    }
                }
                StreamCard(model, live)
                if (d.can("volume")) PhoneControls(model, d, Modifier.fillMaxWidth().height(200.dp))
                ShareThisPc(model)
            }
        }
    }
}

/** "● 0:42" chip in the top bar, counted from [PhoneFeature.streamStartedAt]. */
@Composable
private fun LiveTimer(since: Long?) {
    val now = rememberTicker(1000)
    val secs = ((now - (since ?: now)) / 1000).coerceAtLeast(0)
    val text = if (secs >= 3600) String.format("%d:%02d:%02d", secs / 3600, secs / 60 % 60, secs % 60) else String.format("%d:%02d", secs / 60, secs % 60)
    Pill(text, dotColor = Orbit.colors.danger, tone = Tone.Raised, height = 44.dp)
}

/** Stream settings: resolution, frame rate, JPEG quality. Applied in place while streaming (`screen.stream.config`). */
@Composable
private fun StreamCard(model: AppModel, live: Boolean) {
    val p = model.phone
    val c = Orbit.colors
    var dragQ by remember { mutableStateOf<Int?>(null) }
    OrbitCard(Modifier.fillMaxWidth()) {
        SectionTitle("Stream") {
            Label(if (live) "Changes apply instantly" else "Used when live view starts", Orbit.type.caption, c.inkMuted)
        }
        StreamSetting("Resolution", if (p.maxWidth >= StreamOptions.NATIVE) "Native" else "${p.maxWidth} px wide") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StreamOptions.widths.forEach { (w, l) ->
                    SegmentPill(null, l, p.maxWidth == w, { p.configureStream(maxWidth = w) }, Modifier.weight(1f), width = 0.dp)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        StreamSetting("Frame rate", if (live && p.fps > 0) "${"%.0f".format(p.fps)} of ${p.streamFps} fps" else "${p.streamFps} fps") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StreamOptions.fps.forEach { f ->
                    SegmentPill(null, "$f", p.streamFps == f, { p.configureStream(fps = f) }, Modifier.weight(1f), width = 0.dp)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        val q = dragQ ?: p.quality
        StreamSetting("Image quality", "$q%") {
            fun toQ(v: Float) = 10 + (v * 85).roundToInt()
            OrbitSlider(
                (p.quality - 10) / 85f,
                onCommit = { dragQ = null; p.configureStream(quality = toQ(it)) },
                onChange = { dragQ = toQ(it) },
            )
        }
    }
}

@Composable
private fun StreamSetting(title: String, value: String, control: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(title, Orbit.type.label, modifier = Modifier.weight(1f))
            Label(value, Orbit.type.caption, Orbit.colors.inkMuted, maxLines = 1)
        }
        control()
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Stage(model: AppModel, deviceId: String, live: Boolean, modifier: Modifier) {
    val p = model.phone
    val c = Orbit.colors
    var typed by remember { mutableStateOf("") }
    val on = model.devices[deviceId]?.connected == true
    // Primary stage card: the stream and the nav-keys rail side by side, the type field under them.
    // Nothing is drawn on top of the video.
    Column(modifier.clip(RoundedCornerShape(Radii.xl)).background(c.primary).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f, fill = false).fillMaxHeight(), contentAlignment = Alignment.Center) {
                val frame = p.frame?.takeIf { p.frameDevice == deviceId }
                if (frame != null) {
                    val ratio = if (p.frameW > 0 && p.frameH > 0) p.frameW.toFloat() / p.frameH else frame.width.toFloat() / frame.height
                    Box(
                        Modifier.fillMaxHeight().aspectRatio(ratio, matchHeightConstraintsFirst = true).clip(RoundedCornerShape(Radii.lg))
                            .pointerInput(deviceId) {
                                detectTapGestures(
                                    onTap = { o -> p.tap(deviceId, o.x / size.width, o.y / size.height) },
                                    onLongPress = { o -> p.longPress(deviceId, o.x / size.width, o.y / size.height) },
                                )
                            }
                            .pointerInput(deviceId) {
                                var start = Offset.Zero; var end = Offset.Zero; var t0 = 0L
                                detectDragGestures(
                                    onDragStart = { start = it; end = it; t0 = System.currentTimeMillis() },
                                    onDragEnd = {
                                        p.swipe(deviceId, start.x / size.width, start.y / size.height, end.x / size.width, end.y / size.height, System.currentTimeMillis() - t0)
                                    },
                                ) { ch, _ -> end = ch.position }
                            }
                            .onPointerEvent(PointerEventType.Scroll) { e ->
                                val ch = e.changes.firstOrNull() ?: return@onPointerEvent
                                p.scroll(deviceId, ch.position.x / size.width, ch.position.y / size.height, ch.scrollDelta.x, ch.scrollDelta.y)
                            },
                    ) { Image(frame, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        OIcon("phone", Color.White, 56.dp)
                        Spacer(Modifier.height(14.dp))
                        Label(if (p.streaming) "Waiting for the first frame…" else "See and control your phone", Orbit.type.title2, Color.White)
                        Label(p.streamError ?: "Orbit asks the phone to share its screen. Approve the prompt on the phone once.", Orbit.type.body, Color.White.copy(alpha = 0.8f))
                        Spacer(Modifier.height(18.dp))
                        PillButton("Start live view", { p.startStream(deviceId) }, icon = "play", onPrimary = true, enabled = on)
                    }
                }
            }
            NavRail(model, deviceId, live, on)
        }
        PillField(typed, { typed = it }, "Type on the phone…", Modifier.fillMaxWidth(), icon = "keyboard", height = 48.dp, onSubmit = {
            if (typed.isNotEmpty()) { p.text(deviceId, typed); typed = "" }
        })
    }
}

/** Vertical nav-keys rail beside the stream: white circles straight on the stage (no capsule around them). */
@Composable
private fun NavRail(model: AppModel, deviceId: String, live: Boolean, on: Boolean) {
    val p = model.phone
    val ink = Color(0xFF16171C)
    BoxWithConstraints(Modifier.fillMaxHeight()) {
        // 10 keys + stop, 2 group gaps: shrink the buttons to fit short windows.
        val s = ((maxHeight - 6.dp * 12 - 12.dp * 3) / 11).coerceIn(32.dp, 46.dp)
        Column(Modifier.fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
            @Composable fun key(icon: String, k: String) = CircleButton(icon, { p.key(deviceId, k) }, size = s, tint = ink, fill = Color.White, enabled = on)
            @Composable fun gap() = Spacer(Modifier.height(6.dp))
            key("back", "back")
            key("homekey", "home")
            key("recents", "recents")
            gap()
            key("bell", "notifications")
            key("tune", "quicksettings")
            gap()
            key("volume", "volume_up")
            key("volumedown", "volume_down")
            gap()
            key("screenshot", "screenshot")
            key("lock", "lock")
            CircleButton(
                if (live) "stop" else "play", { if (live) p.stopStream(deviceId) else p.startStream(deviceId) },
                size = s, tint = if (live) Orbit.colors.danger else ink, fill = Color.White, enabled = on,
            )
        }
    }
}

@Composable
private fun ShareThisPc(model: AppModel) {
    val s = model.settings.data
    val to = model.screen.streamingTo
    OrbitCard(Modifier.fillMaxWidth(), tone = if (to != null) Tone.Accent else Tone.Surface, padding = PaddingValues(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label("This PC's screen", Orbit.type.headline, if (to != null) Orbit.colors.accentInk else Orbit.colors.ink)
                Label(
                    if (to != null) "Streaming to ${model.deviceName(to)}" else if (s.allowScreenSharing) "Your phone can view and control it" else "Sharing is off",
                    Orbit.type.caption, if (to != null) Orbit.colors.accentInk.copy(alpha = 0.7f) else Orbit.colors.inkMuted,
                )
            }
            if (to != null) PillButton("Stop", { model.screen.stopStream(notify = true) }, icon = "screenoff", tone = Tone.Raised, height = 40.dp)
            else Toggle(s.allowScreenSharing, { v -> model.settings.update { it.copy(allowScreenSharing = v) } })
        }
    }
}

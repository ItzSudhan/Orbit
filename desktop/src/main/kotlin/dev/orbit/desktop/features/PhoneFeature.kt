package dev.orbit.desktop.features

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.model.Fmt
import dev.orbit.desktop.model.Tint
import dev.orbit.desktop.model.bool
import dev.orbit.desktop.model.num
import dev.orbit.desktop.model.str
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import uniffi.orbit_core.TransferInfo
import java.util.concurrent.atomic.AtomicBoolean

data class PhoneStatus(
    val volume: Int? = null,
    val muted: Boolean = false,
    val network: String? = null,
    val signal: Int? = null,
    val carrier: String? = null,
    val ringer: String? = null,
    val dnd: Boolean? = null,
    val info: List<Pair<String, String>> = emptyList(),
    val infoAt: Long? = null,
)

data class ViewerItem(val path: String, val title: String, val subtitle: String)

/** Live view presets (resolution = max frame width; 4096 means native). */
object StreamOptions {
    const val NATIVE = 4096
    val widths = listOf(480 to "480p", 720 to "720p", 1080 to "1080p", NATIVE to "Native")
    val fps = listOf(10, 15, 20, 30)
}

/**
 * Observing / controlling the phone from the PC: live screen (channel-1 frames), remote input
 * (`remote.*`), screenshot / camera requests, volume, ringer, DND, connectivity, system info.
 */
class PhoneFeature(private val model: AppModel) {
    var frame by mutableStateOf<ImageBitmap?>(null)
    var frameW by mutableStateOf(0)
    var frameH by mutableStateOf(0)
    var frameDevice by mutableStateOf<String?>(null)
    var streaming by mutableStateOf(false)
    var streamError by mutableStateOf<String?>(null)
    var fps by mutableStateOf(0.0)
    /** When the current live view started (drives the LIVE timer); null while not streaming. */
    var streamStartedAt by mutableStateOf<Long?>(null)

    // Stream settings, persisted in settings.json.
    val maxWidth: Int get() = model.settings.data.streamMaxWidth
    val streamFps: Int get() = model.settings.data.streamFps
    val quality: Int get() = model.settings.data.streamQuality
    private val frameTimes = ArrayDeque<Long>()
    private val decoding = AtomicBoolean(false)

    val status = mutableStateMapOf<String, PhoneStatus>()
    var viewer by mutableStateOf<ViewerItem?>(null)
    var awaiting by mutableStateOf<String?>(null)

    /** Called on `orbit-frames`. Decodes there; drops frames while the previous one is still decoding. */
    fun onFrame(deviceId: String, data: ByteArray) {
        if (data.size <= 4 || !decoding.compareAndSet(false, true)) return
        try {
            val w = ((data[0].toInt() and 0xff) shl 8) or (data[1].toInt() and 0xff)
            val h = ((data[2].toInt() and 0xff) shl 8) or (data[3].toInt() and 0xff)
            val img = org.jetbrains.skia.Image.makeFromEncoded(data.copyOfRange(4, data.size)).toComposeImageBitmap()
            model.scope.launch {
                frame = img
                frameW = if (w > 0) w else img.width
                frameH = if (h > 0) h else img.height
                frameDevice = deviceId
                if (!streaming) streamStartedAt = System.currentTimeMillis()
                streaming = true
                val now = System.currentTimeMillis()
                frameTimes.addLast(now)
                while (frameTimes.isNotEmpty() && now - frameTimes.first() > 2000) frameTimes.removeFirst()
                fps = frameTimes.size / 2.0
                model.pulse(deviceId)
            }
        } catch (_: Exception) {
        } finally {
            decoding.set(false)
        }
    }

    fun startStream(d: String) {
        streamError = null
        model.send(d, "screen.stream.start", "maxWidth" to maxWidth, "fps" to streamFps, "quality" to quality)
        streaming = true
        streamStartedAt = System.currentTimeMillis()
        frameDevice = d
    }

    /**
     * Changes the stream settings (persisted). While a stream runs, the change is applied in place
     * with `screen.stream.config` (no restart, no new consent prompt on the phone).
     */
    fun configureStream(maxWidth: Int? = null, fps: Int? = null, quality: Int? = null) {
        model.settings.update {
            it.copy(
                streamMaxWidth = maxWidth ?: it.streamMaxWidth,
                streamFps = (fps ?: it.streamFps).coerceIn(1, 30),
                streamQuality = (quality ?: it.streamQuality).coerceIn(10, 95),
            )
        }
        val d = frameDevice
        if (streaming && d != null) {
            model.send(d, "screen.stream.config", "maxWidth" to this.maxWidth, "fps" to streamFps, "quality" to this.quality)
        }
    }

    fun stopStream(d: String?) {
        val id = d ?: frameDevice ?: return
        model.send(id, "screen.stream.stop")
        streaming = false
        fps = 0.0
        streamStartedAt = null
    }

    fun streamState(d: String, b: JsonObject) {
        val active = b.bool("active") ?: false
        streaming = active
        streamError = b.str("error")
        if (!active) { fps = 0.0; streamStartedAt = null }
        streamError?.let { model.toast("warning", "Phone screen unavailable", it, Tint.Warning) }
    }

    // Remote input (PC → phone), coordinates normalized 0..1
    fun tap(d: String, x: Float, y: Float) = model.send(d, "remote.tap", "x" to x, "y" to y)
    fun longPress(d: String, x: Float, y: Float) = model.send(d, "remote.longpress", "x" to x, "y" to y)
    fun swipe(d: String, x1: Float, y1: Float, x2: Float, y2: Float, ms: Long) =
        model.send(d, "remote.swipe", "x1" to x1, "y1" to y1, "x2" to x2, "y2" to y2, "durationMs" to ms.coerceIn(50, 3000))
    fun scroll(d: String, x: Float, y: Float, dx: Float, dy: Float) = model.send(d, "remote.scroll", "x" to x, "y" to y, "dx" to dx, "dy" to dy)
    fun key(d: String, k: String) = model.send(d, "remote.key", "key" to k)
    fun text(d: String, t: String) = model.send(d, "remote.text", "text" to t)

    fun requestScreenshot(d: String) {
        awaiting = "screenshot"
        model.send(d, "screen.capture")
        model.toast("screenshot", "Taking a screenshot on ${model.deviceName(d)}…")
    }

    fun takePhoto(d: String, front: Boolean) {
        awaiting = "photo"
        model.send(d, "camera.capture", "facing" to if (front) "front" else "back")
        model.toast("camera", if (front) "Taking a selfie…" else "Taking a photo…", "Using ${model.deviceName(d)}'s camera")
    }

    fun received(t: TransferInfo) {
        val path = t.path ?: return
        awaiting = null
        viewer = when (t.purpose) {
            "screenshot" -> ViewerItem(path, "Screenshot", "from ${model.deviceName(t.deviceId)}")
            "photo" -> ViewerItem(path, "Photo", "from ${model.deviceName(t.deviceId)}'s camera")
            else -> return
        }
        model.requestFront()
    }

    fun update(d: String, f: (PhoneStatus) -> PhoneStatus) { status[d] = f(status[d] ?: PhoneStatus()) }

    fun setVolume(d: String, level: Int) { update(d) { it.copy(volume = level) }; model.send(d, "system.volume", "level" to level) }
    fun setMuted(d: String, muted: Boolean) { update(d) { it.copy(muted = muted) }; model.send(d, "system.volume", "muted" to muted) }
    fun setRinger(d: String, mode: String) { update(d) { it.copy(ringer = mode) }; model.send(d, "phone.ringer", "mode" to mode) }
    fun setDnd(d: String, on: Boolean) { update(d) { it.copy(dnd = on) }; model.send(d, "dnd", "enabled" to on) }
    fun power(d: String, action: String) = model.send(d, "system.power", "action" to action)

    fun handleSystemInfo(d: String, b: JsonObject) {
        val info = mutableListOf<Pair<String, String>>()
        listOfNotNull(b.str("os"), b.str("osVersion")).joinToString(" ").takeIf { it.isNotBlank() }?.let { info += "OS" to it }
        b.str("model")?.let { info += "Model" to it }
        b.str("cpu")?.let { info += "CPU" to it }
        b.num("cpuLoad")?.let { info += "CPU load" to "${it.toInt()}%" }
        b.num("memTotal")?.let { t -> info += "Memory" to "${Fmt.bytes((b.num("memUsed") ?: 0.0).toLong())} / ${Fmt.bytes(t.toLong())}" }
        b.num("diskTotal")?.let { t -> info += "Storage" to "${Fmt.bytes((b.num("diskFree") ?: 0.0).toLong())} free of ${Fmt.bytes(t.toLong())}" }
        b.num("uptimeSec")?.let { info += "Uptime" to Fmt.duration(it.toLong()) }
        update(d) { it.copy(info = info, infoAt = System.currentTimeMillis()) }
    }
}

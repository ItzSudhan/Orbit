package dev.orbit.desktop.features

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.model.J
import dev.orbit.desktop.model.Log
import dev.orbit.desktop.model.bool
import dev.orbit.desktop.model.num
import dev.orbit.desktop.model.str
import dev.orbit.desktop.platform.Os
import dev.orbit.desktop.platform.Win32
import dev.orbit.desktop.platform.WinHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.math.abs

data class MediaState(
    val source: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val playing: Boolean = false,
    val positionMs: Double = 0.0,
    val durationMs: Double = 0.0,
    val volume: Double = 0.0,
    val artworkJpeg: ByteArray? = null,
    val receivedAt: Long = System.currentTimeMillis(),
) {
    val isEmpty get() = title.isEmpty() && artist.isEmpty()
    val trackKey get() = "$source|$title|$artist|$album"
    fun position(now: Long = System.currentTimeMillis()): Double {
        if (!playing) return positionMs
        val p = positionMs + (now - receivedAt)
        return if (durationMs > 0) p.coerceAtMost(durationMs) else p
    }

    fun body(includeArtwork: Boolean): JsonObject = J.obj(
        "source" to source, "title" to title, "artist" to artist, "album" to album, "playing" to playing,
        "position" to positionMs.toLong(), "duration" to durationMs.toLong(), "volume" to volume.toInt(),
        "artwork" to if (includeArtwork) artworkJpeg?.let { Base64.getEncoder().encodeToString(it) } else null,
    )

    override fun equals(other: Any?) = other is MediaState && other.trackKey == trackKey && other.playing == playing &&
        other.positionMs == positionMs && other.volume == volume && other.receivedAt == receivedAt && other.artworkJpeg.contentEquals(artworkJpeg)
    override fun hashCode() = trackKey.hashCode()
}

/**
 * Phone → PC: `media.state` drives the now-playing UI; buttons send `media.action`.
 * PC → phone: Windows' current media session (GlobalSystemMediaTransportControls via [WinHelper]) is
 * polled every 3 s only while a phone is connected, and pushed as `media.state` on change. Phone
 * `media.action` controls it (falls back to VK_MEDIA_* keys when no session API is available).
 */
class MediaFeature(private val model: AppModel) {
    val phone = mutableStateMapOf<String, MediaState>()
    var pc by mutableStateOf<MediaState?>(null)
    private var job: Job? = null
    private var lastSent: MediaState? = null
    private var artworkKey: String? = null
    private var artwork: ByteArray? = null

    fun setActive(active: Boolean) {
        if (model.demo || !Os.isWindows) return
        if (active && job == null) {
            job = model.scope.launch {
                while (isActive) {
                    if (model.settings.data.sharePcMedia) tick()
                    delay(3000)
                }
            }
        } else if (!active) {
            job?.cancel()
            job = null
            WinHelper.stop()
        }
    }

    fun stop() = setActive(false)

    // Phone side

    fun updatePhoneState(deviceId: String, b: JsonObject) {
        var s = MediaState(
            source = b.str("source") ?: "", title = b.str("title") ?: "", artist = b.str("artist") ?: "",
            album = b.str("album") ?: "", playing = b.bool("playing") ?: false,
            positionMs = b.num("position") ?: 0.0, durationMs = b.num("duration") ?: 0.0, volume = b.num("volume") ?: 0.0,
        )
        val art = b.str("artwork")?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() }
        s = when {
            art != null -> s.copy(artworkJpeg = art)
            phone[deviceId]?.trackKey == s.trackKey -> s.copy(artworkJpeg = phone[deviceId]?.artworkJpeg)
            else -> s
        }
        phone[deviceId] = s
    }

    fun sendAction(deviceId: String, action: String, value: Double? = null) {
        model.send(deviceId, "media.action", "action" to action, "value" to value)
        val s = phone[deviceId] ?: return
        phone[deviceId] = when (action) {
            "playpause" -> s.copy(positionMs = s.position(), receivedAt = System.currentTimeMillis(), playing = !s.playing)
            "volume" -> s.copy(volume = value ?: s.volume)
            "seek" -> s.copy(positionMs = value ?: s.positionMs, receivedAt = System.currentTimeMillis())
            else -> s
        }
    }

    // PC side

    private suspend fun readPc(): MediaState? = withContext(Dispatchers.IO) {
        val r = WinHelper.call("media.state") as? JsonObject ?: return@withContext null
        var s = MediaState(
            source = prettySource(r.str("source") ?: ""), title = r.str("title") ?: "", artist = r.str("artist") ?: "",
            album = r.str("album") ?: "", playing = r.bool("playing") ?: false,
            positionMs = r.num("position") ?: 0.0, durationMs = r.num("duration") ?: 0.0,
            volume = model.system.pcVolume.toDouble(),
        )
        if (s.isEmpty) return@withContext null
        if (artworkKey != s.trackKey) {
            artworkKey = s.trackKey
            artwork = (WinHelper.call("media.artwork") as? JsonPrimitive)?.content?.let { runCatching { toJpeg(Base64.getDecoder().decode(it), 256) }.getOrNull() }
        }
        s = s.copy(artworkJpeg = artwork)
        s
    }

    private suspend fun tick() {
        val s = readPc()
        pc = s
        if (s == null || model.connectedPaired.isEmpty()) return
        if (shouldSend(s)) {
            val withArt = s.trackKey != lastSent?.trackKey
            model.broadcast("media.state", s.body(withArt))
            lastSent = s
        }
    }

    private fun shouldSend(s: MediaState): Boolean {
        val l = lastSent ?: return true
        if (l.trackKey != s.trackKey || l.playing != s.playing || abs(l.volume - s.volume) >= 1) return true
        return abs(l.position(s.receivedAt) - s.positionMs) > 3000
    }

    fun pushPcState(deviceId: String, force: Boolean = false) {
        if (!model.settings.data.sharePcMedia || !Os.isWindows || model.demo) return
        model.scope.launch {
            val s = readPc() ?: run { if (force) model.send(deviceId, "media.state", MediaState().body(false)); return@launch }
            pc = s
            model.send(deviceId, "media.state", s.body(true))
            lastSent = s
        }
    }

    /** `media.action` from the phone controls this PC. */
    fun handleAction(b: JsonObject) {
        val action = b.str("action") ?: return
        val value = b.num("value")
        Log.info("media.action $action ${value ?: ""}")
        if (action == "volume") {
            value?.let { model.system.changePcVolume(it.toInt()) }
            return
        }
        model.scope.launch(Dispatchers.IO) {
            val ok = WinHelper.available && WinHelper.call("media.action", "action" to action, "value" to value)?.let { (it as? JsonPrimitive)?.content == "true" } == true
            if (!ok) when (action) {
                "playpause", "play", "pause" -> Win32.tapKey(Win32.VK_MEDIA_PLAY_PAUSE)
                "next" -> Win32.tapKey(Win32.VK_MEDIA_NEXT_TRACK)
                "previous" -> Win32.tapKey(Win32.VK_MEDIA_PREV_TRACK)
            }
            delay(400)
            if (job != null) tick()
        }
    }

    /** Local buttons on the PC's own now-playing card. */
    fun pcAction(action: String) = handleAction(J.obj("action" to action))

    private fun prettySource(aumid: String): String {
        val a = aumid.lowercase()
        return when {
            "spotify" in a -> "Spotify"
            "chrome" in a -> "Chrome"
            "msedge" in a || "edge" in a -> "Edge"
            "firefox" in a -> "Firefox"
            "zunemusic" in a || "media.player" in a -> "Media Player"
            "vlc" in a -> "VLC"
            else -> aumid.substringAfterLast('!').substringBefore('.').ifEmpty { aumid.substringBefore('.') }
        }
    }

    companion object {
        fun toJpeg(bytes: ByteArray, max: Int): ByteArray? {
            val img = ImageIO.read(ByteArrayInputStream(bytes)) ?: return null
            val scale = minOf(1.0, max.toDouble() / maxOf(img.width, img.height))
            val w = (img.width * scale).toInt().coerceAtLeast(1)
            val h = (img.height * scale).toInt().coerceAtLeast(1)
            val out = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
            val g = out.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.drawImage(img, 0, 0, w, h, null)
            g.dispose()
            val bos = ByteArrayOutputStream()
            ImageIO.write(out, "jpg", bos)
            return bos.toByteArray()
        }
    }
}

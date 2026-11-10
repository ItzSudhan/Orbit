package dev.orbit.android.data

import org.json.JSONObject

/** `media.state` (PROTOCOL.md §6). */
data class MediaState(
    val source: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val playing: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val volume: Int = 50,
    val artworkB64: String? = null,
    /** Local receive time, used to extrapolate the position while playing. */
    val receivedAt: Long = System.currentTimeMillis(),
) {
    fun toJson(): String = JSONObject().apply {
        put("source", source); put("title", title); put("artist", artist); put("album", album)
        put("playing", playing); put("position", positionMs); put("duration", durationMs)
        put("volume", volume); artworkB64?.let { put("artwork", it) }
    }.toString()

    companion object {
        fun fromJson(o: JSONObject, previous: MediaState?) = MediaState(
            source = o.optString("source"),
            title = o.optString("title"),
            artist = o.optString("artist"),
            album = o.optString("album"),
            playing = o.optBoolean("playing"),
            positionMs = o.optLong("position"),
            durationMs = o.optLong("duration"),
            volume = o.optInt("volume", previous?.volume ?: 50),
            // Artwork is optional; keep the previous one if the track did not change.
            artworkB64 = o.optString("artwork").takeIf { it.isNotEmpty() }
                ?: previous?.artworkB64?.takeIf { previous.title == o.optString("title") },
        )
    }
}

/** One entry of `command.list`. */
data class RemoteCommand(val id: String, val name: String, val icon: String)

enum class ClipDirection { SENT, RECEIVED }
data class ClipEntry(val text: String, val direction: ClipDirection, val deviceName: String, val time: Long = System.currentTimeMillis())

data class LogLine(val level: String, val message: String, val time: Long = System.currentTimeMillis())

/** Transient UI messages (snackbars). */
data class UiEvent(val message: String, val error: Boolean = false)

/** Visual transport kinds for the UI (LAN split into Wi-Fi vs Tailscale by address). */
enum class LinkKind { WIFI, TAILSCALE, BLUETOOTH, RELAY }

data class VolumeState(val level: Int, val muted: Boolean)

data class SysInfo(
    val os: String, val osVersion: String, val model: String, val cpu: String?,
    val memTotal: Long?, val memUsed: Long?, val diskTotal: Long?, val diskFree: Long?,
    val uptimeSec: Long?, val cpuLoad: Int?,
) {
    companion object {
        fun from(o: JSONObject) = SysInfo(
            o.optString("os"), o.optString("osVersion"), o.optString("model"), o.optString("cpu").ifEmpty { null },
            o.optLong("memTotal").takeIf { o.has("memTotal") }, o.optLong("memUsed").takeIf { o.has("memUsed") },
            o.optLong("diskTotal").takeIf { o.has("diskTotal") }, o.optLong("diskFree").takeIf { o.has("diskFree") },
            o.optLong("uptimeSec").takeIf { o.has("uptimeSec") }, o.optInt("cpuLoad").takeIf { o.has("cpuLoad") },
        )
    }
}

class LiveFrame(val deviceId: String, val bitmap: android.graphics.Bitmap, val width: Int, val height: Int, val seq: Long, val at: Long = System.currentTimeMillis())

data class StreamState(val active: Boolean = false, val error: String? = null, val requested: Boolean = false)

data class FsEntry(val name: String, val path: String, val dir: Boolean, val size: Long, val modified: Long, val mime: String?)
data class FsListing(val requestId: String, val path: String, val entries: List<FsEntry>, val error: String?)

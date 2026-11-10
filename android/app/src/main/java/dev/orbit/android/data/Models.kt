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

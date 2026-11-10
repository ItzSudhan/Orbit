package dev.orbit.android.feature

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import dev.orbit.android.data.MediaState
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.data.TAG
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/**
 * Exposes the phone's active media session to the Mac (`media.state`) and executes `media.action`.
 * Needs the notification listener permission (MediaSessionManager.getActiveSessions).
 */
object PhoneMediaBridge {
    private var ctx: Context? = null
    private var msm: MediaSessionManager? = null
    @Volatile private var controller: MediaController? = null
    private val main = Handler(Looper.getMainLooper())
    private var artCache: Pair<String, String?>? = null
    val current = MutableStateFlow<MediaState?>(null)

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list -> pick(list ?: emptyList()) }

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = schedule()
        override fun onMetadataChanged(metadata: MediaMetadata?) = schedule()
        override fun onSessionDestroyed() { main.post { msm?.let { m -> runCatching { pick(m.getActiveSessions(component())) } } } }
    }
    private val sendRunnable = Runnable { sendState(null, force = false) }

    private fun component() = ComponentName(ctx!!, NotificationMirrorService::class.java)

    fun attach(context: Context) {
        main.post {
            ctx = context.applicationContext
            detachInternal()
            if (!OrbitRepository.cfg.mirrorMedia || !NotificationMirrorService.isEnabled(ctx!!)) return@post
            val m = ctx!!.getSystemService(MediaSessionManager::class.java) ?: return@post
            try {
                m.addOnActiveSessionsChangedListener(sessionsListener, component(), main)
                msm = m
                pick(m.getActiveSessions(component()))
                Log.i(TAG, "media bridge attached")
            } catch (e: SecurityException) {
                Log.w(TAG, "media bridge: no notification access")
            }
        }
    }

    fun detach() = main.post { detachInternal() }

    private fun detachInternal() {
        msm?.let { runCatching { it.removeOnActiveSessionsChangedListener(sessionsListener) } }
        msm = null
        controller?.unregisterCallback(callback)
        controller = null
    }

    private fun pick(list: List<MediaController>) {
        val best = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.firstOrNull()
        if (best?.sessionToken == controller?.sessionToken) return
        controller?.unregisterCallback(callback)
        controller = best
        best?.registerCallback(callback, main)
        schedule()
    }

    private fun schedule() {
        main.removeCallbacks(sendRunnable)
        main.postDelayed(sendRunnable, 250)
    }

    private fun snapshot(): MediaState {
        val c = controller
        val context = ctx
        val am = context?.getSystemService(AudioManager::class.java)
        val vol = am?.let { it.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / it.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) } ?: 50
        if (c == null || context == null) return MediaState(volume = vol)
        val md = c.metadata
        val ps = c.playbackState
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: ""
        var pos = ps?.position ?: 0L
        if (ps?.state == PlaybackState.STATE_PLAYING && ps.lastPositionUpdateTime > 0) {
            pos += ((SystemClock.elapsedRealtime() - ps.lastPositionUpdateTime) * ps.playbackSpeed).toLong()
        }
        val source = runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(c.packageName, 0)).toString()
        }.getOrDefault(c.packageName)
        val key = c.packageName + "|" + title
        val art = if (artCache?.first == key) artCache?.second else {
            val bmp = md?.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            val enc = bmp?.let { jpegB64(it) }
            artCache = key to enc
            enc
        }
        return MediaState(
            source = source,
            title = title,
            artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: "",
            album = md?.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: "",
            playing = ps?.state == PlaybackState.STATE_PLAYING,
            positionMs = pos.coerceAtLeast(0),
            durationMs = md?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0) ?: 0,
            volume = vol,
            artworkB64 = art,
        )
    }

    private var lastSentJson: String? = null

    /** Sends the phone's media state to one device (or all connected when null). */
    fun sendState(deviceId: String?, force: Boolean) {
        if (!OrbitRepository.cfg.mirrorMedia && !force) return
        val s = snapshot()
        current.value = s.takeIf { it.title.isNotEmpty() }
        val json = s.toJson()
        if (!force && json == lastSentJson) return
        lastSentJson = json
        if (deviceId != null) OrbitRepository.send(deviceId, "media.state", json, quiet = true)
        else OrbitRepository.broadcast("media.state", json)
    }

    fun handleAction(context: Context, body: JSONObject) {
        val action = body.optString("action")
        val value = body.optDouble("value", Double.NaN)
        Log.i(TAG, "phone media.action $action ${if (value.isNaN()) "" else value}")
        val tc = controller?.transportControls
        when (action) {
            "playpause" -> if (controller?.playbackState?.state == PlaybackState.STATE_PLAYING) tc?.pause() else tc?.play()
            "play" -> tc?.play()
            "pause" -> tc?.pause()
            "next" -> tc?.skipToNext()
            "previous" -> tc?.skipToPrevious()
            "seek" -> if (!value.isNaN()) tc?.seekTo(value.toLong())
            "volume" -> if (!value.isNaN()) {
                val am = context.getSystemService(AudioManager::class.java)
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                am.setStreamVolume(AudioManager.STREAM_MUSIC, (value / 100.0 * max).toInt().coerceIn(0, max), 0)
            }
        }
        schedule()
    }

    private fun jpegB64(b: Bitmap): String {
        val s = NotificationMirrorService.scale(b, 256)
        val out = ByteArrayOutputStream()
        s.compress(Bitmap.CompressFormat.JPEG, 80, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }
}

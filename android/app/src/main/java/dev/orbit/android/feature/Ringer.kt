package dev.orbit.android.feature

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.data.TAG
import dev.orbit.android.service.Notifier

/** Find my phone: loud alarm on the alarm stream (ignores silent / vibrate ringer mode). Main thread only. */
object Ringer {
    private var player: MediaPlayer? = null
    private var tone: ToneGenerator? = null
    private var savedVolume: Int? = null
    private var vibrator: Vibrator? = null
    private val handler = Handler(Looper.getMainLooper())
    private val autoStop = Runnable { appCtx?.let { stop(it) } }
    private var appCtx: Context? = null
    private val toneLoop = object : Runnable {
        override fun run() {
            tone?.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, 900)
            handler.postDelayed(this, 1100)
        }
    }

    fun start(ctx: Context, from: String) {
        val c = ctx.applicationContext
        appCtx = c
        if (OrbitRepository.ringing.value) return
        Log.i(TAG, "findmyphone: ringing (requested by $from)")
        OrbitRepository.ringing.value = true
        val am = c.getSystemService(AudioManager::class.java)
        runCatching {
            savedVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
            am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
        }
        val uri = RingtoneManager.getActualDefaultRingtoneUri(c, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        player = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                setDataSource(c, uri!!)
                isLooping = true
                prepare()
                start()
            }
        }.onFailure { Log.w(TAG, "ringtone failed (${it.message}); using tone generator") }.getOrNull()
        if (player == null) {
            tone = runCatching { ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME) }.getOrNull()
            handler.post(toneLoop)
        }
        vibrator = if (Build.VERSION.SDK_INT >= 31) c.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") c.getSystemService(Vibrator::class.java)
        runCatching { vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 600, 400), 0)) }
        Notifier.postFind(c, from)
        if (ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            runCatching { c.startActivity(Intent(c, FindPhoneActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
        handler.postDelayed(autoStop, 5 * 60_000L)
    }

    fun stop(ctx: Context) {
        val c = ctx.applicationContext
        handler.removeCallbacks(autoStop)
        handler.removeCallbacks(toneLoop)
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
        tone?.release(); tone = null
        vibrator?.cancel(); vibrator = null
        savedVolume?.let { v -> runCatching { c.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, v, 0) } }
        savedVolume = null
        Notifier.cancelFind(c)
        if (OrbitRepository.ringing.value) Log.i(TAG, "findmyphone: stopped")
        OrbitRepository.ringing.value = false
    }
}

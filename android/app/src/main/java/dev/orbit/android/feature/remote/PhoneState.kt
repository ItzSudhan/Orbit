package dev.orbit.android.feature.remote

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.database.ContentObserver
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.telephony.TelephonyManager
import android.util.Log
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.data.TAG
import org.json.JSONObject

/** Volume, connectivity, ringer mode and Do Not Disturb. */
internal object PhoneState {
    private val main = Handler(Looper.getMainLooper())
    private var appCtx: Context? = null
    private var volumeObserver: ContentObserver? = null
    private var netCallback: ConnectivityManager.NetworkCallback? = null
    private var lastVolume: String? = null
    private var lastConnectivity: String? = null

    private val volumeTick = Runnable { appCtx?.let { c -> volumeJson(c).let { if (it != lastVolume) { lastVolume = it; OrbitRepository.broadcast("system.volume.state", it) } } } }
    private val connTick = Runnable { appCtx?.let { c -> pushConnectivity(c, null) } }
    private val poll = object : Runnable {
        override fun run() { appCtx?.let { pushConnectivity(it, null) }; main.postDelayed(this, 60_000) }
    }

    fun start(ctx: Context) {
        val c = ctx.applicationContext
        appCtx = c
        if (volumeObserver == null) {
            val obs = object : ContentObserver(main) {
                override fun onChange(selfChange: Boolean) { main.removeCallbacks(volumeTick); main.postDelayed(volumeTick, 300) }
            }
            runCatching { c.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, obs) }.onSuccess { volumeObserver = obs }
        }
        if (netCallback == null) {
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = schedule()
                override fun onLost(network: Network) = schedule()
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = schedule()
            }
            runCatching { c.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(cb) }
                .onSuccess { netCallback = cb }.onFailure { Log.w(TAG, "connectivity callback failed", it) }
        }
        main.removeCallbacks(poll)
        main.postDelayed(poll, 60_000)
    }

    private fun schedule() { main.removeCallbacks(connTick); main.postDelayed(connTick, 1500) }

    fun stop(ctx: Context) {
        val c = ctx.applicationContext
        volumeObserver?.let { runCatching { c.contentResolver.unregisterContentObserver(it) } }
        volumeObserver = null
        netCallback?.let { runCatching { c.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) } }
        netCallback = null
        main.removeCallbacks(poll); main.removeCallbacks(connTick); main.removeCallbacks(volumeTick)
    }

    // ---- volume ----

    fun volumeJson(ctx: Context): String {
        val am = ctx.getSystemService(AudioManager::class.java)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val level = am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max
        return JSONObject().put("level", level).put("muted", am.isStreamMute(AudioManager.STREAM_MUSIC)).toString()
    }

    fun setVolume(ctx: Context, body: JSONObject) {
        val am = ctx.getSystemService(AudioManager::class.java)
        if (body.has("level")) {
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val v = (body.optDouble("level", 0.0) / 100.0 * max).toInt().coerceIn(0, max)
            runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0) }
        }
        if (body.has("muted")) {
            val dir = if (body.optBoolean("muted")) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE
            runCatching { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, 0) }
        }
    }

    // ---- connectivity ----

    fun connectivityJson(ctx: Context): String {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val tm = ctx.getSystemService(TelephonyManager::class.java)
        var network = "none"
        var signal = 0
        when {
            caps == null -> Unit
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> {
                network = "wifi"
                signal = wifiLevel(ctx, caps)
            }
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> {
                network = cellularGeneration(ctx, tm)
                signal = if (Build.VERSION.SDK_INT >= 28) runCatching { tm?.signalStrength?.level ?: 0 }.getOrDefault(0) else 2
            }
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> { network = "wifi"; signal = 4 }
        }
        val o = JSONObject().put("network", network).put("signal", signal.coerceIn(0, 4))
        tm?.networkOperatorName?.takeIf { it.isNotBlank() }?.let { o.put("carrier", it) }
        return o.toString()
    }

    private fun wifiLevel(ctx: Context, caps: NetworkCapabilities): Int {
        val rssi = (if (Build.VERSION.SDK_INT >= 29) caps.signalStrength.takeIf { it != NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED } else null)
            ?: runCatching { @Suppress("DEPRECATION") ctx.applicationContext.getSystemService(WifiManager::class.java).connectionInfo.rssi }.getOrNull()
            ?: return 3
        return when {
            rssi >= -55 -> 4
            rssi >= -66 -> 3
            rssi >= -77 -> 2
            rssi >= -88 -> 1
            else -> 0
        }
    }

    private fun cellularGeneration(ctx: Context, tm: TelephonyManager?): String {
        if (tm == null || !RemotePermissions.granted(ctx, Manifest.permission.READ_PHONE_STATE)) return "lte"
        val type = runCatching { tm.dataNetworkType }.getOrDefault(TelephonyManager.NETWORK_TYPE_UNKNOWN)
        return when (type) {
            TelephonyManager.NETWORK_TYPE_NR -> "5g"
            TelephonyManager.NETWORK_TYPE_LTE, TelephonyManager.NETWORK_TYPE_IWLAN -> "lte"
            TelephonyManager.NETWORK_TYPE_UNKNOWN -> "lte"
            else -> "3g"
        }
    }

    /** Sends to [deviceId] (or broadcasts when null, only if changed). */
    fun pushConnectivity(ctx: Context, deviceId: String?) {
        val json = runCatching { connectivityJson(ctx) }.getOrElse { return }
        if (deviceId != null) { lastConnectivity = json; OrbitRepository.send(deviceId, "connectivity", json, quiet = true); return }
        if (json == lastConnectivity) return
        lastConnectivity = json
        OrbitRepository.broadcast("connectivity", json)
    }

    // ---- ringer / dnd ----

    fun setRinger(ctx: Context, mode: String) {
        val am = ctx.getSystemService(AudioManager::class.java)
        val m = when (mode) {
            "silent" -> AudioManager.RINGER_MODE_SILENT
            "vibrate" -> AudioManager.RINGER_MODE_VIBRATE
            else -> AudioManager.RINGER_MODE_NORMAL
        }
        runCatching { am.ringerMode = m }.onSuccess { Log.i(TAG, "ringer -> $mode") }
            .onFailure { Log.w(TAG, "ringer change needs Do Not Disturb access: ${it.message}") }
    }

    fun setDnd(ctx: Context, enabled: Boolean) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (!nm.isNotificationPolicyAccessGranted) {
            Log.w(TAG, "dnd: notification policy access not granted")
            RemoteNotify.info(ctx, "Allow Do Not Disturb access", "Your computer tried to toggle Do Not Disturb. Grant Orbit Do Not Disturb access in Settings.")
            return
        }
        nm.setInterruptionFilter(if (enabled) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL)
        Log.i(TAG, "dnd -> $enabled")
    }

    fun dndJson(ctx: Context): String {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        return JSONObject().put("enabled", nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL).toString()
    }
}

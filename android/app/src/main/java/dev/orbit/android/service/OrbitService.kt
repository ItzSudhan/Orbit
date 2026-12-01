package dev.orbit.android.service

import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import dev.orbit.android.BuildConfig
import dev.orbit.android.data.ClipDirection
import dev.orbit.android.data.ClipEntry
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.data.OrbitSettings
import dev.orbit.android.data.TAG
import dev.orbit.android.feature.BleLinkManager
import dev.orbit.android.feature.ClipboardBridge
import dev.orbit.android.feature.NotificationMirrorService
import dev.orbit.android.feature.PhoneMediaBridge
import dev.orbit.android.feature.FileStore
import dev.orbit.android.feature.remote.RemoteHandlers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import uniffi.orbit_core.DeviceInfo
import uniffi.orbit_core.DeviceType
import uniffi.orbit_core.NodeConfig
import uniffi.orbit_core.OrbitNode
import uniffi.orbit_core.Platform
import uniffi.orbit_core.orbitCoreVersion
import java.io.File

/**
 * Foreground service owning the OrbitNode. Follows connectivity, reports battery and bridges
 * the clipboard. Started on app open and on boot.
 *
 * The WiFi multicast lock (needed to receive mDNS) costs battery, so it is held only while the
 * app UI is in the foreground, or for [DISCOVERY_WINDOW_MS] after service start / a network
 * change while no paired device is connected. Connected peers keep their TCP link without it.
 */
class OrbitService : LifecycleService() {
    private val repo = OrbitRepository
    private var node: OrbitNode? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var netCallback: ConnectivityManager.NetworkCallback? = null
    private var lastBattery: Pair<Int, Boolean>? = null
    private var ble: BleLinkManager? = null
    private var applied: OrbitSettings? = null
    private var netDebounce: Job? = null
    private var discoveryWindow: Job? = null
    /** True during the post-start / post-network-change discovery window. */
    private val discovering = MutableStateFlow(false)
    private val appForeground = MutableStateFlow(false)
    private val processObserver = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) { appForeground.value = true }
        override fun onStop(owner: LifecycleOwner) { appForeground.value = false }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (level < 0) return
            val pct = (level * 100 / scale.coerceAtLeast(1)).coerceIn(0, 100)
            val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            val now = pct to charging
            if (now != lastBattery) {
                lastBattery = now
                sendBattery()
            }
        }
    }

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        if (!repo.cfg.clipboardAutoSend) return@OnPrimaryClipChangedListener
        val text = ClipboardBridge.readIfNotRemote(this) ?: return@OnPrimaryClipChangedListener
        val targets = repo.connectedPaired()
        targets.forEach { d ->
            if (repo.call("Clipboard", quiet = true) { it.sendClipboard(d.id, text) } != null) {
                repo.touch(d.id)
                repo.addClip(ClipEntry(text, ClipDirection.SENT, d.name))
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        repo.init(this)
        Notifier.createChannels(this)
        goForeground()
        startNode()
    }

    private fun goForeground() {
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        try {
            ServiceCompat.startForeground(this, Notifier.SERVICE_ID, Notifier.serviceNotification(this), type)
        } catch (e: Exception) {
            Log.e(TAG, "startForeground failed", e)
        }
    }

    private fun startNode() {
        if (node != null) return
        val s = repo.cfg
        val dataDir = File(filesDir, "orbit").apply { mkdirs() }
        val downloadDir = File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: File(filesDir, "downloads"), "incoming").apply { mkdirs() }
        val config = NodeConfig(
            dataDir = dataDir.path,
            downloadDir = downloadDir.path,
            deviceName = s.deviceName,
            deviceType = if (resources.configuration.smallestScreenWidthDp >= 600) DeviceType.TABLET else DeviceType.PHONE,
            platform = Platform.ANDROID,
            appVersion = BuildConfig.VERSION_NAME,
            relayUrl = s.relayUrl.trim().ifEmpty { null },
            autoAcceptFiles = s.autoAcceptFiles,
            capabilities = CAPABILITIES + RemoteHandlers.capabilities,
            verboseLogs = BuildConfig.DEBUG,
        )
        try {
            Log.i(TAG, "starting OrbitNode, core ${orbitCoreVersion()}")
            val listener = OrbitListener(this) { d -> onDeviceConnected(d) }
            val n = OrbitNode(config, listener)
            repo.node = n
            node = n
            n.setFrameListener(OrbitFrames())
            n.start()
            applied = s
            repo.selfId.value = n.deviceId()
            repo.listenPort.value = n.listenPort()?.toInt()
            repo.localAddresses.value = n.localAddresses()
            repo.running.value = true
            n.devices().forEach { repo.upsertDevice(it) }
            n.transfers().forEach { repo.upsertTransfer(it) }
            Log.i(TAG, "OrbitNode started id=${n.deviceId()} port=${n.listenPort()} addrs=${n.localAddresses()}")
        } catch (e: Exception) {
            Log.e(TAG, "OrbitNode failed to start", e)
            repo.emit("Orbit failed to start: ${e.message}", true)
            repo.running.value = false
            return
        }
        observeMulticast()
        openDiscoveryWindow()
        registerNetwork()
        ContextCompat.registerReceiver(this, batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        getSystemService(ClipboardManager::class.java)?.addPrimaryClipChangedListener(clipListener)
        PhoneMediaBridge.attach(this)
        RemoteHandlers.start(this)
        FileStore.cleanCache(this)
        observeSettings()
        Notifier.updateService(this)
    }

    private fun observeSettings() {
        lifecycleScope.launch {
            repo.settings.flow.distinctUntilChanged().drop(1).collect { s -> applySettings(s) }
        }
    }

    private fun applySettings(s: OrbitSettings) {
        val prev = applied ?: return
        val n = node ?: return
        if (s.deviceName != prev.deviceName) repo.call("Rename") { it.renameSelf(s.deviceName) }
        if (s.relayUrl.trim() != prev.relayUrl.trim()) repo.call("Relay") { it.setRelayUrl(s.relayUrl.trim().ifEmpty { null }) }
        if (s.autoAcceptFiles != prev.autoAcceptFiles) n.setAutoAcceptFiles(s.autoAcceptFiles)
        if (s.bleEnabled != prev.bleEnabled) updateBle(s.bleEnabled)
        if (s.batteryReporting && !prev.batteryReporting) sendBattery()
        if (s.mirrorMedia != prev.mirrorMedia) PhoneMediaBridge.attach(this)
        applied = s
    }

    private fun updateBle(enabled: Boolean) {
        if (enabled && Build.VERSION.SDK_INT >= 29) {
            if (ble == null) ble = BleLinkManager(this).also { it.start() }
        } else {
            ble?.stop(); ble = null
            repo.bleStatus.value = if (Build.VERSION.SDK_INT < 29) "Needs Android 10+" else "Off"
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (node == null) startNode()
        if (applied?.bleEnabled == true && ble == null) updateBle(true)
        when (intent?.action) {
            ACTION_NETWORK_CHANGED -> { node?.networkChanged(); if (node != null) openDiscoveryWindow() }
            ACTION_BLE_RESTART -> { ble?.stop(); ble = null; updateBle(repo.cfg.bleEnabled) }
        }
        return START_STICKY
    }

    private fun onDeviceConnected(d: DeviceInfo) {
        Log.i(TAG, "connected to ${d.name} via ${d.activeTransport}")
        lifecycleScope.launch(Dispatchers.Default) {
            delay(300)
            sendBattery()
            NotificationMirrorService.instance?.resendAll()
            PhoneMediaBridge.sendState(d.id, force = true)
            repo.send(d.id, "command.request", quiet = true)
            repo.send(d.id, "media.request", quiet = true)
            repo.send(d.id, "system.info.request", quiet = true)
            repo.send(d.id, "system.volume.request", quiet = true)
            RemoteHandlers.onConnected(this@OrbitService, d.id)
        }
    }

    private fun sendBattery() {
        val b = lastBattery ?: return
        if (!repo.cfg.batteryReporting) return
        repo.call("Battery", quiet = true) { it.sendBattery(b.first.toUByte(), b.second) }
    }

    private fun observeMulticast() {
        ProcessLifecycleOwner.get().lifecycle.addObserver(processObserver)
        val anyConnected = repo.devices.map { m -> m.values.any { it.paired && it.connected } }
        lifecycleScope.launch {
            combine(appForeground, discovering, anyConnected) { fg, disc, conn -> fg || (disc && !conn) }
                .distinctUntilChanged()
                .collect { setMulticast(it) }
        }
    }

    /** Hold the multicast lock for a while so a fresh network / fresh start can find peers. */
    private fun openDiscoveryWindow() {
        discoveryWindow?.cancel()
        discovering.value = true
        discoveryWindow = lifecycleScope.launch {
            delay(DISCOVERY_WINDOW_MS)
            discovering.value = false
        }
    }

    private fun setMulticast(hold: Boolean) {
        if (hold) {
            val lock = multicastLock ?: applicationContext.getSystemService(WifiManager::class.java)
                ?.createMulticastLock("orbit-discovery")?.apply { setReferenceCounted(false) }
                ?.also { multicastLock = it } ?: return
            if (!lock.isHeld) runCatching { lock.acquire() }
        } else {
            multicastLock?.let { if (it.isHeld) runCatching { it.release() } }
        }
        Log.i(TAG, "multicast lock ${if (hold) "held" else "released"}")
    }

    private fun registerNetwork() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = changed()
            override fun onLost(network: Network) = changed()
            override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) = changed()
        }
        val req = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) // include Tailscale (VPN)
            .build()
        runCatching { cm.registerNetworkCallback(req, cb) }.onSuccess { netCallback = cb }
            .onFailure { Log.w(TAG, "network callback failed", it) }
    }

    private fun changed() {
        // Several callbacks fire per change; coalesce them.
        netDebounce?.cancel()
        netDebounce = lifecycleScope.launch(Dispatchers.Default) {
            delay(400)
            val n = node ?: return@launch
            Log.i(TAG, "network changed -> networkChanged()")
            openDiscoveryWindow()
            runCatching { n.networkChanged() }
            repo.localAddresses.value = runCatching { n.localAddresses() }.getOrDefault(emptyList())
        }
    }

    override fun onDestroy() {
        Log.i(TAG, "OrbitService destroyed")
        ble?.stop()
        PhoneMediaBridge.detach()
        RemoteHandlers.stop(this)
        runCatching { unregisterReceiver(batteryReceiver) }
        getSystemService(ClipboardManager::class.java)?.removePrimaryClipChangedListener(clipListener)
        netCallback?.let { runCatching { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(it) } }
        ProcessLifecycleOwner.get().lifecycle.removeObserver(processObserver)
        discoveryWindow?.cancel()
        multicastLock?.let { if (it.isHeld) it.release() }
        repo.node = null
        repo.running.value = false
        node?.let { runCatching { it.stop() }; it.close() }
        node = null
        super.onDestroy()
    }

    companion object {
        val CAPABILITIES = listOf("clipboard", "notifications", "battery", "ping", "findmyphone", "share", "files", "media", "input", "commands", "telephony", "power", "sysinfo")
        const val ACTION_NETWORK_CHANGED = "dev.orbit.android.NETWORK_CHANGED"
        const val ACTION_BLE_RESTART = "dev.orbit.android.BLE_RESTART"
        const val DISCOVERY_WINDOW_MS = 2 * 60_000L

        fun start(context: Context, action: String? = null) {
            val i = Intent(context, OrbitService::class.java).setAction(action)
            try {
                ContextCompat.startForegroundService(context, i)
            } catch (e: Exception) {
                Log.w(TAG, "cannot start service: ${e.message}")
            }
        }
    }
}

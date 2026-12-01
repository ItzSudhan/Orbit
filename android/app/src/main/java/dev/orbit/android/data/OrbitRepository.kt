package dev.orbit.android.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import uniffi.orbit_core.DeviceInfo
import uniffi.orbit_core.OrbitException
import uniffi.orbit_core.OrbitNode
import uniffi.orbit_core.PairRequest
import uniffi.orbit_core.TransferInfo
import uniffi.orbit_core.TransferState
import uniffi.orbit_core.Transport

const val TAG = "Orbit"

/** Transfer plus the UI-computed throughput. */
data class TransferUi(val info: TransferInfo, val bytesPerSec: Double = 0.0, val publicUri: String? = null)

/**
 * Process-wide state, fed by the core's NodeListener (background thread) and read by the UI as
 * StateFlows. The OrbitNode itself is owned by [dev.orbit.android.service.OrbitService].
 */
object OrbitRepository {
    lateinit var appContext: Context
        private set
    lateinit var settings: SettingsStore
        private set
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile var node: OrbitNode? = null
        internal set

    val running = MutableStateFlow(false)
    val selfId = MutableStateFlow<String?>(null)
    val localAddresses = MutableStateFlow<List<String>>(emptyList())
    val listenPort = MutableStateFlow<Int?>(null)
    val devices = MutableStateFlow<Map<String, DeviceInfo>>(emptyMap())
    val transfers = MutableStateFlow<Map<String, TransferUi>>(emptyMap())
    val pairRequest = MutableStateFlow<PairRequest?>(null)
    /** deviceId we are pairing with via QR (shows "Pairing…" until the result arrives). */
    val qrPairing = MutableStateFlow<String?>(null)
    val macMedia = MutableStateFlow<Map<String, MediaState>>(emptyMap())
    val commands = MutableStateFlow<Map<String, List<RemoteCommand>>>(emptyMap())
    /** Last time data flowed with a device (drives the beam pulses). */
    val activity = MutableStateFlow<Map<String, Long>>(emptyMap())
    val clipHistory = MutableStateFlow<List<ClipEntry>>(emptyList())
    val logs = MutableStateFlow<List<LogLine>>(emptyList())
    val ringing = MutableStateFlow(false)
    val bleStatus = MutableStateFlow("Off")
    val selectedDeviceId = MutableStateFlow<String?>(null)
    /** Presentation mode maps the hardware volume keys to previous / next slide. */
    val volumeKeysForSlides = MutableStateFlow(false)

    // ---- v1.1: Mac-side state ----
    val macVolume = MutableStateFlow<Map<String, VolumeState>>(emptyMap())
    val macInfo = MutableStateFlow<Map<String, SysInfo>>(emptyMap())
    /** Live screen of the Mac (channel 1), decoded on the frames thread. */
    val liveFrame = MutableStateFlow<LiveFrame?>(null)
    val streamState = MutableStateFlow(StreamState())
    /** fs.listing replies keyed by requestId. */
    val fsListings = MutableStateFlow<Map<String, FsListing>>(emptyMap())
    /** fs.thumbnail.result keyed by path → base64 JPEG. */
    val fsThumbs = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Pending delayed power action on the Mac (action, fire-at ms). */
    val pendingPower = MutableStateFlow<Pair<String, Long>?>(null)
    /** Recent battery levels per device (one sample per change), for the battery mini chart. */
    val batteryHistory = MutableStateFlow<Map<String, List<Int>>>(emptyMap())

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 32)
    val events = _events.asSharedFlow()

    val sortedDevices: StateFlow<List<DeviceInfo>> by lazy {
        devices.combine(running) { d, _ -> d.values.sortedWith(compareByDescending<DeviceInfo> { it.paired }.thenByDescending { it.connected }.thenBy { it.name.lowercase() }) }
            .stateIn(scope, SharingStarted.Eagerly, emptyList())
    }

    /** The device most actions target: the selected one, else the first connected paired one, else first paired. */
    val primaryDevice: StateFlow<DeviceInfo?> by lazy {
        combine(devices, selectedDeviceId) { d, sel ->
            pickPrimary(d, sel)
        }.stateIn(scope, SharingStarted.Eagerly, null)
    }

    lateinit var settingsState: StateFlow<OrbitSettings>
        private set

    /** Latest settings snapshot (cheap; safe from any thread). */
    val cfg: OrbitSettings get() = settingsState.value

    @Synchronized
    fun init(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        settings = SettingsStore(appContext)
        settingsState = settings.flow.stateIn(scope, SharingStarted.Eagerly, settings.current())
    }

    fun pickPrimary(d: Map<String, DeviceInfo>, sel: String?): DeviceInfo? {
        sel?.let { id -> d[id]?.takeIf { it.paired }?.let { return it } }
        val paired = d.values.filter { it.paired }
        return paired.firstOrNull { it.connected } ?: paired.minByOrNull { it.name.lowercase() }
    }

    fun primary(): DeviceInfo? = pickPrimary(devices.value, selectedDeviceId.value)

    fun connectedPaired(): List<DeviceInfo> = devices.value.values.filter { it.paired && it.connected }

    fun emit(message: String, error: Boolean = false) {
        _events.tryEmit(UiEvent(message, error))
    }

    fun log(level: String, message: String) {
        logs.update { (it + LogLine(level, message)).takeLast(300) }
    }

    fun touch(deviceId: String) {
        activity.update { it + (deviceId to System.currentTimeMillis()) }
    }

    fun addClip(entry: ClipEntry) {
        clipHistory.update { (listOf(entry) + it).take(50) }
    }

    /** Runs [block] against the node, reporting OrbitException as a UI error. Returns null on failure. */
    fun <T> call(what: String, quiet: Boolean = false, block: (OrbitNode) -> T): T? {
        val n = node
        if (n == null) {
            if (!quiet) emit("Orbit is not running", true)
            return null
        }
        return try {
            block(n)
        } catch (e: OrbitException) {
            val msg = when (e) {
                is OrbitException.NotConnected -> "Not connected"
                is OrbitException.NotPaired -> "Not paired"
                is OrbitException.NotStarted -> "Orbit is not running"
                else -> e.message ?: e.javaClass.simpleName
            }
            Log.w(TAG, "$what failed: ${e.javaClass.simpleName} ${e.message}")
            if (!quiet) emit("$what: $msg", true)
            null
        } catch (e: Exception) {
            Log.e(TAG, "$what crashed", e)
            if (!quiet) emit("$what: ${e.message}", true)
            null
        }
    }

    /** Send an app packet to a device and pulse its beam. */
    fun send(deviceId: String, type: String, body: String = "{}", quiet: Boolean = false): Boolean {
        val ok = call(type, quiet) { it.sendPacket(deviceId, type, body) } != null
        if (ok) touch(deviceId)
        return ok
    }

    fun sendToPrimary(type: String, body: String = "{}", quiet: Boolean = false): Boolean {
        val d = primary() ?: run { if (!quiet) emit("No paired device", true); return false }
        return send(d.id, type, body, quiet)
    }

    fun broadcast(type: String, body: String): Int {
        val n = call(type, quiet = true) { it.broadcastPacket(type, body) }?.toInt() ?: 0
        if (n > 0) connectedPaired().forEach { touch(it.id) }
        return n
    }

    // ---- listener-side state mutation (called on the orbit-events thread) ----

    internal fun upsertDevice(d: DeviceInfo) {
        devices.update { it + (d.id to d) }
        d.battery?.level?.toInt()?.let { lvl ->
            batteryHistory.update { m ->
                val prev = m[d.id].orEmpty()
                if (prev.lastOrNull() == lvl) m else m + (d.id to (prev + lvl).takeLast(24))
            }
        }
    }

    internal fun removeDevice(id: String) {
        devices.update { it - id }
    }

    internal fun upsertTransfer(t: TransferInfo, publicUri: String? = null) {
        transfers.update { map ->
            val prev = map[t.id]
            val now = System.currentTimeMillis()
            var speed = prev?.bytesPerSec ?: 0.0
            if (prev != null && t.state == TransferState.IN_PROGRESS) {
                val dt = (now - lastSample.getOrDefault(t.id, now)).coerceAtLeast(1)
                val db = t.bytesTransferred.toLong() - prev.info.bytesTransferred.toLong()
                if (db > 0) {
                    val inst = db * 1000.0 / dt
                    speed = if (speed == 0.0) inst else speed * 0.6 + inst * 0.4
                }
            }
            lastSample[t.id] = now
            val merged = TransferUi(t, if (t.state == TransferState.IN_PROGRESS) speed else prev?.bytesPerSec ?: 0.0, publicUri ?: prev?.publicUri)
            // Keep the newest 200.
            val m = LinkedHashMap(map)
            m[t.id] = merged
            if (m.size > 200) m.remove(m.keys.first())
            m
        }
        touch(t.deviceId)
    }

    internal fun setTransferUri(id: String, uri: String) {
        transfers.update { m -> m[id]?.let { m + (id to it.copy(publicUri = uri)) } ?: m }
    }

    private val lastSample = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun bestTransport(d: DeviceInfo): Transport? = d.activeTransport ?: d.transports.firstOrNull()

    /** Splits LAN into Wi-Fi vs Tailscale (100.64.0.0/10) using the reported addresses. */
    fun linkKind(d: DeviceInfo, t: Transport? = bestTransport(d)): LinkKind? = when (t) {
        null -> null
        Transport.RELAY -> LinkKind.RELAY
        Transport.BLUETOOTH -> LinkKind.BLUETOOTH
        Transport.LAN -> {
            val mine = localAddresses.value.map { it.substringBeforeLast(':') }.filterNot { isTailscale(it) }
            val sameLan = d.addresses.any { a ->
                val ip = a.substringBeforeLast(':')
                !isTailscale(ip) && mine.any { m -> m.substringBeforeLast('.') == ip.substringBeforeLast('.') }
            }
            if (!sameLan && d.addresses.any { isTailscale(it.substringBeforeLast(':')) } &&
                localAddresses.value.any { isTailscale(it.substringBeforeLast(':')) }) LinkKind.TAILSCALE else LinkKind.WIFI
        }
    }

    fun isTailscale(ip: String): Boolean {
        val p = ip.trim('[', ']').split('.')
        if (p.size != 4) return ip.startsWith("fd7a:115c:a1e0", ignoreCase = true)
        val a = p[0].toIntOrNull() ?: return false
        val b = p[1].toIntOrNull() ?: return false
        return a == 100 && b in 64..127
    }
}

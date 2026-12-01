package dev.orbit.desktop.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.orbit.desktop.features.BatteryFeature
import dev.orbit.desktop.features.ClipboardSync
import dev.orbit.desktop.features.CommandsFeature
import dev.orbit.desktop.features.FilesFeature
import dev.orbit.desktop.features.FindMy
import dev.orbit.desktop.features.InputFeature
import dev.orbit.desktop.features.MediaFeature
import dev.orbit.desktop.features.MessagesFeature
import dev.orbit.desktop.features.OsNotifier
import dev.orbit.desktop.features.PhoneFeature
import dev.orbit.desktop.features.ScreenShare
import dev.orbit.desktop.features.SystemFeature
import dev.orbit.desktop.platform.Os
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import uniffi.orbit_core.DeviceInfo
import uniffi.orbit_core.DeviceType
import uniffi.orbit_core.FrameListener
import uniffi.orbit_core.LogLevel
import uniffi.orbit_core.NodeConfig
import uniffi.orbit_core.NodeListener
import uniffi.orbit_core.OrbitNode
import uniffi.orbit_core.PairOutcome
import uniffi.orbit_core.PairRequest
import uniffi.orbit_core.PairResult
import uniffi.orbit_core.Platform
import uniffi.orbit_core.TransferDirection
import uniffi.orbit_core.TransferInfo
import uniffi.orbit_core.TransferState
import uniffi.orbit_core.orbitCoreVersion
import uniffi.orbit_core.orbitProtocolVersion
import java.io.File

/**
 * The single app state. Core callbacks arrive on `orbit-events` and are hopped to the Swing/Compose
 * main thread; all state below is only mutated there.
 */
class AppModel(val demo: Boolean = System.getenv("ORBIT_DEMO") == "1") {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val settings = Settings(if (demo) null else File(Os.dataDir, "settings.json"))
    var node: OrbitNode? = null
        private set

    // Core state
    val devices = mutableStateMapOf<String, DeviceInfo>()
    val transfers = mutableStateMapOf<String, TransferItem>()
    var selfId by mutableStateOf("")
    var listenPort by mutableStateOf<Int?>(null)
    var localAddresses by mutableStateOf(listOf<String>())
    var nodeRunning by mutableStateOf(false)
    var nodeError by mutableStateOf<String?>(null)
    var coreVersion by mutableStateOf("")

    // UI state
    var section by mutableStateOf(Section.Home)
    var selectedDeviceId by mutableStateOf<String?>(null)
    var pairRequest by mutableStateOf<PairRequest?>(null)
    val pairingInFlight = mutableStateListOf<String>()
    var showQR by mutableStateOf(false)
    var qrUri by mutableStateOf<String?>(null)
    var qrError by mutableStateOf<String?>(null)
    val toasts = mutableStateListOf<Toast>()
    val notifications = mutableStateListOf<PhoneNotification>()
    var unreadNotifications by mutableStateOf(0)
    var call by mutableStateOf<CallInfo?>(null)
    var windowVisible by mutableStateOf(true)
    val activity = mutableStateMapOf<String, Long>()
    val clipboardHistory = mutableStateListOf<ClipEntry>()
    /** Battery samples per device (0-100), newest last, for the mini bar chart. */
    val batteryHistory = mutableStateMapOf<String, List<Int>>()
    var search by mutableStateOf("")

    // Features
    val notifier = OsNotifier(this)
    val clipboard = ClipboardSync(this)
    val battery = BatteryFeature(this)
    val media = MediaFeature(this)
    val input = InputFeature(this)
    val commands = CommandsFeature(this)
    val findMy = FindMy(this)
    val screen = ScreenShare(this)
    val phone = PhoneFeature(this)
    val files = FilesFeature(this)
    val messages = MessagesFeature(this)
    val system = SystemFeature(this)
    val updater = dev.orbit.desktop.features.Updater(this)

    private var started = false
    private val connectedIds = mutableSetOf<String>()

    companion object {
        const val APP_VERSION = dev.orbit.desktop.BuildConfig.VERSION
        /** What this PC handles (PROTOCOL.md §6 + §6b). */
        val capabilities = listOf(
            "clipboard", "notifications", "battery", "ping", "findmyphone", "share", "files", "media",
            "input", "commands", "telephony", "fs", "screen", "volume", "power", "sysinfo",
        )
    }

    // MARK: Lifecycle

    fun launch() {
        if (started) return
        started = true
        updater.start()
        if (demo) {
            Demo.populate(this)
            return
        }
        Log.setup(Os.dataDir)
        coreVersion = runCatching { orbitCoreVersion() }.getOrDefault("?")
        Log.info("Orbit desktop $APP_VERSION on ${System.getProperty("os.name")} ${System.getProperty("os.version")}; core $coreVersion, protocol v${runCatching { orbitProtocolVersion() }.getOrNull()}; data ${Os.dataDir}")
        battery.readNow()
        startNode()
    }

    private val listener = object : NodeListener {
        override fun onDeviceAdded(device: DeviceInfo) = main { upsert(device) }
        override fun onDeviceChanged(device: DeviceInfo) = main { upsert(device) }
        override fun onDeviceRemoved(deviceId: String) = main {
            devices.remove(deviceId)
            connectedIds.remove(deviceId)
            if (selectedDeviceId == deviceId) selectedDeviceId = sortedDevices.firstOrNull()?.id
        }
        override fun onPairRequest(request: PairRequest) = main { handlePairRequest(request) }
        override fun onPairResult(result: PairResult) = main { handlePairResult(result) }
        override fun onPacket(deviceId: String, packetType: String, bodyJson: String) {
            val body = J.parse(bodyJson)
            main { handlePacket(deviceId, packetType, body) }
        }
        override fun onTransfer(transfer: TransferInfo) = main { upsertTransfer(transfer) }
        override fun onPairingQrChanged(uri: String?) = main { qrUri = uri }
        override fun onLog(level: LogLevel, message: String) {
            when (level) {
                LogLevel.ERROR -> Log.error("core: $message")
                LogLevel.WARN -> Log.warn("core: $message")
                LogLevel.INFO -> Log.info("core: $message")
                LogLevel.DEBUG -> Log.debug("core: $message")
            }
        }
    }

    private val frameListener = object : FrameListener {
        override fun onFrame(deviceId: String, channel: UByte, data: ByteArray) {
            if (channel.toInt() == 1) phone.onFrame(deviceId, data)
        }
    }

    private fun main(f: () -> Unit) {
        scope.launch { f() }
    }

    fun startNode() {
        val s = settings.data
        File(s.downloadDir).mkdirs()
        Os.dataDir.mkdirs()
        val relay = s.relayUrl.trim()
        val config = NodeConfig(
            dataDir = Os.dataDir.path,
            downloadDir = s.downloadDir,
            deviceName = s.deviceName,
            deviceType = if (battery.hasBattery) DeviceType.LAPTOP else DeviceType.DESKTOP,
            platform = Platform.WINDOWS,
            appVersion = APP_VERSION,
            relayUrl = relay.ifEmpty { null },
            capabilities = capabilities,
            listenPort = System.getenv("ORBIT_PORT")?.toIntOrNull()?.toUShort(),
            enableDiscovery = true,
            autoAcceptFiles = s.autoAcceptFiles,
            verboseLogs = System.getenv("ORBIT_VERBOSE") == "1",
        )
        try {
            val n = OrbitNode(config, listener)
            n.setFrameListener(frameListener)
            n.start()
            node = n
            nodeRunning = true
            nodeError = null
            selfId = n.deviceId()
            listenPort = n.listenPort()?.toInt()
            localAddresses = n.localAddresses()
            for (d in n.devices()) upsert(d)
            for (t in n.transfers()) upsertTransfer(t)
            if (selectedDeviceId == null) selectedDeviceId = sortedDevices.firstOrNull()?.id
            Log.info("node started: id $selfId port $listenPort addrs $localAddresses")
        } catch (e: Throwable) {
            nodeRunning = false
            nodeError = describe(e)
            Log.error("node start failed: $nodeError")
        }
    }

    fun restartNode() {
        node?.let { it.stop(); it.close() }
        node = null
        connectedIds.clear()
        devices.clear()
        startNode()
    }

    fun shutdown() {
        screen.stopStream(notify = true)
        findMy.stop()
        media.stop()
        clipboard.stop()
        if (showQR) node?.stopPairingQr()
        node?.stop()
        system.stopHelper()
    }

    // MARK: Derived

    val sortedDevices: List<DeviceInfo>
        get() = devices.values.sortedWith(compareBy<DeviceInfo>({ !it.paired }, { !it.connected }, { it.name.lowercase() }))
    val pairedDevices get() = sortedDevices.filter { it.paired }
    val connectedPaired get() = sortedDevices.filter { it.paired && it.connected }
    val nearbyUnpaired get() = sortedDevices.filter { !it.paired }
    val selectedDevice get() = selectedDeviceId?.let { devices[it] }

    /** Target for quick actions: selected device if usable, else first connected paired, else first paired. */
    val primaryDevice: DeviceInfo?
        get() {
            val d = selectedDevice
            if (d != null && d.paired && d.connected) return d
            return connectedPaired.firstOrNull() ?: pairedDevices.firstOrNull()
        }
    val activeTransfers get() = transfers.values.filter { it.isActive }.sortedBy { it.info.name }
    val sortedTransfers: List<TransferItem>
        get() = transfers.values.sortedWith(compareBy<TransferItem>({ !it.isActive }, { -(it.finishedAt ?: Long.MAX_VALUE) }))
    val hasTailscale get() = localAddresses.any { Net.isTailscale(it) }

    // MARK: Events

    private fun upsert(d: DeviceInfo) {
        val old = devices[d.id]
        devices[d.id] = d
        if (selectedDeviceId == null || devices[selectedDeviceId!!] == null || (selectedDevice?.paired != true && d.paired)) selectedDeviceId = d.id
        d.battery?.let { b ->
            val hist = batteryHistory[d.id] ?: emptyList()
            if (hist.lastOrNull() != b.level.toInt() || hist.size < 2) batteryHistory[d.id] = (hist + b.level.toInt()).takeLast(28)
        }
        val nowConnected = d.paired && d.connected
        if (nowConnected && d.id !in connectedIds) {
            connectedIds += d.id
            Log.info("device connected: ${d.name} (${d.id}) via ${d.activeTransport}")
            onConnected(d)
        } else if (!nowConnected && d.id in connectedIds) {
            connectedIds -= d.id
            messages.reset()
            if (screen.streamingTo == d.id) screen.stopStream(notify = false)
            Log.info("device disconnected: ${d.name}")
            onConnectionCountChanged()
        }
        if (old != null && !old.identityMismatch && d.identityMismatch) {
            toast("shield", "Identity mismatch", "${d.name} presented a different key. Link closed.", Tint.Danger)
        }
        if (d.paired && d.connected) node?.let { localAddresses = it.localAddresses() }
    }

    private fun onConnected(d: DeviceInfo) {
        pulse(d.id)
        commands.sendList(d.id)
        battery.sendNow()
        send(d.id, "media.request")
        media.pushPcState(d.id)
        send(d.id, "system.volume.request")
        send(d.id, "system.info.request")
        onConnectionCountChanged()
    }

    /** Start/stop background loops so nothing polls while no phone is connected. */
    private fun onConnectionCountChanged() {
        val any = connectedIds.isNotEmpty()
        clipboard.setActive(any)
        battery.setActive(any)
        media.setActive(any)
    }

    private fun handlePairRequest(r: PairRequest) {
        Log.info("pair request ${if (r.incoming) "from" else "to"} ${r.device.name} sas ${r.sas}")
        if (r.incoming && System.getenv("ORBIT_AUTO_ACCEPT_PAIR") == "1") {
            runCatching { node?.acceptPairing(r.device.id) }
            return
        }
        pairRequest = r
        if (r.incoming) {
            notifier.post("Pair with ${r.device.name}?", "Confirm the code ${Fmt.sas(r.sas)} matches on both devices.", Section.Devices)
            requestFront()
        }
    }

    private fun handlePairResult(r: PairResult) {
        Log.info("pair result ${r.deviceName}: ${r.outcome} ${r.message ?: ""}")
        pairingInFlight.remove(r.deviceId)
        if (pairRequest?.device?.id == r.deviceId) pairRequest = null
        when (r.outcome) {
            PairOutcome.PAIRED -> {
                toast("link", "Paired with ${r.deviceName}", "Orbit is now linked.", Tint.Success)
                selectedDeviceId = r.deviceId
                if (showQR) closeQR()
            }
            PairOutcome.REJECTED -> toast("close", "Pairing rejected", r.deviceName, Tint.Warning)
            PairOutcome.UNPAIRED -> toast("unlink", "Unpaired", r.deviceName, Tint.Warning)
            PairOutcome.FAILED -> toast("warning", "Pairing failed", r.message ?: r.deviceName, Tint.Danger)
        }
    }

    private fun handlePacket(deviceId: String, type: String, body: JsonObject) {
        Log.debug("packet $type from ${deviceName(deviceId)}")
        pulse(deviceId)
        val name = deviceName(deviceId)
        val s = settings.data
        when (type) {
            "ping" -> {
                val msg = body.str("message")
                toast("ping", "Ping from $name", msg)
                notifier.post("Ping from $name", msg ?: "👋", null)
            }
            "battery" -> Unit
            "clipboard" -> body.str("text")?.let { clipboard.applyRemote(it, deviceId, announce = true) }
            "notification" -> handlePhoneNotification(deviceId, body)
            "notification.remove" -> body.str("id")?.let { id -> notifications.removeAll { it.deviceId == deviceId && it.id == id } }
            "findmyphone" -> findMy.ring(name)
            "findmyphone.stop" -> findMy.stop()
            "share.url" -> body.str("url")?.let { url ->
                if (s.openSharedUrls) Os.openUrl(url)
                toast("link", "$name shared a link", url)
                notifier.post("Link from $name", url, null)
            }
            "share.text" -> body.str("text")?.let { t ->
                clipboard.applyRemote(t, deviceId, announce = false, force = true)
                toast("text", "Text from $name", "Copied to clipboard")
                notifier.post("Text from $name (copied)", t, null)
            }
            "media.state" -> media.updatePhoneState(deviceId, body)
            "media.request" -> media.pushPcState(deviceId, force = true)
            "media.action" -> media.handleAction(body)
            "command.request" -> commands.sendList(deviceId)
            "command.run" -> body.str("id")?.let { commands.run(it, name) }
            "telephony" -> handleTelephony(deviceId, body)
            "fs.roots", "fs.list", "fs.thumbnail", "fs.get" -> files.serve(deviceId, type, body)
            "fs.listing" -> files.handleListing(body)
            "fs.thumbnail.result" -> files.handleThumbnail(body)
            "screen.capture" -> if (s.allowScreenSharing) screen.capture(deviceId)
                else send(deviceId, "screen.stream.state", "active" to false, "error" to "Screen sharing is turned off on this PC")
            "screen.stream.start" -> if (s.allowScreenSharing) screen.startStream(deviceId, body)
                else send(deviceId, "screen.stream.state", "active" to false, "error" to "Screen sharing is turned off on this PC")
            "screen.stream.stop" -> if (screen.streamingTo == deviceId) screen.stopStream(notify = true) else if (phone.frameDevice == deviceId) phone.streaming = false
            "screen.stream.state" -> phone.streamState(deviceId, body)
            "sms.conversations", "sms.messages", "sms.received", "sms.sent", "contacts" -> messages.handle(deviceId, type, body)
            "system.volume" -> system.handleVolume(deviceId, body)
            "system.volume.request" -> system.answerVolume(deviceId)
            "system.volume.state" -> phone.update(deviceId) { st ->
                st.copy(volume = body.num("level")?.toInt() ?: st.volume, muted = body.bool("muted") ?: st.muted)
            }
            "connectivity" -> phone.update(deviceId) { it.copy(network = body.str("network"), signal = body.num("signal")?.toInt(), carrier = body.str("carrier")) }
            "dnd" -> phone.update(deviceId) { it.copy(dnd = body.bool("enabled")) }
            "phone.ringer" -> phone.update(deviceId) { it.copy(ringer = body.str("mode")) }
            "system.power" -> system.handlePower(deviceId, body)
            "system.power.cancel" -> system.cancelCountdown(fromPhone = true)
            "system.power.result" -> {
                val ok = body.bool("ok") ?: false
                toast(if (ok) "power" else "warning", "$name: ${body.str("action") ?: "power"} ${if (ok) "done" else "failed"}", body.str("error"), if (ok) Tint.Success else Tint.Warning)
            }
            "system.info.request" -> system.answerInfo(deviceId)
            "system.info" -> phone.handleSystemInfo(deviceId, body)
            else -> if (type.startsWith("input.")) input.handle(type, body) else Log.debug("ignored packet $type")
        }
    }

    private fun handlePhoneNotification(deviceId: String, b: JsonObject) {
        val id = b.str("id") ?: return
        val n = PhoneNotification(
            deviceId = deviceId, id = id,
            appId = b.str("appId") ?: "", appName = b.str("appName") ?: "App",
            title = b.str("title") ?: "", text = b.str("text") ?: "",
            time = b.num("time")?.toLong() ?: System.currentTimeMillis(),
            iconPng = b.str("icon")?.let { runCatching { java.util.Base64.getDecoder().decode(it) }.getOrNull() },
            dismissable = b.bool("dismissable") ?: true,
            replyable = b.bool("replyable") ?: false,
            actions = b.strs("actions"),
        )
        val isNew = notifications.none { it.key == n.key }
        notifications.removeAll { it.key == n.key }
        notifications.add(0, n)
        if (notifications.size > 200) notifications.removeRange(200, notifications.size)
        if (isNew && !(windowVisible && section == Section.Notifications)) unreadNotifications++
        if (settings.data.notificationMirroring && isNew) {
            val t = listOf(n.appName, n.title).filter { it.isNotBlank() }.distinct().joinToString(" · ")
            notifier.post(t, n.text, Section.Notifications)
        }
    }

    private fun handleTelephony(deviceId: String, b: JsonObject) {
        val event = b.str("event") ?: "ringing"
        val number = b.str("number") ?: ""
        val contact = b.str("contact")
        val who = contact ?: number.ifEmpty { "Unknown" }
        system.callStateChanged(event)
        when (event) {
            "ringing" -> {
                call = CallInfo(deviceId, event, number, contact)
                notifier.post("Incoming call", who, Section.Home)
            }
            "missed" -> {
                call = null
                notifier.post("Missed call", who, null)
                toast("call", "Missed call", who, Tint.Warning)
            }
            "talking" -> call = CallInfo(deviceId, event, number, contact)
            else -> call = null
        }
    }

    private fun upsertTransfer(t: TransferInfo) {
        val now = System.currentTimeMillis()
        val existing = transfers[t.id]
        var item = existing ?: TransferItem(info = t, lastBytes = t.bytesTransferred, lastTime = now)
        val dt = (now - item.lastTime) / 1000.0
        if (dt > 0.05 && t.bytesTransferred >= item.lastBytes) {
            val inst = (t.bytesTransferred - item.lastBytes).toDouble() / dt
            item = item.copy(speed = if (item.speed == 0.0) inst else item.speed * 0.6 + inst * 0.4, lastBytes = t.bytesTransferred, lastTime = now)
        }
        val wasActive = item.isActive
        val prevState = if (existing == null) null else item.info.state
        item = item.copy(info = t)
        if (!item.isActive && (wasActive || item.finishedAt == null)) item = item.copy(finishedAt = item.finishedAt ?: now, speed = 0.0)
        transfers[t.id] = item
        pulse(t.deviceId)
        if (prevState == t.state) return
        Log.info("transfer ${t.direction} ${t.name} ${t.state} ${t.bytesTransferred}/${t.size} ${t.path ?: ""} ${t.error ?: ""}")
        val name = deviceName(t.deviceId)
        when {
            t.direction == TransferDirection.INCOMING && t.state == TransferState.PENDING -> {
                toast("download", "$name wants to send ${t.name}", "Accept it in Transfers")
                notifier.post("$name wants to send a file", "${t.name} · ${Fmt.bytes(t.size)}", Section.Transfers)
            }
            t.direction == TransferDirection.INCOMING && t.state == TransferState.COMPLETED && (t.purpose == "screenshot" || t.purpose == "photo") -> phone.received(t)
            t.direction == TransferDirection.INCOMING && t.state == TransferState.COMPLETED && t.purpose == "fs" -> {
                files.received(t)
                toast("check", "Downloaded ${t.name}", "from $name", Tint.Success)
            }
            t.direction == TransferDirection.INCOMING && t.state == TransferState.COMPLETED && t.targetDir != null -> {
                val placed = files.placeUpload(t)
                toast("check", "Received ${t.name}", placed?.let { "Saved to ${File(it).parent}" } ?: "from $name", Tint.Success)
            }
            t.direction == TransferDirection.OUTGOING && t.state == TransferState.COMPLETED && t.targetDir != null -> {
                files.uploadFinished(t)
                toast("check", "Uploaded ${t.name}", null, Tint.Success)
            }
            t.direction == TransferDirection.OUTGOING && t.state == TransferState.COMPLETED && t.purpose != null -> Unit
            t.direction == TransferDirection.INCOMING && t.state == TransferState.COMPLETED -> {
                toast("check", "Received ${t.name}", "from $name", Tint.Success)
                notifier.post("Received ${t.name}", "from $name · ${Fmt.bytes(t.size)}", Section.Transfers)
            }
            t.direction == TransferDirection.OUTGOING && t.state == TransferState.COMPLETED -> toast("send", "Sent ${t.name}", "to $name", Tint.Success)
            t.state == TransferState.FAILED -> toast("warning", "Transfer failed", "${t.name}: ${t.error ?: "error"}", Tint.Danger)
            t.state == TransferState.REJECTED -> toast("block", "Transfer declined", t.name, Tint.Warning)
        }
    }

    // MARK: Actions

    /** Set by Main: brings the window to the front (re-creating it if it was closed to the tray). */
    var requestFront: () -> Unit = {}

    /** Set by Main: shut down and exit (used by the updater after launching the installer). */
    var requestExit: () -> Unit = {}

    fun pulse(deviceId: String) { activity[deviceId] = System.currentTimeMillis() }

    fun deviceName(id: String) = devices[id]?.name ?: id.take(8)

    fun send(deviceId: String, type: String, vararg body: Pair<String, Any?>): Boolean = send(deviceId, type, J.obj(*body))

    fun send(deviceId: String, type: String, body: JsonObject): Boolean {
        if (demo) { pulse(deviceId); return true }
        val n = node ?: return false
        return try {
            n.sendPacket(deviceId, type, body.toString())
            pulse(deviceId)
            true
        } catch (e: Throwable) {
            Log.warn("send $type failed: ${describe(e)}")
            false
        }
    }

    fun broadcast(type: String, body: JsonObject) {
        runCatching { node?.broadcastPacket(type, body.toString()) }
        connectedPaired.forEach { pulse(it.id) }
    }

    fun run(what: String, deviceId: String? = null, f: (OrbitNode) -> Unit) {
        if (demo) { deviceId?.let { pulse(it) }; return }
        val n = node ?: run { toast("offline", "Orbit is offline", nodeError, Tint.Danger); return }
        try {
            f(n)
            deviceId?.let { pulse(it) }
        } catch (e: Throwable) {
            val msg = describe(e)
            Log.warn("$what failed: $msg")
            toast("warning", "$what failed", msg, Tint.Danger)
        }
    }

    fun ping(id: String) {
        run("Ping", id) { it.sendPing(id, "Ping from ${settings.data.deviceName}") }
        toast("ping", "Pinged ${deviceName(id)}")
    }

    fun findPhone(id: String) {
        run("Find my phone", id) { it.findMyPhone(id) }
        toast("ring", "Ringing ${deviceName(id)}", "Tap stop on the phone to silence it")
    }

    fun stopFindPhone(id: String) { send(id, "findmyphone.stop") }

    fun sendClipboard(id: String) {
        val text = clipboard.read()
        if (text.isNullOrEmpty()) { toast("clipboard", "Clipboard is empty", null, Tint.Warning); return }
        run("Send clipboard", id) { it.sendClipboard(id, text) }
        clipboard.noteSent(text, id)
        toast("clipboard", "Clipboard sent", text.take(80))
    }

    fun sendFiles(paths: List<File>, id: String) {
        val files = paths.filter { it.isFile }.map { it.absolutePath }
        if (files.isEmpty()) { toast("folder", "Folders can't be sent", "Pick files instead", Tint.Warning); return }
        run("Send files", id) { it.sendFiles(id, files) }
        Log.info("sending ${files.size} file(s) to ${deviceName(id)}")
    }

    fun pickAndSendFiles(id: String) {
        val picked = dev.orbit.desktop.platform.FilePicker.pickFiles("Send to ${deviceName(id)}")
        if (picked.isNotEmpty()) sendFiles(picked, id)
    }

    fun shareUrl(id: String, s: String) = run("Share link", id) { it.shareUrl(id, s) }
    fun shareText(id: String, s: String) = run("Share text", id) { it.shareText(id, s) }

    fun lockPhone(id: String) {
        send(id, "system.power", "action" to "lock")
        toast("lock", "Locking ${deviceName(id)}")
    }

    fun requestPairing(id: String) {
        pairingInFlight += id
        run("Pairing") { it.requestPairing(id) }
    }

    fun acceptPairing() {
        val r = pairRequest ?: return
        run("Accept pairing") { it.acceptPairing(r.device.id) }
        pairRequest = null
    }

    fun rejectPairing() {
        val r = pairRequest ?: return
        if (r.incoming) run("Reject pairing") { it.rejectPairing(r.device.id) }
        pairRequest = null
    }

    fun unpair(id: String) = run("Unpair") { it.unpair(id) }

    fun connect(address: String) {
        val a = address.trim()
        if (a.isEmpty()) return
        val full = if (a.contains(":")) a else "$a:47820"
        run("Connect") { it.connectAddress(full) }
        toast("network", "Dialing $full…")
    }

    fun openQR() {
        if (demo) { showQR = true; return }
        val n = node
        if (n == null) { qrError = nodeError ?: "Orbit is offline"; showQR = true; return }
        try {
            qrUri = n.pairingQrUri()
            qrError = null
        } catch (e: Throwable) {
            qrError = describe(e)
        }
        showQR = true
    }

    fun rotateQR() {
        try { qrUri = node?.rotatePairingQr() ?: qrUri } catch (e: Throwable) { qrError = describe(e) }
    }

    fun closeQR() {
        showQR = false
        if (!demo) { node?.stopPairingQr(); qrUri = null }
    }

    fun cancelTransfer(id: String) = run("Cancel") { it.cancelTransfer(id) }
    fun acceptTransfer(id: String) = run("Accept file") { it.acceptTransfer(id) }
    fun rejectTransfer(id: String) = run("Decline file") { it.rejectTransfer(id) }
    fun clearFinishedTransfers() {
        transfers.keys.filter { transfers[it]?.isActive == false }.forEach { transfers.remove(it) }
    }

    fun dismissNotification(n: PhoneNotification) {
        if (n.dismissable) send(n.deviceId, "notification.dismiss", "id" to n.id)
        notifications.removeAll { it.key == n.key }
    }

    fun clearNotifications() {
        notifications.toList().forEach { if (it.dismissable) send(it.deviceId, "notification.dismiss", "id" to it.id) }
        notifications.clear()
    }

    fun reply(n: PhoneNotification, text: String) {
        if (text.isBlank()) return
        send(n.deviceId, "notification.reply", "id" to n.id, "text" to text)
        toast("reply", "Replied to ${n.title.ifEmpty { n.appName }}", text, Tint.Success)
    }

    fun notificationAction(n: PhoneNotification, a: String) { send(n.deviceId, "notification.action", "id" to n.id, "action" to a) }

    fun navigate(s: Section) {
        section = s
        if (s == Section.Notifications) unreadNotifications = 0
    }

    // MARK: Settings side effects

    fun applyDeviceName() {
        val name = settings.data.deviceName.trim()
        if (name.isEmpty()) return
        run("Rename") { it.renameSelf(name) }
    }

    fun applyRelay() {
        val r = settings.data.relayUrl.trim()
        run("Set relay") { it.setRelayUrl(r.ifEmpty { null }) }
    }

    fun applyAutoAccept() { node?.setAutoAcceptFiles(settings.data.autoAcceptFiles) }

    fun toast(icon: String, title: String, subtitle: String? = null, tint: Tint = Tint.Accent) {
        val t = Toast(icon, title, subtitle, tint)
        toasts.add(t)
        if (toasts.size > 4) toasts.removeRange(0, toasts.size - 4)
        scope.launch {
            delay(4500)
            toasts.removeAll { it.id == t.id }
        }
    }
}

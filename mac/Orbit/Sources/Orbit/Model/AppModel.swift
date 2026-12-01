import AppKit
import Foundation
import Observation
import OrbitCore

enum AppSection: String, CaseIterable, Identifiable, Hashable {
    case orbit, discover, messages, files, phone, notifications, media, transfers, settings, commands, device
    var id: String { rawValue }
    /// Sidebar items (Commands and the device detail are reached from Home, ⌘K and the Device menu).
    static let sidebar: [AppSection] = [.orbit, .discover, .messages, .files, .phone, .notifications, .media, .transfers, .settings]
    var title: String {
        switch self {
        case .orbit: "Home"
        case .discover: "Discover"
        case .messages: "Messages"
        case .files: "Files"
        case .phone: "Phone screen"
        case .transfers: "Transfers"
        case .notifications: "Notifications"
        case .media: "Media"
        case .commands: "Commands"
        case .settings: "Settings"
        case .device: "Device"
        }
    }
    /// Short sidebar label.
    var shortTitle: String {
        switch self {
        case .phone: "Screen"
        case .notifications: "Alerts"
        default: title
        }
    }
    var icon: String {
        switch self {
        case .orbit: "square.grid.2x2"
        case .discover: "dot.radiowaves.left.and.right"
        case .messages: "message"
        case .files: "folder"
        case .phone: "iphone.gen3"
        case .transfers: "arrow.up.arrow.down"
        case .notifications: "bell"
        case .media: "play.circle"
        case .commands: "command"
        case .settings: "gearshape"
        case .device: "iphone.gen3"
        }
    }
}

struct TransferItem: Identifiable, Equatable {
    var info: TransferInfo
    var speed: Double = 0            // bytes/s (EMA)
    var lastBytes: UInt64 = 0
    var lastTime: Date = .now
    var finishedAt: Date?
    var id: String { info.id }
    var progress: Double { info.size == 0 ? (info.state == .completed ? 1 : 0) : Double(info.bytesTransferred) / Double(info.size) }
    var isActive: Bool { info.state == .pending || info.state == .inProgress }
}

struct PhoneNotification: Identifiable, Equatable {
    var deviceId: String
    var id: String
    var appId: String
    var appName: String
    var title: String
    var text: String
    var time: Date
    var iconPNG: Data?
    var dismissable: Bool
    var replyable: Bool
    var actions: [String]
    var key: String { "\(deviceId):\(id)" }
}

struct BatterySample: Equatable {
    var level: Int
    var charging: Bool
    var at: Date
}

struct Toast: Identifiable, Equatable {
    let id = UUID()
    var icon: String
    var title: String
    var subtitle: String?
    var tint: ToastTint = .accent
}

enum ToastTint { case accent, success, warning, danger }

struct CallInfo: Equatable {
    var deviceId: String
    var event: String
    var number: String
    var contact: String?
    var at: Date = .now
}

@MainActor @Observable
final class AppModel {
    static let shared = AppModel()

    let settings = AppSettings()
    @ObservationIgnored private(set) var node: OrbitNode?
    @ObservationIgnored private var bridge: OrbitBridge!

    // Core state
    var devices: [String: DeviceInfo] = [:]
    var transfers: [String: TransferItem] = [:]
    var selfId: String = ""
    var listenPort: UInt16?
    var localAddresses: [String] = []
    var nodeRunning = false
    var nodeError: String?
    var lastCoreWarning: String?

    // UI state
    var section: AppSection = .orbit
    var selectedDeviceId: String?
    var pairRequest: PairRequest?
    var pairingInFlight: Set<String> = []
    var showQR = false
    var qrUri: String?
    var qrError: String?
    var toasts: [Toast] = []
    var notifications: [PhoneNotification] = []
    var call: CallInfo?
    var windowVisible = true {
        didSet {
            guard windowVisible != oldValue else { return }
            if windowVisible { clipboard.refreshPreview() } else if phone.streaming { phone.stopStream(nil) }
        }
    }
    /// Pasteboard text shown on the Clipboard tile (refreshed on change / when the window shows).
    var clipboardPreview = ""
    var showOnboarding = false
    /// Last time data flowed to/from a device.
    var activity: [String: Date] = [:]
    /// Recent battery samples per device (oldest first) for the battery tile's mini chart.
    var batteryHistory: [String: [BatterySample]] = [:]

    // Feature controllers
    @ObservationIgnored lazy var clipboard = ClipboardController(model: self)
    @ObservationIgnored lazy var notifier = NotificationController(model: self)
    let media: MediaController
    let input: InputController
    let commands: CommandsController
    let battery: BatteryController
    let bluetooth: BluetoothController
    let findMy: FindMyController
    let screen: ScreenShareController
    let phone: PhoneController
    let files: FilesController
    let messages: MessagesController
    let system: SystemController
    let updater = UpdateController()
    @ObservationIgnored private var frameBridge: FrameBridge!
    var showActions = false
    @ObservationIgnored lazy var network = NetworkMonitor(model: self)
    @ObservationIgnored lazy var debug = DebugHooks(model: self)

    @ObservationIgnored private var started = false
    @ObservationIgnored private var connectedIds: Set<String> = []

    private init() {
        media = MediaController()
        input = InputController()
        commands = CommandsController()
        battery = BatteryController()
        bluetooth = BluetoothController()
        findMy = FindMyController()
        screen = ScreenShareController()
        phone = PhoneController()
        files = FilesController()
        messages = MessagesController()
        system = SystemController()
        bridge = OrbitBridge { [weak self] e in self?.handle(e) }
        frameBridge = FrameBridge { [weak self] id, img, size in self?.phone.gotFrame(deviceId: id, image: img, size: size) }
    }

    // MARK: Lifecycle

    func launch() {
        guard !started else { return }
        started = true
        let dataDir = AppSettings.dataDir
        try? FileManager.default.createDirectory(at: dataDir, withIntermediateDirectories: true)
        Log.setup(dir: dataDir)
        Log.info("Orbit \(Self.appVersion) launching; core \(orbitCoreVersion()), protocol v\(orbitProtocolVersion()); data \(dataDir.path)")
        media.model = self
        input.model = self
        commands.model = self
        battery.model = self
        bluetooth.model = self
        findMy.model = self
        screen.model = self
        phone.model = self
        files.model = self
        messages.model = self
        system.model = self
        updater.model = self
        battery.start()
        startNode()
        clipboard.start()
        notifier.setup()
        media.start()
        network.start()
        if settings.bluetoothEnabled { bluetooth.setEnabled(true) }
        debug.start()
        updater.start()
        if !settings.onboarded && ProcessInfo.processInfo.environment["ORBIT_SKIP_ONBOARDING"] == nil {
            showOnboarding = true
        }
    }

    /// What this Mac handles (PROTOCOL.md §6 + §6b).
    static let capabilities = ["clipboard", "notifications", "battery", "ping", "findmyphone", "share", "files", "media",
                               "input", "commands", "telephony", "fs", "screen", "volume", "power", "sysinfo"]

    static var appVersion: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "1.0"
    }

    func startNode() {
        let s = settings
        try? FileManager.default.createDirectory(atPath: s.downloadDir, withIntermediateDirectories: true)
        let env = ProcessInfo.processInfo.environment
        let relay = s.relayUrl.trimmingCharacters(in: .whitespaces)
        let config = NodeConfig(
            dataDir: AppSettings.dataDir.path,
            downloadDir: s.downloadDir,
            deviceName: s.deviceName,
            deviceType: battery.hasBattery ? .laptop : .desktop,
            platform: .macos,
            appVersion: Self.appVersion,
            relayUrl: relay.isEmpty ? nil : relay,
            capabilities: Self.capabilities,
            listenPort: env["ORBIT_PORT"].flatMap { UInt16($0) },
            enableDiscovery: true,
            autoAcceptFiles: s.autoAcceptFiles,
            verboseLogs: env["ORBIT_VERBOSE"] == "1"
        )
        do {
            let n = try OrbitNode(config: config, listener: bridge)
            n.setFrameListener(listener: frameBridge)
            try n.start()
            node = n
            nodeRunning = true
            nodeError = nil
            selfId = n.deviceId()
            listenPort = n.listenPort()
            localAddresses = n.localAddresses()
            for d in n.devices() { upsert(d) }
            for t in n.transfers() { upsertTransfer(t) }
            if selectedDeviceId == nil { selectedDeviceId = sortedDevices.first?.id }
            Log.info("node started: id \(selfId) port \(listenPort.map(String.init) ?? "?") addrs \(localAddresses)")
        } catch {
            nodeRunning = false
            nodeError = describe(error)
            Log.error("node start failed: \(nodeError ?? "")")
        }
    }

    /// Restart the node (needed when the download folder changes: it is only set via NodeConfig).
    func restartNode() {
        bluetooth.reset()
        node?.stop()
        node = nil
        connectedIds.removeAll()
        clipboard.updateActive()
        devices.removeAll()
        startNode()
        bluetooth.republishIfNeeded()
    }

    func shutdown() {
        if showQR { node?.stopPairingQr() }
        node?.stop()
    }

    // MARK: Derived

    var sortedDevices: [DeviceInfo] {
        devices.values.sorted { a, b in
            if a.paired != b.paired { return a.paired }
            if a.connected != b.connected { return a.connected }
            return a.name.localizedCaseInsensitiveCompare(b.name) == .orderedAscending
        }
    }
    var pairedDevices: [DeviceInfo] { sortedDevices.filter(\.paired) }
    var connectedPaired: [DeviceInfo] { sortedDevices.filter { $0.paired && $0.connected } }
    var selectedDevice: DeviceInfo? { selectedDeviceId.flatMap { devices[$0] } }
    /// Target for quick actions: selected device if connected+paired, else first connected paired.
    var primaryDevice: DeviceInfo? {
        if let d = selectedDevice, d.paired, d.connected { return d }
        return connectedPaired.first ?? pairedDevices.first
    }
    var activeTransfers: [TransferItem] { transfers.values.filter(\.isActive).sorted { $0.info.name < $1.info.name } }
    var sortedTransfers: [TransferItem] {
        transfers.values.sorted { ($0.isActive ? 0 : 1, $1.finishedAt ?? .distantFuture) < ($1.isActive ? 0 : 1, $0.finishedAt ?? .distantFuture) }
    }
    var hasTailscale: Bool { localAddresses.contains { Net.isTailscale($0) } }

    // MARK: Event handling

    private func handle(_ e: CoreEvent) {
        switch e {
        case .deviceAdded(let d), .deviceChanged(let d):
            upsert(d)
        case .deviceRemoved(let id):
            devices.removeValue(forKey: id)
            connectedIds.remove(id)
            clipboard.updateActive()
            if selectedDeviceId == id { selectedDeviceId = sortedDevices.first?.id }
        case .pairRequest(let r):
            handlePairRequest(r)
        case .pairResult(let r):
            handlePairResult(r)
        case .packet(let id, let type, let body):
            handlePacket(deviceId: id, type: type, body: JSON.parse(body))
        case .transfer(let t):
            upsertTransfer(t)
        case .qrChanged(let uri):
            qrUri = uri
        case .log(_, let m):
            lastCoreWarning = m
        }
    }

    private func upsert(_ d: DeviceInfo) {
        let old = devices[d.id]
        devices[d.id] = d
        recordBattery(d)
        if selectedDeviceId == nil || devices[selectedDeviceId!] == nil { selectedDeviceId = d.id }
        let nowConnected = d.paired && d.connected
        if nowConnected && !connectedIds.contains(d.id) {
            connectedIds.insert(d.id)
            clipboard.updateActive()
            Log.info("device connected: \(d.name) (\(d.id)) via \(d.activeTransport.map { "\($0)" } ?? "?")")
            onConnected(d)
        } else if !nowConnected && connectedIds.contains(d.id) {
            connectedIds.remove(d.id)
            clipboard.updateActive()
            messages.reset()
            if screen.streamingTo == d.id { screen.stopStream(notify: false) }
            Log.info("device disconnected: \(d.name)")
        }
        if let old, old.identityMismatch == false, d.identityMismatch {
            toast("exclamationmark.shield.fill", "Identity mismatch", "\(d.name) presented a different key. Link closed.", .danger)
        }
        if d.paired, d.connected { localAddresses = node?.localAddresses() ?? localAddresses }
    }

    private func onConnected(_ d: DeviceInfo) {
        pulse(d.id)
        commands.sendList(to: d.id)
        battery.sendNow()
        send(d.id, "media.request", [:])
        media.pushMacStateIfAvailable(to: d.id)
        send(d.id, "system.volume.request", [:])
        send(d.id, "system.info.request", [:])
    }

    private func handlePairRequest(_ r: PairRequest) {
        Log.info("pair request \(r.incoming ? "from" : "to") \(r.device.name) sas \(r.sas)")
        if r.incoming, ProcessInfo.processInfo.environment["ORBIT_AUTO_ACCEPT_PAIR"] == "1" {
            Log.info("ORBIT_AUTO_ACCEPT_PAIR: accepting \(r.device.name)")
            try? node?.acceptPairing(deviceId: r.device.id)
            return
        }
        pairRequest = r
        if r.incoming {
            notifier.postSimple(id: "pair:\(r.device.id)", title: "Pair with \(r.device.name)?",
                                body: "Confirm the code \(Self.formatSAS(r.sas)) matches on both devices.")
            NSApp.activate()
        }
    }

    private func handlePairResult(_ r: PairResult) {
        Log.info("pair result \(r.deviceName): \(r.outcome) \(r.message ?? "")")
        pairingInFlight.remove(r.deviceId)
        if pairRequest?.device.id == r.deviceId { pairRequest = nil }
        notifier.removeDelivered(ids: ["pair:\(r.deviceId)"])
        switch r.outcome {
        case .paired:
            toast("link.circle.fill", "Paired with \(r.deviceName)", "Orbit is now linked.", .success)
            selectedDeviceId = r.deviceId
            if showQR { showQR = false; node?.stopPairingQr() }
        case .rejected: toast("xmark.circle.fill", "Pairing rejected", r.deviceName, .warning)
        case .unpaired: toast("link.badge.plus", "Unpaired", r.deviceName, .warning)
        case .failed: toast("exclamationmark.triangle.fill", "Pairing failed", r.message ?? r.deviceName, .danger)
        }
    }

    private func handlePacket(deviceId: String, type: String, body: [String: Any]) {
        Log.info("packet \(type) from \(deviceName(deviceId))")
        pulse(deviceId)
        let name = deviceName(deviceId)
        switch type {
        case "ping":
            let msg = body.str("message")
            toast("dot.radiowaves.left.and.right", "Ping from \(name)", msg)
            notifier.postSimple(id: "ping:\(deviceId)", title: "Ping from \(name)", body: msg ?? "👋")
        case "battery":
            break // folded into DeviceInfo.battery by the core
        case "clipboard":
            if let t = body.str("text") { clipboard.applyRemote(text: t, from: name) }
        case "notification":
            handlePhoneNotification(deviceId: deviceId, body: body)
        case "notification.remove":
            if let id = body.str("id") {
                notifications.removeAll { $0.deviceId == deviceId && $0.id == id }
                notifier.removeDelivered(ids: [NotificationController.ident(deviceId, id)])
            }
        case "findmyphone":
            findMy.ring(from: name, deviceId: deviceId)
        case "findmyphone.stop":
            findMy.stop()
        case "share.url":
            if let s = body.str("url"), let url = URL(string: s) {
                if settings.openSharedUrls { NSWorkspace.shared.open(url) }
                toast("safari.fill", "\(name) shared a link", s)
                notifier.postSimple(id: "url:\(UUID().uuidString)", title: "Link from \(name)", body: s, userInfo: ["url": s])
            }
        case "share.text":
            if let t = body.str("text") {
                clipboard.applyRemote(text: t, from: name, announce: false)
                toast("text.quote", "Text from \(name)", "Copied to clipboard")
                notifier.postSimple(id: "text:\(UUID().uuidString)", title: "Text from \(name) (copied)", body: t)
            }
        case "media.state":
            media.updatePhoneState(deviceId: deviceId, body: body)
        case "media.request":
            media.answerRequest(from: deviceId)
        case "media.action":
            media.handleAction(body)
        case let t where t.hasPrefix("input."):
            input.handle(type: t, body: body)
        case "command.request":
            commands.sendList(to: deviceId)
        case "command.run":
            if let id = body.str("id") { commands.run(id: id, from: name) }
        case "telephony":
            handleTelephony(deviceId: deviceId, body: body)
        // v1.1 (§6b)
        case "fs.roots", "fs.list", "fs.thumbnail", "fs.get":
            files.serve(deviceId, type, body)
        case "fs.listing":
            files.handleListing(body)
        case "fs.thumbnail.result":
            files.handleThumbnail(body)
        case "screen.capture":
            if settings.allowScreenSharing { screen.capture(for: deviceId) }
            else { send(deviceId, "screen.stream.state", ["active": false, "error": "Screen sharing is turned off on this Mac"]) }
        case "screen.stream.start":
            if settings.allowScreenSharing { screen.startStream(for: deviceId, body: body) }
            else { send(deviceId, "screen.stream.state", ["active": false, "error": "Screen sharing is turned off on this Mac"]) }
        case "screen.stream.stop":
            if screen.streamingTo == deviceId { screen.stopStream() }
            else if phone.frameDevice == deviceId { phone.streaming = false }
        case "screen.stream.state":
            phone.streamState(deviceId: deviceId, body: body)
        case "sms.conversations", "sms.messages", "sms.received", "sms.sent", "contacts":
            messages.handle(deviceId, type, body)
        case "system.volume":
            system.handleVolume(deviceId, body)
        case "system.volume.request":
            system.answerVolume(deviceId)
        case "system.volume.state":
            phone.update(deviceId) { $0.volume = body.num("level").map { Int($0) } ?? $0.volume; $0.muted = body.bool("muted") ?? $0.muted }
        case "connectivity":
            phone.update(deviceId) { $0.network = body.str("network"); $0.signal = body.num("signal").map { Int($0) }; $0.carrier = body.str("carrier") }
        case "dnd":
            phone.update(deviceId) { $0.dnd = body.bool("enabled") }
        case "phone.ringer":
            phone.update(deviceId) { $0.ringer = body.str("mode") }
        case "system.power":
            system.handlePower(deviceId, body)
        case "system.power.cancel":
            system.cancelCountdown(fromPhone: true)
        case "system.power.result":
            let ok = body.bool("ok") ?? false
            toast(ok ? "power" : "exclamationmark.triangle.fill", "\(name): \(body.str("action") ?? "power") \(ok ? "done" : "failed")", body.str("error"), ok ? .success : .warning)
        case "system.info.request":
            system.answerInfo(deviceId)
        case "system.info":
            phone.handleSystemInfo(deviceId, body)
        default:
            Log.debug("ignored packet \(type)")
        }
    }

    private func handlePhoneNotification(deviceId: String, body: [String: Any]) {
        guard let id = body.str("id") else { return }
        let n = PhoneNotification(
            deviceId: deviceId, id: id,
            appId: body.str("appId") ?? "", appName: body.str("appName") ?? "App",
            title: body.str("title") ?? "", text: body.str("text") ?? "",
            time: body.num("time").map { Date(timeIntervalSince1970: $0 / 1000) } ?? .now,
            iconPNG: body.str("icon").flatMap { Data(base64Encoded: $0) },
            dismissable: body.bool("dismissable") ?? true,
            replyable: body.bool("replyable") ?? false,
            actions: (body["actions"] as? [String]) ?? []
        )
        notifications.removeAll { $0.key == n.key }
        notifications.insert(n, at: 0)
        if notifications.count > 200 { notifications.removeLast(notifications.count - 200) }
        if settings.notificationMirroring { notifier.post(n) }
    }

    private func handleTelephony(deviceId: String, body: [String: Any]) {
        let event = body.str("event") ?? "ringing"
        let number = body.str("number") ?? ""
        let contact = body.str("contact")
        let who = contact ?? (number.isEmpty ? "Unknown" : number)
        let info = CallInfo(deviceId: deviceId, event: event, number: number, contact: contact)
        let ident = "call:\(deviceId)"
        system.callStateChanged(event)
        switch event {
        case "ringing":
            call = info
            notifier.postSimple(id: ident, title: "Incoming call", body: who, sound: true)
        case "missed":
            call = nil
            notifier.postSimple(id: ident, title: "Missed call", body: who)
            toast("phone.down.fill", "Missed call", who, .warning)
        case "talking":
            call = info
            notifier.removeDelivered(ids: [ident])
        default:
            call = nil
            notifier.removeDelivered(ids: [ident])
        }
    }

    private func upsertTransfer(_ t: TransferInfo) {
        var item = transfers[t.id] ?? TransferItem(info: t, lastBytes: t.bytesTransferred, lastTime: .now)
        let now = Date()
        let dt = now.timeIntervalSince(item.lastTime)
        if dt > 0.05, t.bytesTransferred >= item.lastBytes {
            let inst = Double(t.bytesTransferred - item.lastBytes) / dt
            item.speed = item.speed == 0 ? inst : item.speed * 0.6 + inst * 0.4
            item.lastBytes = t.bytesTransferred
            item.lastTime = now
        }
        let wasActive = item.isActive
        let prevState = item.info.state
        item.info = t
        if !item.isActive && (wasActive || item.finishedAt == nil) { item.finishedAt = item.finishedAt ?? now; item.speed = 0 }
        transfers[t.id] = item
        pulse(t.deviceId)
        if prevState != t.state {
            Log.info("transfer \(t.direction) \(t.name) \(t.state) \(t.bytesTransferred)/\(t.size) \(t.path ?? "") \(t.error ?? "")")
        }
        guard prevState != t.state else { return }
        let name = deviceName(t.deviceId)
        switch (t.direction, t.state) {
        case (.incoming, .pending):
            toast("tray.and.arrow.down.fill", "\(name) wants to send \(t.name)", "Accept it in Transfers")
            notifier.postSimple(id: "offer:\(t.id)", title: "\(name) wants to send a file", body: "\(t.name) · \(Fmt.bytes(t.size))")
        case (.incoming, .completed) where t.purpose == "screenshot" || t.purpose == "photo":
            phone.received(t)
        case (.incoming, .completed) where t.purpose == "fs":
            files.received(t)
            toast("checkmark.circle.fill", "Downloaded \(t.name)", "from \(name)", .success)
        case (.incoming, .completed) where t.targetDir != nil:
            let placed = files.placeUpload(t)
            toast("checkmark.circle.fill", "Received \(t.name)", placed.map { "Saved to \(($0 as NSString).deletingLastPathComponent)" } ?? "from \(name)", .success)
        case (.outgoing, .completed) where t.targetDir != nil:
            files.uploadFinished(t)
            toast("checkmark.circle.fill", "Uploaded \(t.name)", nil, .success)
        case (.outgoing, .completed) where t.purpose != nil:
            break
        case (.incoming, .completed):
            toast("checkmark.circle.fill", "Received \(t.name)", "from \(name)", .success)
            notifier.postSimple(id: "recv:\(t.id)", title: "Received \(t.name)", body: "from \(name) · \(Fmt.bytes(t.size))",
                                userInfo: t.path.map { ["reveal": $0] } ?? [:])
        case (.outgoing, .completed):
            toast("paperplane.fill", "Sent \(t.name)", "to \(name)", .success)
        case (_, .failed):
            toast("exclamationmark.triangle.fill", "Transfer failed", "\(t.name): \(t.error ?? "error")", .danger)
        case (_, .rejected):
            toast("hand.raised.fill", "Transfer declined", t.name, .warning)
        default: break
        }
    }

    func recordBattery(_ d: DeviceInfo) {
        guard let b = d.battery else { return }
        var h = batteryHistory[d.id] ?? []
        if let last = h.last, last.level == b.level, last.charging == b.charging, Date().timeIntervalSince(last.at) < 300 { return }
        h.append(BatterySample(level: Int(b.level), charging: b.charging, at: .now))
        if h.count > 28 { h.removeFirst(h.count - 28) }
        batteryHistory[d.id] = h
    }

    // MARK: Actions

    func pulse(_ deviceId: String) { activity[deviceId] = .now }

    func deviceName(_ id: String) -> String { devices[id]?.name ?? String(id.prefix(8)) }

    @discardableResult
    func send(_ deviceId: String, _ type: String, _ body: [String: Any]) -> Bool {
        guard let node else { return false }
        do {
            try node.sendPacket(deviceId: deviceId, packetType: type, bodyJson: JSON.string(body))
            pulse(deviceId)
            return true
        } catch {
            Log.warn("send \(type) failed: \(describe(error))")
            return false
        }
    }

    func broadcast(_ type: String, _ body: [String: Any]) {
        _ = try? node?.broadcastPacket(packetType: type, bodyJson: JSON.string(body))
        for d in connectedPaired { pulse(d.id) }
    }

    func run(_ what: String, _ deviceId: String? = nil, _ f: (OrbitNode) throws -> Void) {
        guard let node else { toast("bolt.horizontal.circle", "Orbit is offline", nodeError, .danger); return }
        do {
            try f(node)
            if let deviceId { pulse(deviceId) }
        } catch {
            let msg = describe(error)
            Log.warn("\(what) failed: \(msg)")
            toast("exclamationmark.triangle.fill", "\(what) failed", msg, .danger)
        }
    }

    func ping(_ id: String) {
        run("Ping", id) { try $0.sendPing(deviceId: id, message: "Ping from \(settings.deviceName)") }
        toast("dot.radiowaves.left.and.right", "Pinged \(deviceName(id))", nil)
    }

    func findPhone(_ id: String) {
        run("Find my phone", id) { try $0.findMyPhone(deviceId: id) }
        toast("iphone.radiowaves.left.and.right", "Ringing \(deviceName(id))", "Tap stop on the phone to silence it")
    }

    func stopFindPhone(_ id: String) { send(id, "findmyphone.stop", [:]) }

    func sendClipboard(_ id: String) {
        guard let text = NSPasteboard.general.string(forType: .string), !text.isEmpty else {
            toast("doc.on.clipboard", "Clipboard is empty", nil, .warning); return
        }
        run("Send clipboard", id) { try $0.sendClipboard(deviceId: id, text: text) }
        toast("doc.on.clipboard.fill", "Clipboard sent", String(text.prefix(80)))
    }

    func sendFiles(_ urls: [URL], to id: String) {
        let paths = urls.filter(\.isFileURL).compactMap { url -> String? in
            var isDir: ObjCBool = false
            guard FileManager.default.fileExists(atPath: url.path, isDirectory: &isDir), !isDir.boolValue else { return nil }
            return url.path
        }
        guard !paths.isEmpty else { toast("folder.badge.questionmark", "Folders can't be sent", "Drop files instead", .warning); return }
        run("Send files", id) { _ = try $0.sendFiles(deviceId: id, paths: paths) }
        Log.info("sending \(paths.count) file(s) to \(deviceName(id))")
        section = section == .orbit ? .orbit : section
    }

    func pickAndSendFiles(_ id: String) {
        let p = NSOpenPanel()
        p.canChooseFiles = true
        p.canChooseDirectories = false
        p.allowsMultipleSelection = true
        p.prompt = "Send to \(deviceName(id))"
        NSApp.activate()
        if p.runModal() == .OK { sendFiles(p.urls, to: id) }
    }

    func shareURL(_ id: String, _ s: String) { run("Share URL", id) { try $0.shareUrl(deviceId: id, url: s) } }
    func shareText(_ id: String, _ s: String) { run("Share text", id) { try $0.shareText(deviceId: id, text: s) } }

    func requestPairing(_ id: String) {
        pairingInFlight.insert(id)
        run("Pairing") { try $0.requestPairing(deviceId: id) }
    }
    func acceptPairing() {
        guard let r = pairRequest else { return }
        run("Accept pairing") { try $0.acceptPairing(deviceId: r.device.id) }
        pairRequest = nil
    }
    func rejectPairing() {
        guard let r = pairRequest else { return }
        if r.incoming { run("Reject pairing") { try $0.rejectPairing(deviceId: r.device.id) } }
        pairRequest = nil
    }
    func unpair(_ id: String) { run("Unpair") { try $0.unpair(deviceId: id) } }

    func connect(address: String) {
        let a = address.trimmingCharacters(in: .whitespaces)
        guard !a.isEmpty else { return }
        let full = a.contains(":") ? a : "\(a):47820"
        run("Connect") { try $0.connectAddress(address: full) }
        toast("point.3.connected.trianglepath.dotted", "Dialing \(full)…", nil)
    }

    func openQR() {
        guard let node else { return }
        do {
            qrUri = try node.pairingQrUri()
            qrError = nil
        } catch {
            qrError = describe(error)
        }
        showQR = true
    }
    func rotateQR() {
        do { qrUri = try node?.rotatePairingQr() } catch { qrError = describe(error) }
    }
    func closeQR() {
        showQR = false
        node?.stopPairingQr()
        qrUri = nil
    }

    func cancelTransfer(_ id: String) { run("Cancel") { try $0.cancelTransfer(transferId: id) } }
    func acceptTransfer(_ id: String) { run("Accept file") { try $0.acceptTransfer(transferId: id) } }
    func rejectTransfer(_ id: String) { run("Decline file") { try $0.rejectTransfer(transferId: id) } }
    func clearFinishedTransfers() { transfers = transfers.filter { $0.value.isActive } }

    func dismissNotification(_ n: PhoneNotification) {
        if n.dismissable { send(n.deviceId, "notification.dismiss", ["id": n.id]) }
        notifications.removeAll { $0.key == n.key }
        notifier.removeDelivered(ids: [NotificationController.ident(n.deviceId, n.id)])
    }
    func reply(_ n: PhoneNotification, _ text: String) {
        guard !text.isEmpty else { return }
        send(n.deviceId, "notification.reply", ["id": n.id, "text": text])
        toast("arrowshape.turn.up.left.fill", "Replied to \(n.title.isEmpty ? n.appName : n.title)", text, .success)
    }
    func action(_ n: PhoneNotification, _ a: String) {
        send(n.deviceId, "notification.action", ["id": n.id, "action": a])
    }

    // MARK: Settings side effects

    func applyDeviceName() {
        let name = settings.deviceName.trimmingCharacters(in: .whitespaces)
        guard !name.isEmpty else { return }
        run("Rename") { try $0.renameSelf(name: name) }
        bluetooth.refreshIdentity()
    }
    func applyRelay() {
        let r = settings.relayUrl.trimmingCharacters(in: .whitespaces)
        run("Set relay") { try $0.setRelayUrl(url: r.isEmpty ? nil : r) }
    }
    func applyAutoAccept() { node?.setAutoAcceptFiles(enabled: settings.autoAcceptFiles) }

    func toast(_ icon: String, _ title: String, _ subtitle: String? = nil, _ tint: ToastTint = .accent) {
        let t = Toast(icon: icon, title: title, subtitle: subtitle, tint: tint)
        toasts.append(t)
        if toasts.count > 4 { toasts.removeFirst(toasts.count - 4) }
        Task { @MainActor in
            try? await Task.sleep(for: .seconds(4.5))
            self.toasts.removeAll { $0.id == t.id }
        }
    }

    static func formatSAS(_ s: String) -> String {
        s.count == 6 ? "\(s.prefix(3)) \(s.suffix(3))" : s
    }
}

func describe(_ error: Error) -> String {
    if let e = error as? OrbitError {
        switch e {
        case .InvalidArgument(let m), .NotFound(let m), .NotConnected(let m), .NotPaired(let m),
             .NotStarted(let m), .InvalidQr(let m), .Io(let m), .Internal(let m):
            return m
        }
    }
    return error.localizedDescription
}

enum Net {
    /// Tailscale uses the CGNAT range 100.64.0.0/10.
    static func isTailscale(_ addr: String) -> Bool {
        let host = addr.split(separator: ":").first.map(String.init) ?? addr
        let p = host.split(separator: ".").compactMap { Int($0) }
        return p.count == 4 && p[0] == 100 && (64...127).contains(p[1])
    }
}

enum Fmt {
    static func duration(_ sec: Double) -> String {
        let f = DateComponentsFormatter()
        f.allowedUnits = sec >= 86400 ? [.day, .hour] : [.hour, .minute]
        f.unitsStyle = .abbreviated
        return f.string(from: sec) ?? "\(Int(sec))s"
    }
    static func bytes(_ n: UInt64) -> String {
        ByteCountFormatter.string(fromByteCount: Int64(n), countStyle: .file)
    }
    static func speed(_ bps: Double) -> String {
        bps <= 0 ? "" : "\(ByteCountFormatter.string(fromByteCount: Int64(bps), countStyle: .file))/s"
    }
    static func ago(_ ms: UInt64?) -> String {
        guard let ms else { return "never" }
        let d = Date(timeIntervalSince1970: Double(ms) / 1000)
        if Date().timeIntervalSince(d) < 10 { return "just now" }
        let f = RelativeDateTimeFormatter()
        f.unitsStyle = .short
        return f.localizedString(for: d, relativeTo: .now)
    }
}

extension Transport {
    var label: String {
        switch self {
        case .lan: "Wi-Fi / LAN"
        case .bluetooth: "Bluetooth"
        case .relay: "Relay"
        }
    }
    var icon: String {
        switch self {
        case .lan: "wifi"
        case .bluetooth: "dot.radiowaves.right"
        case .relay: "cloud"
        }
    }
}

extension DeviceInfo {
    var symbol: String {
        if platform == .windows {
            switch deviceType {
            case .laptop: return "laptopcomputer"
            case .phone: return "iphone.gen3"
            case .tablet: return "ipad"
            case .desktop, .unknown: return "pc"
            }
        }
        switch deviceType {
        case .phone: return "iphone.gen3"
        case .tablet: return "ipad"
        case .laptop: return "laptopcomputer"
        case .desktop: return platform == .macos ? "desktopcomputer" : "pc"
        case .unknown: return "questionmark.circle"
        }
    }
    var hasTailscaleAddress: Bool { addresses.contains { Net.isTailscale($0) } }
}

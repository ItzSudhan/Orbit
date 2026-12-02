import AppKit

/// Testing aid, only active with `ORBIT_DEBUG=1`: polls `<dataDir>/debug.cmd` and runs each line.
/// After every batch it writes `<dataDir>/debug-state.json` (devices, transfers, notifications…).
///
///   send <path> [path…] | ping | clip <text> | url <url> | text <text> | findphone
///   section <orbit|transfers|notifications|media|commands|settings> | select <id-prefix> | unpair <id-prefix>
///   qr | qrclose | onboarding <on|off> | ring | stopring | pair <id-prefix> | actions [off] | viewer <path>
///   appearance <light|dark|system> | size <w> <h> | state | quit
///   update <check|sheet|nosheet|install|undismiss>
///   stream <start|stop> | streamset <width> <fps> <quality>
@MainActor
final class DebugHooks {
    private unowned let model: AppModel
    private var timer: Timer?
    private var cmdURL: URL { AppSettings.dataDir.appendingPathComponent("debug.cmd") }
    private var stateURL: URL { AppSettings.dataDir.appendingPathComponent("debug-state.json") }

    init(model: AppModel) { self.model = model }

    func start() {
        guard ProcessInfo.processInfo.environment["ORBIT_DEBUG"] == "1" else { return }
        Log.info("debug hooks enabled: \(cmdURL.path)")
        let t = Timer(timeInterval: 0.5, repeats: true) { [weak self] _ in MainActor.assumeIsolated { self?.poll() } }
        RunLoop.main.add(t, forMode: .common)
        timer = t
    }

    private func poll() {
        guard let data = try? Data(contentsOf: cmdURL) else { return }
        try? FileManager.default.removeItem(at: cmdURL)
        for line in String(decoding: data, as: UTF8.self).split(separator: "\n") {
            run(line.trimmingCharacters(in: .whitespaces))
        }
        dumpState()
    }

    private func run(_ line: String) {
        guard !line.isEmpty else { return }
        Log.info("debug cmd: \(line)")
        let parts = line.split(separator: " ", maxSplits: 1).map(String.init)
        let cmd = parts[0], arg = parts.count > 1 ? parts[1] : ""
        let dev = model.primaryDevice?.id
        switch cmd {
        case "send": if let dev { model.sendFiles(arg.split(separator: " ").map { URL(fileURLWithPath: String($0)) }, to: dev) }
        case "ping": if let dev { model.ping(dev) }
        case "clip":
            NSPasteboard.general.clearContents()
            NSPasteboard.general.setString(arg, forType: .string)
        case "url": if let dev { model.shareURL(dev, arg) }
        case "text": if let dev { model.shareText(dev, arg) }
        case "findphone": if let dev { model.findPhone(dev) }
        case "section": if let s = AppSection(rawValue: arg) { model.section = s }
        case "select": model.selectedDeviceId = model.devices.keys.first { $0.hasPrefix(arg) }
        case "pair": if let id = model.devices.keys.first(where: { $0.hasPrefix(arg) }) { model.requestPairing(id) }
        case "unpair": if let id = model.devices.keys.first(where: { $0.hasPrefix(arg) }) { model.unpair(id) }
        case "qr": model.openQR()
        case "qrclose": model.closeQR()
        case "onboarding": model.showOnboarding = arg == "on"
        case "ring": model.findMy.ring(from: "Debug", deviceId: "")
        case "stopring": model.findMy.stop()
        case "actions": model.showActions = arg != "off"
        case "viewer": model.phone.viewer = arg.isEmpty ? nil : ViewerItem(path: arg, title: "Screenshot", subtitle: "from \(model.primaryDevice?.name ?? "phone")")
        case "appearance": model.settings.appearance = arg; model.settings.applyAppearance()
        case "size":
            let n = arg.split(separator: " ").compactMap { Double($0) }
            if n.count == 2, let w = NSApp.windows.first(where: { $0.isVisible && $0.title == "Orbit" }) {
                let o = w.screen?.visibleFrame.origin ?? .zero
                w.setFrame(NSRect(x: o.x, y: o.y, width: n[0], height: n[1]), display: true)
            }
        case "update":
            switch arg {
            case "check": model.updater.check(userInitiated: true)
            case "sheet": model.updater.showSheet = true
            case "nosheet": model.updater.showSheet = false
            case "install": model.updater.installAvailable()
            case "undismiss": model.settings.updateDismissedVersion = ""
            default: break
            }
        case "stream":
            if let dev { arg == "stop" ? model.phone.stopStream(dev) : model.phone.startStream(dev) }
        case "streamset":
            let n = arg.split(separator: " ").compactMap { Int($0) }
            if n.count == 3 { model.phone.streamWidth = n[0]; model.phone.streamFps = n[1]; model.phone.streamQuality = n[2] }
        case "quit": NSApp.terminate(nil)
        default: break
        }
    }

    private func dumpState() {
        let devices: [[String: Any]] = model.sortedDevices.map { d in
            [
                "id": d.id, "name": d.name, "paired": d.paired, "connected": d.connected,
                "activeTransport": d.activeTransport.map { "\($0)" } ?? "",
                "transports": d.transports.map { "\($0)" },
                "battery": d.battery.map { ["level": Int($0.level), "charging": $0.charging] } ?? [:],
            ]
        }
        let transfers: [[String: Any]] = model.sortedTransfers.map { t in
            ["id": t.id, "name": t.info.name, "direction": "\(t.info.direction)", "state": "\(t.info.state)",
             "bytes": t.info.bytesTransferred, "size": t.info.size, "path": t.info.path ?? ""]
        }
        let notifs: [[String: Any]] = model.notifications.map { ["id": $0.id, "app": $0.appName, "title": $0.title, "text": $0.text] }
        let windows: [[String: Any]] = NSApp.windows.filter(\.isVisible).map { ["number": $0.windowNumber, "title": $0.title, "frame": NSStringFromRect($0.frame)] }
        let state: [String: Any] = [
            "selfId": model.selfId, "port": model.listenPort.map { Int($0) } ?? 0, "addresses": model.localAddresses,
            "devices": devices, "transfers": transfers, "notifications": notifs,
            "clipboard": NSPasteboard.general.string(forType: .string) ?? "",
            "phoneMedia": model.media.phone.mapValues { "\($0.title) — \($0.artist) playing=\($0.playing)" },
            "call": model.call.map { "\($0.event) \($0.contact ?? $0.number)" } ?? "",
            "ringing": model.findMy.ringingFrom ?? "",
            "windows": windows, "section": model.section.rawValue,
            "accessibility": model.input.trusted, "ble": model.bluetooth.status,
            "update": [
                "running": model.updater.currentVersion, "latest": model.updater.latest?.version ?? "",
                "available": model.updater.available?.version ?? "", "check": "\(model.updater.checkState)",
                "phase": "\(model.updater.phase)", "history": model.updater.history.map(\.version),
                "sheet": model.updater.showSheet,
            ] as [String: Any],
            "stream": ["on": model.phone.streaming, "fps": model.phone.fps,
                       "w": Int(model.phone.frameSize.width), "h": Int(model.phone.frameSize.height)] as [String: Any],
        ]
        if let d = try? JSONSerialization.data(withJSONObject: state, options: [.prettyPrinted, .sortedKeys]) {
            try? d.write(to: stateURL)
        }
    }
}

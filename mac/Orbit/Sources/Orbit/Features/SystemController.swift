import AppKit
import Darwin
import Observation

struct PowerCountdown: Equatable {
    var action: String
    var deviceId: String
    var fireAt: Date
    var from: String
}

/// This Mac as seen by the phone: `system.power` (with cancellable countdown), `system.info`,
/// `system.volume`. Also pauses Mac media during calls.
@MainActor @Observable
final class SystemController {
    @ObservationIgnored weak var model: AppModel?
    var countdown: PowerCountdown?
    @ObservationIgnored private var timer: Timer?
    @ObservationIgnored private var pausedForCall = false

    static let destructive: Set<String> = ["shutdown", "restart", "logout"]

    static func title(_ action: String) -> String {
        switch action {
        case "shutdown": "Shutting down"
        case "restart": "Restarting"
        case "logout": "Logging out"
        case "sleep": "Going to sleep"
        case "lock": "Locking"
        case "screensaver": "Starting screen saver"
        case "displaysleep": "Turning the display off"
        case "powermenu": "Opening the power menu"
        default: action
        }
    }

    // MARK: Power

    func handlePower(_ deviceId: String, _ b: [String: Any]) {
        guard let model else { return }
        let action = b.str("action") ?? ""
        let delay = Int(b.num("delaySec") ?? 0)
        let known = ["shutdown", "restart", "sleep", "lock", "logout", "screensaver", "displaysleep", "powermenu"]
        guard known.contains(action) else { reply(deviceId, action, ok: false, error: "Unknown action"); return }
        if Self.destructive.contains(action) && !model.settings.allowPowerControl {
            reply(deviceId, action, ok: false, error: "Power control is turned off on this Mac")
            model.toast("hand.raised.fill", "Blocked \(action) from \(model.deviceName(deviceId))", "Enable it in Settings", .warning)
            return
        }
        Log.info("system.power \(action) delay \(delay)s from \(model.deviceName(deviceId))")
        if delay > 0 {
            timer?.invalidate()
            countdown = PowerCountdown(action: action, deviceId: deviceId, fireAt: Date().addingTimeInterval(TimeInterval(delay)), from: model.deviceName(deviceId))
            NSApp.activate()
            let t = Timer(timeInterval: TimeInterval(delay), repeats: false) { [weak self] _ in
                MainActor.assumeIsolated { self?.fireCountdown() }
            }
            RunLoop.main.add(t, forMode: .common)
            timer = t
        } else {
            reply(deviceId, action, ok: true)
            perform(action)
        }
    }

    private func fireCountdown() {
        guard let c = countdown else { return }
        countdown = nil
        reply(c.deviceId, c.action, ok: true)
        perform(c.action)
    }

    func cancelCountdown(fromPhone: Bool = false) {
        guard let c = countdown else { return }
        timer?.invalidate()
        countdown = nil
        reply(c.deviceId, c.action, ok: false, error: fromPhone ? "Cancelled" : "Cancelled on the Mac")
        model?.toast("xmark.circle.fill", "\(Self.title(c.action)) cancelled", nil, .warning)
        Log.info("system.power \(c.action) cancelled")
    }

    func fireNow() {
        timer?.invalidate()
        fireCountdown()
    }

    private func reply(_ deviceId: String, _ action: String, ok: Bool, error: String? = nil) {
        var b: [String: Any] = ["action": action, "ok": ok]
        if let error { b["error"] = error }
        model?.send(deviceId, "system.power.result", b)
    }

    func perform(_ action: String) {
        let script: String? = switch action {
        case "shutdown": "tell application \"System Events\" to shut down"
        case "restart": "tell application \"System Events\" to restart"
        case "logout": "tell application \"System Events\" to log out"
        case "powermenu": "tell application \"loginwindow\" to «event aevtrsdn»"
        default: nil
        }
        if let script {
            DispatchQueue.global().async { MediaController.run(script) }
            return
        }
        switch action {
        case "sleep": CommandsController.shell("pmset sleepnow") { _, _ in }
        case "displaysleep": CommandsController.shell("pmset displaysleepnow") { _, _ in }
        case "screensaver": CommandsController.shell("open -a ScreenSaverEngine") { _, _ in }
        case "lock": CommandsController.lockScreen()
        default: break
        }
    }

    // MARK: Volume

    func handleVolume(_ deviceId: String, _ b: [String: Any]) {
        let level = b.num("level").map { Int(max(0, min(100, $0))) }
        let muted = b.bool("muted")
        DispatchQueue.global().async {
            if let level { MediaController.run("set volume output volume \(level)") }
            if let muted { MediaController.run("set volume \(muted ? "with" : "without") output muted") }
            let state = Self.volumeState()
            DispatchQueue.main.async { MainActor.assumeIsolated { _ = self.model?.send(deviceId, "system.volume.state", state.body) } }
        }
    }

    func answerVolume(_ deviceId: String) {
        DispatchQueue.global().async {
            let state = Self.volumeState()
            DispatchQueue.main.async { MainActor.assumeIsolated { _ = self.model?.send(deviceId, "system.volume.state", state.body) } }
        }
    }

    struct VolumeState: Sendable {
        var level: Int
        var muted: Bool
        var body: [String: Any] { ["level": level, "muted": muted] }
    }

    nonisolated static func volumeState() -> VolumeState {
        var level = 0, muted = false
        if let v = MediaController.run("output volume of (get volume settings)") { level = Int(v.int32Value) }
        if let m = MediaController.run("output muted of (get volume settings)") { muted = m.booleanValue }
        return VolumeState(level: level, muted: muted)
    }

    // MARK: System info

    func answerInfo(_ deviceId: String) {
        DispatchQueue.global(qos: .utility).async {
            let info = Self.collectInfo()
            DispatchQueue.main.async { MainActor.assumeIsolated { _ = self.model?.send(deviceId, "system.info", info.dict) } }
        }
    }

    struct Info: Sendable {
        var os = "macOS", osVersion = "", model = "", cpu = ""
        var memTotal: UInt64 = 0, memUsed: UInt64 = 0, diskTotal: Int64 = 0, diskFree: Int64 = 0
        var uptime: Double = 0, cpuLoad: Int = 0
        var dict: [String: Any] {
            ["os": os, "osVersion": osVersion, "model": model, "cpu": cpu, "memTotal": memTotal, "memUsed": memUsed,
             "diskTotal": diskTotal, "diskFree": diskFree, "uptimeSec": Int(uptime), "cpuLoad": cpuLoad]
        }
    }

    nonisolated static func sysctl(_ name: String) -> String {
        var size = 0
        sysctlbyname(name, nil, &size, nil, 0)
        guard size > 0 else { return "" }
        var buf = [CChar](repeating: 0, count: size)
        sysctlbyname(name, &buf, &size, nil, 0)
        return String(decoding: buf.prefix { $0 != 0 }.map { UInt8(bitPattern: $0) }, as: UTF8.self)
    }

    nonisolated static func collectInfo() -> Info {
        var i = Info()
        let v = ProcessInfo.processInfo.operatingSystemVersion
        i.osVersion = "\(v.majorVersion).\(v.minorVersion).\(v.patchVersion)"
        i.model = sysctl("hw.model")
        i.cpu = sysctl("machdep.cpu.brand_string")
        i.memTotal = ProcessInfo.processInfo.physicalMemory
        var stats = vm_statistics64()
        var count = mach_msg_type_number_t(MemoryLayout<vm_statistics64>.size / MemoryLayout<integer_t>.size)
        let kr = withUnsafeMutablePointer(to: &stats) {
            $0.withMemoryRebound(to: integer_t.self, capacity: Int(count)) { host_statistics64(mach_host_self(), HOST_VM_INFO64, $0, &count) }
        }
        if kr == KERN_SUCCESS {
            let page = UInt64(sysconf(_SC_PAGESIZE))
            i.memUsed = (UInt64(stats.active_count) + UInt64(stats.wire_count) + UInt64(stats.compressor_page_count)) * page
        }
        if let r = try? URL(fileURLWithPath: "/").resourceValues(forKeys: [.volumeTotalCapacityKey, .volumeAvailableCapacityForImportantUsageKey]) {
            i.diskTotal = Int64(r.volumeTotalCapacity ?? 0)
            i.diskFree = r.volumeAvailableCapacityForImportantUsage ?? 0
        }
        i.uptime = ProcessInfo.processInfo.systemUptime
        var load = [Double](repeating: 0, count: 3)
        if getloadavg(&load, 3) > 0 {
            i.cpuLoad = min(100, Int(load[0] / Double(ProcessInfo.processInfo.activeProcessorCount) * 100))
        }
        return i
    }

    // MARK: Calls

    func callStateChanged(_ event: String) {
        guard let model, model.settings.pauseMediaOnCall else { return }
        switch event {
        case "ringing", "talking":
            guard !pausedForCall else { return }
            model.media.refreshMac { state in
                if state.playing {
                    self.pausedForCall = true
                    model.media.macAction("pause")
                    Log.info("paused \(state.source) for incoming call")
                }
            }
        default:
            if pausedForCall {
                pausedForCall = false
                model.media.macAction("play")
                Log.info("resumed media after call")
            }
        }
    }
}

import AppKit
import ImageIO
import Observation
import OrbitCore

struct PhoneStatus: Equatable {
    var volume: Int?
    var muted = false
    var network: String?
    var signal: Int?
    var carrier: String?
    var ringer: String?
    var dnd: Bool?
    var info: [String: String] = [:]   // system.info (formatted)
    var infoAt: Date?
}

struct ViewerItem: Identifiable, Equatable {
    let id = UUID()
    var path: String
    var title: String
    var subtitle: String
}

/// Controlling / observing the phone from the Mac: live screen (channel-1 frames), remote input,
/// screenshot / camera requests, volume, ringer, DND, connectivity and system info.
@MainActor @Observable
final class PhoneController {
    @ObservationIgnored weak var model: AppModel?

    // Live view
    var frame: NSImage?
    var frameSize: CGSize = .zero
    var frameDevice: String?
    var streaming = false { didSet { if streaming != oldValue { streamStartedAt = streaming ? .now : nil } } }
    /// When the current live view started (drives the LIVE timer).
    var streamStartedAt: Date?
    var streamError: String?
    var fps: Double = 0
    @ObservationIgnored private var frameTimes: [Date] = []
    /// Live-view settings, persisted. Changing one while streaming applies immediately
    /// (`screen.stream.config`), no restart or new consent on the phone.
    /// `streamWidth` 0 = the phone's native width.
    var streamWidth: Int = PhoneController.stored("stream.width", 720) { didSet { persist("stream.width", streamWidth) } }
    var streamFps: Int = PhoneController.stored("stream.fps", 20) { didSet { persist("stream.fps", streamFps) } }
    var streamQuality: Int = PhoneController.stored("stream.quality", 60) { didSet { persist("stream.quality", streamQuality) } }
    static let widthOptions: [(value: Int, label: String)] = [(480, "480p"), (720, "720p"), (1080, "1080p"), (0, "Native")]
    static let fpsOptions = [10, 15, 20, 30]

    nonisolated private static func stored(_ key: String, _ fallback: Int) -> Int {
        UserDefaults.standard.object(forKey: "orbit.\(key)") as? Int ?? fallback
    }
    private func persist(_ key: String, _ v: Int) {
        UserDefaults.standard.set(v, forKey: "orbit.\(key)")
        applyStreamSettings()
    }
    private var streamBody: [String: Any] {
        ["maxWidth": streamWidth == 0 ? 4096 : streamWidth, "fps": streamFps, "quality": streamQuality]
    }
    /// Push the current settings to a running stream. Phones older than 0.0.2 ignore it.
    func applyStreamSettings() {
        guard streaming, let d = frameDevice else { return }
        model?.send(d, "screen.stream.config", streamBody)
    }

    // Status per device
    var status: [String: PhoneStatus] = [:]

    // Viewer for screenshots / photos
    var viewer: ViewerItem?
    var awaiting: String?   // "screenshot" | "photo" while waiting for the phone

    // MARK: Frames

    nonisolated static func decode(_ data: Data) -> (NSImage, CGSize)? {
        guard data.count > 4 else { return nil }
        let w = Int(data[data.startIndex]) << 8 | Int(data[data.startIndex + 1])
        let h = Int(data[data.startIndex + 2]) << 8 | Int(data[data.startIndex + 3])
        let jpeg = data.subdata(in: (data.startIndex + 4)..<data.endIndex)
        guard let src = CGImageSourceCreateWithData(jpeg as CFData, nil),
              let cg = CGImageSourceCreateImageAtIndex(src, 0, nil) else { return nil }
        let size = CGSize(width: w > 0 ? w : cg.width, height: h > 0 ? h : cg.height)
        return (NSImage(cgImage: cg, size: size), size)
    }

    func gotFrame(deviceId: String, image: NSImage, size: CGSize) {
        frame = image
        frameSize = size
        frameDevice = deviceId
        streaming = true
        let now = Date()
        frameTimes.append(now)
        frameTimes.removeAll { now.timeIntervalSince($0) > 2 }
        fps = Double(frameTimes.count) / 2
        model?.pulse(deviceId)
    }

    func startStream(_ deviceId: String) {
        streamError = nil
        model?.send(deviceId, "screen.stream.start", streamBody)
        streaming = true
        frameDevice = deviceId
    }

    func stopStream(_ deviceId: String?) {
        guard let deviceId = deviceId ?? frameDevice else { return }
        model?.send(deviceId, "screen.stream.stop", [:])
        streaming = false
        fps = 0
        releaseFrame()
    }

    func streamState(deviceId: String, body: [String: Any]) {
        let active = body.bool("active") ?? false
        streaming = active
        streamError = body.str("error")
        if !active { fps = 0; releaseFrame() }
        if let e = streamError { model?.toast("exclamationmark.triangle.fill", "Phone screen unavailable", e, .warning) }
    }

    /// Drop the last decoded frame (a full-resolution bitmap) as soon as nobody is watching.
    func releaseFrame() {
        frame = nil
        frameTimes.removeAll()
    }

    // MARK: Remote input (mac → phone)

    func tap(_ d: String, _ p: CGPoint) { model?.send(d, "remote.tap", ["x": p.x, "y": p.y]) }
    func longPress(_ d: String, _ p: CGPoint) { model?.send(d, "remote.longpress", ["x": p.x, "y": p.y]) }
    func swipe(_ d: String, from a: CGPoint, to b: CGPoint, ms: Int) {
        model?.send(d, "remote.swipe", ["x1": a.x, "y1": a.y, "x2": b.x, "y2": b.y, "durationMs": max(50, min(ms, 3000))])
    }
    func scroll(_ d: String, at p: CGPoint, dx: Double, dy: Double) {
        model?.send(d, "remote.scroll", ["x": p.x, "y": p.y, "dx": dx, "dy": dy])
    }
    func key(_ d: String, _ k: String) { model?.send(d, "remote.key", ["key": k]) }
    func text(_ d: String, _ t: String) { model?.send(d, "remote.text", ["text": t]) }

    // MARK: Capture

    func requestScreenshot(_ d: String) {
        awaiting = "screenshot"
        model?.send(d, "screen.capture", [:])
        model?.toast("camera.viewfinder", "Taking a screenshot on \(model?.deviceName(d) ?? "phone")…")
    }

    func takePhoto(_ d: String, front: Bool) {
        awaiting = "photo"
        model?.send(d, "camera.capture", ["facing": front ? "front" : "back"])
        model?.toast(front ? "person.crop.square" : "camera.fill", front ? "Taking a selfie…" : "Taking a photo…", "Using \(model?.deviceName(d) ?? "phone")'s camera")
    }

    /// Called for completed incoming transfers with a purpose.
    func received(_ t: TransferInfo) {
        guard let path = t.path else { return }
        switch t.purpose {
        case "screenshot":
            awaiting = nil
            viewer = ViewerItem(path: path, title: "Screenshot", subtitle: "from \(model?.deviceName(t.deviceId) ?? "phone")")
        case "photo":
            awaiting = nil
            viewer = ViewerItem(path: path, title: "Photo", subtitle: "from \(model?.deviceName(t.deviceId) ?? "phone")'s camera")
        default: break
        }
    }

    // MARK: Phone status

    func update(_ d: String, _ f: (inout PhoneStatus) -> Void) {
        var s = status[d] ?? PhoneStatus()
        f(&s)
        status[d] = s
    }

    func setVolume(_ d: String, _ level: Int) {
        update(d) { $0.volume = level }
        model?.send(d, "system.volume", ["level": level])
    }
    func setMuted(_ d: String, _ muted: Bool) {
        update(d) { $0.muted = muted }
        model?.send(d, "system.volume", ["muted": muted])
    }
    func setRinger(_ d: String, _ mode: String) {
        update(d) { $0.ringer = mode }
        model?.send(d, "phone.ringer", ["mode": mode])
    }
    func setDnd(_ d: String, _ on: Bool) {
        update(d) { $0.dnd = on }
        model?.send(d, "dnd", ["enabled": on])
    }
    func power(_ d: String, _ action: String) {
        model?.send(d, "system.power", ["action": action])
    }

    func handleSystemInfo(_ d: String, _ b: [String: Any]) {
        var info: [String: String] = [:]
        let os = [b.str("os"), b.str("osVersion")].compactMap { $0 }.joined(separator: " ")
        if !os.isEmpty { info["OS"] = os }
        if let m = b.str("model") { info["Model"] = m }
        if let c = b.str("cpu") { info["CPU"] = c }
        if let l = b.num("cpuLoad") { info["CPU load"] = "\(Int(l))%" }
        if let t = b.num("memTotal") {
            let u = b.num("memUsed") ?? 0
            info["Memory"] = "\(Fmt.bytes(UInt64(u))) / \(Fmt.bytes(UInt64(t)))"
        }
        if let t = b.num("diskTotal") {
            let f = b.num("diskFree") ?? 0
            info["Storage"] = "\(Fmt.bytes(UInt64(f))) free of \(Fmt.bytes(UInt64(t)))"
        }
        if let up = b.num("uptimeSec") { info["Uptime"] = Fmt.duration(up) }
        update(d) { $0.info = info; $0.infoAt = .now }
    }
}

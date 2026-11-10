import AppKit
import Foundation
import OrbitCore

/// Events from the core, copied off the `orbit-events` thread.
enum CoreEvent: Sendable {
    case deviceAdded(DeviceInfo)
    case deviceChanged(DeviceInfo)
    case deviceRemoved(String)
    case pairRequest(PairRequest)
    case pairResult(PairResult)
    case packet(deviceId: String, type: String, body: String)
    case transfer(TransferInfo)
    case qrChanged(String?)
    case log(LogLevel, String)
}

/// `NodeListener` implementation. Callbacks arrive on the core's `orbit-events` thread; we hop to
/// the main queue (FIFO, so ordering is preserved) and hand them to the MainActor model.
final class OrbitBridge: NodeListener, @unchecked Sendable {
    private let deliver: @MainActor (CoreEvent) -> Void

    init(deliver: @escaping @MainActor (CoreEvent) -> Void) { self.deliver = deliver }

    private func emit(_ e: CoreEvent) {
        let deliver = self.deliver
        DispatchQueue.main.async { MainActor.assumeIsolated { deliver(e) } }
    }

    func onDeviceAdded(device: DeviceInfo) { emit(.deviceAdded(device)) }
    func onDeviceChanged(device: DeviceInfo) { emit(.deviceChanged(device)) }
    func onDeviceRemoved(deviceId: String) { emit(.deviceRemoved(deviceId)) }
    func onPairRequest(request: PairRequest) { emit(.pairRequest(request)) }
    func onPairResult(result: PairResult) { emit(.pairResult(result)) }
    func onPacket(deviceId: String, packetType: String, bodyJson: String) {
        emit(.packet(deviceId: deviceId, type: packetType, body: bodyJson))
    }
    func onTransfer(transfer: TransferInfo) { emit(.transfer(transfer)) }
    func onPairingQrChanged(uri: String?) { emit(.qrChanged(uri)) }
    func onLog(level: LogLevel, message: String) {
        // Log straight away (file + os_log); also forward so the UI can show recent errors.
        switch level {
        case .error: Log.error("[core] \(message)")
        case .warn: Log.warn("[core] \(message)")
        case .info: Log.info("[core] \(message)")
        case .debug: Log.debug("[core] \(message)")
        }
        if level == .error || level == .warn { emit(.log(level, message)) }
    }
}

/// JSON helpers for packet bodies.
enum JSON {
    static func parse(_ s: String) -> [String: Any] {
        (try? JSONSerialization.jsonObject(with: Data(s.utf8))) as? [String: Any] ?? [:]
    }
    static func string(_ obj: [String: Any]) -> String {
        guard JSONSerialization.isValidJSONObject(obj),
              let d = try? JSONSerialization.data(withJSONObject: obj) else { return "{}" }
        return String(decoding: d, as: UTF8.self)
    }
}

extension Dictionary where Key == String, Value == Any {
    func str(_ k: String) -> String? { self[k] as? String }
    func num(_ k: String) -> Double? {
        if let n = self[k] as? NSNumber { return n.doubleValue }
        if let s = self[k] as? String { return Double(s) }
        return nil
    }
    func bool(_ k: String) -> Bool? { (self[k] as? NSNumber)?.boolValue }
}

/// Live frames (§6b) on the core's `orbit-frames` thread. Decodes JPEG off-main and coalesces
/// UI updates (latest wins) so a fast stream never floods the main queue.
final class FrameBridge: FrameListener, @unchecked Sendable {
    private let deliver: @MainActor (String, NSImage, CGSize) -> Void
    private let lock = NSLock()
    private var latest: (String, NSImage, CGSize)?
    private var scheduled = false

    init(deliver: @escaping @MainActor (String, NSImage, CGSize) -> Void) { self.deliver = deliver }

    func onFrame(deviceId: String, channel: UInt8, data: Data) {
        guard channel == 1, let (img, size) = PhoneController.decode(data) else { return }
        let schedule: Bool = lock.withLock {
            latest = (deviceId, img, size)
            if scheduled { return false }
            scheduled = true
            return true
        }
        guard schedule else { return }
        let deliver = self.deliver
        DispatchQueue.main.async {
            let f: (String, NSImage, CGSize)? = self.lock.withLock {
                let l = self.latest
                self.latest = nil
                self.scheduled = false
                return l
            }
            if let f { MainActor.assumeIsolated { deliver(f.0, f.1, f.2) } }
        }
    }
}

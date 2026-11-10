import AppKit
import CoreImage
import CoreMedia
import Observation
import OrbitCore
@preconcurrency import ScreenCaptureKit

/// Phone looks at the Mac: `screen.capture` → screenshot file (purpose "screenshot");
/// `screen.stream.start` → channel-1 JPEG frames via SCStream until `screen.stream.stop`.
/// Needs Screen Recording permission.
@MainActor @Observable
final class ScreenShareController {
    @ObservationIgnored weak var model: AppModel?
    var streamingTo: String?
    var permission = CGPreflightScreenCaptureAccess()

    @ObservationIgnored private var stream: SCStream?
    @ObservationIgnored private var output: FrameEncoder?

    func refreshPermission() { permission = CGPreflightScreenCaptureAccess() }

    func requestPermission() {
        permission = CGRequestScreenCaptureAccess()
        if !permission {
            NSWorkspace.shared.open(URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_ScreenCapture")!)
        }
    }

    private func checkPermission(_ deviceId: String) -> Bool {
        refreshPermission()
        if permission { return true }
        model?.toast("rectangle.dashed.badge.record", "Screen Recording needed", "Allow Orbit in Settings → Permissions so your phone can see this screen", .warning)
        Log.warn("screen request but Screen Recording permission missing")
        _ = CGRequestScreenCaptureAccess()
        return false
    }

    private func mainDisplay() async throws -> SCDisplay {
        let content = try await SCShareableContent.excludingDesktopWindows(false, onScreenWindowsOnly: true)
        guard let d = content.displays.first(where: { $0.displayID == CGMainDisplayID() }) ?? content.displays.first else {
            throw NSError(domain: "Orbit", code: 1, userInfo: [NSLocalizedDescriptionKey: "No display"])
        }
        return d
    }

    // MARK: Screenshot

    func capture(for deviceId: String) {
        guard let model else { return }
        guard checkPermission(deviceId) else {
            model.send(deviceId, "screen.stream.state", ["active": false, "error": "Screen Recording permission not granted on the Mac"])
            return
        }
        Task { @MainActor in
            do {
                let display = try await mainDisplay()
                let scale = NSScreen.main?.backingScaleFactor ?? 2
                let cfg = SCStreamConfiguration()
                cfg.width = Int(Double(display.width) * scale)
                cfg.height = Int(Double(display.height) * scale)
                cfg.showsCursor = true
                let filter = SCContentFilter(display: display, excludingWindows: [])
                let image = try await SCScreenshotManager.captureImage(contentFilter: filter, configuration: cfg)
                let f = DateFormatter()
                f.dateFormat = "yyyy-MM-dd 'at' HH.mm.ss"
                let url = FileManager.default.temporaryDirectory.appendingPathComponent("Mac Screenshot \(f.string(from: .now)).png")
                let rep = NSBitmapImageRep(cgImage: image)
                guard let png = rep.representation(using: .png, properties: [:]) else { throw NSError(domain: "Orbit", code: 2) }
                try png.write(to: url)
                _ = try model.node?.sendFileWithOptions(deviceId: deviceId, path: url.path, purpose: "screenshot", targetDir: nil)
                Log.info("screen.capture → sent \(url.lastPathComponent) (\(png.count) bytes)")
                model.toast("camera.viewfinder", "Screenshot sent to \(model.deviceName(deviceId))")
            } catch {
                Log.warn("screen.capture failed: \(error.localizedDescription)")
                model.toast("exclamationmark.triangle.fill", "Screenshot failed", error.localizedDescription, .danger)
            }
        }
    }

    // MARK: Live stream

    func startStream(for deviceId: String, body: [String: Any]) {
        guard let model, let node = model.node else { return }
        guard checkPermission(deviceId) else {
            model.send(deviceId, "screen.stream.state", ["active": false, "error": "Screen Recording permission not granted on the Mac"])
            return
        }
        stopStream(notify: false)
        let maxWidth = Int(body.num("maxWidth") ?? 1280)
        let fps = max(1, min(60, Int(body.num("fps") ?? 15)))
        let quality = max(10, min(100, body.num("quality") ?? 60)) / 100
        Task { @MainActor [weak self] in
            guard let self else { return }
            do {
                let display = try await mainDisplay()
                let scale = NSScreen.main?.backingScaleFactor ?? 2
                let nativeW = Double(display.width) * scale
                let w = Int(min(Double(max(160, maxWidth)), nativeW)) & ~1
                let h = Int(Double(w) * Double(display.height) / Double(display.width)) & ~1
                let cfg = SCStreamConfiguration()
                cfg.width = w
                cfg.height = h
                cfg.minimumFrameInterval = CMTime(value: 1, timescale: CMTimeScale(fps))
                cfg.pixelFormat = kCVPixelFormatType_32BGRA
                cfg.showsCursor = true
                cfg.queueDepth = 3
                let filter = SCContentFilter(display: display, excludingWindows: [])
                let enc = FrameEncoder(node: node, deviceId: deviceId, quality: quality)
                let s = SCStream(filter: filter, configuration: cfg, delegate: enc)
                try s.addStreamOutput(enc, type: .screen, sampleHandlerQueue: DispatchQueue(label: "dev.orbit.screen", qos: .userInteractive))
                try await s.startCapture()
                stream = s
                output = enc
                streamingTo = deviceId
                enc.onStop = { [weak self] err in
                    DispatchQueue.main.async { MainActor.assumeIsolated { self?.streamDied(err) } }
                }
                model.send(deviceId, "screen.stream.state", ["active": true])
                Log.info("screen stream → \(model.deviceName(deviceId)) \(w)x\(h) @\(fps)fps q\(Int(quality * 100))")
                model.toast("display", "\(model.deviceName(deviceId)) is viewing this screen", "\(w)×\(h) · \(fps) fps")
            } catch {
                Log.warn("screen stream failed: \(error.localizedDescription)")
                model.send(deviceId, "screen.stream.state", ["active": false, "error": error.localizedDescription])
            }
        }
    }

    private func streamDied(_ err: String?) {
        guard let dev = streamingTo else { return }
        stream = nil
        output = nil
        streamingTo = nil
        model?.send(dev, "screen.stream.state", err.map { ["active": false, "error": $0] } ?? ["active": false])
    }

    func stopStream(notify: Bool = true) {
        guard let s = stream else { return }
        let dev = streamingTo
        stream = nil
        output = nil
        streamingTo = nil
        Task { try? await s.stopCapture() }
        if notify, let dev { model?.send(dev, "screen.stream.state", ["active": false]) }
        Log.info("screen stream stopped")
    }
}

/// SCStream output: BGRA sample buffers → JPEG → `w u16 BE ‖ h u16 BE ‖ JPEG` on channel 1.
final class FrameEncoder: NSObject, SCStreamOutput, SCStreamDelegate, @unchecked Sendable {
    private let node: OrbitNode
    private let deviceId: String
    private let quality: Double
    private let ctx = CIContext(options: [.useSoftwareRenderer: false])
    private let cs = CGColorSpace(name: CGColorSpace.sRGB)!
    var onStop: (@Sendable (String?) -> Void)?

    init(node: OrbitNode, deviceId: String, quality: Double) {
        self.node = node
        self.deviceId = deviceId
        self.quality = quality
    }

    func stream(_ stream: SCStream, didOutputSampleBuffer sb: CMSampleBuffer, of type: SCStreamOutputType) {
        guard type == .screen, sb.isValid,
              let attachments = CMSampleBufferGetSampleAttachmentsArray(sb, createIfNecessary: false) as? [[SCStreamFrameInfo: Any]],
              let raw = attachments.first?[.status] as? Int, SCFrameStatus(rawValue: raw) == .complete,
              let px = CMSampleBufferGetImageBuffer(sb) else { return }
        let img = CIImage(cvPixelBuffer: px)
        let opts: [CIImageRepresentationOption: Any] = [CIImageRepresentationOption(rawValue: kCGImageDestinationLossyCompressionQuality as String): quality]
        guard let jpeg = ctx.jpegRepresentation(of: img, colorSpace: cs, options: opts) else { return }
        let w = UInt16(clamping: CVPixelBufferGetWidth(px)), h = UInt16(clamping: CVPixelBufferGetHeight(px))
        var data = Data(capacity: jpeg.count + 4)
        data.append(contentsOf: [UInt8(w >> 8), UInt8(w & 0xFF), UInt8(h >> 8), UInt8(h & 0xFF)])
        data.append(jpeg)
        do { try node.sendFrame(deviceId: deviceId, channel: 1, data: data) } catch {
            onStop?(describe(error))
            stream.stopCapture { _ in }
        }
    }

    func stream(_ stream: SCStream, didStopWithError error: Error) {
        onStop?(error.localizedDescription)
    }
}

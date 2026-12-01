import AppKit
import OrbitCore
import SwiftUI

/// Live phone screen — the reference's video-call screen: the stream in a big rounded card on a
/// primary frame, TopBar over the primary, a "● 11:45" live chip and a floating controls bar.
struct PhoneScreen: View {
    @Environment(AppModel.self) private var model
    @State private var startedAt: Date?

    var body: some View {
        let p = model.phone
        Group {
            if let d = model.primaryDevice, d.connected {
                HStack(alignment: .top, spacing: Theme.gap) {
                    stage(d)
                    VStack(spacing: Theme.gap) {
                        qualityCard
                        ScrollView(showsIndicators: false) {
                            // Inner padding keeps the card shadow from being clipped by the scroll view.
                            PhoneControlsCard(device: d, full: true).padding(22).card(.surface)
                                .padding(.horizontal, 14).padding(.bottom, 24)
                        }
                        .padding(.horizontal, -14)
                    }
                    .frame(width: 360)
                }
                .padding(.top, 22).padding(.horizontal, 28).padding(.bottom, 26)
                .onDisappear { if p.streaming { p.stopStream(d.id) } }
                .onAppear { model.send(d.id, "system.volume.request", [:]) }
            } else {
                ScreenScaffold(title: "Phone screen", subtitle: "See and control your phone from the Mac") {
                    EmptyView()
                } content: {
                    EmptyState(icon: "iphone.gen3", title: "Phone not connected",
                               text: "Connect your phone to see its screen live and control it with your mouse and keyboard.").card(.surface)
                }
            }
        }
        .onChange(of: p.streaming) { _, on in startedAt = on ? (startedAt ?? .now) : nil }
    }

    private var subtitle: String {
        let p = model.phone
        if p.streaming && p.fps > 0 { return "Live · \(Int(p.frameSize.width))×\(Int(p.frameSize.height)) · \(Int(p.fps.rounded())) fps" }
        if p.streaming { return "Waiting for the first frame…" }
        return "Click to tap · drag to swipe · type to enter text"
    }

    private func stage(_ d: DeviceInfo) -> some View {
        let p = model.phone
        return VStack(spacing: 14) {
            TopBar(title: d.name, subtitle: subtitle, onPrimary: true, back: { withAnimation(Theme.spring) { model.section = .orbit } }) {
                CircleButton(icon: "camera.viewfinder", size: 48, kind: .onPrimary, help: "Phone screenshot") { p.requestScreenshot(d.id) }
            }
            ZStack(alignment: .bottom) {
                LiveView(deviceId: d.id, startedAt: startedAt)
                    .padding(.bottom, 44)
                NavBar(deviceId: d.id)
            }
        }
        .padding(20)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(RoundedRectangle(cornerRadius: Theme.rXL, style: .continuous).fill(Theme.primary))
    }

    private var qualityCard: some View {
        let p = model.phone
        return VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text("Stream quality").type(.headline)
                Spacer()
                Text(p.streaming ? "Applies on restart" : "\(p.maxWidth) px").type(.caption).foregroundStyle(Theme.inkMuted)
            }
            SegmentPills(options: [(0, "Saver", "480p"), (1, "Balanced", "720p"), (2, "Sharp", "1080p")],
                         selection: Binding(get: { p.maxWidth <= 480 ? 0 : (p.maxWidth <= 720 ? 1 : 2) },
                                            set: { v in
                                                switch v {
                                                case 0: p.maxWidth = 480; p.quality = 45
                                                case 1: p.maxWidth = 720; p.quality = 60
                                                default: p.maxWidth = 1080; p.quality = 75
                                                }
                                            }), height: 60)
        }
        .padding(20)
        .card(.surface)
    }
}

struct LiveView: View {
    @Environment(AppModel.self) private var model
    let deviceId: String
    var startedAt: Date?

    var body: some View {
        let p = model.phone
        GeometryReader { geo in
            let aspect = p.frameSize.width > 0 ? p.frameSize.width / p.frameSize.height : 9.0 / 19.5
            let h = geo.size.height
            let w = min(geo.size.width, h * aspect)
            let hh = w / aspect
            ZStack(alignment: .topLeading) {
                RoundedRectangle(cornerRadius: Theme.rXL, style: .continuous)
                    .fill(Color.hex(0x1B1E2A))
                if let img = p.frame, p.streaming, p.frameDevice == deviceId {
                    ZStack {
                        Image(nsImage: img).resizable().interpolation(.medium).aspectRatio(contentMode: .fit)
                        RemoteSurface(deviceId: deviceId, phone: p)
                    }
                    .frame(width: w, height: hh)
                    .clipShape(RoundedRectangle(cornerRadius: Theme.rXL, style: .continuous))
                } else {
                    VStack(spacing: 16) {
                        IconCircle(icon: "iphone.gen3", size: 72, fill: .white.opacity(0.12), tint: .white)
                        Text(p.streaming ? "Connecting…" : "Live view is off").type(.headline).foregroundStyle(.white)
                        if let e = p.streamError {
                            Text(e).type(.caption).foregroundStyle(.white.opacity(0.65)).multilineTextAlignment(.center).padding(.horizontal, 20)
                        }
                        if !p.streaming {
                            Button { p.startStream(deviceId) } label: { Label("Start", systemImage: "play") }
                                .buttonStyle(.pill(.onPrimary))
                        } else {
                            ProgressView().controlSize(.small).tint(.white)
                        }
                    }
                    .frame(width: w, height: hh)
                }
                if p.streaming {
                    LiveChip(since: startedAt).padding(16)
                }
            }
            .frame(width: w, height: hh)
            .frame(width: geo.size.width, height: geo.size.height)
        }
    }
}

/// "● 01:23" white pill.
struct LiveChip: View {
    @Environment(AppModel.self) private var model
    let since: Date?
    var body: some View {
        TimelineView(.animation(minimumInterval: 1, paused: !model.windowVisible)) { ctx in
            let s = Int(ctx.date.timeIntervalSince(since ?? ctx.date))
            HStack(spacing: 7) {
                Circle().fill(Theme.danger).frame(width: 8, height: 8)
                Text(String(format: "%02d:%02d", s / 60, s % 60)).font(.outfit(13, .semibold)).monospacedDigit()
            }
            .foregroundStyle(Theme.onPrimaryIcon)
            .padding(.horizontal, 12).frame(height: 32)
            .background(Capsule().fill(Color.white))
        }
    }
}

/// Mouse/keyboard → remote.* (click = tap, hold = long press, drag = swipe, wheel = scroll, keys = text).
struct RemoteSurface: NSViewRepresentable {
    let deviceId: String
    let phone: PhoneController

    func makeNSView(context: Context) -> SurfaceView {
        let v = SurfaceView()
        v.deviceId = deviceId
        v.phone = phone
        return v
    }
    func updateNSView(_ v: SurfaceView, context: Context) {
        v.deviceId = deviceId
        v.phone = phone
    }

    final class SurfaceView: NSView {
        var deviceId = ""
        var phone: PhoneController?
        private var downAt: Date?
        private var downPoint: CGPoint = .zero
        private var scrollAcc = CGSize.zero
        private var lastScroll = Date.distantPast

        override var acceptsFirstResponder: Bool { true }
        override var isFlipped: Bool { true }

        private func norm(_ e: NSEvent) -> CGPoint {
            let p = convert(e.locationInWindow, from: nil)
            return CGPoint(x: max(0, min(1, p.x / max(1, bounds.width))), y: max(0, min(1, p.y / max(1, bounds.height))))
        }

        override func resetCursorRects() { addCursorRect(bounds, cursor: .pointingHand) }

        override func mouseDown(with e: NSEvent) {
            window?.makeFirstResponder(self)
            downAt = Date()
            downPoint = norm(e)
        }

        override func mouseUp(with e: NSEvent) {
            guard let t0 = downAt else { return }
            downAt = nil
            let p = norm(e)
            let dist = hypot((p.x - downPoint.x) * bounds.width, (p.y - downPoint.y) * bounds.height)
            let ms = Int(Date().timeIntervalSince(t0) * 1000)
            MainActor.assumeIsolated {
                if dist < 8 {
                    if ms > 550 { phone?.longPress(deviceId, downPoint) } else { phone?.tap(deviceId, downPoint) }
                } else {
                    phone?.swipe(deviceId, from: downPoint, to: p, ms: ms)
                }
            }
        }

        override func rightMouseDown(with e: NSEvent) {
            MainActor.assumeIsolated { phone?.key(deviceId, "back") }
        }

        override func scrollWheel(with e: NSEvent) {
            scrollAcc.width += e.scrollingDeltaX
            scrollAcc.height += e.scrollingDeltaY
            guard Date().timeIntervalSince(lastScroll) > 0.08 else { return }
            lastScroll = Date()
            let p = norm(e)
            let d = scrollAcc
            scrollAcc = .zero
            MainActor.assumeIsolated { phone?.scroll(deviceId, at: p, dx: -d.width, dy: -d.height) }
        }

        override func keyDown(with e: NSEvent) {
            MainActor.assumeIsolated {
                switch e.keyCode {
                case 53: phone?.key(deviceId, "back")                // esc
                case 51, 117: phone?.key(deviceId, "backspace")      // delete / forward delete
                case 36, 76: phone?.key(deviceId, "enter")           // return / keypad enter
                default:
                    if let c = e.characters, !c.isEmpty, !e.modifierFlags.contains(.command) { phone?.text(deviceId, c) }
                    else { super.keyDown(with: e) }
                }
            }
        }
    }
}

/// Floating controls bar over the stage.
struct NavBar: View {
    @Environment(AppModel.self) private var model
    let deviceId: String

    var body: some View {
        let p = model.phone
        HStack(spacing: 6) {
            nav("chevron.backward", "Back") { p.key(deviceId, "back") }
            nav("circle", "Home") { p.key(deviceId, "home") }
            nav("square.on.square", "Recents") { p.key(deviceId, "recents") }
            divider
            nav("bell", "Notifications") { p.key(deviceId, "notifications") }
            nav("switch.2", "Quick settings") { p.key(deviceId, "quicksettings") }
            divider
            nav("speaker.minus", "Volume down") { p.key(deviceId, "volume_down") }
            nav("speaker.plus", "Volume up") { p.key(deviceId, "volume_up") }
            divider
            nav("camera.viewfinder", "Screenshot on phone") { p.key(deviceId, "screenshot") }
            nav("lock", "Lock") { p.key(deviceId, "lock") }
            CircleButton(icon: p.streaming ? "stop.fill" : "play.fill", size: 48, kind: p.streaming ? .danger : .primary,
                         help: p.streaming ? "Stop live view" : "Start live view") {
                p.streaming ? p.stopStream(deviceId) : p.startStream(deviceId)
            }
            .padding(.leading, 4)
        }
        .padding(6)
        .background(Capsule().fill(Theme.surfaceRaised))
        .shadow(color: .black.opacity(0.15), radius: 16, y: 6)
        .fixedSize()
    }

    private var divider: some View { Rectangle().fill(Theme.surfaceSunken).frame(width: 1, height: 24) }

    private func nav(_ icon: String, _ help: String, _ action: @escaping () -> Void) -> some View {
        CircleButton(icon: icon, size: 42, kind: .clear, help: help, action: action)
    }
}

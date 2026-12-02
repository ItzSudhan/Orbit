import AppKit
import OrbitCore
import SwiftUI

/// Live phone screen: the stream on a primary stage card, as large as the window allows, with the
/// TopBar (and "● 11:45" live chip) above it and the nav keys as a rail beside it, so nothing
/// covers the phone's screen. The right panel (stream settings + phone controls) can be hidden.
struct PhoneScreen: View {
    @Environment(AppModel.self) private var model
    @AppStorage("orbit.phoneScreen.showPanel") private var showPanel = true

    var body: some View {
        let p = model.phone
        Group {
            if let d = model.primaryDevice, d.connected {
                HStack(alignment: .top, spacing: Theme.gap) {
                    stage(d)
                    if showPanel {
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
                    .transition(.move(edge: .trailing).combined(with: .opacity))
                    }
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
    }

    private var subtitle: String {
        let p = model.phone
        if p.streaming && p.fps > 0 { return "\(Int(p.frameSize.width))×\(Int(p.frameSize.height)) · \(Int(p.fps.rounded())) fps" }
        if p.streaming { return "Waiting for the first frame…" }
        return "Click to tap · drag to swipe · type to enter text"
    }

    private func stage(_ d: DeviceInfo) -> some View {
        let p = model.phone
        return VStack(spacing: 16) {
            TopBar(title: d.name, subtitle: subtitle, onPrimary: true, back: { withAnimation(Theme.spring) { model.section = .orbit } }) {
                if p.streaming { LiveChip(since: p.streamStartedAt) }
                CircleButton(icon: "camera.viewfinder", size: 48, kind: .onPrimary, help: "Phone screenshot") { p.requestScreenshot(d.id) }
                CircleButton(icon: showPanel ? "sidebar.trailing" : "sidebar.right", size: 48, kind: .onPrimary,
                             help: showPanel ? "Hide side panel" : "Show side panel") {
                    withAnimation(Theme.spring) { showPanel.toggle() }
                }
            }
            LiveView(deviceId: d.id)
        }
        .padding(20)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(RoundedRectangle(cornerRadius: Theme.rXL, style: .continuous).fill(Theme.primary))
    }

    /// Stream settings. Changes apply to a running stream instantly (`screen.stream.config`).
    private var qualityCard: some View {
        @Bindable var p = model.phone
        return VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .firstTextBaseline) {
                Text("Stream").type(.headline)
                Spacer()
                Text(p.streaming ? "Changes apply instantly" : "Used when live view starts").type(.caption).foregroundStyle(Theme.inkMuted)
            }
            setting("Resolution", p.streamWidth == 0 ? "Native" : "\(p.streamWidth) px wide") {
                SegmentSwitch(options: PhoneController.widthOptions.map { ($0.value, $0.label) }, selection: $p.streamWidth)
            }
            setting("Frame rate", p.streaming && p.fps > 0 ? "\(Int(p.fps.rounded())) of \(p.streamFps) fps" : "\(p.streamFps) fps") {
                SegmentSwitch(options: PhoneController.fpsOptions.map { ($0, "\($0)") }, selection: $p.streamFps)
            }
            setting("Image quality", "\(p.streamQuality)%") {
                PillSlider(value: Double(p.streamQuality - 10) / 85 * 100) { p.streamQuality = 10 + Int(($0 / 100 * 85).rounded()) }
            }
        }
        .padding(20)
        .card(.surface)
    }

    private func setting<C: View>(_ title: String, _ value: String, @ViewBuilder _ control: () -> C) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text(title).type(.label).foregroundStyle(Theme.ink)
                Spacer()
                Text(value).type(.caption).foregroundStyle(Theme.inkMuted).monospacedDigit()
            }
            control()
        }
    }
}

/// The stream, sized to fill the available height (or width for a landscape phone), with the
/// nav-keys rail beside it. Nothing is drawn on top of the video.
struct LiveView: View {
    @Environment(AppModel.self) private var model
    let deviceId: String

    private static let corner: CGFloat = 24
    private static let gap: CGFloat = 16

    var body: some View {
        let p = model.phone
        GeometryReader { geo in
            let aspect = p.frameSize.width > 0 ? p.frameSize.width / p.frameSize.height : 9.0 / 19.5
            let s = NavBar.buttonSize(forHeight: geo.size.height)
            let railW = NavBar.width(buttonSize: s)
            let h = geo.size.height
            let w = max(1, min(geo.size.width - railW - Self.gap, h * aspect))
            let hh = w / aspect
            HStack(spacing: Self.gap) {
                screen(p, w: w, hh: hh)
                NavBar(deviceId: deviceId, size: s)
            }
            .frame(width: geo.size.width, height: geo.size.height)
        }
    }

    private func screen(_ p: PhoneController, w: CGFloat, hh: CGFloat) -> some View {
            ZStack(alignment: .topLeading) {
                RoundedRectangle(cornerRadius: Self.corner, style: .continuous)
                    .fill(Color.hex(0x1B1E2A))
                if let img = p.frame, p.streaming, p.frameDevice == deviceId {
                    ZStack {
                        Image(nsImage: img).resizable().interpolation(.medium).aspectRatio(contentMode: .fit)
                        RemoteSurface(deviceId: deviceId, phone: p)
                    }
                    .frame(width: w, height: hh)
                    .clipShape(RoundedRectangle(cornerRadius: Self.corner, style: .continuous))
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
            }
            .frame(width: w, height: hh)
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

/// Vertical controls rail beside the stream. Buttons shrink to fit short windows.
struct NavBar: View {
    @Environment(AppModel.self) private var model
    let deviceId: String
    var size: CGFloat = 42

    private static let spacing: CGFloat = 4
    private static let pad: CGFloat = 6

    /// Largest button size (28…42) for which the whole rail fits `height`.
    static func buttonSize(forHeight height: CGFloat) -> CGFloat {
        // 10 nav buttons + the stop button (size + 6) + 3 dividers (1 pt) + 13 gaps + padding.
        let fixed = 6 + 3 + 13 * spacing + 2 * pad
        return max(28, min(42, ((height - fixed) / 11).rounded(.down)))
    }
    static func width(buttonSize s: CGFloat) -> CGFloat { s + 6 + 2 * pad }

    var body: some View {
        let p = model.phone
        VStack(spacing: Self.spacing) {
            nav("chevron.backward", "Back") { p.key(deviceId, "back") }
            nav("circle", "Home") { p.key(deviceId, "home") }
            nav("square.on.square", "Recents") { p.key(deviceId, "recents") }
            divider
            nav("bell", "Notifications") { p.key(deviceId, "notifications") }
            nav("switch.2", "Quick settings") { p.key(deviceId, "quicksettings") }
            divider
            nav("speaker.plus", "Volume up") { p.key(deviceId, "volume_up") }
            nav("speaker.minus", "Volume down") { p.key(deviceId, "volume_down") }
            divider
            nav("camera.viewfinder", "Screenshot on phone") { p.key(deviceId, "screenshot") }
            nav("lock", "Lock") { p.key(deviceId, "lock") }
            CircleButton(icon: p.streaming ? "stop.fill" : "play.fill", size: size + 6, kind: p.streaming ? .danger : .primary,
                         help: p.streaming ? "Stop live view" : "Start live view") {
                p.streaming ? p.stopStream(deviceId) : p.startStream(deviceId)
            }
        }
        .padding(Self.pad)
        .background(Capsule().fill(Theme.surfaceRaised))
        .shadow(color: .black.opacity(0.15), radius: 16, y: 6)
        .fixedSize()
    }

    private var divider: some View { Rectangle().fill(Theme.surfaceSunken).frame(width: size * 0.55, height: 1) }

    private func nav(_ icon: String, _ help: String, _ action: @escaping () -> Void) -> some View {
        CircleButton(icon: icon, size: size, kind: .clear, help: help, action: action)
    }
}

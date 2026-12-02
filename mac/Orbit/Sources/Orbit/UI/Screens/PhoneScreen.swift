import AppKit
import OrbitCore
import SwiftUI

/// Live phone screen. The stream is drawn as large as the page allows with nothing on top of it:
/// the title, live indicator and stats sit in the bar above, the nav keys in a plain rail beside it,
/// and stream + phone settings in a hideable side panel separated by a hairline.
struct PhoneScreen: View {
    @Environment(AppModel.self) private var model
    @AppStorage("orbit.phoneScreen.showPanel") private var showPanel = true

    var body: some View {
        let p = model.phone
        Group {
            if let d = model.primaryDevice, d.connected {
                HStack(spacing: 0) {
                    VStack(spacing: 0) {
                        bar(d).padding(.horizontal, 32).padding(.top, 30).padding(.bottom, 8)
                        LiveView(deviceId: d.id)
                            .padding(.horizontal, 32).padding(.top, 16).padding(.bottom, 28)
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    if showPanel {
                        Hairline(vertical: true)
                        PhoneSettingsPanel(device: d)
                            .frame(width: 330)
                            .transition(.move(edge: .trailing).combined(with: .opacity))
                    }
                }
                .onDisappear { if p.streaming { p.stopStream(d.id) } }
                .onAppear { model.send(d.id, "system.volume.request", [:]) }
            } else {
                Page(title: "Phone screen", subtitle: "See and control your phone from the Mac") {
                    EmptyView()
                } content: {
                    EmptyState(icon: "iphone.gen3", title: "Phone not connected",
                               text: "Connect your phone to see its screen live and control it with your mouse and keyboard.")
                }
            }
        }
    }

    private var stats: String {
        let p = model.phone
        if p.streaming && p.fps > 0 { return "\(Int(p.frameSize.width))×\(Int(p.frameSize.height)) · \(Int(p.fps.rounded())) fps" }
        if p.streaming { return "Waiting for the first frame…" }
        return "Click to tap · drag to swipe · type to enter text"
    }

    private func bar(_ d: DeviceInfo) -> some View {
        let p = model.phone
        return HStack(alignment: .center, spacing: 10) {
            VStack(alignment: .leading, spacing: 3) {
                HStack(alignment: .firstTextBaseline, spacing: 14) {
                    Text(d.name).type(.title1).foregroundStyle(Theme.ink).lineLimit(1)
                    if p.streaming { LiveChip(since: p.streamStartedAt) }
                }
                Text(stats).type(.caption).foregroundStyle(Theme.inkMuted).monospacedDigit().lineLimit(1)
            }
            Spacer(minLength: 16)
            CircleButton(icon: "camera.viewfinder", size: 36, help: "Phone screenshot") { p.requestScreenshot(d.id) }
            Button {
                p.streaming ? p.stopStream(d.id) : p.startStream(d.id)
            } label: {
                Label(p.streaming ? "Stop" : "Start", systemImage: p.streaming ? "stop.fill" : "play.fill")
            }
            .buttonStyle(.pill(p.streaming ? .secondary : .primary))
            .help(p.streaming ? "Stop live view" : "Start live view")
            CircleButton(icon: "sidebar.trailing", size: 36, tint: showPanel ? Theme.primary : Theme.ink,
                         help: showPanel ? "Hide settings panel" : "Show settings panel") {
                withAnimation(Theme.spring) { showPanel.toggle() }
            }
        }
    }
}

/// Stream and phone settings, flat: labelled choices and sliders separated by hairlines.
struct PhoneSettingsPanel: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo
    @State private var quality: Double?

    var body: some View {
        @Bindable var p = model.phone
        ScrollView(showsIndicators: false) {
            VStack(alignment: .leading, spacing: 0) {
                Text("Stream").type(.title2).foregroundStyle(Theme.ink)
                Text(p.streaming ? "Changes apply instantly" : "Used when live view starts").type(.caption).foregroundStyle(Theme.inkMuted)
                    .padding(.top, 2)
                setting("Resolution", value: p.streamWidth == 0 ? "Native" : "\(p.streamWidth) px wide") {
                    ChoicePicker(options: PhoneController.widthOptions.map { ($0.value, $0.label) }, selection: $p.streamWidth)
                }
                .padding(.top, 22)
                setting("Frame rate", value: p.streaming && p.fps > 0 ? "\(Int(p.fps.rounded())) of \(p.streamFps) fps" : "\(p.streamFps) fps") {
                    ChoicePicker(options: PhoneController.fpsOptions.map { ($0, "\($0)") }, selection: $p.streamFps)
                }
                .padding(.top, 20)
                setting("Image quality", value: "\(Int(quality ?? Double(p.streamQuality)))%") {
                    FlatSlider(value: Double(p.streamQuality), range: 10...95, onChange: { quality = $0 }) {
                        p.streamQuality = Int($0)
                        quality = nil
                    }
                    .padding(.top, 2)
                    HStack {
                        Text("Smaller").type(.small); Spacer(); Text("Sharper").type(.small)
                    }
                    .foregroundStyle(Theme.inkFaint)
                }
                .padding(.top, 20)

                Hairline().padding(.vertical, 28)

                Text("Phone").type(.title2).foregroundStyle(Theme.ink).padding(.bottom, 18)
                PhoneControls(device: device, full: true)
            }
            .padding(.horizontal, 28).padding(.top, 34).padding(.bottom, 32)
        }
    }

    private func setting<C: View>(_ label: String, value: String, @ViewBuilder _ content: () -> C) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .firstTextBaseline) {
                Text(label).type(.label).foregroundStyle(Theme.ink)
                Spacer()
                Text(value).type(.caption).foregroundStyle(Theme.inkMuted).monospacedDigit()
            }
            content()
        }
    }
}

/// The stream, sized to fill the available height (or width for a landscape phone), with the
/// nav rail next to it. Nothing is drawn on top of the video.
struct LiveView: View {
    @Environment(AppModel.self) private var model
    let deviceId: String

    private static let corner: CGFloat = 22
    private static let gap: CGFloat = 20
    static let frameColor = Color.hex(0x0D0F15)

    var body: some View {
        let p = model.phone
        GeometryReader { geo in
            let aspect = p.frameSize.width > 0 ? p.frameSize.width / p.frameSize.height : 9.0 / 19.5
            let s = NavBar.buttonSize(forHeight: geo.size.height)
            let railW = s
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
        ZStack {
            RoundedRectangle(cornerRadius: Self.corner, style: .continuous).fill(Self.frameColor)
            if let img = p.frame, p.streaming, p.frameDevice == deviceId {
                ZStack {
                    Image(nsImage: img).resizable().interpolation(.medium).aspectRatio(contentMode: .fit)
                    RemoteSurface(deviceId: deviceId, phone: p)
                }
                .frame(width: w, height: hh)
                .clipShape(RoundedRectangle(cornerRadius: Self.corner, style: .continuous))
            } else {
                VStack(spacing: 14) {
                    Image(systemName: "iphone.gen3").font(.system(size: 34, weight: .ultraLight)).foregroundStyle(.white.opacity(0.7))
                    Text(p.streaming ? "Connecting…" : "Live view is off").type(.headline).foregroundStyle(.white)
                    if let e = p.streamError {
                        Text(e).type(.caption).foregroundStyle(.white.opacity(0.6)).multilineTextAlignment(.center).padding(.horizontal, 20)
                    }
                    if !p.streaming {
                        Button { p.startStream(deviceId) } label: { Label("Start", systemImage: "play.fill") }
                            .buttonStyle(.pill(.primary))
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

/// "● LIVE 01:23" inline indicator (no fill).
struct LiveChip: View {
    @Environment(AppModel.self) private var model
    let since: Date?
    var body: some View {
        TimelineView(.animation(minimumInterval: 1, paused: !model.windowVisible)) { ctx in
            let s = Int(ctx.date.timeIntervalSince(since ?? ctx.date))
            HStack(spacing: 7) {
                StatusDot(color: Theme.danger, pulsing: model.windowVisible, size: 8)
                Text("LIVE").font(.outfit(12, .semibold)).tracking(0.6).foregroundStyle(Theme.danger)
                Text(String(format: "%02d:%02d", s / 60, s % 60)).font(.outfit(13, .medium)).monospacedDigit()
                    .foregroundStyle(Theme.inkMuted)
            }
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

/// Vertical rail of plain nav keys beside the stream. Buttons shrink to fit short windows.
struct NavBar: View {
    @Environment(AppModel.self) private var model
    let deviceId: String
    var size: CGFloat = 40

    private static let spacing: CGFloat = 4

    /// Largest button size (28…40) for which the whole rail fits `height`.
    static func buttonSize(forHeight height: CGFloat) -> CGFloat {
        // 10 buttons + 3 dividers (1 pt + 2×8 padding) + 12 gaps.
        let fixed = 3 * 17 + 12 * spacing
        return max(28, min(40, ((height - fixed) / 10).rounded(.down)))
    }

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
        }
        .fixedSize()
    }

    private var divider: some View { Hairline().frame(width: size * 0.5).padding(.vertical, 8) }

    private func nav(_ icon: String, _ help: String, _ action: @escaping () -> Void) -> some View {
        CircleButton(icon: icon, size: size, help: help, action: action)
    }
}

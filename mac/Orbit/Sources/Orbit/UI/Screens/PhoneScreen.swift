import AppKit
import OrbitCore
import SwiftUI

struct PhoneScreen: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let p = model.phone
        VStack(alignment: .leading, spacing: 16) {
            HStack(alignment: .bottom) {
                SectionHeader(title: "Phone screen", subtitle: subtitle)
                Spacer()
                if let d = model.primaryDevice, d.connected {
                    Button { p.requestScreenshot(d.id) } label: { Label("Phone screenshot", systemImage: "camera.viewfinder") }
                        .buttonStyle(OrbitButtonStyle())
                    Button { p.streaming ? p.stopStream(d.id) : p.startStream(d.id) } label: {
                        Label(p.streaming ? "Stop live view" : "Start live view", systemImage: p.streaming ? "stop.fill" : "play.fill")
                    }
                    .buttonStyle(OrbitButtonStyle(tint: p.streaming ? Theme.red : Theme.periwinkle, prominent: true))
                }
            }
            if let d = model.primaryDevice, d.connected {
                HStack(alignment: .top, spacing: 18) {
                    VStack(spacing: 14) {
                        LiveView(deviceId: d.id)
                        NavBar(deviceId: d.id)
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    PhoneControlsPanel(device: d)
                        .frame(width: 330)
                }
                .onDisappear { if p.streaming { p.stopStream(d.id) } }
            } else {
                EmptyState(icon: "iphone.gen3.slash", title: "Phone not connected", text: "Connect your phone to see its screen live and control it with your mouse and keyboard.")
            }
        }
        .padding(.horizontal, 30).padding(.top, 10).padding(.bottom, 22)
    }

    private var subtitle: String {
        let p = model.phone
        if p.streaming && p.fps > 0 { return "Live · \(Int(p.frameSize.width))×\(Int(p.frameSize.height)) · \(Int(p.fps.rounded())) fps — click to tap, drag to swipe, type to enter text" }
        if p.streaming { return "Waiting for the first frame…" }
        return "See and control your phone from the Mac"
    }
}

struct LiveView: View {
    @Environment(AppModel.self) private var model
    let deviceId: String

    var body: some View {
        let p = model.phone
        GeometryReader { geo in
            let aspect = p.frameSize.width > 0 ? p.frameSize.width / p.frameSize.height : 9.0 / 19.5
            let h = geo.size.height
            let w = min(geo.size.width, h * aspect)
            let hh = w / aspect
            ZStack {
                RoundedRectangle(cornerRadius: 34, style: .continuous)
                    .fill(Color(nsColor: NSColor(hex: 0x16182B)))
                    .frame(width: w + 18, height: hh + 18)
                    .shadow(color: Color.cardShadow.opacity(2), radius: 30, y: 16)
                if let img = p.frame, p.streaming || p.frameDevice == deviceId {
                    ZStack {
                        Image(nsImage: img).resizable().interpolation(.medium).aspectRatio(contentMode: .fit)
                        RemoteSurface(deviceId: deviceId, phone: p)
                    }
                    .frame(width: w, height: hh)
                    .clipShape(RoundedRectangle(cornerRadius: 26, style: .continuous))
                    .opacity(p.streaming ? 1 : 0.5)
                } else {
                    VStack(spacing: 14) {
                        Image(systemName: "iphone.gen3.radiowaves.left.and.right").font(.system(size: 44, weight: .light)).foregroundStyle(.white.opacity(0.85))
                        Text(p.streaming ? "Connecting…" : "Live view is off").font(.system(size: 14, weight: .semibold)).foregroundStyle(.white)
                        if let e = p.streamError { Text(e).font(.system(size: 11)).foregroundStyle(.white.opacity(0.6)).multilineTextAlignment(.center).padding(.horizontal) }
                        if !p.streaming {
                            Button { p.startStream(deviceId) } label: { Label("Start", systemImage: "play.fill") }
                                .buttonStyle(OrbitButtonStyle(prominent: true))
                        } else { ProgressView().controlSize(.small).tint(.white) }
                    }
                    .frame(width: w, height: hh)
                }
            }
            .frame(width: geo.size.width, height: geo.size.height)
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

struct NavBar: View {
    @Environment(AppModel.self) private var model
    let deviceId: String

    var body: some View {
        let p = model.phone
        HStack(spacing: 10) {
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
        }
        .padding(.horizontal, 16).padding(.vertical, 10)
        .tile(22)
        .fixedSize()
    }

    private var divider: some View { Rectangle().fill(Color.fg.opacity(0.12)).frame(width: 1, height: 22) }

    private func nav(_ icon: String, _ help: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: icon).font(.system(size: 15, weight: .semibold)).foregroundStyle(Color.fg.opacity(0.75))
                .frame(width: 34, height: 34).contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle())
        .help(help)
    }
}

/// Volume, ringer, DND, camera, power — reused in the Phone screen and the actions sheet.
struct PhoneControlsPanel: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo

    var body: some View {
        let p = model.phone
        let st = p.status[device.id] ?? PhoneStatus()
        ScrollView(showsIndicators: false) {
            VStack(alignment: .leading, spacing: 16) {
                HStack {
                    Text("Phone controls").font(.system(size: 16, weight: .bold)).foregroundStyle(Color.fg)
                    Spacer()
                    ConnectivityBadge(status: st)
                }
                VStack(alignment: .leading, spacing: 8) {
                    Label("Volume", systemImage: "speaker.wave.2.fill").font(.system(size: 12, weight: .semibold)).foregroundStyle(Color.fg.opacity(0.6))
                    HStack {
                        Button { p.setMuted(device.id, !st.muted) } label: {
                            Image(systemName: st.muted ? "speaker.slash.fill" : "speaker.fill").foregroundStyle(st.muted ? Theme.red : Color.fg.opacity(0.6))
                        }.buttonStyle(.plain)
                        PhoneVolumeSlider(value: Double(st.volume ?? 50)) { p.setVolume(device.id, Int($0)) }
                        Text(st.volume.map { "\($0)" } ?? "—").font(.system(size: 12, weight: .semibold, design: .monospaced)).foregroundStyle(Color.fg.opacity(0.7)).frame(width: 28)
                    }
                }
                VStack(alignment: .leading, spacing: 8) {
                    Label("Ringer", systemImage: "bell.fill").font(.system(size: 12, weight: .semibold)).foregroundStyle(Color.fg.opacity(0.6))
                    Picker("", selection: Binding(get: { st.ringer ?? "normal" }, set: { p.setRinger(device.id, $0) })) {
                        Label("Normal", systemImage: "bell").tag("normal")
                        Label("Vibrate", systemImage: "iphone.radiowaves.left.and.right").tag("vibrate")
                        Label("Silent", systemImage: "bell.slash").tag("silent")
                    }
                    .pickerStyle(.segmented).labelsHidden()
                }
                Toggle(isOn: Binding(get: { st.dnd ?? false }, set: { p.setDnd(device.id, $0) })) {
                    Label("Do Not Disturb", systemImage: "moon.fill").font(.system(size: 13, weight: .medium)).foregroundStyle(Color.fg)
                }
                .toggleStyle(.switch).tint(Theme.periwinkle)

                Text("Camera").font(.system(size: 12, weight: .semibold)).foregroundStyle(Color.fg.opacity(0.6))
                HStack(spacing: 10) {
                    ActionTile(icon: "camera.fill", title: "Back camera", tint: Theme.cyan) { p.takePhoto(device.id, front: false) }
                    ActionTile(icon: "person.crop.square", title: "Selfie", tint: Theme.pink) { p.takePhoto(device.id, front: true) }
                }
                Text("Power").font(.system(size: 12, weight: .semibold)).foregroundStyle(Color.fg.opacity(0.6))
                HStack(spacing: 10) {
                    ActionTile(icon: "lock.fill", title: "Lock phone", tint: Theme.violet) { p.power(device.id, "lock") }
                    ActionTile(icon: "power", title: "Power menu", tint: Theme.red) { p.power(device.id, "powermenu") }
                    ActionTile(icon: "bell.and.waves.left.and.right", title: "Ring", tint: Theme.amber) { model.findPhone(device.id) }
                }
                if !st.info.isEmpty { SystemInfoCard(info: st.info) }
            }
            .padding(20)
        }
        .glass(26)
        .onAppear { model.send(device.id, "system.volume.request", [:]); model.send(device.id, "system.info.request", [:]) }
    }
}

struct PhoneVolumeSlider: View {
    let value: Double
    let set: (Double) -> Void
    @State private var local: Double?
    var body: some View {
        Slider(value: Binding(get: { local ?? value }, set: { local = $0 }), in: 0...100) { editing in
            if !editing, let l = local { set(l.rounded()); local = nil }
        }
        .tint(Theme.periwinkle)
    }
}

struct ConnectivityBadge: View {
    let status: PhoneStatus
    var body: some View {
        if status.network != nil || status.signal != nil {
            HStack(spacing: 6) {
                SignalBars(level: status.signal ?? 0)
                Text(networkLabel).font(.system(size: 11, weight: .bold)).foregroundStyle(Color.fg.opacity(0.75))
                if let c = status.carrier, !c.isEmpty { Text(c).font(.system(size: 11)).foregroundStyle(Color.fg.opacity(0.5)).lineLimit(1) }
            }
            .padding(.horizontal, 10).padding(.vertical, 5)
            .background(Capsule().fill(Color.inset))
        }
    }
    private var networkLabel: String {
        switch status.network ?? "" {
        case "wifi": "Wi-Fi"
        case "5g": "5G"
        case "lte": "LTE"
        case "3g": "3G"
        case "none": "No service"
        default: (status.network ?? "").uppercased()
        }
    }
}

struct SignalBars: View {
    let level: Int
    var body: some View {
        HStack(alignment: .bottom, spacing: 2) {
            ForEach(0..<4) { i in
                RoundedRectangle(cornerRadius: 1).fill(i < level ? Theme.mint : Color.fg.opacity(0.18))
                    .frame(width: 3, height: CGFloat(4 + i * 3))
            }
        }
    }
}

struct SystemInfoCard: View {
    let info: [String: String]
    var body: some View {
        let order = ["Model", "OS", "CPU", "CPU load", "Memory", "Storage", "Uptime"]
        VStack(alignment: .leading, spacing: 8) {
            Text("System").font(.system(size: 12, weight: .semibold)).foregroundStyle(Color.fg.opacity(0.6))
            ForEach(order.filter { info[$0] != nil }, id: \.self) { k in
                HStack {
                    Text(k).font(.system(size: 12)).foregroundStyle(Color.fg.opacity(0.5))
                    Spacer()
                    Text(info[k] ?? "").font(.system(size: 12, weight: .semibold)).foregroundStyle(Color.fg).lineLimit(1).truncationMode(.middle)
                }
            }
        }
        .padding(14)
        .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(Color.inset))
    }
}

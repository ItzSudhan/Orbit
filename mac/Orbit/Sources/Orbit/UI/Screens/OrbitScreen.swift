import OrbitCore
import SwiftUI
import UniformTypeIdentifiers

struct OrbitScreen: View {
    @Environment(AppModel.self) private var model
    @State private var showConnect = false
    @State private var address = ""

    var body: some View {
        HStack(spacing: 18) {
            VStack(alignment: .leading, spacing: 0) {
                header.padding(.leading, 30).padding(.trailing, 6).padding(.top, 8)
                OrbitHero(paused: !model.windowVisible)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                StatusBar().padding(.leading, 12).padding(.bottom, 22)
            }
            DeviceInspector()
                .frame(width: 400)
                .padding(.top, 2).padding(.bottom, 18).padding(.trailing, 18)
        }
    }

    private var greeting: (String, String, Color) {
        let h = Calendar.current.component(.hour, from: .now)
        if h < 5 { return ("Late night", "moon.stars.fill", Theme.violet) }
        if h < 12 { return ("Good morning", "sunrise.fill", Theme.amber) }
        if h < 18 { return ("Good afternoon", "sun.max.fill", Color.dyn(0xF7B500, 0xFFC93D)) }
        return ("Good evening", "moon.fill", Theme.violet)
    }

    private var header: some View {
        HStack(alignment: .top) {
            VStack(alignment: .leading, spacing: 6) {
                let g = greeting
                HStack(spacing: 6) {
                    Text(g.0.uppercased())
                        .font(.system(size: 12, weight: .semibold)).tracking(1.6)
                        .foregroundStyle(Color.fg.opacity(0.6))
                    Image(systemName: g.1).font(.system(size: 13)).foregroundStyle(g.2)
                        .symbolRenderingMode(.multicolor)
                }
                Text(statusLine)
                    .font(.system(size: 36, weight: .bold))
                    .foregroundStyle(Color.fg)
                    .contentTransition(.numericText())
                    .animation(.spring, value: statusLine)
                if let err = model.nodeError {
                    Label(err, systemImage: "exclamationmark.triangle.fill").font(.system(size: 12)).foregroundStyle(Theme.red)
                }
            }
            Spacer()
            HStack(spacing: 12) {
                Button { showConnect.toggle() } label: {
                    Label { Text("Connect") } icon: { Image(systemName: "point.3.connected.trianglepath.dotted").foregroundStyle(Theme.periwinkle) }
                        .padding(.horizontal, 6).padding(.vertical, 4)
                }
                .buttonStyle(OrbitButtonStyle())
                .popover(isPresented: $showConnect, arrowEdge: .bottom) { connectPopover }
                Button { model.openQR() } label: {
                    Label("Pair device", systemImage: "qrcode").padding(.horizontal, 6).padding(.vertical, 4)
                }
                .buttonStyle(OrbitButtonStyle(prominent: true))
            }
        }
    }

    private var statusLine: String {
        let c = model.connectedPaired.count, p = model.pairedDevices.count
        if !model.nodeRunning { return "Orbit is offline" }
        if p == 0 { return model.devices.isEmpty ? "No devices in orbit" : "\(model.devices.count) nearby, ready to pair" }
        if c == 0 { return "Waiting for your devices" }
        return c == 1 ? "\(model.connectedPaired[0].name) is in orbit" : "\(c) devices in orbit"
    }

    private var connectPopover: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Connect by address").font(.headline)
            Text("Type a LAN or Tailscale IP (port 47820 is assumed).").font(.caption).foregroundStyle(.secondary)
            HStack {
                TextField("100.101.2.3:47820", text: $address)
                    .textFieldStyle(.roundedBorder)
                    .frame(width: 220)
                    .onSubmit { model.connect(address: address); showConnect = false }
                Button("Dial") { model.connect(address: address); showConnect = false }
                    .keyboardShortcut(.defaultAction)
            }
        }
        .padding(16)
    }
}

/// Floating white pill: transport legend | live status | hint.
struct StatusBar: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        HStack(spacing: 16) {
            legend("wifi", "Wi-Fi / LAN", Theme.cyan)
            legend("asterisk", "Bluetooth", Theme.violet)
            HStack(spacing: 6) {
                Circle().fill(Theme.amber).frame(width: 8, height: 8)
                Text("Relay")
            }
            divider
            HStack(spacing: 7) {
                Circle().fill(model.hasTailscale ? Theme.mint : Color.fg.opacity(0.25)).frame(width: 10, height: 10)
                Text(model.hasTailscale ? "Tailscale up" : "No Tailscale")
            }
            HStack(spacing: 7) {
                Circle().fill(model.bluetooth.advertising ? Theme.violet : Color.fg.opacity(0.25)).frame(width: 10, height: 10)
                Text(model.bluetooth.advertising ? "BLE advertising" : (model.bluetooth.enabled ? "BLE starting" : "BLE off"))
            }
            divider
            Text("Drop files on a device to send").foregroundStyle(Color.fg.opacity(0.55))
        }
        .font(.system(size: 12, weight: .medium))
        .foregroundStyle(Color.fg.opacity(0.85))
        .padding(.horizontal, 20).padding(.vertical, 13)
        .tile(22)
        .fixedSize()
    }

    private var divider: some View { Rectangle().fill(Color.fg.opacity(0.15)).frame(width: 1, height: 18) }

    private func legend(_ icon: String, _ text: String, _ c: Color) -> some View {
        HStack(spacing: 6) {
            ZStack {
                Circle().fill(c.opacity(0.15)).frame(width: 18, height: 18)
                Image(systemName: icon).font(.system(size: 9, weight: .bold)).foregroundStyle(c)
            }
            Text(text)
        }
    }
}

// MARK: - Inspector

struct DeviceInspector: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        Group {
            if let d = model.selectedDevice {
                ScrollView(showsIndicators: false) {
                    VStack(alignment: .leading, spacing: 16) {
                        DeviceHeader(device: d)
                        if d.paired {
                            StatsRow(device: d)
                            QuickActions(device: d)
                            FileDropZone(device: d)
                            if let m = model.media.phone[d.id], !m.isEmpty {
                                NowPlayingCard(deviceId: d.id, state: m, compact: true)
                            }
                            PhoneQuickControls(device: d)
                            if let info = model.phone.status[d.id]?.info, !info.isEmpty { SystemInfoCard(info: info) }
                            RecentForDevice(device: d)
                        } else {
                            PairCTA(device: d)
                        }
                    }
                    .padding(22)
                    .id(d.id)
                    .focusSection()
                    .transition(.asymmetric(insertion: .move(edge: .trailing).combined(with: .opacity), removal: .opacity))
                }
            } else {
                VStack(spacing: 12) {
                    Image(systemName: "sparkles").font(.system(size: 34)).foregroundStyle(Theme.periwinkle)
                        .symbolEffect(.breathe, options: .repeat(.continuous))
                    Text("No device selected").font(.system(size: 16, weight: .semibold)).foregroundStyle(Color.fg)
                    Text("Devices you pair appear on the orbit. Click one to see it here.")
                        .font(.system(size: 12)).foregroundStyle(Color.fg.opacity(0.5)).multilineTextAlignment(.center)
                }
                .padding(30)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .defaultScrollAnchor(.top)
        .animation(.spring(response: 0.45, dampingFraction: 0.82), value: model.selectedDeviceId)
        .frame(maxHeight: .infinity)
        .glass(30)
    }
}

struct DeviceHeader: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 16) {
                ZStack {
                    Circle().fill(Color.card).frame(width: 78, height: 78)
                        .shadow(color: Color.cardShadow.opacity(1.4), radius: 12, y: 5)
                    Image(systemName: device.symbol)
                        .font(.system(size: 32, weight: .regular))
                        .foregroundStyle(LinearGradient(colors: [Theme.cyan, Color.fg.opacity(0.85)], startPoint: .top, endPoint: .bottom))
                }
                VStack(alignment: .leading, spacing: 5) {
                    Text(device.name).font(.system(size: 24, weight: .bold)).foregroundStyle(Color.fg).lineLimit(1)
                    HStack(spacing: 7) {
                        if device.connected { StatusDot(color: Theme.mint, pulsing: false).frame(width: 10, height: 10) }
                        else { Circle().fill(Color.fg.opacity(0.25)).frame(width: 9, height: 9) }
                        Text(statusText).font(.system(size: 13, weight: .medium)).foregroundStyle(Color.fg.opacity(0.75))
                    }
                    HStack(spacing: 6) {
                        if let st = model.phone.status[device.id] { ConnectivityBadge(status: st) }
                        if let at = model.input.presenterAt, Date().timeIntervalSince(at) < 20, let k = model.input.presenterKey {
                            Label("Presenting · \(Self.arrow(k))", systemImage: "rectangle.on.rectangle.angled")
                                .font(.system(size: 11, weight: .semibold)).foregroundStyle(Theme.amber)
                                .padding(.horizontal, 8).padding(.vertical, 4).background(Capsule().fill(Theme.amber.opacity(0.12)))
                        }
                        if model.screen.streamingTo == device.id {
                            Label("Viewing your screen", systemImage: "display").font(.system(size: 11, weight: .semibold)).foregroundStyle(Theme.red)
                                .padding(.horizontal, 8).padding(.vertical, 4).background(Capsule().fill(Theme.red.opacity(0.1)))
                        }
                    }
                }
                Spacer()
                if device.paired {
                    Menu {
                        Button("Ping") { model.ping(device.id) }
                        Button("Send Files…") { model.pickAndSendFiles(device.id) }
                        Divider()
                        Button("Unpair \(device.name)", role: .destructive) { model.unpair(device.id) }
                    } label: {
                        Image(systemName: "ellipsis").font(.system(size: 14, weight: .bold)).foregroundStyle(Color.fg.opacity(0.5))
                            .frame(width: 30, height: 30).background(Circle().fill(Color.inset))
                    }
                    .menuStyle(.button).buttonStyle(.plain).menuIndicator(.hidden).fixedSize()
                }
            }
            if device.paired { FlowChips(device: device) }
            if device.identityMismatch {
                Label("Identity mismatch — this device presented a different key", systemImage: "exclamationmark.shield.fill")
                    .font(.system(size: 11, weight: .semibold)).foregroundStyle(Theme.red)
            }
        }
    }

    static func arrow(_ k: String) -> String {
        switch k { case "left", "pageup", "up": "← previous"; default: "next →" }
    }

    private var statusText: String {
        if !device.paired { return "Discovered nearby · not paired" }
        if device.connected { return "Connected via \(device.activeTransport?.label ?? "?")" }
        return "Offline · last seen \(Fmt.ago(device.lastSeenMs))"
    }
}

struct FlowChips: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo
    var body: some View {
        HStack(spacing: 8) {
            if device.transports.isEmpty {
                Text("No live links").font(.system(size: 12, weight: .medium)).foregroundStyle(Color.fg.opacity(0.45))
            }
            ForEach(device.transports, id: \.self) { t in
                if t == device.activeTransport && device.transports.count > 0 {
                    Menu {
                        ForEach(device.transports, id: \.self) { x in
                            Label("\(x.label)\(x == device.activeTransport ? " (active)" : "")", systemImage: x.icon)
                        }
                        if !device.addresses.isEmpty {
                            Divider()
                            ForEach(device.addresses, id: \.self) { Text($0) }
                        }
                    } label: { TransportChip(transport: t, active: true) }
                        .menuStyle(.button).buttonStyle(.plain).menuIndicator(.hidden).fixedSize()
                } else {
                    TransportChip(transport: t)
                }
            }
            if device.hasTailscaleAddress && model.hasTailscale && device.connected && device.activeTransport == .lan {
                TransportChip(transport: .lan, active: false, tailscale: true)
            }
        }
    }
}

struct StatsRow: View {
    let device: DeviceInfo
    var body: some View {
        HStack(spacing: 20) {
            if let b = device.battery {
                BatteryRing(level: Int(b.level), charging: b.charging, size: 128, line: 11)
            } else {
                ZStack {
                    Circle().stroke(Color.fg.opacity(0.07), lineWidth: 11)
                    VStack(spacing: 2) {
                        Image(systemName: "battery.0percent").foregroundStyle(Color.fg.opacity(0.3))
                        Text("—").font(.system(size: 18, weight: .bold)).foregroundStyle(Color.fg.opacity(0.4))
                    }
                }
                .frame(width: 128, height: 128)
            }
            VStack(alignment: .leading, spacing: 12) {
                stat("Last seen", Fmt.ago(device.lastSeenMs), "clock")
                stat("Platform", "\(device.platform)".capitalized + (device.appVersion.map { " • " + ($0.first?.isNumber == true ? "v\($0)" : $0) } ?? ""), "square.stack.3d.up")
                stat("Address", device.addresses.first ?? "—", "mappin.and.ellipse")
            }
            Spacer(minLength: 0)
        }
        .padding(16)
        .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(Color.inset))
    }

    private func stat(_ label: String, _ value: String, _ icon: String) -> some View {
        HStack(alignment: .center, spacing: 12) {
            Image(systemName: icon).font(.system(size: 14)).foregroundStyle(Color.fg.opacity(0.4)).frame(width: 18)
            VStack(alignment: .leading, spacing: 1) {
                Text(label).font(.system(size: 12, weight: .medium)).foregroundStyle(Color.fg.opacity(0.5))
                Text(value).font(.system(size: 13, weight: .semibold)).foregroundStyle(Color.fg).lineLimit(1).truncationMode(.middle)
            }
        }
    }
}

struct QuickActions: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo
    @State private var showShare = false
    @State private var shareText = ""

    var body: some View {
        let off = !device.connected
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text("Quick actions").font(.system(size: 16, weight: .bold)).foregroundStyle(Color.fg)
                Spacer()
                Button { model.showActions = true } label: {
                    HStack(spacing: 4) { Text("See all"); Image(systemName: "arrow.right") }
                        .font(.system(size: 13, weight: .semibold)).foregroundStyle(Theme.periwinkle)
                }
                .buttonStyle(.plain)
                .help("Every action for this device")
            }
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 12), count: 3), spacing: 12) {
                ActionTile(icon: "dot.radiowaves.left.and.right", title: "Ping", tint: Theme.cyan, disabled: off) { model.ping(device.id) }
                ActionTile(icon: "mappin.circle.fill", title: "Find", tint: Theme.pink, disabled: off) { model.findPhone(device.id) }
                ActionTile(icon: "list.clipboard.fill", title: "Clipboard", tint: Theme.violet, disabled: off) { model.sendClipboard(device.id) }
                ActionTile(icon: "paperplane.fill", title: "Send files", tint: Theme.mint, disabled: off) { model.pickAndSendFiles(device.id) }
                ActionTile(icon: "link", title: "Share link", tint: Theme.amber, disabled: off) { showShare = true }
                ActionTile(icon: "play.circle", title: "Media", tint: Theme.cyan) { model.section = .media }
            }
        }
        .popover(isPresented: $showShare, arrowEdge: .leading) {
            VStack(alignment: .leading, spacing: 10) {
                Text("Share with \(device.name)").font(.headline)
                TextField("https://… or any text", text: $shareText, axis: .vertical)
                    .textFieldStyle(.roundedBorder).lineLimit(1...4).frame(width: 280)
                HStack {
                    Spacer()
                    Button("Send") {
                        let s = shareText.trimmingCharacters(in: .whitespacesAndNewlines)
                        if let u = URL(string: s), u.scheme?.hasPrefix("http") == true { model.shareURL(device.id, s) } else { model.shareText(device.id, s) }
                        model.toast("paperplane.fill", "Shared with \(device.name)", s)
                        shareText = ""
                        showShare = false
                    }
                    .keyboardShortcut(.defaultAction)
                    .disabled(shareText.isEmpty)
                }
            }
            .padding(16)
        }
    }
}

struct FileDropZone: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo
    var height: CGFloat = 104
    @State private var targeted = false

    var body: some View {
        ZStack {
            RoundedRectangle(cornerRadius: 20, style: .continuous)
                .fill(targeted ? Theme.periwinkle.opacity(0.08) : Color.clear)
            RoundedRectangle(cornerRadius: 20, style: .continuous)
                .strokeBorder(targeted ? Theme.periwinkle : Color.fg.opacity(0.18),
                              style: StrokeStyle(lineWidth: targeted ? 2 : 1.3, dash: [6, 5]))
            VStack(spacing: 6) {
                Image(systemName: targeted ? "arrow.down.circle.fill" : "square.and.arrow.down")
                    .font(.system(size: 22, weight: .regular))
                    .foregroundStyle(targeted ? Theme.periwinkle : Color.fg.opacity(0.55))
                    .symbolEffect(.bounce, value: targeted)
                    .contentTransition(.symbolEffect(.replace))
                Text(targeted ? "Release to send" : "Drop files to send to \(device.name)")
                    .font(.system(size: 13, weight: .medium))
                    .foregroundStyle(Color.fg.opacity(0.85))
                if !targeted {
                    Button("or choose files…") { model.pickAndSendFiles(device.id) }
                        .buttonStyle(.plain).font(.system(size: 12, weight: .medium)).foregroundStyle(Theme.periwinkle)
                }
            }
        }
        .frame(height: height)
        .scaleEffect(targeted ? 1.02 : 1)
        .animation(.spring(response: 0.3, dampingFraction: 0.6), value: targeted)
        .dropDestination(for: URL.self) { urls, _ in
            model.sendFiles(urls, to: device.id)
            return true
        } isTargeted: { targeted = $0 }
        .disabled(!device.connected)
        .opacity(device.connected ? 1 : 0.5)
    }
}

struct RecentForDevice: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo
    var body: some View {
        let items = Array(model.sortedTransfers.filter { $0.info.deviceId == device.id }.prefix(3))
        if !items.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                Text("Transfers").font(.system(size: 16, weight: .bold)).foregroundStyle(Color.fg)
                ForEach(items) { TransferRow(item: $0, compact: true) }
            }
        }
    }
}

struct PairCTA: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo
    var body: some View {
        let busy = model.pairingInFlight.contains(device.id)
        VStack(spacing: 16) {
            Image(systemName: "link.circle.fill")
                .font(.system(size: 54))
                .foregroundStyle(Theme.periwinkle)
                .symbolEffect(.pulse, options: .repeat(.continuous), isActive: busy)
                .padding(.top, 20)
            Text("\(device.name) is nearby").font(.system(size: 18, weight: .bold)).foregroundStyle(Color.fg)
            Text("Pairing exchanges keys end-to-end. You'll compare a 6-digit code on both screens.")
                .font(.system(size: 12)).foregroundStyle(Color.fg.opacity(0.55)).multilineTextAlignment(.center)
            Button { model.requestPairing(device.id) } label: {
                Label(busy ? "Waiting for \(device.name)…" : "Pair with \(device.name)", systemImage: "sparkles").frame(maxWidth: .infinity)
            }
            .buttonStyle(OrbitButtonStyle(prominent: true))
            .disabled(busy)
            if !device.addresses.isEmpty {
                Text(device.addresses.joined(separator: "  ·  ")).font(.system(size: 10, design: .monospaced)).foregroundStyle(Color.fg.opacity(0.4))
            }
        }
        .frame(maxWidth: .infinity)
    }
}

/// Compact phone controls in the device panel: volume, ringer, DND, lock / screenshot.
struct PhoneQuickControls: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo
    var body: some View {
        let p = model.phone
        let st = p.status[device.id] ?? PhoneStatus()
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text("Phone").font(.system(size: 16, weight: .bold)).foregroundStyle(Color.fg)
                Spacer()
                Button { withAnimation { model.section = .phone } } label: {
                    HStack(spacing: 4) { Text("Control"); Image(systemName: "arrow.right") }.font(.system(size: 13, weight: .semibold)).foregroundStyle(Theme.periwinkle)
                }.buttonStyle(.plain)
            }
            HStack(spacing: 10) {
                Button { p.setMuted(device.id, !st.muted) } label: {
                    Image(systemName: st.muted ? "speaker.slash.fill" : "speaker.wave.2.fill").foregroundStyle(st.muted ? Theme.red : Color.fg.opacity(0.55)).frame(width: 18)
                }.buttonStyle(.plain)
                PhoneVolumeSlider(value: Double(st.volume ?? 50)) { p.setVolume(device.id, Int($0)) }
                    .focusable(false)
            }
            HStack(spacing: 8) {
                Picker("", selection: Binding(get: { st.ringer ?? "normal" }, set: { p.setRinger(device.id, $0) })) {
                    Image(systemName: "bell").tag("normal")
                    Image(systemName: "iphone.radiowaves.left.and.right").tag("vibrate")
                    Image(systemName: "bell.slash").tag("silent")
                }
                .pickerStyle(.segmented).labelsHidden().frame(width: 130)
                .focusable(false)
                .help("Ringer: normal / vibrate / silent")
                Button { p.setDnd(device.id, !(st.dnd ?? false)) } label: {
                    Image(systemName: "moon.fill").foregroundStyle((st.dnd ?? false) ? .white : Theme.violet)
                        .frame(width: 30, height: 24).background(Capsule().fill((st.dnd ?? false) ? Theme.violet : Theme.violet.opacity(0.12)))
                }.buttonStyle(.plain).help("Do Not Disturb")
                Spacer()
                Button { p.requestScreenshot(device.id) } label: { Image(systemName: "camera.viewfinder") }.buttonStyle(OrbitButtonStyle()).help("Phone screenshot")
                Button { p.power(device.id, "lock") } label: { Image(systemName: "lock.fill") }.buttonStyle(OrbitButtonStyle()).help("Lock phone")
            }
        }
        .disabled(!device.connected)
        .opacity(device.connected ? 1 : 0.5)
    }
}

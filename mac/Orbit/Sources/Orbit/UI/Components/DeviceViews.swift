import AppKit
import OrbitCore
import SwiftUI

// MARK: - Link tag with menu

/// "● Wi-Fi" inline status; a menu lists every link and address.
struct LinkTag: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo

    var body: some View {
        let tag = Tag(text: device.linkLabel(tailscaleUp: model.hasTailscale), color: device.connected ? Theme.success : Theme.inkFaint, dot: true)
        if device.transports.isEmpty && device.addresses.isEmpty {
            tag
        } else {
            Menu {
                Section("Links") {
                    ForEach(device.transports, id: \.self) { x in
                        Label("\(x.label)\(x == device.activeTransport ? " (active)" : "")", systemImage: x.icon)
                    }
                    if device.hasTailscaleAddress && model.hasTailscale { Label("Tailscale reachable", systemImage: "point.3.connected.trianglepath.dotted") }
                }
                if !device.addresses.isEmpty {
                    Section("Addresses") { ForEach(device.addresses, id: \.self) { Text($0) } }
                }
            } label: {
                HStack(spacing: 4) {
                    tag
                    Image(systemName: "chevron.down").font(.system(size: 8, weight: .bold)).foregroundStyle(Theme.inkFaint)
                }
            }
            .menuStyle(.button).buttonStyle(.plain).menuIndicator(.hidden).fixedSize()
            .help("Links and addresses")
        }
    }
}

// MARK: - Share text

struct ShareTextPopover: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo
    let done: () -> Void
    @State private var text = ""

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Share with \(device.name)").type(.headline).foregroundStyle(Theme.ink)
            TextField("", text: $text, prompt: Text("https://… or any text").foregroundStyle(Theme.inkFaint), axis: .vertical)
                .textFieldStyle(.plain).font(.orbit(.body)).lineLimit(1...4)
                .padding(12).background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Theme.field))
                .frame(width: 300)
            HStack {
                Spacer()
                Button("Send") {
                    let s = text.trimmingCharacters(in: .whitespacesAndNewlines)
                    if let u = URL(string: s), u.scheme?.hasPrefix("http") == true { model.shareURL(device.id, s) } else { model.shareText(device.id, s) }
                    model.toast("paperplane.fill", "Shared with \(device.name)", s)
                    text = ""
                    done()
                }
                .buttonStyle(.pill(.primary, compact: true))
                .keyboardShortcut(.defaultAction)
                .disabled(text.isEmpty)
            }
        }
        .padding(18)
    }
}

struct DeviceContextMenu: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo
    var body: some View {
        if device.paired {
            Button("Ping") { model.ping(device.id) }
            Button("Find My Phone") { model.findPhone(device.id) }
            Button("Send Clipboard") { model.sendClipboard(device.id) }
            Button("Send Files…") { model.pickAndSendFiles(device.id) }
            Button("Details") { model.selectedDeviceId = device.id; model.section = .device }
            Divider()
            Button("Unpair \(device.name)", role: .destructive) { model.unpair(device.id) }
        } else {
            Button("Pair…") { model.requestPairing(device.id) }
        }
    }
}

// MARK: - Device row

/// A paired or nearby device as a list row. Paired rows select the device (Home) and accept
/// dropped files; nearby rows offer Pair.
struct DeviceRow: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo
    @State private var dropTargeted = false

    var body: some View {
        let busy = model.pairingInFlight.contains(device.id)
        let selected = device.paired && model.selectedDeviceId == device.id
        ListRow(title: device.name, subtitle: subtitle) {
            RowIcon(icon: device.symbol, tint: selected ? Theme.primary : Theme.ink, size: 20)
        } trailing: {
            if device.paired {
                LinkTag(device: device)
                CircleButton(icon: "arrow.up.right", size: 32, help: "Details") {
                    model.selectedDeviceId = device.id
                    withAnimation(Theme.spring) { model.section = .device }
                }
            } else {
                Button(busy ? "Pairing…" : "Pair") { model.requestPairing(device.id) }
                    .buttonStyle(.pill(.primary, compact: true))
                    .disabled(busy)
            }
        }
        .overlay { if dropTargeted { DropHighlight(text: "Send to \(device.name)", radius: 12) } }
        .onTapGesture { if device.paired { withAnimation(Theme.spring) { model.selectedDeviceId = device.id } } }
        .dropDestination(for: URL.self) { urls, _ in
            guard device.paired else { return false }
            model.sendFiles(urls, to: device.id); return true
        } isTargeted: { dropTargeted = $0 && device.connected && device.paired }
        .contextMenu { DeviceContextMenu(device: device) }
        .help(device.paired ? "Click to show on Home · drop files to send" : "")
    }

    private var subtitle: String {
        if !device.paired {
            if let a = device.addresses.first { return "Nearby · \(device.platform.label) · \(a)" }
            return "Nearby · \(device.platform.label) · seen \(Fmt.ago(device.lastSeenMs))"
        }
        if let b = device.battery, device.connected { return "\(device.platform.label) · \(b.level)%\(b.charging ? " charging" : "")" }
        if !device.connected { return "\(device.platform.label) · offline \(Fmt.ago(device.lastSeenMs))" }
        return device.platform.label
    }
}

// MARK: - Device stats

/// Battery, signal/link, last seen and transfers as plain numbers in one row.
struct DeviceStats: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo
    var showTransfers = true

    var body: some View {
        let d = device
        let st = model.phone.status[d.id] ?? PhoneStatus()
        StatRow {
            battery
            if d.can("connectivity") && d.isHandheld {
                StatItem(label: "Signal", value: Self.network(st.network),
                         caption: st.carrier.flatMap { $0.isEmpty ? nil : $0 } ?? (d.connected ? d.linkLabel(tailscaleUp: model.hasTailscale) + " link" : "Offline")) {
                    SignalBars(level: st.signal ?? 0, height: 18)
                }
            } else {
                StatItem(label: "Link", value: d.linkLabel(tailscaleUp: model.hasTailscale), caption: d.addresses.first ?? "No address")
            }
            if showTransfers {
                let active = model.activeTransfers
                StatItem(label: "Transfers", value: active.isEmpty ? "\(model.sortedTransfers.count)" : "\(active.count)",
                         caption: active.isEmpty ? (model.sortedTransfers.isEmpty ? "Nothing sent yet" : "All done")
                                                 : "active · \(Fmt.speed(active.reduce(0.0) { $0 + $1.speed }))",
                         action: { withAnimation(Theme.spring) { model.section = .transfers } })
            }
            StatItem(label: "Last seen", value: d.connected ? "Now" : Fmt.ago(d.lastSeenMs), caption: d.platformLine)
        }
    }

    private var battery: some View {
        let hist = model.batteryHistory[device.id] ?? []
        let bars = 18
        let levels = hist.suffix(bars).map { Double($0.level) / 100 }
        let pad = max(0, bars - levels.count)
        let values = Array(repeating: 0.12, count: pad) + levels
        let colors: [Color] = Array(repeating: Theme.chartGrey, count: pad)
            + hist.suffix(bars).map { $0.level <= 20 && !$0.charging ? Theme.chartRed : ($0.charging ? Theme.success : Theme.primary) }
        let b = device.battery
        return StatItem(label: "Battery", value: b.map { "\($0.level)%" } ?? "—",
                        caption: b.map { $0.charging ? "Charging" : ($0.level <= 20 ? "Low battery" : "On battery") } ?? "Not reported",
                        valueColor: (b?.level ?? 100) <= 20 && b?.charging != true ? Theme.danger : Theme.ink) {
            MiniBars(values: values, colors: colors).frame(width: 90, height: 22)
        }
    }

    static func network(_ n: String?) -> String {
        switch n ?? "" {
        case "wifi": "Wi-Fi"
        case "5g": "5G"
        case "lte": "LTE"
        case "3g": "3G"
        case "none": "None"
        case "": "—"
        default: (n ?? "").uppercased()
        }
    }
}

// MARK: - Media

struct Artwork: View {
    let state: MediaState?
    var size: CGFloat = 56
    var radius: CGFloat? = nil
    var body: some View {
        ZStack {
            if let data = state?.artworkJPEG, let img = NSImage(data: data) {
                Image(nsImage: img).resizable().aspectRatio(contentMode: .fill)
            } else {
                Theme.primary.opacity(0.14)
                Image(systemName: "music.note").font(.system(size: size * 0.34, weight: .light)).foregroundStyle(Theme.primary)
            }
        }
        .frame(width: size, height: size)
        .clipShape(RoundedRectangle(cornerRadius: radius ?? size * 0.18, style: .continuous))
    }
}

/// Now playing, flat: artwork, title, scrubber and controls directly on the page.
/// `deviceId == nil` → this Mac. `compact` is the Home variant.
struct NowPlayingView: View {
    @Environment(AppModel.self) private var model
    let deviceId: String?
    let state: MediaState
    var compact = false

    private func act(_ a: String, _ v: Double? = nil) {
        if let deviceId { model.media.sendAction(deviceId, a, value: v) } else { model.media.macAction(a, value: v) }
    }

    var body: some View {
        HStack(alignment: .center, spacing: compact ? 16 : 32) {
            Artwork(state: state, size: compact ? 64 : 168, radius: compact ? 12 : 22)
                .scaleEffect(state.playing ? 1 : 0.96)
                .animation(Theme.spring, value: state.playing)
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 8) {
                    Text(state.source.isEmpty ? (deviceId == nil ? "This Mac" : "Phone") : state.source)
                        .type(.label).foregroundStyle(Theme.primary)
                    if state.playing {
                        Image(systemName: "waveform").font(.system(size: 12)).foregroundStyle(Theme.primary)
                            .symbolEffect(.variableColor.iterative, options: .repeat(.continuous))
                    }
                }
                Text(state.title.isEmpty ? "Unknown" : state.title)
                    .type(compact ? .headline : .title1).foregroundStyle(Theme.ink).lineLimit(1).padding(.top, compact ? 2 : 8)
                Text([state.artist, state.album].filter { !$0.isEmpty }.joined(separator: " — "))
                    .type(compact ? .caption : .body).foregroundStyle(Theme.inkMuted).lineLimit(1).padding(.top, 2)
                if !compact {
                    Scrubber(state: state) { act("seek", $0) }.padding(.top, 20)
                }
                HStack(spacing: compact ? 2 : 6) {
                    CircleButton(icon: "backward.fill", size: compact ? 32 : 40, help: "Previous") { act("previous") }
                    CircleButton(icon: state.playing ? "pause.fill" : "play.fill", size: compact ? 36 : 48, kind: .primary,
                                 help: state.playing ? "Pause" : "Play") { act("playpause") }
                    CircleButton(icon: "forward.fill", size: compact ? 32 : 40, help: "Next") { act("next") }
                    if !compact {
                        Spacer(minLength: 24)
                        Image(systemName: "speaker.fill").font(.system(size: 11)).foregroundStyle(Theme.inkMuted)
                        FlatSlider(value: state.volume) { act("volume", $0) }.frame(width: 150)
                        Image(systemName: "speaker.wave.3.fill").font(.system(size: 11)).foregroundStyle(Theme.inkMuted)
                    }
                }
                .padding(.top, compact ? 6 : 14)
                .padding(.leading, compact ? -6 : -8)
            }
            .frame(maxWidth: compact ? .infinity : 560, alignment: .leading)
            if !compact { Spacer(minLength: 0) }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

struct Scrubber: View {
    @Environment(AppModel.self) private var model
    let state: MediaState
    let seek: (Double) -> Void
    @State private var dragging: Double?

    var body: some View {
        // Ticks once a second only while playing and the window is visible.
        TimelineView(.animation(minimumInterval: 1, paused: !state.playing || !model.windowVisible)) { ctx in
            let pos = dragging ?? state.position(at: ctx.date)
            let frac = state.durationMs > 0 ? min(1, pos / state.durationMs) : 0
            VStack(spacing: 6) {
                GeometryReader { g in
                    ZStack(alignment: .leading) {
                        Capsule().fill(Theme.line)
                        Capsule().fill(Theme.primary).frame(width: max(4, g.size.width * frac))
                    }
                    .frame(height: 4)
                    .frame(maxHeight: .infinity)
                    .contentShape(Rectangle())
                    .gesture(DragGesture(minimumDistance: 0)
                        .onChanged { v in dragging = max(0, min(1, v.location.x / g.size.width)) * state.durationMs }
                        .onEnded { _ in if let d = dragging { seek(d) }; dragging = nil })
                }
                .frame(height: 12)
                HStack {
                    Text(time(pos)); Spacer(); Text(time(state.durationMs))
                }
                .font(.outfit(11, .medium)).monospacedDigit()
                .foregroundStyle(Theme.inkMuted)
            }
        }
    }

    private func time(_ ms: Double) -> String {
        let s = Int(ms / 1000)
        return String(format: "%d:%02d", s / 60, s % 60)
    }
}

// MARK: - Phone controls

/// Volume, ringer, DND, and (`full`) camera and power buttons, laid out as plain labelled rows.
struct PhoneControls: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo
    var full = false

    var body: some View {
        let p = model.phone
        let st = p.status[device.id] ?? PhoneStatus()
        VStack(alignment: .leading, spacing: 18) {
            ControlRow("Volume") {
                HStack(spacing: 8) {
                    CircleButton(icon: st.muted ? "speaker.slash.fill" : "speaker.wave.2", size: 30, tint: st.muted ? Theme.danger : Theme.ink,
                                 help: st.muted ? "Unmute" : "Mute") { p.setMuted(device.id, !st.muted) }
                    FlatSlider(value: Double(st.volume ?? 50)) { p.setVolume(device.id, Int($0)) }
                    Text(st.volume.map { "\($0)" } ?? "—").font(.outfit(13, .semibold)).monospacedDigit()
                        .foregroundStyle(Theme.inkMuted).frame(width: 26, alignment: .trailing)
                }
            }
            ControlRow("Ringer") {
                ChoicePicker(options: [("normal", "Ring"), ("vibrate", "Vibrate"), ("silent", "Silent")],
                             selection: Binding(get: { st.ringer ?? "normal" }, set: { p.setRinger(device.id, $0) }))
            }
            ControlRow("Focus") {
                Toggle(isOn: Binding(get: { st.dnd ?? false }, set: { p.setDnd(device.id, $0) })) {
                    Text("Do Not Disturb").type(.label).foregroundStyle(Theme.ink)
                }
                .toggleStyle(.orbit)
                .help("Do Not Disturb")
            }
            if full {
                ControlRow("Camera", top: true) {
                    HStack(spacing: 4) {
                        ActionButton(icon: "camera", title: "Back", help: "Photo with the back camera") { p.takePhoto(device.id, front: false) }
                        ActionButton(icon: "person.crop.square", title: "Selfie", help: "Photo with the front camera") { p.takePhoto(device.id, front: true) }
                        ActionButton(icon: "camera.viewfinder", title: "Screen", help: "Phone screenshot") { p.requestScreenshot(device.id) }
                    }
                    .padding(.leading, -8)
                }
                ControlRow("Power", top: true) {
                    HStack(spacing: 4) {
                        ActionButton(icon: "lock", title: "Lock", help: "Lock phone") { p.power(device.id, "lock") }
                        ActionButton(icon: "power", title: "Power", help: "Power menu") { p.power(device.id, "powermenu") }
                        ActionButton(icon: "bell.and.waves.left.and.right", title: "Ring", help: "Ring the phone") { model.findPhone(device.id) }
                    }
                    .padding(.leading, -8)
                }
            }
        }
        .disabled(!device.connected)
        .opacity(device.connected ? 1 : 0.5)
    }
}

/// Fixed-width muted label on the left, control on the right.
struct ControlRow<Content: View>: View {
    let label: String
    var top = false
    @ViewBuilder let content: Content

    init(_ label: String, top: Bool = false, @ViewBuilder content: () -> Content) {
        self.label = label
        self.top = top
        self.content = content()
    }

    var body: some View {
        HStack(alignment: top ? .top : .center, spacing: 12) {
            Text(label).type(.label).foregroundStyle(Theme.inkMuted)
                .frame(width: 64, alignment: .leading)
                .padding(.top, top ? 16 : 0)
            content.frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}

/// Key/value rows of system.info.
struct SystemInfoList: View {
    let info: [String: String]
    var body: some View {
        let order = ["Model", "OS", "CPU", "CPU load", "Memory", "Storage", "Uptime"]
        let keys = order.filter { info[$0] != nil } + info.keys.filter { !order.contains($0) }.sorted()
        VStack(spacing: 0) {
            ForEach(Array(keys.enumerated()), id: \.element) { i, k in
                HStack {
                    Text(k).type(.label).foregroundStyle(Theme.inkMuted)
                    Spacer()
                    Text(info[k] ?? "").type(.label).foregroundStyle(Theme.ink).lineLimit(1).truncationMode(.middle)
                        .textSelection(.enabled)
                }
                .padding(.vertical, 10)
                if i < keys.count - 1 { Hairline() }
            }
        }
    }
}

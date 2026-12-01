import AppKit
import OrbitCore
import SwiftUI

// MARK: - Device illustration (hero right side)

/// Line-art-ish device drawn in white, sized by `height`. Phone / tablet / laptop / desktop PC.
struct DeviceIllustration: View {
    let device: DeviceInfo
    var height: CGFloat = 250

    var body: some View {
        switch device.deviceType {
        case .phone, .unknown: phone
        case .tablet: tablet
        case .laptop: laptop
        case .desktop: desktop
        }
    }

    private var screenContent: some View {
        VStack(spacing: height * 0.03) {
            Text(Date.now, format: .dateTime.hour().minute())
                .font(.outfit(height * 0.11, .semibold))
                .foregroundStyle(Theme.onPrimaryIcon.opacity(0.85))
            if let b = device.battery {
                ProgressRing(progress: Double(b.level) / 100, size: height * 0.17, line: 3, tint: Color.hex(0x5B7FDB), track: Color.hex(0xDCE3F7)) {
                    Text("\(b.level)").font(.outfit(height * 0.048, .semibold)).foregroundStyle(Theme.onPrimaryIcon)
                }
            }
        }
    }

    private var screenFill: LinearGradient {
        LinearGradient(colors: [Color.hex(0xEEF2FD), Color.hex(0xC9D5F5)], startPoint: .top, endPoint: .bottom)
    }

    private var phone: some View {
        let w = height * 0.5
        return ZStack {
            RoundedRectangle(cornerRadius: w * 0.2, style: .continuous).fill(Color.white)
            RoundedRectangle(cornerRadius: w * 0.16, style: .continuous).fill(screenFill).padding(w * 0.05)
            VStack {
                Capsule().fill(Theme.onPrimaryIcon.opacity(0.85)).frame(width: w * 0.28, height: w * 0.07).padding(.top, w * 0.09)
                Spacer()
            }
            screenContent.offset(y: -height * 0.12)
        }
        .frame(width: w, height: height)
        .rotationEffect(.degrees(8))
        .shadow(color: Color.black.opacity(0.12), radius: 18, y: 10)
    }

    private var tablet: some View {
        let w = height * 0.78
        return ZStack {
            RoundedRectangle(cornerRadius: w * 0.09, style: .continuous).fill(Color.white)
            RoundedRectangle(cornerRadius: w * 0.06, style: .continuous).fill(screenFill).padding(w * 0.045)
            screenContent.offset(y: -height * 0.12)
        }
        .frame(width: w, height: height)
        .rotationEffect(.degrees(6))
        .shadow(color: Color.black.opacity(0.12), radius: 18, y: 10)
    }

    private var laptop: some View {
        let w = height * 1.25
        let sh = w * 0.62
        return VStack(spacing: 0) {
            ZStack {
                RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Color.white)
                RoundedRectangle(cornerRadius: 9, style: .continuous).fill(screenFill).padding(9)
                screenContent
            }
            .frame(width: w * 0.84, height: sh)
            UnevenRoundedRectangle(bottomLeadingRadius: 12, bottomTrailingRadius: 12, style: .continuous)
                .fill(Color.white.opacity(0.92)).frame(width: w, height: w * 0.05)
        }
        .shadow(color: Color.black.opacity(0.12), radius: 18, y: 10)
    }

    private var desktop: some View {
        let w = height * 1.2
        return VStack(spacing: 0) {
            ZStack {
                RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Color.white)
                RoundedRectangle(cornerRadius: 8, style: .continuous).fill(screenFill).padding(.horizontal, 9).padding(.top, 9).padding(.bottom, 22)
                VStack { Spacer(); Circle().fill(Theme.onPrimaryIcon.opacity(0.2)).frame(width: 7, height: 7).padding(.bottom, 8) }
                screenContent.offset(y: -6)
            }
            .frame(width: w, height: w * 0.62)
            Rectangle().fill(Color.white.opacity(0.92)).frame(width: w * 0.12, height: w * 0.1)
            Capsule().fill(Color.white).frame(width: w * 0.38, height: w * 0.035)
        }
        .shadow(color: Color.black.opacity(0.12), radius: 18, y: 10)
    }
}

// MARK: - Transport chip with menu

struct LinkChip: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo
    var kind: ChipKind = .accent

    var body: some View {
        let chip = StatusChip(text: device.linkLabel(tailscaleUp: model.hasTailscale), icon: device.linkIcon(tailscaleUp: model.hasTailscale),
                              kind: device.connected ? kind : .raised, dot: device.connected ? nil : Theme.inkFaint)
        if device.transports.isEmpty && device.addresses.isEmpty {
            chip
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
            } label: { chip }
                .menuStyle(.button).buttonStyle(.plain).menuIndicator(.hidden).fixedSize()
                .help("Links and addresses")
        }
    }
}

// MARK: - Hero card

struct HeroCard: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo
    @State private var dropTargeted = false
    @State private var showShare = false

    var body: some View {
        let on = device.connected
        ZStack(alignment: .topLeading) {
            // Decoration lives in an overlay so it never affects the card's layout size.
            Theme.primary.overlay(alignment: .topLeading) {
                ZStack(alignment: .topLeading) {
                    // Decorative soft circles (like the reference background loops).
                    Circle().stroke(Color.white.opacity(0.10), lineWidth: 1.5).frame(width: 420, height: 420).offset(x: 330, y: -180)
                    Circle().stroke(Color.white.opacity(0.08), lineWidth: 1.5).frame(width: 300, height: 300).offset(x: 420, y: 60)
                    HStack {
                        Spacer()
                        DeviceIllustration(device: device, height: 250)
                            .padding(.trailing, device.deviceType == .phone ? 80 : 40)
                            .padding(.top, device.deviceType == .phone ? 92 : 96)
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            }

            VStack(alignment: .leading, spacing: 0) {
                HStack(alignment: .top) {
                    LinkChip(device: device)
                    Spacer()
                    CircleButton(icon: "arrow.up.right", size: 52, kind: .onPrimary, help: "Device details") {
                        model.selectedDeviceId = device.id
                        withAnimation(Theme.spring) { model.section = .device }
                    }
                }
                Text(eyebrow).type(.body).foregroundStyle(.white.opacity(0.72)).padding(.top, 14)
                Text(device.name).font(.outfit(30, .semibold)).tracking(-0.4).foregroundStyle(.white).lineLimit(1).padding(.top, 2)
                    .frame(maxWidth: 330, alignment: .leading)
                statLine.padding(.top, 8)
                Spacer(minLength: 12)
                band(on)
            }
            .padding(22)

            if dropTargeted { DropHighlight(text: "Drop to send to \(device.name)", onPrimary: true, radius: Theme.rXL).padding(8) }
        }
        .clipShape(RoundedRectangle(cornerRadius: Theme.rXL, style: .continuous))
        .shadow(color: Theme.primary.opacity(0.18), radius: 24, y: 12)
        .dropDestination(for: URL.self) { urls, _ in
            guard device.paired else { return false }
            model.sendFiles(urls, to: device.id)
            return true
        } isTargeted: { dropTargeted = $0 && device.connected }
        .contextMenu { DeviceContextMenu(device: device) }
        .animation(Theme.spring, value: dropTargeted)
    }

    private var eyebrow: String {
        if !device.connected { return "Offline · last seen \(Fmt.ago(device.lastSeenMs))" }
        return "Connected via \(device.linkLabel(tailscaleUp: model.hasTailscale)) · \(device.platform.label)"
    }

    @ViewBuilder private var statLine: some View {
        if let b = device.battery {
            HStack(alignment: .firstTextBaseline, spacing: 4) {
                Text("\(b.level)%").font(.outfit(26, .semibold)).foregroundStyle(.white).contentTransition(.numericText())
                Text(b.charging ? "· charging" : "battery").type(.body).foregroundStyle(.white.opacity(0.72))
                if b.charging { Image(systemName: "bolt").font(.system(size: 13)).foregroundStyle(Theme.accent) }
            }
        } else {
            Text(device.platformLine).type(.body).foregroundStyle(.white.opacity(0.72))
        }
    }

    private func band(_ on: Bool) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("Quick actions").type(.label).foregroundStyle(.white.opacity(0.9))
                Spacer()
                Button { model.showActions = true } label: {
                    HStack(spacing: 4) { Text("All"); Image(systemName: "command"); Text("K") }
                        .font(.outfit(12, .medium)).foregroundStyle(.white.opacity(0.85))
                }
                .buttonStyle(.plain).help("Every action (⌘K)")
            }
            HStack(spacing: 8) {
                pill("dot.radiowaves.left.and.right", "Ping") { model.ping(device.id) }
                pill("location.magnifyingglass", "Find") { model.findPhone(device.id) }
                pill("paperplane", "Send file") { model.pickAndSendFiles(device.id) }
                pill("doc.on.clipboard", "Clipboard") { model.sendClipboard(device.id) }
                pill("link", "Share") { showShare = true }
                    .popover(isPresented: $showShare, arrowEdge: .bottom) { ShareTextPopover(device: device) { showShare = false } }
                pill("lock", "Lock") { model.phone.power(device.id, "lock") }
            }
            .disabled(!on)
            .opacity(on ? 1 : 0.5)
        }
        .padding(14)
        // A translucent white band keeps white labels legible in light mode (solid primarySoft is too pale).
        .background {
            // Opaque (it covers the device illustration), slightly lighter than the card.
            let shape = RoundedRectangle(cornerRadius: Theme.rLG, style: .continuous)
            ZStack { shape.fill(Theme.primary); shape.fill(Color.white.opacity(0.16)) }
        }
    }

    private func pill(_ icon: String, _ title: String, _ action: @escaping () -> Void) -> some View {
        DayPill(icon: icon, label: title, onPrimaryBand: true, width: nil, height: 62, action: action).help(title)
    }
}

/// Hero shown when nothing is paired yet.
struct PairHeroCard: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        ZStack(alignment: .topLeading) {
            Theme.primary
            Circle().stroke(Color.white.opacity(0.10), lineWidth: 1.5).frame(width: 420, height: 420).offset(x: 330, y: -180)
            HStack {
                Spacer()
                ZStack {
                    RoundedRectangle(cornerRadius: 26, style: .continuous).fill(Color.white).frame(width: 150, height: 150)
                    Image(systemName: "qrcode").font(.system(size: 92, weight: .ultraLight)).foregroundStyle(Theme.onPrimaryIcon)
                }
                .rotationEffect(.degrees(6))
                .padding(.trailing, 60).padding(.top, 70)
            }
            VStack(alignment: .leading, spacing: 0) {
                StatusChip(text: model.nodeRunning ? "Ready to pair" : "Offline", icon: model.nodeRunning ? "sparkles" : "exclamationmark.triangle")
                Text("Your Mac is in orbit").type(.body).foregroundStyle(.white.opacity(0.72)).padding(.top, 14)
                Text("Pair your phone").font(.outfit(30, .semibold)).tracking(-0.4).foregroundStyle(.white).padding(.top, 2)
                Text("Open Orbit on Android or Windows and scan the code.").type(.body).foregroundStyle(.white.opacity(0.72)).padding(.top, 8)
                    .frame(maxWidth: 300, alignment: .leading)
                Spacer(minLength: 12)
                HStack(spacing: 10) {
                    Button { model.openQR() } label: { Label("Show pairing QR", systemImage: "qrcode") }.buttonStyle(.pill(.onPrimary))
                    Button { withAnimation(Theme.spring) { model.section = .discover } } label: { Label("Discover nearby", systemImage: "dot.radiowaves.left.and.right") }
                        .buttonStyle(.pill(.accent))
                }
                .padding(14)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(RoundedRectangle(cornerRadius: Theme.rLG, style: .continuous).fill(Theme.primarySoft))
            }
            .padding(22)
        }
        .clipShape(RoundedRectangle(cornerRadius: Theme.rXL, style: .continuous))
        .shadow(color: Theme.primary.opacity(0.18), radius: 24, y: 12)
    }
}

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
                .padding(12).background(RoundedRectangle(cornerRadius: Theme.rMD, style: .continuous).fill(Theme.surfaceSunken))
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

// MARK: - Smaller device cards

/// Hero-like surface card for another paired device ("Cardiologist Dr. John").
struct DeviceCard: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo
    @State private var hover = false
    @State private var dropTargeted = false

    var body: some View {
        Button {
            withAnimation(Theme.spring) { model.selectedDeviceId = device.id }
        } label: {
            HStack(alignment: .top, spacing: 14) {
                VStack(alignment: .leading, spacing: 0) {
                    LinkChip(device: device)
                    Spacer(minLength: 10)
                    Text(subtitle).type(.caption).foregroundStyle(Theme.inkMuted).lineLimit(1)
                    Text(device.name).type(.title2).foregroundStyle(Theme.ink).lineLimit(1)
                }
                Spacer(minLength: 0)
                VStack(alignment: .trailing, spacing: 0) {
                    CircleButton(icon: "arrow.up.right", size: 44, kind: .raised, help: "Details") {
                        model.selectedDeviceId = device.id
                        withAnimation(Theme.spring) { model.section = .device }
                    }
                    Spacer(minLength: 6)
                    IconCircle(icon: device.symbol, size: 46, fill: Theme.surfaceSunken, tint: Theme.ink)
                }
            }
            .padding(20)
            .frame(height: 136)
            .frame(maxWidth: .infinity)
            .card(.surface)
            .overlay { if dropTargeted { DropHighlight(text: "Send", radius: Theme.rLG) } }
            .overlay {
                if model.selectedDeviceId == device.id {
                    RoundedRectangle(cornerRadius: Theme.rLG, style: .continuous).strokeBorder(Theme.primary, lineWidth: 2)
                }
            }
            .scaleEffect(hover ? 1.01 : 1)
            .contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle())
        .onHover { h in withAnimation(Theme.spring) { hover = h } }
        .dropDestination(for: URL.self) { urls, _ in model.sendFiles(urls, to: device.id); return true } isTargeted: { dropTargeted = $0 && device.connected }
        .contextMenu { DeviceContextMenu(device: device) }
        .help("Show on Home · drop files to send")
    }

    private var subtitle: String {
        if let b = device.battery, device.connected { return "\(device.platform.label) · \(b.level)%" }
        if !device.connected { return "\(device.platform.label) · \(Fmt.ago(device.lastSeenMs))" }
        return device.platform.label
    }
}

/// Discovered, unpaired device.
struct NearbyDeviceCard: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo

    var body: some View {
        let busy = model.pairingInFlight.contains(device.id)
        HStack(spacing: 14) {
            IconCircle(icon: device.symbol, size: 52, fill: Theme.surfaceSunken)
            VStack(alignment: .leading, spacing: 4) {
                StatusChip(text: "Nearby", icon: "dot.radiowaves.left.and.right", kind: .sunken, compact: true)
                Text(device.name).type(.headline).foregroundStyle(Theme.ink).lineLimit(1)
                Text(detail).type(.caption).foregroundStyle(Theme.inkMuted).lineLimit(1)
            }
            Spacer(minLength: 8)
            Button(busy ? "Pairing…" : "Pair") { model.requestPairing(device.id) }
                .buttonStyle(.pill(.primary, compact: true))
                .disabled(busy)
        }
        .padding(18)
        .frame(height: 136)
        .card(.surface)
        .contextMenu { DeviceContextMenu(device: device) }
    }

    private var detail: String {
        if let a = device.addresses.first { return "\(device.platform.label) · \(a)" }
        return "\(device.platform.label) · seen \(Fmt.ago(device.lastSeenMs))"
    }
}

struct AddDeviceCard: View {
    @Environment(AppModel.self) private var model
    @State private var hover = false
    var body: some View {
        Button { model.openQR() } label: {
            VStack(spacing: 10) {
                CircleGlyph(icon: "plus", size: 48, kind: hover ? .primary : .raised)
                Text("Pair a device").type(.label).foregroundStyle(Theme.ink)
            }
            .frame(maxWidth: .infinity).frame(height: 136)
            .background(
                RoundedRectangle(cornerRadius: Theme.rLG, style: .continuous)
                    .strokeBorder(Theme.inkFaint, style: StrokeStyle(lineWidth: 1.5, dash: [6, 6]))
            )
            .contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle())
        .onHover { h in withAnimation(Theme.spring) { hover = h } }
    }
}

// MARK: - Tiles

struct BatteryTile: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo
    var bars = 22

    var body: some View {
        let hist = model.batteryHistory[device.id] ?? []
        let levels = hist.suffix(bars).map { Double($0.level) / 100 }
        let pad = max(0, bars - levels.count)
        let values = Array(repeating: 0.14, count: pad) + levels
        let colors: [Color] = Array(repeating: Theme.chartGrey, count: pad)
            + hist.suffix(bars).map { $0.level <= 20 && !$0.charging ? Theme.chartRed : ($0.charging ? Theme.success : Theme.primary) }
        let b = device.battery
        StatTile(icon: b?.charging == true ? "battery.100.bolt" : "battery.75", value: b.map { "\($0.level)%" } ?? "—",
                 label: "Battery", caption: b.map { $0.charging ? "Charging" : ($0.level <= 20 ? "Low battery" : "On battery") } ?? "Not reported") {
            MiniBars(values: values, colors: colors, barWidth: 4, spacing: 4)
                .frame(minHeight: 20, maxHeight: 54)
                .padding(.vertical, 8)
        }
    }
}

struct SignalTile: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo

    var body: some View {
        let st = model.phone.status[device.id] ?? PhoneStatus()
        let level = st.signal ?? (device.connected ? 0 : 0)
        StatTile(icon: "antenna.radiowaves.left.and.right", value: Self.network(st.network),
                 label: "Signal", caption: st.carrier.flatMap { $0.isEmpty ? nil : $0 } ?? (device.connected ? device.linkLabel(tailscaleUp: model.hasTailscale) + " link" : "Offline")) {
            HStack(alignment: .bottom, spacing: 7) {
                ForEach(0..<4) { i in
                    Capsule().fill(i < level ? Theme.primary : Theme.chartGrey)
                        .frame(width: 9, height: CGFloat(12 + i * 10))
                }
            }
            .frame(maxWidth: .infinity, alignment: .bottomLeading)
            .padding(.vertical, 6)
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

struct TransfersTile: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let all = model.sortedTransfers
        let active = model.activeTransfers
        let done = all.filter { $0.info.state == .completed }.count
        let progress = active.isEmpty ? (all.isEmpty ? 0 : Double(done) / Double(all.count))
                                      : active.reduce(0) { $0 + $1.progress } / Double(active.count)
        let speed = active.reduce(0.0) { $0 + $1.speed }
        StatTile(icon: "arrow.up.arrow.down", label: "Transfers",
                 caption: active.isEmpty ? (all.isEmpty ? "Nothing sent yet" : "All done") : "\(active.count) active · \(Fmt.speed(speed))",
                 action: { withAnimation(Theme.spring) { model.section = .transfers } }) {
            HStack {
                Spacer()
                ProgressRing(progress: progress, size: 72, line: 5) {
                    FractionText(a: active.isEmpty ? done : active.count, b: max(all.count, active.count), size: 22)
                }
            }
            .padding(.top, -20)
        }
    }
}

struct NotificationsTile: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let n = model.notifications.first
        StatTile(icon: "bell", label: "Notifications", caption: n == nil ? "All caught up" : "\(model.notifications.count) from your phone",
                 badge: model.notifications.count, action: { withAnimation(Theme.spring) { model.section = .notifications } }) {
            if let n {
                VStack(alignment: .leading, spacing: 2) {
                    Text(n.appName).type(.caption).foregroundStyle(Theme.inkMuted).lineLimit(1)
                    Text(n.title.isEmpty ? n.text : n.title).type(.label).foregroundStyle(Theme.ink).lineLimit(2)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            } else {
                Color.clear
            }
        }
    }
}

struct MessagesTile: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let m = model.messages
        let c = m.conversations.first
        StatTile(icon: "message", label: "Messages", caption: c == nil ? "Text from your Mac" : "\(m.conversations.count) conversations",
                 badge: m.unreadTotal, action: { withAnimation(Theme.spring) { model.section = .messages } }) {
            if let c {
                VStack(alignment: .leading, spacing: 2) {
                    Text(m.displayName(c)).type(.caption).foregroundStyle(Theme.inkMuted).lineLimit(1)
                    Text(c.snippet).type(.label).foregroundStyle(Theme.ink).lineLimit(2)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            } else {
                Color.clear
            }
        }
    }
}

struct ScreenTile: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo

    var body: some View {
        let p = model.phone
        let live = p.streaming && p.frameDevice == device.id
        let viewing = model.screen.streamingTo == device.id
        Button { withAnimation(Theme.spring) { model.section = .phone } } label: {
            VStack(alignment: .leading, spacing: 0) {
                HStack(alignment: .top) {
                    IconCircle(icon: "iphone.gen3", size: 42)
                    Spacer()
                    if viewing {
                        StatusChip(text: "Viewing Mac", kind: .danger, dot: Theme.danger, compact: true)
                    } else {
                        StatusChip(text: live ? "Live" : (device.connected ? "Ready" : "Offline"), kind: .accent, dot: live ? Theme.danger : nil, compact: true)
                    }
                }
                Spacer()
                Text("Phone screen").type(.headline).foregroundStyle(Theme.ink)
                Text(live ? "\(Int(p.fps.rounded())) fps · click to control" : "See and control it live").type(.caption).foregroundStyle(Theme.inkMuted).lineLimit(1)
            }
            .padding(20)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .card(.surface)
            .contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle())
    }
}

struct ClipboardTile: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo?

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                IconCircle(icon: "doc.on.clipboard", size: 42)
                Spacer()
                StatusChip(text: model.settings.clipboardSync ? "Sync on" : "Sync off", kind: model.settings.clipboardSync ? .accent : .sunken, compact: true)
            }
            let s = model.clipboardPreview.trimmingCharacters(in: .whitespacesAndNewlines)
            Text(s.isEmpty ? "Clipboard is empty" : s)
                .type(.caption).foregroundStyle(s.isEmpty ? Theme.inkFaint : Theme.ink)
                .lineLimit(2)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            HStack {
                Text("Clipboard").type(.headline).foregroundStyle(Theme.ink)
                Spacer()
                if let device {
                    CircleButton(icon: "paperplane", size: 36, kind: .primary, help: "Send clipboard to \(device.name)") { model.sendClipboard(device.id) }
                        .disabled(!device.connected)
                }
            }
        }
        .padding(20)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .card(.surface)
        .onAppear { model.clipboard.refreshPreview() }
    }
}

struct SendFilesTile: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo
    @State private var targeted = false

    var body: some View {
        Button { model.pickAndSendFiles(device.id) } label: {
            VStack(alignment: .leading, spacing: 0) {
                HStack {
                    IconCircle(icon: targeted ? "arrow.down.doc" : "arrow.up.doc", size: 42, fill: targeted ? Theme.primary : Theme.surfaceSunken, tint: targeted ? .white : Theme.ink)
                    Spacer()
                    StatusChip(text: "Drop here", icon: "hand.point.up.left", kind: .sunken, compact: true)
                }
                Spacer()
                Text("Send files").type(.headline).foregroundStyle(Theme.ink)
                Text("Drop or click to choose").type(.caption).foregroundStyle(Theme.inkMuted)
            }
            .padding(20)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .card(.surface)
            .overlay { if targeted { DropHighlight(text: "Release to send", radius: Theme.rLG) } }
            .contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle())
        .disabled(!device.connected)
        .dropDestination(for: URL.self) { urls, _ in model.sendFiles(urls, to: device.id); return true } isTargeted: { targeted = $0 && device.connected }
        .animation(Theme.spring, value: targeted)
    }
}

// MARK: - Now playing

struct NowPlayingTile: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo

    var body: some View {
        let state = model.media.phone[device.id].flatMap { $0.isEmpty ? nil : $0 }
        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .top) {
                Artwork(state: state, size: 58)
                VStack(alignment: .leading, spacing: 2) {
                    Text(state?.source.isEmpty == false ? state!.source : "Now playing").type(.caption).foregroundStyle(.white.opacity(0.72)).lineLimit(1)
                    Text(state?.title ?? "Nothing playing").type(.headline).foregroundStyle(.white).lineLimit(1)
                    Text(state?.artist ?? "Start music on \(device.name)").type(.caption).foregroundStyle(.white.opacity(0.72)).lineLimit(1)
                }
                .padding(.leading, 8)
                Spacer(minLength: 8)
                CircleButton(icon: "arrow.up.right", size: 48, kind: .onPrimary, help: "Media") { withAnimation(Theme.spring) { model.section = .media } }
            }
            Spacer(minLength: 8)
            HStack(spacing: 10) {
                CircleButton(icon: "backward", size: 40, kind: .translucent) { model.media.sendAction(device.id, "previous") }
                CircleButton(icon: state?.playing == true ? "pause" : "play", size: 48, kind: .onPrimary) { model.media.sendAction(device.id, "playpause") }
                CircleButton(icon: "forward", size: 40, kind: .translucent) { model.media.sendAction(device.id, "next") }
                Spacer()
                if state?.playing == true {
                    Image(systemName: "waveform").font(.system(size: 22, weight: .light)).foregroundStyle(.white.opacity(0.8))
                        .symbolEffect(.variableColor.iterative, options: .repeat(.continuous))
                }
            }
            .disabled(!device.connected)
        }
        .padding(20)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .card(.primary)
    }
}

struct Artwork: View {
    let state: MediaState?
    var size: CGFloat = 58
    var radius: CGFloat? = nil
    var body: some View {
        ZStack {
            if let data = state?.artworkJPEG, let img = NSImage(data: data) {
                Image(nsImage: img).resizable().aspectRatio(contentMode: .fill)
            } else {
                Color.white.opacity(0.22)
                Image(systemName: "music.note").font(.system(size: size * 0.36, weight: .light)).foregroundStyle(.white)
            }
        }
        .frame(width: size, height: size)
        .clipShape(RoundedRectangle(cornerRadius: radius ?? size * 0.3, style: .continuous))
    }
}

/// Large now-playing card (Media screen). `deviceId == nil` → this Mac.
struct NowPlayingCard: View {
    @Environment(AppModel.self) private var model
    let deviceId: String?
    let state: MediaState
    var tone: Tone = .primary

    private func act(_ a: String, _ v: Double? = nil) {
        if let deviceId { model.media.sendAction(deviceId, a, value: v) } else { model.media.macAction(a, value: v) }
    }

    var body: some View {
        let onP = tone == .primary
        let ink: Color = onP ? .white : Theme.ink
        let muted: Color = onP ? .white.opacity(0.72) : Theme.inkMuted
        HStack(alignment: .center, spacing: 28) {
            ZStack {
                if let data = state.artworkJPEG, let img = NSImage(data: data) {
                    Image(nsImage: img).resizable().aspectRatio(contentMode: .fill)
                } else {
                    (onP ? Color.white.opacity(0.2) : Theme.surfaceSunken)
                    Image(systemName: "music.note").font(.system(size: 54, weight: .ultraLight)).foregroundStyle(ink)
                }
            }
            .frame(width: 180, height: 180)
            .clipShape(RoundedRectangle(cornerRadius: Theme.rLG, style: .continuous))
            .scaleEffect(state.playing ? 1 : 0.95)
            .animation(Theme.spring, value: state.playing)

            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 8) {
                    StatusChip(text: state.source.isEmpty ? (deviceId == nil ? "This Mac" : "Phone") : state.source,
                               icon: deviceId == nil ? "laptopcomputer" : "iphone.gen3", kind: onP ? .accent : .sunken, compact: true)
                    if state.playing {
                        Image(systemName: "waveform").font(.system(size: 14)).foregroundStyle(muted)
                            .symbolEffect(.variableColor.iterative, options: .repeat(.continuous))
                    }
                }
                Text(state.title.isEmpty ? "Unknown" : state.title).type(.title1).foregroundStyle(ink).lineLimit(1).padding(.top, 14)
                Text([state.artist, state.album].filter { !$0.isEmpty }.joined(separator: " — ")).type(.body).foregroundStyle(muted).lineLimit(1).padding(.top, 2)
                Scrubber(state: state, onPrimary: onP) { act("seek", $0) }.padding(.top, 18)
                HStack(spacing: 12) {
                    CircleButton(icon: "backward", size: 46, kind: onP ? .translucent : .sunken) { act("previous") }
                    CircleButton(icon: state.playing ? "pause" : "play", size: 58, kind: onP ? .onPrimary : .primary) { act("playpause") }
                    CircleButton(icon: "forward", size: 46, kind: onP ? .translucent : .sunken) { act("next") }
                    Spacer(minLength: 20)
                    Image(systemName: "speaker").font(.system(size: 13)).foregroundStyle(muted)
                    PillSlider(value: state.volume, tint: onP ? .white : Theme.primary, track: onP ? .white.opacity(0.25) : Theme.surfaceSunken) { act("volume", $0) }
                        .frame(width: 150)
                    Image(systemName: "speaker.wave.3").font(.system(size: 13)).foregroundStyle(muted)
                }
                .padding(.top, 14)
            }
        }
        .padding(28)
        .frame(maxWidth: .infinity, alignment: .leading)
        .card(tone, radius: Theme.rXL)
    }
}

struct Scrubber: View {
    @Environment(AppModel.self) private var model
    let state: MediaState
    var onPrimary = false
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
                        Capsule().fill(onPrimary ? Color.white.opacity(0.25) : Theme.surfaceSunken)
                        Capsule().fill(onPrimary ? Color.white : Theme.primary).frame(width: max(6, g.size.width * frac))
                    }
                    .contentShape(Rectangle())
                    .gesture(DragGesture(minimumDistance: 0)
                        .onChanged { v in dragging = max(0, min(1, v.location.x / g.size.width)) * state.durationMs }
                        .onEnded { _ in if let d = dragging { seek(d) }; dragging = nil })
                }
                .frame(height: 6)
                HStack {
                    Text(time(pos)); Spacer(); Text(time(state.durationMs))
                }
                .font(.outfit(11, .medium)).monospacedDigit()
                .foregroundStyle(onPrimary ? .white.opacity(0.72) : Theme.inkMuted)
            }
        }
        .frame(maxWidth: 520)
    }

    private func time(_ ms: Double) -> String {
        let s = Int(ms / 1000)
        return String(format: "%d:%02d", s / 60, s % 60)
    }
}

// MARK: - Phone controls

/// Volume, ringer, DND and quick buttons. `full` adds camera and power rows.
struct PhoneControlsCard: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo
    var full = false
    var showTitle = true

    var body: some View {
        let p = model.phone
        let st = p.status[device.id] ?? PhoneStatus()
        VStack(alignment: .leading, spacing: 16) {
            if showTitle {
                HStack {
                    Text("Phone controls").type(.headline).foregroundStyle(Theme.ink)
                    Spacer()
                    if !full {
                        CircleButton(icon: "camera.viewfinder", size: 36, kind: .sunken, help: "Phone screenshot") { p.requestScreenshot(device.id) }
                        CircleButton(icon: "lock", size: 36, kind: .sunken, help: "Lock phone") { p.power(device.id, "lock") }
                    }
                }
            }
            HStack(spacing: 12) {
                CircleButton(icon: st.muted ? "speaker.slash" : "speaker.wave.2", size: 36, kind: st.muted ? .danger : .sunken, help: st.muted ? "Unmute" : "Mute") {
                    p.setMuted(device.id, !st.muted)
                }
                PillSlider(value: Double(st.volume ?? 50)) { p.setVolume(device.id, Int($0)) }
                Text(st.volume.map { "\($0)" } ?? "—").font(.outfit(13, .semibold)).monospacedDigit().foregroundStyle(Theme.inkMuted).frame(width: 28, alignment: .trailing)
            }
            let ringer = SegmentSwitch(options: [("normal", "Ring"), ("vibrate", "Vibrate"), ("silent", "Silent")],
                                       selection: Binding(get: { st.ringer ?? "normal" }, set: { p.setRinger(device.id, $0) }))
            let dnd = Toggle(isOn: Binding(get: { st.dnd ?? false }, set: { p.setDnd(device.id, $0) })) {
                Label("DND", systemImage: "moon").font(.orbit(.label)).foregroundStyle(Theme.ink)
            }
            .toggleStyle(.orbit)
            .fixedSize()
            .help("Do Not Disturb")
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 10) { ringer; Spacer(minLength: 4); dnd }
                VStack(alignment: .leading, spacing: 12) {
                    ringer
                    dnd
                }
            }
            if full {
                Text("Camera").type(.caption).foregroundStyle(Theme.inkMuted).padding(.top, 4)
                HStack(spacing: 8) {
                    DayPill(icon: "camera", label: "Back", width: nil, height: 62) { p.takePhoto(device.id, front: false) }
                    DayPill(icon: "person.crop.square", label: "Selfie", width: nil, height: 62) { p.takePhoto(device.id, front: true) }
                    DayPill(icon: "camera.viewfinder", label: "Screen", width: nil, height: 62) { p.requestScreenshot(device.id) }
                }
                .padding(6).background(Capsule().fill(Theme.surfaceSunken))
                Text("Power").type(.caption).foregroundStyle(Theme.inkMuted).padding(.top, 4)
                HStack(spacing: 8) {
                    DayPill(icon: "lock", label: "Lock", width: nil, height: 62) { p.power(device.id, "lock") }
                    DayPill(icon: "power", label: "Power", width: nil, height: 62) { p.power(device.id, "powermenu") }
                    DayPill(icon: "bell.and.waves.left.and.right", label: "Ring", width: nil, height: 62) { model.findPhone(device.id) }
                }
                .padding(6).background(Capsule().fill(Theme.surfaceSunken))
            }
        }
        .disabled(!device.connected)
        .opacity(device.connected ? 1 : 0.5)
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
                    Text(k).type(.caption).foregroundStyle(Theme.inkMuted)
                    Spacer()
                    Text(info[k] ?? "").type(.label).foregroundStyle(Theme.ink).lineLimit(1).truncationMode(.middle)
                }
                .padding(.vertical, 9)
                if i < keys.count - 1 { Rectangle().fill(Theme.surfaceSunken).frame(height: 1) }
            }
        }
    }
}

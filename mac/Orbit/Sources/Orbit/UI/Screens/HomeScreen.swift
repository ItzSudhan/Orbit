import AppKit
import OrbitCore
import SwiftUI

/// Home / Dashboard: greeting + search, feature row, hero for the active device, bento grid,
/// other devices.
struct HomeScreen: View {
    @Environment(AppModel.self) private var model
    @State private var query = ""
    @State private var showConnect = false
    @State private var address = ""

    private let gap = Theme.gap

    var body: some View {
        GeometryReader { geo in
            let width = min(geo.size.width - 64, 1480)
            ScrollView(showsIndicators: false) {
                VStack(alignment: .leading, spacing: 26) {
                    header
                    if model.updater.showBanner, let r = model.updater.available {
                        UpdateBanner(release: r).transition(.opacity.combined(with: .move(edge: .top)))
                    }
                    if query.trimmingCharacters(in: .whitespaces).isEmpty {
                        featureRow
                    } else {
                        searchResults
                    }
                    grid(width)
                    others(width)
                }
                .frame(width: width, alignment: .leading)
                .padding(.top, 22).padding(.bottom, 32)
                .frame(maxWidth: .infinity)
            }
        }
    }

    /// The device shown in the hero: the selected one when paired, else the best paired one.
    private var heroDevice: DeviceInfo? {
        if let d = model.selectedDevice, d.paired { return d }
        return model.primaryDevice
    }

    // MARK: Header

    private var greeting: String {
        let h = Calendar.current.component(.hour, from: .now)
        if h < 5 { return "Up late 🌙" }
        if h < 12 { return "Good morning 👋" }
        if h < 18 { return "Welcome back 👋" }
        return "Good evening 👋"
    }

    private var header: some View {
        GreetingHeader(symbol: model.battery.hasBattery ? "laptopcomputer" : "desktopcomputer", caption: greeting, name: model.settings.deviceName) {
            SearchField(text: $query, placeholder: "Search actions, files, devices…")
                .frame(width: 380)
                .shadow(color: Theme.cardShadow, radius: 12, y: 4)
            CircleButton(icon: "point.3.connected.trianglepath.dotted", size: 52, help: "Connect by address") { showConnect.toggle() }
                .popover(isPresented: $showConnect, arrowEdge: .bottom) { connectPopover }
            CircleButton(icon: "qrcode", size: 52, help: "Pair a device") { model.openQR() }
            CircleButton(icon: "bell", size: 52, dot: !model.notifications.isEmpty, help: "Notifications") {
                withAnimation(Theme.spring) { model.section = .notifications }
            }
        }
    }

    private var connectPopover: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Connect by address").type(.headline)
            Text("A LAN or Tailscale IP. Port 47820 is assumed.").type(.caption).foregroundStyle(Theme.inkMuted)
            HStack(spacing: 8) {
                PillField(placeholder: "100.101.2.3:47820", text: $address, mono: true, fill: Theme.surfaceSunken) {
                    model.connect(address: address); showConnect = false
                }
                .frame(width: 240)
                Button("Dial") { model.connect(address: address); showConnect = false }
                    .buttonStyle(.pill(.primary)).keyboardShortcut(.defaultAction).disabled(address.isEmpty)
            }
        }
        .padding(18)
    }

    // MARK: Feature row / search

    private var featureRow: some View {
        let d = model.primaryDevice
        let off = d?.connected != true
        return HStack(spacing: 0) {
            IconTile(icon: "folder", title: "Files", disabled: off) { go(.files) }
            Spacer(minLength: 4)
            IconTile(icon: "doc.on.clipboard", title: "Clipboard", disabled: off) { if let d { model.sendClipboard(d.id) } }
            Spacer(minLength: 4)
            IconTile(icon: "iphone.gen3", title: "Screen", disabled: off) { go(.phone) }
            Spacer(minLength: 4)
            IconTile(icon: "play.circle", title: "Media") { go(.media) }
            Spacer(minLength: 4)
            IconTile(icon: "message", title: "Messages", badge: model.messages.unreadTotal) { go(.messages) }
            Spacer(minLength: 4)
            IconTile(icon: "paperplane", title: "Send", disabled: off) { if let d { model.pickAndSendFiles(d.id) } }
            Spacer(minLength: 4)
            IconTile(icon: "location.magnifyingglass", title: "Find", disabled: off) { if let d { model.findPhone(d.id) } }
            Spacer(minLength: 4)
            IconTile(icon: "arrow.up.arrow.down", title: "Transfers", badge: model.activeTransfers.count) { go(.transfers) }
            Spacer(minLength: 4)
            IconTile(icon: "command", title: "Commands") { go(.commands) }
            Spacer(minLength: 4)
            IconTile(icon: "square.grid.2x2", title: "All ⌘K") { model.showActions = true }
        }
    }

    private var searchResults: some View {
        let items = ActionCatalog.all(model).filter { $0.matches(query) }
        let devices = model.sortedDevices.filter { $0.name.localizedCaseInsensitiveContains(query) }
        return VStack(alignment: .leading, spacing: 14) {
            SectionTitle("Results", caption: "\(items.count + devices.count) for “\(query)”")
            if items.isEmpty && devices.isEmpty {
                Text("Nothing matches. Try “ping”, “files”, “volume” or a device name.")
                    .type(.body).foregroundStyle(Theme.inkMuted).padding(.vertical, 18)
            } else {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 96, maximum: 120), spacing: 10)], alignment: .leading, spacing: 16) {
                    ForEach(devices, id: \.id) { d in
                        IconTile(icon: d.symbol, title: d.name) {
                            model.selectedDeviceId = d.id
                            query = ""
                            go(.device)
                        }
                    }
                    ForEach(items) { a in
                        IconTile(icon: a.icon, title: a.title) { a.run(); query = "" }
                    }
                }
            }
        }
        .padding(20)
        .card(.surface)
    }

    private func go(_ s: AppSection) { withAnimation(Theme.spring) { model.section = s } }

    // MARK: Bento

    @ViewBuilder private func grid(_ width: CGFloat) -> some View {
        let col = (width - gap * 3) / 4
        let wide = col * 2 + gap
        let tileH: CGFloat = 178
        let heroH = tileH * 2 + gap
        if let d = heroDevice {
            VStack(spacing: gap) {
                HStack(alignment: .top, spacing: gap) {
                    HeroCard(device: d).frame(width: wide, height: heroH)
                    VStack(spacing: gap) {
                        BatteryTile(device: d).frame(height: tileH)
                        TransfersTile().frame(height: tileH)
                    }
                    .frame(width: col)
                    VStack(spacing: gap) {
                        NotificationsTile().frame(height: tileH)
                        if d.can("connectivity") && d.isHandheld {
                            SignalTile(device: d).frame(height: tileH)
                        } else {
                            linkTile(d).frame(height: tileH)
                        }
                    }
                    .frame(width: col)
                }
                HStack(alignment: .top, spacing: gap) {
                    NowPlayingTile(device: d).frame(width: wide, height: 190)
                    ClipboardTile(device: d).frame(width: col, height: 190)
                    if d.can("screen") {
                        ScreenTile(device: d).frame(width: col, height: 190)
                    } else {
                        SendFilesTile(device: d).frame(width: col, height: 190)
                    }
                }
                HStack(alignment: .top, spacing: gap) {
                    Group {
                        if d.can("volume") {
                            PhoneControlsCard(device: d).padding(22).frame(maxHeight: .infinity, alignment: .top).card(.surface)
                        } else {
                            infoCard(d)
                        }
                    }
                    .frame(width: wide, height: 196)
                    if d.can("sms") {
                        MessagesTile().frame(width: col, height: 196)
                    } else {
                        StatTile(icon: "command", label: "Commands", caption: "\(model.settings.commands.count) shared with your devices",
                                 action: { go(.commands) }).frame(width: col, height: 196)
                    }
                    if d.can("screen") {
                        SendFilesTile(device: d).frame(width: col, height: 196)
                    } else {
                        StatTile(icon: "clock", value: Fmt.ago(d.lastSeenMs), label: "Last seen", caption: d.platformLine)
                            .frame(width: col, height: 196)
                    }
                }
            }
        } else {
            HStack(alignment: .top, spacing: gap) {
                PairHeroCard().frame(width: wide, height: heroH)
                VStack(spacing: gap) {
                    StatTile(icon: "dot.radiowaves.left.and.right", value: "\(model.sortedDevices.filter { !$0.paired }.count)",
                             label: "Nearby", caption: "Orbit devices on your networks", action: { go(.discover) }).frame(height: tileH)
                    TransfersTile().frame(height: tileH)
                }
                .frame(width: col)
                VStack(spacing: gap) {
                    ClipboardTile(device: nil).frame(height: tileH)
                    StatTile(icon: "network", value: model.hasTailscale ? "Tailscale" : (model.nodeRunning ? "LAN" : "Off"),
                             label: "Network", caption: model.localAddresses.first ?? "Not listening").frame(height: tileH)
                }
                .frame(width: col)
            }
        }
    }

    private func linkTile(_ d: DeviceInfo) -> some View {
        StatTile(icon: d.linkIcon(tailscaleUp: model.hasTailscale), value: d.linkLabel(tailscaleUp: model.hasTailscale),
                 label: "Link", caption: d.addresses.first ?? "No address")
    }

    private func infoCard(_ d: DeviceInfo) -> some View {
        let info = model.phone.status[d.id]?.info ?? [:]
        return VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text("About \(d.name)").type(.headline)
                Spacer()
                CircleButton(icon: "arrow.clockwise", size: 34, kind: .sunken, help: "Refresh") { model.send(d.id, "system.info.request", [:]) }
            }
            if info.isEmpty {
                Text(d.platformLine).type(.body).foregroundStyle(Theme.inkMuted)
                Spacer()
            } else {
                ScrollView(showsIndicators: false) { SystemInfoList(info: info) }
            }
        }
        .padding(22)
        .card(.surface)
    }

    // MARK: Other devices

    @ViewBuilder private func others(_ width: CGFloat) -> some View {
        let hero = heroDevice?.id
        let paired = model.pairedDevices.filter { $0.id != hero }
        let nearby = model.sortedDevices.filter { !$0.paired }
        VStack(alignment: .leading, spacing: 14) {
            SectionTitle(title: paired.isEmpty ? "Devices" : "Other devices",
                         caption: "\(model.pairedDevices.count) paired · \(nearby.count) nearby") {
                LinkButton(title: "Discover") { go(.discover) }
            }
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: gap), count: width > 1300 ? 4 : 3), spacing: gap) {
                ForEach(paired, id: \.id) { DeviceCard(device: $0) }
                ForEach(nearby.prefix(6), id: \.id) { NearbyDeviceCard(device: $0) }
                AddDeviceCard()
            }
        }
    }
}

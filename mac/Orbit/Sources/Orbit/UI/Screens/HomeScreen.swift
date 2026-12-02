import AppKit
import OrbitCore
import SwiftUI

/// Home: greeting + search, a flat device header, one row of stats, quick actions, then plain
/// sections in two columns and the device list. No cards.
struct HomeScreen: View {
    @Environment(AppModel.self) private var model
    @State private var query = ""
    @State private var showConnect = false
    @State private var showShare = false
    @State private var address = ""
    @State private var dropTargeted = false

    var body: some View {
        ScrollView(showsIndicators: false) {
            VStack(alignment: .leading, spacing: 0) {
                header
                if model.updater.showBanner, let r = model.updater.available {
                    UpdateBanner(release: r).padding(.top, 24)
                        .transition(.opacity.combined(with: .move(edge: .top)))
                }
                if !query.trimmingCharacters(in: .whitespaces).isEmpty {
                    searchResults.padding(.top, 36)
                } else if let d = heroDevice {
                    deviceHeader(d).padding(.top, 40)
                    DeviceStats(device: d).padding(.top, 32)
                    quickActions(d).padding(.top, 28)
                    Hairline().padding(.vertical, 32)
                    columns(d)
                    Hairline().padding(.vertical, 32)
                    devices
                } else {
                    pairHeader.padding(.top, 40)
                    Hairline().padding(.vertical, 32)
                    HStack(alignment: .top, spacing: 56) {
                        clipboardSection(nil)
                        networkSection
                    }
                    Hairline().padding(.vertical, 32)
                    devices
                }
            }
            .frame(maxWidth: 1320, alignment: .leading)
            .padding(.horizontal, Theme.pagePad).padding(.top, 34).padding(.bottom, 40)
            .frame(maxWidth: .infinity)
        }
    }

    /// The device shown on Home: the selected one when paired, else the best paired one.
    private var heroDevice: DeviceInfo? {
        if let d = model.selectedDevice, d.paired { return d }
        return model.primaryDevice
    }

    private func go(_ s: AppSection) { withAnimation(Theme.spring) { model.section = s } }

    // MARK: Header

    private var greeting: String {
        let h = Calendar.current.component(.hour, from: .now)
        if h < 5 { return "Up late" }
        if h < 12 { return "Good morning" }
        if h < 18 { return "Welcome back" }
        return "Good evening"
    }

    private var header: some View {
        HStack(alignment: .center, spacing: 10) {
            VStack(alignment: .leading, spacing: 2) {
                Text(greeting).type(.body).foregroundStyle(Theme.inkMuted)
                Text(model.settings.deviceName).type(.title1).foregroundStyle(Theme.ink).lineLimit(1)
            }
            Spacer(minLength: 16)
            SearchField(text: $query, placeholder: "Search actions, devices…")
                .frame(width: 300)
            CircleButton(icon: "point.3.connected.trianglepath.dotted", size: 38, help: "Connect by address") { showConnect.toggle() }
                .popover(isPresented: $showConnect, arrowEdge: .bottom) { connectPopover }
            CircleButton(icon: "qrcode", size: 38, help: "Pair a device") { model.openQR() }
            CircleButton(icon: "bell", size: 38, dot: !model.notifications.isEmpty, help: "Notifications") { go(.notifications) }
        }
    }

    private var connectPopover: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Connect by address").type(.headline)
            Text("A LAN or Tailscale IP. Port 47820 is assumed.").type(.caption).foregroundStyle(Theme.inkMuted)
            HStack(spacing: 8) {
                PillField(placeholder: "100.101.2.3:47820", text: $address, mono: true) {
                    model.connect(address: address); showConnect = false
                }
                .frame(width: 240)
                Button("Dial") { model.connect(address: address); showConnect = false }
                    .buttonStyle(.pill(.primary)).keyboardShortcut(.defaultAction).disabled(address.isEmpty)
            }
        }
        .padding(18)
    }

    // MARK: Search

    private var searchResults: some View {
        let items = ActionCatalog.all(model).filter { $0.matches(query) }
        let devices = model.sortedDevices.filter { $0.name.localizedCaseInsensitiveContains(query) }
        return FlatSection("Results", caption: "\(items.count + devices.count) for “\(query)”") {
            if items.isEmpty && devices.isEmpty {
                Text("Nothing matches. Try “ping”, “files”, “volume” or a device name.")
                    .type(.body).foregroundStyle(Theme.inkMuted).padding(.vertical, 12)
            } else {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 88, maximum: 110), spacing: 4)], alignment: .leading, spacing: 8) {
                    ForEach(devices, id: \.id) { d in
                        ActionButton(icon: d.symbol, title: d.name) {
                            model.selectedDeviceId = d.id
                            query = ""
                            go(.device)
                        }
                    }
                    ForEach(items) { a in
                        ActionButton(icon: a.icon, title: a.title) { a.run(); query = "" }
                    }
                }
                .padding(.leading, -8)
            }
        }
    }

    // MARK: Device header

    private func deviceHeader(_ d: DeviceInfo) -> some View {
        HStack(alignment: .center, spacing: 20) {
            Image(systemName: d.symbol).font(.system(size: 44, weight: .ultraLight)).foregroundStyle(Theme.primary)
                .frame(width: 64)
            VStack(alignment: .leading, spacing: 6) {
                HStack(spacing: 14) {
                    LinkTag(device: d)
                    Text(d.platformLine).type(.label).foregroundStyle(Theme.inkMuted)
                    if model.screen.streamingTo == d.id { Tag(text: "Viewing your screen", color: Theme.danger, dot: true) }
                }
                Text(d.name).font(.outfit(40, .semibold)).tracking(-0.8).foregroundStyle(Theme.ink).lineLimit(1)
                Text(eyebrow(d)).type(.body).foregroundStyle(Theme.inkMuted).lineLimit(1)
            }
            Spacer(minLength: 16)
            Button { model.selectedDeviceId = d.id; go(.device) } label: { Label("Details", systemImage: "arrow.up.right") }
                .buttonStyle(.pill(.secondary))
            Button { model.pickAndSendFiles(d.id) } label: { Label("Send files", systemImage: "paperplane") }
                .buttonStyle(.pill(.primary))
                .disabled(!d.connected)
        }
        .padding(.vertical, 4)
        .overlay { if dropTargeted { DropHighlight(text: "Drop to send to \(d.name)", radius: Theme.rMD).padding(-10) } }
        .contentShape(Rectangle())
        .dropDestination(for: URL.self) { urls, _ in
            guard d.paired else { return false }
            model.sendFiles(urls, to: d.id)
            return true
        } isTargeted: { dropTargeted = $0 && d.connected }
        .contextMenu { DeviceContextMenu(device: d) }
        .animation(Theme.spring, value: dropTargeted)
    }

    private func eyebrow(_ d: DeviceInfo) -> String {
        if !d.connected { return "Offline · last seen \(Fmt.ago(d.lastSeenMs)) · drop files here to queue them" }
        return "Connected via \(d.linkLabel(tailscaleUp: model.hasTailscale)) · drop files here to send"
    }

    private func quickActions(_ d: DeviceInfo) -> some View {
        let on = d.connected
        return HStack(spacing: 4) {
            ActionButton(icon: "dot.radiowaves.left.and.right", title: "Ping") { model.ping(d.id) }.disabled(!on)
            ActionButton(icon: "location.magnifyingglass", title: "Find") { model.findPhone(d.id) }.disabled(!on)
            ActionButton(icon: "doc.on.clipboard", title: "Clipboard", help: "Send clipboard") { model.sendClipboard(d.id) }.disabled(!on)
            ActionButton(icon: "link", title: "Share", help: "Share a link or text") { showShare = true }.disabled(!on)
                .popover(isPresented: $showShare, arrowEdge: .bottom) { ShareTextPopover(device: d) { showShare = false } }
            if d.can("screen") {
                ActionButton(icon: "iphone.gen3", title: "Screen", help: "Live phone screen") { go(.phone) }.disabled(!on)
                ActionButton(icon: "camera.viewfinder", title: "Screenshot", help: "Phone screenshot") { model.phone.requestScreenshot(d.id) }.disabled(!on)
            }
            ActionButton(icon: "lock", title: "Lock", help: "Lock phone") { model.phone.power(d.id, "lock") }.disabled(!on)
            ActionButton(icon: "command", title: "Commands") { go(.commands) }
            Spacer(minLength: 0)
            ActionButton(icon: "square.grid.2x2", title: "All ⌘K", help: "Every action (⌘K)") { model.showActions = true }
        }
        .padding(.horizontal, -8)
    }

    // MARK: Columns

    private func columns(_ d: DeviceInfo) -> some View {
        HStack(alignment: .top, spacing: 56) {
            VStack(alignment: .leading, spacing: Theme.sectionGap) {
                nowPlaying(d)
                notificationsSection
                if d.can("sms") { messagesSection(d) }
            }
            .frame(maxWidth: .infinity, alignment: .topLeading)
            VStack(alignment: .leading, spacing: Theme.sectionGap) {
                if d.can("volume") {
                    FlatSection("Phone controls") { PhoneControls(device: d) }
                } else {
                    aboutSection(d)
                }
                clipboardSection(d)
                transfersSection
            }
            .frame(width: 380, alignment: .topLeading)
        }
    }

    private func nowPlaying(_ d: DeviceInfo) -> some View {
        let state = model.media.phone[d.id].flatMap { $0.isEmpty ? nil : $0 }
        return FlatSection(title: "Now playing") {
            LinkButton(title: "Media") { go(.media) }
        } content: {
            if let state {
                NowPlayingView(deviceId: d.id, state: state, compact: true).disabled(!d.connected)
            } else {
                quiet("music.note", "Nothing playing", "Start music on \(d.name) to control it here.")
            }
        }
    }

    private var notificationsSection: some View {
        let list = Array(model.notifications.prefix(3))
        return FlatSection(title: "Notifications", caption: model.notifications.isEmpty ? nil : "\(model.notifications.count)") {
            LinkButton(title: "See all") { go(.notifications) }
        } content: {
            if list.isEmpty {
                quiet("bell", "All caught up", "Notifications from your phone show up here.")
            } else {
                RowStack {
                    ForEach(list, id: \.key) { n in
                        Button { go(.notifications) } label: {
                            ListRow(title: n.title.isEmpty ? n.appName : n.title, subtitle: "\(n.appName) · \(n.text)") {
                                AppIcon(n: n, size: 32)
                            } trailing: {
                                Text(n.time, format: .relative(presentation: .named)).type(.caption).foregroundStyle(Theme.inkMuted)
                            }
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, -12)
            }
        }
    }

    private func messagesSection(_ d: DeviceInfo) -> some View {
        let m = model.messages
        let list = Array(m.conversations.prefix(3))
        return FlatSection(title: "Messages", caption: m.unreadTotal > 0 ? "\(m.unreadTotal) unread" : nil) {
            LinkButton(title: "Open") { go(.messages) }
        } content: {
            if list.isEmpty {
                quiet("message", "Text from your Mac", "Conversations from your phone appear here.")
            } else {
                RowStack {
                    ForEach(list) { c in
                        Button { m.open(d.id, threadId: c.threadId); go(.messages) } label: {
                            ListRow(title: m.displayName(c), subtitle: c.snippet) {
                                Avatar(name: m.displayName(c), photo: m.contact(for: c.address)?.photo, size: 32)
                            } trailing: {
                                if c.unread > 0 { CountBadge(count: c.unread) }
                            }
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, -12)
            }
        }
    }

    private func clipboardSection(_ d: DeviceInfo?) -> some View {
        let s = model.clipboardPreview.trimmingCharacters(in: .whitespacesAndNewlines)
        return FlatSection(title: "Clipboard", caption: model.settings.clipboardSync ? "Sync on" : "Sync off") {
            if let d {
                Button { model.sendClipboard(d.id) } label: { Label("Send", systemImage: "paperplane") }
                    .buttonStyle(.pill(.plain, compact: true))
                    .disabled(!d.connected)
                    .help("Send clipboard to \(d.name)")
            }
        } content: {
            Text(s.isEmpty ? "Clipboard is empty" : s)
                .type(.body).foregroundStyle(s.isEmpty ? Theme.inkFaint : Theme.ink)
                .lineLimit(3)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .onAppear { model.clipboard.refreshPreview() }
    }

    @ViewBuilder private var transfersSection: some View {
        let items = Array(model.sortedTransfers.prefix(3))
        if !items.isEmpty {
            FlatSection(title: "Transfers") {
                LinkButton(title: "All") { go(.transfers) }
            } content: {
                VStack(spacing: 0) {
                    ForEach(items) { TransferRow(item: $0, compact: true) }
                }
                .padding(.horizontal, -6)
            }
        }
    }

    private func aboutSection(_ d: DeviceInfo) -> some View {
        let info = model.phone.status[d.id]?.info ?? [:]
        return FlatSection(title: "About") {
            CircleButton(icon: "arrow.clockwise", size: 30, help: "Refresh") { model.send(d.id, "system.info.request", [:]) }
        } content: {
            if info.isEmpty {
                Text(d.platformLine).type(.body).foregroundStyle(Theme.inkMuted)
            } else {
                SystemInfoList(info: info)
            }
        }
    }

    private var networkSection: some View {
        FlatSection("This Mac") {
            StatRow {
                StatItem(label: "Nearby", value: "\(model.sortedDevices.filter { !$0.paired }.count)", caption: "Orbit devices",
                         action: { go(.discover) })
                StatItem(label: "Network", value: model.hasTailscale ? "Tailscale" : (model.nodeRunning ? "LAN" : "Off"),
                         caption: model.localAddresses.first ?? "Not listening")
            }
        }
    }

    private func quiet(_ icon: String, _ title: String, _ text: String) -> some View {
        HStack(spacing: 14) {
            Image(systemName: icon).font(.system(size: 20, weight: .light)).foregroundStyle(Theme.inkFaint).frame(width: 32)
            VStack(alignment: .leading, spacing: 1) {
                Text(title).type(.row).foregroundStyle(Theme.ink)
                Text(text).type(.caption).foregroundStyle(Theme.inkMuted)
            }
        }
        .padding(.vertical, 4)
    }

    // MARK: Nothing paired

    private var pairHeader: some View {
        HStack(alignment: .center, spacing: 20) {
            Image(systemName: "qrcode").font(.system(size: 44, weight: .ultraLight)).foregroundStyle(Theme.primary).frame(width: 64)
            VStack(alignment: .leading, spacing: 6) {
                Tag(text: model.nodeRunning ? "Ready to pair" : "Offline", color: model.nodeRunning ? Theme.success : Theme.danger, dot: true)
                Text("Pair your phone").font(.outfit(40, .semibold)).tracking(-0.8).foregroundStyle(Theme.ink)
                Text("Open Orbit on Android or Windows and scan the code.").type(.body).foregroundStyle(Theme.inkMuted)
            }
            Spacer(minLength: 16)
            Button { go(.discover) } label: { Label("Discover nearby", systemImage: "dot.radiowaves.left.and.right") }
                .buttonStyle(.pill(.secondary))
            Button { model.openQR() } label: { Label("Show pairing QR", systemImage: "qrcode") }
                .buttonStyle(.pill(.primary))
        }
    }

    // MARK: Devices

    private var devices: some View {
        let hero = heroDevice?.id
        let paired = model.pairedDevices.filter { $0.id != hero }
        let nearby = Array(model.sortedDevices.filter { !$0.paired }.prefix(6))
        return FlatSection(title: paired.isEmpty ? "Devices" : "Other devices",
                           caption: "\(model.pairedDevices.count) paired · \(model.sortedDevices.filter { !$0.paired }.count) nearby") {
            LinkButton(title: "Discover") { go(.discover) }
        } content: {
            RowStack {
                ForEach(paired, id: \.id) { DeviceRow(device: $0) }
                ForEach(nearby, id: \.id) { DeviceRow(device: $0) }
                Button { model.openQR() } label: {
                    ListRow(title: "Pair a device", subtitle: "Show the pairing QR code") {
                        RowIcon(icon: "plus", tint: Theme.primary, size: 18)
                    }
                }
                .buttonStyle(.plain)
            }
            .padding(.horizontal, -12)
        }
    }
}

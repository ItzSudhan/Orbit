import AppKit
import OrbitCore
import SwiftUI

/// Device detail ("Personal Card"): TopBar, identity card, bento of every capability.
struct DeviceScreen: View {
    @Environment(AppModel.self) private var model
    private let gap = Theme.gap

    var body: some View {
        GeometryReader { geo in
            let width = min(geo.size.width - 64, 1480)
            VStack(spacing: 18) {
                if let d = model.selectedDevice ?? model.primaryDevice {
                    TopBar(title: d.paired ? "Device" : "Nearby device", subtitle: d.name, back: back) {
                        Menu {
                            DeviceContextMenu(device: d)
                        } label: { CircleGlyph(icon: "ellipsis", size: 48) }
                            .menuStyle(.button).buttonStyle(.plain).menuIndicator(.hidden).fixedSize()
                            .help("More")
                    }
                    .frame(width: width)
                    ScrollView(showsIndicators: false) {
                        VStack(spacing: gap) {
                            identity(d)
                            if d.paired { bento(d, width) } else { pairCTA(d) }
                        }
                        .frame(width: width)
                        .padding(.top, 6).padding(.bottom, 32)
                        .id(d.id)
                    }
                } else {
                    TopBar(title: "Device", back: back).frame(width: width)
                    EmptyState(icon: "iphone.gen3", title: "No device", text: "Pair a phone or PC to see it here.",
                               actionTitle: "Show pairing QR", actionIcon: "qrcode") { model.openQR() }
                }
            }
            .padding(.top, 22)
            .frame(maxWidth: .infinity)
        }
        .onAppear {
            if let d = model.selectedDevice, d.paired, d.connected { model.send(d.id, "system.info.request", [:]) }
        }
    }

    private func back() { withAnimation(Theme.spring) { model.section = .orbit } }

    // MARK: Identity

    private func identity(_ d: DeviceInfo) -> some View {
        HStack(spacing: 18) {
            IconCircle(icon: d.symbol, size: 76, fill: Theme.primary, tint: .white)
            VStack(alignment: .leading, spacing: 6) {
                Text(d.name).type(.title1).foregroundStyle(Theme.ink).lineLimit(1)
                Text(statusText(d)).type(.body).foregroundStyle(Theme.inkMuted).lineLimit(1)
                HStack(spacing: 6) {
                    LinkChip(device: d)
                    StatusChip(text: d.platformLine, icon: d.symbol, kind: .sunken)
                    if let at = model.input.presenterAt, Date().timeIntervalSince(at) < 20, let k = model.input.presenterKey {
                        StatusChip(text: "Presenting · \(Self.arrow(k))", icon: "rectangle.on.rectangle.angled", kind: .primary)
                    }
                    if model.screen.streamingTo == d.id {
                        StatusChip(text: "Viewing your screen", icon: "display", kind: .danger)
                    }
                    if d.identityMismatch {
                        StatusChip(text: "Identity mismatch", icon: "exclamationmark.shield", kind: .danger)
                    }
                }
                .padding(.top, 2)
            }
            Spacer(minLength: 12)
            if d.paired {
                Button { model.ping(d.id) } label: { Label("Ping", systemImage: "dot.radiowaves.left.and.right") }
                    .buttonStyle(.pill(.sunken)).disabled(!d.connected)
                Button { model.pickAndSendFiles(d.id) } label: { Label("Send files", systemImage: "paperplane") }
                    .buttonStyle(.pill(.primary)).disabled(!d.connected)
            }
        }
        .padding(24)
        .card(.surface)
        .help(d.identityMismatch ? "This device presented a different key. The link was closed." : "")
    }

    static func arrow(_ k: String) -> String {
        switch k { case "left", "pageup", "up": "← previous"; default: "next →" }
    }

    private func statusText(_ d: DeviceInfo) -> String {
        if !d.paired { return "Discovered nearby · not paired" }
        if d.connected { return "Connected via \(d.activeTransport?.label ?? "?") · seen \(Fmt.ago(d.lastSeenMs))" }
        return "Offline · last seen \(Fmt.ago(d.lastSeenMs))"
    }

    // MARK: Bento

    @ViewBuilder private func bento(_ d: DeviceInfo, _ width: CGFloat) -> some View {
        let col = (width - gap * 3) / 4
        let wide = col * 2 + gap
        let st = model.phone.status[d.id] ?? PhoneStatus()
        HStack(spacing: gap) {
            BatteryTile(device: d)
            if d.can("connectivity") && d.isHandheld { SignalTile(device: d) } else {
                StatTile(icon: d.linkIcon(tailscaleUp: model.hasTailscale), value: d.linkLabel(tailscaleUp: model.hasTailscale), label: "Link",
                         caption: "\(d.transports.count) transport\(d.transports.count == 1 ? "" : "s")")
            }
            StatTile(icon: "clock", value: Fmt.ago(d.lastSeenMs), label: "Last seen", caption: d.connected ? "Online now" : "Offline")
            StatTile(icon: "mappin.and.ellipse", label: "Address", caption: d.addresses.first ?? "—") {
                VStack(alignment: .leading, spacing: 3) {
                    ForEach(d.addresses.prefix(3), id: \.self) { a in
                        Text(a).font(.system(size: 12, design: .monospaced)).foregroundStyle(Theme.ink).lineLimit(1).truncationMode(.middle)
                            .textSelection(.enabled)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
        }
        .frame(height: 178)

        HStack(alignment: .top, spacing: gap) {
            VStack(spacing: gap) {
                if d.can("volume") || d.can("power") || d.can("camera") {
                    PhoneControlsCard(device: d, full: true).padding(22).card(.surface)
                }
                NowPlayingTile(device: d).frame(height: 190)
            }
            .frame(width: wide)
            VStack(alignment: .leading, spacing: 10) {
                HStack {
                    Text("System").type(.headline)
                    Spacer()
                    CircleButton(icon: "arrow.clockwise", size: 34, kind: .sunken, help: "Refresh") { model.send(d.id, "system.info.request", [:]) }
                        .disabled(!d.connected)
                }
                if st.info.isEmpty {
                    Text(d.connected ? "Waiting for system info…" : "Connect to read system info.").type(.caption).foregroundStyle(Theme.inkMuted)
                } else {
                    SystemInfoList(info: st.info)
                }
                if !d.capabilities.isEmpty {
                    Text("Capabilities").type(.caption).foregroundStyle(Theme.inkMuted).padding(.top, 8)
                    Text(d.capabilities.joined(separator: " · ")).type(.caption).foregroundStyle(Theme.ink)
                }
            }
            .padding(22)
            .frame(width: col, alignment: .topLeading)
            .card(.surface)
            VStack(spacing: gap) {
                if d.can("screen") { ScreenTile(device: d).frame(height: 178) }
                SendFilesTile(device: d).frame(height: 178)
                recentTransfers(d)
            }
            .frame(width: col)
        }
    }

    @ViewBuilder private func recentTransfers(_ d: DeviceInfo) -> some View {
        let items = Array(model.sortedTransfers.filter { $0.info.deviceId == d.id }.prefix(4))
        if !items.isEmpty {
            VStack(alignment: .leading, spacing: 6) {
                HStack {
                    Text("Transfers").type(.headline)
                    Spacer()
                    LinkButton(title: "All") { withAnimation(Theme.spring) { model.section = .transfers } }
                }
                .padding(.horizontal, 6)
                ForEach(items) { TransferRow(item: $0, compact: true) }
            }
            .padding(14)
            .card(.surface)
        }
    }

    // MARK: Pair CTA

    private func pairCTA(_ d: DeviceInfo) -> some View {
        let busy = model.pairingInFlight.contains(d.id)
        return VStack(alignment: .leading, spacing: 12) {
            StatusChip(text: busy ? "Waiting…" : "Not paired", icon: "link")
            Text("\(d.name) is nearby").font(.outfit(30, .semibold)).foregroundStyle(.white)
            Text("Pairing exchanges keys end-to-end. You'll compare a 6-digit code on both screens.")
                .type(.body).foregroundStyle(.white.opacity(0.75))
            HStack(spacing: 10) {
                Button { model.requestPairing(d.id) } label: {
                    Label(busy ? "Waiting for \(d.name)…" : "Pair with \(d.name)", systemImage: "link")
                }
                .buttonStyle(.pill(.onPrimary)).disabled(busy)
                if !d.addresses.isEmpty {
                    Text(d.addresses.joined(separator: "  ·  ")).font(.system(size: 12, design: .monospaced)).foregroundStyle(.white.opacity(0.7))
                }
            }
            .padding(.top, 8)
        }
        .padding(28)
        .frame(maxWidth: .infinity, alignment: .leading)
        .card(.primary, radius: Theme.rXL)
    }
}

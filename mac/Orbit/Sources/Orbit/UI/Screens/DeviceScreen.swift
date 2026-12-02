import AppKit
import OrbitCore
import SwiftUI

/// Device detail: identity header, a row of stats, then plain sections in two columns.
struct DeviceScreen: View {
    @Environment(AppModel.self) private var model
    @State private var dropTargeted = false

    var body: some View {
        Group {
            if let d = model.selectedDevice ?? model.primaryDevice {
                Page(title: d.name, subtitle: statusText(d), scrolls: true, back: back) {
                    if d.paired {
                        Menu {
                            DeviceContextMenu(device: d)
                        } label: { CircleGlyph(icon: "ellipsis", size: 36) }
                            .menuStyle(.button).buttonStyle(.plain).menuIndicator(.hidden).fixedSize()
                            .help("More")
                        Button { model.ping(d.id) } label: { Label("Ping", systemImage: "dot.radiowaves.left.and.right") }
                            .buttonStyle(.pill(.secondary)).disabled(!d.connected)
                        Button { model.pickAndSendFiles(d.id) } label: { Label("Send files", systemImage: "paperplane") }
                            .buttonStyle(.pill(.primary)).disabled(!d.connected)
                    }
                } content: {
                    VStack(alignment: .leading, spacing: 0) {
                        tags(d)
                        if d.paired { detail(d) } else { pairCTA(d).padding(.top, 36) }
                    }
                    .id(d.id)
                }
            } else {
                Page(title: "Device", back: back) {
                    EmptyView()
                } content: {
                    EmptyState(icon: "iphone.gen3", title: "No device", text: "Pair a phone or PC to see it here.",
                               actionTitle: "Show pairing QR", actionIcon: "qrcode") { model.openQR() }
                }
            }
        }
        .onAppear {
            if let d = model.selectedDevice, d.paired, d.connected { model.send(d.id, "system.info.request", [:]) }
        }
    }

    private func back() { withAnimation(Theme.spring) { model.section = .orbit } }

    private func tags(_ d: DeviceInfo) -> some View {
        HStack(spacing: 18) {
            LinkTag(device: d)
            Tag(text: d.platformLine, icon: d.symbol)
            if let at = model.input.presenterAt, Date().timeIntervalSince(at) < 20, let k = model.input.presenterKey {
                Tag(text: "Presenting · \(Self.arrow(k))", icon: "rectangle.on.rectangle.angled", color: Theme.primary)
            }
            if model.screen.streamingTo == d.id {
                Tag(text: "Viewing your screen", color: Theme.danger, dot: true)
            }
            if d.identityMismatch {
                Tag(text: "Identity mismatch", icon: "exclamationmark.shield", color: Theme.danger)
                    .help("This device presented a different key. The link was closed.")
            }
        }
    }

    static func arrow(_ k: String) -> String {
        switch k { case "left", "pageup", "up": "← previous"; default: "next →" }
    }

    private func statusText(_ d: DeviceInfo) -> String {
        if !d.paired { return "Discovered nearby · not paired" }
        if d.connected { return "Connected via \(d.activeTransport?.label ?? "?") · seen \(Fmt.ago(d.lastSeenMs))" }
        return "Offline · last seen \(Fmt.ago(d.lastSeenMs))"
    }

    // MARK: Paired

    private func detail(_ d: DeviceInfo) -> some View {
        let st = model.phone.status[d.id] ?? PhoneStatus()
        return VStack(alignment: .leading, spacing: 0) {
            DeviceStats(device: d, showTransfers: false).padding(.top, 32)
            Hairline().padding(.vertical, 32)
            HStack(alignment: .top, spacing: 56) {
                VStack(alignment: .leading, spacing: Theme.sectionGap) {
                    if d.can("volume") || d.can("power") || d.can("camera") {
                        FlatSection("Controls") { PhoneControls(device: d, full: true).frame(maxWidth: 460, alignment: .leading) }
                    }
                    if let m = model.media.phone[d.id], !m.isEmpty {
                        FlatSection("Now playing") { NowPlayingView(deviceId: d.id, state: m, compact: true).disabled(!d.connected) }
                    }
                    shortcuts(d)
                }
                .frame(maxWidth: .infinity, alignment: .topLeading)
                VStack(alignment: .leading, spacing: Theme.sectionGap) {
                    FlatSection(title: "System") {
                        CircleButton(icon: "arrow.clockwise", size: 30, help: "Refresh") { model.send(d.id, "system.info.request", [:]) }
                            .disabled(!d.connected)
                    } content: {
                        if st.info.isEmpty {
                            Text(d.connected ? "Waiting for system info…" : "Connect to read system info.").type(.body).foregroundStyle(Theme.inkMuted)
                        } else {
                            SystemInfoList(info: st.info)
                        }
                    }
                    if !d.addresses.isEmpty {
                        FlatSection("Addresses") {
                            VStack(alignment: .leading, spacing: 6) {
                                ForEach(d.addresses, id: \.self) { a in
                                    Text(a).font(.system(size: 12, design: .monospaced)).foregroundStyle(Theme.ink)
                                        .lineLimit(1).truncationMode(.middle).textSelection(.enabled)
                                }
                            }
                        }
                    }
                    if !d.capabilities.isEmpty {
                        FlatSection("Capabilities") {
                            Text(d.capabilities.joined(separator: " · ")).type(.caption).foregroundStyle(Theme.inkMuted)
                        }
                    }
                    recentTransfers(d)
                }
                .frame(width: 380, alignment: .topLeading)
            }
        }
    }

    private func shortcuts(_ d: DeviceInfo) -> some View {
        FlatSection("Shortcuts") {
            HStack(spacing: 4) {
                if d.can("screen") {
                    ActionButton(icon: "iphone.gen3", title: "Live screen") { withAnimation(Theme.spring) { model.section = .phone } }
                }
                ActionButton(icon: "location.magnifyingglass", title: "Find") { model.findPhone(d.id) }
                ActionButton(icon: "doc.on.clipboard", title: "Clipboard", help: "Send clipboard") { model.sendClipboard(d.id) }
                ActionButton(icon: "folder", title: "Browse") { withAnimation(Theme.spring) { model.section = .files } }
                ActionButton(icon: "arrow.up.doc", title: "Send files") { model.pickAndSendFiles(d.id) }
            }
            .disabled(!d.connected)
            .padding(.leading, -8)
            Text(dropTargeted ? "Release to send to \(d.name)" : "Or drop files anywhere on this page.")
                .type(.caption).foregroundStyle(dropTargeted ? Theme.primary : Theme.inkMuted)
        }
        .dropDestination(for: URL.self) { urls, _ in model.sendFiles(urls, to: d.id); return true } isTargeted: { dropTargeted = $0 && d.connected }
    }

    @ViewBuilder private func recentTransfers(_ d: DeviceInfo) -> some View {
        let items = Array(model.sortedTransfers.filter { $0.info.deviceId == d.id }.prefix(4))
        if !items.isEmpty {
            FlatSection(title: "Transfers") {
                LinkButton(title: "All") { withAnimation(Theme.spring) { model.section = .transfers } }
            } content: {
                VStack(spacing: 0) { ForEach(items) { TransferRow(item: $0, compact: true) } }
                    .padding(.horizontal, -6)
            }
        }
    }

    // MARK: Pair CTA

    private func pairCTA(_ d: DeviceInfo) -> some View {
        let busy = model.pairingInFlight.contains(d.id)
        return VStack(alignment: .leading, spacing: 12) {
            Text("\(d.name) is nearby").font(.outfit(30, .semibold)).foregroundStyle(Theme.ink)
            Text("Pairing exchanges keys end-to-end. You'll compare a 6-digit code on both screens.")
                .type(.body).foregroundStyle(Theme.inkMuted)
            HStack(spacing: 14) {
                Button { model.requestPairing(d.id) } label: {
                    Label(busy ? "Waiting for \(d.name)…" : "Pair with \(d.name)", systemImage: "link")
                }
                .buttonStyle(.pill(.primary)).disabled(busy)
                if !d.addresses.isEmpty {
                    Text(d.addresses.joined(separator: "  ·  ")).font(.system(size: 12, design: .monospaced)).foregroundStyle(Theme.inkMuted)
                }
            }
            .padding(.top, 8)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

import AppKit
import OrbitCore
import SwiftUI

struct MenuBarLabel: View {
    let model: AppModel
    var body: some View {
        let connected = !model.connectedPaired.isEmpty
        let busy = !model.activeTransfers.isEmpty
        if !busy, let glyph = MenuBarGlyph.image {
            Image(nsImage: glyph).opacity(connected ? 1 : 0.45)
        } else {
            Image(systemName: busy ? "arrow.up.arrow.down.circle.fill" : (connected ? "circle.circle.fill" : "circle.dotted.circle"))
        }
    }
}

struct MenuBarView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openWindow) private var openWindow

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 10) {
                AppIconImage()
                    .frame(width: 34, height: 34)
                VStack(alignment: .leading, spacing: 0) {
                    Text("Orbit").type(.headline).foregroundStyle(Theme.ink)
                    Text(model.nodeRunning ? model.settings.deviceName : (model.nodeError ?? "Offline"))
                        .type(.caption).foregroundStyle(Theme.inkMuted).lineLimit(1)
                }
                Spacer()
                CircleButton(icon: "macwindow", size: 32, help: "Open Orbit") { open(.orbit) }
            }
            .padding(.bottom, 12)

            if let r = model.updater.available {
                divider
                MenuUpdateRow(release: r) {
                    model.updater.showSheet = true
                    open(.orbit)
                }
                .padding(.horizontal, -12)
            }

            if model.pairedDevices.isEmpty {
                divider
                VStack(alignment: .leading, spacing: 10) {
                    Text("No paired devices yet").type(.row).foregroundStyle(Theme.ink)
                    Button { open(.orbit); model.openQR() } label: { Label("Pair a phone", systemImage: "qrcode") }
                        .buttonStyle(.pill(.primary, compact: true))
                }
                .padding(.vertical, 12)
            }

            ForEach(model.pairedDevices, id: \.id) { d in
                divider
                MenuDeviceSection(device: d).padding(.vertical, 12)
            }

            if let pr = model.pairRequest, pr.incoming {
                divider
                VStack(alignment: .leading, spacing: 8) {
                    Text("\(pr.device.name) wants to pair").type(.row).foregroundStyle(Theme.ink)
                    Text(AppModel.formatSAS(pr.sas)).font(.outfit(28, .semibold)).monospacedDigit().foregroundStyle(Theme.primary)
                    HStack {
                        Button("Reject") { model.rejectPairing() }.buttonStyle(.pill(.secondary, compact: true))
                        Button("Pair") { model.acceptPairing() }.buttonStyle(.pill(.primary, compact: true))
                    }
                }
                .padding(.vertical, 12)
            }

            if !model.activeTransfers.isEmpty {
                divider
                VStack(spacing: 0) {
                    ForEach(model.activeTransfers.prefix(3)) { TransferRow(item: $0, compact: true) }
                }
                .padding(.vertical, 6).padding(.horizontal, -6)
            }

            if let n = model.notifications.first {
                divider
                Button { open(.notifications) } label: {
                    ListRow(title: "\(n.appName): \(n.title)", subtitle: n.text) {
                        AppIcon(n: n, size: 28)
                    } trailing: {
                        if model.notifications.count > 1 { CountBadge(count: model.notifications.count - 1) }
                    }
                }
                .buttonStyle(.plain)
                .padding(.horizontal, -12)
            }

            divider
            HStack {
                Button("Settings…") { open(.settings) }.buttonStyle(.pill(.plain, compact: true))
                Spacer()
                Button("Quit Orbit") { NSApp.terminate(nil) }.buttonStyle(.pill(.plain, compact: true))
                    .keyboardShortcut("q")
            }
            .padding(.top, 8)
            .padding(.horizontal, -10)
        }
        .padding(16)
        .frame(width: 340)
        .background(Theme.page)
    }

    private var divider: some View { Hairline() }

    private func open(_ s: AppSection) {
        model.section = s
        openWindow(id: "main")
        NSApp.activate()
    }
}

/// One paired device in the menu bar popover: status line, media and quick actions, all flat.
struct MenuDeviceSection: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo

    var body: some View {
        let on = device.connected
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 10) {
                Image(systemName: device.symbol).font(.system(size: 20, weight: .light)).foregroundStyle(on ? Theme.primary : Theme.inkMuted)
                    .frame(width: 28)
                VStack(alignment: .leading, spacing: 1) {
                    Text(device.name).type(.headline).foregroundStyle(Theme.ink).lineLimit(1)
                    HStack(spacing: 6) {
                        Circle().fill(on ? Theme.success : Theme.inkFaint).frame(width: 6, height: 6)
                        Text(on ? "\(device.linkLabel(tailscaleUp: model.hasTailscale)) · \(device.platform.label)" : "Offline · \(Fmt.ago(device.lastSeenMs))")
                            .type(.caption).foregroundStyle(Theme.inkMuted)
                    }
                }
                Spacer()
                if let b = device.battery {
                    HStack(spacing: 4) {
                        if b.charging { Image(systemName: "bolt.fill").font(.system(size: 10)).foregroundStyle(Theme.success) }
                        Text("\(b.level)%").font(.outfit(15, .semibold)).monospacedDigit()
                            .foregroundStyle(b.level <= 20 && !b.charging ? Theme.danger : Theme.ink)
                    }
                }
            }
            if let m = model.media.phone[device.id], !m.isEmpty {
                HStack(spacing: 10) {
                    Artwork(state: m, size: 32, radius: 7)
                    VStack(alignment: .leading, spacing: 0) {
                        Text(m.title).type(.label).foregroundStyle(Theme.ink).lineLimit(1)
                        Text(m.artist).type(.small).foregroundStyle(Theme.inkMuted).lineLimit(1)
                    }
                    Spacer()
                    CircleButton(icon: "backward.fill", size: 26, help: "Previous") { model.media.sendAction(device.id, "previous") }
                    CircleButton(icon: m.playing ? "pause.fill" : "play.fill", size: 30, kind: .primary, help: m.playing ? "Pause" : "Play") {
                        model.media.sendAction(device.id, "playpause")
                    }
                    CircleButton(icon: "forward.fill", size: 26, help: "Next") { model.media.sendAction(device.id, "next") }
                }
                .disabled(!on)
            }
            HStack(spacing: 0) {
                ActionButton(icon: "dot.radiowaves.left.and.right", title: "Ping") { model.ping(device.id) }
                ActionButton(icon: "location.magnifyingglass", title: "Find") { model.findPhone(device.id) }
                ActionButton(icon: "doc.on.clipboard", title: "Clipboard", help: "Send clipboard") { model.sendClipboard(device.id) }
                ActionButton(icon: "paperplane", title: "Files", help: "Send files") { model.pickAndSendFiles(device.id) }
            }
            .padding(.horizontal, -8)
            .disabled(!on)
        }
    }
}

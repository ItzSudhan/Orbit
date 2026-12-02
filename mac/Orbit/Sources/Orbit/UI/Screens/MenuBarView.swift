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
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 10) {
                AppIconImage()
                    .frame(width: 38, height: 38)
                VStack(alignment: .leading, spacing: 0) {
                    Text("Orbit").type(.headline).foregroundStyle(Theme.ink)
                    Text(model.nodeRunning ? model.settings.deviceName : (model.nodeError ?? "Offline"))
                        .type(.caption).foregroundStyle(Theme.inkMuted).lineLimit(1)
                }
                Spacer()
                CircleButton(icon: "macwindow", size: 36, help: "Open Orbit") { open(.orbit) }
            }

            if let r = model.updater.available {
                MenuUpdateRow(release: r) {
                    model.updater.showSheet = true
                    open(.orbit)
                }
            }

            if model.pairedDevices.isEmpty {
                VStack(spacing: 10) {
                    Text("No paired devices yet").type(.label).foregroundStyle(.white)
                    Button { open(.orbit); model.openQR() } label: { Label("Pair a phone", systemImage: "qrcode") }
                        .buttonStyle(.pill(.onPrimary, compact: true))
                }
                .frame(maxWidth: .infinity).padding(.vertical, 18)
                .card(.primary, radius: Theme.rLG, shadow: false)
            }

            ForEach(model.pairedDevices, id: \.id) { d in MenuDeviceCard(device: d) }

            if let pr = model.pairRequest, pr.incoming {
                VStack(alignment: .leading, spacing: 10) {
                    Text("\(pr.device.name) wants to pair").type(.label).foregroundStyle(Theme.ink)
                    Text(AppModel.formatSAS(pr.sas)).font(.outfit(28, .semibold)).monospacedDigit().foregroundStyle(Theme.primary)
                    HStack {
                        Button("Reject") { model.rejectPairing() }.buttonStyle(.pill(.sunken, compact: true))
                        Button("Pair") { model.acceptPairing() }.buttonStyle(.pill(.primary, compact: true))
                    }
                }
                .padding(14).frame(maxWidth: .infinity, alignment: .leading)
                .card(.accent, radius: Theme.rMD, shadow: false)
            }

            if !model.activeTransfers.isEmpty {
                VStack(spacing: 2) {
                    ForEach(model.activeTransfers.prefix(3)) { TransferRow(item: $0, compact: true) }
                }
                .padding(6)
                .card(.surface, radius: Theme.rMD, shadow: false)
            }

            if let n = model.notifications.first {
                Button { open(.notifications) } label: {
                    HStack(spacing: 10) {
                        AppIcon(n: n, size: 32)
                        VStack(alignment: .leading, spacing: 0) {
                            Text("\(n.appName): \(n.title)").type(.label).foregroundStyle(Theme.ink).lineLimit(1)
                            Text(n.text).type(.caption).foregroundStyle(Theme.inkMuted).lineLimit(1)
                        }
                        Spacer()
                        if model.notifications.count > 1 { CountBadge(count: model.notifications.count - 1) }
                    }
                    .padding(10)
                    .card(.surface, radius: Theme.rMD, shadow: false)
                }
                .buttonStyle(.plain)
            }

            HStack {
                Button("Settings…") { open(.settings) }.buttonStyle(.pill(.secondary, compact: true))
                Spacer()
                Button("Quit Orbit") { NSApp.terminate(nil) }.buttonStyle(.pill(.secondary, compact: true))
                    .keyboardShortcut("q")
            }
        }
        .padding(14)
        .frame(width: 350)
        .background(Theme.canvas)
    }

    private func open(_ s: AppSection) {
        model.section = s
        openWindow(id: "main")
        NSApp.activate()
    }
}

struct MenuDeviceCard: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo

    var body: some View {
        let on = device.connected
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 10) {
                IconCircle(icon: device.symbol, size: 40, fill: .white, tint: Theme.onPrimaryIcon)
                VStack(alignment: .leading, spacing: 1) {
                    Text(device.name).type(.headline).foregroundStyle(on ? .white : Theme.ink).lineLimit(1)
                    Text(on ? "\(device.linkLabel(tailscaleUp: model.hasTailscale)) · \(device.platform.label)" : "Offline · \(Fmt.ago(device.lastSeenMs))")
                        .type(.caption).foregroundStyle(on ? .white.opacity(0.75) : Theme.inkMuted)
                }
                Spacer()
                if let b = device.battery {
                    ProgressRing(progress: Double(b.level) / 100, size: 40, line: 3.5, tint: on ? .white : Theme.primary,
                                 track: on ? .white.opacity(0.25) : Theme.surfaceSunken) {
                        Text("\(b.level)").font(.outfit(12, .semibold)).foregroundStyle(on ? .white : Theme.ink)
                    }
                }
            }
            if let m = model.media.phone[device.id], !m.isEmpty {
                HStack(spacing: 8) {
                    Artwork(state: m, size: 30, radius: 8)
                    VStack(alignment: .leading, spacing: 0) {
                        Text(m.title).type(.label).lineLimit(1)
                        Text(m.artist).type(.small).opacity(0.75).lineLimit(1)
                    }
                    .foregroundStyle(on ? .white : Theme.ink)
                    Spacer()
                    CircleButton(icon: "backward", size: 28, kind: on ? .translucent : .sunken) { model.media.sendAction(device.id, "previous") }
                    CircleButton(icon: m.playing ? "pause" : "play", size: 30, kind: on ? .onPrimary : .primary) { model.media.sendAction(device.id, "playpause") }
                    CircleButton(icon: "forward", size: 28, kind: on ? .translucent : .sunken) { model.media.sendAction(device.id, "next") }
                }
            }
            HStack(spacing: 6) {
                mini("dot.radiowaves.left.and.right", "Ping") { model.ping(device.id) }
                mini("location.magnifyingglass", "Find") { model.findPhone(device.id) }
                mini("doc.on.clipboard", "Clipboard") { model.sendClipboard(device.id) }
                mini("paperplane", "Files") { model.pickAndSendFiles(device.id) }
            }
            .padding(8)
            .background(RoundedRectangle(cornerRadius: Theme.rMD, style: .continuous).fill(on ? Theme.primarySoft : Theme.surfaceSunken))
            .disabled(!on)
            .opacity(on ? 1 : 0.5)
        }
        .padding(14)
        .card(on ? .primary : .surface, radius: Theme.rLG, shadow: false)
    }

    private func mini(_ icon: String, _ title: String, _ action: @escaping () -> Void) -> some View {
        DayPill(icon: icon, label: title, onPrimaryBand: device.connected, width: nil, height: 52, action: action).help(title)
    }
}

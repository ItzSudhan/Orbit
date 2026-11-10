import AppKit
import OrbitCore
import SwiftUI

struct MenuBarLabel: View {
    let model: AppModel
    var body: some View {
        let connected = !model.connectedPaired.isEmpty
        let busy = !model.activeTransfers.isEmpty
        Image(systemName: busy ? "arrow.up.arrow.down.circle.fill" : (connected ? "circle.circle.fill" : "circle.dotted.circle"))
    }
}

struct MenuBarView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openWindow) private var openWindow

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 10) {
                OrbitLogo().frame(width: 26, height: 26)
                VStack(alignment: .leading, spacing: 0) {
                    Text("Orbit").font(.system(size: 15, weight: .bold))
                    Text(model.nodeRunning ? model.settings.deviceName : (model.nodeError ?? "Offline"))
                        .font(.system(size: 11)).foregroundStyle(Color.fg.opacity(0.5)).lineLimit(1)
                }
                Spacer()
                Button { open(.orbit) } label: { Image(systemName: "macwindow") }.buttonStyle(OrbitButtonStyle()).help("Open Orbit")
            }

            if model.pairedDevices.isEmpty {
                VStack(spacing: 8) {
                    Text("No paired devices yet").font(.system(size: 13, weight: .semibold))
                    Button { open(.orbit); model.openQR() } label: { Label("Pair a phone", systemImage: "qrcode") }
                        .buttonStyle(OrbitButtonStyle(tint: Theme.cyan, prominent: true))
                }
                .frame(maxWidth: .infinity).padding(.vertical, 14)
                .background(RoundedRectangle(cornerRadius: 16).fill(Color.fg.opacity(0.05)))
            }

            ForEach(model.pairedDevices, id: \.id) { d in
                MenuDeviceCard(device: d)
            }

            if let pr = model.pairRequest, pr.incoming {
                VStack(alignment: .leading, spacing: 8) {
                    Text("\(pr.device.name) wants to pair").font(.system(size: 12, weight: .semibold))
                    Text(AppModel.formatSAS(pr.sas)).font(.system(size: 26, weight: .bold, design: .monospaced)).foregroundStyle(Theme.cyan)
                    HStack {
                        Button("Reject") { model.rejectPairing() }.buttonStyle(OrbitButtonStyle(tint: Theme.red))
                        Button("Pair") { model.acceptPairing() }.buttonStyle(OrbitButtonStyle(tint: Theme.mint, prominent: true))
                    }
                }
                .padding(12).frame(maxWidth: .infinity, alignment: .leading)
                .background(RoundedRectangle(cornerRadius: 14).fill(Theme.cyan.opacity(0.1)))
            }

            if !model.activeTransfers.isEmpty {
                VStack(spacing: 6) {
                    ForEach(model.activeTransfers.prefix(3)) { TransferRow(item: $0, compact: true) }
                }
            }

            if let n = model.notifications.first {
                Button { open(.notifications) } label: {
                    HStack(spacing: 8) {
                        Image(systemName: "bell.badge.fill").foregroundStyle(Theme.pink)
                        VStack(alignment: .leading, spacing: 0) {
                            Text("\(n.appName): \(n.title)").font(.system(size: 11, weight: .semibold)).lineLimit(1)
                            Text(n.text).font(.system(size: 10)).foregroundStyle(Color.fg.opacity(0.5)).lineLimit(1)
                        }
                        Spacer()
                        if model.notifications.count > 1 {
                            Text("+\(model.notifications.count - 1)").font(.system(size: 10, weight: .bold)).foregroundStyle(Color.fg.opacity(0.5))
                        }
                    }
                    .padding(10)
                    .background(RoundedRectangle(cornerRadius: 12).fill(Color.fg.opacity(0.05)))
                }
                .buttonStyle(.plain)
            }

            Divider().opacity(0.3)
            HStack {
                Button("Settings…") { open(.settings) }.buttonStyle(.plain).font(.system(size: 12)).foregroundStyle(Color.fg.opacity(0.7))
                Spacer()
                Button("Quit Orbit") { NSApp.terminate(nil) }.buttonStyle(.plain).font(.system(size: 12)).foregroundStyle(Color.fg.opacity(0.7))
                    .keyboardShortcut("q")
            }
        }
        .padding(14)
        .frame(width: 340)
        .background {
            ZStack {
                LinearGradient(colors: [.windowTop, .windowBottom], startPoint: .top, endPoint: .bottom)
            }
        }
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
        let c = device.connected ? Theme.transport(device.activeTransport) : Color.fg.opacity(0.35)
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 10) {
                ZStack {
                    Circle().fill(c.opacity(0.18)).frame(width: 38, height: 38)
                    Image(systemName: device.symbol).font(.system(size: 16)).foregroundStyle(Color.fg)
                }
                .glow(c, radius: 6, active: device.connected)
                VStack(alignment: .leading, spacing: 1) {
                    Text(device.name).font(.system(size: 13, weight: .bold))
                    HStack(spacing: 4) {
                        if let t = device.activeTransport, device.connected {
                            Image(systemName: t.icon).font(.system(size: 9))
                            Text(t.label)
                        } else {
                            Text("Offline · \(Fmt.ago(device.lastSeenMs))")
                        }
                    }
                    .font(.system(size: 10, weight: .medium)).foregroundStyle(c)
                }
                Spacer()
                if let b = device.battery {
                    BatteryRing(level: Int(b.level), charging: b.charging, size: 40, line: 4)
                }
            }
            if let m = model.media.phone[device.id], !m.isEmpty {
                HStack(spacing: 8) {
                    if let a = m.artworkJPEG.flatMap({ NSImage(data: $0) }) {
                        Image(nsImage: a).resizable().frame(width: 26, height: 26).clipShape(RoundedRectangle(cornerRadius: 6))
                    } else {
                        Image(systemName: "music.note").frame(width: 26, height: 26)
                    }
                    VStack(alignment: .leading, spacing: 0) {
                        Text(m.title).font(.system(size: 11, weight: .semibold)).lineLimit(1)
                        Text(m.artist).font(.system(size: 10)).foregroundStyle(Color.fg.opacity(0.5)).lineLimit(1)
                    }
                    Spacer()
                    Button { model.media.sendAction(device.id, "previous") } label: { Image(systemName: "backward.fill") }.buttonStyle(.plain)
                    Button { model.media.sendAction(device.id, "playpause") } label: { Image(systemName: m.playing ? "pause.fill" : "play.fill") }.buttonStyle(.plain)
                    Button { model.media.sendAction(device.id, "next") } label: { Image(systemName: "forward.fill") }.buttonStyle(.plain)
                }
                .font(.system(size: 12))
                .padding(8)
                .background(RoundedRectangle(cornerRadius: 10).fill(Color.fg.opacity(0.05)))
            }
            HStack(spacing: 6) {
                mini("dot.radiowaves.left.and.right", "Ping") { model.ping(device.id) }
                mini("iphone.radiowaves.left.and.right", "Find") { model.findPhone(device.id) }
                mini("doc.on.clipboard", "Clipboard") { model.sendClipboard(device.id) }
                mini("paperplane.fill", "Files") { model.pickAndSendFiles(device.id) }
            }
            .disabled(!device.connected)
            .opacity(device.connected ? 1 : 0.4)
        }
        .padding(12)
        .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(Color.fg.opacity(0.06)))
        .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).strokeBorder(c.opacity(0.25)))
    }

    private func mini(_ icon: String, _ title: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(spacing: 4) {
                Image(systemName: icon).font(.system(size: 13, weight: .semibold))
                Text(title).font(.system(size: 9, weight: .semibold))
            }
            .frame(maxWidth: .infinity).padding(.vertical, 7)
            .background(RoundedRectangle(cornerRadius: 10).fill(Color.fg.opacity(0.07)))
        }
        .buttonStyle(PressableStyle())
        .help(title)
    }
}

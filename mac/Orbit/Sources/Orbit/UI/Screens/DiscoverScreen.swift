import OrbitCore
import SwiftUI

/// Nearby (discovered, unpaired) devices, pairing entry points and manual connect.
struct DiscoverScreen: View {
    @Environment(AppModel.self) private var model
    @State private var address = ""

    var body: some View {
        let nearby = model.sortedDevices.filter { !$0.paired }
        Page(title: "Discover", subtitle: nearby.isEmpty ? "Looking for Orbit devices on your networks…" : "\(nearby.count) nearby", scrolls: true) {
            CircleButton(icon: "arrow.clockwise", size: 38, help: "Rescan") { model.node?.networkChanged() }
            Button { model.openQR() } label: { Label("Pair with QR", systemImage: "qrcode") }
                .buttonStyle(.pill(.primary))
        } content: {
            VStack(alignment: .leading, spacing: 0) {
                HStack(alignment: .center, spacing: 48) {
                    scanning
                    Hairline(vertical: true).frame(height: 120)
                    connect.frame(width: 400)
                }

                Hairline().padding(.vertical, 32)

                FlatSection("Nearby", caption: nearby.isEmpty ? "None yet" : "Pair, then compare the code on both screens") {
                    RowStack {
                        ForEach(nearby, id: \.id) { DeviceRow(device: $0) }
                        Button { model.openQR() } label: {
                            ListRow(title: "Pair with a QR code", subtitle: "Works across networks via Tailscale or the relay") {
                                RowIcon(icon: "qrcode", tint: Theme.primary)
                            }
                        }
                        .buttonStyle(.plain)
                    }
                    .padding(.horizontal, -12)
                }

                if !model.pairedDevices.isEmpty {
                    FlatSection("Paired", caption: "\(model.connectedPaired.count) connected") {
                        RowStack {
                            ForEach(model.pairedDevices, id: \.id) { DeviceRow(device: $0) }
                        }
                        .padding(.horizontal, -12)
                    }
                    .padding(.top, Theme.sectionGap)
                }
            }
        }
    }

    private var scanning: some View {
        HStack(spacing: 24) {
            RadarPulse(paused: !model.windowVisible).frame(width: 112, height: 112)
            VStack(alignment: .leading, spacing: 6) {
                Tag(text: model.nodeRunning ? "Scanning" : "Offline", color: model.nodeRunning ? Theme.success : Theme.danger, dot: true)
                Text("Find your devices").type(.title1).foregroundStyle(Theme.ink)
                Text("Open Orbit on your phone or PC on the same Wi-Fi, or scan the pairing QR to link across networks.")
                    .type(.body).foregroundStyle(Theme.inkMuted).lineLimit(3)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private var connect: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                Text("Connect by address").type(.headline)
                if model.hasTailscale { Tag(text: "Tailscale up", color: Theme.success, dot: true) }
            }
            Text("Dial a LAN or Tailscale IP. Port 47820 is assumed.").type(.caption).foregroundStyle(Theme.inkMuted)
            HStack(spacing: 8) {
                PillField(placeholder: "100.101.2.3:47820", text: $address, mono: true) { model.connect(address: address) }
                Button("Dial") { model.connect(address: address) }
                    .buttonStyle(.pill(.primary))
                    .disabled(address.isEmpty)
            }
            if !model.localAddresses.isEmpty {
                Text("This Mac: " + model.localAddresses.joined(separator: "  ·  "))
                    .font(.system(size: 11, design: .monospaced)).foregroundStyle(Theme.inkMuted).lineLimit(1).truncationMode(.middle).textSelection(.enabled)
            }
        }
    }
}

/// Expanding primary rings around this Mac; paused when the window is hidden.
struct RadarPulse: View {
    var paused = false
    var body: some View {
        TimelineView(.animation(minimumInterval: 1 / 24, paused: paused)) { ctx in
            let t = ctx.date.timeIntervalSinceReferenceDate
            Canvas { g, s in
                let c = CGPoint(x: s.width / 2, y: s.height / 2)
                for i in 0..<3 {
                    let f = (t / 2.6 + Double(i) / 3).truncatingRemainder(dividingBy: 1)
                    let r = 14 + f * (s.width / 2 - 14)
                    g.stroke(Path(ellipseIn: CGRect(x: c.x - r, y: c.y - r, width: r * 2, height: r * 2)),
                             with: .color(Theme.primary.opacity(0.7 * (1 - f))), lineWidth: 1.5)
                }
                g.fill(Path(ellipseIn: CGRect(x: c.x - 20, y: c.y - 20, width: 40, height: 40)), with: .color(Theme.primary))
            }
            .overlay(Image(systemName: "laptopcomputer").font(.system(size: 15)).foregroundStyle(.white))
        }
    }
}

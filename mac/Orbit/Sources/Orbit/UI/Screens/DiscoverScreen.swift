import OrbitCore
import SwiftUI

/// Nearby (discovered, unpaired) devices, pairing entry points and manual connect.
struct DiscoverScreen: View {
    @Environment(AppModel.self) private var model
    @State private var address = ""

    var body: some View {
        let nearby = model.sortedDevices.filter { !$0.paired }
        ScreenScaffold(title: "Discover", subtitle: nearby.isEmpty ? "Looking for Orbit devices on your networks…" : "\(nearby.count) nearby", scrolls: true) {
            CircleButton(icon: "arrow.clockwise", help: "Rescan") { model.node?.networkChanged() }
            Button { model.openQR() } label: { Label("Pair with QR", systemImage: "qrcode") }
                .buttonStyle(.pill(.primary))
        } content: {
            VStack(alignment: .leading, spacing: Theme.gap) {
                HStack(alignment: .top, spacing: Theme.gap) {
                    radarCard
                    connectCard
                }
                .frame(height: 230)

                SectionTitle("Nearby", caption: nearby.isEmpty ? "None yet" : "Tap Pair, then compare the code")
                    .padding(.top, 8)
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 300), spacing: Theme.gap)], spacing: Theme.gap) {
                    ForEach(nearby, id: \.id) { NearbyDeviceCard(device: $0) }
                    AddDeviceCard()
                }

                if !model.pairedDevices.isEmpty {
                    SectionTitle("Paired", caption: "\(model.connectedPaired.count) connected").padding(.top, 8)
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 300), spacing: Theme.gap)], spacing: Theme.gap) {
                        ForEach(model.pairedDevices, id: \.id) { DeviceCard(device: $0) }
                    }
                }
            }
        }
    }

    private var radarCard: some View {
        HStack(spacing: 22) {
            RadarPulse(paused: !model.windowVisible).frame(width: 130, height: 130)
            VStack(alignment: .leading, spacing: 6) {
                StatusChip(text: model.nodeRunning ? "Scanning" : "Offline", icon: model.nodeRunning ? "dot.radiowaves.left.and.right" : "exclamationmark.triangle")
                Text("Find your devices").type(.title1).foregroundStyle(.white).padding(.top, 6)
                Text("Open Orbit on your phone or PC on the same Wi-Fi, or scan the pairing QR to link across networks (Tailscale or relay).")
                    .type(.body).foregroundStyle(.white.opacity(0.75)).lineLimit(3)
            }
            Spacer(minLength: 0)
        }
        .padding(26)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        .card(.primary, radius: Theme.rXL)
    }

    private var connectCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                IconCircle(icon: "point.3.connected.trianglepath.dotted", size: 44)
                Spacer()
                if model.hasTailscale { StatusChip(text: "Tailscale up", icon: "checkmark", kind: .accent, compact: true) }
            }
            Text("Connect by address").type(.headline)
            Text("Dial a LAN or Tailscale IP. Port 47820 is assumed.").type(.caption).foregroundStyle(Theme.inkMuted)
            HStack(spacing: 8) {
                PillField(placeholder: "100.101.2.3:47820", text: $address, mono: true, fill: Theme.surfaceSunken) { model.connect(address: address) }
                CircleButton(icon: "arrow.right", size: 46, kind: .primary, help: "Dial") { model.connect(address: address) }
                    .disabled(address.isEmpty)
            }
            if !model.localAddresses.isEmpty {
                Text("This Mac: " + model.localAddresses.joined(separator: "  ·  "))
                    .font(.system(size: 11, design: .monospaced)).foregroundStyle(Theme.inkMuted).lineLimit(1).truncationMode(.middle).textSelection(.enabled)
            }
        }
        .padding(22)
        .frame(width: 420)
        .frame(maxHeight: .infinity, alignment: .topLeading)
        .card(.surface)
    }
}

/// Expanding white rings; paused when the window is hidden.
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
                             with: .color(.white.opacity(0.8 * (1 - f))), lineWidth: 1.5)
                }
                g.fill(Path(ellipseIn: CGRect(x: c.x - 22, y: c.y - 22, width: 44, height: 44)), with: .color(.white))
            }
            .overlay(Image(systemName: "laptopcomputer").font(.system(size: 17)).foregroundStyle(Theme.onPrimaryIcon))
        }
    }
}

import OrbitCore
import SwiftUI

/// Nearby (discovered, unpaired) devices, pairing entry points and manual connect.
struct DiscoverScreen: View {
    @Environment(AppModel.self) private var model
    @State private var address = ""

    var body: some View {
        let nearby = model.sortedDevices.filter { !$0.paired }
        ScrollView(showsIndicators: false) {
            VStack(alignment: .leading, spacing: 20) {
                HStack(alignment: .bottom) {
                    SectionHeader(title: "Discover", subtitle: nearby.isEmpty ? "Looking for Orbit devices on your networks…" : "\(nearby.count) nearby")
                    Spacer()
                    Button { model.node?.networkChanged() } label: { Label("Rescan", systemImage: "arrow.clockwise") }
                        .buttonStyle(OrbitButtonStyle())
                    Button { model.openQR() } label: { Label("Pair with QR", systemImage: "qrcode") }
                        .buttonStyle(OrbitButtonStyle(prominent: true))
                }

                if nearby.isEmpty {
                    HStack(spacing: 18) {
                        RadarPulse().frame(width: 74, height: 74)
                        VStack(alignment: .leading, spacing: 4) {
                            Text("Nothing nearby yet").font(.system(size: 15, weight: .semibold)).foregroundStyle(Color.fg)
                            Text("Open Orbit on your phone on the same Wi-Fi, or scan the pairing QR to link across networks (Tailscale or relay).")
                                .font(.system(size: 12)).foregroundStyle(Color.fg.opacity(0.55))
                        }
                        Spacer()
                    }
                    .padding(22)
                    .glass(26)
                } else {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 280), spacing: 14)], spacing: 14) {
                        ForEach(nearby, id: \.id) { d in NearbyCard(device: d) }
                    }
                }

                VStack(alignment: .leading, spacing: 12) {
                    Text("Connect by address").font(.system(size: 16, weight: .bold)).foregroundStyle(Color.fg)
                    Text("Dial a LAN or Tailscale IP directly. Port 47820 is assumed if you leave it out.")
                        .font(.system(size: 12)).foregroundStyle(Color.fg.opacity(0.55))
                    HStack {
                        TextField("100.101.2.3:47820", text: $address)
                            .textFieldStyle(.plain)
                            .font(.system(size: 13, design: .monospaced))
                            .padding(.horizontal, 14).padding(.vertical, 10)
                            .background(Capsule().fill(Color.inset))
                            .onSubmit { model.connect(address: address) }
                        Button("Dial") { model.connect(address: address) }
                            .buttonStyle(OrbitButtonStyle(prominent: true))
                            .disabled(address.isEmpty)
                    }
                    if !model.localAddresses.isEmpty {
                        Text("This Mac: " + model.localAddresses.joined(separator: "  ·  "))
                            .font(.system(size: 11, design: .monospaced)).foregroundStyle(Color.fg.opacity(0.45)).textSelection(.enabled)
                    }
                }
                .padding(22)
                .glass(26)

                if !model.pairedDevices.isEmpty {
                    Text("Paired").font(.system(size: 16, weight: .bold)).foregroundStyle(Color.fg).padding(.top, 4)
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 280), spacing: 14)], spacing: 14) {
                        ForEach(model.pairedDevices, id: \.id) { d in NearbyCard(device: d) }
                    }
                }
            }
            .padding(.horizontal, 30).padding(.top, 10).padding(.bottom, 30)
        }
    }
}

struct NearbyCard: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo
    @State private var hover = false

    var body: some View {
        HStack(spacing: 14) {
            Orb(symbol: device.symbol, size: 52, glow: device.connected ? Theme.mint : Theme.periwinkle, glowStrength: device.connected ? 0.5 : 0.2)
                .frame(width: 64, height: 64)
            VStack(alignment: .leading, spacing: 3) {
                Text(device.name).font(.system(size: 15, weight: .semibold)).foregroundStyle(Color.fg).lineLimit(1)
                Text(detail).font(.system(size: 11, weight: .medium)).foregroundStyle(Color.fg.opacity(0.5)).lineLimit(1)
            }
            Spacer()
            if device.paired {
                Button("Open") {
                    model.selectedDeviceId = device.id
                    withAnimation { model.section = .orbit }
                }
                .buttonStyle(OrbitButtonStyle())
            } else {
                let busy = model.pairingInFlight.contains(device.id)
                Button(busy ? "Pairing…" : "Pair") { model.requestPairing(device.id) }
                    .buttonStyle(OrbitButtonStyle(prominent: true))
                    .disabled(busy)
            }
        }
        .padding(16)
        .tile(22, hover: hover)
        .onHover { hover = $0 }
    }

    private var detail: String {
        let kind = "\(device.platform)".capitalized
        if device.connected, let t = device.activeTransport { return "\(kind) · \(t.label)" }
        if let a = device.addresses.first { return "\(kind) · \(a)" }
        return "\(kind) · last seen \(Fmt.ago(device.lastSeenMs))"
    }
}

struct RadarPulse: View {
    var body: some View {
        TimelineView(.animation(minimumInterval: 1 / 30)) { ctx in
            let t = ctx.date.timeIntervalSinceReferenceDate
            Canvas { g, s in
                let c = CGPoint(x: s.width / 2, y: s.height / 2)
                for i in 0..<3 {
                    let f = (t / 2.4 + Double(i) / 3).truncatingRemainder(dividingBy: 1)
                    let r = 8 + f * (s.width / 2 - 8)
                    g.stroke(Path(ellipseIn: CGRect(x: c.x - r, y: c.y - r, width: r * 2, height: r * 2)),
                             with: .color(Theme.periwinkle.opacity(1 - f)), lineWidth: 1.5)
                }
                g.fill(Path(ellipseIn: CGRect(x: c.x - 6, y: c.y - 6, width: 12, height: 12)), with: .color(Theme.periwinkle))
            }
        }
    }
}

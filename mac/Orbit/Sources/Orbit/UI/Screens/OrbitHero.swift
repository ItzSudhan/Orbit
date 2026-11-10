import OrbitCore
import SwiftUI

/// Accumulates orbital phase with variable speed (slows down while hovering / dragging).
/// Deliberately not observed: it's advanced from inside the TimelineView body.
final class OrbitClock {
    var phase: Double = 0
    var speed: Double = 1
    var last: Double?

    func advance(to t: Double, slow: Bool) -> Double {
        let target = slow ? 0.08 : 1.0
        if let last {
            let dt = min(0.1, max(0, t - last))
            speed += (target - speed) * min(1, dt * 4)
            phase += dt * speed
        }
        last = t
        return phase
    }
}

struct Sparkle { let x, y, size, phase, speed: Double }

@MainActor
private let sparkles: [Sparkle] = (0..<16).map { _ in
    Sparkle(x: .random(in: 0.08...0.92), y: .random(in: 0.08...0.92), size: .random(in: 3...6),
            phase: .random(in: 0...(2 * .pi)), speed: .random(in: 0.4...1.1))
}

struct PlanetSlot: Identifiable {
    let device: DeviceInfo
    let point: CGPoint
    let depth: Double   // 0 far (top) … 1 near (bottom)
    var id: String { device.id }
}

/// Orbit geometry: concentric ellipses (y squashed).
private let squash = 0.55
private let ringFractions: [Double] = [0.30, 0.50, 0.72, 1.0]

struct OrbitHero: View {
    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var scheme
    var paused: Bool
    @State private var clock = OrbitClock()
    @State private var hovered: String?
    @State private var dropTarget: String?

    var body: some View {
        GeometryReader { geo in
            let size = geo.size
            let center = CGPoint(x: size.width / 2, y: size.height / 2 - 10)
            let maxR = max(140, min(size.width / 2 - 30, (size.height / 2 - 40) / squash))
            let anyActive = model.devices.keys.contains { isActive($0, at: .now) }
            TimelineView(.animation(minimumInterval: anyActive ? 1 / 60 : 1 / 30, paused: paused)) { ctx in
                let t = ctx.date.timeIntervalSinceReferenceDate
                let phase = clock.advance(to: t, slow: hovered != nil || dropTarget != nil)
                let slots = layout(phase: phase, center: center, maxR: maxR)
                ZStack {
                    Canvas { g, s in
                        drawSparkles(g, s, t)
                        drawRings(g, center, maxR)
                        drawSatellites(g, center, maxR, phase)
                        drawCoreHalo(g, center, t, now: ctx.date)
                        for slot in slots { drawBeam(g, center, slot, t, now: ctx.date) }
                    }
                    CoreNode(name: model.settings.deviceName, online: model.nodeRunning, t: t)
                        .position(x: center.x, y: center.y - 22)
                    ForEach(slots) { slot in
                        PlanetView(device: slot.device, depth: slot.depth,
                                   selected: model.selectedDeviceId == slot.id,
                                   transfer: model.activeTransfers.first { $0.info.deviceId == slot.id },
                                   active: isActive(slot.id, at: ctx.date), t: t,
                                   hovered: Binding(get: { hovered == slot.id }, set: { hovered = $0 ? slot.id : (hovered == slot.id ? nil : hovered) }),
                                   dropTarget: Binding(get: { dropTarget == slot.id }, set: { dropTarget = $0 ? slot.id : (dropTarget == slot.id ? nil : dropTarget) }))
                            .position(x: slot.point.x, y: slot.point.y + 44)
                            .zIndex(slot.depth)
                    }
                    if model.devices.isEmpty {
                        EmptyOrbitHint().position(x: center.x, y: center.y + maxR * squash * 0.72 + 70)
                    }
                }
            }
        }
    }

    private func isActive(_ id: String, at now: Date) -> Bool {
        if let a = model.activity[id], now.timeIntervalSince(a) < 2.5 { return true }
        return model.activeTransfers.contains { $0.info.deviceId == id && $0.info.state == .inProgress }
    }

    private func layout(phase: Double, center: CGPoint, maxR: Double) -> [PlanetSlot] {
        let devs = model.sortedDevices
        let inner = devs.filter(\.paired), outer = devs.filter { !$0.paired }
        var out: [PlanetSlot] = []
        // Devices sit on an arc (paired: bottom half, nearby: top half) and sway gently, so they never
        // collide with the Mac's name pill.
        func place(_ list: [DeviceInfo], radius: Double, speed: Double, offset: Double) {
            let n = list.count
            for (i, d) in list.enumerated() {
                let spread = n <= 1 ? 0 : min(0.75 * .pi, Double(n - 1) * 0.42 * .pi / 1.5)
                let base = n <= 1 ? offset : offset - spread / 2 + spread * Double(i) / Double(n - 1)
                let a = base + 0.22 * sin(phase * speed + Double(i) * 1.7)
                let x = center.x + cos(a) * radius
                let y = center.y + sin(a) * radius * squash
                out.append(PlanetSlot(device: d, point: CGPoint(x: x, y: y), depth: (sin(a) + 1) / 2))
            }
        }
        // Start the first paired device at the bottom of its orbit (like the reference), then drift slowly.
        place(inner, radius: maxR * ringFractions[2], speed: 0.18, offset: .pi / 2)
        // Nearby (unpaired) devices: alternate upper-left / upper-right of the outer ring, never top-centre
        // (where they'd sit on the Mac's orb).
        for (i, d) in outer.enumerated() {
            let step = Double(i / 2) * 0.13 * .pi
            let base = i % 2 == 0 ? 1.16 * .pi + step : 1.84 * .pi - step
            let a = base + 0.05 * sin(phase * 0.14 + Double(i) * 1.3)
            let r = maxR * ringFractions[3]
            out.append(PlanetSlot(device: d, point: CGPoint(x: center.x + cos(a) * r, y: center.y + sin(a) * r * squash), depth: (sin(a) + 1) / 2))
        }
        return out
    }

    // MARK: Canvas drawing

    private var dark: Bool { scheme == .dark }

    private func ellipse(_ c: CGPoint, _ r: Double) -> CGRect {
        CGRect(x: c.x - r, y: c.y - r * squash, width: r * 2, height: r * 2 * squash)
    }

    /// Four-point sparkle stars.
    private func drawSparkles(_ g: GraphicsContext, _ s: CGSize, _ t: Double) {
        for sp in sparkles {
            let tw = 0.45 + 0.55 * (0.5 + 0.5 * sin(t * sp.speed + sp.phase))
            let c = CGPoint(x: sp.x * s.width, y: sp.y * s.height)
            let r = sp.size * (0.8 + 0.2 * tw)
            var p = Path()
            p.move(to: CGPoint(x: c.x, y: c.y - r))
            p.addQuadCurve(to: CGPoint(x: c.x + r, y: c.y), control: c)
            p.addQuadCurve(to: CGPoint(x: c.x, y: c.y + r), control: c)
            p.addQuadCurve(to: CGPoint(x: c.x - r, y: c.y), control: c)
            p.addQuadCurve(to: CGPoint(x: c.x, y: c.y - r), control: c)
            g.fill(p, with: .color(Theme.periwinkle.opacity((dark ? 0.6 : 0.45) * tw)))
        }
    }

    private func drawRings(_ g: GraphicsContext, _ c: CGPoint, _ maxR: Double) {
        for (i, f) in ringFractions.enumerated() {
            let rect = ellipse(c, maxR * f)
            let alpha = dark ? 0.10 : (i == 2 ? 0.22 : 0.15)
            g.stroke(Path(ellipseIn: rect),
                     with: .linearGradient(Gradient(colors: [Theme.periwinkle.opacity(alpha), Color.fg.opacity(alpha * 0.5), Theme.periwinkle.opacity(alpha)]),
                                           startPoint: CGPoint(x: rect.minX, y: rect.midY), endPoint: CGPoint(x: rect.maxX, y: rect.midY)),
                     lineWidth: 1)
        }
    }

    /// Small periwinkle dots travelling on the outer rings.
    private func drawSatellites(_ g: GraphicsContext, _ c: CGPoint, _ maxR: Double, _ phase: Double) {
        let sats: [(ring: Double, speed: Double, off: Double, r: Double)] = [(1.0, 0.05, 2.9, 7), (0.72, -0.07, 0.35, 5.5), (0.5, 0.09, 4.2, 4)]
        for s in sats {
            let a = s.off + phase * s.speed
            let p = CGPoint(x: c.x + cos(a) * maxR * s.ring, y: c.y + sin(a) * maxR * s.ring * squash)
            g.drawLayer { l in
                l.addFilter(.blur(radius: 4))
                l.fill(Path(ellipseIn: CGRect(x: p.x - s.r * 1.6, y: p.y - s.r * 1.6, width: s.r * 3.2, height: s.r * 3.2)), with: .color(Theme.periwinkle.opacity(0.35)))
            }
            g.fill(Path(ellipseIn: CGRect(x: p.x - s.r, y: p.y - s.r, width: s.r * 2, height: s.r * 2)),
                   with: .linearGradient(Gradient(colors: [Theme.periwinkle.opacity(0.55), Theme.periwinkle]), startPoint: CGPoint(x: p.x, y: p.y - s.r), endPoint: CGPoint(x: p.x, y: p.y + s.r)))
        }
    }

    /// Data flow: only drawn while something is moving (connected but idle = no beam, like the reference).
    private func drawBeam(_ g: GraphicsContext, _ c: CGPoint, _ slot: PlanetSlot, _ t: Double, now: Date) {
        let d = slot.device
        guard d.paired, d.connected else { return }
        let active = isActive(d.id, at: now)
        let p = CGPoint(x: slot.point.x, y: slot.point.y + 14)
        let from = CGPoint(x: c.x, y: c.y - 46)
        let color = Theme.transport(d.activeTransport)
        var line = Path()
        line.move(to: from)
        line.addLine(to: p)
        if dark || active {
            g.stroke(line, with: .linearGradient(Gradient(colors: [color.opacity(active ? 0.55 : 0.25), color.opacity(0.05)]), startPoint: from, endPoint: p),
                     lineWidth: active ? 2 : 1)
        }
        guard active else { return }
        for i in 0..<8 {
            var f = (t * 0.8 + Double(i) / 8).truncatingRemainder(dividingBy: 1)
            if i % 2 == 1 { f = 1 - f }
            let x = from.x + (p.x - from.x) * f, y = from.y + (p.y - from.y) * f
            let alpha = sin(f * .pi)
            g.drawLayer { l in
                l.addFilter(.blur(radius: 3))
                l.fill(Path(ellipseIn: CGRect(x: x - 5, y: y - 5, width: 10, height: 10)), with: .color(color.opacity(0.55 * alpha)))
            }
            g.fill(Path(ellipseIn: CGRect(x: x - 2, y: y - 2, width: 4, height: 4)), with: .color(color.opacity(alpha)))
        }
    }

    private func drawCoreHalo(_ g: GraphicsContext, _ c: CGPoint, _ t: Double, now: Date) {
        let anyActive = model.devices.keys.contains { isActive($0, at: now) }
        let period = anyActive ? 1.8 : 5.0
        let cc = CGPoint(x: c.x, y: c.y - 46)
        for i in 0..<2 {
            let f = ((t / period) + Double(i) / 2).truncatingRemainder(dividingBy: 1)
            let r = 70 + f * 110
            g.stroke(Path(ellipseIn: CGRect(x: cc.x - r, y: cc.y - r * squash, width: r * 2, height: r * 2 * squash)),
                     with: .color(Theme.periwinkle.opacity((1 - f) * (anyActive ? 0.35 : 0.14))), lineWidth: 1)
        }
    }
}

/// White glowing orb with an icon (light) / gradient orb (dark).
struct Orb: View {
    let symbol: String
    var size: CGFloat
    var glow: Color = Theme.periwinkle
    var glowStrength: Double = 0.5
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        let dark = scheme == .dark
        ZStack {
            Circle()
                .fill(RadialGradient(colors: [glow.opacity(glowStrength * (dark ? 0.6 : 0.45)), glow.opacity(0)], center: .center, startRadius: size * 0.35, endRadius: size * 0.95))
                .frame(width: size * 1.9, height: size * 1.9)
            Circle()
                .fill(dark ? AnyShapeStyle(LinearGradient(colors: [Color(red: 0.16, green: 0.2, blue: 0.4), Color(red: 0.06, green: 0.06, blue: 0.16)], startPoint: .top, endPoint: .bottom))
                           : AnyShapeStyle(LinearGradient(colors: [.white, Color(nsColor: NSColor(hex: 0xF1F2FD))], startPoint: .top, endPoint: .bottom)))
                .frame(width: size, height: size)
                .shadow(color: dark ? .black.opacity(0.4) : Color.cardShadow.opacity(1.6), radius: size * 0.22, y: size * 0.08)
                .overlay(Circle().strokeBorder(dark ? .white.opacity(0.15) : .white, lineWidth: dark ? 1 : 3))
            Image(systemName: symbol)
                .font(.system(size: size * 0.38, weight: .medium))
                .foregroundStyle(LinearGradient(colors: [Color.fg.opacity(0.95), Color.fg.opacity(0.7)], startPoint: .top, endPoint: .bottom))
                .contentTransition(.symbolEffect(.replace))
        }
    }
}

/// White capsule label.
struct NamePill: View {
    let title: String
    var subtitle: String?
    var subtitleColor: Color = Color.fg.opacity(0.55)
    var emphasized = false
    var body: some View {
        VStack(spacing: 1) {
            Text(title).font(.system(size: 14, weight: .semibold)).foregroundStyle(Color.fg).lineLimit(1)
            if let subtitle {
                Text(subtitle).font(.system(size: 11, weight: .medium)).foregroundStyle(subtitleColor).lineLimit(1)
            }
        }
        .padding(.horizontal, 16).padding(.vertical, subtitle == nil ? 8 : 7)
        .tile(16, hover: emphasized)
        .fixedSize()
    }
}

/// This Mac, at the centre.
struct CoreNode: View {
    let name: String
    let online: Bool
    let t: Double

    var body: some View {
        let breathe = 0.55 + 0.25 * sin(t * 1.2)
        VStack(spacing: 12) {
            ZStack(alignment: .topTrailing) {
                Orb(symbol: "laptopcomputer", size: 112, glow: Theme.periwinkle, glowStrength: breathe)
                Circle().fill(online ? Theme.mint : Theme.red)
                    .frame(width: 14, height: 14)
                    .overlay(Circle().strokeBorder(.white, lineWidth: 2.5))
                    .offset(x: -36, y: 32)
            }
            .frame(width: 140, height: 124)
            NamePill(title: name)
        }
        .allowsHitTesting(false)
    }
}

struct PlanetView: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo
    let depth: Double
    let selected: Bool
    let transfer: TransferItem?
    let active: Bool
    let t: Double
    @Binding var hovered: Bool
    @Binding var dropTarget: Bool

    private var ringColor: Color {
        guard device.paired else { return Color.fg.opacity(0.25) }
        return device.connected ? Theme.mint : Color.fg.opacity(0.25)
    }

    var body: some View {
        let scale = (0.86 + depth * 0.18) * (dropTarget ? 1.25 : (hovered ? 1.08 : 1))
        let base: CGFloat = device.paired ? 92 : 70
        let pulse = active ? 0.75 + 0.25 * sin(t * 6) : 0.55 + 0.15 * sin(t * 1.5)
        VStack(spacing: 10) {
            ZStack {
                Orb(symbol: dropTarget ? "arrow.down.doc.fill" : device.symbol, size: base,
                    glow: dropTarget ? Theme.periwinkle : ringColor, glowStrength: device.connected || dropTarget ? pulse : 0.15)
                // Mint glow ring (battery arc when known).
                if device.paired && device.connected {
                    let level = device.battery.map { CGFloat($0.level) / 100 } ?? 1
                    Circle()
                        .trim(from: 0, to: level)
                        .stroke(AngularGradient(colors: [Theme.teal.opacity(0.2), Theme.mint, Theme.mint.opacity(0.6)], center: .center),
                                style: StrokeStyle(lineWidth: 3, lineCap: .round))
                        .rotationEffect(.degrees(-90))
                        .frame(width: base + 8, height: base + 8)
                        .shadow(color: Theme.mint.opacity(0.5), radius: 6)
                }
                if let tr = transfer {
                    ProgressRing(progress: tr.progress, tint: Theme.periwinkle, size: base + 22, line: 3)
                }
                if dropTarget {
                    Circle().stroke(Theme.periwinkle, style: StrokeStyle(lineWidth: 2, dash: [5, 4]))
                        .frame(width: base + 30, height: base + 30)
                }
                if !device.paired {
                    Circle().stroke(Color.fg.opacity(0.25), style: StrokeStyle(lineWidth: 1, dash: [3, 4]))
                        .frame(width: base + 12, height: base + 12)
                }
                if selected {
                    Circle().stroke(Theme.periwinkle.opacity(0.35), lineWidth: 1.5)
                        .frame(width: base + 36, height: base + 36)
                }
            }
            .frame(width: base + 40, height: base + 40)
            NamePill(title: device.name, subtitle: subtitle, subtitleColor: dropTarget ? Theme.periwinkle : Color.fg.opacity(0.55), emphasized: hovered || selected)
        }
        .scaleEffect(scale)
        .opacity(device.paired ? 1 : 0.85)
        .animation(.spring(response: 0.35, dampingFraction: 0.6), value: dropTarget)
        .animation(.spring(response: 0.35, dampingFraction: 0.7), value: hovered)
        .contentShape(Rectangle())
        .onHover { hovered = $0 }
        .onTapGesture {
            withAnimation(.spring(response: 0.45, dampingFraction: 0.8)) { model.selectedDeviceId = device.id }
        }
        .dropDestination(for: URL.self) { urls, _ in
            guard device.paired else { return false }
            model.sendFiles(urls, to: device.id)
            return true
        } isTargeted: { dropTarget = $0 && device.paired }
        .contextMenu {
            if device.paired {
                Button("Ping") { model.ping(device.id) }
                Button("Find My Phone") { model.findPhone(device.id) }
                Button("Send Clipboard") { model.sendClipboard(device.id) }
                Button("Send Files…") { model.pickAndSendFiles(device.id) }
                Divider()
                Button("Unpair", role: .destructive) { model.unpair(device.id) }
            } else {
                Button("Pair…") { model.requestPairing(device.id) }
            }
        }
        .help(device.paired ? "Drop files to send to \(device.name)" : "Click to pair with \(device.name)")
    }

    private var subtitle: String {
        if dropTarget { return "Drop to send" }
        if !device.paired { return model.pairingInFlight.contains(device.id) ? "Pairing…" : "Tap to pair" }
        if !device.connected { return "Offline · \(Fmt.ago(device.lastSeenMs))" }
        var s = device.activeTransport?.label ?? "Connected"
        if let b = device.battery { s += " • \(b.level)%" }
        return s
    }
}

struct EmptyOrbitHint: View {
    @Environment(AppModel.self) private var model
    var body: some View {
        VStack(spacing: 8) {
            Text("Scanning the neighbourhood…")
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(Color.fg.opacity(0.75))
            Text("Open Orbit on your phone on the same network, or pair with a QR code.")
                .font(.system(size: 12)).foregroundStyle(Color.fg.opacity(0.5))
            Button { model.openQR() } label: { Label("Show pairing QR", systemImage: "qrcode") }
                .buttonStyle(OrbitButtonStyle(prominent: true))
                .padding(.top, 4)
        }
        .multilineTextAlignment(.center)
        .frame(width: 340)
    }
}

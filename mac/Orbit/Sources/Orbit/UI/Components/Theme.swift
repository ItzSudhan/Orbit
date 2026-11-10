import AppKit
import OrbitCore
import SwiftUI

// MARK: - Adaptive palette (light = default reference look, dark = aurora)

extension NSColor {
    convenience init(hex: UInt32, alpha: CGFloat = 1) {
        self.init(srgbRed: CGFloat((hex >> 16) & 0xFF) / 255, green: CGFloat((hex >> 8) & 0xFF) / 255,
                  blue: CGFloat(hex & 0xFF) / 255, alpha: alpha)
    }
}

extension Color {
    static func dyn(_ light: NSColor, _ dark: NSColor) -> Color {
        Color(nsColor: NSColor(name: nil) { ap in
            ap.bestMatch(from: [.darkAqua, .aqua]) == .darkAqua ? dark : light
        })
    }
    static func dyn(_ light: UInt32, _ dark: UInt32) -> Color { dyn(NSColor(hex: light), NSColor(hex: dark)) }

    /// Primary foreground (dark navy / white). Use `.fg.opacity(x)` for secondary text and hairlines.
    static let fg = dyn(0x1C2140, 0xFFFFFF)
    /// Card surface.
    static let card = dyn(NSColor.white, NSColor(white: 1, alpha: 0.06))
    /// Subtle inset surface (stats card, inputs).
    static let inset = dyn(NSColor(hex: 0xF5F6FD), NSColor(white: 1, alpha: 0.05))
    /// Soft card shadow.
    static let cardShadow = dyn(NSColor(hex: 0x4A50A8, alpha: 0.10), NSColor(white: 0, alpha: 0.35))
    static let windowTop = dyn(0xF8F8FE, 0x08071A)
    static let windowBottom = dyn(0xEEF0FB, 0x050510)
}

enum Theme {
    static let cyan = Color.dyn(0x5E7CF2, 0x4DEBFF)      // LAN / primary accent
    static let violet = Color.dyn(0x9466F0, 0x9473FF)    // Bluetooth
    static let pink = Color.dyn(0xEE5A8E, 0xFF61B8)
    static let amber = Color.dyn(0xF29A45, 0xFFA84D)     // Relay
    static let mint = Color.dyn(0x22C38B, 0x59FFB3)
    static let teal = Color.dyn(0x27B5B5, 0x4DEBFF)
    static let red = Color.dyn(0xEF4D63, 0xFF5466)
    static let periwinkle = Color.dyn(0x6E7BF2, 0x8C96FF)
    static let ink = Color.dyn(0xFFFFFF, 0x08081A)

    static let accent = LinearGradient(colors: [periwinkle, violet], startPoint: .leading, endPoint: .trailing)

    static func transport(_ t: Transport?) -> Color {
        switch t {
        case .lan: cyan
        case .bluetooth: violet
        case .relay: amber
        case nil: Color.fg.opacity(0.3)
        }
    }

    static func tint(_ t: ToastTint) -> Color {
        switch t {
        case .accent: periwinkle
        case .success: mint
        case .warning: amber
        case .danger: red
        }
    }
}

// MARK: - Background

struct AppBackground: View {
    var paused: Bool
    @Environment(\.colorScheme) private var scheme
    var body: some View {
        if scheme == .dark {
            AuroraBackground(paused: paused)
        } else {
            ZStack {
                LinearGradient(colors: [.windowTop, .windowBottom], startPoint: .top, endPoint: .bottom)
                RadialGradient(colors: [Color(nsColor: NSColor(hex: 0xDCE0FF, alpha: 0.55)), .clear], center: UnitPoint(x: 0.38, y: 0.5), startRadius: 0, endRadius: 520)
                RadialGradient(colors: [Color(nsColor: NSColor(hex: 0xF3E6FF, alpha: 0.5)), .clear], center: UnitPoint(x: 0.95, y: 0.05), startRadius: 0, endRadius: 420)
            }
            .ignoresSafeArea()
        }
    }
}

/// Slowly drifting mesh gradient with a grain layer (dark appearance). Pauses when hidden.
struct AuroraBackground: View {
    var paused: Bool

    var body: some View {
        TimelineView(.animation(minimumInterval: 1 / 15, paused: paused)) { ctx in
            let t = ctx.date.timeIntervalSinceReferenceDate * 0.08
            MeshGradient(
                width: 3, height: 3,
                points: [
                    [0, 0], [Float(0.5 + 0.2 * sin(t)), 0], [1, 0],
                    [0, Float(0.5 + 0.15 * cos(t * 1.3))],
                    [Float(0.5 + 0.22 * sin(t * 0.9)), Float(0.5 + 0.2 * cos(t * 0.7))],
                    [1, Float(0.5 + 0.15 * sin(t * 1.1))],
                    [0, 1], [Float(0.5 + 0.2 * cos(t * 0.8)), 1], [1, 1],
                ],
                colors: [
                    Color(red: 0.04, green: 0.03, blue: 0.12), Color(red: 0.10, green: 0.05, blue: 0.24), Color(red: 0.02, green: 0.10, blue: 0.20),
                    Color(red: 0.16, green: 0.04, blue: 0.26), Color(red: 0.04, green: 0.16, blue: 0.30), Color(red: 0.20, green: 0.05, blue: 0.22),
                    Color(red: 0.02, green: 0.06, blue: 0.14), Color(red: 0.12, green: 0.04, blue: 0.20), Color(red: 0.03, green: 0.03, blue: 0.10),
                ],
                smoothsColors: true
            )
        }
        .overlay(GrainOverlay())
        .ignoresSafeArea()
    }
}

/// Static film grain, generated once.
struct GrainOverlay: View {
    var opacity: Double = 0.07
    var body: some View {
        Image(nsImage: Grain.image)
            .resizable(resizingMode: .tile)
            .opacity(opacity)
            .blendMode(.overlay)
            .allowsHitTesting(false)
            .ignoresSafeArea()
    }
}

@MainActor
enum Grain {
    static let image: NSImage = {
        let side = 160
        var bytes = [UInt8](repeating: 0, count: side * side * 4)
        var rng = SystemRandomNumberGenerator()
        for i in 0..<(side * side) {
            let v = UInt8.random(in: 0...255, using: &rng)
            bytes[i * 4] = v; bytes[i * 4 + 1] = v; bytes[i * 4 + 2] = v; bytes[i * 4 + 3] = 255
        }
        let rep = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: side, pixelsHigh: side, bitsPerSample: 8,
                                   samplesPerPixel: 4, hasAlpha: true, isPlanar: false, colorSpaceName: .deviceRGB,
                                   bytesPerRow: side * 4, bitsPerPixel: 32)!
        bytes.withUnsafeBufferPointer { _ = memcpy(rep.bitmapData!, $0.baseAddress!, bytes.count) }
        let img = NSImage(size: NSSize(width: side, height: side))
        img.addRepresentation(rep)
        return img
    }()
}

// MARK: - Cards

/// Light: white card with a large soft lavender shadow. Dark: frosted glass with a gradient rim.
struct GlassModifier: ViewModifier {
    var radius: CGFloat
    var highlight: Color = .white
    var intensity: Double = 1
    @Environment(\.colorScheme) private var scheme

    func body(content: Content) -> some View {
        let shape = RoundedRectangle(cornerRadius: radius, style: .continuous)
        if scheme == .dark {
            content
                .background {
                    ZStack {
                        shape.fill(.ultraThinMaterial)
                        shape.fill(LinearGradient(colors: [.white.opacity(0.07 * intensity), .white.opacity(0.01)], startPoint: .top, endPoint: .bottom))
                    }
                }
                .overlay {
                    shape.strokeBorder(
                        LinearGradient(colors: [highlight.opacity(0.35 * intensity), .white.opacity(0.05), highlight.opacity(0.12 * intensity)],
                                       startPoint: .topLeading, endPoint: .bottomTrailing),
                        lineWidth: 1)
                }
                .clipShape(shape)
                .shadow(color: .black.opacity(0.35), radius: 24, y: 12)
        } else {
            content
                .background(shape.fill(Color.white.opacity(0.98)))
                .overlay(shape.strokeBorder(Color.white, lineWidth: 1))
                .clipShape(shape)
                .shadow(color: Color.cardShadow, radius: 30, y: 14)
                .shadow(color: Color.cardShadow.opacity(0.5), radius: 4, y: 1)
        }
    }
}

/// Small white card used for tiles / pills (light) or translucent fill (dark).
struct TileModifier: ViewModifier {
    var radius: CGFloat
    var hover = false
    @Environment(\.colorScheme) private var scheme
    func body(content: Content) -> some View {
        let shape = RoundedRectangle(cornerRadius: radius, style: .continuous)
        if scheme == .dark {
            content
                .background(shape.fill(.white.opacity(hover ? 0.10 : 0.05)))
                .overlay(shape.strokeBorder(.white.opacity(hover ? 0.2 : 0.08), lineWidth: 1))
        } else {
            content
                .background(shape.fill(Color.white))
                .shadow(color: Color.cardShadow.opacity(hover ? 1.4 : 0.9), radius: hover ? 16 : 10, y: hover ? 6 : 4)
        }
    }
}

extension View {
    func glass(_ radius: CGFloat = 26, highlight: Color = .white, intensity: Double = 1) -> some View {
        modifier(GlassModifier(radius: radius, highlight: highlight, intensity: intensity))
    }
    func tile(_ radius: CGFloat = 18, hover: Bool = false) -> some View {
        modifier(TileModifier(radius: radius, hover: hover))
    }

    /// Soft outer glow.
    func glow(_ color: Color, radius: CGFloat = 12, active: Bool = true) -> some View {
        shadow(color: active ? color.opacity(0.55) : .clear, radius: radius)
            .shadow(color: active ? color.opacity(0.25) : .clear, radius: radius * 2.2)
    }
}

// MARK: - Buttons

/// Pill button. Prominent = tinted pill (light periwinkle in the light theme).
struct OrbitButtonStyle: ButtonStyle {
    var tint: Color = Theme.periwinkle
    var prominent = false

    func makeBody(configuration: Configuration) -> some View {
        StyledButton(configuration: configuration, tint: tint, prominent: prominent)
    }

    private struct StyledButton: View {
        let configuration: Configuration
        let tint: Color
        let prominent: Bool
        @State private var hover = false
        @Environment(\.isEnabled) private var enabled
        @Environment(\.colorScheme) private var scheme

        var body: some View {
            let dark = scheme == .dark
            configuration.label
                .font(.system(size: 13, weight: .semibold))
                .padding(.horizontal, 15).padding(.vertical, 8)
                .foregroundStyle(prominent ? (dark ? Color.black.opacity(0.85) : tint) : Color.fg)
                .background {
                    if prominent {
                        Capsule().fill(dark ? AnyShapeStyle(LinearGradient(colors: [tint, tint.opacity(0.75)], startPoint: .top, endPoint: .bottom))
                                            : AnyShapeStyle(tint.opacity(hover ? 0.22 : 0.15)))
                    } else {
                        Capsule().fill(dark ? AnyShapeStyle(.white.opacity(hover ? 0.14 : 0.08)) : AnyShapeStyle(Color.white))
                            .shadow(color: dark ? .clear : Color.cardShadow.opacity(hover ? 1.3 : 0.9), radius: hover ? 12 : 8, y: 3)
                    }
                }
                .overlay(Capsule().strokeBorder(dark ? .white.opacity(prominent ? 0.4 : 0.14) : .clear, lineWidth: 1))
                .shadow(color: dark && hover && enabled ? tint.opacity(0.55) : .clear, radius: 14)
                .scaleEffect(configuration.isPressed ? 0.95 : (hover ? 1.02 : 1))
                .opacity(enabled ? 1 : 0.45)
                .animation(.spring(response: 0.28, dampingFraction: 0.6), value: configuration.isPressed)
                .animation(.easeOut(duration: 0.18), value: hover)
                .onHover { hover = $0 }
        }
    }
}

/// Quick-action tile: white card, pastel circular icon badge, label.
struct ActionTile: View {
    let icon: String
    let title: String
    var tint: Color = Theme.cyan
    var disabled = false
    let action: () -> Void
    @State private var hover = false
    @State private var bounce = 0

    var body: some View {
        Button {
            bounce += 1
            action()
        } label: {
            VStack(spacing: 9) {
                ZStack {
                    Circle().fill(tint.opacity(hover ? 0.22 : 0.14)).frame(width: 40, height: 40)
                    Image(systemName: icon)
                        .font(.system(size: 17, weight: .semibold))
                        .foregroundStyle(tint)
                        .symbolEffect(.bounce, value: bounce)
                }
                Text(title)
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(Color.fg.opacity(0.85))
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 13)
            .tile(18, hover: hover)
            .scaleEffect(hover ? 1.03 : 1)
            .contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle())
        .disabled(disabled)
        .opacity(disabled ? 0.45 : 1)
        .onHover { h in withAnimation(.spring(response: 0.3, dampingFraction: 0.65)) { hover = h } }
        .help(title)
    }
}

struct PressableStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? 0.93 : 1)
            .animation(.spring(response: 0.25, dampingFraction: 0.55), value: configuration.isPressed)
    }
}

// MARK: - Rings

struct BatteryRing: View {
    let level: Int
    let charging: Bool
    var size: CGFloat = 110
    var line: CGFloat = 10

    private var colors: [Color] {
        if level <= 15 && !charging { return [Theme.red.opacity(0.6), Theme.red] }
        if level <= 35 && !charging { return [Theme.amber.opacity(0.6), Theme.amber] }
        return [Theme.teal, Theme.mint]
    }

    var body: some View {
        ZStack {
            Circle().stroke(Color.fg.opacity(0.07), lineWidth: line)
            Circle()
                .trim(from: 0, to: CGFloat(level) / 100)
                .stroke(AngularGradient(colors: colors + [colors[1]], center: .center, startAngle: .degrees(0), endAngle: .degrees(360 * Double(level) / 100)),
                        style: StrokeStyle(lineWidth: line, lineCap: .round))
                .rotationEffect(.degrees(-90))
                .shadow(color: colors[1].opacity(0.35), radius: 6)
                .animation(.spring(response: 0.8, dampingFraction: 0.8), value: level)
            VStack(spacing: 0) {
                if charging {
                    Image(systemName: "bolt.fill")
                        .font(.system(size: size * 0.15, weight: .bold))
                        .foregroundStyle(Theme.mint)
                        .symbolEffect(.pulse, options: .repeat(.continuous))
                }
                (Text("\(level)")
                    .font(.system(size: size * 0.27, weight: .bold))
                + Text("%").font(.system(size: size * 0.13, weight: .semibold)))
                    .foregroundStyle(Color.fg)
                    .contentTransition(.numericText(value: Double(level)))
            }
        }
        .frame(width: size, height: size)
    }
}

/// Glowing progress ring for transfers.
struct ProgressRing: View {
    let progress: Double
    var tint: Color = Theme.cyan
    var size: CGFloat = 44
    var line: CGFloat = 4

    var body: some View {
        ZStack {
            Circle().stroke(Color.fg.opacity(0.08), lineWidth: line)
            Circle()
                .trim(from: 0, to: max(0.02, progress))
                .stroke(AngularGradient(colors: [tint.opacity(0.3), tint], center: .center), style: StrokeStyle(lineWidth: line, lineCap: .round))
                .rotationEffect(.degrees(-90))
                .shadow(color: tint.opacity(0.4), radius: 4)
                .animation(.easeOut(duration: 0.35), value: progress)
        }
        .frame(width: size, height: size)
    }
}

struct TransportChip: View {
    let transport: Transport
    var active = false
    var tailscale = false

    var body: some View {
        let c = tailscale ? Theme.periwinkle : Theme.transport(transport)
        HStack(spacing: 6) {
            Image(systemName: tailscale ? "point.3.filled.connected.trianglepath.dotted" : transport.icon)
                .font(.system(size: 11, weight: .bold))
                .foregroundStyle(c)
            Text(tailscale ? "Tailscale" : transport.label).font(.system(size: 12, weight: .semibold))
                .foregroundStyle(Color.fg.opacity(0.85))
            if active {
                Image(systemName: "chevron.down").font(.system(size: 8, weight: .heavy)).foregroundStyle(c)
            }
        }
        .padding(.horizontal, 11).padding(.vertical, 6)
        .background(Capsule().fill(c.opacity(active ? 0.13 : 0.08)))
    }
}

struct SectionHeader: View {
    let title: String
    var subtitle: String?
    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title).font(.system(size: 32, weight: .bold)).foregroundStyle(Color.fg)
            if let subtitle { Text(subtitle).font(.system(size: 13, weight: .medium)).foregroundStyle(Color.fg.opacity(0.5)) }
        }
    }
}

struct StatusDot: View {
    let color: Color
    var pulsing = true
    @State private var on = false
    var body: some View {
        ZStack {
            if pulsing {
                Circle().fill(color.opacity(0.35)).scaleEffect(on ? 2.4 : 1).opacity(on ? 0 : 1)
            }
            Circle().fill(color)
        }
        .frame(width: 8, height: 8)
        .onAppear { withAnimation(.easeOut(duration: 1.8).repeatForever(autoreverses: false)) { on = true } }
    }
}

/// Small orbit glyph (ellipse + core + satellite) used for the Orbit nav item.
struct OrbitGlyph: View {
    var color: Color
    var body: some View {
        Canvas { g, s in
            let c = CGPoint(x: s.width / 2, y: s.height / 2)
            let r = s.width * 0.46
            g.stroke(Path(ellipseIn: CGRect(x: c.x - r, y: c.y - r * 0.5, width: r * 2, height: r)), with: .color(color), lineWidth: 2)
            let core = s.width * 0.2
            g.fill(Path(ellipseIn: CGRect(x: c.x - core, y: c.y - core, width: core * 2, height: core * 2)), with: .color(color))
        }
    }
}

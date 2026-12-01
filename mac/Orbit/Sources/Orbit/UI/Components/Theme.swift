import AppKit
import CoreText
import OrbitCore
import SwiftUI

// MARK: - Periwinkle tokens (design/DESIGN.md)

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
    static func hex(_ v: UInt32) -> Color { Color(nsColor: NSColor(hex: v)) }
}

enum Theme {
    // Color
    static let canvas = Color.dyn(0xE3E8F6, 0x12141C)
    static let surface = Color.dyn(0xF7F8FD, 0x1B1E2A)
    static let surfaceRaised = Color.dyn(0xFFFFFF, 0x252938)
    static let surfaceSunken = Color.dyn(0xECEFF9, 0x161924)
    static let primary = Color.dyn(0x5B7FDB, 0x6E8FE6)
    static let primarySoft = Color.dyn(0x9DB2EC, 0x3E4F86)
    static let primaryInk = Color.white
    static let accent = Color.dyn(0xF4F3A6, 0xE8E69A)
    static let accentInk = Color.hex(0x1A1A1A)
    static let ink = Color.dyn(0x16171C, 0xF1F2F7)
    static let inkMuted = Color.dyn(0x8A90A6, 0x8C92A8)
    static let inkFaint = Color.dyn(0xB9BED0, 0x4A5068)
    static let danger = Color.hex(0xF0453A)
    static let success = Color.hex(0x3CC48A)
    static let chartRed = Color.hex(0xE8473F)
    static let chartGrey = Color.dyn(0xC9CDDA, 0x3A4058)
    /// Literal white / ink for circle buttons sitting on a primary card (same in both themes).
    static let onPrimaryFill = Color.white
    static let onPrimaryIcon = Color.hex(0x16171C)
    static let cardShadow = Color.dyn(NSColor(srgbRed: 40 / 255, green: 55 / 255, blue: 110 / 255, alpha: 0.06), NSColor(white: 0, alpha: 0.18))
    static let warning = Color.hex(0xF0A33A)

    // Shape
    static let rXL: CGFloat = 32
    static let rLG: CGFloat = 26
    static let rMD: CGFloat = 18

    // Spacing
    static let pad: CGFloat = 24      // card inner padding (desktop)
    static let gap: CGFloat = 16      // gap between cards (desktop)

    // Motion
    static let spring = Animation.spring(response: 0.35, dampingFraction: 0.8)

    static func tint(_ t: ToastTint) -> Color {
        switch t {
        case .accent: primary
        case .success: success
        case .warning: warning
        case .danger: danger
        }
    }
}

// MARK: - Outfit

enum TypeStyle {
    case display, title1, title2, headline, body, label, caption, small

    var size: CGFloat {
        switch self {
        case .display: 34
        case .title1: 26
        case .title2: 20
        case .headline: 16
        case .body: 15
        case .label: 13
        case .caption: 12
        case .small: 11
        }
    }
    var weight: OutfitWeight {
        switch self {
        case .display, .title1, .title2, .headline: .semibold
        case .label: .medium
        case .body, .caption, .small: .regular
        }
    }
    var tracking: CGFloat {
        switch self {
        case .display: -0.5
        case .title1: -0.3
        case .title2: -0.2
        default: 0
        }
    }
}

enum OutfitWeight: Int, CaseIterable {
    case regular = 400, medium = 500, semibold = 600, bold = 700
    var file: String {
        switch self {
        case .regular: "Outfit-Regular"
        case .medium: "Outfit-Medium"
        case .semibold: "Outfit-SemiBold"
        case .bold: "Outfit-Bold"
        }
    }
    var system: Font.Weight {
        switch self {
        case .regular: .regular
        case .medium: .medium
        case .semibold: .semibold
        case .bold: .bold
        }
    }
}

/// Bundled Outfit font. The shipped TTFs are static instances that all carry the same PostScript
/// name, so after registering them we build fonts straight from each file's descriptor instead of
/// looking them up by name.
enum OutfitFont {
    nonisolated(unsafe) private static var descriptors: [Int: CTFontDescriptor] = [:]
    nonisolated(unsafe) private static var registered = false

    @MainActor static func register() {
        guard !registered else { return }
        registered = true
        for w in OutfitWeight.allCases {
            guard let url = url(for: w) else { Log.warn("font \(w.file).ttf missing from bundle"); continue }
            var err: Unmanaged<CFError>?
            if !CTFontManagerRegisterFontsForURL(url as CFURL, .process, &err) {
                // Duplicate-name registrations are expected (see above); descriptors still work.
                Log.debug("font register \(w.file): \(err?.takeRetainedValue().localizedDescription ?? "?")")
            }
            if let arr = CTFontManagerCreateFontDescriptorsFromURL(url as CFURL) as? [CTFontDescriptor], let d = arr.first {
                descriptors[w.rawValue] = d
            }
        }
        Log.info("Outfit font: \(descriptors.count)/4 weights loaded")
    }

    private static func url(for w: OutfitWeight) -> URL? {
        if let u = Bundle.main.url(forResource: w.file, withExtension: "ttf") { return u }
        // `swift run` / unbundled binary: fall back to the repo's design/fonts.
        let exe = URL(fileURLWithPath: CommandLine.arguments[0]).resolvingSymlinksInPath()
        var dir = exe.deletingLastPathComponent()
        for _ in 0..<8 {
            let cand = dir.appendingPathComponent("design/fonts/\(w.file).ttf")
            if FileManager.default.fileExists(atPath: cand.path) { return cand }
            dir = dir.deletingLastPathComponent()
        }
        return nil
    }

    static func font(_ size: CGFloat, _ w: OutfitWeight) -> Font {
        if let d = descriptors[w.rawValue] {
            return Font(CTFontCreateWithFontDescriptor(d, size, nil))
        }
        return .system(size: size, weight: w.system, design: .rounded)
    }
}

extension Font {
    static func outfit(_ size: CGFloat, _ w: OutfitWeight = .regular) -> Font { OutfitFont.font(size, w) }
    static func orbit(_ s: TypeStyle) -> Font { OutfitFont.font(s.size, s.weight) }
}

extension View {
    /// Applies a type token (font + tracking).
    func type(_ s: TypeStyle) -> some View { font(.orbit(s)).tracking(s.tracking) }
    func type(_ size: CGFloat, _ w: OutfitWeight) -> some View { font(.outfit(size, w)) }
}

// MARK: - Cards

enum Tone { case surface, primary, accent, raised, sunken }

extension Tone {
    var fill: Color {
        switch self {
        case .surface: Theme.surface
        case .primary: Theme.primary
        case .accent: Theme.accent
        case .raised: Theme.surfaceRaised
        case .sunken: Theme.surfaceSunken
        }
    }
    var ink: Color {
        switch self {
        case .primary: Theme.primaryInk
        case .accent: Theme.accentInk
        default: Theme.ink
        }
    }
    var muted: Color {
        switch self {
        case .primary: Color.white.opacity(0.72)
        case .accent: Theme.accentInk.opacity(0.6)
        default: Theme.inkMuted
        }
    }
}

struct CardModifier: ViewModifier {
    var tone: Tone = .surface
    var radius: CGFloat = Theme.rLG
    var shadow = true
    func body(content: Content) -> some View {
        let shape = RoundedRectangle(cornerRadius: radius, style: .continuous)
        content
            .background(shape.fill(tone.fill))
            .clipShape(shape)
            .shadow(color: shadow ? Theme.cardShadow : .clear, radius: 20, y: 8)
    }
}

extension View {
    func card(_ tone: Tone = .surface, radius: CGFloat = Theme.rLG, shadow: Bool = true) -> some View {
        modifier(CardModifier(tone: tone, radius: radius, shadow: shadow))
    }
}

// MARK: - Buttons

/// Scales to 0.97 on press (cards, tiles).
struct PressableStyle: ButtonStyle {
    var scale: CGFloat = 0.97
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? scale : 1)
            .animation(Theme.spring, value: configuration.isPressed)
    }
}

enum PillKind { case primary, secondary, accent, danger, onPrimary, sunken }

/// Pill button: `label` type, 40 tall.
struct PillButtonStyle: ButtonStyle {
    var kind: PillKind = .secondary
    var compact = false

    func makeBody(configuration: Configuration) -> some View {
        PillBody(configuration: configuration, kind: kind, compact: compact)
    }

    private struct PillBody: View {
        let configuration: Configuration
        let kind: PillKind
        let compact: Bool
        @State private var hover = false
        @Environment(\.isEnabled) private var enabled

        var body: some View {
            let (bg, fg): (Color, Color) = switch kind {
            case .primary: (Theme.primary, Theme.primaryInk)
            case .secondary: (Theme.surfaceRaised, Theme.ink)
            case .accent: (Theme.accent, Theme.accentInk)
            case .danger: (Theme.danger, .white)
            case .onPrimary: (Theme.onPrimaryFill, Theme.onPrimaryIcon)
            case .sunken: (Theme.surfaceSunken, Theme.ink)
            }
            configuration.label
                .font(.orbit(.label))
                .labelStyle(PillLabelStyle())
                .foregroundStyle(fg)
                .padding(.horizontal, compact ? 14 : 18)
                .frame(height: compact ? 34 : 40)
                .background(Capsule().fill(bg).brightness(hover && enabled ? (kind == .secondary || kind == .onPrimary ? -0.02 : 0.04) : 0))
                .contentShape(Capsule())
                .scaleEffect(configuration.isPressed ? 0.96 : 1)
                .opacity(enabled ? 1 : 0.45)
                .animation(Theme.spring, value: configuration.isPressed)
                .animation(.easeOut(duration: 0.15), value: hover)
                .onHover { hover = $0 }
        }
    }
}

struct PillLabelStyle: LabelStyle {
    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: 7) {
            configuration.icon.font(.system(size: 13, weight: .medium))
            configuration.title
        }
    }
}

extension ButtonStyle where Self == PillButtonStyle {
    static var pill: PillButtonStyle { PillButtonStyle() }
    static func pill(_ kind: PillKind, compact: Bool = false) -> PillButtonStyle { PillButtonStyle(kind: kind, compact: compact) }
}

// MARK: - Toggle

struct OrbitToggleStyle: ToggleStyle {
    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: 12) {
            configuration.label
            Spacer(minLength: 0)
            ZStack(alignment: configuration.isOn ? .trailing : .leading) {
                Capsule().fill(configuration.isOn ? Theme.primary : Theme.inkFaint.opacity(0.6))
                Circle().fill(Color.white).padding(3)
                    .shadow(color: .black.opacity(0.12), radius: 2, y: 1)
            }
            .frame(width: 44, height: 26)
            .onTapGesture { withAnimation(Theme.spring) { configuration.isOn.toggle() } }
        }
    }
}

extension ToggleStyle where Self == OrbitToggleStyle {
    static var orbit: OrbitToggleStyle { OrbitToggleStyle() }
}

// MARK: - Device helpers

extension Platform {
    var label: String {
        switch self {
        case .macos: "macOS"
        case .android: "Android"
        case .windows: "Windows"
        case .other: "Other"
        }
    }
}

extension DeviceInfo {
    var platformLine: String {
        var s = platform.label
        if let v = appVersion, !v.isEmpty { s += " · " + (v.first?.isNumber == true ? "v\(v)" : v) }
        return s
    }
    /// Short link label for chips ("Wi-Fi", "Tailscale", "Bluetooth", "Relay").
    func linkLabel(tailscaleUp: Bool) -> String {
        guard connected, let t = activeTransport else { return paired ? "Offline" : "Nearby" }
        switch t {
        case .lan: return hasTailscaleAddress && tailscaleUp ? "Tailscale" : "Wi-Fi"
        case .bluetooth: return "Bluetooth"
        case .relay: return "Relay"
        }
    }
    func linkIcon(tailscaleUp: Bool) -> String {
        guard connected, let t = activeTransport else { return paired ? "moon.zzz" : "dot.radiowaves.left.and.right" }
        if t == .lan && hasTailscaleAddress && tailscaleUp { return "point.3.connected.trianglepath.dotted" }
        return t.icon
    }
}

extension DeviceInfo {
    /// PROTOCOL.md capability check (an empty list means "unknown": assume yes).
    func can(_ cap: String) -> Bool { capabilities.isEmpty || capabilities.contains(cap) }
    var isHandheld: Bool { deviceType == .phone || deviceType == .tablet }
}

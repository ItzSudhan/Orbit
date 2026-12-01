import AppKit
import OrbitCore
import SwiftUI

// MARK: - CircleButton

enum CircleKind { case raised, primary, onPrimary, sunken, surface, danger, clear, translucent }

/// Round button with a thin line icon and an optional danger count badge / dot.
struct CircleButton: View {
    let icon: String
    var size: CGFloat = 48
    var kind: CircleKind = .raised
    var badge: Int? = nil
    var dot = false
    var help: String? = nil
    let action: () -> Void
    @State private var hover = false
    @Environment(\.isEnabled) private var enabled

    var body: some View {
        Button(action: action) {
            CircleGlyph(icon: icon, size: size, kind: kind, hover: hover)
                .overlay(alignment: .topTrailing) { badgeView }
                .contentShape(Circle())
        }
        .buttonStyle(PressableStyle(scale: 0.93))
        .opacity(enabled ? 1 : 0.45)
        .onHover { h in withAnimation(.easeOut(duration: 0.15)) { hover = h } }
        .help(help ?? "")
    }

    @ViewBuilder private var badgeView: some View {
        if let badge, badge > 0 {
            CountBadge(count: badge).offset(x: 4, y: -4)
        } else if dot {
            Circle().fill(Theme.danger).frame(width: 9, height: 9).offset(x: -size * 0.16, y: size * 0.16)
        }
    }
}

/// The visual of a circle button (also used inside Menus).
struct CircleGlyph: View {
    let icon: String
    var size: CGFloat = 48
    var kind: CircleKind = .raised
    var hover = false

    var body: some View {
        let (bg, fg): (Color, Color) = switch kind {
        case .raised: (Theme.surfaceRaised, Theme.ink)
        case .primary: (Theme.primary, Theme.primaryInk)
        case .onPrimary: (Theme.onPrimaryFill, Theme.onPrimaryIcon)
        case .sunken: (Theme.surfaceSunken, Theme.ink)
        case .surface: (Theme.surface, Theme.ink)
        case .danger: (Theme.danger, .white)
        case .clear: (Color.clear, Theme.ink)
        case .translucent: (Color.white.opacity(0.2), .white)
        }
        ZStack {
            Circle().fill(bg).brightness(hover ? (kind == .primary || kind == .danger ? 0.05 : -0.025) : 0)
            Image(systemName: icon)
                .font(.system(size: size * 0.4, weight: .regular))
                .foregroundStyle(fg)
        }
        .frame(width: size, height: size)
    }
}

struct CountBadge: View {
    let count: Int
    var body: some View {
        Text("\(min(count, 99))")
            .font(.outfit(10.5, .semibold))
            .foregroundStyle(.white)
            .padding(.horizontal, 5)
            .frame(minWidth: 19, minHeight: 19)
            .background(Capsule().fill(Theme.danger))
    }
}

// MARK: - IconTile

/// Circle button with a label underneath (feature shortcut row).
struct IconTile: View {
    let icon: String
    let title: String
    var selected = false
    var badge: Int? = nil
    var size: CGFloat = 58
    var disabled = false
    let action: () -> Void
    @State private var hover = false

    var body: some View {
        Button(action: action) {
            VStack(spacing: 9) {
                CircleGlyph(icon: icon, size: size, kind: selected ? .primary : .raised, hover: hover)
                    .overlay(alignment: .topTrailing) {
                        if let badge, badge > 0 { CountBadge(count: badge).offset(x: 3, y: -3) }
                    }
                    .shadow(color: Theme.cardShadow, radius: 10, y: 4)
                Text(title)
                    .type(.label)
                    .foregroundStyle(Theme.ink)
                    .lineLimit(1)
                    .minimumScaleFactor(0.85)
            }
            .frame(minWidth: size + 20)
            .contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle(scale: 0.94))
        .disabled(disabled)
        .opacity(disabled ? 0.4 : 1)
        .onHover { h in withAnimation(.easeOut(duration: 0.15)) { hover = h } }
        .help(title)
    }
}

// MARK: - Chips

enum ChipKind { case accent, raised, primary, sunken, danger, success, onPrimary }

struct StatusChip: View {
    let text: String
    var icon: String? = nil
    var kind: ChipKind = .accent
    var dot: Color? = nil
    var compact = false

    var body: some View {
        let (bg, fg): (Color, Color) = switch kind {
        case .accent: (Theme.accent, Theme.accentInk)
        case .raised: (Theme.surfaceRaised, Theme.ink)
        case .primary: (Theme.primary, Theme.primaryInk)
        case .sunken: (Theme.surfaceSunken, Theme.ink)
        case .danger: (Theme.danger.opacity(0.14), Theme.danger)
        case .success: (Theme.success.opacity(0.16), Theme.success)
        case .onPrimary: (Color.white.opacity(0.22), .white)
        }
        HStack(spacing: 6) {
            if let dot { Circle().fill(dot).frame(width: 7, height: 7) }
            if let icon { Image(systemName: icon).font(.system(size: compact ? 10 : 11, weight: .semibold)) }
            Text(text).font(.outfit(compact ? 11.5 : 13, .medium)).lineLimit(1)
        }
        .foregroundStyle(fg)
        .padding(.horizontal, compact ? 9 : 12)
        .frame(height: compact ? 24 : 30)
        .background(Capsule().fill(bg))
        .fixedSize()
    }
}

// MARK: - DayPill / SegmentPill

/// Tall rounded pill with a small caption on top and a label below. Selected = primary.
struct DayPill: View {
    var top: String? = nil
    var icon: String? = nil
    let label: String
    var selected = false
    var onPrimaryBand = false
    var width: CGFloat? = 58
    var height: CGFloat = 70
    let action: () -> Void
    @State private var hover = false

    var body: some View {
        Button(action: action) {
            VStack(spacing: 5) {
                if let icon {
                    Image(systemName: icon).font(.system(size: 17, weight: .regular)).frame(height: 20)
                } else if let top {
                    Text(top).font(.outfit(11.5, .regular)).opacity(0.75)
                }
                Text(label).font(.outfit(icon == nil ? 17 : 12.5, icon == nil ? .semibold : .medium)).lineLimit(1).minimumScaleFactor(0.8)
            }
            .foregroundStyle(fg)
            .frame(width: width, height: height)
            .frame(maxWidth: width == nil ? .infinity : nil)
            .background(Capsule().fill(bg))
            .contentShape(Capsule())
        }
        .buttonStyle(PressableStyle(scale: 0.95))
        .onHover { h in withAnimation(.easeOut(duration: 0.15)) { hover = h } }
        .animation(Theme.spring, value: selected)
    }

    private var bg: Color {
        if onPrimaryBand { return selected || hover ? Color.white : Color.white.opacity(0.2) }
        if selected { return Theme.primary }
        return hover ? Theme.surfaceRaised : Theme.surfaceRaised.opacity(0.85)
    }
    private var fg: Color {
        if onPrimaryBand { return selected || hover ? Theme.onPrimaryIcon : .white }
        return selected ? Theme.primaryInk : Theme.ink
    }
}

/// Row of segment pills inside a sunken well.
struct SegmentPills<T: Hashable>: View {
    let options: [(T, String, String?)]   // value, label, top caption / icon
    @Binding var selection: T
    var useIcons = false
    var height: CGFloat = 58

    var body: some View {
        HStack(spacing: 6) {
            ForEach(Array(options.enumerated()), id: \.offset) { _, o in
                DayPill(top: useIcons ? nil : o.2, icon: useIcons ? o.2 : nil, label: o.1, selected: selection == o.0,
                        width: nil, height: height) { withAnimation(Theme.spring) { selection = o.0 } }
            }
        }
        .padding(6)
        .background(Capsule().fill(Theme.surfaceSunken))
    }
}

/// Small horizontal segmented control (pill track + pill thumb).
struct SegmentSwitch<T: Hashable>: View {
    let options: [(T, String)]
    @Binding var selection: T
    @Namespace private var ns

    var body: some View {
        HStack(spacing: 2) {
            ForEach(Array(options.enumerated()), id: \.offset) { _, o in
                let sel = selection == o.0
                Button { withAnimation(Theme.spring) { selection = o.0 } } label: {
                    Text(o.1).font(.orbit(.label)).lineLimit(1).fixedSize()
                        .foregroundStyle(sel ? Theme.primaryInk : Theme.ink)
                        .padding(.horizontal, 14).frame(height: 32)
                        .background {
                            if sel { Capsule().fill(Theme.primary).matchedGeometryEffect(id: "thumb", in: ns) }
                        }
                        .contentShape(Capsule())
                }
                .buttonStyle(.plain)
            }
        }
        .padding(4)
        .background(Capsule().fill(Theme.surfaceSunken))
    }
}

/// Floating dark/grey pill with two circles; the selected one is white (view toggle).
struct FloatingSwitch: View {
    let left: String
    let right: String
    @Binding var isLeft: Bool

    var body: some View {
        HStack(spacing: 4) {
            knob(left, isLeft) { isLeft = true }
            knob(right, !isLeft) { isLeft = false }
        }
        .padding(4)
        .background(Capsule().fill(Color.dyn(0x9AA0B4, 0x3A3F52)))
    }

    private func knob(_ icon: String, _ on: Bool, _ tap: @escaping () -> Void) -> some View {
        Button { withAnimation(Theme.spring) { tap() } } label: {
            Image(systemName: icon).font(.system(size: 14, weight: on ? .semibold : .regular))
                .foregroundStyle(on ? Theme.onPrimaryIcon : .white.opacity(0.9))
                .frame(width: 36, height: 36)
                .background(Circle().fill(on ? Color.white : .clear))
                .contentShape(Circle())
        }
        .buttonStyle(.plain)
    }
}

// MARK: - Icon circle (sunken)

struct IconCircle: View {
    let icon: String
    var size: CGFloat = 40
    var fill: Color = Theme.surfaceSunken
    var tint: Color = Theme.ink
    var body: some View {
        ZStack {
            Circle().fill(fill)
            Image(systemName: icon).font(.system(size: size * 0.42, weight: .regular)).foregroundStyle(tint)
        }
        .frame(width: size, height: size)
    }
}

// MARK: - StatTile

/// Square-ish surface card: icon circle top-left, value top-right, label at the bottom, optional
/// visual in the middle and a danger count badge.
struct StatTile<Visual: View>: View {
    let icon: String
    var value: String? = nil
    let label: String
    var caption: String? = nil
    var badge: Int? = nil
    var tone: Tone = .surface
    var action: (() -> Void)? = nil
    @ViewBuilder var visual: Visual
    @State private var hover = false

    var body: some View {
        let content = VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .top) {
                IconCircle(icon: icon, size: 42, fill: tone == .primary ? .white.opacity(0.2) : Theme.surfaceSunken, tint: tone.ink)
                Spacer(minLength: 8)
                if let badge, badge > 0 {
                    CountBadge(count: badge).scaleEffect(1.15).padding(.top, 4)
                } else if let value {
                    Text(value).type(.headline).foregroundStyle(tone.ink).lineLimit(1).minimumScaleFactor(0.7)
                        .contentTransition(.numericText()).padding(.top, 10)
                }
            }
            visual
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            VStack(alignment: .leading, spacing: 2) {
                Text(label).type(.headline).foregroundStyle(tone.ink).lineLimit(1)
                if let caption { Text(caption).type(.caption).foregroundStyle(tone.muted).lineLimit(1) }
            }
        }
        .padding(20)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .card(tone)
        .scaleEffect(hover && action != nil ? 1.01 : 1)
        .onHover { h in withAnimation(Theme.spring) { hover = h } }

        if let action {
            Button(action: action) { content.contentShape(Rectangle()) }.buttonStyle(PressableStyle())
        } else {
            content
        }
    }
}

extension StatTile where Visual == Color {
    init(icon: String, value: String? = nil, label: String, caption: String? = nil, badge: Int? = nil, tone: Tone = .surface, action: (() -> Void)? = nil) {
        self.init(icon: icon, value: value, label: label, caption: caption, badge: badge, tone: tone, action: action) { Color.clear }
    }
}

/// Thin rounded vertical bars that grow in with a stagger.
struct MiniBars: View {
    let values: [Double]          // 0…1
    var colors: [Color] = []      // per bar; defaults to primary
    var barWidth: CGFloat = 4
    var spacing: CGFloat = 5
    @State private var shown = false

    var body: some View {
        GeometryReader { g in
            HStack(alignment: .bottom, spacing: spacing) {
                ForEach(Array(values.enumerated()), id: \.offset) { i, v in
                    Capsule()
                        .fill(i < colors.count ? colors[i] : Theme.primary)
                        .frame(width: barWidth, height: max(barWidth, g.size.height * CGFloat(shown ? max(0.04, min(1, v)) : 0.04)))
                        .animation(.spring(response: 0.5, dampingFraction: 0.75).delay(Double(i) * 0.02), value: shown)
                }
            }
            .frame(width: g.size.width, height: g.size.height, alignment: .bottomLeading)
        }
        .onAppear { shown = true }
    }
}

// MARK: - ProgressRing

struct ProgressRing<Center: View>: View {
    let progress: Double
    var size: CGFloat = 64
    var line: CGFloat = 5
    var tint: Color = Theme.primary
    var track: Color = Theme.surfaceSunken
    @ViewBuilder var center: Center

    var body: some View {
        ZStack {
            Circle().stroke(track, lineWidth: line)
            Circle()
                .trim(from: 0, to: max(0.001, min(1, progress)))
                .stroke(tint, style: StrokeStyle(lineWidth: line, lineCap: .round))
                .rotationEffect(.degrees(-90))
                .animation(.easeOut(duration: 0.4), value: progress)
            center
        }
        .frame(width: size, height: size)
    }
}

extension ProgressRing where Center == EmptyView {
    init(progress: Double, size: CGFloat = 64, line: CGFloat = 5, tint: Color = Theme.primary, track: Color = Theme.surfaceSunken) {
        self.init(progress: progress, size: size, line: line, tint: tint, track: track) { EmptyView() }
    }
}

/// "2/4"-style ring text.
struct FractionText: View {
    let a: Int
    let b: Int
    var size: CGFloat = 26
    var color: Color = Theme.ink
    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 0) {
            Text("\(a)").font(.outfit(size, .semibold))
            Text("/\(b)").font(.outfit(size * 0.55, .medium)).foregroundStyle(color.opacity(0.6))
        }
        .foregroundStyle(color)
    }
}

// MARK: - Lists

/// White rounded container holding ListRows separated by inset hairlines.
struct ListContainer<Content: View>: View {
    var tone: Tone = .surface
    var padding: CGFloat = 8
    @ViewBuilder let content: Content
    var body: some View {
        VStack(spacing: 0) {
            Group(subviews: content) { subs in
                ForEach(Array(subs.enumerated()), id: \.offset) { i, s in
                    s
                    if i < subs.count - 1 {
                        Rectangle().fill(Theme.surfaceSunken).frame(height: 1).padding(.leading, 74).padding(.trailing, 18)
                    }
                }
            }
        }
        .padding(.vertical, padding)
        .card(tone)
    }
}

struct ListRow<Leading: View, Trailing: View>: View {
    let title: String
    var subtitle: String? = nil
    var subtitleLines = 1
    @ViewBuilder var leading: Leading
    @ViewBuilder var trailing: Trailing

    var body: some View {
        HStack(spacing: 14) {
            leading.frame(width: 42)
            VStack(alignment: .leading, spacing: 2) {
                Text(title).type(.headline).foregroundStyle(Theme.ink).lineLimit(1)
                if let subtitle, !subtitle.isEmpty {
                    Text(subtitle).type(.caption).foregroundStyle(Theme.inkMuted).lineLimit(subtitleLines)
                }
            }
            Spacer(minLength: 10)
            trailing
        }
        .padding(.horizontal, 16).padding(.vertical, 12)
        .contentShape(Rectangle())
    }
}

extension ListRow where Trailing == EmptyView {
    init(title: String, subtitle: String? = nil, subtitleLines: Int = 1, @ViewBuilder leading: () -> Leading) {
        self.init(title: title, subtitle: subtitle, subtitleLines: subtitleLines, leading: leading) { EmptyView() }
    }
}

/// Round check used as a list leading element.
struct RoundCheck: View {
    let on: Bool
    var body: some View {
        ZStack {
            Circle().strokeBorder(on ? Theme.primary : Theme.inkFaint, lineWidth: 1.6)
                .background(Circle().fill(on ? Theme.primary : .clear))
            if on { Image(systemName: "checkmark").font(.system(size: 11, weight: .bold)).foregroundStyle(.white) }
        }
        .frame(width: 24, height: 24)
    }
}

// MARK: - SearchField

struct SearchField: View {
    @Binding var text: String
    var placeholder = "Search"
    var height: CGFloat = 52
    var focus: FocusState<Bool>.Binding? = nil

    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: "magnifyingglass").font(.system(size: 18, weight: .regular)).foregroundStyle(Theme.ink)
            field
            if !text.isEmpty {
                Button { text = "" } label: {
                    Image(systemName: "xmark.circle.fill").font(.system(size: 15)).foregroundStyle(Theme.inkFaint)
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, 20)
        .frame(height: height)
        .background(Capsule().fill(Theme.surfaceRaised))
    }

    @ViewBuilder private var field: some View {
        let tf = TextField("", text: $text, prompt: Text(placeholder).foregroundStyle(Theme.inkFaint))
            .textFieldStyle(.plain)
            .font(.orbit(.body))
            .foregroundStyle(Theme.ink)
        if let focus { tf.focused(focus) } else { tf }
    }
}

/// Pill text input (same look as the search field, no magnifier).
struct PillField: View {
    let placeholder: String
    @Binding var text: String
    var icon: String? = nil
    var mono = false
    var fill: Color = Theme.surfaceRaised
    var onSubmit: () -> Void = {}

    var body: some View {
        HStack(spacing: 10) {
            if let icon { Image(systemName: icon).font(.system(size: 15)).foregroundStyle(Theme.inkMuted) }
            TextField("", text: $text, prompt: Text(placeholder).foregroundStyle(Theme.inkFaint))
                .textFieldStyle(.plain)
                .font(mono ? .system(size: 14, design: .monospaced) : .orbit(.body))
                .foregroundStyle(Theme.ink)
                .onSubmit(onSubmit)
        }
        .padding(.horizontal, 18)
        .frame(height: 46)
        .background(Capsule().fill(fill))
    }
}

// MARK: - TopBar

/// Back circle on the left, centered headline title (+ caption), action circles on the right.
struct TopBar<Trailing: View>: View {
    let title: String
    var subtitle: String? = nil
    var onPrimary = false
    var back: (() -> Void)? = nil
    @ViewBuilder var trailing: Trailing

    var body: some View {
        ZStack {
            VStack(spacing: 2) {
                Text(title).type(.headline).foregroundStyle(onPrimary ? .white : Theme.ink).lineLimit(1)
                if let subtitle, !subtitle.isEmpty {
                    Text(subtitle).type(.caption).foregroundStyle(onPrimary ? .white.opacity(0.75) : Theme.inkMuted).lineLimit(1)
                }
            }
            .padding(.horizontal, 130)
            HStack(spacing: 10) {
                if let back {
                    CircleButton(icon: "arrow.left", size: 48, kind: onPrimary ? .onPrimary : .raised, help: "Back", action: back)
                }
                Spacer()
                trailing
            }
        }
        .frame(height: 52)
    }
}

extension TopBar where Trailing == EmptyView {
    init(title: String, subtitle: String? = nil, onPrimary: Bool = false, back: (() -> Void)? = nil) {
        self.init(title: title, subtitle: subtitle, onPrimary: onPrimary, back: back) { EmptyView() }
    }
}

/// Section-level header: big title + caption on the left, actions on the right.
struct ScreenHeader<Trailing: View>: View {
    let title: String
    var subtitle: String? = nil
    @ViewBuilder var trailing: Trailing

    var body: some View {
        HStack(alignment: .center, spacing: 12) {
            VStack(alignment: .leading, spacing: 3) {
                Text(title).type(.display).foregroundStyle(Theme.ink)
                if let subtitle { Text(subtitle).type(.body).foregroundStyle(Theme.inkMuted).lineLimit(1) }
            }
            Spacer(minLength: 16)
            trailing
        }
    }
}

extension ScreenHeader where Trailing == EmptyView {
    init(title: String, subtitle: String? = nil) {
        self.init(title: title, subtitle: subtitle) { EmptyView() }
    }
}

// MARK: - Greeting header

struct GreetingHeader<Trailing: View>: View {
    let symbol: String
    let caption: String
    let name: String
    @ViewBuilder var trailing: Trailing

    var body: some View {
        HStack(spacing: 14) {
            ZStack {
                Circle().fill(Theme.primary)
                Image(systemName: symbol).font(.system(size: 22, weight: .regular)).foregroundStyle(.white)
            }
            .frame(width: 56, height: 56)
            VStack(alignment: .leading, spacing: 1) {
                Text(caption).type(.body).foregroundStyle(Theme.inkMuted)
                Text(name).type(.title1).foregroundStyle(Theme.ink).lineLimit(1)
            }
            Spacer(minLength: 16)
            trailing
        }
    }
}

// MARK: - Section title

struct SectionTitle<Trailing: View>: View {
    let title: String
    var caption: String? = nil
    @ViewBuilder var trailing: Trailing
    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 10) {
            Text(title).type(.title2).foregroundStyle(Theme.ink)
            if let caption { Text(caption).type(.caption).foregroundStyle(Theme.inkMuted) }
            Spacer()
            trailing
        }
    }
}

extension SectionTitle where Trailing == EmptyView {
    init(_ title: String, caption: String? = nil) { self.init(title: title, caption: caption) { EmptyView() } }
}

/// "See all →" text button.
struct LinkButton: View {
    let title: String
    var icon = "arrow.right"
    var onPrimary = false
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 5) { Text(title); Image(systemName: icon).font(.system(size: 11, weight: .semibold)) }
                .font(.orbit(.label))
                .foregroundStyle(onPrimary ? .white : Theme.primary)
        }
        .buttonStyle(.plain)
    }
}

// MARK: - Empty state

struct EmptyState: View {
    let icon: String
    let title: String
    let text: String
    var actionTitle: String? = nil
    var actionIcon: String? = nil
    var action: (() -> Void)? = nil

    var body: some View {
        VStack(spacing: 14) {
            IconCircle(icon: icon, size: 84, fill: Theme.surfaceRaised, tint: Theme.primary)
                .shadow(color: Theme.cardShadow, radius: 12, y: 6)
            Text(title).type(.title2).foregroundStyle(Theme.ink)
            Text(text).type(.body).foregroundStyle(Theme.inkMuted).multilineTextAlignment(.center).frame(maxWidth: 420)
            if let actionTitle, let action {
                Button(action: action) {
                    if let actionIcon { Label(actionTitle, systemImage: actionIcon) } else { Text(actionTitle) }
                }
                .buttonStyle(.pill(.primary))
                .padding(.top, 4)
            }
        }
        .padding(32)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

// MARK: - Slider

/// Pill slider: sunken track, primary fill, white knob. Commits on release.
struct PillSlider: View {
    let value: Double          // 0…100
    var tint: Color = Theme.primary
    var track: Color = Theme.surfaceSunken
    var height: CGFloat = 8
    let commit: (Double) -> Void
    @State private var local: Double?

    var body: some View {
        GeometryReader { g in
            let v = (local ?? value) / 100
            let knob: CGFloat = 20
            ZStack(alignment: .leading) {
                Capsule().fill(track).frame(height: height)
                Capsule().fill(tint).frame(width: max(height, (g.size.width - knob) * v + knob / 2), height: height)
                Circle().fill(Color.white)
                    .shadow(color: .black.opacity(0.15), radius: 3, y: 1)
                    .overlay(Circle().strokeBorder(tint.opacity(0.25), lineWidth: 1))
                    .frame(width: knob, height: knob)
                    .offset(x: (g.size.width - knob) * v)
            }
            .frame(height: g.size.height)
            .contentShape(Rectangle())
            .gesture(DragGesture(minimumDistance: 0)
                .onChanged { d in local = max(0, min(100, Double((d.location.x - knob / 2) / max(1, g.size.width - knob)) * 100)) }
                .onEnded { _ in if let l = local { commit(l.rounded()) }; local = nil })
        }
        .frame(height: 22)
    }
}

// MARK: - Status dot

struct StatusDot: View {
    let color: Color
    var pulsing = false
    var size: CGFloat = 8
    @State private var on = false
    var body: some View {
        ZStack {
            if pulsing {
                Circle().fill(color.opacity(0.35)).scaleEffect(on ? 2.4 : 1).opacity(on ? 0 : 1)
            }
            Circle().fill(color)
        }
        .frame(width: size, height: size)
        .onAppear { if pulsing { withAnimation(.easeOut(duration: 1.8).repeatForever(autoreverses: false)) { on = true } } }
    }
}

// MARK: - App icon

/// The Orbit app icon tile (glowing planet on deep violet), used wherever the brand appears in-app.
struct AppIconImage: View {
    private static let image: NSImage = {
        if let url = Bundle.main.url(forResource: "OrbitTile", withExtension: "png"), let img = NSImage(contentsOf: url) { return img }
        return NSApp.applicationIconImage
    }()
    var body: some View {
        Image(nsImage: Self.image).resizable().interpolation(.high).aspectRatio(1, contentMode: .fit)
    }
}

// MARK: - Menu bar glyph

/// Monochrome planet silhouette for the menu bar (template image, tinted by the system).
enum MenuBarGlyph {
    static let image: NSImage? = {
        guard let url = Bundle.main.url(forResource: "MenuBarGlyph", withExtension: "png"), let img = NSImage(contentsOf: url) else { return nil }
        img.size = NSSize(width: 18, height: 18)
        img.isTemplate = true
        return img
    }()
}

// MARK: - Drop overlay

/// Dashed outline shown while files hover over a drop target.
struct DropHighlight: View {
    let text: String
    var onPrimary = false
    var radius: CGFloat = Theme.rLG
    var body: some View {
        RoundedRectangle(cornerRadius: radius, style: .continuous)
            .strokeBorder(onPrimary ? Color.white : Theme.primary, style: StrokeStyle(lineWidth: 2, dash: [8, 6]))
            .background(RoundedRectangle(cornerRadius: radius, style: .continuous).fill((onPrimary ? Color.white : Theme.primary).opacity(0.1)))
            .overlay(
                Label(text, systemImage: "arrow.down.doc")
                    .font(.orbit(.headline))
                    .foregroundStyle(onPrimary ? Theme.onPrimaryIcon : Theme.primaryInk)
                    .padding(.horizontal, 18).frame(height: 40)
                    .background(Capsule().fill(onPrimary ? Color.white : Theme.primary))
            )
            .allowsHitTesting(false)
    }
}

// MARK: - Screen scaffold

/// Standard section layout: header (big title + actions), then content, centered with a max width.
struct ScreenScaffold<Trailing: View, Content: View>: View {
    let title: String
    var subtitle: String? = nil
    var maxWidth: CGFloat = 1480
    var scrolls = false
    @ViewBuilder var trailing: Trailing
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            ScreenHeader(title: title, subtitle: subtitle) { trailing }
                .padding(.horizontal, 32)
            if scrolls {
                // Horizontal padding lives inside the scroll view so card shadows aren't clipped.
                ScrollView(showsIndicators: false) {
                    content
                        .frame(maxWidth: .infinity, alignment: .topLeading)
                        .padding(.horizontal, 32).padding(.top, 8).padding(.bottom, 32)
                }
            } else {
                content.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
                    .padding(.horizontal, 32).padding(.top, 8).padding(.bottom, 28)
            }
        }
        .padding(.top, 26)
        .frame(maxWidth: maxWidth + 64)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
    }
}

import AppKit
import OrbitCore
import SwiftUI

// Flat layout primitives (design/DESIGN.md → "Layout rules"). The page is one plane: sections
// separated by whitespace and hairlines. Controls never sit in a track, tile or inner well.

// MARK: - Hairline

struct Hairline: View {
    var vertical = false
    var color: Color = Theme.line
    var body: some View {
        Rectangle().fill(color)
            .frame(width: vertical ? 1 : nil, height: vertical ? nil : 1)
    }
}

// MARK: - CircleButton

/// `plain` has no fill (a soft wash on hover); `primary` / `danger` are filled and used for the
/// one main control of a group (play, stop).
enum CircleKind { case plain, primary, danger }

/// Round icon button with an optional danger count badge / dot.
struct CircleButton: View {
    let icon: String
    var size: CGFloat = 36
    var kind: CircleKind = .plain
    var tint: Color? = nil
    var badge: Int? = nil
    var dot = false
    var help: String? = nil
    let action: () -> Void
    @State private var hover = false
    @Environment(\.isEnabled) private var enabled

    var body: some View {
        Button(action: action) {
            CircleGlyph(icon: icon, size: size, kind: kind, tint: tint, hover: hover && enabled)
                .overlay(alignment: .topTrailing) { badgeView }
                .contentShape(Circle())
        }
        .buttonStyle(PressableStyle(scale: 0.92))
        .opacity(enabled ? 1 : 0.35)
        .onHover { h in withAnimation(.easeOut(duration: 0.12)) { hover = h } }
        .help(help ?? "")
    }

    @ViewBuilder private var badgeView: some View {
        if let badge, badge > 0 {
            CountBadge(count: badge).offset(x: 5, y: -3)
        } else if dot {
            Circle().fill(Theme.danger).frame(width: 8, height: 8).offset(x: -size * 0.18, y: size * 0.18)
        }
    }
}

struct CircleGlyph: View {
    let icon: String
    var size: CGFloat = 36
    var kind: CircleKind = .plain
    var tint: Color? = nil
    var hover = false

    var body: some View {
        ZStack {
            switch kind {
            case .plain: Circle().fill(hover ? Theme.hover : .clear)
            case .primary: Circle().fill(Theme.primary).brightness(hover ? 0.05 : 0)
            case .danger: Circle().fill(Theme.danger).brightness(hover ? 0.05 : 0)
            }
            Image(systemName: icon)
                .font(.system(size: size * (kind == .plain ? 0.46 : 0.4), weight: .regular))
                .foregroundStyle(kind == .plain ? (tint ?? Theme.ink) : .white)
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
            .frame(minWidth: 18, minHeight: 18)
            .background(Capsule().fill(Theme.danger))
    }
}

// MARK: - ActionButton

/// A plain icon + label button sitting directly on its parent (no tile, no track).
/// `stacked` puts the label under the icon (button groups); otherwise it's an inline row.
struct ActionButton: View {
    let icon: String
    let title: String
    var stacked = true
    var tint: Color = Theme.ink
    var badge: Int? = nil
    var help: String? = nil
    let action: () -> Void
    @State private var hover = false
    @Environment(\.isEnabled) private var enabled

    var body: some View {
        Button(action: action) {
            Group {
                if stacked {
                    VStack(spacing: 6) {
                        Image(systemName: icon).font(.system(size: 19, weight: .regular))
                            .foregroundStyle(tint)
                            .frame(width: 44, height: 36)
                            .overlay(alignment: .topTrailing) {
                                if let badge, badge > 0 { CountBadge(count: badge).offset(x: 2, y: -4) }
                            }
                        Text(title).type(.caption).foregroundStyle(hover ? Theme.ink : Theme.inkMuted)
                            .lineLimit(1).minimumScaleFactor(0.85)
                    }
                    .padding(.horizontal, 6).padding(.vertical, 8)
                    .frame(minWidth: 72)
                    .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(hover && enabled ? Theme.hover : .clear))
                } else {
                    HStack(spacing: 8) {
                        Image(systemName: icon).font(.system(size: 14, weight: .regular)).foregroundStyle(tint)
                        Text(title).type(.label).foregroundStyle(Theme.ink).lineLimit(1)
                        if let badge, badge > 0 { CountBadge(count: badge) }
                    }
                    .padding(.horizontal, 10).frame(height: 32)
                    .background(Capsule().fill(hover && enabled ? Theme.hover : .clear))
                }
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle(scale: 0.95))
        .opacity(enabled ? 1 : 0.35)
        .onHover { h in withAnimation(.easeOut(duration: 0.12)) { hover = h } }
        .help(help ?? title)
    }
}

// MARK: - Tag

/// Inline status: a colored dot (or icon) and a label. No fill.
struct Tag: View {
    let text: String
    var icon: String? = nil
    var color: Color = Theme.inkMuted
    var dot: Bool = false
    var textColor: Color? = nil

    var body: some View {
        HStack(spacing: 6) {
            if dot { Circle().fill(color).frame(width: 7, height: 7) }
            if let icon { Image(systemName: icon).font(.system(size: 11, weight: .semibold)).foregroundStyle(color) }
            Text(text).type(.label).foregroundStyle(textColor ?? (dot ? Theme.inkMuted : color)).lineLimit(1)
        }
        .fixedSize()
    }
}

// MARK: - ChoicePicker

/// Segmented choice without a track: plain labels, the selected one is a single filled pill.
struct ChoicePicker<T: Hashable>: View {
    let options: [(value: T, label: String)]
    @Binding var selection: T
    var icons: [String]? = nil
    var help: String? = nil
    @Namespace private var ns

    var body: some View {
        HStack(spacing: 2) {
            ForEach(Array(options.enumerated()), id: \.offset) { i, o in
                ChoiceItem(label: o.label, icon: icons.flatMap { i < $0.count ? $0[i] : nil },
                           selected: selection == o.value, ns: ns) {
                    withAnimation(Theme.spring) { selection = o.value }
                }
            }
        }
        .help(help ?? "")
    }
}

private struct ChoiceItem: View {
    let label: String
    let icon: String?
    let selected: Bool
    let ns: Namespace.ID
    let action: () -> Void
    @State private var hover = false

    var body: some View {
        Button(action: action) {
            HStack(spacing: 6) {
                if let icon { Image(systemName: icon).font(.system(size: 12, weight: .medium)) }
                if !label.isEmpty { Text(label).font(.orbit(.label)).lineLimit(1).fixedSize() }
            }
            .foregroundStyle(selected ? Theme.primaryInk : (hover ? Theme.ink : Theme.inkMuted))
            .padding(.horizontal, label.isEmpty ? 9 : 12).frame(height: 30)
            .background {
                if selected { Capsule().fill(Theme.primary).matchedGeometryEffect(id: "sel", in: ns) }
            }
            .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .onHover { hover = $0 }
    }
}

// MARK: - Stats

/// A plain number with a label: no tile. Lay several out in a `StatRow`.
struct StatItem<Extra: View>: View {
    let label: String
    let value: String
    var caption: String? = nil
    var icon: String? = nil
    var valueColor: Color = Theme.ink
    var action: (() -> Void)? = nil
    @ViewBuilder var extra: Extra
    @State private var hover = false

    var body: some View {
        let content = VStack(alignment: .leading, spacing: 4) {
            HStack(spacing: 6) {
                if let icon { Image(systemName: icon).font(.system(size: 12, weight: .medium)) }
                Text(label).type(.label)
                if action != nil {
                    Image(systemName: "arrow.up.right").font(.system(size: 9, weight: .semibold)).opacity(hover ? 1 : 0)
                }
            }
            .foregroundStyle(Theme.inkMuted)
            HStack(alignment: .lastTextBaseline, spacing: 10) {
                Text(value).font(.outfit(26, .semibold)).tracking(-0.3).foregroundStyle(valueColor)
                    .lineLimit(1).minimumScaleFactor(0.6).contentTransition(.numericText())
                extra
            }
            if let caption {
                Text(caption).type(.caption).foregroundStyle(Theme.inkMuted).lineLimit(1)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .contentShape(Rectangle())

        if let action {
            Button(action: action) { content }
                .buttonStyle(PressableStyle(scale: 0.98))
                .onHover { hover = $0 }
        } else {
            content
        }
    }
}

extension StatItem where Extra == EmptyView {
    init(label: String, value: String, caption: String? = nil, icon: String? = nil, valueColor: Color = Theme.ink, action: (() -> Void)? = nil) {
        self.init(label: label, value: value, caption: caption, icon: icon, valueColor: valueColor, action: action) { EmptyView() }
    }
}

/// Stats in one row, separated by vertical hairlines.
struct StatRow<Content: View>: View {
    @ViewBuilder let content: Content
    var body: some View {
        HStack(alignment: .top, spacing: 0) {
            Group(subviews: content) { subs in
                ForEach(Array(subs.enumerated()), id: \.offset) { i, s in
                    if i > 0 { Hairline(vertical: true).frame(height: 56).padding(.horizontal, 24) }
                    s
                }
            }
        }
    }
}

/// Thin rounded vertical bars that grow in with a stagger (inline chart).
struct MiniBars: View {
    let values: [Double]          // 0…1
    var colors: [Color] = []
    var barWidth: CGFloat = 3
    var spacing: CGFloat = 3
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

/// Four rising bars, `level` of them filled.
struct SignalBars: View {
    let level: Int
    var height: CGFloat = 18
    var body: some View {
        HStack(alignment: .bottom, spacing: 3) {
            ForEach(0..<4) { i in
                Capsule().fill(i < level ? Theme.primary : Theme.chartGrey)
                    .frame(width: 4, height: height * CGFloat(i + 1) / 4)
            }
        }
        .frame(height: height, alignment: .bottom)
    }
}

// MARK: - ProgressRing

struct ProgressRing<Center: View>: View {
    let progress: Double
    var size: CGFloat = 64
    var line: CGFloat = 5
    var tint: Color = Theme.primary
    var track: Color = Theme.line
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
    init(progress: Double, size: CGFloat = 64, line: CGFloat = 5, tint: Color = Theme.primary, track: Color = Theme.line) {
        self.init(progress: progress, size: size, line: line, tint: tint, track: track) { EmptyView() }
    }
}

/// Thin capsule progress bar.
struct ProgressBar: View {
    let value: Double
    var tint: Color = Theme.primary
    var height: CGFloat = 4
    var body: some View {
        GeometryReader { g in
            ZStack(alignment: .leading) {
                Capsule().fill(Theme.line)
                Capsule().fill(tint).frame(width: max(height, g.size.width * min(1, max(0, value))))
            }
        }
        .frame(height: height)
        .animation(.easeOut(duration: 0.25), value: value)
    }
}

// MARK: - Lists

/// A row on the page: plain leading glyph/avatar, title + caption, trailing controls.
/// Rows are separated with `RowDivider`, never boxed.
struct ListRow<Leading: View, Trailing: View>: View {
    let title: String
    var subtitle: String? = nil
    var subtitleLines = 1
    var hoverable = true
    @ViewBuilder var leading: Leading
    @ViewBuilder var trailing: Trailing
    @State private var hover = false

    var body: some View {
        HStack(spacing: 14) {
            leading.frame(width: 36)
            VStack(alignment: .leading, spacing: 2) {
                Text(title).type(.row).foregroundStyle(Theme.ink).lineLimit(1)
                if let subtitle, !subtitle.isEmpty {
                    Text(subtitle).type(.caption).foregroundStyle(Theme.inkMuted).lineLimit(subtitleLines)
                }
            }
            Spacer(minLength: 10)
            trailing
        }
        .padding(.horizontal, 12).padding(.vertical, 11)
        .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(hover && hoverable ? Theme.hover : .clear))
        .contentShape(Rectangle())
        .onHover { hover = $0 }
    }
}

extension ListRow where Trailing == EmptyView {
    init(title: String, subtitle: String? = nil, subtitleLines: Int = 1, hoverable: Bool = true, @ViewBuilder leading: () -> Leading) {
        self.init(title: title, subtitle: subtitle, subtitleLines: subtitleLines, hoverable: hoverable, leading: leading) { EmptyView() }
    }
}

/// Inset hairline between list rows.
struct RowDivider: View {
    var inset: CGFloat = 62
    var body: some View { Hairline().padding(.leading, inset).padding(.trailing, 12) }
}

/// Rows separated by inset hairlines.
struct RowStack<Content: View>: View {
    var inset: CGFloat = 62
    @ViewBuilder let content: Content
    var body: some View {
        VStack(spacing: 0) {
            Group(subviews: content) { subs in
                ForEach(Array(subs.enumerated()), id: \.offset) { i, s in
                    s
                    if i < subs.count - 1 { RowDivider(inset: inset) }
                }
            }
        }
    }
}

/// A plain leading icon for list rows.
struct RowIcon: View {
    let icon: String
    var tint: Color = Theme.ink
    var size: CGFloat = 18
    var body: some View {
        Image(systemName: icon).font(.system(size: size, weight: .regular)).foregroundStyle(tint)
            .frame(width: 36, height: 36)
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
        .frame(width: 22, height: 22)
    }
}

// MARK: - Fields

struct SearchField: View {
    @Binding var text: String
    var placeholder = "Search"
    var height: CGFloat = 38
    var focus: FocusState<Bool>.Binding? = nil

    var body: some View {
        HStack(spacing: 10) {
            Image(systemName: "magnifyingglass").font(.system(size: 14, weight: .regular)).foregroundStyle(Theme.inkMuted)
            field
            if !text.isEmpty {
                Button { text = "" } label: {
                    Image(systemName: "xmark.circle.fill").font(.system(size: 13)).foregroundStyle(Theme.inkFaint)
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, 14)
        .frame(height: height)
        .background(Capsule().fill(Theme.field))
    }

    @ViewBuilder private var field: some View {
        let tf = TextField("", text: $text, prompt: Text(placeholder).foregroundStyle(Theme.inkFaint))
            .textFieldStyle(.plain)
            .font(.orbit(.body))
            .foregroundStyle(Theme.ink)
        if let focus { tf.focused(focus) } else { tf }
    }
}

/// Pill text input.
struct PillField: View {
    let placeholder: String
    @Binding var text: String
    var icon: String? = nil
    var mono = false
    var onSubmit: () -> Void = {}

    var body: some View {
        HStack(spacing: 10) {
            if let icon { Image(systemName: icon).font(.system(size: 14)).foregroundStyle(Theme.inkMuted) }
            TextField("", text: $text, prompt: Text(placeholder).foregroundStyle(Theme.inkFaint))
                .textFieldStyle(.plain)
                .font(mono ? .system(size: 13, design: .monospaced) : .orbit(.body))
                .foregroundStyle(Theme.ink)
                .onSubmit(onSubmit)
        }
        .padding(.horizontal, 14)
        .frame(height: 38)
        .background(Capsule().fill(Theme.field))
    }
}

// MARK: - Headers

/// Page header: big title + caption on the left, actions on the right.
struct PageHeader<Trailing: View>: View {
    let title: String
    var subtitle: String? = nil
    var back: (() -> Void)? = nil
    @ViewBuilder var trailing: Trailing

    var body: some View {
        HStack(alignment: .center, spacing: 12) {
            if let back {
                CircleButton(icon: "chevron.left", size: 36, help: "Back", action: back).padding(.leading, -8)
            }
            VStack(alignment: .leading, spacing: 4) {
                Text(title).type(.display).foregroundStyle(Theme.ink).lineLimit(1)
                if let subtitle, !subtitle.isEmpty {
                    Text(subtitle).type(.body).foregroundStyle(Theme.inkMuted).lineLimit(1)
                }
            }
            Spacer(minLength: 16)
            trailing
        }
    }
}

extension PageHeader where Trailing == EmptyView {
    init(title: String, subtitle: String? = nil, back: (() -> Void)? = nil) {
        self.init(title: title, subtitle: subtitle, back: back) { EmptyView() }
    }
}

/// Section: title (+ caption) with optional trailing control, then the content, no container.
struct FlatSection<Trailing: View, Content: View>: View {
    let title: String
    var caption: String? = nil
    var spacing: CGFloat = 12
    @ViewBuilder var trailing: Trailing
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: spacing) {
            SectionTitle(title: title, caption: caption) { trailing }
            content
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

extension FlatSection where Trailing == EmptyView {
    init(_ title: String, caption: String? = nil, spacing: CGFloat = 12, @ViewBuilder content: () -> Content) {
        self.init(title: title, caption: caption, spacing: spacing, trailing: { EmptyView() }, content: content)
    }
}

struct SectionTitle<Trailing: View>: View {
    let title: String
    var caption: String? = nil
    @ViewBuilder var trailing: Trailing
    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 10) {
            Text(title).type(.title2).foregroundStyle(Theme.ink)
            if let caption { Text(caption).type(.caption).foregroundStyle(Theme.inkMuted).lineLimit(1) }
            Spacer(minLength: 8)
            trailing
        }
        .frame(minHeight: 30)
    }
}

extension SectionTitle where Trailing == EmptyView {
    init(_ title: String, caption: String? = nil) { self.init(title: title, caption: caption) { EmptyView() } }
}

/// "See all →" text button.
struct LinkButton: View {
    let title: String
    var icon = "arrow.right"
    let action: () -> Void
    @State private var hover = false
    var body: some View {
        Button(action: action) {
            HStack(spacing: 5) { Text(title); Image(systemName: icon).font(.system(size: 10, weight: .semibold)) }
                .font(.orbit(.label))
                .foregroundStyle(Theme.primary)
                .opacity(hover ? 0.75 : 1)
        }
        .buttonStyle(.plain)
        .onHover { hover = $0 }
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
        VStack(spacing: 12) {
            Image(systemName: icon).font(.system(size: 40, weight: .ultraLight)).foregroundStyle(Theme.primary)
                .padding(.bottom, 4)
            Text(title).type(.title2).foregroundStyle(Theme.ink)
            Text(text).type(.body).foregroundStyle(Theme.inkMuted).multilineTextAlignment(.center).frame(maxWidth: 420)
            if let actionTitle, let action {
                Button(action: action) {
                    if let actionIcon { Label(actionTitle, systemImage: actionIcon) } else { Text(actionTitle) }
                }
                .buttonStyle(.pill(.primary))
                .padding(.top, 6)
            }
        }
        .padding(32)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

// MARK: - Slider

/// Thin slider: hairline track, primary fill, white knob. Commits on release.
struct FlatSlider: View {
    let value: Double
    var range: ClosedRange<Double> = 0...100
    var tint: Color = Theme.primary
    var onChange: ((Double) -> Void)? = nil
    let commit: (Double) -> Void
    @State private var local: Double?

    var body: some View {
        GeometryReader { g in
            let span = max(0.0001, range.upperBound - range.lowerBound)
            let v = ((local ?? value) - range.lowerBound) / span
            let knob: CGFloat = 16
            ZStack(alignment: .leading) {
                Capsule().fill(Theme.line).frame(height: 4)
                Capsule().fill(tint).frame(width: max(4, (g.size.width - knob) * v + knob / 2), height: 4)
                Circle().fill(Color.white)
                    .shadow(color: .black.opacity(0.18), radius: 2, y: 1)
                    .overlay(Circle().strokeBorder(Theme.lineStrong, lineWidth: 0.5))
                    .frame(width: knob, height: knob)
                    .offset(x: (g.size.width - knob) * v)
            }
            .frame(height: g.size.height)
            .contentShape(Rectangle())
            .gesture(DragGesture(minimumDistance: 0)
                .onChanged { d in
                    let f = max(0, min(1, Double((d.location.x - knob / 2) / max(1, g.size.width - knob))))
                    local = (range.lowerBound + f * span).rounded()
                    if let l = local { onChange?(l) }
                }
                .onEnded { _ in if let l = local { commit(l) }; local = nil })
        }
        .frame(height: 20)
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

// MARK: - Drop zone

/// Dashed outline shown while files hover over a drop target.
struct DropHighlight: View {
    let text: String
    var radius: CGFloat = Theme.rLG
    var body: some View {
        RoundedRectangle(cornerRadius: radius, style: .continuous)
            .strokeBorder(Theme.primary, style: StrokeStyle(lineWidth: 2, dash: [8, 6]))
            .background(RoundedRectangle(cornerRadius: radius, style: .continuous).fill(Theme.page.opacity(0.92)))
            .overlay(
                Label(text, systemImage: "arrow.down.doc")
                    .font(.orbit(.headline))
                    .foregroundStyle(Theme.primary)
            )
            .allowsHitTesting(false)
    }
}

// MARK: - Page scaffold

/// Standard page: header (big title + actions), then content, centered with a max width.
struct Page<Trailing: View, Content: View>: View {
    let title: String
    var subtitle: String? = nil
    var maxWidth: CGFloat = 1320
    var scrolls = false
    var back: (() -> Void)? = nil
    @ViewBuilder var trailing: Trailing
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 28) {
            PageHeader(title: title, subtitle: subtitle, back: back) { trailing }
                .padding(.horizontal, Theme.pagePad)
            if scrolls {
                ScrollView(showsIndicators: false) {
                    content
                        .frame(maxWidth: .infinity, alignment: .topLeading)
                        .padding(.horizontal, Theme.pagePad).padding(.bottom, 40)
                }
            } else {
                content.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
                    .padding(.horizontal, Theme.pagePad).padding(.bottom, 32)
            }
        }
        .padding(.top, 34)
        .frame(maxWidth: maxWidth + Theme.pagePad * 2)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
    }
}

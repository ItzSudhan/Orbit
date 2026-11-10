import AppKit
import OrbitCore
import SwiftUI

struct RootView: View {
    @Environment(AppModel.self) private var model
    @Namespace private var ns

    var body: some View {
        @Bindable var model = model
        ZStack {
            AppBackground(paused: !model.windowVisible)
            HStack(spacing: 0) {
                Sidebar(ns: ns)
                    .padding(.leading, 18).padding(.top, 12).padding(.bottom, 18)
                ZStack {
                    switch model.section {
                    case .orbit: OrbitScreen().transition(.screen)
                    case .discover: DiscoverScreen().transition(.screen)
                    case .messages: MessagesScreen().transition(.screen)
                    case .files: FilesScreen().transition(.screen)
                    case .phone: PhoneScreen().transition(.screen)
                    case .transfers: TransfersScreen().transition(.screen)
                    case .notifications: NotificationsScreen().transition(.screen)
                    case .media: MediaScreen().transition(.screen)
                    case .commands: CommandsScreen().transition(.screen)
                    case .settings: SettingsScreen().transition(.screen)
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .animation(.spring(response: 0.5, dampingFraction: 0.85), value: model.section)
            }
            VStack {
                if let call = model.call { CallBanner(call: call).transition(.move(edge: .top).combined(with: .opacity)) }
                ToastStack()
                Spacer()
            }
            .padding(.top, 18)
            .animation(.spring(response: 0.45, dampingFraction: 0.75), value: model.call)
            .allowsHitTesting(model.call != nil || !model.toasts.isEmpty)

            if model.pairRequest != nil {
                PairPromptOverlay().transition(.opacity.combined(with: .scale(scale: 1.06)))
            }
            if model.showQR {
                QRPairingOverlay().transition(.opacity.combined(with: .scale(scale: 0.94)))
            }
            if model.showActions {
                ActionsSheet().transition(.opacity.combined(with: .scale(scale: 0.96)))
            }
            if let v = model.phone.viewer {
                ViewerOverlay(item: v).transition(.opacity.combined(with: .scale(scale: 0.94)))
            }
            if let c = model.system.countdown {
                PowerCountdownBanner(c: c).transition(.opacity.combined(with: .scale(scale: 1.05)))
            }
            if model.showOnboarding {
                OnboardingView().transition(.opacity)
            }
        }
        .animation(.spring(response: 0.45, dampingFraction: 0.8), value: model.pairRequest)
        .animation(.spring(response: 0.45, dampingFraction: 0.8), value: model.showQR)
        .animation(.easeInOut(duration: 0.4), value: model.showOnboarding)
        .animation(.spring(response: 0.4, dampingFraction: 0.82), value: model.showActions)
        .animation(.spring(response: 0.4, dampingFraction: 0.82), value: model.phone.viewer)
        .animation(.spring(response: 0.4, dampingFraction: 0.82), value: model.system.countdown)
        .background(WindowObserver { visible in model.windowVisible = visible })

    }
}

extension AnyTransition {
    static var screen: AnyTransition {
        .asymmetric(insertion: .opacity.combined(with: .scale(scale: 0.97)).combined(with: .offset(y: 12)),
                    removal: .opacity.combined(with: .scale(scale: 1.02)))
    }
}

/// Tracks window visibility (occlusion / miniaturise / close) so animations pause when hidden.
struct WindowObserver: NSViewRepresentable {
    let onChange: @MainActor (Bool) -> Void

    func makeNSView(context: Context) -> ObserverView {
        let v = ObserverView()
        v.onChange = onChange
        return v
    }
    func updateNSView(_ nsView: ObserverView, context: Context) {}

    final class ObserverView: NSView {
        var onChange: (@MainActor (Bool) -> Void)?
        private var tokens: [NSObjectProtocol] = []

        override func viewDidMoveToWindow() {
            super.viewDidMoveToWindow()
            tokens.forEach(NotificationCenter.default.removeObserver)
            tokens = []
            guard let w = window else { return }
            w.isMovableByWindowBackground = true
            w.titlebarAppearsTransparent = true
            w.backgroundColor = .windowBackgroundColor
            let names: [Notification.Name] = [NSWindow.didChangeOcclusionStateNotification, NSWindow.didMiniaturizeNotification,
                                              NSWindow.didDeminiaturizeNotification, NSWindow.willCloseNotification]
            for n in names {
                tokens.append(NotificationCenter.default.addObserver(forName: n, object: w, queue: .main) { [weak self] note in
                    let closing = note.name == NSWindow.willCloseNotification
                    MainActor.assumeIsolated {
                        guard let self, let w = self.window else { return }
                        let visible = !closing && w.occlusionState.contains(.visible) && !w.isMiniaturized
                        self.onChange?(visible)
                    }
                })
            }
            onChange?(w.occlusionState.contains(.visible))
        }
    }
}

// MARK: - Sidebar

struct Sidebar: View {
    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var scheme
    let ns: Namespace.ID
    @State private var hover: AppSection?

    var body: some View {
        VStack(spacing: 8) {
            ForEach(AppSection.sidebar) { s in
                let selected = model.section == s || (s == .orbit && model.section == .commands)
                Button {
                    withAnimation(.spring(response: 0.42, dampingFraction: 0.78)) { model.section = s }
                } label: {
                    ZStack {
                        if selected {
                            RoundedRectangle(cornerRadius: 16, style: .continuous)
                                .fill(LinearGradient(colors: [Theme.periwinkle.opacity(0.85), Theme.periwinkle], startPoint: .top, endPoint: .bottom))
                                .shadow(color: Theme.periwinkle.opacity(0.45), radius: 10, y: 4)
                                .matchedGeometryEffect(id: "sel", in: ns)
                        } else if hover == s {
                            RoundedRectangle(cornerRadius: 16, style: .continuous).fill(Color.fg.opacity(0.06))
                        }
                        Group {
                            if s == .orbit {
                                OrbitGlyph(color: selected ? (scheme == .dark ? .white : Color(nsColor: NSColor(hex: 0x1C2140))) : Color.fg.opacity(0.65))
                                    .frame(width: 26, height: 26)
                            } else {
                                Image(systemName: s.icon)
                                    .font(.system(size: 21, weight: .regular))
                                    .foregroundStyle(selected ? Color.white : Color.fg.opacity(0.65))
                                    .symbolEffect(.bounce, value: selected)
                            }
                        }
                        if let n = badge(s), n > 0 {
                            Text("\(min(n, 99))")
                                .font(.system(size: 10, weight: .bold))
                                .foregroundStyle(Color.fg)
                                .padding(.horizontal, 4).frame(minWidth: 17, minHeight: 17)
                                .background(Capsule().fill(Theme.red))
                                .overlay(Capsule().strokeBorder(Color.card, lineWidth: 1.5))
                                .offset(x: 13, y: -12)
                        }
                    }
                    .frame(width: 52, height: 52)
                    .contentShape(Rectangle())
                }
                .buttonStyle(PressableStyle())
                .onHover { hover = $0 ? s : (hover == s ? nil : hover) }
                .help(s.title)
            }
            Spacer()
            VStack(spacing: 8) {
                StatusDot(color: model.nodeRunning ? (model.connectedPaired.isEmpty ? Theme.amber : Theme.mint) : Theme.red)
                    .frame(width: 12, height: 12).scaleEffect(1.4)
                Text("\(model.connectedPaired.count)")
                    .font(.system(size: 13, weight: .semibold)).foregroundStyle(Color.fg.opacity(0.8))
            }
            .padding(.bottom, 22)
            .help(model.nodeRunning ? "\(model.connectedPaired.count) device(s) connected" : (model.nodeError ?? "Offline"))
        }
        .padding(.top, 22)
        .frame(width: 80)
        .frame(maxHeight: .infinity)
        .glass(30)
    }

    private func badge(_ s: AppSection) -> Int? {
        switch s {
        case .notifications: model.notifications.count
        case .messages: model.messages.unreadTotal
        case .transfers: model.activeTransfers.count
        default: nil
        }
    }
}

struct OrbitLogo: View {
    var body: some View {
        TimelineView(.animation(minimumInterval: 1 / 20)) { ctx in
            let t = ctx.date.timeIntervalSinceReferenceDate
            Canvas { g, s in
                let c = CGPoint(x: s.width / 2, y: s.height / 2)
                let r = s.width * 0.42
                g.stroke(Path(ellipseIn: CGRect(x: c.x - r, y: c.y - r * 0.45, width: r * 2, height: r * 0.9)),
                         with: .linearGradient(Gradient(colors: [Theme.cyan, Theme.pink]), startPoint: .zero, endPoint: CGPoint(x: s.width, y: s.height)), lineWidth: 1.6)
                let core = s.width * 0.17
                g.drawLayer { l in
                    l.addFilter(.blur(radius: 4))
                    l.fill(Path(ellipseIn: CGRect(x: c.x - core * 1.4, y: c.y - core * 1.4, width: core * 2.8, height: core * 2.8)), with: .color(Theme.cyan.opacity(0.7)))
                }
                g.fill(Path(ellipseIn: CGRect(x: c.x - core, y: c.y - core, width: core * 2, height: core * 2)), with: .color(Theme.periwinkle))
                let a = t * 1.2
                let p = CGPoint(x: c.x + cos(a) * r, y: c.y + sin(a) * r * 0.45)
                g.fill(Path(ellipseIn: CGRect(x: p.x - 3, y: p.y - 3, width: 6, height: 6)), with: .color(Theme.pink))
            }
        }
    }
}

// MARK: - Toasts & banners

struct ToastStack: View {
    @Environment(AppModel.self) private var model
    var body: some View {
        VStack(spacing: 8) {
            ForEach(model.toasts) { t in
                HStack(spacing: 12) {
                    Image(systemName: t.icon)
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(Theme.tint(t.tint))
                        .symbolEffect(.bounce, options: .nonRepeating)
                        .frame(width: 22)
                    VStack(alignment: .leading, spacing: 1) {
                        Text(t.title).font(.system(size: 13, weight: .semibold)).foregroundStyle(Color.fg)
                        if let s = t.subtitle, !s.isEmpty {
                            Text(s).font(.system(size: 11)).foregroundStyle(Color.fg.opacity(0.6)).lineLimit(1)
                        }
                    }
                }
                .padding(.horizontal, 16).padding(.vertical, 10)
                .frame(minWidth: 240, maxWidth: 420, alignment: .leading)
                .glass(16, highlight: Theme.tint(t.tint))
                .transition(.move(edge: .top).combined(with: .opacity).combined(with: .scale(scale: 0.9)))
                .onTapGesture { model.toasts.removeAll { $0.id == t.id } }
            }
        }
        .animation(.spring(response: 0.4, dampingFraction: 0.75), value: model.toasts)
    }
}

struct CallBanner: View {
    @Environment(AppModel.self) private var model
    let call: CallInfo
    @State private var ring = false
    var body: some View {
        HStack(spacing: 14) {
            ZStack {
                Circle().fill(Theme.mint.opacity(0.25)).frame(width: 44, height: 44).scaleEffect(ring ? 1.25 : 1)
                Image(systemName: call.event == "talking" ? "phone.connection.fill" : "phone.fill")
                    .font(.system(size: 18, weight: .bold)).foregroundStyle(Theme.mint)
                    .symbolEffect(.wiggle, options: .repeat(.continuous), isActive: call.event == "ringing")
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(call.event == "talking" ? "On a call" : "Incoming call").font(.system(size: 11, weight: .semibold)).foregroundStyle(Color.fg.opacity(0.6))
                Text(call.contact ?? call.number).font(.system(size: 16, weight: .bold)).foregroundStyle(Color.fg)
                if call.contact != nil { Text(call.number).font(.system(size: 11)).foregroundStyle(Color.fg.opacity(0.5)) }
            }
            Spacer(minLength: 16)
            Text("on \(model.deviceName(call.deviceId))").font(.system(size: 11)).foregroundStyle(Color.fg.opacity(0.5))
            Button { model.call = nil } label: { Image(systemName: "xmark").font(.system(size: 11, weight: .bold)) }
                .buttonStyle(OrbitButtonStyle())
        }
        .padding(.horizontal, 18).padding(.vertical, 12)
        .frame(width: 440)
        .glass(22, highlight: Theme.mint)
        .onAppear { withAnimation(.easeInOut(duration: 0.8).repeatForever()) { ring = true } }
    }
}

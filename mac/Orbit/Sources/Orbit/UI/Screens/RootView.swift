import AppKit
import OrbitCore
import SwiftUI

struct RootView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        @Bindable var model = model
        ZStack {
            Theme.canvas.ignoresSafeArea()
            HStack(spacing: 0) {
                Sidebar()
                Hairline(vertical: true)
                ZStack {
                    switch model.section {
                    case .orbit: HomeScreen().transition(.screen)
                    case .device: DeviceScreen().transition(.screen)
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
                .background(Theme.page.ignoresSafeArea())
                .animation(Theme.spring, value: model.section)
            }
            VStack(spacing: 10) {
                if let call = model.call { CallBanner(call: call).transition(.move(edge: .top).combined(with: .opacity)) }
                ToastStack()
                Spacer()
            }
            .padding(.top, 18)
            .animation(Theme.spring, value: model.call)
            .allowsHitTesting(model.call != nil || !model.toasts.isEmpty)

            if model.pairRequest != nil {
                PairPromptOverlay().transition(.opacity.combined(with: .scale(scale: 1.04)))
            }
            if model.showQR {
                QRPairingOverlay().transition(.opacity.combined(with: .scale(scale: 0.96)))
            }
            if model.showActions {
                ActionsSheet().transition(.opacity.combined(with: .scale(scale: 0.97)))
            }
            if let v = model.phone.viewer {
                ViewerOverlay(item: v).transition(.opacity.combined(with: .scale(scale: 0.96)))
            }
            if let c = model.system.countdown {
                PowerCountdownBanner(c: c).transition(.opacity.combined(with: .scale(scale: 1.04)))
            }
            if model.updater.showSheet {
                UpdateSheet().transition(.opacity.combined(with: .scale(scale: 0.97)))
            }
            if model.showOnboarding {
                OnboardingView().transition(.opacity)
            }
        }
        .font(.orbit(.body))
        .foregroundStyle(Theme.ink)
        .animation(Theme.spring, value: model.pairRequest)
        .animation(Theme.spring, value: model.showQR)
        .animation(.easeInOut(duration: 0.35), value: model.showOnboarding)
        .animation(Theme.spring, value: model.showActions)
        .animation(Theme.spring, value: model.phone.viewer)
        .animation(Theme.spring, value: model.system.countdown)
        .animation(Theme.spring, value: model.updater.showSheet)
        .background(WindowObserver { visible in model.windowVisible = visible })
    }
}

extension AnyTransition {
    /// Crossfade + 10 px slide.
    static var screen: AnyTransition {
        .asymmetric(insertion: .opacity.combined(with: .offset(y: 10)), removal: .opacity)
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
            w.backgroundColor = NSColor(name: nil) { ap in
                ap.bestMatch(from: [.darkAqua, .aqua]) == .darkAqua ? NSColor(hex: 0x12141C) : NSColor(hex: 0xE3E8F6)
            }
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

/// Slim column on the canvas: plain icons with labels; the selected one sits in a primary circle.
struct Sidebar: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        VStack(spacing: 0) {
            // Leave room for the traffic lights.
            Color.clear.frame(height: 40)
            AppIconImage()
                .frame(width: 36, height: 36)
                .padding(.bottom, 18)
                .help("Orbit")

            ViewThatFits(in: .vertical) {
                items(labels: true)
                items(labels: false)
            }
            Spacer(minLength: 8)
            status.padding(.bottom, 18)
        }
        .frame(width: 88)
        .frame(maxHeight: .infinity)
    }

    private func items(labels: Bool) -> some View {
        VStack(spacing: labels ? 8 : 6) {
            ForEach(AppSection.sidebar) { s in
                SidebarItem(section: s, selected: isSelected(s), badge: badge(s), showLabel: labels)
            }
        }
    }

    private func isSelected(_ s: AppSection) -> Bool {
        model.section == s || (s == .orbit && (model.section == .commands || model.section == .device))
    }

    private var status: some View {
        let color = model.nodeRunning ? (model.connectedPaired.isEmpty ? Theme.warning : Theme.success) : Theme.danger
        return VStack(spacing: 4) {
            StatusDot(color: color, size: 8)
            Text("\(model.connectedPaired.count)").font(.outfit(12, .semibold)).foregroundStyle(Theme.inkMuted)
        }
        .help(model.nodeRunning ? "\(model.connectedPaired.count) device(s) connected" : (model.nodeError ?? "Offline"))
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

struct SidebarItem: View {
    @Environment(AppModel.self) private var model
    let section: AppSection
    let selected: Bool
    let badge: Int?
    let showLabel: Bool
    @State private var hover = false

    var body: some View {
        Button {
            withAnimation(Theme.spring) { model.section = section }
        } label: {
            VStack(spacing: 4) {
                ZStack {
                    Circle().fill(selected ? Theme.primary : (hover ? Theme.hover : .clear))
                    Image(systemName: section.icon).font(.system(size: 17, weight: .regular))
                        .foregroundStyle(selected ? Theme.primaryInk : Theme.ink)
                }
                .frame(width: 42, height: 42)
                .overlay(alignment: .topTrailing) {
                    if let badge, badge > 0 { CountBadge(count: badge).offset(x: 5, y: -3) }
                }
                if showLabel {
                    Text(section.shortTitle).font(.outfit(11, selected ? .semibold : .medium))
                        .foregroundStyle(selected ? Theme.ink : Theme.inkMuted)
                }
            }
            .frame(width: 80)
            .contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle(scale: 0.93))
        .onHover { h in withAnimation(.easeOut(duration: 0.12)) { hover = h } }
        .help(section.title)
    }
}

// MARK: - Toasts & banners

struct ToastStack: View {
    @Environment(AppModel.self) private var model
    var body: some View {
        VStack(spacing: 8) {
            ForEach(model.toasts) { t in
                HStack(spacing: 12) {
                    Image(systemName: t.icon).font(.system(size: 16)).foregroundStyle(Theme.tint(t.tint)).frame(width: 22)
                    VStack(alignment: .leading, spacing: 1) {
                        Text(t.title).type(.label).foregroundStyle(Theme.ink).lineLimit(1)
                        if let s = t.subtitle, !s.isEmpty {
                            Text(s).type(.caption).foregroundStyle(Theme.inkMuted).lineLimit(1)
                        }
                    }
                    Spacer(minLength: 0)
                }
                .padding(.horizontal, 18).padding(.vertical, 11)
                .frame(minWidth: 260, maxWidth: 440, alignment: .leading)
                .fixedSize(horizontal: true, vertical: false)
                .floatingPanel(radius: 22)
                .transition(.move(edge: .top).combined(with: .opacity))
                .onTapGesture { model.toasts.removeAll { $0.id == t.id } }
            }
        }
        .animation(Theme.spring, value: model.toasts)
    }
}

struct CallBanner: View {
    @Environment(AppModel.self) private var model
    let call: CallInfo
    @State private var ring = false
    var body: some View {
        HStack(spacing: 14) {
            ZStack {
                Circle().fill(Theme.success.opacity(0.25)).scaleEffect(ring ? 1.3 : 1)
                Circle().fill(Theme.success)
                Image(systemName: call.event == "talking" ? "phone.connection" : "phone.fill")
                    .font(.system(size: 16, weight: .regular)).foregroundStyle(.white)
                    .symbolEffect(.wiggle, options: .repeat(.continuous), isActive: call.event == "ringing")
            }
            .frame(width: 44, height: 44)
            VStack(alignment: .leading, spacing: 1) {
                Text("\(call.event == "talking" ? "On a call" : "Incoming call") · \(model.deviceName(call.deviceId))")
                    .type(.caption).foregroundStyle(Theme.inkMuted)
                Text(call.contact ?? call.number).type(.title2).foregroundStyle(Theme.ink)
                if call.contact != nil { Text(call.number).type(.caption).foregroundStyle(Theme.inkMuted) }
            }
            Spacer(minLength: 16)
            CircleButton(icon: "xmark", size: 34, help: "Hide") { model.call = nil }
        }
        .padding(.leading, 14).padding(.trailing, 12).padding(.vertical, 12)
        .frame(width: 460)
        .floatingPanel(radius: Theme.rLG)
        .onAppear { withAnimation(.easeInOut(duration: 0.8).repeatForever()) { ring = true } }
    }
}

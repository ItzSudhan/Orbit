import AppKit
import SwiftUI

struct NotificationsScreen: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        @Bindable var settings = model.settings
        ScreenScaffold(title: "Notifications", subtitle: model.notifications.isEmpty ? "Mirrored from your phone" : "\(model.notifications.count) from your phone",
                       maxWidth: 1100, scrolls: true) {
            Toggle(isOn: $settings.notificationMirroring) { Text("Notification Center").type(.label).foregroundStyle(Theme.ink) }
                .toggleStyle(.orbit).fixedSize()
                .padding(.horizontal, 16).frame(height: 44).background(Capsule().fill(Theme.surfaceRaised))
            Button {
                for n in model.notifications { model.dismissNotification(n) }
            } label: { Label("Dismiss all", systemImage: "xmark") }
                .buttonStyle(.pill)
                .disabled(model.notifications.isEmpty)
        } content: {
            if model.notifications.isEmpty {
                EmptyState(icon: "bell", title: "All caught up",
                           text: "Notifications from your phone appear here and in Notification Center. Reply, run actions or dismiss them right from the Mac.")
                    .frame(height: 420)
            } else {
                ListContainer {
                    ForEach(model.notifications, id: \.key) { n in NotificationRow(n: n) }
                }
                .animation(Theme.spring, value: model.notifications.map(\.key))
            }
        }
    }
}

struct NotificationRow: View {
    @Environment(AppModel.self) private var model
    let n: PhoneNotification
    @State private var replying = false
    @State private var reply = ""
    @State private var hover = false
    @FocusState private var focused: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .top, spacing: 14) {
                AppIcon(n: n).frame(width: 42)
                VStack(alignment: .leading, spacing: 3) {
                    HStack(spacing: 6) {
                        Text(n.appName).type(.caption).foregroundStyle(Theme.primary)
                        Text("· \(model.deviceName(n.deviceId))").type(.caption).foregroundStyle(Theme.inkMuted)
                    }
                    if !n.title.isEmpty { Text(n.title).type(.headline).foregroundStyle(Theme.ink) }
                    if !n.text.isEmpty { Text(n.text).type(.body).foregroundStyle(Theme.ink.opacity(0.8)).lineLimit(6).textSelection(.enabled) }
                }
                Spacer(minLength: 10)
                VStack(alignment: .trailing, spacing: 8) {
                    Text(n.time, format: .relative(presentation: .named)).type(.caption).foregroundStyle(Theme.inkMuted)
                    CircleButton(icon: "xmark", size: 32, kind: .sunken, help: n.dismissable ? "Dismiss on phone" : "Remove") { model.dismissNotification(n) }
                }
            }
            if n.replyable || !n.actions.isEmpty {
                HStack(spacing: 8) {
                    if n.replyable {
                        Button { withAnimation(Theme.spring) { replying.toggle(); focused = replying } } label: {
                            Label("Reply", systemImage: "arrowshape.turn.up.left")
                        }
                        .buttonStyle(.pill(replying ? .primary : .sunken, compact: true))
                    }
                    ForEach(n.actions, id: \.self) { a in
                        Button(a) { model.action(n, a) }.buttonStyle(.pill(.accent, compact: true))
                    }
                }
                .padding(.leading, 56)
            }
            if replying {
                HStack(spacing: 8) {
                    PillField(placeholder: "Reply…", text: $reply, fill: Theme.surfaceSunken, onSubmit: send)
                        .focused($focused)
                    CircleButton(icon: "paperplane", size: 46, kind: .primary, help: "Send") { send() }
                        .disabled(reply.isEmpty)
                }
                .padding(.leading, 56)
                .transition(.move(edge: .top).combined(with: .opacity))
            }
        }
        .padding(.horizontal, 16).padding(.vertical, 14)
        .background(RoundedRectangle(cornerRadius: Theme.rMD, style: .continuous).fill(hover ? Theme.surfaceSunken.opacity(0.5) : .clear).padding(.horizontal, 6))
        .onHover { hover = $0 }
    }

    private func send() {
        model.reply(n, reply)
        reply = ""
        withAnimation(Theme.spring) { replying = false }
    }
}

struct AppIcon: View {
    let n: PhoneNotification
    var size: CGFloat = 42
    var body: some View {
        if let png = n.iconPNG, let img = NSImage(data: png) {
            ZStack {
                Circle().fill(Theme.surfaceSunken)
                Image(nsImage: img).resizable().interpolation(.high).frame(width: size * 0.55, height: size * 0.55)
            }
            .frame(width: size, height: size)
        } else {
            ZStack {
                Circle().fill(Theme.surfaceSunken)
                Text(String(n.appName.prefix(1))).font(.outfit(size * 0.4, .semibold)).foregroundStyle(Theme.primary)
            }
            .frame(width: size, height: size)
        }
    }
}

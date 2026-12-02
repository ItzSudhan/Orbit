import AppKit
import SwiftUI

struct NotificationsScreen: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        @Bindable var settings = model.settings
        Page(title: "Notifications", subtitle: model.notifications.isEmpty ? "Mirrored from your phone" : "\(model.notifications.count) from your phone",
             maxWidth: 960, scrolls: true) {
            Toggle(isOn: $settings.notificationMirroring) { Text("Show in Notification Center").type(.label).foregroundStyle(Theme.ink) }
                .toggleStyle(.orbit).fixedSize()
                .padding(.trailing, 8)
            Button {
                for n in model.notifications { model.dismissNotification(n) }
            } label: { Label("Dismiss all", systemImage: "xmark") }
                .buttonStyle(.pill(.secondary))
                .disabled(model.notifications.isEmpty)
        } content: {
            if model.notifications.isEmpty {
                EmptyState(icon: "bell", title: "All caught up",
                           text: "Notifications from your phone appear here and in Notification Center. Reply, run actions or dismiss them right from the Mac.")
                    .frame(height: 420)
            } else {
                RowStack(inset: 58) {
                    ForEach(model.notifications, id: \.key) { n in NotificationRow(n: n) }
                }
                .padding(.horizontal, -12)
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
                AppIcon(n: n, size: 32).padding(.top, 2)
                VStack(alignment: .leading, spacing: 3) {
                    HStack(spacing: 6) {
                        Text(n.appName).type(.label).foregroundStyle(Theme.primary)
                        Group {
                            Text("· \(model.deviceName(n.deviceId)) ·")
                            Text(n.time, format: .relative(presentation: .named))
                        }
                        .type(.caption).foregroundStyle(Theme.inkMuted)
                    }
                    if !n.title.isEmpty { Text(n.title).type(.headline).foregroundStyle(Theme.ink) }
                    if !n.text.isEmpty { Text(n.text).type(.body).foregroundStyle(Theme.ink.opacity(0.8)).lineLimit(6).textSelection(.enabled) }
                    if n.replyable || !n.actions.isEmpty {
                        HStack(spacing: 4) {
                            if n.replyable {
                                Button { withAnimation(Theme.spring) { replying.toggle(); focused = replying } } label: {
                                    Label("Reply", systemImage: "arrowshape.turn.up.left")
                                }
                                .buttonStyle(.pill(.plain, compact: true))
                            }
                            ForEach(n.actions, id: \.self) { a in
                                Button(a) { model.action(n, a) }.buttonStyle(.pill(.plain, compact: true))
                            }
                        }
                        .padding(.leading, -10).padding(.top, 4)
                    }
                    if replying {
                        HStack(spacing: 8) {
                            PillField(placeholder: "Reply…", text: $reply, onSubmit: send)
                                .focused($focused)
                            CircleButton(icon: "arrow.up", size: 36, kind: .primary, help: "Send") { send() }
                                .disabled(reply.isEmpty)
                        }
                        .padding(.top, 4)
                        .transition(.move(edge: .top).combined(with: .opacity))
                    }
                }
                Spacer(minLength: 10)
                CircleButton(icon: "xmark", size: 30, help: n.dismissable ? "Dismiss on phone" : "Remove") { model.dismissNotification(n) }
                    .opacity(hover ? 1 : 0.5)
            }
        }
        .padding(.horizontal, 12).padding(.vertical, 16)
        .contentShape(Rectangle())
        .onHover { hover = $0 }
    }

    private func send() {
        model.reply(n, reply)
        reply = ""
        withAnimation(Theme.spring) { replying = false }
    }
}

/// The app's icon, or its initial in a soft primary circle.
struct AppIcon: View {
    let n: PhoneNotification
    var size: CGFloat = 32
    var body: some View {
        if let png = n.iconPNG, let img = NSImage(data: png) {
            Image(nsImage: img).resizable().interpolation(.high).aspectRatio(contentMode: .fill)
                .frame(width: size, height: size)
                .clipShape(Circle())
        } else {
            ZStack {
                Circle().fill(Theme.primary.opacity(0.14))
                Text(String(n.appName.prefix(1))).font(.outfit(size * 0.42, .semibold)).foregroundStyle(Theme.primary)
            }
            .frame(width: size, height: size)
        }
    }
}

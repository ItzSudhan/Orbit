import AppKit
import SwiftUI

struct NotificationsScreen: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        @Bindable var settings = model.settings
        VStack(alignment: .leading, spacing: 18) {
            HStack(alignment: .bottom) {
                SectionHeader(title: "Notifications", subtitle: model.notifications.isEmpty ? "Mirrored from your phone" : "\(model.notifications.count) from your phone")
                Spacer()
                Toggle(isOn: $settings.notificationMirroring) { Text("Show in Notification Center").font(.system(size: 12, weight: .medium)) }
                    .toggleStyle(.switch).controlSize(.small).tint(Theme.cyan)
                Button {
                    for n in model.notifications { model.dismissNotification(n) }
                } label: { Label("Dismiss all", systemImage: "xmark.circle") }
                    .buttonStyle(OrbitButtonStyle())
                    .disabled(model.notifications.isEmpty)
            }
            if model.notifications.isEmpty {
                EmptyState(icon: "bell.badge", title: "All caught up",
                           text: "Notifications from your phone appear here and in Notification Center. Reply, run actions or dismiss them right from the Mac.")
            } else {
                ScrollView(showsIndicators: false) {
                    LazyVStack(spacing: 10) {
                        ForEach(model.notifications, id: \.key) { n in
                            NotificationCard(n: n)
                                .transition(.asymmetric(insertion: .move(edge: .top).combined(with: .opacity),
                                                        removal: .move(edge: .trailing).combined(with: .opacity)))
                        }
                    }
                    .animation(.spring(response: 0.45, dampingFraction: 0.8), value: model.notifications.map(\.key))
                    .padding(.bottom, 20)
                }
            }
        }
        .padding(.horizontal, 30).padding(.top, 10)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }
}

struct NotificationCard: View {
    @Environment(AppModel.self) private var model
    let n: PhoneNotification
    @State private var replying = false
    @State private var reply = ""
    @State private var hover = false
    @FocusState private var focused: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .top, spacing: 12) {
                icon
                VStack(alignment: .leading, spacing: 3) {
                    HStack {
                        Text(n.appName.uppercased()).font(.system(size: 10, weight: .bold)).tracking(1).foregroundStyle(Theme.cyan.opacity(0.85))
                        Text("· \(model.deviceName(n.deviceId))").font(.system(size: 10, weight: .medium)).foregroundStyle(Color.fg.opacity(0.4))
                        Spacer()
                        Text(n.time, format: .relative(presentation: .named)).font(.system(size: 10)).foregroundStyle(Color.fg.opacity(0.4))
                    }
                    if !n.title.isEmpty { Text(n.title).font(.system(size: 14, weight: .semibold)).foregroundStyle(Color.fg) }
                    if !n.text.isEmpty { Text(n.text).font(.system(size: 13)).foregroundStyle(Color.fg.opacity(0.75)).lineLimit(6).textSelection(.enabled) }
                }
            }
            if replying {
                HStack(spacing: 8) {
                    TextField("Reply…", text: $reply)
                        .textFieldStyle(.plain)
                        .font(.system(size: 13))
                        .padding(.horizontal, 12).padding(.vertical, 8)
                        .background(Capsule().fill(Color.fg.opacity(0.08)))
                        .overlay(Capsule().strokeBorder(Theme.cyan.opacity(0.4)))
                        .focused($focused)
                        .onSubmit(send)
                    Button(action: send) { Image(systemName: "paperplane.fill") }
                        .buttonStyle(OrbitButtonStyle(tint: Theme.cyan, prominent: true))
                        .disabled(reply.isEmpty)
                }
                .transition(.move(edge: .top).combined(with: .opacity))
            }
            if n.replyable || !n.actions.isEmpty || n.dismissable {
                HStack(spacing: 6) {
                    if n.replyable {
                        Button { withAnimation(.spring(response: 0.3)) { replying.toggle(); focused = replying } } label: {
                            Label("Reply", systemImage: "arrowshape.turn.up.left.fill")
                        }.buttonStyle(OrbitButtonStyle(tint: Theme.cyan))
                    }
                    ForEach(n.actions, id: \.self) { a in
                        Button(a) { model.action(n, a) }.buttonStyle(OrbitButtonStyle(tint: Theme.violet))
                    }
                    Spacer()
                    Button { model.dismissNotification(n) } label: { Image(systemName: "xmark") }
                        .buttonStyle(OrbitButtonStyle(tint: Theme.red))
                        .help(n.dismissable ? "Dismiss on phone" : "Remove")
                }
                .opacity(hover || replying ? 1 : 0.75)
            }
        }
        .padding(16)
        .background(RoundedRectangle(cornerRadius: 20, style: .continuous).fill(Color.fg.opacity(hover ? 0.08 : 0.05)))
        .overlay(RoundedRectangle(cornerRadius: 20, style: .continuous).strokeBorder(Color.fg.opacity(0.08)))
        .onHover { h in withAnimation(.easeOut(duration: 0.15)) { hover = h } }
    }

    @ViewBuilder private var icon: some View {
        if let png = n.iconPNG, let img = NSImage(data: png) {
            Image(nsImage: img).resizable().interpolation(.high).frame(width: 36, height: 36).clipShape(RoundedRectangle(cornerRadius: 9, style: .continuous))
        } else {
            ZStack {
                RoundedRectangle(cornerRadius: 9, style: .continuous).fill(LinearGradient(colors: [Theme.violet.opacity(0.6), Theme.cyan.opacity(0.4)], startPoint: .topLeading, endPoint: .bottomTrailing))
                Text(String(n.appName.prefix(1))).font(.system(size: 16, weight: .bold))
            }
            .frame(width: 36, height: 36)
        }
    }

    private func send() {
        model.reply(n, reply)
        reply = ""
        withAnimation { replying = false }
    }
}

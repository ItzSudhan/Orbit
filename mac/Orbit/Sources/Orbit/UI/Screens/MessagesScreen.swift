import AppKit
import SwiftUI

struct MessagesScreen: View {
    @Environment(AppModel.self) private var model
    @State private var search = ""
    @State private var composing = false
    @State private var newAddress = ""

    var body: some View {
        let m = model.messages
        Page(title: "Messages", subtitle: model.primaryDevice.map { "SMS through \($0.name)" } ?? "Pair your phone to text from the Mac") {
            if let d = model.primaryDevice {
                CircleButton(icon: "arrow.clockwise", size: 38, help: "Refresh") { m.load(d.id, force: true) }
                Button { composing = true; m.selected = nil } label: { Label("New message", systemImage: "square.and.pencil") }
                    .buttonStyle(.pill(.primary))
            }
        } content: {
            if let d = model.primaryDevice, d.connected {
                HStack(spacing: 0) {
                    conversationList(d.id).frame(width: 320)
                    Hairline(vertical: true).padding(.horizontal, 24)
                    thread(d.id)
                }
                .onAppear { m.load(d.id) }
            } else {
                EmptyState(icon: "message", title: "Phone not connected", text: "Messages are sent and received by your Android phone. Connect it to read and reply from here.")
            }
        }
    }

    private func conversationList(_ dev: String) -> some View {
        let m = model.messages
        let list = m.conversations.filter { search.isEmpty || m.displayName($0).localizedCaseInsensitiveContains(search) || $0.snippet.localizedCaseInsensitiveContains(search) }
        return VStack(spacing: 12) {
            SearchField(text: $search, placeholder: "Search conversations")
            if m.loadingList && m.conversations.isEmpty {
                ProgressView().controlSize(.small).frame(maxHeight: .infinity)
            } else if list.isEmpty {
                Text("No conversations").type(.caption).foregroundStyle(Theme.inkMuted).frame(maxHeight: .infinity)
            } else {
                ScrollView(showsIndicators: false) {
                    LazyVStack(spacing: 2) {
                        ForEach(list) { c in
                            let sel = m.selected == c.threadId && !composing
                            Button { composing = false; m.open(dev, threadId: c.threadId) } label: {
                                ConversationRow(name: m.displayName(c), photo: m.contact(for: c.address)?.photo, snippet: c.snippet,
                                                time: c.time, unread: c.unread, selected: sel)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
                .padding(.horizontal, -8)
            }
        }
    }

    @ViewBuilder private func thread(_ dev: String) -> some View {
        let m = model.messages
        if composing {
            VStack(alignment: .leading, spacing: 14) {
                Text("New message").type(.title2)
                PillField(placeholder: "Phone number or contact", text: $newAddress, icon: "person")
                let matches = newAddress.isEmpty ? [] : m.contacts.filter { $0.name.localizedCaseInsensitiveContains(newAddress) }.prefix(6)
                if !matches.isEmpty {
                    RowStack(inset: 60) {
                        ForEach(Array(matches.enumerated()), id: \.offset) { _, c in
                            Button { newAddress = c.numbers.first ?? "" } label: {
                                ListRow(title: c.name, subtitle: c.numbers.first) { Avatar(name: c.name, photo: c.photo, size: 34) }
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.horizontal, -12)
                }
                Spacer()
                Composer { text in
                    m.send(dev, to: newAddress, text: text, threadId: nil)
                    composing = false
                }
                .disabled(newAddress.isEmpty)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        } else if let tid = m.selected, let c = m.conversations.first(where: { $0.threadId == tid }) {
            VStack(spacing: 0) {
                HStack(spacing: 12) {
                    Avatar(name: m.displayName(c), photo: m.contact(for: c.address)?.photo, size: 40)
                    VStack(alignment: .leading, spacing: 1) {
                        Text(m.displayName(c)).type(.headline)
                        Text("\(c.address) · SMS").type(.caption).foregroundStyle(Theme.inkMuted)
                    }
                    Spacer()
                }
                .padding(.bottom, 14)
                Hairline()
                ScrollViewReader { proxy in
                    ScrollView(showsIndicators: false) {
                        LazyVStack(spacing: 6) {
                            ForEach(m.threads[tid] ?? []) { msg in Bubble(msg: msg).id(msg.id) }
                        }
                        .padding(.vertical, 18)
                    }
                    .onChange(of: m.threads[tid]?.count) { if let last = m.threads[tid]?.last { withAnimation { proxy.scrollTo(last.id, anchor: .bottom) } } }
                    .onAppear { if let last = m.threads[tid]?.last { proxy.scrollTo(last.id, anchor: .bottom) } }
                }
                Composer { text in m.send(dev, to: c.address, text: text, threadId: tid) }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        } else {
            EmptyState(icon: "bubble.left.and.bubble.right", title: "Pick a conversation", text: "Or start a new message. Replies go out as SMS from your phone.")
        }
    }
}

struct ConversationRow: View {
    let name: String
    let photo: NSImage?
    let snippet: String
    let time: Date
    let unread: Int
    let selected: Bool
    @State private var hover = false

    var body: some View {
        HStack(spacing: 12) {
            Avatar(name: name, photo: photo, size: 40)
            VStack(alignment: .leading, spacing: 2) {
                HStack {
                    Text(name).font(.outfit(15, unread > 0 ? .semibold : .medium))
                        .foregroundStyle(selected ? .white : Theme.ink).lineLimit(1)
                    Spacer()
                    Text(time, format: .relative(presentation: .named)).type(.small)
                        .foregroundStyle(selected ? .white.opacity(0.75) : Theme.inkMuted)
                }
                HStack {
                    Text(snippet).type(.caption).foregroundStyle(selected ? .white.opacity(0.8) : Theme.inkMuted).lineLimit(1)
                    Spacer()
                    if unread > 0 { CountBadge(count: unread) }
                }
            }
        }
        .padding(.horizontal, 10).padding(.vertical, 9)
        .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(selected ? Theme.primary : (hover ? Theme.hover : .clear)))
        .contentShape(Rectangle())
        .onHover { hover = $0 }
    }
}

struct Bubble: View {
    let msg: SMS
    var body: some View {
        HStack {
            if msg.outgoing { Spacer(minLength: 80) }
            VStack(alignment: msg.outgoing ? .trailing : .leading, spacing: 3) {
                Text(msg.body)
                    .type(.body)
                    .foregroundStyle(msg.outgoing ? .white : Theme.ink)
                    .padding(.horizontal, 16).padding(.vertical, 10)
                    .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(msg.outgoing ? Theme.primary : Theme.field))
                    .textSelection(.enabled)
                HStack(spacing: 4) {
                    if msg.failed { Image(systemName: "exclamationmark.circle").foregroundStyle(Theme.danger) }
                    Text(msg.pending ? "Sending…" : msg.time.formatted(date: .omitted, time: .shortened))
                }
                .type(.small).foregroundStyle(Theme.inkMuted)
            }
            if !msg.outgoing { Spacer(minLength: 80) }
        }
    }
}

struct Composer: View {
    let send: (String) -> Void
    @State private var text = ""
    @Environment(\.isEnabled) private var enabled
    var body: some View {
        HStack(spacing: 10) {
            TextField("", text: $text, prompt: Text("Text message").foregroundStyle(Theme.inkFaint), axis: .vertical)
                .textFieldStyle(.plain).font(.orbit(.body)).lineLimit(1...5)
                .padding(.horizontal, 18).padding(.vertical, 13)
                .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(Theme.field))
                .onSubmit(go)
            CircleButton(icon: "arrow.up", size: 40, kind: .primary, help: "Send", action: go)
                .disabled(text.trimmingCharacters(in: .whitespaces).isEmpty || !enabled)
        }
    }
    private func go() {
        guard !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
        send(text)
        text = ""
    }
}

struct Avatar: View {
    let name: String
    var photo: NSImage?
    var size: CGFloat = 40
    var body: some View {
        Group {
            if let photo {
                Image(nsImage: photo).resizable().aspectRatio(contentMode: .fill)
            } else {
                let initials = name.split(separator: " ").prefix(2).compactMap { $0.first.map(String.init) }.joined()
                let palette: [Color] = [Color.dyn(0xD3DDF7, 0x2E3A63), Color.dyn(0xF4F3A6, 0x4A4930), Color.dyn(0xD9E4FB, 0x2C3550), Color.dyn(0xFBE1DE, 0x4A2C2A), Color.dyn(0xD7F2E5, 0x223F33)]
                let idx = abs(name.unicodeScalars.reduce(0) { ($0 &* 31 &+ Int($1.value)) % 9973 }) % palette.count
                ZStack {
                    palette[idx]
                    Text(initials.isEmpty || initials.first?.isNumber == true ? "#" : initials.uppercased())
                        .font(.outfit(size * 0.36, .semibold)).foregroundStyle(Theme.ink)
                }
            }
        }
        .frame(width: size, height: size)
        .clipShape(Circle())
    }
}

import AppKit
import SwiftUI

struct MessagesScreen: View {
    @Environment(AppModel.self) private var model
    @State private var search = ""
    @State private var composing = false
    @State private var newAddress = ""

    var body: some View {
        let m = model.messages
        VStack(alignment: .leading, spacing: 16) {
            HStack(alignment: .bottom) {
                SectionHeader(title: "Messages", subtitle: model.primaryDevice.map { "SMS through \($0.name)" } ?? "Pair your phone to text from the Mac")
                Spacer()
                if let d = model.primaryDevice {
                    Button { m.load(d.id, force: true) } label: { Label("Refresh", systemImage: "arrow.clockwise") }
                        .buttonStyle(OrbitButtonStyle())
                    Button { composing = true; m.selected = nil } label: { Label("New message", systemImage: "square.and.pencil") }
                        .buttonStyle(OrbitButtonStyle(prominent: true))
                }
            }
            if let d = model.primaryDevice, d.connected {
                HStack(spacing: 16) {
                    conversationList(d.id).frame(width: 320)
                    thread(d.id)
                }
                .frame(maxHeight: .infinity)
                .onAppear { m.load(d.id) }
            } else {
                EmptyState(icon: "message", title: "Phone not connected", text: "Messages are sent and received by your Android phone. Connect it to read and reply from here.")
            }
        }
        .padding(.horizontal, 30).padding(.top, 10).padding(.bottom, 22)
    }

    private func conversationList(_ dev: String) -> some View {
        let m = model.messages
        let list = m.conversations.filter { search.isEmpty || m.displayName($0).localizedCaseInsensitiveContains(search) || $0.snippet.localizedCaseInsensitiveContains(search) }
        return VStack(spacing: 10) {
            HStack(spacing: 8) {
                Image(systemName: "magnifyingglass").foregroundStyle(Color.fg.opacity(0.4))
                TextField("Search", text: $search).textFieldStyle(.plain)
            }
            .padding(.horizontal, 14).padding(.vertical, 9)
            .background(Capsule().fill(Color.inset))
            .padding([.horizontal, .top], 14)
            if m.loadingList && m.conversations.isEmpty {
                ProgressView().frame(maxHeight: .infinity)
            } else if list.isEmpty {
                Text("No conversations").font(.system(size: 12)).foregroundStyle(Color.fg.opacity(0.45)).frame(maxHeight: .infinity)
            } else {
                ScrollView(showsIndicators: false) {
                    LazyVStack(spacing: 4) {
                        ForEach(list) { c in
                            let sel = m.selected == c.threadId && !composing
                            Button { composing = false; m.open(dev, threadId: c.threadId) } label: {
                                HStack(spacing: 12) {
                                    Avatar(name: m.displayName(c), photo: m.contact(for: c.address)?.photo, size: 42)
                                    VStack(alignment: .leading, spacing: 2) {
                                        HStack {
                                            Text(m.displayName(c)).font(.system(size: 13, weight: c.unread > 0 ? .bold : .semibold)).foregroundStyle(Color.fg).lineLimit(1)
                                            Spacer()
                                            Text(c.time, format: .relative(presentation: .named)).font(.system(size: 10)).foregroundStyle(Color.fg.opacity(0.4))
                                        }
                                        HStack {
                                            Text(c.snippet).font(.system(size: 12)).foregroundStyle(Color.fg.opacity(0.55)).lineLimit(1)
                                            Spacer()
                                            if c.unread > 0 { Circle().fill(Theme.periwinkle).frame(width: 8, height: 8) }
                                        }
                                    }
                                }
                                .padding(10)
                                .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(sel ? Theme.periwinkle.opacity(0.13) : .clear))
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.horizontal, 8).padding(.bottom, 10)
                }
            }
        }
        .glass(26)
    }

    @ViewBuilder private func thread(_ dev: String) -> some View {
        let m = model.messages
        if composing {
            VStack(alignment: .leading, spacing: 14) {
                Text("New message").font(.system(size: 18, weight: .bold)).foregroundStyle(Color.fg)
                HStack {
                    Text("To:").foregroundStyle(Color.fg.opacity(0.5))
                    TextField("Phone number or contact", text: $newAddress).textFieldStyle(.plain)
                }
                .padding(12).background(RoundedRectangle(cornerRadius: 14).fill(Color.inset))
                let matches = newAddress.isEmpty ? [] : m.contacts.filter { $0.name.localizedCaseInsensitiveContains(newAddress) }.prefix(6)
                ForEach(Array(matches.enumerated()), id: \.offset) { _, c in
                    Button { newAddress = c.numbers.first ?? "" } label: {
                        HStack { Avatar(name: c.name, photo: c.photo, size: 28); Text(c.name).foregroundStyle(Color.fg); Spacer(); Text(c.numbers.first ?? "").foregroundStyle(Color.fg.opacity(0.5)) }
                    }.buttonStyle(.plain)
                }
                Spacer()
                Composer { text in
                    m.send(dev, to: newAddress, text: text, threadId: nil)
                    composing = false
                }
                .disabled(newAddress.isEmpty)
            }
            .padding(20)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .glass(26)
        } else if let tid = m.selected, let c = m.conversations.first(where: { $0.threadId == tid }) {
            VStack(spacing: 0) {
                HStack(spacing: 12) {
                    Avatar(name: m.displayName(c), photo: m.contact(for: c.address)?.photo, size: 40)
                    VStack(alignment: .leading, spacing: 1) {
                        Text(m.displayName(c)).font(.system(size: 15, weight: .bold)).foregroundStyle(Color.fg)
                        Text(c.address).font(.system(size: 11)).foregroundStyle(Color.fg.opacity(0.5))
                    }
                    Spacer()
                }
                .padding(16)
                Divider().opacity(0.5)
                ScrollViewReader { proxy in
                    ScrollView(showsIndicators: false) {
                        LazyVStack(spacing: 6) {
                            ForEach(m.threads[tid] ?? []) { msg in Bubble(msg: msg).id(msg.id) }
                        }
                        .padding(16)
                    }
                    .onChange(of: m.threads[tid]?.count) { if let last = m.threads[tid]?.last { withAnimation { proxy.scrollTo(last.id, anchor: .bottom) } } }
                    .onAppear { if let last = m.threads[tid]?.last { proxy.scrollTo(last.id, anchor: .bottom) } }
                }
                Composer { text in m.send(dev, to: c.address, text: text, threadId: tid) }.padding(14)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .glass(26)
        } else {
            EmptyState(icon: "bubble.left.and.bubble.right", title: "Pick a conversation", text: "Or start a new message. Replies go out as SMS from your phone.")
                .glass(26)
        }
    }
}

struct Bubble: View {
    let msg: SMS
    var body: some View {
        HStack {
            if msg.outgoing { Spacer(minLength: 60) }
            VStack(alignment: msg.outgoing ? .trailing : .leading, spacing: 3) {
                Text(msg.body)
                    .font(.system(size: 13))
                    .foregroundStyle(msg.outgoing ? .white : Color.fg)
                    .padding(.horizontal, 14).padding(.vertical, 9)
                    .background(RoundedRectangle(cornerRadius: 18, style: .continuous)
                        .fill(msg.outgoing ? AnyShapeStyle(LinearGradient(colors: [Theme.periwinkle, Theme.violet], startPoint: .topLeading, endPoint: .bottomTrailing)) : AnyShapeStyle(Color.inset)))
                    .textSelection(.enabled)
                HStack(spacing: 4) {
                    if msg.failed { Image(systemName: "exclamationmark.circle.fill").foregroundStyle(Theme.red) }
                    Text(msg.pending ? "Sending…" : msg.time.formatted(date: .omitted, time: .shortened))
                }
                .font(.system(size: 9)).foregroundStyle(Color.fg.opacity(0.4))
            }
            if !msg.outgoing { Spacer(minLength: 60) }
        }
    }
}

struct Composer: View {
    let send: (String) -> Void
    @State private var text = ""
    @Environment(\.isEnabled) private var enabled
    var body: some View {
        HStack(spacing: 10) {
            TextField("Text message", text: $text, axis: .vertical)
                .textFieldStyle(.plain).lineLimit(1...5)
                .padding(.horizontal, 16).padding(.vertical, 10)
                .background(RoundedRectangle(cornerRadius: 20, style: .continuous).fill(Color.inset))
                .onSubmit(go)
            Button(action: go) {
                Image(systemName: "arrow.up").font(.system(size: 14, weight: .bold)).foregroundStyle(.white)
                    .frame(width: 34, height: 34).background(Circle().fill(Theme.periwinkle))
            }
            .buttonStyle(PressableStyle())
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
                let hue = Double(name.unicodeScalars.reduce(0) { ($0 &* 31 &+ Int($1.value)) % 9973 } % 360) / 360
                ZStack {
                    LinearGradient(colors: [Color(hue: hue, saturation: 0.45, brightness: 0.95), Color(hue: hue + 0.08, saturation: 0.6, brightness: 0.8)], startPoint: .topLeading, endPoint: .bottomTrailing)
                    Text(initials.isEmpty || initials.first?.isNumber == true ? "#" : initials.uppercased())
                        .font(.system(size: size * 0.38, weight: .semibold)).foregroundStyle(.white)
                }
            }
        }
        .frame(width: size, height: size)
        .clipShape(Circle())
    }
}

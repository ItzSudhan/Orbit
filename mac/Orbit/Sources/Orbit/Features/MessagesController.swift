import AppKit
import Observation

struct Conversation: Identifiable, Equatable {
    var threadId: String
    var address: String
    var contact: String?
    var snippet: String
    var time: Date
    var unread: Int
    var id: String { threadId }
}

struct SMS: Identifiable, Equatable {
    var id: String
    var address: String
    var body: String
    var time: Date
    var outgoing: Bool
    var pending = false
    var failed = false
}

struct Contact: Equatable {
    var name: String
    var numbers: [String]
    var photo: NSImage?
}

/// SMS via the phone: conversations, threads, sending, live `sms.received`, contacts.
@MainActor @Observable
final class MessagesController {
    @ObservationIgnored weak var model: AppModel?
    var conversations: [Conversation] = []
    var threads: [String: [SMS]] = [:]
    var selected: String?
    var loadingList = false
    var contacts: [Contact] = []
    @ObservationIgnored private var byNumber: [String: Int] = [:]
    @ObservationIgnored private var requestedFor: String?

    static func normalize(_ n: String) -> String {
        let digits = n.filter(\.isNumber)
        return String(digits.suffix(9))
    }

    func contact(for address: String) -> Contact? {
        let k = Self.normalize(address)
        guard !k.isEmpty, let i = byNumber[k] else { return nil }
        return contacts[i]
    }

    func displayName(_ c: Conversation) -> String { c.contact ?? contact(for: c.address)?.name ?? c.address }

    /// Ask for conversations + contacts (once per connection unless forced).
    func load(_ deviceId: String, force: Bool = false) {
        guard force || requestedFor != deviceId else { return }
        requestedFor = deviceId
        loadingList = true
        model?.send(deviceId, "sms.conversations.request", [:])
        model?.send(deviceId, "contacts.request", [:])
    }

    func reset() { requestedFor = nil }

    func open(_ deviceId: String, threadId: String) {
        selected = threadId
        model?.send(deviceId, "sms.messages.request", ["threadId": threadId, "limit": 200])
        if let i = conversations.firstIndex(where: { $0.threadId == threadId }) { conversations[i].unread = 0 }
    }

    func send(_ deviceId: String, to address: String, text: String, threadId: String?) {
        let t = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !t.isEmpty, !address.isEmpty else { return }
        model?.send(deviceId, "sms.send", ["address": address, "text": t])
        let tid = threadId ?? conversations.first(where: { Self.normalize($0.address) == Self.normalize(address) })?.threadId ?? "new:\(address)"
        threads[tid, default: []].append(SMS(id: UUID().uuidString, address: address, body: t, time: .now, outgoing: true, pending: true))
        upsertConversation(threadId: tid, address: address, contact: nil, snippet: t, time: .now, unreadDelta: 0)
        Log.info("sms.send → \(address) (\(t.count) chars)")
    }

    // MARK: Incoming

    func handle(_ deviceId: String, _ type: String, _ b: [String: Any]) {
        switch type {
        case "sms.conversations":
            loadingList = false
            conversations = ((b["conversations"] as? [[String: Any]]) ?? []).map {
                Conversation(threadId: $0.str("threadId") ?? UUID().uuidString, address: $0.str("address") ?? "",
                             contact: $0.str("contact"), snippet: $0.str("snippet") ?? "",
                             time: Date(timeIntervalSince1970: ($0.num("time") ?? 0) / 1000),
                             unread: Int($0.num("unread") ?? (($0.bool("read") ?? true) ? 0 : 1)))
            }.sorted { $0.time > $1.time }
            if selected == nil, let first = conversations.first { open(deviceId, threadId: first.threadId) }
        case "sms.messages":
            guard let tid = b.str("threadId") else { return }
            let msgs = ((b["messages"] as? [[String: Any]]) ?? []).map(Self.parse).sorted { $0.time < $1.time }
            // Keep optimistic pending messages that the phone hasn't returned yet.
            let pending = (threads[tid] ?? []).filter { p in p.pending && !msgs.contains { $0.outgoing && $0.body == p.body } }
            threads[tid] = msgs + pending
        case "sms.received":
            guard let m = b["message"] as? [String: Any] else { return }
            let tid = b.str("threadId") ?? m.str("address") ?? "?"
            let msg = Self.parse(m)
            if threads[tid] != nil { threads[tid]?.append(msg) }
            let name = m.str("contact") ?? contact(for: msg.address)?.name ?? msg.address
            upsertConversation(threadId: tid, address: msg.address, contact: m.str("contact"), snippet: msg.body, time: msg.time,
                               unreadDelta: selected == tid && model?.section == .messages ? 0 : 1)
            model?.notifier.postSMS(deviceId: deviceId, threadId: tid, address: msg.address, name: name, body: msg.body)
            model?.toast("message.fill", name, msg.body)
        case "sms.sent":
            let ok = b.bool("ok") ?? false
            let addr = b.str("address") ?? ""
            for (tid, list) in threads {
                if let i = list.lastIndex(where: { $0.pending && Self.normalize($0.address) == Self.normalize(addr) }) {
                    threads[tid]?[i].pending = false
                    threads[tid]?[i].failed = !ok
                }
            }
            if !ok { model?.toast("exclamationmark.bubble.fill", "Message not sent", b.str("error") ?? addr, .danger) }
        case "contacts":
            contacts = ((b["contacts"] as? [[String: Any]]) ?? []).map {
                Contact(name: $0.str("name") ?? "?", numbers: ($0["numbers"] as? [String]) ?? [],
                        photo: $0.str("photo").flatMap { Data(base64Encoded: $0) }.flatMap { NSImage(data: $0) })
            }
            byNumber = [:]
            for (i, c) in contacts.enumerated() { for n in c.numbers { byNumber[Self.normalize(n)] = i } }
            Log.info("contacts: \(contacts.count)")
        default: break
        }
    }

    private static func parse(_ m: [String: Any]) -> SMS {
        SMS(id: m.str("id") ?? UUID().uuidString, address: m.str("address") ?? "", body: m.str("body") ?? "",
            time: Date(timeIntervalSince1970: (m.num("time") ?? 0) / 1000), outgoing: m.bool("outgoing") ?? false)
    }

    private func upsertConversation(threadId: String, address: String, contact: String?, snippet: String, time: Date, unreadDelta: Int) {
        if let i = conversations.firstIndex(where: { $0.threadId == threadId }) {
            conversations[i].snippet = snippet
            conversations[i].time = time
            conversations[i].unread += unreadDelta
            if let contact { conversations[i].contact = contact }
        } else {
            conversations.append(Conversation(threadId: threadId, address: address, contact: contact, snippet: snippet, time: time, unread: unreadDelta))
        }
        conversations.sort { $0.time > $1.time }
    }

    var unreadTotal: Int { conversations.reduce(0) { $0 + $1.unread } }
}

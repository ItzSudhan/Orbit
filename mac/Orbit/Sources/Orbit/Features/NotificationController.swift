import AppKit
@preconcurrency import UserNotifications

/// Mirrors phone notifications into Notification Center with reply / dismiss / custom actions,
/// and posts Orbit's own alerts (pings, files, calls).
@MainActor
final class NotificationController: NSObject {
    private unowned let model: AppModel
    private let center = UNUserNotificationCenter.current()
    private var categories: [String: UNNotificationCategory] = [:]
    private(set) var authorized = false
    private var tempDir: URL = FileManager.default.temporaryDirectory.appendingPathComponent("orbit-icons", isDirectory: true)

    static let replyAction = "orbit.reply"
    static let dismissAction = "orbit.dismiss"

    init(model: AppModel) { self.model = model }

    static func ident(_ deviceId: String, _ id: String) -> String { "n:\(deviceId):\(id)" }

    func setup() {
        center.delegate = self
        try? FileManager.default.createDirectory(at: tempDir, withIntermediateDirectories: true)
        registerCategory(id: "orbit.plain", actions: [], options: [])
        refreshAuthorization()
    }

    func refreshAuthorization() {
        center.getNotificationSettings { s in
            let ok = s.authorizationStatus == .authorized || s.authorizationStatus == .provisional
            Task { @MainActor in self.authorized = ok }
        }
    }

    func requestAuthorization() async -> Bool {
        let ok = (try? await center.requestAuthorization(options: [.alert, .sound, .badge])) ?? false
        authorized = ok
        Log.info("notification authorization: \(ok)")
        return ok
    }

    private func registerCategory(id: String, actions: [UNNotificationAction], options: UNNotificationCategoryOptions) {
        guard categories[id] == nil else { return }
        categories[id] = UNNotificationCategory(identifier: id, actions: actions, intentIdentifiers: [], options: options)
        center.setNotificationCategories(Set(categories.values))
    }

    /// Category for a phone notification: reply text input, the phone's actions, custom dismiss.
    private func category(for n: PhoneNotification) -> String {
        let key = "orbit.n.\(n.replyable ? "r" : "")\(n.dismissable ? "d" : "").\(n.actions.joined(separator: "|"))"
        var actions: [UNNotificationAction] = []
        if n.replyable {
            actions.append(UNTextInputNotificationAction(identifier: Self.replyAction, title: "Reply", options: [],
                                                         textInputButtonTitle: "Send", textInputPlaceholder: "Message"))
        }
        for (i, a) in n.actions.prefix(4).enumerated() {
            actions.append(UNNotificationAction(identifier: "orbit.action.\(i)", title: a, options: []))
        }
        if n.dismissable {
            actions.append(UNNotificationAction(identifier: Self.dismissAction, title: "Dismiss on phone", options: [.destructive]))
        }
        registerCategory(id: key, actions: actions, options: n.dismissable ? [.customDismissAction] : [])
        return key
    }

    func post(_ n: PhoneNotification) {
        let c = UNMutableNotificationContent()
        c.title = n.title.isEmpty ? n.appName : n.title
        c.subtitle = n.title.isEmpty ? "" : n.appName
        c.body = n.text
        c.categoryIdentifier = category(for: n)
        c.threadIdentifier = n.appId
        c.userInfo = ["deviceId": n.deviceId, "notifId": n.id, "actions": n.actions]
        if let png = n.iconPNG {
            let url = tempDir.appendingPathComponent("\(abs(n.key.hashValue)).png")
            if (try? png.write(to: url)) != nil,
               let att = try? UNNotificationAttachment(identifier: "icon", url: url, options: nil) {
                c.attachments = [att]
            }
        }
        let req = UNNotificationRequest(identifier: Self.ident(n.deviceId, n.id), content: c, trigger: nil)
        center.add(req) { err in if let err { Log.warn("post notification failed: \(err.localizedDescription)") } }
    }

    func postSMS(deviceId: String, threadId: String, address: String, name: String, body: String) {
        registerCategory(id: "orbit.sms", actions: [
            UNTextInputNotificationAction(identifier: Self.replyAction, title: "Reply", options: [], textInputButtonTitle: "Send", textInputPlaceholder: "Message"),
        ], options: [])
        let c = UNMutableNotificationContent()
        c.title = name
        c.body = body
        c.sound = .default
        c.categoryIdentifier = "orbit.sms"
        c.threadIdentifier = "sms:\(threadId)"
        c.userInfo = ["deviceId": deviceId, "smsAddress": address, "smsThread": threadId]
        center.add(UNNotificationRequest(identifier: "sms:\(threadId):\(UUID().uuidString)", content: c, trigger: nil))
    }

    func postSimple(id: String, title: String, body: String, userInfo: [String: String] = [:], sound: Bool = false) {
        let c = UNMutableNotificationContent()
        c.title = title
        c.body = body
        c.categoryIdentifier = "orbit.plain"
        c.userInfo = userInfo
        if sound { c.sound = .default }
        center.add(UNNotificationRequest(identifier: id, content: c, trigger: nil)) { err in
            if let err { Log.debug("post failed: \(err.localizedDescription)") }
        }
    }

    func removeDelivered(ids: [String]) {
        center.removeDeliveredNotifications(withIdentifiers: ids)
        center.removePendingNotificationRequests(withIdentifiers: ids)
    }

    fileprivate func handleResponse(action: String, info: [AnyHashable: Any], text: String?) {
        if info["update"] is String {
            // "Orbit X is available" → open the window on Home with the update sheet.
            NSApp.activate()
            model.section = .orbit
            model.updater.showSheet = model.updater.available != nil
            for w in NSApp.windows where w.identifier?.rawValue.hasPrefix("main") == true { w.makeKeyAndOrderFront(nil) }
            return
        }
        if let reveal = info["reveal"] as? String {
            NSWorkspace.shared.activateFileViewerSelecting([URL(fileURLWithPath: reveal)])
            return
        }
        if let s = info["url"] as? String, let url = URL(string: s), !model.settings.openSharedUrls {
            NSWorkspace.shared.open(url)
            return
        }
        if let address = info["smsAddress"] as? String, let deviceId = info["deviceId"] as? String {
            if action == Self.replyAction, let text, !text.isEmpty {
                model.messages.send(deviceId, to: address, text: text, threadId: info["smsThread"] as? String)
            } else {
                NSApp.activate()
                model.section = .messages
                if let t = info["smsThread"] as? String { model.messages.open(deviceId, threadId: t) }
            }
            return
        }
        guard let deviceId = info["deviceId"] as? String, let id = info["notifId"] as? String else {
            if action == UNNotificationDefaultActionIdentifier { NSApp.activate() }
            return
        }
        let feed = model.notifications.first { $0.deviceId == deviceId && $0.id == id }
        switch action {
        case Self.replyAction:
            if let text, !text.isEmpty {
                model.send(deviceId, "notification.reply", ["id": id, "text": text])
                Log.info("notification.reply → \(id)")
            }
        case Self.dismissAction, UNNotificationDismissActionIdentifier:
            model.send(deviceId, "notification.dismiss", ["id": id])
            model.notifications.removeAll { $0.deviceId == deviceId && $0.id == id }
            Log.info("notification.dismiss → \(id)")
        case let a where a.hasPrefix("orbit.action."):
            let idx = Int(a.dropFirst("orbit.action.".count)) ?? 0
            let actions = (info["actions"] as? [String]) ?? feed?.actions ?? []
            if idx < actions.count {
                model.send(deviceId, "notification.action", ["id": id, "action": actions[idx]])
                Log.info("notification.action \(actions[idx]) → \(id)")
            }
        default:
            NSApp.activate()
            model.section = .notifications
        }
    }
}

extension NotificationController: UNUserNotificationCenterDelegate {
    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification,
                                            withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void) {
        completionHandler([.banner, .list, .sound])
    }

    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse,
                                            withCompletionHandler completionHandler: @escaping () -> Void) {
        let action = response.actionIdentifier
        let text = (response as? UNTextInputNotificationResponse)?.userText
        // userInfo is plist-typed; flatten to Sendable strings for the hop.
        let raw = response.notification.request.content.userInfo
        var info: [String: String] = [:]
        var actions: [String] = []
        for (k, v) in raw {
            if let k = k as? String {
                if let v = v as? String { info[k] = v }
                if let v = v as? [String], k == "actions" { actions = v }
            }
        }
        let infoCopy = info, actionsCopy = actions
        DispatchQueue.main.async {
            MainActor.assumeIsolated {
                var full: [AnyHashable: Any] = infoCopy
                full["actions"] = actionsCopy
                self.handleResponse(action: action, info: full, text: text)
            }
        }
        completionHandler()
    }
}

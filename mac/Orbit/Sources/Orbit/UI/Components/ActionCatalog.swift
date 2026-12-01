import AppKit
import OrbitCore
import SwiftUI

/// One thing the user can do — shared by the Home search, the feature row and the ⌘K sheet.
struct ActionItem: Identifiable {
    let id: String
    let icon: String
    let title: String
    let group: String
    var keywords: String = ""
    var needsDevice = false
    let run: @MainActor () -> Void

    func matches(_ q: String) -> Bool {
        let q = q.trimmingCharacters(in: .whitespaces)
        if q.isEmpty { return true }
        return "\(title) \(group) \(keywords)".localizedCaseInsensitiveContains(q)
    }
}

@MainActor
enum ActionCatalog {
    static let groups = ["Essentials", "Phone screen & camera", "Power & sound", "Communicate & files", "This Mac"]

    static func go(_ model: AppModel, _ s: AppSection) {
        model.showActions = false
        withAnimation(Theme.spring) { model.section = s }
    }

    /// Every action. Device actions target `model.primaryDevice`.
    static func all(_ model: AppModel) -> [ActionItem] {
        var out: [ActionItem] = []
        if let d = model.primaryDevice {
            let id = d.id
            let p = model.phone
            let dnd = p.status[id]?.dnd ?? false
            func a(_ key: String, _ icon: String, _ title: String, _ group: String, _ kw: String = "", _ run: @escaping @MainActor () -> Void) {
                out.append(ActionItem(id: key, icon: icon, title: title, group: group, keywords: kw, needsDevice: true, run: run))
            }
            let g1 = groups[0], g2 = groups[1], g3 = groups[2], g4 = groups[3]
            a("ping", "dot.radiowaves.left.and.right", "Ping", g1, "hello wave") { model.ping(id) }
            a("find", "location.magnifyingglass", "Find / Ring", g1, "find my phone lost ring") { model.findPhone(id) }
            a("stopring", "speaker.slash", "Stop ringing", g1, "silence find") { model.stopFindPhone(id) }
            a("clip", "doc.on.clipboard", "Send clipboard", g1, "copy paste text") { model.sendClipboard(id) }
            a("files", "paperplane", "Send files", g1, "share upload transfer") { model.pickAndSendFiles(id) }
            a("link", "link", "Share clipboard link", g1, "url text open") {
                if let s = NSPasteboard.general.string(forType: .string), !s.isEmpty {
                    if let u = URL(string: s), u.scheme?.hasPrefix("http") == true { model.shareURL(id, s) } else { model.shareText(id, s) }
                    model.toast("paperplane.fill", "Shared with \(d.name)", s)
                } else {
                    model.toast("doc.on.clipboard", "Clipboard is empty", nil, .warning)
                }
            }
            a("detail", d.symbol, "Device details", g1, "battery signal info unpair") {
                model.selectedDeviceId = id
                go(model, .device)
            }
            a("live", "iphone.gen3", "Live view", g2, "screen mirror remote control stream") { go(model, .phone) }
            a("shot", "camera.viewfinder", "Screenshot", g2, "capture screen") { p.requestScreenshot(id) }
            a("photo", "camera", "Photo", g2, "camera back picture") { p.takePhoto(id, front: false) }
            a("selfie", "person.crop.square", "Selfie", g2, "front camera picture") { p.takePhoto(id, front: true) }
            a("back", "chevron.backward", "Back", g2, "navigate key") { p.key(id, "back") }
            a("home", "circle", "Home", g2, "navigate key") { p.key(id, "home") }
            a("recents", "square.on.square", "Recents", g2, "apps overview") { p.key(id, "recents") }
            a("shade", "bell.badge", "Shade", g2, "notification panel pull down") { p.key(id, "notifications") }
            a("lock", "lock", "Lock phone", g3, "screen off sleep") { p.power(id, "lock") }
            a("powermenu", "power", "Power menu", g3, "restart shutdown") { p.power(id, "powermenu") }
            a("normal", "bell", "Ringer normal", g3, "sound loud") { p.setRinger(id, "normal") }
            a("vibrate", "iphone.radiowaves.left.and.right", "Vibrate", g3, "ringer") { p.setRinger(id, "vibrate") }
            a("silent", "bell.slash", "Silent", g3, "ringer mute quiet") { p.setRinger(id, "silent") }
            a("dnd", "moon", dnd ? "DND off" : "DND on", g3, "do not disturb focus") { p.setDnd(id, !dnd) }
            a("voldown", "speaker.minus", "Volume −", g3, "quieter sound") { p.key(id, "volume_down") }
            a("volup", "speaker.plus", "Volume +", g3, "louder sound") { p.key(id, "volume_up") }
            a("messages", "message", "Messages", g4, "sms text chat") { go(model, .messages) }
            a("contacts", "person.2", "Sync contacts", g4, "address book people") {
                model.send(id, "contacts.request", [:]); model.toast("person.2.fill", "Syncing contacts…")
            }
            a("browse", "folder", "Browse files", g4, "storage photos downloads") { go(model, .files) }
            a("media", "play.circle", "Media", g4, "music now playing spotify") { go(model, .media) }
            a("playpause", "playpause", "Play / pause", g4, "music media") { model.media.sendAction(id, "playpause") }
            a("sysinfo", "info.circle", "System info", g4, "cpu memory storage uptime") {
                model.send(id, "system.info.request", [:])
                model.selectedDeviceId = id
                go(model, .device)
            }
        }
        let g5 = groups[4]
        func m(_ key: String, _ icon: String, _ title: String, _ kw: String = "", _ run: @escaping @MainActor () -> Void) {
            out.append(ActionItem(id: key, icon: icon, title: title, group: g5, keywords: kw, run: run))
        }
        m("commands", "command", "Commands", "shell scripts run") { go(model, .commands) }
        m("pair", "qrcode", "Pair device", "qr code add new link") { model.showActions = false; model.openQR() }
        m("discover", "dot.radiowaves.left.and.right", "Discover", "nearby scan connect address") { go(model, .discover) }
        m("transfers", "arrow.up.arrow.down", "Transfers", "downloads sent received") { go(model, .transfers) }
        m("notifications", "bell", "Notifications", "alerts mirrored") { go(model, .notifications) }
        m("settings", "gearshape", "Settings", "preferences relay bluetooth permissions") { go(model, .settings) }
        m("downloads", "arrow.down.circle", "Open downloads", "folder finder") {
            NSWorkspace.shared.open(URL(fileURLWithPath: model.settings.downloadDir))
        }
        return out
    }
}

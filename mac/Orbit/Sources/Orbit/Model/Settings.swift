import AppKit
import Foundation
import Observation
import SwiftUI

/// A user-defined shell command exposed to the phone via `command.list`.
struct UserCommand: Codable, Identifiable, Hashable, Sendable {
    var id: String
    var name: String
    var icon: String
    var command: String
}

/// Built-in commands. Their ids are stable so the phone can keep shortcuts.
enum BuiltinCommand: String, CaseIterable, Sendable {
    case lock = "builtin.lock"
    case sleep = "builtin.sleep"
    case screensaver = "builtin.screensaver"
    case mute = "builtin.mute"

    var name: String {
        switch self {
        case .lock: "Lock Screen"
        case .sleep: "Sleep"
        case .screensaver: "Screen Saver"
        case .mute: "Toggle Mute"
        }
    }
    var icon: String {
        switch self {
        case .lock: "lock.fill"
        case .sleep: "moon.zzz.fill"
        case .screensaver: "sparkles.tv"
        case .mute: "speaker.slash.fill"
        }
    }
}

/// All persistent app settings (UserDefaults, domain `dev.orbit.mac`).
@MainActor @Observable
final class AppSettings {
    /// Testing runs with `ORBIT_DATA_DIR` use a separate defaults suite so they don't touch real settings.
    @ObservationIgnored private let d: UserDefaults =
        ProcessInfo.processInfo.environment["ORBIT_DATA_DIR"] != nil
            ? (UserDefaults(suiteName: "dev.orbit.mac.test") ?? .standard) : .standard

    var deviceName: String { didSet { d.set(deviceName, forKey: "deviceName") } }
    var relayUrl: String { didSet { d.set(relayUrl, forKey: "relayUrl") } }
    var autoAcceptFiles: Bool { didSet { d.set(autoAcceptFiles, forKey: "autoAcceptFiles") } }
    var downloadDir: String { didSet { d.set(downloadDir, forKey: "downloadDir") } }
    var clipboardSync: Bool { didSet { d.set(clipboardSync, forKey: "clipboardSync") } }
    var notificationMirroring: Bool { didSet { d.set(notificationMirroring, forKey: "notificationMirroring") } }
    var bluetoothEnabled: Bool { didSet { d.set(bluetoothEnabled, forKey: "bluetoothEnabled") } }
    var remoteInput: Bool { didSet { d.set(remoteInput, forKey: "remoteInput") } }
    var shareMacMedia: Bool { didSet { d.set(shareMacMedia, forKey: "shareMacMedia") } }
    var openSharedUrls: Bool { didSet { d.set(openSharedUrls, forKey: "openSharedUrls") } }
    var showInDock: Bool { didSet { d.set(showInDock, forKey: "showInDock") } }
    var onboarded: Bool { didSet { d.set(onboarded, forKey: "onboarded") } }
    var builtinCommandsEnabled: Bool { didSet { d.set(builtinCommandsEnabled, forKey: "builtinCommandsEnabled") } }
    var allowFileBrowsing: Bool { didSet { d.set(allowFileBrowsing, forKey: "allowFileBrowsing") } }
    var allowPowerControl: Bool { didSet { d.set(allowPowerControl, forKey: "allowPowerControl") } }
    var pauseMediaOnCall: Bool { didSet { d.set(pauseMediaOnCall, forKey: "pauseMediaOnCall") } }
    var allowScreenSharing: Bool { didSet { d.set(allowScreenSharing, forKey: "allowScreenSharing") } }
    /// "light" (default, the reference look), "dark" (aurora) or "system".
    var appearance: String { didSet { d.set(appearance, forKey: "appearance") } }
    /// Check GitHub Releases for a newer Orbit ~15 s after launch and every 12 h.
    var autoCheckUpdates: Bool { didSet { d.set(autoCheckUpdates, forKey: "autoCheckUpdates") } }
    /// Updater bookkeeping: last successful check, the version we already notified about, and
    /// the version whose Home banner was dismissed.
    var updateLastChecked: Date? { didSet { d.set(updateLastChecked, forKey: "updateLastChecked") } }
    var updateNotifiedVersion: String { didSet { d.set(updateNotifiedVersion, forKey: "updateNotifiedVersion") } }
    var updateDismissedVersion: String { didSet { d.set(updateDismissedVersion, forKey: "updateDismissedVersion") } }
    var commands: [UserCommand] {
        didSet { d.set(try? JSONEncoder().encode(commands), forKey: "commands") }
    }

    init() {
        d.register(defaults: [
            "autoAcceptFiles": true,
            "clipboardSync": true,
            "notificationMirroring": true,
            "bluetoothEnabled": true,
            "remoteInput": true,
            "shareMacMedia": true,
            "openSharedUrls": true,
            "showInDock": true,
            "builtinCommandsEnabled": true,
            "allowFileBrowsing": true,
            "allowPowerControl": true,
            "pauseMediaOnCall": true,
            "allowScreenSharing": true,
            "autoCheckUpdates": true,
        ])
        let defaultName = Host.current().localizedName ?? "Mac"
        deviceName = d.string(forKey: "deviceName").flatMap { $0.isEmpty ? nil : $0 } ?? defaultName
        relayUrl = d.string(forKey: "relayUrl") ?? ""
        autoAcceptFiles = d.bool(forKey: "autoAcceptFiles")
        let dl = FileManager.default.urls(for: .downloadsDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("Orbit").path
        downloadDir = d.string(forKey: "downloadDir").flatMap { $0.isEmpty ? nil : $0 } ?? dl
        clipboardSync = d.bool(forKey: "clipboardSync")
        notificationMirroring = d.bool(forKey: "notificationMirroring")
        bluetoothEnabled = d.bool(forKey: "bluetoothEnabled")
        remoteInput = d.bool(forKey: "remoteInput")
        shareMacMedia = d.bool(forKey: "shareMacMedia")
        openSharedUrls = d.bool(forKey: "openSharedUrls")
        showInDock = d.bool(forKey: "showInDock")
        onboarded = d.bool(forKey: "onboarded")
        builtinCommandsEnabled = d.bool(forKey: "builtinCommandsEnabled")
        appearance = d.string(forKey: "appearance") ?? "light"
        allowFileBrowsing = d.bool(forKey: "allowFileBrowsing")
        allowPowerControl = d.bool(forKey: "allowPowerControl")
        pauseMediaOnCall = d.bool(forKey: "pauseMediaOnCall")
        allowScreenSharing = d.bool(forKey: "allowScreenSharing")
        autoCheckUpdates = d.bool(forKey: "autoCheckUpdates")
        updateLastChecked = d.object(forKey: "updateLastChecked") as? Date
        updateNotifiedVersion = d.string(forKey: "updateNotifiedVersion") ?? ""
        updateDismissedVersion = d.string(forKey: "updateDismissedVersion") ?? ""
        if let data = d.data(forKey: "commands"), let cmds = try? JSONDecoder().decode([UserCommand].self, from: data) {
            commands = cmds
        } else {
            commands = [
                UserCommand(id: UUID().uuidString, name: "Open Terminal", icon: "terminal.fill", command: "open -a Terminal"),
                UserCommand(id: UUID().uuidString, name: "Say Hello", icon: "waveform", command: "say 'Hello from your phone'"),
            ]
        }
    }

    var colorScheme: ColorScheme? {
        switch appearance {
        case "dark": .dark
        case "system": nil
        default: .light
        }
    }

    func applyAppearance() {
        NSApp.appearance = switch appearance {
        case "dark": NSAppearance(named: .darkAqua)
        case "system": nil
        default: NSAppearance(named: .aqua)
        }
    }

    /// Data dir: `~/Library/Application Support/Orbit` (override with `ORBIT_DATA_DIR` for testing).
    static var dataDir: URL {
        if let o = ProcessInfo.processInfo.environment["ORBIT_DATA_DIR"], !o.isEmpty {
            return URL(fileURLWithPath: (o as NSString).expandingTildeInPath)
        }
        return FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("Orbit")
    }
}

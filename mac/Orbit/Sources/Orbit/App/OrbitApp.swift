import AppKit
import SwiftUI

@main
struct OrbitApp: App {
    @NSApplicationDelegateAdaptor(AppDelegate.self) private var delegate
    @State private var model = AppModel.shared

    init() {
        // Register the bundled Outfit font before the first view renders.
        OutfitFont.register()
    }

    var body: some Scene {
        Window("Orbit", id: "main") {
            RootView()
                .environment(model)
                .preferredColorScheme(model.settings.colorScheme)
                .frame(minWidth: 1100, minHeight: 720)
        }
        .windowStyle(.hiddenTitleBar)
        .windowToolbarStyle(.unifiedCompact)
        .defaultSize(width: 1320, height: 860)
        .commands { OrbitCommands(model: model) }

        MenuBarExtra {
            MenuBarView()
                .environment(model)
                .preferredColorScheme(model.settings.colorScheme)
        } label: {
            MenuBarLabel(model: model)
        }
        .menuBarExtraStyle(.window)
    }
}

struct OrbitCommands: Commands {
    let model: AppModel
    @Environment(\.openWindow) private var openWindow

    var body: some Commands {
        CommandGroup(replacing: .appSettings) {
            Button("Settings…") { openWindow(id: "main"); model.section = .settings }
                .keyboardShortcut(",", modifiers: .command)
        }
        CommandGroup(replacing: .newItem) {
            Button("Pair New Device…") { openWindow(id: "main"); model.section = .orbit; model.openQR() }
                .keyboardShortcut("n", modifiers: .command)
            Button("Send Files…") { if let d = model.primaryDevice { model.pickAndSendFiles(d.id) } }
                .keyboardShortcut("o", modifiers: .command)
                .disabled(model.primaryDevice == nil)
        }
        CommandMenu("Device") {
            Button("Ping") { if let d = model.primaryDevice { model.ping(d.id) } }
                .keyboardShortcut("p", modifiers: [.command, .shift])
            Button("Find My Phone") { if let d = model.primaryDevice { model.findPhone(d.id) } }
                .keyboardShortcut("f", modifiers: [.command, .shift])
            Button("Send Clipboard") { if let d = model.primaryDevice { model.sendClipboard(d.id) } }
                .keyboardShortcut("v", modifiers: [.command, .shift])
            Divider()
            ForEach(Array(AppSection.sidebar.enumerated()), id: \.element) { i, s in
                Button(s.title) { openWindow(id: "main"); model.section = s }
                    .keyboardShortcut(KeyEquivalent(Character("\(i + 1)")), modifiers: .command)
            }
            Button("Commands") { openWindow(id: "main"); model.section = .commands }
            Button("Device Details") { openWindow(id: "main"); model.section = .device }
                .disabled(model.primaryDevice == nil)
            Button("All Actions…") { openWindow(id: "main"); model.showActions = true }
                .keyboardShortcut("k", modifiers: .command)
        }
    }
}

final class AppDelegate: NSObject, NSApplicationDelegate {
    private var launchedAtLogin = false

    func applicationWillFinishLaunching(_ notification: Notification) {
        // Login-item launches carry keyAELaunchedAsLogInItem in the open-application Apple Event.
        let ev = NSAppleEventManager.shared().currentAppleEvent
        launchedAtLogin = ev?.eventID == kAEOpenApplication
            && ev?.paramDescriptor(forKeyword: keyAEPropData)?.enumCodeValue == keyAELaunchedAsLogInItem
            || ProcessInfo.processInfo.environment["ORBIT_BACKGROUND"] == "1"
    }

    func applicationDidFinishLaunching(_ notification: Notification) {
        MainActor.assumeIsolated {
            let model = AppModel.shared
            if launchedAtLogin {
                // Menu bar + core only: don't keep a window (and its view tree) alive at login.
                Log.info("launched at login: running in the menu bar only")
                model.windowVisible = false
                DispatchQueue.main.async {
                    for w in NSApp.windows where w.identifier?.rawValue.hasPrefix("main") == true { w.close() }
                }
            }
            NSApp.setActivationPolicy(model.settings.showInDock ? .regular : .accessory)
            model.settings.applyAppearance()
            model.launch()
            NSApp.servicesProvider = self
            NSUpdateDynamicServices()
        }
    }

    func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool { false }

    func applicationWillTerminate(_ notification: Notification) {
        MainActor.assumeIsolated { AppModel.shared.shutdown() }
    }

    /// Files dropped on the Dock icon / "Open With Orbit" → send to the primary device.
    func application(_ application: NSApplication, open urls: [URL]) {
        MainActor.assumeIsolated {
            let model = AppModel.shared
            guard let d = model.primaryDevice else {
                model.toast("iphone.slash", "No device to send to", "Pair a phone first", .warning)
                return
            }
            model.sendFiles(urls, to: d.id)
        }
    }

    // MARK: Services menu (Finder → Services → "Send to Phone with Orbit")

    @objc func sendFiles(_ pboard: NSPasteboard, userData: String?, error: AutoreleasingUnsafeMutablePointer<NSString?>) {
        let urls = (pboard.readObjects(forClasses: [NSURL.self], options: [.urlReadingFileURLsOnly: true]) as? [URL]) ?? []
        let ok = MainActor.assumeIsolated { () -> Bool in
            let model = AppModel.shared
            guard let d = model.primaryDevice else { return false }
            model.sendFiles(urls, to: d.id)
            return true
        }
        if !ok { error.pointee = "No paired device" as NSString }
    }

    @objc func shareText(_ pboard: NSPasteboard, userData: String?, error: AutoreleasingUnsafeMutablePointer<NSString?>) {
        guard let s = pboard.string(forType: .string) else { return }
        let ok = MainActor.assumeIsolated { () -> Bool in
            let model = AppModel.shared
            guard let d = model.primaryDevice else { return false }
            let trimmed = s.trimmingCharacters(in: .whitespacesAndNewlines)
            if let u = URL(string: trimmed), u.scheme?.hasPrefix("http") == true {
                model.shareURL(d.id, trimmed)
                model.toast("safari.fill", "Link sent to \(d.name)", trimmed)
            } else {
                model.shareText(d.id, s)
                model.toast("text.quote", "Text sent to \(d.name)", String(s.prefix(80)))
            }
            return true
        }
        if !ok { error.pointee = "No paired device" as NSString }
    }
}

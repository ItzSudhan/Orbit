import AppKit
import CoreBluetooth
import OrbitCore
import ServiceManagement
import SwiftUI

struct SettingsScreen: View {
    @Environment(AppModel.self) private var model
    @State private var relayStatus: RelayStatus = .idle
    @State private var launchAtLogin = SMAppService.mainApp.status == .enabled
    @State private var loginError: String?
    @State private var notifAuthorized = false

    enum RelayStatus: Equatable { case idle, testing, ok(String), failed(String) }

    var body: some View {
        @Bindable var s = model.settings
        Page(title: "Settings", subtitle: "Orbit \(AppModel.appVersion) · core \(orbitCoreVersion()) · protocol v\(orbitProtocolVersion())",
             maxWidth: 1000, scrolls: true) {
            EmptyView()
        } content: {
            VStack(alignment: .leading, spacing: 0) {
                group("This Mac", "How this Mac appears and starts") {
                    row("Device name") {
                        PillField(placeholder: "Name", text: $s.deviceName) { model.applyDeviceName() }
                            .frame(width: 220)
                        Button("Apply") { model.applyDeviceName() }.buttonStyle(.pill(.secondary, compact: true))
                    }
                    row("Appearance") {
                        ChoicePicker(options: [("light", "Light"), ("dark", "Dark"), ("system", "System")], selection: $s.appearance,
                                     icons: ["sun.max", "moon", "circle.lefthalf.filled"])
                            .onChange(of: s.appearance) { s.applyAppearance() }
                    }
                    toggle("Launch at login", loginError ?? "Starts in the menu bar, without a window", $launchAtLogin, detailColor: loginError == nil ? Theme.inkMuted : Theme.danger)
                        .onChange(of: launchAtLogin) { _, on in setLaunchAtLogin(on) }
                    toggle("Show in Dock", nil, $s.showInDock)
                        .onChange(of: s.showInDock) { _, on in
                            NSApp.setActivationPolicy(on ? .regular : .accessory)
                            NSApp.activate()
                        }
                    infoRow("Device ID", model.selfId)
                    infoRow("Listening", model.localAddresses.isEmpty ? "port \(model.listenPort.map(String.init) ?? "—")" : model.localAddresses.joined(separator: "  ·  "))
                }
                group("Connection", "Relay, Bluetooth and Tailscale") {
                    VStack(alignment: .leading, spacing: 10) {
                        Text("Relay URL").type(.row).foregroundStyle(Theme.ink)
                        HStack(spacing: 8) {
                            PillField(placeholder: "wss://orbit-relay.example.workers.dev", text: $s.relayUrl, mono: true) { model.applyRelay() }
                            Button { Task { await testRelay() } } label: {
                                switch relayStatus {
                                case .testing: ProgressView().controlSize(.small)
                                default: Text("Test")
                                }
                            }
                            .buttonStyle(.pill(.secondary, compact: true))
                            .disabled(s.relayUrl.isEmpty)
                            Button("Save") { model.applyRelay() }.buttonStyle(.pill(.primary, compact: true))
                        }
                        switch relayStatus {
                        case .ok(let m): Tag(text: m, icon: "checkmark", color: Theme.success)
                        case .failed(let m): Tag(text: m, icon: "xmark", color: Theme.danger)
                        default: EmptyView()
                        }
                    }
                    .padding(.vertical, 14)
                    toggle("Bluetooth LE transport",
                           (model.bluetooth.enabled ? model.bluetooth.status : "Off") + (model.bluetooth.channels > 0 ? " · \(model.bluetooth.channels) link(s)" : ""),
                           $s.bluetoothEnabled)
                        .onChange(of: s.bluetoothEnabled) { _, on in model.bluetooth.setEnabled(on) }
                    if model.hasTailscale {
                        infoRow("Tailscale", model.localAddresses.filter { Net.isTailscale($0) }.joined(separator: ", "))
                    }
                }
                group("Files", "Where received files go") {
                    toggle("Auto-accept files from paired devices", nil, $s.autoAcceptFiles)
                        .onChange(of: s.autoAcceptFiles) { model.applyAutoAccept() }
                    row("Download folder") {
                        Text((s.downloadDir as NSString).abbreviatingWithTildeInPath).font(.system(size: 12, design: .monospaced)).foregroundStyle(Theme.inkMuted)
                            .lineLimit(1).truncationMode(.middle)
                        Button("Choose…") { chooseFolder() }.buttonStyle(.pill(.secondary, compact: true))
                        CircleButton(icon: "arrow.up.forward.app", size: 30, help: "Open folder") {
                            NSWorkspace.shared.open(URL(fileURLWithPath: s.downloadDir))
                        }
                    }
                }
                group("Sync & control", "What your phone may do with this Mac") {
                    toggle("Clipboard sync (both ways)", nil, $s.clipboardSync)
                        .onChange(of: s.clipboardSync) { model.clipboard.updateActive() }
                    toggle("Mirror phone notifications", nil, $s.notificationMirroring)
                    toggle("Open links shared from phone automatically", nil, $s.openSharedUrls)
                    toggle("Share Music / Spotify with phone", nil, $s.shareMacMedia)
                    toggle("Allow remote mouse & keyboard", nil, $s.remoteInput)
                    toggle("Allow phone to view this screen", nil, $s.allowScreenSharing)
                    toggle("Allow phone to browse this Mac", s.allowFileBrowsing ? "Home, Desktop, Documents, Downloads and /Volumes only" : nil, $s.allowFileBrowsing)
                    toggle("Allow phone to shut down / restart this Mac", nil, $s.allowPowerControl)
                    toggle("Pause Mac media when a call comes in", nil, $s.pauseMediaOnCall)
                }
                group("Permissions", "macOS access Orbit needs") {
                    PermissionRow(icon: "bell.badge", title: "Notifications", detail: "Mirror phone notifications and show alerts",
                                  granted: notifAuthorized) {
                        Task { notifAuthorized = await model.notifier.requestAuthorization() }
                    }
                    PermissionRow(icon: "cursorarrow.motionlines", title: "Accessibility", detail: "Remote input from the phone (mouse, keyboard)",
                                  granted: model.input.trusted) { model.input.promptForAccess() }
                    PermissionRow(icon: "rectangle.dashed.badge.record", title: "Screen Recording", detail: "Let your phone take screenshots of and watch this screen",
                                  granted: model.screen.permission) { model.screen.requestPermission() }
                    PermissionRow(icon: "dot.radiowaves.right", title: "Bluetooth", detail: "Link over Bluetooth LE when Wi-Fi isn't around",
                                  granted: model.bluetooth.authorization == .allowedAlways) {
                        s.bluetoothEnabled = true
                        model.bluetooth.setEnabled(true)
                        if model.bluetooth.authorization == .denied {
                            NSWorkspace.shared.open(URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_Bluetooth")!)
                        }
                    }
                    PermissionRow(icon: "applescript", title: "Automation", detail: "Read & control Music and Spotify, system volume",
                                  granted: !model.media.automationDenied && model.media.mac != nil) {
                        model.media.refreshMac { _ in }
                        NSWorkspace.shared.open(URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_Automation")!)
                    }
                    PermissionRow(icon: "network", title: "Local Network", detail: "Discovery and LAN links",
                                  granted: model.nodeRunning) {
                        NSWorkspace.shared.open(URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_LocalNetwork")!)
                    }
                    HStack {
                        Spacer()
                        Button("Run onboarding again") { model.showOnboarding = true }.buttonStyle(.pill(.plain, compact: true))
                    }
                    .padding(.vertical, 10)
                }
                group("Updates", "From GitHub Releases", last: true) {
                    UpdatesSection()
                }
            }
        }
        .onAppear {
            model.input.refreshTrust()
            model.screen.refreshPermission()
            launchAtLogin = SMAppService.mainApp.status == .enabled
            UNStatus.check { notifAuthorized = $0 }
        }
    }

    /// A settings group: title + description on the left, rows separated by hairlines on the right.
    private func group<C: View>(_ title: String, _ detail: String, last: Bool = false, @ViewBuilder _ content: () -> C) -> some View {
        VStack(spacing: 0) {
            HStack(alignment: .top, spacing: 40) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(title).type(.title2).foregroundStyle(Theme.ink)
                    Text(detail).type(.caption).foregroundStyle(Theme.inkMuted)
                }
                .frame(width: 220, alignment: .leading)
                .padding(.top, 10)
                RowStack(inset: 0) { content() }
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            if !last { Hairline().padding(.vertical, 28) }
        }
    }

    private func row<C: View>(_ label: String, @ViewBuilder _ content: () -> C) -> some View {
        HStack(spacing: 10) {
            Text(label).type(.row).foregroundStyle(Theme.ink)
            Spacer()
            content()
        }
        .padding(.vertical, 12)
    }

    private func toggle(_ label: String, _ detail: String?, _ b: Binding<Bool>, detailColor: Color = Theme.inkMuted) -> some View {
        Toggle(isOn: b) {
            VStack(alignment: .leading, spacing: 1) {
                Text(label).type(.row).foregroundStyle(Theme.ink)
                if let detail { Text(detail).type(.caption).foregroundStyle(detailColor) }
            }
        }
        .toggleStyle(.orbit)
        .padding(.vertical, 12)
    }

    private func infoRow(_ label: String, _ value: String) -> some View {
        HStack {
            Text(label).type(.row).foregroundStyle(Theme.ink)
            Spacer()
            Text(value).font(.system(size: 11, design: .monospaced)).foregroundStyle(Theme.inkMuted).textSelection(.enabled).lineLimit(1).truncationMode(.middle)
        }
        .padding(.vertical, 12)
    }

    private func chooseFolder() {
        let p = NSOpenPanel()
        p.canChooseDirectories = true
        p.canChooseFiles = false
        p.canCreateDirectories = true
        p.directoryURL = URL(fileURLWithPath: model.settings.downloadDir)
        p.prompt = "Use Folder"
        if p.runModal() == .OK, let url = p.url {
            model.settings.downloadDir = url.path
            // NodeConfig.downloadDir is init-only: restart the node to apply.
            model.restartNode()
            model.toast("folder.fill", "Downloads now go to", (url.path as NSString).abbreviatingWithTildeInPath, .success)
        }
    }

    private func setLaunchAtLogin(_ on: Bool) {
        do {
            if on { try SMAppService.mainApp.register() } else { try SMAppService.mainApp.unregister() }
            loginError = nil
        } catch {
            loginError = "Couldn't change login item: \(error.localizedDescription). Move Orbit to /Applications and try again."
            launchAtLogin = SMAppService.mainApp.status == .enabled
        }
    }

    private func testRelay() async {
        relayStatus = .testing
        var base = model.settings.relayUrl.trimmingCharacters(in: .whitespaces)
        if base.hasPrefix("wss://") { base = "https://" + base.dropFirst(6) }
        else if base.hasPrefix("ws://") { base = "http://" + base.dropFirst(5) }
        else if !base.hasPrefix("http") { base = "https://" + base }
        while base.hasSuffix("/") { base.removeLast() }
        guard let url = URL(string: base + "/health") else { relayStatus = .failed("Invalid URL"); return }
        let start = Date()
        do {
            var req = URLRequest(url: url)
            req.timeoutInterval = 8
            let (data, resp) = try await URLSession.shared.data(for: req)
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
            let body = String(decoding: data, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
            let ms = Int(Date().timeIntervalSince(start) * 1000)
            relayStatus = code == 200 && body == "ok" ? .ok("Relay healthy · \(ms) ms") : .failed("HTTP \(code): \(body.prefix(60))")
        } catch {
            relayStatus = .failed(error.localizedDescription)
        }
    }
}

struct PermissionRow: View {
    let icon: String
    let title: String
    let detail: String
    let granted: Bool
    let action: () -> Void

    var body: some View {
        HStack(spacing: 14) {
            Image(systemName: icon).font(.system(size: 17)).foregroundStyle(granted ? Theme.success : Theme.ink)
                .frame(width: 28)
            VStack(alignment: .leading, spacing: 1) {
                Text(title).type(.row).foregroundStyle(Theme.ink)
                Text(detail).type(.caption).foregroundStyle(Theme.inkMuted)
            }
            Spacer()
            if granted {
                Tag(text: "Granted", icon: "checkmark", color: Theme.success)
                    .transition(.opacity)
            } else {
                Button("Allow…", action: action).buttonStyle(.pill(.primary, compact: true))
            }
        }
        .padding(.vertical, 12)
        .animation(Theme.spring, value: granted)
    }
}

import UserNotifications

enum UNStatus {
    @MainActor static func check(_ done: @escaping @MainActor (Bool) -> Void) {
        UNUserNotificationCenter.current().getNotificationSettings { s in
            let ok = s.authorizationStatus == .authorized || s.authorizationStatus == .provisional
            DispatchQueue.main.async { MainActor.assumeIsolated { done(ok) } }
        }
    }
}

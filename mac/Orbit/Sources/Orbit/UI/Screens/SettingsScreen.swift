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
        ScrollView(showsIndicators: false) {
            VStack(alignment: .leading, spacing: 16) {
                SectionHeader(title: "Settings", subtitle: "Orbit \(AppModel.appVersion) · core \(orbitCoreVersion()) · protocol v\(orbitProtocolVersion())")

                card("This Mac", icon: "laptopcomputer") {
                    row("Device name") {
                        TextField("Name", text: $s.deviceName)
                            .textFieldStyle(.roundedBorder).frame(width: 260)
                            .onSubmit { model.applyDeviceName() }
                        Button("Apply") { model.applyDeviceName() }.buttonStyle(OrbitButtonStyle())
                    }
                    row("Appearance") {
                        Picker("", selection: $s.appearance) {
                            Text("Light").tag("light")
                            Text("Dark").tag("dark")
                            Text("System").tag("system")
                        }
                        .pickerStyle(.segmented).frame(width: 240)
                        .onChange(of: s.appearance) { s.applyAppearance() }
                    }
                    row("Launch at login") {
                        Toggle("", isOn: $launchAtLogin).toggleStyle(.switch).tint(Theme.cyan)
                            .onChange(of: launchAtLogin) { _, on in setLaunchAtLogin(on) }
                    }
                    if let loginError { Text(loginError).font(.caption).foregroundStyle(Theme.amber) }
                    row("Show in Dock") {
                        Toggle("", isOn: $s.showInDock).toggleStyle(.switch).tint(Theme.cyan)
                            .onChange(of: s.showInDock) { _, on in
                                NSApp.setActivationPolicy(on ? .regular : .accessory)
                                NSApp.activate()
                            }
                    }
                    infoRow("Device ID", model.selfId)
                    infoRow("Listening", model.localAddresses.isEmpty ? "port \(model.listenPort.map(String.init) ?? "—")" : model.localAddresses.joined(separator: "  ·  "))
                }

                card("Connection", icon: "antenna.radiowaves.left.and.right") {
                    row("Relay URL") {
                        TextField("wss://orbit-relay.example.workers.dev", text: $s.relayUrl)
                            .textFieldStyle(.roundedBorder).frame(width: 300)
                            .onSubmit { model.applyRelay() }
                        Button("Save") { model.applyRelay() }.buttonStyle(OrbitButtonStyle())
                        Button { Task { await testRelay() } } label: {
                            switch relayStatus {
                            case .testing: ProgressView().controlSize(.small)
                            default: Text("Test")
                            }
                        }
                        .buttonStyle(OrbitButtonStyle(tint: Theme.mint))
                        .disabled(s.relayUrl.isEmpty)
                    }
                    switch relayStatus {
                    case .ok(let m): Label(m, systemImage: "checkmark.circle.fill").font(.caption).foregroundStyle(Theme.mint)
                    case .failed(let m): Label(m, systemImage: "xmark.octagon.fill").font(.caption).foregroundStyle(Theme.red)
                    default: EmptyView()
                    }
                    row("Bluetooth LE transport") {
                        Text(model.bluetooth.enabled ? model.bluetooth.status : "Off").font(.caption).foregroundStyle(Color.fg.opacity(0.5))
                        if model.bluetooth.channels > 0 {
                            Text("\(model.bluetooth.channels) link(s)").font(.caption.bold()).foregroundStyle(Theme.violet)
                        }
                        Toggle("", isOn: $s.bluetoothEnabled).toggleStyle(.switch).tint(Theme.violet)
                            .onChange(of: s.bluetoothEnabled) { _, on in model.bluetooth.setEnabled(on) }
                    }
                    if model.hasTailscale {
                        infoRow("Tailscale", model.localAddresses.filter { Net.isTailscale($0) }.joined(separator: ", "))
                    }
                }

                card("Files", icon: "folder") {
                    row("Auto-accept files from paired devices") {
                        Toggle("", isOn: $s.autoAcceptFiles).toggleStyle(.switch).tint(Theme.cyan)
                            .onChange(of: s.autoAcceptFiles) { model.applyAutoAccept() }
                    }
                    row("Download folder") {
                        Text((s.downloadDir as NSString).abbreviatingWithTildeInPath).font(.system(size: 12, design: .monospaced)).foregroundStyle(Color.fg.opacity(0.7))
                        Button("Choose…") { chooseFolder() }.buttonStyle(OrbitButtonStyle())
                        Button { NSWorkspace.shared.open(URL(fileURLWithPath: s.downloadDir)) } label: { Image(systemName: "arrow.up.forward.app") }
                            .buttonStyle(OrbitButtonStyle())
                    }
                }

                card("Sync", icon: "arrow.triangle.2.circlepath") {
                    row("Clipboard sync (both ways)") { Toggle("", isOn: $s.clipboardSync).toggleStyle(.switch).tint(Theme.cyan) }
                    row("Mirror phone notifications") { Toggle("", isOn: $s.notificationMirroring).toggleStyle(.switch).tint(Theme.cyan) }
                    row("Open links shared from phone automatically") { Toggle("", isOn: $s.openSharedUrls).toggleStyle(.switch).tint(Theme.cyan) }
                    row("Share Music / Spotify with phone") { Toggle("", isOn: $s.shareMacMedia).toggleStyle(.switch).tint(Theme.cyan) }
                    row("Allow remote mouse & keyboard") { Toggle("", isOn: $s.remoteInput).toggleStyle(.switch).tint(Theme.cyan) }
                    row("Allow phone to view this screen") { Toggle("", isOn: $s.allowScreenSharing).toggleStyle(.switch).tint(Theme.cyan) }
                    row("Allow phone to browse this Mac") { Toggle("", isOn: $s.allowFileBrowsing).toggleStyle(.switch).tint(Theme.cyan) }
                    if s.allowFileBrowsing {
                        Text("Shared: Home, Desktop, Documents, Downloads and /Volumes. Anything outside these is refused.")
                            .font(.caption).foregroundStyle(Color.fg.opacity(0.45))
                    }
                    row("Allow phone to shut down / restart this Mac") { Toggle("", isOn: $s.allowPowerControl).toggleStyle(.switch).tint(Theme.cyan) }
                    row("Pause Mac media when a call comes in") { Toggle("", isOn: $s.pauseMediaOnCall).toggleStyle(.switch).tint(Theme.cyan) }
                }

                card("Permissions", icon: "lock.shield") {
                    PermissionRow(icon: "bell.badge.fill", title: "Notifications", detail: "Mirror phone notifications and show alerts",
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
                    PermissionRow(icon: "applescript.fill", title: "Automation", detail: "Read & control Music and Spotify, system volume",
                                  granted: !model.media.automationDenied && model.media.mac != nil) {
                        model.media.refreshMac { _ in }
                        NSWorkspace.shared.open(URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_Automation")!)
                    }
                    PermissionRow(icon: "network", title: "Local Network", detail: "Discovery and LAN links. macOS asks the first time Orbit looks for devices.",
                                  granted: model.nodeRunning) {
                        NSWorkspace.shared.open(URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_LocalNetwork")!)
                    }
                    HStack {
                        Spacer()
                        Button("Run onboarding again") { model.showOnboarding = true }.buttonStyle(OrbitButtonStyle())
                    }
                }
            }
            .padding(.horizontal, 30).padding(.top, 10).padding(.bottom, 30)
            .frame(maxWidth: 860, alignment: .leading)
        }
        .onAppear {
            model.input.refreshTrust()
            model.screen.refreshPermission()
            launchAtLogin = SMAppService.mainApp.status == .enabled
            UNStatus.check { notifAuthorized = $0 }
        }
    }

    private func card<C: View>(_ title: String, icon: String, @ViewBuilder _ content: () -> C) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            Label(title, systemImage: icon)
                .font(.system(size: 13, weight: .bold))
                .foregroundStyle(Theme.periwinkle)
            content()
        }
        .padding(18)
        .frame(maxWidth: .infinity, alignment: .leading)
        .glass(22)
    }

    private func row<C: View>(_ label: String, @ViewBuilder _ content: () -> C) -> some View {
        HStack(spacing: 10) {
            Text(label).font(.system(size: 13, weight: .medium)).foregroundStyle(Color.fg.opacity(0.85))
            Spacer()
            content()
        }
    }

    private func infoRow(_ label: String, _ value: String) -> some View {
        HStack {
            Text(label).font(.system(size: 12)).foregroundStyle(Color.fg.opacity(0.5))
            Spacer()
            Text(value).font(.system(size: 11, design: .monospaced)).foregroundStyle(Color.fg.opacity(0.6)).textSelection(.enabled).lineLimit(1).truncationMode(.middle)
        }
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
        HStack(spacing: 12) {
            ZStack {
                Circle().fill((granted ? Theme.mint : Theme.amber).opacity(0.15)).frame(width: 34, height: 34)
                Image(systemName: icon).font(.system(size: 14, weight: .semibold)).foregroundStyle(granted ? Theme.mint : Theme.amber)
            }
            VStack(alignment: .leading, spacing: 1) {
                Text(title).font(.system(size: 13, weight: .semibold))
                Text(detail).font(.system(size: 11)).foregroundStyle(Color.fg.opacity(0.5))
            }
            Spacer()
            if granted {
                Label("Granted", systemImage: "checkmark.circle.fill").font(.system(size: 11, weight: .semibold)).foregroundStyle(Theme.mint)
                    .transition(.scale.combined(with: .opacity))
            } else {
                Button("Allow…", action: action).buttonStyle(OrbitButtonStyle(tint: Theme.amber, prominent: true))
            }
        }
        .animation(.spring, value: granted)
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

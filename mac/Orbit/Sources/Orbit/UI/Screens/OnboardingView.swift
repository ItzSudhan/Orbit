import AppKit
import CoreBluetooth
import SwiftUI

struct OnboardingView: View {
    @Environment(AppModel.self) private var model
    @State private var step = 0
    @State private var notif = false
    @Namespace private var ns

    var body: some View {
        @Bindable var s = model.settings
        ZStack {
            AppBackground(paused: !model.windowVisible)
            Rectangle().fill(Color.dyn(NSColor.clear, NSColor(white: 0, alpha: 0.25))).ignoresSafeArea()
            VStack(spacing: 0) {
                Spacer()
                Group {
                    switch step {
                    case 0: welcome
                    case 1: name($s.deviceName)
                    case 2: permissions
                    default: done
                    }
                }
                .transition(.asymmetric(insertion: .move(edge: .trailing).combined(with: .opacity),
                                        removal: .move(edge: .leading).combined(with: .opacity)))
                .id(step)
                Spacer()
                HStack(spacing: 8) {
                    ForEach(0..<4) { i in
                        Capsule().fill(i == step ? Theme.cyan : Color.fg.opacity(0.2))
                            .frame(width: i == step ? 26 : 8, height: 8)
                            .glow(Theme.cyan, radius: 4, active: i == step)
                    }
                }
                .padding(.bottom, 16)
                HStack {
                    if step > 0 && step < 3 {
                        Button("Back") { go(step - 1) }.buttonStyle(OrbitButtonStyle())
                    }
                    Spacer()
                    if step < 3 {
                        Button("Skip") { finish() }.buttonStyle(.plain).foregroundStyle(Color.fg.opacity(0.5)).padding(.trailing, 8)
                    }
                    Button(step == 3 ? "Start orbiting" : "Continue") {
                        if step == 1 { model.applyDeviceName() }
                        step == 3 ? finish() : go(step + 1)
                    }
                    .buttonStyle(OrbitButtonStyle(tint: Theme.cyan, prominent: true))
                    .keyboardShortcut(.defaultAction)
                }
                .padding(.horizontal, 40).padding(.bottom, 36)
                .frame(maxWidth: 720)
            }
        }
        .onAppear { UNStatus.check { notif = $0 } }
    }

    private func go(_ s: Int) { withAnimation(.spring(response: 0.55, dampingFraction: 0.85)) { step = s } }

    private func finish() {
        model.settings.onboarded = true
        withAnimation { model.showOnboarding = false }
    }

    private var welcome: some View {
        VStack(spacing: 26) {
            OrbitLogo().frame(width: 150, height: 150).glow(Theme.cyan, radius: 30)
            VStack(spacing: 10) {
                Text("Welcome to Orbit")
                    .font(.system(size: 46, weight: .bold))
                    .foregroundStyle(LinearGradient(colors: [Color.fg, Theme.periwinkle], startPoint: .top, endPoint: .bottom))
                Text("Your phone, in orbit around your Mac.\nClipboard, notifications, files, media and more — end-to-end encrypted.")
                    .font(.system(size: 16, weight: .medium)).foregroundStyle(Color.fg.opacity(0.65)).multilineTextAlignment(.center)
            }
            HStack(spacing: 22) {
                feature("doc.on.clipboard", "Clipboard")
                feature("bell.badge", "Notifications")
                feature("paperplane", "Files")
                feature("play.circle", "Media")
                feature("cursorarrow.rays", "Remote input")
            }
            .padding(.top, 10)
        }
    }

    private func feature(_ icon: String, _ t: String) -> some View {
        VStack(spacing: 8) {
            Image(systemName: icon).font(.system(size: 22)).foregroundStyle(Theme.accent)
                .frame(width: 54, height: 54).glass(16)
            Text(t).font(.system(size: 11, weight: .semibold)).foregroundStyle(Color.fg.opacity(0.7))
        }
    }

    private func name(_ binding: Binding<String>) -> some View {
        VStack(spacing: 20) {
            Image(systemName: "laptopcomputer").font(.system(size: 60, weight: .light)).foregroundStyle(Color.fg).glow(Theme.violet, radius: 20)
            Text("Name this Mac").font(.system(size: 34, weight: .bold))
            Text("This is how it appears on your phone.").font(.system(size: 14)).foregroundStyle(Color.fg.opacity(0.6))
            TextField("Name", text: binding)
                .textFieldStyle(.plain)
                .font(.system(size: 24, weight: .bold))
                .multilineTextAlignment(.center)
                .padding(.vertical, 14).padding(.horizontal, 20)
                .frame(width: 400)
                .glass(18, highlight: Theme.cyan)
        }
    }

    private var permissions: some View {
        VStack(spacing: 18) {
            Text("A few permissions").font(.system(size: 34, weight: .bold))
            Text("Grant what you need — you can change these any time in Settings.").font(.system(size: 14)).foregroundStyle(Color.fg.opacity(0.6))
            VStack(spacing: 14) {
                PermissionRow(icon: "bell.badge.fill", title: "Notifications", detail: "Mirror phone notifications, pings and incoming files", granted: notif) {
                    Task { notif = await model.notifier.requestAuthorization() }
                }
                PermissionRow(icon: "cursorarrow.motionlines", title: "Accessibility", detail: "Let the phone act as a trackpad & keyboard", granted: model.input.trusted) {
                    model.input.promptForAccess()
                }
                PermissionRow(icon: "rectangle.dashed.badge.record", title: "Screen Recording", detail: "View this screen from your phone, one-tap screenshots", granted: model.screen.permission) {
                    model.screen.requestPermission()
                }
                PermissionRow(icon: "network", title: "Local Network", detail: "Find and connect to your phone on Wi-Fi", granted: model.nodeRunning) {
                    model.node?.networkChanged()
                }
                PermissionRow(icon: "dot.radiowaves.right", title: "Bluetooth", detail: "Stay linked when there's no Wi-Fi",
                              granted: model.bluetooth.authorization == .allowedAlways) {
                    model.settings.bluetoothEnabled = true
                    model.bluetooth.setEnabled(true)
                }
            }
            .padding(22)
            .frame(width: 560)
            .glass(24)
        }
        .onReceive(Timer.publish(every: 1.5, on: .main, in: .common).autoconnect()) { _ in
            model.input.refreshTrust()
            model.screen.refreshPermission()
            model.bluetooth.authorization = CBManager.authorization
        }
    }

    private var done: some View {
        VStack(spacing: 22) {
            ZStack {
                Circle().fill(Theme.mint.opacity(0.15)).frame(width: 130, height: 130)
                Image(systemName: "checkmark").font(.system(size: 56, weight: .bold)).foregroundStyle(Theme.mint)
                    .symbolEffect(.bounce, options: .nonRepeating)
            }
            .glow(Theme.mint, radius: 24)
            Text("You're all set").font(.system(size: 40, weight: .bold))
            Text("Open Orbit on your phone. It'll appear as a planet — or scan the pairing QR.")
                .font(.system(size: 15)).foregroundStyle(Color.fg.opacity(0.6)).multilineTextAlignment(.center)
            Button { finish(); model.openQR() } label: { Label("Show pairing QR now", systemImage: "qrcode") }
                .buttonStyle(OrbitButtonStyle())
        }
    }
}

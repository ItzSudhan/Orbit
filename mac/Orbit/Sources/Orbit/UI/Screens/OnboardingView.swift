import AppKit
import CoreBluetooth
import SwiftUI

struct OnboardingView: View {
    @Environment(AppModel.self) private var model
    @State private var step = 0
    @State private var notif = false

    var body: some View {
        @Bindable var s = model.settings
        ZStack {
            Theme.page.ignoresSafeArea()
            VStack(spacing: 0) {
                Spacer(minLength: 30)
                Group {
                    switch step {
                    case 0: welcome
                    case 1: name($s.deviceName)
                    case 2: permissions
                    default: done
                    }
                }
                .transition(.asymmetric(insertion: .offset(x: 12).combined(with: .opacity), removal: .opacity))
                .id(step)
                Spacer(minLength: 30)
                HStack(spacing: 12) {
                    if step > 0 && step < 3 {
                        CircleButton(icon: "chevron.left", size: 38, help: "Back") { go(step - 1) }
                    }
                    HStack(spacing: 6) {
                        ForEach(0..<4) { i in
                            Capsule().fill(i == step ? Theme.primary : Theme.inkFaint.opacity(0.6))
                                .frame(width: i == step ? 28 : 8, height: 8)
                        }
                    }
                    .animation(Theme.spring, value: step)
                    Spacer()
                    if step < 3 {
                        Button("Skip") { finish() }.buttonStyle(.pill(.plain))
                    }
                    Button {
                        if step == 1 { model.applyDeviceName() }
                        step == 3 ? finish() : go(step + 1)
                    } label: { Label(step == 3 ? "Start" : "Continue", systemImage: "arrow.right") }
                    .buttonStyle(.pill(.primary))
                    .keyboardShortcut(.defaultAction)
                }
                .padding(.horizontal, 40).padding(.bottom, 36)
                .frame(maxWidth: 760)
            }
        }
        .onAppear { UNStatus.check { notif = $0 } }
    }

    private func go(_ s: Int) { withAnimation(Theme.spring) { step = s } }

    private func finish() {
        model.settings.onboarded = true
        withAnimation { model.showOnboarding = false }
    }

    private var welcome: some View {
        VStack(spacing: 28) {
            AppIconImage()
                .frame(width: 132, height: 132)
                .shadow(color: Color.hex(0x6B4CE6).opacity(0.35), radius: 24, y: 12)
            VStack(spacing: 10) {
                Text("Welcome to Orbit").font(.outfit(44, .semibold)).tracking(-0.8).foregroundStyle(Theme.ink)
                Text("Your phone, in orbit around your Mac.\nClipboard, notifications, files, media and more — end-to-end encrypted.")
                    .type(.body).foregroundStyle(Theme.inkMuted).multilineTextAlignment(.center)
            }
            HStack(spacing: 28) {
                feature("doc.on.clipboard", "Clipboard")
                feature("bell", "Notifications")
                feature("paperplane", "Files")
                feature("play.circle", "Media")
                feature("iphone.gen3", "Screen")
                feature("cursorarrow.rays", "Remote")
            }
            .padding(.top, 6)
        }
    }

    private func feature(_ icon: String, _ t: String) -> some View {
        VStack(spacing: 8) {
            Image(systemName: icon).font(.system(size: 22, weight: .light)).foregroundStyle(Theme.primary).frame(height: 28)
            Text(t).type(.label).foregroundStyle(Theme.inkMuted)
        }
    }

    private func name(_ binding: Binding<String>) -> some View {
        VStack(spacing: 20) {
            Image(systemName: model.battery.hasBattery ? "laptopcomputer" : "desktopcomputer").font(.system(size: 64, weight: .ultraLight))
                .foregroundStyle(Theme.primary)
            Text("Name this Mac").type(.display).foregroundStyle(Theme.ink)
            Text("This is how it appears on your phone.").type(.body).foregroundStyle(Theme.inkMuted)
            TextField("", text: binding, prompt: Text("Name").foregroundStyle(Theme.inkFaint))
                .textFieldStyle(.plain)
                .font(.outfit(24, .semibold))
                .multilineTextAlignment(.center)
                .frame(width: 420, height: 56)
                .overlay(alignment: .bottom) { Capsule().fill(Theme.primary).frame(height: 2) }
        }
    }

    private var permissions: some View {
        VStack(spacing: 18) {
            Text("A few permissions").type(.display).foregroundStyle(Theme.ink)
            Text("Grant what you need. You can change these any time in Settings.").type(.body).foregroundStyle(Theme.inkMuted)
            RowStack(inset: 42) {
                PermissionRow(icon: "bell.badge", title: "Notifications", detail: "Mirror phone notifications, pings and incoming files", granted: notif) {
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
            .frame(width: 600)
            .padding(.top, 8)
        }
        // Refresh grants while this step is shown (stops with the view).
        .onReceive(Timer.publish(every: 2, tolerance: 0.5, on: .main, in: .common).autoconnect()) { _ in
            model.input.refreshTrust()
            model.screen.refreshPermission()
            model.bluetooth.authorization = CBManager.authorization
        }
    }

    private var done: some View {
        VStack(spacing: 22) {
            Image(systemName: "checkmark.circle").font(.system(size: 72, weight: .ultraLight)).foregroundStyle(Theme.success)
                .symbolEffect(.bounce, options: .nonRepeating)
            Text("You're all set").type(.display).foregroundStyle(Theme.ink)
            Text("Open Orbit on your phone. It'll show up on Home — or scan the pairing QR.")
                .type(.body).foregroundStyle(Theme.inkMuted).multilineTextAlignment(.center)
            Button { finish(); model.openQR() } label: { Label("Show pairing QR now", systemImage: "qrcode") }
                .buttonStyle(.pill(.secondary))
        }
    }
}

import AppKit
import CoreImage
import CoreImage.CIFilterBuiltins
import OrbitCore
import SwiftUI

/// Dimmed modal backdrop.
struct ModalBackdrop<Content: View>: View {
    var onDismiss: (() -> Void)?
    @ViewBuilder let content: Content
    var body: some View {
        ZStack {
            Rectangle().fill(Color.dyn(NSColor(hex: 0x1E2B55, alpha: 0.28), NSColor(white: 0, alpha: 0.55))).ignoresSafeArea()
                .onTapGesture { onDismiss?() }
            content
        }
    }
}

// MARK: - Numeric comparison

struct PairPromptOverlay: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        if let r = model.pairRequest {
            ModalBackdrop {
                VStack(spacing: 0) {
                    VStack(spacing: 10) {
                        Image(systemName: r.device.symbol).font(.system(size: 40, weight: .ultraLight)).foregroundStyle(Theme.primary)
                            .padding(.bottom, 6)
                        Text(r.incoming ? "\(r.device.name) wants to pair" : "Pairing with \(r.device.name)").type(.title1).foregroundStyle(Theme.ink)
                        Text(r.incoming ? "Make sure this code matches the one on \(r.device.name)." : "Confirm this code on \(r.device.name).")
                            .type(.body).foregroundStyle(Theme.inkMuted)
                    }
                    SASDigits(sas: r.sas).padding(.vertical, 30)
                    Group {
                        if r.incoming {
                            HStack(spacing: 10) {
                                Button { model.rejectPairing() } label: { Text("Doesn't match").frame(width: 130) }
                                    .buttonStyle(.pill(.secondary))
                                    .keyboardShortcut(.cancelAction)
                                Button { model.acceptPairing() } label: { Label("Pair", systemImage: "checkmark").frame(width: 130) }
                                    .buttonStyle(.pill(.primary))
                                    .keyboardShortcut(.defaultAction)
                            }
                        } else {
                            HStack(spacing: 12) {
                                ProgressView().controlSize(.small)
                                Text("Waiting for confirmation…").type(.label).foregroundStyle(Theme.inkMuted)
                                Button("Cancel") { model.rejectPairing() }.buttonStyle(.pill(.secondary, compact: true)).keyboardShortcut(.cancelAction)
                            }
                        }
                    }
                    HStack(spacing: 6) {
                        Image(systemName: "lock").font(.system(size: 10, weight: .semibold))
                        Text("End-to-end encrypted · X25519 + ChaCha20-Poly1305")
                    }
                    .type(.small).foregroundStyle(Theme.inkMuted).padding(.top, 22)
                }
                .padding(.horizontal, 36).padding(.vertical, 34)
                .frame(width: 520)
                .floatingPanel()
            }
        }
    }
}

/// The 6-digit code as large numerals over hairline underlines (two groups of three).
struct SASDigits: View {
    let sas: String
    @State private var shown = 0

    var body: some View {
        let digits = Array(sas)
        HStack(spacing: 10) {
            ForEach(Array(digits.enumerated()), id: \.offset) { i, ch in
                VStack(spacing: 6) {
                    Text(String(ch)).font(.outfit(46, .semibold)).foregroundStyle(Theme.ink).monospacedDigit()
                    Capsule().fill(Theme.primary).frame(width: 34, height: 3)
                }
                .frame(width: 44)
                .scaleEffect(i < shown ? 1 : 0.7)
                .opacity(i < shown ? 1 : 0)
                if i == 2 { Spacer().frame(width: 14) }
            }
        }
        .onAppear {
            for i in 0..<digits.count {
                withAnimation(Theme.spring.delay(Double(i) * 0.06)) { shown = i + 1 }
            }
        }
    }
}

// MARK: - QR

enum QR {
    @MainActor private static let context = CIContext()

    @MainActor static func image(_ text: String) -> NSImage? {
        let f = CIFilter.qrCodeGenerator()
        f.message = Data(text.utf8)
        f.correctionLevel = "Q"
        guard let out = f.outputImage else { return nil }
        // Dark navy modules on white (standard polarity, scanner-friendly).
        let colored = out.applyingFilter("CIFalseColor", parameters: [
            "inputColor0": CIColor(red: 0.04, green: 0.04, blue: 0.10),
            "inputColor1": CIColor(red: 1, green: 1, blue: 1),
        ])
        guard let cg = context.createCGImage(colored, from: colored.extent) else { return nil }
        return NSImage(cgImage: cg, size: NSSize(width: colored.extent.width, height: colored.extent.height))
    }
}

struct QRPairingOverlay: View {
    @Environment(AppModel.self) private var model
    @State private var copied = false

    var body: some View {
        ModalBackdrop(onDismiss: { model.closeQR() }) {
            HStack(spacing: 0) {
                // The code itself (white quiet zone so it scans in dark mode too).
                ZStack {
                    if let uri = model.qrUri, let img = QR.image(uri) {
                        Image(nsImage: img).interpolation(.none).resizable().frame(width: 260, height: 260)
                            .padding(16)
                            .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(Color.white))
                            .id(uri)
                            .transition(.opacity.combined(with: .scale(scale: 0.9)))
                        AppIconImage()
                            .frame(width: 48, height: 48)
                            .padding(4)
                            .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Color.white))
                    } else if let err = model.qrError {
                        Text(err).type(.body).foregroundStyle(Theme.danger).multilineTextAlignment(.center).frame(width: 260)
                    } else {
                        ProgressView()
                    }
                }
                .frame(width: 292, height: 292)
                .animation(Theme.spring, value: model.qrUri)
                .padding(32)

                Hairline(vertical: true).frame(height: 292)

                VStack(alignment: .leading, spacing: 14) {
                    Text("Pair a device").type(.label).foregroundStyle(Theme.primary)
                    Text("Scan with Orbit\non your phone").type(.display).foregroundStyle(Theme.ink)
                    VStack(alignment: .leading, spacing: 10) {
                        step(1, "Open Orbit on Android or Windows")
                        step(2, "Tap “Scan QR” and point it here")
                        step(3, "Pairing completes automatically")
                    }
                    .padding(.top, 4)
                    Text("Works across networks via LAN, Tailscale or the relay. The code changes after every pairing.")
                        .type(.caption).foregroundStyle(Theme.inkMuted).frame(width: 300, alignment: .leading)
                    HStack(spacing: 8) {
                        CircleButton(icon: "arrow.triangle.2.circlepath", size: 36, help: "New code") { model.rotateQR() }
                        Button {
                            if let u = model.qrUri {
                                NSPasteboard.general.clearContents()
                                NSPasteboard.general.setString(u, forType: .string)
                                copied = true
                            }
                        } label: { Label(copied ? "Copied" : "Copy link", systemImage: copied ? "checkmark" : "doc.on.doc") }
                            .buttonStyle(.pill(.secondary))
                        Button("Done") { model.closeQR() }
                            .buttonStyle(.pill(.primary))
                            .keyboardShortcut(.cancelAction)
                    }
                    .padding(.top, 6)
                }
                .padding(.horizontal, 36).padding(.vertical, 32)
            }
            .floatingPanel()
        }
    }

    private func step(_ n: Int, _ text: String) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 12) {
            Text("\(n)").font(.outfit(15, .semibold)).foregroundStyle(Theme.primary).frame(width: 14, alignment: .leading)
            Text(text).type(.body).foregroundStyle(Theme.ink)
        }
    }
}

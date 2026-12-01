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
                    VStack(spacing: 12) {
                        HStack {
                            StatusChip(text: r.incoming ? "Pair request" : "Pairing", icon: "link")
                            Spacer()
                            StatusChip(text: "End-to-end encrypted", icon: "lock", kind: .onPrimary, compact: true)
                        }
                        IconCircle(icon: r.device.symbol, size: 76, fill: .white, tint: Theme.onPrimaryIcon).padding(.top, 8)
                        Text(r.incoming ? "\(r.device.name) wants to pair" : "Pairing with \(r.device.name)").type(.title1).foregroundStyle(.white)
                        Text(r.incoming ? "Make sure this code matches the one on \(r.device.name)." : "Confirm this code on \(r.device.name).")
                            .type(.body).foregroundStyle(.white.opacity(0.75))
                    }
                    .padding(.bottom, 18)
                    SASDigits(sas: r.sas)
                        .padding(14)
                        .background(RoundedRectangle(cornerRadius: Theme.rLG, style: .continuous).fill(Theme.primarySoft))
                    Group {
                        if r.incoming {
                            HStack(spacing: 10) {
                                Button { model.rejectPairing() } label: { Text("Doesn't match").frame(width: 140) }
                                    .buttonStyle(.pill(.accent))
                                    .keyboardShortcut(.cancelAction)
                                Button { model.acceptPairing() } label: { Label("Pair", systemImage: "checkmark").frame(width: 140) }
                                    .buttonStyle(.pill(.onPrimary))
                                    .keyboardShortcut(.defaultAction)
                            }
                        } else {
                            HStack(spacing: 12) {
                                ProgressView().controlSize(.small).tint(.white)
                                Text("Waiting for confirmation…").type(.label).foregroundStyle(.white.opacity(0.85))
                                Button("Cancel") { model.rejectPairing() }.buttonStyle(.pill(.onPrimary, compact: true)).keyboardShortcut(.cancelAction)
                            }
                        }
                    }
                    .padding(.top, 20)
                    Text("X25519 + ChaCha20-Poly1305").type(.small).foregroundStyle(.white.opacity(0.5)).padding(.top, 14)
                }
                .padding(28)
                .frame(width: 520)
                .background(RoundedRectangle(cornerRadius: Theme.rXL, style: .continuous).fill(Theme.primary))
                .shadow(color: .black.opacity(0.2), radius: 40, y: 20)
            }
        }
    }
}

/// The 6-digit code in DayPill-style boxes.
struct SASDigits: View {
    let sas: String
    @State private var shown = 0

    var body: some View {
        let digits = Array(sas)
        HStack(spacing: 8) {
            ForEach(Array(digits.enumerated()), id: \.offset) { i, ch in
                VStack(spacing: 4) {
                    Text("\(i + 1)").font(.outfit(11, .regular)).foregroundStyle(Theme.onPrimaryIcon.opacity(0.45))
                    Text(String(ch)).font(.outfit(32, .semibold)).foregroundStyle(Theme.onPrimaryIcon)
                }
                .frame(width: 56, height: 84)
                .background(Capsule().fill(Color.white))
                .scaleEffect(i < shown ? 1 : 0.7)
                .opacity(i < shown ? 1 : 0)
                if i == 2 { Spacer().frame(width: 8) }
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
                // Hero side: QR on a white card.
                ZStack {
                    RoundedRectangle(cornerRadius: Theme.rLG, style: .continuous).fill(Color.white).frame(width: 330, height: 330)
                    if let uri = model.qrUri, let img = QR.image(uri) {
                        Image(nsImage: img).interpolation(.none).resizable().frame(width: 280, height: 280)
                            .id(uri)
                            .transition(.opacity.combined(with: .scale(scale: 0.9)))
                        AppIconImage()
                            .frame(width: 52, height: 52)
                            .padding(4)
                            .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(Color.white))
                    } else if let err = model.qrError {
                        Text(err).type(.body).foregroundStyle(Theme.danger).multilineTextAlignment(.center).frame(width: 260)
                    } else {
                        ProgressView()
                    }
                }
                .animation(Theme.spring, value: model.qrUri)
                .padding(26)
                .background(RoundedRectangle(cornerRadius: Theme.rXL, style: .continuous).fill(Theme.primary))

                VStack(alignment: .leading, spacing: 14) {
                    StatusChip(text: "Pair a device", icon: "qrcode")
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
                        CircleButton(icon: "arrow.triangle.2.circlepath", size: 44, kind: .sunken, help: "New code") { model.rotateQR() }
                        Button {
                            if let u = model.qrUri {
                                NSPasteboard.general.clearContents()
                                NSPasteboard.general.setString(u, forType: .string)
                                copied = true
                            }
                        } label: { Label(copied ? "Copied" : "Copy link", systemImage: copied ? "checkmark" : "doc.on.doc") }
                            .buttonStyle(.pill(.sunken))
                        Button("Done") { model.closeQR() }
                            .buttonStyle(.pill(.primary))
                            .keyboardShortcut(.cancelAction)
                    }
                    .padding(.top, 6)
                }
                .padding(.horizontal, 32)
            }
            .padding(14)
            .background(RoundedRectangle(cornerRadius: Theme.rXL + 8, style: .continuous).fill(Theme.surface))
            .shadow(color: .black.opacity(0.2), radius: 40, y: 20)
        }
    }

    private func step(_ n: Int, _ text: String) -> some View {
        HStack(spacing: 12) {
            Text("\(n)").font(.outfit(13, .semibold))
                .frame(width: 28, height: 28).background(Circle().fill(Theme.accent)).foregroundStyle(Theme.accentInk)
            Text(text).type(.body).foregroundStyle(Theme.ink)
        }
    }
}

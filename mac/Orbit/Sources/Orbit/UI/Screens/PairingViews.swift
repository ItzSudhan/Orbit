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
            Rectangle().fill(Color.dyn(NSColor(hex: 0x1C2140, alpha: 0.22), NSColor(white: 0, alpha: 0.55))).ignoresSafeArea()
                .onTapGesture { onDismiss?() }
            content
        }
    }
}

// MARK: - Numeric comparison

struct PairPromptOverlay: View {
    @Environment(AppModel.self) private var model
    @State private var appeared = false

    var body: some View {
        if let r = model.pairRequest {
            ModalBackdrop {
                VStack(spacing: 22) {
                    ZStack {
                        Circle().fill(Theme.cyan.opacity(0.15)).frame(width: 84, height: 84)
                        Image(systemName: r.device.symbol).font(.system(size: 34)).foregroundStyle(Color.fg)
                    }
                    .glow(Theme.cyan, radius: 16)
                    .symbolEffect(.bounce, value: appeared)
                    VStack(spacing: 6) {
                        Text(r.incoming ? "\(r.device.name) wants to pair" : "Pairing with \(r.device.name)")
                            .font(.system(size: 22, weight: .bold))
                        Text(r.incoming ? "Make sure this code matches the one on \(r.device.name)." : "Confirm this code on \(r.device.name).")
                            .font(.system(size: 13)).foregroundStyle(Color.fg.opacity(0.6))
                    }
                    SASDigits(sas: r.sas)
                    if r.incoming {
                        HStack(spacing: 12) {
                            Button { model.rejectPairing() } label: { Text("Doesn't match").frame(width: 140) }
                                .buttonStyle(OrbitButtonStyle(tint: Theme.red))
                                .keyboardShortcut(.cancelAction)
                            Button { model.acceptPairing() } label: { Label("Pair", systemImage: "checkmark").frame(width: 140) }
                                .buttonStyle(OrbitButtonStyle(tint: Theme.mint, prominent: true))
                                .keyboardShortcut(.defaultAction)
                        }
                    } else {
                        HStack(spacing: 10) {
                            ProgressView().controlSize(.small)
                            Text("Waiting for confirmation…").font(.system(size: 12)).foregroundStyle(Color.fg.opacity(0.6))
                        }
                        Button("Cancel") { model.rejectPairing() }.buttonStyle(OrbitButtonStyle()).keyboardShortcut(.cancelAction)
                    }
                    Label("End-to-end encrypted · X25519 + ChaCha20-Poly1305", systemImage: "lock.fill")
                        .font(.system(size: 10, weight: .medium)).foregroundStyle(Color.fg.opacity(0.35))
                }
                .padding(36)
                .frame(width: 480)
                .glass(32, highlight: Theme.cyan)
            }
            .onAppear { appeared = true }
        }
    }
}

struct SASDigits: View {
    let sas: String
    @State private var shown = 0

    var body: some View {
        let digits = Array(sas)
        HStack(spacing: 8) {
            ForEach(Array(digits.enumerated()), id: \.offset) { i, ch in
                Text(String(ch))
                    .font(.system(size: 40, weight: .bold, design: .monospaced))
                    .foregroundStyle(LinearGradient(colors: [Color.fg, Theme.periwinkle], startPoint: .top, endPoint: .bottom))
                    .frame(width: 50, height: 66)
                    .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Color.fg.opacity(0.07)))
                    .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).strokeBorder(Theme.cyan.opacity(0.35)))
                    .glow(Theme.cyan, radius: 6, active: i < shown)
                    .scaleEffect(i < shown ? 1 : 0.6)
                    .opacity(i < shown ? 1 : 0)
                    .rotation3DEffect(.degrees(i < shown ? 0 : 80), axis: (x: 1, y: 0, z: 0))
                if i == 2 { Spacer().frame(width: 10) }
            }
        }
        .onAppear {
            for i in 0..<digits.count {
                withAnimation(.spring(response: 0.45, dampingFraction: 0.6).delay(Double(i) * 0.07)) { shown = i + 1 }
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
            HStack(spacing: 34) {
                ZStack {
                    TimelineView(.animation(minimumInterval: 1 / 30)) { ctx in
                        let t = ctx.date.timeIntervalSinceReferenceDate
                        RoundedRectangle(cornerRadius: 30, style: .continuous)
                            .strokeBorder(AngularGradient(colors: [Theme.cyan, Theme.violet, Theme.pink, Theme.amber, Theme.cyan], center: .center, angle: .radians(t * 0.9)), lineWidth: 4)
                            .blur(radius: 1)
                            .glow(Theme.violet, radius: 14)
                    }
                    .frame(width: 330, height: 330)
                    if let uri = model.qrUri, let img = QR.image(uri) {
                        Image(nsImage: img)
                            .interpolation(.none)
                            .resizable()
                            .frame(width: 290, height: 290)
                            .clipShape(RoundedRectangle(cornerRadius: 14))
                            .id(uri)
                            .transition(.asymmetric(insertion: .scale(scale: 0.6).combined(with: .opacity), removal: .opacity))
                        OrbitLogo().frame(width: 48, height: 48)
                            .background(Circle().fill(Theme.ink).frame(width: 58, height: 58))
                    } else if let err = model.qrError {
                        Text(err).font(.callout).foregroundStyle(Theme.red).multilineTextAlignment(.center).frame(width: 260)
                    } else {
                        ProgressView()
                    }
                }
                .animation(.spring(response: 0.55, dampingFraction: 0.7), value: model.qrUri)

                VStack(alignment: .leading, spacing: 14) {
                    Text("PAIR A PHONE").font(.system(size: 11, weight: .bold)).tracking(2).foregroundStyle(Theme.accent)
                    Text("Scan with Orbit\non your phone").font(.system(size: 30, weight: .bold))
                    VStack(alignment: .leading, spacing: 8) {
                        step(1, "Open Orbit on Android")
                        step(2, "Tap “Scan QR” and point it here")
                        step(3, "Pairing completes automatically")
                    }
                    Text("Works across networks via LAN, Tailscale or the relay. The code changes after every pairing.")
                        .font(.system(size: 11)).foregroundStyle(Color.fg.opacity(0.45)).frame(width: 280, alignment: .leading)
                    HStack(spacing: 8) {
                        Button { model.rotateQR() } label: { Label("New code", systemImage: "arrow.triangle.2.circlepath") }
                            .buttonStyle(OrbitButtonStyle())
                        Button {
                            if let u = model.qrUri {
                                NSPasteboard.general.clearContents()
                                NSPasteboard.general.setString(u, forType: .string)
                                copied = true
                            }
                        } label: { Label(copied ? "Copied" : "Copy link", systemImage: copied ? "checkmark" : "doc.on.doc") }
                            .buttonStyle(OrbitButtonStyle())
                        Button("Done") { model.closeQR() }
                            .buttonStyle(OrbitButtonStyle(tint: Theme.cyan, prominent: true))
                            .keyboardShortcut(.cancelAction)
                    }
                    .padding(.top, 6)
                }
            }
            .padding(36)
            .glass(34, highlight: Theme.violet)
        }
    }

    private func step(_ n: Int, _ text: String) -> some View {
        HStack(spacing: 10) {
            Text("\(n)").font(.system(size: 12, weight: .bold))
                .frame(width: 22, height: 22).background(Circle().fill(Theme.cyan.opacity(0.2))).foregroundStyle(Theme.cyan)
            Text(text).font(.system(size: 13, weight: .medium)).foregroundStyle(Color.fg.opacity(0.8))
        }
    }
}

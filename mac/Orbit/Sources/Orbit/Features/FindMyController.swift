import AppKit
import Observation
import SwiftUI

/// The phone rang the Mac (`findmyphone`): loud looping sound at full volume + a full-screen-ish
/// alert until the user stops it (or `findmyphone.stop` arrives).
@MainActor @Observable
final class FindMyController {
    @ObservationIgnored weak var model: AppModel?
    var ringingFrom: String?

    @ObservationIgnored private var sound: NSSound?
    @ObservationIgnored private var panel: NSPanel?
    @ObservationIgnored private var savedVolume: Int32?
    @ObservationIgnored private var beatTimer: Timer?

    func ring(from name: String, deviceId: String) {
        Log.info("findmyphone from \(name): ringing")
        ringingFrom = name
        // Max out volume (restored on stop).
        DispatchQueue.global().async {
            let v = MediaController.run("output volume of (get volume settings)")?.int32Value
            MediaController.run("set volume without output muted")
            MediaController.run("set volume output volume 100")
            DispatchQueue.main.async { MainActor.assumeIsolated { if self.savedVolume == nil { self.savedVolume = v } } }
        }
        if sound == nil {
            let s = NSSound(named: "Sosumi") ?? NSSound(named: "Glass")
            s?.loops = true
            s?.volume = 1
            s?.play()
            sound = s
        }
        // Re-trigger in case the loop gets interrupted.
        beatTimer?.invalidate()
        beatTimer = Timer.scheduledTimer(withTimeInterval: 3, repeats: true) { [weak self] _ in
            MainActor.assumeIsolated { if self?.sound?.isPlaying == false { self?.sound?.play() } }
        }
        showPanel(name: name)
        NSApp.requestUserAttention(.criticalRequest)
    }

    func stop() {
        guard ringingFrom != nil else { return }
        Log.info("findmyphone stopped")
        ringingFrom = nil
        sound?.stop()
        sound = nil
        beatTimer?.invalidate()
        beatTimer = nil
        panel?.orderOut(nil)
        panel = nil
        if let v = savedVolume {
            savedVolume = nil
            DispatchQueue.global().async { MediaController.run("set volume output volume \(v)") }
        }
    }

    private func showPanel(name: String) {
        if panel != nil { return }
        guard let screen = NSScreen.main ?? NSScreen.screens.first else { return }
        let p = NSPanel(contentRect: screen.frame, styleMask: [.borderless, .nonactivatingPanel], backing: .buffered, defer: false)
        p.level = .screenSaver
        p.isOpaque = false
        p.backgroundColor = .clear
        p.hasShadow = false
        p.collectionBehavior = [.canJoinAllSpaces, .fullScreenAuxiliary, .stationary]
        p.ignoresMouseEvents = false
        p.contentView = NSHostingView(rootView: FindMyAlertView(name: name) { [weak self] in self?.stop() })
        p.setFrame(screen.frame, display: true)
        p.orderFrontRegardless()
        p.makeKey()
        panel = p
    }
}

struct FindMyAlertView: View {
    let name: String
    let stop: () -> Void
    @State private var pulse = false

    var body: some View {
        ZStack {
            Rectangle().fill(.black.opacity(0.55)).background(.ultraThinMaterial).ignoresSafeArea()
            TimelineView(.animation(minimumInterval: 1 / 30)) { ctx in
                let t = ctx.date.timeIntervalSinceReferenceDate
                Canvas { g, size in
                    let c = CGPoint(x: size.width / 2, y: size.height / 2 - 40)
                    for i in 0..<5 {
                        let phase = (t * 0.6 + Double(i) / 5).truncatingRemainder(dividingBy: 1)
                        let r = 80 + phase * 420
                        let rect = CGRect(x: c.x - r, y: c.y - r, width: r * 2, height: r * 2)
                        g.stroke(Path(ellipseIn: rect), with: .color(Color(red: 1, green: 0.25, blue: 0.35).opacity((1 - phase) * 0.7)), lineWidth: 3)
                    }
                }
            }
            .ignoresSafeArea()
            VStack(spacing: 28) {
                Image(systemName: "bell.and.waves.left.and.right.fill")
                    .font(.system(size: 96, weight: .bold))
                    .foregroundStyle(.white)
                    .symbolEffect(.wiggle.byLayer, options: .repeat(.continuous))
                    .shadow(color: .red.opacity(0.9), radius: 30)
                    .frame(height: 160)
                VStack(spacing: 8) {
                    Text("Here I am!").font(.system(size: 54, weight: .heavy, design: .rounded)).foregroundStyle(.white)
                    Text("\(name) is looking for this Mac").font(.title2.weight(.medium)).foregroundStyle(.white.opacity(0.8))
                }
                Button(action: stop) {
                    Label("Found it", systemImage: "checkmark.circle.fill")
                        .font(.title2.weight(.bold))
                        .padding(.horizontal, 36).padding(.vertical, 16)
                        .background(Capsule().fill(.white))
                        .foregroundStyle(Color(red: 0.85, green: 0.1, blue: 0.25))
                        .shadow(color: .white.opacity(0.5), radius: pulse ? 30 : 10)
                }
                .buttonStyle(.plain)
                .keyboardShortcut(.defaultAction)
                .scaleEffect(pulse ? 1.06 : 1)
                .animation(.easeInOut(duration: 0.7).repeatForever(autoreverses: true), value: pulse)
            }
            .offset(y: 20)
        }
        .onAppear { pulse = true }
    }
}

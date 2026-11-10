import AppKit
import SwiftUI

struct MediaScreen: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        @Bindable var settings = model.settings
        ScrollView(showsIndicators: false) {
            VStack(alignment: .leading, spacing: 20) {
                SectionHeader(title: "Media", subtitle: "Control your phone's player — and let your phone control this Mac")
                let phones = model.pairedDevices.filter { model.media.phone[$0.id].map { !$0.isEmpty } ?? false }
                if phones.isEmpty {
                    HStack(spacing: 14) {
                        Image(systemName: "iphone.gen3").font(.system(size: 26)).foregroundStyle(Color.fg.opacity(0.4))
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Nothing playing on your phone").font(.system(size: 14, weight: .semibold))
                            Text("Start music on the phone and it shows up here with artwork and controls.").font(.system(size: 12)).foregroundStyle(Color.fg.opacity(0.5))
                        }
                        Spacer()
                        if let d = model.primaryDevice, d.connected {
                            Button("Refresh") { model.send(d.id, "media.request", [:]) }.buttonStyle(OrbitButtonStyle())
                        }
                    }
                    .padding(20)
                    .glass(22)
                } else {
                    ForEach(phones, id: \.id) { d in
                        NowPlayingCard(deviceId: d.id, state: model.media.phone[d.id]!, compact: false)
                    }
                }

                HStack {
                    Text("THIS MAC").font(.system(size: 11, weight: .bold)).tracking(1.5).foregroundStyle(Color.fg.opacity(0.45))
                    Spacer()
                    Toggle(isOn: $settings.shareMacMedia) { Text("Share Music / Spotify with phone").font(.system(size: 12)) }
                        .toggleStyle(.switch).controlSize(.small).tint(Theme.cyan)
                }
                .padding(.top, 6)
                if let mac = model.media.mac {
                    NowPlayingCard(deviceId: nil, state: mac, compact: false)
                } else {
                    HStack(spacing: 14) {
                        Image(systemName: "music.note").font(.system(size: 22)).foregroundStyle(Color.fg.opacity(0.4))
                        Text(model.media.automationDenied
                             ? "Orbit can't read Music/Spotify. Allow Orbit under Privacy & Security → Automation."
                             : "Music or Spotify isn't playing. When they are, your phone can see and control them.")
                            .font(.system(size: 12)).foregroundStyle(Color.fg.opacity(0.55))
                        Spacer()
                    }
                    .padding(18)
                    .glass(20)
                }
            }
            .padding(.horizontal, 30).padding(.top, 10).padding(.bottom, 30)
        }
        .onAppear { model.media.refreshMac { _ in } }
    }
}

struct NowPlayingCard: View {
    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var scheme
    let deviceId: String?      // nil → this Mac
    let state: MediaState
    var compact: Bool

    private func act(_ a: String, _ v: Double? = nil) {
        if let deviceId { model.media.sendAction(deviceId, a, value: v) } else { model.media.macAction(a, value: v) }
    }

    private var artwork: NSImage? { state.artworkJPEG.flatMap { NSImage(data: $0) } }

    var body: some View {
        let art = artwork
        ZStack {
            if let art {
                Image(nsImage: art).resizable().aspectRatio(contentMode: .fill)
                    .blur(radius: 50).saturation(1.4).opacity(scheme == .dark ? 0.55 : 0.18)
                    .frame(maxWidth: .infinity, maxHeight: .infinity).clipped()
            }
            HStack(spacing: compact ? 12 : 22) {
                ZStack {
                    if let art {
                        Image(nsImage: art).resizable().aspectRatio(contentMode: .fill)
                    } else {
                        LinearGradient(colors: [Theme.violet, Theme.pink], startPoint: .topLeading, endPoint: .bottomTrailing)
                        Image(systemName: "music.note").font(.system(size: compact ? 20 : 40)).foregroundStyle(Color.fg.opacity(0.8))
                    }
                }
                .frame(width: compact ? 56 : 150, height: compact ? 56 : 150)
                .clipShape(RoundedRectangle(cornerRadius: compact ? 12 : 22, style: .continuous))
                .shadow(color: Color.cardShadow.opacity(2), radius: 14, y: 6)
                .scaleEffect(state.playing ? 1 : 0.94)
                .animation(.spring(response: 0.5, dampingFraction: 0.6), value: state.playing)

                VStack(alignment: .leading, spacing: compact ? 4 : 8) {
                    HStack(spacing: 6) {
                        sourceBadge
                        Text((state.source.isEmpty ? "Now playing" : state.source).uppercased()).font(.system(size: 10, weight: .bold)).tracking(1)
                        if state.playing {
                            Image(systemName: "waveform").font(.system(size: 10)).symbolEffect(.variableColor.iterative, options: .repeat(.continuous))
                        }
                    }
                    .foregroundStyle(Color.fg.opacity(0.5))
                    Text(state.title.isEmpty ? "Unknown" : state.title)
                        .font(.system(size: compact ? 14 : 22, weight: .bold)).foregroundStyle(Color.fg).lineLimit(1)
                    Text([state.artist, compact ? "" : state.album].filter { !$0.isEmpty }.joined(separator: " — "))
                        .font(.system(size: compact ? 11 : 13, weight: .medium)).foregroundStyle(Color.fg.opacity(0.65)).lineLimit(1)
                    if !compact { Scrubber(state: state) { act("seek", $0) } }
                    HStack(spacing: compact ? 10 : 18) {
                        control("backward.fill", size: compact ? 13 : 18) { act("previous") }
                        control(state.playing ? "pause.fill" : "play.fill", size: compact ? 16 : 26, prominent: true) { act("playpause") }
                        control("forward.fill", size: compact ? 13 : 18) { act("next") }
                        if !compact {
                            Spacer().frame(width: 10)
                            VolumeSlider(value: state.volume) { act("volume", $0) }
                        }
                    }
                    .padding(.top, compact ? 2 : 6)
                }
                Spacer(minLength: 0)
            }
            .padding(compact ? 14 : 24)
        }
        .frame(maxWidth: .infinity)
        .glass(compact ? 20 : 28, highlight: Theme.violet)
    }

    @ViewBuilder private var sourceBadge: some View {
        let spotify = state.source.lowercased().contains("spotify")
        ZStack {
            Circle().fill(spotify ? Color(nsColor: NSColor(hex: 0x1ED760)) : Theme.periwinkle).frame(width: 15, height: 15)
            Image(systemName: spotify ? "waveform" : (deviceId == nil ? "laptopcomputer" : "music.note")).font(.system(size: 7, weight: .black)).foregroundStyle(.white)
        }
    }

    private func control(_ icon: String, size: CGFloat, prominent: Bool = false, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: icon)
                .font(.system(size: size, weight: .bold))
                .contentTransition(.symbolEffect(.replace))
                .frame(width: size * 2.1, height: size * 2.1)
                .background(Circle().fill(prominent ? Color.fg : Color.clear))
                .foregroundStyle(prominent ? Theme.ink : Color.fg.opacity(0.8))
        }
        .buttonStyle(PressableStyle())
    }
}

struct Scrubber: View {
    let state: MediaState
    let seek: (Double) -> Void
    @State private var dragging: Double?

    var body: some View {
        TimelineView(.periodic(from: .now, by: 1)) { ctx in
            let pos = dragging ?? state.position(at: ctx.date)
            let frac = state.durationMs > 0 ? min(1, pos / state.durationMs) : 0
            VStack(spacing: 4) {
                GeometryReader { g in
                    ZStack(alignment: .leading) {
                        Capsule().fill(Color.fg.opacity(0.15))
                        Capsule().fill(LinearGradient(colors: [Theme.cyan, Theme.violet], startPoint: .leading, endPoint: .trailing))
                            .frame(width: max(4, g.size.width * frac))
                            .glow(Theme.cyan, radius: 3)
                    }
                    .contentShape(Rectangle())
                    .gesture(DragGesture(minimumDistance: 0)
                        .onChanged { v in dragging = max(0, min(1, v.location.x / g.size.width)) * state.durationMs }
                        .onEnded { _ in if let d = dragging { seek(d) }; dragging = nil })
                }
                .frame(height: 5)
                HStack {
                    Text(time(pos)); Spacer(); Text(time(state.durationMs))
                }
                .font(.system(size: 10, weight: .medium, design: .monospaced)).foregroundStyle(Color.fg.opacity(0.5))
            }
        }
        .frame(maxWidth: 420)
    }

    private func time(_ ms: Double) -> String {
        let s = Int(ms / 1000)
        return String(format: "%d:%02d", s / 60, s % 60)
    }
}

struct VolumeSlider: View {
    let value: Double
    let set: (Double) -> Void
    @State private var local: Double?

    var body: some View {
        HStack(spacing: 8) {
            Image(systemName: "speaker.fill").font(.system(size: 11)).foregroundStyle(Color.fg.opacity(0.6))
            Slider(value: Binding(get: { local ?? value }, set: { local = $0 }), in: 0...100) { editing in
                if !editing, let l = local { set(l.rounded()); local = nil }
            }
            .tint(Theme.cyan)
            .frame(width: 140)
            Image(systemName: "speaker.wave.3.fill").font(.system(size: 11)).foregroundStyle(Color.fg.opacity(0.6))
        }
    }
}

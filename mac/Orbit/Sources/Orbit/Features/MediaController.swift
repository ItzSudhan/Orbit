import AppKit
import Observation

struct MediaState: Equatable, Sendable {
    var source: String = ""
    var title: String = ""
    var artist: String = ""
    var album: String = ""
    var playing = false
    var positionMs: Double = 0
    var durationMs: Double = 0
    var volume: Double = 0
    var artworkJPEG: Data?
    var receivedAt = Date()

    var isEmpty: Bool { title.isEmpty && artist.isEmpty }
    /// Position extrapolated from `receivedAt` while playing.
    func position(at now: Date) -> Double {
        guard playing else { return positionMs }
        let p = positionMs + now.timeIntervalSince(receivedAt) * 1000
        return durationMs > 0 ? min(p, durationMs) : p
    }
    var trackKey: String { "\(source)|\(title)|\(artist)|\(album)" }

    func body(includeArtwork: Bool) -> [String: Any] {
        var b: [String: Any] = [
            "source": source, "title": title, "artist": artist, "album": album, "playing": playing,
            "position": Int(positionMs), "duration": Int(durationMs), "volume": Int(volume.rounded()),
        ]
        if includeArtwork, let a = artworkJPEG { b["artwork"] = a.base64EncodedString() }
        return b
    }
}

/// - Phone → Mac: `media.state` drives a now-playing card; buttons send `media.action`.
/// - Mac → phone: Music / Spotify are read with AppleScript every 2 s (only when running) and
///   pushed as `media.state` on change or on `media.request`; `media.action` controls them.
@MainActor @Observable
final class MediaController {
    @ObservationIgnored weak var model: AppModel?
    var phone: [String: MediaState] = [:]
    var mac: MediaState?
    var automationDenied = false

    @ObservationIgnored private var timer: Timer?
    @ObservationIgnored private var lastSent: MediaState?
    @ObservationIgnored private var polling = false
    @ObservationIgnored private var artworkCache: (key: String, data: Data?)?
    private nonisolated static let queue = DispatchQueue(label: "dev.orbit.applescript", qos: .utility)

    @ObservationIgnored private var observers: [NSObjectProtocol] = []
    @ObservationIgnored private var pendingTick: DispatchWorkItem?

    /// Event-driven: Music and Spotify post distributed notifications on every play/pause/track
    /// change, and NSWorkspace tells us when they launch or quit. A slow fallback timer (only does
    /// work while a player is running and someone could see it) catches volume/seek changes.
    func start() {
        let dnc = DistributedNotificationCenter.default()
        for name in ["com.apple.Music.playerInfo", "com.spotify.client.PlaybackStateChanged"] {
            observers.append(dnc.addObserver(forName: Notification.Name(name), object: nil, queue: .main) { [weak self] _ in
                MainActor.assumeIsolated { self?.scheduleTick() }
            })
        }
        let ws = NSWorkspace.shared.notificationCenter
        for name in [NSWorkspace.didLaunchApplicationNotification, NSWorkspace.didTerminateApplicationNotification] {
            observers.append(ws.addObserver(forName: name, object: nil, queue: .main) { [weak self] note in
                let id = (note.userInfo?[NSWorkspace.applicationUserInfoKey] as? NSRunningApplication)?.bundleIdentifier
                guard id == "com.apple.Music" || id == "com.spotify.client" else { return }
                MainActor.assumeIsolated { self?.scheduleTick() }
            })
        }
        let t = Timer(timeInterval: 30, repeats: true) { [weak self] _ in
            MainActor.assumeIsolated {
                guard let self, !self.runningPlayers().isEmpty else { return }
                self.tick()
            }
        }
        t.tolerance = 10
        RunLoop.main.add(t, forMode: .common)
        timer = t
    }

    /// Coalesce bursts of player notifications into one AppleScript read.
    private func scheduleTick() {
        pendingTick?.cancel()
        let item = DispatchWorkItem { [weak self] in MainActor.assumeIsolated { self?.tick() } }
        pendingTick = item
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.4, execute: item)
    }

    // MARK: Phone side

    func updatePhoneState(deviceId: String, body: [String: Any]) {
        var s = MediaState()
        s.source = body.str("source") ?? ""
        s.title = body.str("title") ?? ""
        s.artist = body.str("artist") ?? ""
        s.album = body.str("album") ?? ""
        s.playing = body.bool("playing") ?? false
        s.positionMs = body.num("position") ?? 0
        s.durationMs = body.num("duration") ?? 0
        s.volume = body.num("volume") ?? 0
        s.receivedAt = .now
        if let a = body.str("artwork"), let d = Data(base64Encoded: a) {
            s.artworkJPEG = d
        } else if let old = phone[deviceId], old.trackKey == s.trackKey {
            s.artworkJPEG = old.artworkJPEG
        }
        phone[deviceId] = s
    }

    func sendAction(_ deviceId: String, _ action: String, value: Double? = nil) {
        var b: [String: Any] = ["action": action]
        if let value { b["value"] = value }
        model?.send(deviceId, "media.action", b)
        // Optimistic UI.
        if var s = phone[deviceId] {
            switch action {
            case "playpause": s.positionMs = s.position(at: .now); s.receivedAt = .now; s.playing.toggle()
            case "volume": s.volume = value ?? s.volume
            case "seek": s.positionMs = value ?? s.positionMs; s.receivedAt = .now
            default: break
            }
            phone[deviceId] = s
        }
    }

    // MARK: Mac side

    private func tick() {
        guard let model, model.settings.shareMacMedia else { return }
        // Poll while someone could see it: a connected phone or the visible window.
        guard !model.connectedPaired.isEmpty || model.windowVisible else { return }
        refreshMac { [weak self] state in
            guard let self, let model = self.model else { return }
            guard !model.connectedPaired.isEmpty else { return }
            if self.shouldSend(state) {
                let artwork = state.trackKey != self.lastSent?.trackKey || state.artworkJPEG != self.lastSent?.artworkJPEG
                model.broadcast("media.state", state.body(includeArtwork: artwork))
                self.lastSent = state
            }
        }
    }

    private func shouldSend(_ s: MediaState) -> Bool {
        guard let l = lastSent else { return true }
        if l.trackKey != s.trackKey || l.playing != s.playing || abs(l.volume - s.volume) >= 1 || l.artworkJPEG != s.artworkJPEG { return true }
        // A seek: position differs from where it should be by more than 3 s.
        let expected = l.position(at: s.receivedAt)
        return abs(expected - s.positionMs) > 3000
    }

    func answerRequest(from deviceId: String) {
        refreshMac { [weak self] state in
            self?.model?.send(deviceId, "media.state", state.body(includeArtwork: true))
            self?.lastSent = state
        }
    }

    func pushMacStateIfAvailable(to deviceId: String) {
        guard model?.settings.shareMacMedia == true else { return }
        answerRequest(from: deviceId)
    }

    enum Player: String { case music = "Music", spotify = "Spotify" }

    private func runningPlayers() -> [Player] {
        var r: [Player] = []
        if !NSRunningApplication.runningApplications(withBundleIdentifier: "com.apple.Music").isEmpty { r.append(.music) }
        if !NSRunningApplication.runningApplications(withBundleIdentifier: "com.spotify.client").isEmpty { r.append(.spotify) }
        return r
    }

    /// Reads the best Mac player (playing first). Never launches a player that isn't running.
    func refreshMac(_ done: @escaping @MainActor (MediaState) -> Void) {
        guard !polling else { return }
        polling = true
        let players = runningPlayers()
        let cachedArt = artworkCache
        Self.queue.async {
            var best: MediaState?
            for p in players {
                guard let s = Self.read(p) else { continue }
                if best == nil || (s.playing && best?.playing == false) { best = s }
            }
            var state = best ?? MediaState()
            if best == nil { state.volume = Self.systemVolume() ?? 0 }
            if !state.isEmpty {
                if let c = cachedArt, c.key == state.trackKey {
                    state.artworkJPEG = c.data
                } else {
                    state.artworkJPEG = Self.artwork(for: state.source)
                }
            }
            let final = state
            let denied = best == nil && !players.isEmpty
            DispatchQueue.main.async {
                MainActor.assumeIsolated {
                    self.polling = false
                    self.automationDenied = denied
                    if !final.isEmpty { self.artworkCache = (final.trackKey, final.artworkJPEG) }
                    self.mac = final.isEmpty ? nil : final
                    done(final)
                }
            }
        }
    }

    func handleAction(_ body: [String: Any]) {
        let action = body.str("action") ?? ""
        let value = body.num("value")
        Log.info("media.action \(action) \(value.map { "\($0)" } ?? "")")
        let players = runningPlayers()
        let target: Player? = mac.flatMap { Player(rawValue: $0.source) } ?? players.first
        Self.queue.async {
            switch action {
            case "volume":
                if let v = value { Self.run("set volume output volume \(Int(max(0, min(100, v))))") }
            case "seek":
                if let t = target, let v = value { Self.run("tell application \"\(t.rawValue)\" to set player position to \(v / 1000)") }
            default:
                let cmd: String? = switch action {
                case "playpause": "playpause"
                case "play": "play"
                case "pause": "pause"
                case "next": "next track"
                case "previous": "previous track"
                default: nil
                }
                guard let cmd else { return }
                if let t = target {
                    Self.run("tell application \"\(t.rawValue)\" to \(cmd)")
                } else {
                    DispatchQueue.main.async { MediaKeys.post(action) }
                }
            }
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) {
                MainActor.assumeIsolated { self.tick() }
            }
        }
    }

    /// Mac media controls from the Orbit UI.
    func macAction(_ action: String, value: Double? = nil) {
        var b: [String: Any] = ["action": action]
        if let value { b["value"] = value }
        handleAction(b)
    }

    // MARK: AppleScript (runs on `queue` only)

    @discardableResult
    nonisolated static func run(_ src: String) -> NSAppleEventDescriptor? {
        var err: NSDictionary?
        let r = NSAppleScript(source: src)?.executeAndReturnError(&err)
        if let err { Log.debug("applescript error: \(err)") }
        return err == nil ? r : nil
    }

    nonisolated static func read(_ p: Player) -> MediaState? {
        let src = """
        tell application "\(p.rawValue)"
          if player state is stopped then return {"", "", "", "stopped", 0, 0}
          set t to current track
          return {name of t, artist of t, album of t, (player state as text), player position, duration of t}
        end tell
        """
        guard let d = run(src), d.numberOfItems >= 6 else { return nil }
        func s(_ i: Int) -> String { d.atIndex(i)?.stringValue ?? "" }
        func n(_ i: Int) -> Double { d.atIndex(i)?.doubleValue ?? Double(d.atIndex(i)?.stringValue ?? "") ?? 0 }
        var m = MediaState()
        m.source = p.rawValue
        m.title = s(1)
        m.artist = s(2)
        m.album = s(3)
        m.playing = s(4) == "playing"
        m.positionMs = n(5) * 1000
        m.durationMs = p == .spotify ? n(6) : n(6) * 1000   // Spotify reports ms, Music seconds
        m.volume = systemVolume() ?? 0
        m.receivedAt = Date()
        return m.isEmpty ? nil : m
    }

    nonisolated static func systemVolume() -> Double? {
        run("output volume of (get volume settings)").map { Double($0.int32Value) }
    }

    nonisolated static func artwork(for source: String) -> Data? {
        var raw: Data?
        if source == Player.music.rawValue {
            raw = run("tell application \"Music\" to get raw data of artwork 1 of current track")?.data
        } else if source == Player.spotify.rawValue,
                  let s = run("tell application \"Spotify\" to artwork url of current track")?.stringValue,
                  let url = URL(string: s) {
            raw = try? Data(contentsOf: url)
        }
        guard let raw, let img = NSImage(data: raw) else { return nil }
        return img.jpegThumbnail(maxSide: 256)
    }
}

extension NSImage {
    /// Downscale to fit `maxSide` and encode as JPEG (thread-safe: draws into a bitmap rep).
    func jpegThumbnail(maxSide: CGFloat, quality: Double = 0.8) -> Data? {
        let s = size
        guard s.width > 0, s.height > 0 else { return nil }
        let scale = min(1, maxSide / max(s.width, s.height))
        let w = Int(s.width * scale), h = Int(s.height * scale)
        guard let rep = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: w, pixelsHigh: h, bitsPerSample: 8,
                                         samplesPerPixel: 4, hasAlpha: true, isPlanar: false,
                                         colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0) else { return nil }
        NSGraphicsContext.saveGraphicsState()
        NSGraphicsContext.current = NSGraphicsContext(bitmapImageRep: rep)
        draw(in: NSRect(x: 0, y: 0, width: w, height: h))
        NSGraphicsContext.restoreGraphicsState()
        return rep.representation(using: .jpeg, properties: [.compressionFactor: quality])
    }
}

/// Hardware media keys (fallback when no scriptable player is running).
enum MediaKeys {
    @MainActor static func post(_ action: String) {
        let key: Int32 = switch action {
        case "next": 17      // NX_KEYTYPE_NEXT
        case "previous": 18  // NX_KEYTYPE_PREVIOUS
        default: 16          // NX_KEYTYPE_PLAY
        }
        for down in [true, false] {
            let flags = NSEvent.ModifierFlags(rawValue: down ? 0xA00 : 0xB00)
            let data1 = Int((key << 16) | ((down ? 0xA : 0xB) << 8))
            let ev = NSEvent.otherEvent(with: .systemDefined, location: .zero, modifierFlags: flags, timestamp: 0,
                                        windowNumber: 0, context: nil, subtype: 8, data1: data1, data2: -1)
            ev?.cgEvent?.post(tap: .cghidEventTap)
        }
    }
}

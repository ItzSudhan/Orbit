import AppKit
import Foundation
import Observation

/// A published Orbit release (from the GitHub Releases API).
struct Release: Identifiable, Equatable, Sendable {
    struct Asset: Equatable, Sendable {
        let name: String
        let url: URL
        let size: Int64
    }

    let tag: String
    /// `tag` without a leading "v".
    let version: String
    let name: String
    let body: String
    let publishedAt: Date?
    let pageURL: URL?
    /// The `*-macOS.dmg` asset, if this release has one.
    let macAsset: Asset?
    var id: String { tag }
}

/// Semantic-ish version comparison: numeric dot components, pre-release / build suffixes ignored,
/// missing components count as 0 ("1.2" == "1.2.0").
enum SemVer {
    static func parts(_ v: String) -> [Int] {
        var s = v.trimmingCharacters(in: .whitespaces)
        if s.hasPrefix("v") || s.hasPrefix("V") { s.removeFirst() }
        let core = s.split(whereSeparator: { $0 == "-" || $0 == "+" }).first.map(String.init) ?? s
        return core.split(separator: ".").map { Int($0.prefix(while: \.isNumber)) ?? 0 }
    }

    static func compare(_ a: String, _ b: String) -> ComparisonResult {
        let x = parts(a), y = parts(b)
        for i in 0..<max(x.count, y.count) {
            let l = i < x.count ? x[i] : 0, r = i < y.count ? y[i] : 0
            if l != r { return l < r ? .orderedAscending : .orderedDescending }
        }
        return .orderedSame
    }

    static func isNewer(_ candidate: String, than current: String) -> Bool { compare(candidate, current) == .orderedDescending }
}

/// Checks GitHub Releases for a newer Orbit and installs it in place.
///
/// Idle cost: one `Timer` (first fire ~15 s after launch, then every 12 h, with generous
/// tolerance). Nothing else polls. Install: download the DMG → verify size → mount read-only →
/// copy Orbit.app out → check bundle id / version / signature → detach → a detached `/bin/sh`
/// helper swaps the bundle once this process exits and relaunches it.
@MainActor @Observable
final class UpdateController {
    enum CheckState: Equatable {
        case idle, checking
        case failed(String)
    }

    enum InstallPhase: Equatable {
        case none
        case downloading(Double)          // 0…1
        case preparing(String)            // verifying / mounting / copying
        case relaunching
        case failed(String)
        /// Couldn't replace the bundle in place; the DMG was opened in Finder instead.
        case manual(String)
    }

    @ObservationIgnored weak var model: AppModel?

    private(set) var checkState: CheckState = .idle
    /// Newest non-draft, non-prerelease release (whether or not it is newer than us).
    private(set) var latest: Release?
    /// Recent releases, newest first (for "What's new").
    private(set) var history: [Release] = []
    private(set) var phase: InstallPhase = .none
    /// The update sheet (release notes + "Update now").
    var showSheet = false

    @ObservationIgnored private var timer: Timer?
    @ObservationIgnored private var downloadTask: URLSessionDownloadTask?
    @ObservationIgnored private var lastHistoryFetch: Date?

    static let repo = "ItzSudhan/Orbit"
    static let interval: TimeInterval = 12 * 3600
    static let firstCheckDelay: TimeInterval = 15

    var currentVersion: String { AppModel.appVersion }

    /// The release to offer, when it is newer than the running app.
    var available: Release? {
        guard let latest, SemVer.isNewer(latest.version, than: currentVersion) else { return nil }
        return latest
    }

    /// Show the Home banner: an update exists and its banner wasn't dismissed.
    var showBanner: Bool {
        guard let a = available, let model else { return false }
        return model.settings.updateDismissedVersion != a.version
    }

    var busy: Bool {
        switch phase {
        case .downloading, .preparing, .relaunching: true
        default: false
        }
    }

    // MARK: Scheduling

    func start() {
        guard let model else { return }
        if model.settings.autoCheckUpdates { schedule() }
    }

    /// (Re)arms the single update timer, or stops it when auto-check is off.
    func setAutoCheck(_ on: Bool) {
        if on { schedule() } else { timer?.invalidate(); timer = nil }
    }

    private func schedule() {
        timer?.invalidate()
        let t = Timer(timeInterval: Self.interval, repeats: true) { [weak self] _ in
            MainActor.assumeIsolated {
                // After the first (launch) fire, let the system coalesce freely.
                self?.timer?.tolerance = 3600
                self?.check(userInitiated: false)
            }
        }
        t.fireDate = Date(timeIntervalSinceNow: Self.firstCheckDelay)
        t.tolerance = 5
        RunLoop.main.add(t, forMode: .common)
        timer = t
    }

    // MARK: Checking

    func check(userInitiated: Bool) {
        guard checkState != .checking else { return }
        checkState = .checking
        Task { await runCheck(userInitiated: userInitiated) }
    }

    /// Loads "What's new" if it hasn't been fetched in the last hour (Settings calls this on appear).
    func loadHistoryIfStale() {
        if let t = lastHistoryFetch, Date().timeIntervalSince(t) < 3600 { return }
        if checkState == .checking { return }
        Task {
            if let h = try? await fetchHistory() { history = h; lastHistoryFetch = Date() }
        }
    }

    private func runCheck(userInitiated: Bool) async {
        do {
            let rel = try await fetchLatest()
            latest = rel
            checkState = .idle
            model?.settings.updateLastChecked = Date()
            Log.info("update check: latest \(rel?.version ?? "none"), running \(currentVersion)")
            if let h = try? await fetchHistory() { history = h; lastHistoryFetch = Date() }
            if let a = available { notifyOnce(a) }
        } catch {
            let msg = Self.describe(error)
            Log.warn("update check failed: \(msg)")
            checkState = .failed(msg)
        }
    }

    private func notifyOnce(_ r: Release) {
        guard let model, model.settings.updateNotifiedVersion != r.version else { return }
        model.settings.updateNotifiedVersion = r.version
        model.notifier.postSimple(id: "update:\(r.version)", title: "Orbit \(r.version) is available",
                                  body: "You have \(currentVersion). Open Orbit to see what's new and update.",
                                  userInfo: ["update": r.version])
    }

    func dismissBanner() {
        if let a = available { model?.settings.updateDismissedVersion = a.version }
    }

    // MARK: GitHub API

    enum UpdateError: LocalizedError {
        case http(Int, String?)
        case noReleases
        case badResponse
        case noAsset
        case verify(String)

        var errorDescription: String? {
            switch self {
            case .http(let c, let m): "HTTP \(c)" + (m.map { ": \($0)" } ?? "")
            case .noReleases: "No releases have been published yet."
            case .badResponse: "GitHub sent an unexpected response."
            case .noAsset: "This release has no macOS download."
            case .verify(let m): m
            }
        }
    }

    private struct GHAsset: Decodable {
        let name: String
        let size: Int64
        let browser_download_url: String
    }

    private struct GHRelease: Decodable {
        let tag_name: String
        let name: String?
        let body: String?
        let draft: Bool?
        let prerelease: Bool?
        let published_at: String?
        let html_url: String?
        let assets: [GHAsset]?

        var release: Release {
            var v = tag_name
            if v.hasPrefix("v") || v.hasPrefix("V") { v.removeFirst() }
            let iso = ISO8601DateFormatter()
            let asset = (assets ?? []).first { $0.name.hasSuffix("-macOS.dmg") }
                .flatMap { a in URL(string: a.browser_download_url).map { Release.Asset(name: a.name, url: $0, size: a.size) } }
            return Release(tag: tag_name, version: v, name: name ?? tag_name,
                           body: (body ?? "").replacingOccurrences(of: "\r\n", with: "\n"),
                           publishedAt: published_at.flatMap { iso.date(from: $0) },
                           pageURL: html_url.flatMap(URL.init(string:)), macAsset: asset)
        }
        var usable: Bool { draft != true && prerelease != true }
    }

    #if DEBUG
    /// Testing: `ORBIT_UPDATE_FEED` = a file path or URL serving a JSON array shaped like
    /// `GET /repos/{repo}/releases`. Both "latest" and the history are derived from it.
    private static var feedOverride: URL? {
        guard let f = ProcessInfo.processInfo.environment["ORBIT_UPDATE_FEED"], !f.isEmpty else { return nil }
        return f.contains("://") ? URL(string: f) : URL(fileURLWithPath: (f as NSString).expandingTildeInPath)
    }
    #endif

    private func fetchLatest() async throws -> Release? {
        #if DEBUG
        if let feed = Self.feedOverride {
            let list = try await fetchList(feed)
            guard let first = list.first else { throw UpdateError.noReleases }
            return first
        }
        #endif
        let data = try await get(URL(string: "https://api.github.com/repos/\(Self.repo)/releases/latest")!, notFound: UpdateError.noReleases)
        guard let r = try? JSONDecoder().decode(GHRelease.self, from: data) else { throw UpdateError.badResponse }
        return r.usable ? r.release : nil
    }

    private func fetchHistory() async throws -> [Release] {
        #if DEBUG
        if let feed = Self.feedOverride { return Array(try await fetchList(feed).prefix(10)) }
        #endif
        return try await fetchList(URL(string: "https://api.github.com/repos/\(Self.repo)/releases?per_page=10")!)
    }

    private func fetchList(_ url: URL) async throws -> [Release] {
        let data = try await get(url, notFound: UpdateError.noReleases)
        guard let list = try? JSONDecoder().decode([GHRelease].self, from: data) else { throw UpdateError.badResponse }
        return list.filter(\.usable).map(\.release)
            .sorted { SemVer.compare($0.version, $1.version) == .orderedDescending }
    }

    private func get(_ url: URL, notFound: Error) async throws -> Data {
        if url.isFileURL { return try Data(contentsOf: url) }
        var req = URLRequest(url: url)
        req.timeoutInterval = 20
        req.cachePolicy = .reloadIgnoringLocalCacheData
        req.setValue("Orbit-Updater", forHTTPHeaderField: "User-Agent")
        req.setValue("application/vnd.github+json", forHTTPHeaderField: "Accept")
        let (data, resp) = try await URLSession.shared.data(for: req)
        let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
        switch code {
        case 200: return data
        case 404: throw notFound
        default:
            let msg = (try? JSONSerialization.jsonObject(with: data) as? [String: Any])?["message"] as? String
            throw UpdateError.http(code, msg)
        }
    }

    /// Calm, user-facing text for a failed check or install.
    static func describe(_ error: Error) -> String {
        if let e = error as? URLError {
            switch e.code {
            case .notConnectedToInternet, .networkConnectionLost, .dataNotAllowed:
                return "You're offline. Orbit will try again later."
            case .timedOut: return "GitHub didn't answer in time. Try again later."
            case .cannotFindHost, .cannotConnectToHost, .dnsLookupFailed:
                return "Couldn't reach GitHub. Check your connection."
            case .cancelled: return "Cancelled."
            default: return e.localizedDescription
            }
        }
        if case UpdateError.http(let code, _) = error, code == 403 || code == 429 {
            return "GitHub's rate limit was reached. Orbit will try again later."
        }
        return error.localizedDescription
    }

    // MARK: Install

    func cancelDownload() {
        downloadTask?.cancel()
        downloadTask = nil
    }

    func resetPhase() { if !busy { phase = .none } }

    func installAvailable() {
        guard let r = available, !busy else { return }
        Task { await install(r) }
    }

    private func install(_ r: Release) async {
        guard let asset = r.macAsset else { phase = .failed(UpdateError.noAsset.localizedDescription); return }
        let fm = FileManager.default
        let work = fm.temporaryDirectory.appendingPathComponent("orbit-update-\(UUID().uuidString.prefix(8))", isDirectory: true)
        do {
            try fm.createDirectory(at: work, withIntermediateDirectories: true)
            Log.info("update: downloading \(asset.url.absoluteString) (\(asset.size) bytes)")

            // 1. Download
            phase = .downloading(0)
            let dmg = work.appendingPathComponent(asset.name)
            try await download(asset.url, to: dmg, expected: asset.size)

            // 2. Size check
            phase = .preparing("Verifying download…")
            let size = (try? fm.attributesOfItem(atPath: dmg.path)[.size] as? NSNumber)?.int64Value ?? -1
            guard size == asset.size else {
                throw UpdateError.verify("The download is incomplete (\(size) of \(asset.size) bytes).")
            }

            // Can we replace ourselves in place?
            let current = URL(fileURLWithPath: Bundle.main.bundlePath)
            let parent = current.deletingLastPathComponent()
            let inPlace = fm.isWritableFile(atPath: parent.path) && fm.isWritableFile(atPath: current.path)
                && !current.path.contains("/AppTranslocation/")
            if !inPlace {
                Log.warn("update: \(current.path) isn't writable; opening the DMG instead")
                let keep = fm.urls(for: .downloadsDirectory, in: .userDomainMask)[0].appendingPathComponent(asset.name)
                try? fm.removeItem(at: keep)
                let shown = (try? fm.moveItem(at: dmg, to: keep)) != nil ? keep : dmg
                NSWorkspace.shared.open(shown)
                phase = .manual("Orbit can't replace itself in \((parent.path as NSString).abbreviatingWithTildeInPath). "
                    + "The new version is open in Finder: quit Orbit, then drag Orbit into Applications.")
                return
            }

            // 3. Mount, copy out, verify, detach
            phase = .preparing("Opening the disk image…")
            let mount = work.appendingPathComponent("mnt", isDirectory: true)
            let staged = work.appendingPathComponent("staged", isDirectory: true)
            try fm.createDirectory(at: mount, withIntermediateDirectories: true)
            try fm.createDirectory(at: staged, withIntermediateDirectories: true)
            try await Self.run("/usr/bin/hdiutil", ["attach", "-nobrowse", "-readonly", "-noautoopen", "-mountpoint", mount.path, dmg.path],
                               fail: "Couldn't open the disk image")
            let newApp: URL
            do {
                phase = .preparing("Copying Orbit…")
                let items = (try? fm.contentsOfDirectory(atPath: mount.path)) ?? []
                guard let name = items.first(where: { $0 == "Orbit.app" }) ?? items.first(where: { $0.hasSuffix(".app") }) else {
                    throw UpdateError.verify("The disk image doesn't contain Orbit.app.")
                }
                newApp = staged.appendingPathComponent("Orbit.app")
                try await Self.run("/usr/bin/ditto", [mount.appendingPathComponent(name).path, newApp.path], fail: "Couldn't copy the new Orbit")
            } catch {
                _ = try? await Self.run("/usr/bin/hdiutil", ["detach", mount.path, "-force"], fail: "")
                throw error
            }
            _ = try? await Self.run("/usr/bin/hdiutil", ["detach", mount.path], fail: "")

            phase = .preparing("Checking the new version…")
            let info = NSDictionary(contentsOf: newApp.appendingPathComponent("Contents/Info.plist"))
            let bid = info?["CFBundleIdentifier"] as? String
            let ver = info?["CFBundleShortVersionString"] as? String ?? ""
            guard bid == Bundle.main.bundleIdentifier else {
                throw UpdateError.verify("The downloaded app isn't Orbit (bundle id \(bid ?? "missing")).")
            }
            guard SemVer.compare(ver, r.version) == .orderedSame, SemVer.isNewer(ver, than: currentVersion) else {
                throw UpdateError.verify("The downloaded app is version \(ver), expected \(r.version).")
            }
            try await Self.run("/usr/bin/codesign", ["--verify", "--deep", "--strict", newApp.path],
                               fail: "The new Orbit's code signature is invalid")

            // 4. Hand over to the helper and quit.
            phase = .relaunching
            try spawnHelper(newApp: newApp, current: current, work: work)
            Log.info("update: \(currentVersion) → \(ver); helper spawned, terminating")
            try? await Task.sleep(for: .milliseconds(600))
            NSApp.terminate(nil)
        } catch {
            try? fm.removeItem(at: work)
            downloadTask = nil
            let msg = Self.describe(error)
            Log.warn("update failed: \(msg)")
            phase = (error as? URLError)?.code == .cancelled ? .none : .failed(msg)
        }
    }

    /// Writes and launches (double-forked, so it outlives us) the swap-and-relaunch script.
    private func spawnHelper(newApp: URL, current: URL, work: URL) throws {
        let script = work.appendingPathComponent("swap.sh")
        let sh = """
        #!/bin/sh
        # Orbit updater helper: wait for the app to quit, swap the bundle, relaunch.
        PID="$1"; OLD="$2"; NEW="$3"; WORK="$4"; shift 4
        i=0
        while kill -0 "$PID" 2>/dev/null; do
          sleep 0.2; i=$((i+1))
          if [ $i -ge 150 ]; then kill -9 "$PID" 2>/dev/null; sleep 0.5; break; fi
        done
        TMP="$OLD.orbit-update"
        rm -rf "$TMP"
        if /usr/bin/ditto "$NEW" "$TMP"; then
          rm -rf "$OLD" && mv "$TMP" "$OLD"
        else
          echo "ditto failed; keeping the old version" >&2
          rm -rf "$TMP"
        fi
        /usr/bin/xattr -cr "$OLD" 2>/dev/null
        /usr/bin/open "$@" "$OLD"
        rm -rf "$WORK"
        """
        try sh.write(to: script, atomically: true, encoding: .utf8)
        // Testing env (ORBIT_*) is carried over to the relaunched app via `open --env`.
        var openArgs: [String] = []
        for (k, v) in ProcessInfo.processInfo.environment where k.hasPrefix("ORBIT_") {
            openArgs += ["--env", "\(k)=\(v)"]
        }
        let log = AppSettings.dataDir.appendingPathComponent("update-helper.log").path
        let quoted = ([script.path, String(ProcessInfo.processInfo.processIdentifier), current.path, newApp.path, work.path] + openArgs)
            .map { "'" + $0.replacingOccurrences(of: "'", with: "'\\''") + "'" }.joined(separator: " ")
        let p = Process()
        p.executableURL = URL(fileURLWithPath: "/bin/sh")
        p.arguments = ["-c", "nohup /bin/sh \(quoted) >'\(log)' 2>&1 </dev/null &"]
        p.standardInput = FileHandle.nullDevice
        p.standardOutput = FileHandle.nullDevice
        p.standardError = FileHandle.nullDevice
        try p.run()
        p.waitUntilExit()
    }

    private func download(_ url: URL, to dest: URL, expected: Int64) async throws {
        let delegate = DownloadDelegate(dest: dest) { [weak self] written, total in
            let t = total > 0 ? total : expected
            let f = t > 0 ? min(1, Double(written) / Double(t)) : 0
            Task { @MainActor in
                guard let self, case .downloading(let old) = self.phase, f - old >= 0.005 || f >= 1 else { return }
                self.phase = .downloading(f)
            }
        }
        let session = URLSession(configuration: .ephemeral, delegate: delegate, delegateQueue: nil)
        var req = URLRequest(url: url)
        req.setValue("Orbit-Updater", forHTTPHeaderField: "User-Agent")
        req.setValue("application/octet-stream", forHTTPHeaderField: "Accept")
        try await withCheckedThrowingContinuation { (c: CheckedContinuation<Void, Error>) in
            delegate.continuation = c
            let task = session.downloadTask(with: req)
            downloadTask = task
            task.resume()
        }
        downloadTask = nil
    }

    /// Runs a tool off the main thread; throws `fail` (+ its output) on a non-zero exit.
    @discardableResult
    private nonisolated static func run(_ tool: String, _ args: [String], fail: String) async throws -> String {
        try await Task.detached {
            let p = Process()
            p.executableURL = URL(fileURLWithPath: tool)
            p.arguments = args
            let pipe = Pipe()
            p.standardOutput = pipe
            p.standardError = pipe
            p.standardInput = FileHandle.nullDevice
            try p.run()
            let out = String(decoding: pipe.fileHandleForReading.readDataToEndOfFile(), as: UTF8.self)
            p.waitUntilExit()
            guard p.terminationStatus == 0 else {
                Log.warn("\(tool) \(args.joined(separator: " ")) → \(p.terminationStatus): \(out)")
                throw UpdateError.verify(fail + ".")
            }
            return out
        }.value
    }
}

/// Download delegate: progress callbacks + moving the file before the system deletes it.
private final class DownloadDelegate: NSObject, URLSessionDownloadDelegate, @unchecked Sendable {
    let dest: URL
    let progress: @Sendable (Int64, Int64) -> Void
    var continuation: CheckedContinuation<Void, Error>?
    private var result: Error?
    private var moved = false

    init(dest: URL, progress: @escaping @Sendable (Int64, Int64) -> Void) {
        self.dest = dest
        self.progress = progress
    }

    func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask, didWriteData bytesWritten: Int64,
                    totalBytesWritten: Int64, totalBytesExpectedToWrite: Int64) {
        progress(totalBytesWritten, totalBytesExpectedToWrite)
    }

    func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask, didFinishDownloadingTo location: URL) {
        let code = (downloadTask.response as? HTTPURLResponse)?.statusCode ?? 200
        guard code == 200 else { result = UpdateController.UpdateError.http(code, "download failed"); return }
        do {
            try? FileManager.default.removeItem(at: dest)
            try FileManager.default.moveItem(at: location, to: dest)
            moved = true
        } catch {
            result = error
        }
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        session.finishTasksAndInvalidate()
        let c = continuation
        continuation = nil
        if let e = error ?? result { c?.resume(throwing: e) }
        else if moved { c?.resume() }
        else { c?.resume(throwing: UpdateController.UpdateError.badResponse) }
    }
}

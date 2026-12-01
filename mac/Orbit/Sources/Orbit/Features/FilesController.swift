import AppKit
import Observation
import OrbitCore
import QuickLookThumbnailing
import UniformTypeIdentifiers

struct RemoteEntry: Identifiable, Hashable {
    var name: String
    var path: String
    var dir: Bool
    var size: UInt64
    var modified: Date?
    var mime: String?
    var id: String { path }
    var isImage: Bool { mime?.hasPrefix("image/") == true || mime?.hasPrefix("video/") == true }
    var symbol: String {
        if dir { return "folder.fill" }
        let m = mime ?? ""
        if m.hasPrefix("image/") { return "photo" }
        if m.hasPrefix("video/") { return "film" }
        if m.hasPrefix("audio/") { return "music.note" }
        if m.contains("pdf") { return "doc.richtext" }
        if m.contains("zip") || m.contains("compressed") { return "doc.zipper" }
        if m.hasPrefix("text/") { return "doc.text" }
        return "doc"
    }
}

/// Browse the phone's files (fs.* requests) and serve this Mac's files to the phone.
@MainActor @Observable
final class FilesController {
    @ObservationIgnored weak var model: AppModel?

    // Phone browser state
    var path: String = ""          // "" = roots
    var entries: [RemoteEntry] = []
    var loading = false
    var error: String?
    var history: [String] = []
    var thumbnails: [String: NSImage] = [:]
    var downloads: [String: String] = [:]     // remote path → local path once received
    var pendingDownloads: Set<String> = []
    @ObservationIgnored private var pending: [String: String] = [:]   // requestId → path
    @ObservationIgnored private var thumbRequested: Set<String> = []
    @ObservationIgnored private var thumbOrder: [String] = []
    @ObservationIgnored private var lastDevice: String?

    // MARK: Phone browser

    func open(_ deviceId: String, path newPath: String, push: Bool = true) {
        if lastDevice != deviceId { thumbnails.removeAll(); thumbRequested.removeAll(); thumbOrder.removeAll(); history.removeAll(); lastDevice = deviceId }
        if push && newPath != path { history.append(path) }
        path = newPath
        loading = true
        error = nil
        let rid = UUID().uuidString
        pending[rid] = newPath
        if newPath.isEmpty {
            model?.send(deviceId, "fs.roots", ["requestId": rid])
        } else {
            model?.send(deviceId, "fs.list", ["requestId": rid, "path": newPath])
        }
    }

    func back(_ deviceId: String) {
        guard let prev = history.popLast() else { return }
        open(deviceId, path: prev, push: false)
    }

    func refresh(_ deviceId: String) { open(deviceId, path: path, push: false) }

    func handleListing(_ b: [String: Any]) {
        let rid = b.str("requestId") ?? ""
        guard let p = pending.removeValue(forKey: rid) ?? (b.str("path") == path ? path : nil), p == path else { return }
        loading = false
        error = b.str("error")
        let raw = (b["entries"] as? [[String: Any]]) ?? []
        entries = raw.map { e in
            RemoteEntry(name: e.str("name") ?? "?", path: e.str("path") ?? "", dir: e.bool("dir") ?? false,
                        size: UInt64(e.num("size") ?? 0), modified: e.num("modified").map { Date(timeIntervalSince1970: $0 / 1000) },
                        mime: e.str("mime"))
        }
        .sorted { ($0.dir ? 0 : 1, $0.name.lowercased()) < ($1.dir ? 0 : 1, $1.name.lowercased()) }
    }

    func wantThumbnail(_ deviceId: String, _ e: RemoteEntry) {
        guard e.isImage, thumbnails[e.path] == nil, !thumbRequested.contains(e.path) else { return }
        thumbRequested.insert(e.path)
        model?.send(deviceId, "fs.thumbnail", ["requestId": UUID().uuidString, "path": e.path, "size": 200])
    }

    func handleThumbnail(_ b: [String: Any]) {
        guard let p = b.str("path"), let s = b.str("jpeg"), let d = Data(base64Encoded: s), let img = NSImage(data: d) else { return }
        thumbnails[p] = img
        thumbOrder.append(p)
        // Keep the cache bounded (≈200 px JPEGs; ~150 is a few screens of tiles).
        while thumbOrder.count > 150 {
            let old = thumbOrder.removeFirst()
            if old != p { thumbnails.removeValue(forKey: old); thumbRequested.remove(old) }
        }
    }

    func download(_ deviceId: String, _ e: RemoteEntry) {
        guard !e.dir else { return }
        pendingDownloads.insert(e.path)
        model?.send(deviceId, "fs.get", ["path": e.path])
        model?.toast("arrow.down.circle.fill", "Downloading \(e.name)…", "from \(model?.deviceName(deviceId) ?? "phone")")
    }

    func upload(_ deviceId: String, urls: [URL]) {
        guard !path.isEmpty, let node = model?.node else {
            model?.toast("folder.badge.questionmark", "Open a folder first", "Uploads go into the folder you're viewing", .warning)
            return
        }
        var n = 0
        for u in urls where u.isFileURL {
            var isDir: ObjCBool = false
            guard FileManager.default.fileExists(atPath: u.path, isDirectory: &isDir), !isDir.boolValue else { continue }
            if (try? node.sendFileWithOptions(deviceId: deviceId, path: u.path, purpose: nil, targetDir: path)) != nil { n += 1 }
        }
        if n > 0 { model?.toast("arrow.up.circle.fill", "Uploading \(n) file(s)", "into \((path as NSString).lastPathComponent)") }
    }

    func pickAndUpload(_ deviceId: String) {
        let p = NSOpenPanel()
        p.allowsMultipleSelection = true
        p.canChooseDirectories = false
        p.prompt = "Upload"
        NSApp.activate()
        if p.runModal() == .OK { upload(deviceId, urls: p.urls) }
    }

    /// Completed incoming transfer with purpose "fs" (a download we asked for).
    func received(_ t: TransferInfo) {
        guard let local = t.path else { return }
        if let remote = pendingDownloads.first(where: { ($0 as NSString).lastPathComponent == t.name || t.name.hasPrefix((($0 as NSString).lastPathComponent as NSString).deletingPathExtension) }) {
            pendingDownloads.remove(remote)
            downloads[remote] = local
        }
    }

    /// Completed outgoing upload → refresh the folder we're in.
    func uploadFinished(_ t: TransferInfo) {
        if let dir = t.targetDir, dir == path, let d = lastDevice { refresh(d) }
    }

    // MARK: Serving this Mac's files

    static var macRoots: [(String, URL)] {
        let fm = FileManager.default
        let home = fm.homeDirectoryForCurrentUser
        return [
            ("Home", home),
            ("Desktop", home.appendingPathComponent("Desktop")),
            ("Documents", home.appendingPathComponent("Documents")),
            ("Downloads", home.appendingPathComponent("Downloads")),
            ("Volumes", URL(fileURLWithPath: "/Volumes")),
        ]
    }

    /// Resolve symlinks / `..` and require the path to be inside an allowed root.
    static func allowed(_ raw: String) -> URL? {
        guard !raw.isEmpty else { return nil }
        let url = URL(fileURLWithPath: (raw as NSString).expandingTildeInPath).standardizedFileURL.resolvingSymlinksInPath()
        let p = url.path
        for (_, root) in macRoots {
            let r = root.standardizedFileURL.resolvingSymlinksInPath().path
            if p == r || p.hasPrefix(r.hasSuffix("/") ? r : r + "/") { return url }
        }
        return nil
    }

    private var serving: Bool { model?.settings.allowFileBrowsing ?? false }

    private func deny(_ deviceId: String, _ type: String, _ b: [String: Any], _ why: String) {
        Log.warn("\(type) denied: \(why)")
        switch type {
        case "fs.thumbnail":
            model?.send(deviceId, "fs.thumbnail.result", ["requestId": b.str("requestId") ?? "", "path": b.str("path") ?? "", "error": why])
        case "fs.get":
            model?.toast("hand.raised.fill", "Blocked a file request", why, .warning)
        default:
            model?.send(deviceId, "fs.listing", ["requestId": b.str("requestId") ?? "", "path": b.str("path") ?? "", "entries": [], "error": why])
        }
    }

    func serve(_ deviceId: String, _ type: String, _ b: [String: Any]) {
        guard serving else { deny(deviceId, type, b, "Browsing this Mac is turned off in Orbit settings"); return }
        let rid = b.str("requestId") ?? ""
        switch type {
        case "fs.roots":
            let entries: [[String: Any]] = Self.macRoots.filter { FileManager.default.fileExists(atPath: $0.1.path) }.map {
                ["name": $0.0, "path": $0.1.path, "dir": true, "size": 0, "modified": Self.modified($0.1)]
            }
            model?.send(deviceId, "fs.listing", ["requestId": rid, "path": "", "entries": entries])
        case "fs.list":
            guard let url = Self.allowed(b.str("path") ?? "") else { deny(deviceId, type, b, "Path is outside the shared folders"); return }
            let path = b.str("path") ?? url.path
            DispatchQueue.global(qos: .userInitiated).async {
                let result = Self.list(url)
                DispatchQueue.main.async {
                    MainActor.assumeIsolated {
                        var body: [String: Any] = ["requestId": rid, "path": path, "entries": result.entries]
                        if let e = result.error { body["error"] = e }
                        self.model?.send(deviceId, "fs.listing", body)
                    }
                }
            }
        case "fs.thumbnail":
            guard let url = Self.allowed(b.str("path") ?? "") else { deny(deviceId, type, b, "Path is outside the shared folders"); return }
            let px = CGFloat(max(32, min(512, b.num("size") ?? 160)))
            let path = b.str("path") ?? url.path
            let req = QLThumbnailGenerator.Request(fileAt: url, size: CGSize(width: px, height: px), scale: 1, representationTypes: .thumbnail)
            QLThumbnailGenerator.shared.generateBestRepresentation(for: req) { rep, err in
                let jpeg = rep.flatMap { NSBitmapImageRep(cgImage: $0.cgImage).representation(using: .jpeg, properties: [.compressionFactor: 0.75]) }
                let msg = err?.localizedDescription
                DispatchQueue.main.async {
                    MainActor.assumeIsolated {
                        var body: [String: Any] = ["requestId": rid, "path": path]
                        if let jpeg { body["jpeg"] = jpeg.base64EncodedString() } else { body["error"] = msg ?? "No thumbnail" }
                        self.model?.send(deviceId, "fs.thumbnail.result", body)
                    }
                }
            }
        case "fs.get":
            guard let url = Self.allowed(b.str("path") ?? "") else { deny(deviceId, type, b, "Path is outside the shared folders"); return }
            var isDir: ObjCBool = false
            guard FileManager.default.fileExists(atPath: url.path, isDirectory: &isDir), !isDir.boolValue else { deny(deviceId, type, b, "Not a file"); return }
            do {
                _ = try model?.node?.sendFileWithOptions(deviceId: deviceId, path: url.path, purpose: "fs", targetDir: nil)
                Log.info("fs.get → sending \(url.path)")
            } catch { Log.warn("fs.get failed: \(describe(error))") }
        default: break
        }
    }

    nonisolated static func modified(_ url: URL) -> Int {
        let d = (try? url.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate
        return Int((d?.timeIntervalSince1970 ?? 0) * 1000)
    }

    nonisolated static func list(_ url: URL) -> (entries: [[String: Any]], error: String?) {
        let keys: [URLResourceKey] = [.isDirectoryKey, .fileSizeKey, .contentModificationDateKey, .contentTypeKey, .isHiddenKey]
        do {
            let items = try FileManager.default.contentsOfDirectory(at: url, includingPropertiesForKeys: keys, options: [.skipsHiddenFiles])
            var out: [[String: Any]] = []
            for item in items.prefix(3000) {
                let v = try? item.resourceValues(forKeys: Set(keys))
                let dir = v?.isDirectory ?? false
                var e: [String: Any] = [
                    "name": item.lastPathComponent, "path": item.path, "dir": dir,
                    "size": v?.fileSize ?? 0,
                    "modified": Int((v?.contentModificationDate?.timeIntervalSince1970 ?? 0) * 1000),
                ]
                if !dir, let mime = v?.contentType?.preferredMIMEType { e["mime"] = mime }
                out.append(e)
            }
            return (out, nil)
        } catch {
            return ([], error.localizedDescription)
        }
    }

    /// A phone upload (incoming transfer with targetDir) finished: move it into that folder if allowed.
    func placeUpload(_ t: TransferInfo) -> String? {
        guard let dir = t.targetDir, let src = t.path, serving, let target = Self.allowed(dir) else { return nil }
        var isDir: ObjCBool = false
        guard FileManager.default.fileExists(atPath: target.path, isDirectory: &isDir), isDir.boolValue else { return nil }
        var dest = target.appendingPathComponent((src as NSString).lastPathComponent)
        var i = 1
        let base = dest.deletingPathExtension().lastPathComponent, ext = dest.pathExtension
        while FileManager.default.fileExists(atPath: dest.path) {
            dest = target.appendingPathComponent(ext.isEmpty ? "\(base) (\(i))" : "\(base) (\(i)).\(ext)")
            i += 1
        }
        do {
            try FileManager.default.moveItem(atPath: src, toPath: dest.path)
            Log.info("upload placed into \(dest.path)")
            return dest.path
        } catch {
            Log.warn("couldn't move upload into \(target.path): \(error.localizedDescription)")
            return nil
        }
    }
}

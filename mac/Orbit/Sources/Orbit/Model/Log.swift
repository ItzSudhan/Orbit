import Foundation
import os

/// App log: os_log (subsystem `dev.orbit.mac`) + a rolling file `orbit.log` in the data dir.
/// Read with `log show --predicate 'subsystem == "dev.orbit.mac"' --last 5m` or `tail -f`.
enum Log {
    private static let logger = Logger(subsystem: "dev.orbit.mac", category: "app")
    private static let queue = DispatchQueue(label: "dev.orbit.log")
    nonisolated(unsafe) private static var handle: FileHandle?
    private static let stamp: DateFormatter = {
        let f = DateFormatter()
        f.dateFormat = "yyyy-MM-dd HH:mm:ss.SSS"
        return f
    }()

    static func setup(dir: URL) {
        queue.sync {
            let url = dir.appendingPathComponent("orbit.log")
            if let attrs = try? FileManager.default.attributesOfItem(atPath: url.path),
               let size = attrs[.size] as? Int, size > 4_000_000 {
                try? FileManager.default.removeItem(at: url.deletingLastPathComponent().appendingPathComponent("orbit.log.1"))
                try? FileManager.default.moveItem(at: url, to: url.deletingLastPathComponent().appendingPathComponent("orbit.log.1"))
            }
            if !FileManager.default.fileExists(atPath: url.path) {
                FileManager.default.createFile(atPath: url.path, contents: nil)
            }
            handle = try? FileHandle(forWritingTo: url)
            _ = try? handle?.seekToEnd()
        }
    }

    static func info(_ msg: String) { write("INFO", msg); logger.info("\(msg, privacy: .public)") }
    static func warn(_ msg: String) { write("WARN", msg); logger.warning("\(msg, privacy: .public)") }
    static func error(_ msg: String) { write("ERROR", msg); logger.error("\(msg, privacy: .public)") }
    static func debug(_ msg: String) { write("DEBUG", msg); logger.debug("\(msg, privacy: .public)") }

    private static func write(_ level: String, _ msg: String) {
        let line = "\(stamp.string(from: Date())) [\(level)] \(msg)\n"
        queue.async { handle?.write(Data(line.utf8)) }
    }
}

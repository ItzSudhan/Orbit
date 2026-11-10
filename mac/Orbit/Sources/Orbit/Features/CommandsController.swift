import AppKit
import Observation

/// Commands the phone can trigger: user shell commands (`/bin/zsh -lc`) + built-ins.
@MainActor @Observable
final class CommandsController {
    @ObservationIgnored weak var model: AppModel?
    var lastRun: (name: String, at: Date, ok: Bool)?

    var listBody: [String: Any] {
        guard let s = model?.settings else { return ["commands": []] }
        var list: [[String: Any]] = s.commands.map { ["id": $0.id, "name": $0.name, "icon": $0.icon] }
        if s.builtinCommandsEnabled {
            list += BuiltinCommand.allCases.map { ["id": $0.rawValue, "name": $0.name, "icon": $0.icon] }
        }
        return ["commands": list]
    }

    func sendList(to deviceId: String) { model?.send(deviceId, "command.list", listBody) }
    func broadcastList() { model?.broadcast("command.list", listBody) }

    func run(id: String, from: String) {
        guard let model else { return }
        if let b = BuiltinCommand(rawValue: id) {
            guard model.settings.builtinCommandsEnabled else { return }
            Log.info("command.run builtin \(id) from \(from)")
            runBuiltin(b)
            lastRun = (b.name, .now, true)
            model.toast(b.icon, b.name, "Triggered by \(from)")
            return
        }
        guard let cmd = model.settings.commands.first(where: { $0.id == id }) else {
            Log.warn("command.run unknown id \(id)")
            return
        }
        Log.info("command.run \(cmd.name): \(cmd.command)")
        model.toast(cmd.icon, "Running \(cmd.name)", "Triggered by \(from)")
        let name = cmd.name
        Self.shell(cmd.command) { status, output in
            self.lastRun = (name, .now, status == 0)
            Log.info("command \(name) exited \(status): \(output.prefix(500))")
            if status != 0 { model.toast("exclamationmark.triangle.fill", "\(name) failed", "exit \(status)", .danger) }
        }
    }

    func runBuiltin(_ b: BuiltinCommand) {
        switch b {
        case .lock: Self.lockScreen()
        case .sleep: Self.shell("pmset sleepnow") { _, _ in }
        case .screensaver: Self.shell("open -a ScreenSaverEngine") { _, _ in }
        case .mute:
            DispatchQueue.global().async {
                MediaController.run("set volume output muted (not (output muted of (get volume settings)))")
            }
        }
    }

    static func shell(_ command: String, done: @escaping @MainActor (Int32, String) -> Void) {
        DispatchQueue.global(qos: .userInitiated).async {
            let p = Process()
            p.executableURL = URL(fileURLWithPath: "/bin/zsh")
            p.arguments = ["-lc", command]
            let pipe = Pipe()
            p.standardOutput = pipe
            p.standardError = pipe
            p.standardInput = FileHandle.nullDevice
            var status: Int32 = -1
            var out = ""
            do {
                try p.run()
                let data = pipe.fileHandleForReading.readDataToEndOfFile()
                p.waitUntilExit()
                status = p.terminationStatus
                out = String(decoding: data, as: UTF8.self)
            } catch {
                out = error.localizedDescription
            }
            let s = status, o = out
            DispatchQueue.main.async { MainActor.assumeIsolated { done(s, o) } }
        }
    }

    /// Lock via the private `SACLockScreenImmediate` (what the  menu uses), falling back to ⌃⌘Q.
    static func lockScreen() {
        typealias Fn = @convention(c) () -> Int32
        if let h = dlopen("/System/Library/PrivateFrameworks/login.framework/Versions/Current/login", RTLD_NOW),
           let sym = dlsym(h, "SACLockScreenImmediate") {
            _ = unsafeBitCast(sym, to: Fn.self)()
            return
        }
        DispatchQueue.global().async {
            MediaController.run("tell application \"System Events\" to keystroke \"q\" using {control down, command down}")
        }
    }
}

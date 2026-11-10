import AppKit
import ApplicationServices
import Carbon.HIToolbox
import Observation

/// Remote mouse/keyboard from the phone (`input.*`) via CGEvent. Needs Accessibility permission.
@MainActor @Observable
final class InputController {
    @ObservationIgnored weak var model: AppModel?
    var trusted = AXIsProcessTrusted()
    var lastEventAt: Date?
    /// Presentation remote: last arrow / page key from the phone.
    var presenterKey: String?
    var presenterAt: Date?

    @ObservationIgnored private var dragging = false
    @ObservationIgnored private var warnedUntrusted = false
    @ObservationIgnored private let source = CGEventSource(stateID: .hidSystemState)

    func refreshTrust() { trusted = AXIsProcessTrusted() }

    /// Shows the system "allow accessibility" prompt (adds Orbit to the list).
    func promptForAccess() {
        let key = "AXTrustedCheckOptionPrompt" as CFString
        trusted = AXIsProcessTrustedWithOptions([key: true] as CFDictionary)
        if !trusted { openAccessibilitySettings() }
    }

    func openAccessibilitySettings() {
        NSWorkspace.shared.open(URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_Accessibility")!)
    }

    func handle(type: String, body: [String: Any]) {
        guard let model, model.settings.remoteInput else { return }
        refreshTrust()
        guard trusted else {
            if !warnedUntrusted {
                warnedUntrusted = true
                model.toast("hand.raised.fill", "Remote input needs Accessibility", "Open Settings → Permissions to allow Orbit", .warning)
                Log.warn("input.* received but Accessibility is not granted")
            }
            return
        }
        lastEventAt = .now
        switch type {
        case "input.move": move(dx: body.num("dx") ?? 0, dy: body.num("dy") ?? 0)
        case "input.click": click(button: body.str("button") ?? "left", count: Int(body.num("count") ?? 1))
        case "input.drag": drag(start: body.str("state") == "start")
        case "input.scroll": scroll(dx: body.num("dx") ?? 0, dy: body.num("dy") ?? 0)
        case "input.text": typeText(body.str("text") ?? "")
        case "input.key":
            let k = body.str("key") ?? ""
            if ["left", "right", "up", "down", "pageup", "pagedown"].contains(k) { presenterKey = k; presenterAt = .now }
            key(k, modifiers: (body["modifiers"] as? [String]) ?? [])
        case "input.pointer": pointer(x: body.num("x") ?? 0.5, y: body.num("y") ?? 0.5)
        default: break
        }
    }

    private var cursor: CGPoint { CGEvent(source: nil)?.location ?? .zero }

    private func clamp(_ p: CGPoint) -> CGPoint {
        // Union of all displays in global (top-left origin) coordinates.
        var maxCount: UInt32 = 0
        CGGetActiveDisplayList(0, nil, &maxCount)
        var ids = [CGDirectDisplayID](repeating: 0, count: Int(maxCount))
        CGGetActiveDisplayList(maxCount, &ids, &maxCount)
        let rects = ids.map { CGDisplayBounds($0) }
        if rects.contains(where: { $0.contains(p) }) { return p }
        // Snap to the nearest display.
        guard let nearest = rects.min(by: { dist($0, p) < dist($1, p) }) else { return p }
        return CGPoint(x: min(max(p.x, nearest.minX), nearest.maxX - 1), y: min(max(p.y, nearest.minY), nearest.maxY - 1))
    }
    private func dist(_ r: CGRect, _ p: CGPoint) -> CGFloat {
        let dx = max(r.minX - p.x, 0, p.x - r.maxX), dy = max(r.minY - p.y, 0, p.y - r.maxY)
        return dx * dx + dy * dy
    }

    private func move(dx: Double, dy: Double) {
        let p = clamp(CGPoint(x: cursor.x + dx, y: cursor.y + dy))
        let type: CGEventType = dragging ? .leftMouseDragged : .mouseMoved
        let e = CGEvent(mouseEventSource: source, mouseType: type, mouseCursorPosition: p, mouseButton: .left)
        e?.setIntegerValueField(.mouseEventDeltaX, value: Int64(dx))
        e?.setIntegerValueField(.mouseEventDeltaY, value: Int64(dy))
        e?.post(tap: .cghidEventTap)
    }

    /// Absolute normalized position on the main display (live-view tap-to-click).
    private func pointer(x: Double, y: Double) {
        let b = CGDisplayBounds(CGMainDisplayID())
        let p = CGPoint(x: b.minX + max(0, min(1, x)) * (b.width - 1), y: b.minY + max(0, min(1, y)) * (b.height - 1))
        let e = CGEvent(mouseEventSource: source, mouseType: dragging ? .leftMouseDragged : .mouseMoved, mouseCursorPosition: p, mouseButton: .left)
        e?.post(tap: .cghidEventTap)
    }

    private func click(button: String, count: Int) {
        let p = cursor
        let (down, up, btn): (CGEventType, CGEventType, CGMouseButton) = switch button {
        case "right": (.rightMouseDown, .rightMouseUp, .right)
        case "middle": (.otherMouseDown, .otherMouseUp, .center)
        default: (.leftMouseDown, .leftMouseUp, .left)
        }
        for i in 1...max(1, min(count, 3)) {
            for t in [down, up] {
                let e = CGEvent(mouseEventSource: source, mouseType: t, mouseCursorPosition: p, mouseButton: btn)
                e?.setIntegerValueField(.mouseEventClickState, value: Int64(i))
                e?.post(tap: .cghidEventTap)
            }
        }
    }

    private func drag(start: Bool) {
        guard start != dragging else { return }
        dragging = start
        let e = CGEvent(mouseEventSource: source, mouseType: start ? .leftMouseDown : .leftMouseUp,
                        mouseCursorPosition: cursor, mouseButton: .left)
        e?.post(tap: .cghidEventTap)
    }

    private func scroll(dx: Double, dy: Double) {
        let e = CGEvent(scrollWheelEvent2Source: source, units: .pixel, wheelCount: 2,
                        wheel1: Int32(dy.rounded()), wheel2: Int32(dx.rounded()), wheel3: 0)
        e?.post(tap: .cghidEventTap)
    }

    private func typeText(_ text: String) {
        // CGEvent carries at most ~20 UTF-16 units per event.
        let units = Array(text.utf16)
        var i = 0
        while i < units.count {
            let chunk = Array(units[i..<min(i + 16, units.count)])
            for down in [true, false] {
                let e = CGEvent(keyboardEventSource: source, virtualKey: 0, keyDown: down)
                chunk.withUnsafeBufferPointer { e?.keyboardSetUnicodeString(stringLength: chunk.count, unicodeString: $0.baseAddress) }
                e?.post(tap: .cghidEventTap)
            }
            i += 16
        }
    }

    private func key(_ key: String, modifiers: [String]) {
        var flags: CGEventFlags = []
        for m in modifiers {
            switch m {
            case "cmd": flags.insert(.maskCommand)
            case "shift": flags.insert(.maskShift)
            case "alt": flags.insert(.maskAlternate)
            case "ctrl": flags.insert(.maskControl)
            default: break
            }
        }
        if let code = Self.namedKeys[key.lowercased()] ?? (key.count == 1 ? Self.charKeys[key.lowercased()] : nil) {
            if key.count == 1, key != key.lowercased() { flags.insert(.maskShift) }
            for down in [true, false] {
                let e = CGEvent(keyboardEventSource: source, virtualKey: CGKeyCode(code), keyDown: down)
                e?.flags = flags
                e?.post(tap: .cghidEventTap)
            }
        } else if key.count == 1 {
            typeText(key)
        }
    }

    static let namedKeys: [String: Int] = [
        "enter": kVK_Return, "return": kVK_Return, "backspace": kVK_Delete, "tab": kVK_Tab, "escape": kVK_Escape,
        "space": kVK_Space, "up": kVK_UpArrow, "down": kVK_DownArrow, "left": kVK_LeftArrow, "right": kVK_RightArrow,
        "home": kVK_Home, "end": kVK_End, "pageup": kVK_PageUp, "pagedown": kVK_PageDown, "delete": kVK_ForwardDelete,
        "f1": kVK_F1, "f2": kVK_F2, "f3": kVK_F3, "f4": kVK_F4, "f5": kVK_F5, "f6": kVK_F6,
        "f7": kVK_F7, "f8": kVK_F8, "f9": kVK_F9, "f10": kVK_F10, "f11": kVK_F11, "f12": kVK_F12,
    ]
    static let charKeys: [String: Int] = [
        "a": kVK_ANSI_A, "b": kVK_ANSI_B, "c": kVK_ANSI_C, "d": kVK_ANSI_D, "e": kVK_ANSI_E, "f": kVK_ANSI_F,
        "g": kVK_ANSI_G, "h": kVK_ANSI_H, "i": kVK_ANSI_I, "j": kVK_ANSI_J, "k": kVK_ANSI_K, "l": kVK_ANSI_L,
        "m": kVK_ANSI_M, "n": kVK_ANSI_N, "o": kVK_ANSI_O, "p": kVK_ANSI_P, "q": kVK_ANSI_Q, "r": kVK_ANSI_R,
        "s": kVK_ANSI_S, "t": kVK_ANSI_T, "u": kVK_ANSI_U, "v": kVK_ANSI_V, "w": kVK_ANSI_W, "x": kVK_ANSI_X,
        "y": kVK_ANSI_Y, "z": kVK_ANSI_Z, "0": kVK_ANSI_0, "1": kVK_ANSI_1, "2": kVK_ANSI_2, "3": kVK_ANSI_3,
        "4": kVK_ANSI_4, "5": kVK_ANSI_5, "6": kVK_ANSI_6, "7": kVK_ANSI_7, "8": kVK_ANSI_8, "9": kVK_ANSI_9,
        "-": kVK_ANSI_Minus, "=": kVK_ANSI_Equal, "[": kVK_ANSI_LeftBracket, "]": kVK_ANSI_RightBracket,
        ";": kVK_ANSI_Semicolon, "'": kVK_ANSI_Quote, ",": kVK_ANSI_Comma, ".": kVK_ANSI_Period,
        "/": kVK_ANSI_Slash, "\\": kVK_ANSI_Backslash, "`": kVK_ANSI_Grave,
    ]
}

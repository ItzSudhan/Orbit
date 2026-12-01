import Foundation
import IOKit.ps
import Observation

/// Mac battery (IOKit power sources). Broadcasts `battery` on change and every 5 minutes.
@MainActor @Observable
final class BatteryController {
    @ObservationIgnored weak var model: AppModel?
    var hasBattery = false
    var level: Int = 100
    var charging = false

    @ObservationIgnored private var runLoopSource: CFRunLoopSource?
    @ObservationIgnored private var timer: Timer?
    @ObservationIgnored private var lastSent: (Int, Bool)?

    init() { read() }

    func start() {
        read()
        let ctx = Unmanaged.passUnretained(self).toOpaque()
        if let src = IOPSNotificationCreateRunLoopSource({ ctx in
            guard let ctx else { return }
            let me = Unmanaged<BatteryController>.fromOpaque(ctx).takeUnretainedValue()
            MainActor.assumeIsolated { me.changed() }
        }, ctx)?.takeRetainedValue() {
            CFRunLoopAddSource(CFRunLoopGetMain(), src, .defaultMode)
            runLoopSource = src
        }
        let t = Timer(timeInterval: 300, repeats: true) { [weak self] _ in
            MainActor.assumeIsolated { self?.lastSent = nil; self?.changed() }
        }
        t.tolerance = 60
        RunLoop.main.add(t, forMode: .common)
        timer = t
    }

    private func changed() {
        read()
        sendIfChanged()
    }

    func read() {
        guard let blob = IOPSCopyPowerSourcesInfo()?.takeRetainedValue(),
              let list = IOPSCopyPowerSourcesList(blob)?.takeRetainedValue() as? [CFTypeRef] else { return }
        for ps in list {
            guard let d = IOPSGetPowerSourceDescription(blob, ps)?.takeUnretainedValue() as? [String: Any],
                  (d[kIOPSTypeKey] as? String) == kIOPSInternalBatteryType else { continue }
            hasBattery = true
            let cur = d[kIOPSCurrentCapacityKey] as? Int ?? 0
            let max = d[kIOPSMaxCapacityKey] as? Int ?? 100
            level = max > 0 ? Int((Double(cur) / Double(max) * 100).rounded()) : cur
            let state = d[kIOPSPowerSourceStateKey] as? String
            charging = (d[kIOPSIsChargingKey] as? Bool ?? false) || (state == kIOPSACPowerValue && level >= 100)
            return
        }
    }

    private func sendIfChanged() {
        guard hasBattery else { return }
        if let l = lastSent, l.0 == level, l.1 == charging { return }
        sendNow()
    }

    func sendNow() {
        guard hasBattery, let node = model?.node else { return }
        if let n = try? node.sendBattery(level: UInt8(clamping: level), charging: charging), n > 0 {
            lastSent = (level, charging)
            Log.debug("battery \(level)% charging=\(charging) → \(n) device(s)")
        }
    }
}

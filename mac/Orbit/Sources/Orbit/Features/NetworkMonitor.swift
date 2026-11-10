import AppKit
import Network

/// Calls `networkChanged()` on path changes (debounced) and on wake from sleep.
@MainActor
final class NetworkMonitor {
    private unowned let model: AppModel
    private let monitor = NWPathMonitor()
    private var pending: DispatchWorkItem?
    private var first = true
    private var lastDesc = ""

    init(model: AppModel) { self.model = model }

    func start() {
        monitor.pathUpdateHandler = { [weak self] path in
            let desc = "\(path.status) \(Set(path.availableInterfaces.map(\.name)).sorted().joined(separator: ","))"
            DispatchQueue.main.async { MainActor.assumeIsolated { self?.changed(desc) } }
        }
        monitor.start(queue: DispatchQueue(label: "dev.orbit.netmon"))
        NSWorkspace.shared.notificationCenter.addObserver(forName: NSWorkspace.didWakeNotification, object: nil, queue: .main) { [weak self] _ in
            MainActor.assumeIsolated { self?.changed("wake") }
        }
    }

    private func changed(_ desc: String) {
        if first { first = false; lastDesc = desc; return } // initial callback
        // NWPathMonitor re-delivers identical paths often (utun churn); only act on real changes.
        if desc != "wake" && desc == lastDesc { return }
        if desc != "wake" { lastDesc = desc }
        pending?.cancel()
        let item = DispatchWorkItem { [weak self] in
            MainActor.assumeIsolated {
                guard let self else { return }
                Log.info("network changed (\(desc)) → networkChanged()")
                self.model.node?.networkChanged()
                self.model.localAddresses = self.model.node?.localAddresses() ?? []
            }
        }
        pending = item
        DispatchQueue.main.asyncAfter(deadline: .now() + 1.0, execute: item)
    }
}

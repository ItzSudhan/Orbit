@preconcurrency import CoreBluetooth
import Foundation
import Observation
import OrbitCore

/// BLE transport (PROTOCOL.md §8): the Mac is a peripheral advertising the Orbit service with
/// PSM + identity characteristics and an L2CAP channel. Each opened channel is bridged to the
/// core with `attachStream`.
@MainActor @Observable
final class BluetoothController {
    static let serviceUUID = CBUUID(string: "4f524249-5400-4000-8000-000000000001")
    static let psmUUID = CBUUID(string: "4f524249-5400-4000-8000-000000000002")
    static let identityUUID = CBUUID(string: "4f524249-5400-4000-8000-000000000003")

    @ObservationIgnored weak var model: AppModel?
    var enabled = false
    var status = "Off"
    var psm: UInt16?
    var advertising = false
    var channels = 0
    var authorization: CBManagerAuthorization = CBManager.authorization

    @ObservationIgnored private var manager: CBPeripheralManager?
    @ObservationIgnored private var delegate: PeripheralDelegate?
    @ObservationIgnored private var service: CBMutableService?
    @ObservationIgnored private var sinks: [ObjectIdentifier: L2capSink] = [:]

    func setEnabled(_ on: Bool) {
        guard on != enabled else { return }
        enabled = on
        if on {
            let d = PeripheralDelegate(owner: self)
            delegate = d
            manager = CBPeripheralManager(delegate: d, queue: nil)
            status = "Starting…"
        } else {
            teardown()
            status = "Off"
        }
    }

    private func teardown() {
        reset()
        if let m = manager {
            m.stopAdvertising()
            m.removeAllServices()
            if let psm { m.unpublishL2CAPChannel(psm) }
        }
        manager = nil
        delegate = nil
        service = nil
        psm = nil
        advertising = false
    }

    /// Close all bridged channels (node restart / disable).
    func reset() {
        for s in sinks.values { s.closeAll() }
        sinks.removeAll()
        channels = 0
    }

    func republishIfNeeded() {}

    func refreshIdentity() {} // identity is served dynamically on read

    private var identityData: Data {
        let id = model?.selfId ?? ""
        let name = model?.settings.deviceName ?? "Mac"
        return Data(JSON.string(["id": id, "name": name]).utf8)
    }

    // MARK: Delegate callbacks (main queue)

    fileprivate func didUpdateState(_ m: CBPeripheralManager) {
        authorization = CBManager.authorization
        switch m.state {
        case .poweredOn:
            status = "Publishing…"
            if psm == nil { m.publishL2CAPChannel(withEncryption: false) }
        case .poweredOff: status = "Bluetooth is off"; advertising = false
        case .unauthorized: status = "Not allowed — enable Bluetooth for Orbit in Privacy settings"
        case .unsupported: status = "Unsupported on this Mac"
        case .resetting: status = "Resetting…"
        default: status = "Unavailable"
        }
        Log.info("BLE state \(m.state.rawValue): \(status)")
    }

    fileprivate func didPublish(_ m: CBPeripheralManager, psm: CBL2CAPPSM, error: Error?) {
        if let error {
            status = "L2CAP publish failed: \(error.localizedDescription)"
            Log.warn(status)
            return
        }
        self.psm = psm
        let psmChar = CBMutableCharacteristic(type: Self.psmUUID, properties: [.read], value: nil, permissions: [.readable])
        let idChar = CBMutableCharacteristic(type: Self.identityUUID, properties: [.read], value: nil, permissions: [.readable])
        let svc = CBMutableService(type: Self.serviceUUID, primary: true)
        svc.characteristics = [psmChar, idChar]
        service = svc
        m.add(svc)
        Log.info("BLE L2CAP published on PSM \(psm)")
    }

    fileprivate func didAdd(_ m: CBPeripheralManager, error: Error?) {
        if let error { status = "Service failed: \(error.localizedDescription)"; return }
        m.startAdvertising([
            CBAdvertisementDataServiceUUIDsKey: [Self.serviceUUID],
            CBAdvertisementDataLocalNameKey: "Orbit",
        ])
    }

    fileprivate func didStartAdvertising(error: Error?) {
        if let error {
            status = "Advertising failed: \(error.localizedDescription)"
            advertising = false
        } else {
            advertising = true
            status = "Advertising · PSM \(psm.map(String.init) ?? "?")"
        }
        Log.info("BLE \(status)")
    }

    fileprivate func didReceiveRead(_ m: CBPeripheralManager, _ req: CBATTRequest) {
        let value: Data
        switch req.characteristic.uuid {
        case Self.psmUUID:
            var le = (psm ?? 0).littleEndian
            value = Data(bytes: &le, count: 2)
        case Self.identityUUID:
            value = identityData
        default:
            m.respond(to: req, withResult: .attributeNotFound); return
        }
        guard req.offset <= value.count else { m.respond(to: req, withResult: .invalidOffset); return }
        req.value = value.subdata(in: req.offset..<value.count)
        m.respond(to: req, withResult: .success)
    }

    fileprivate func didOpen(_ channel: CBL2CAPChannel?, error: Error?) {
        guard let channel, error == nil else {
            Log.warn("L2CAP open failed: \(error?.localizedDescription ?? "nil channel")")
            return
        }
        guard let node = model?.node else { return }
        let sink = L2capSink(channel: channel)
        let key = ObjectIdentifier(sink)
        sink.onClosed = { [weak self] in
            DispatchQueue.main.async {
                MainActor.assumeIsolated {
                    self?.sinks.removeValue(forKey: key)
                    self?.channels = self?.sinks.count ?? 0
                }
            }
        }
        do {
            try sink.open(node: node)
            sinks[key] = sink
            channels = sinks.count
            Log.info("BLE L2CAP channel opened from \(channel.peer?.identifier.uuidString ?? "?")")
        } catch {
            Log.warn("attachStream failed: \(describe(error))")
        }
    }
}

/// CoreBluetooth delegate (main queue) forwarding into the MainActor controller.
private final class PeripheralDelegate: NSObject, CBPeripheralManagerDelegate, @unchecked Sendable {
    weak var owner: BluetoothController?
    init(owner: BluetoothController) { self.owner = owner }

    func peripheralManagerDidUpdateState(_ p: CBPeripheralManager) {
        MainActor.assumeIsolated { owner?.didUpdateState(p) }
    }
    func peripheralManager(_ p: CBPeripheralManager, didPublishL2CAPChannel PSM: CBL2CAPPSM, error: Error?) {
        MainActor.assumeIsolated { owner?.didPublish(p, psm: PSM, error: error) }
    }
    func peripheralManager(_ p: CBPeripheralManager, didAdd service: CBService, error: Error?) {
        MainActor.assumeIsolated { owner?.didAdd(p, error: error) }
    }
    func peripheralManagerDidStartAdvertising(_ p: CBPeripheralManager, error: Error?) {
        MainActor.assumeIsolated { owner?.didStartAdvertising(error: error) }
    }
    func peripheralManager(_ p: CBPeripheralManager, didReceiveRead request: CBATTRequest) {
        nonisolated(unsafe) let req = request
        MainActor.assumeIsolated { owner?.didReceiveRead(p, req) }
    }
    func peripheralManager(_ p: CBPeripheralManager, didOpen channel: CBL2CAPChannel?, error: Error?) {
        nonisolated(unsafe) let ch = channel
        MainActor.assumeIsolated { owner?.didOpen(ch, error: error) }
    }
}

/// Bridges one CBL2CAPChannel to the core: input stream → `push`, `write` → output stream.
final class L2capSink: NSObject, StreamSink, StreamDelegate, @unchecked Sendable {
    private let channel: CBL2CAPChannel
    private let lock = NSLock()          // serialises writes
    private let stateLock = NSLock()     // guards `closed`
    private var handle: AttachedStream?
    private var closed = false
    var onClosed: (@Sendable () -> Void)?

    init(channel: CBL2CAPChannel) { self.channel = channel }

    func open(node: OrbitNode) throws {
        handle = try node.attachStream(sink: self, transport: .bluetooth)
        for s in [channel.inputStream as Stream?, channel.outputStream as Stream?].compactMap({ $0 }) {
            s.delegate = self
            s.schedule(in: .main, forMode: .default)
            s.open()
        }
    }

    func stream(_ s: Stream, handle event: Stream.Event) {
        if event.contains(.hasBytesAvailable), let input = s as? InputStream {
            var buf = [UInt8](repeating: 0, count: 8192)
            while input.hasBytesAvailable {
                let n = input.read(&buf, maxLength: buf.count)
                if n <= 0 { break }
                handle?.push(data: Data(buf[0..<n]))
            }
        }
        if event.contains(.endEncountered) || event.contains(.errorOccurred) {
            handle?.closeStream()
            finish()
        }
    }

    /// Called on a core thread; blocks until written.
    func write(data: Data) -> Bool {
        lock.lock(); defer { lock.unlock() }
        guard let out = channel.outputStream, !isClosed else { return false }
        var offset = 0
        var waited = 0
        while offset < data.count {
            while !out.hasSpaceAvailable {
                if out.streamStatus == .error || out.streamStatus == .closed || isClosed { return false }
                usleep(1000)
                waited += 1
                if waited > 30_000 { return false } // 30 s stall
            }
            let n = data.withUnsafeBytes { raw -> Int in
                let base = raw.bindMemory(to: UInt8.self).baseAddress!
                return out.write(base + offset, maxLength: data.count - offset)
            }
            if n <= 0 { return false }
            offset += n
        }
        return true
    }

    func closeStream() {
        DispatchQueue.main.async { self.closeAll() }
    }

    func closeAll() {
        channel.inputStream?.close()
        channel.outputStream?.close()
        channel.inputStream?.remove(from: .main, forMode: .default)
        channel.outputStream?.remove(from: .main, forMode: .default)
        finish()
    }

    private var isClosed: Bool { stateLock.withLock { closed } }

    private func finish() {
        let was = stateLock.withLock { () -> Bool in
            let w = closed
            closed = true
            return w
        }
        if !was { onClosed?() }
    }
}

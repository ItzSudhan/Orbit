import AppKit
import OrbitCore
import SwiftUI

struct TransfersScreen: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        ScreenScaffold(title: "Transfers", subtitle: subtitle, scrolls: true) {
            CircleButton(icon: "folder", help: "Open downloads folder") { NSWorkspace.shared.open(URL(fileURLWithPath: model.settings.downloadDir)) }
            Button { model.clearFinishedTransfers() } label: { Label("Clear finished", systemImage: "sparkles") }
                .buttonStyle(.pill)
                .disabled(model.transfers.values.allSatisfy(\.isActive))
        } content: {
            VStack(alignment: .leading, spacing: Theme.gap) {
                if let d = model.primaryDevice, d.paired { DropBand(device: d) }
                if model.transfers.isEmpty {
                    EmptyState(icon: "arrow.up.arrow.down", title: "No transfers yet",
                               text: "Drop files on a device, use Finder → Services → Send to Phone with Orbit, or drag onto the Dock icon.")
                        .frame(height: 360)
                } else {
                    ListContainer {
                        ForEach(model.sortedTransfers) { item in
                            TransferRow(item: item)
                        }
                    }
                    .animation(Theme.spring, value: model.sortedTransfers.map(\.id))
                }
            }
        }
    }

    private var subtitle: String {
        let a = model.activeTransfers.count
        let total = model.activeTransfers.reduce(0.0) { $0 + $1.speed }
        if a == 0 { return "Files land in \((model.settings.downloadDir as NSString).abbreviatingWithTildeInPath)" }
        return "\(a) active · \(Fmt.speed(total))"
    }
}

/// Primary drop band: "Drop files to send to Pixel 9".
struct DropBand: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo
    @State private var targeted = false

    var body: some View {
        HStack(spacing: 18) {
            CircleGlyph(icon: targeted ? "arrow.down.doc" : "paperplane", size: 56, kind: .onPrimary)
            VStack(alignment: .leading, spacing: 2) {
                Text(targeted ? "Release to send" : "Send to \(device.name)").type(.title2).foregroundStyle(.white)
                Text("Drop files anywhere on this card, or choose them.").type(.body).foregroundStyle(.white.opacity(0.75))
            }
            Spacer()
            Button { model.pickAndSendFiles(device.id) } label: { Label("Choose files", systemImage: "plus") }
                .buttonStyle(.pill(.onPrimary))
        }
        .padding(22)
        .background(RoundedRectangle(cornerRadius: Theme.rXL, style: .continuous).fill(Theme.primary))
        .overlay { if targeted { DropHighlight(text: "Drop", onPrimary: true, radius: Theme.rXL).padding(6) } }
        .scaleEffect(targeted ? 1.01 : 1)
        .animation(Theme.spring, value: targeted)
        .dropDestination(for: URL.self) { urls, _ in model.sendFiles(urls, to: device.id); return true } isTargeted: { targeted = $0 }
        .disabled(!device.connected)
        .opacity(device.connected ? 1 : 0.6)
    }
}

struct TransferRow: View {
    @Environment(AppModel.self) private var model
    let item: TransferItem
    var compact = false

    var body: some View {
        let t = item.info
        HStack(spacing: compact ? 10 : 14) {
            ProgressRing(progress: item.isActive ? item.progress : (t.state == .completed ? 1 : 0), size: compact ? 34 : 42, line: compact ? 3 : 3.5, tint: color) {
                Image(systemName: icon).font(.system(size: compact ? 12 : 15, weight: .regular)).foregroundStyle(color)
            }
            .frame(width: compact ? 34 : 42)
            VStack(alignment: .leading, spacing: 2) {
                Text(t.name).font(compact ? .orbit(.label) : .orbit(.headline)).foregroundStyle(Theme.ink).lineLimit(1).truncationMode(.middle)
                Text(detail).type(.caption).foregroundStyle(Theme.inkMuted).lineLimit(1)
                if item.isActive && !compact {
                    GeometryReader { g in
                        ZStack(alignment: .leading) {
                            Capsule().fill(Theme.surfaceSunken)
                            Capsule().fill(color).frame(width: max(4, g.size.width * item.progress))
                        }
                    }
                    .frame(height: 5).padding(.top, 4)
                    .animation(.easeOut(duration: 0.3), value: item.progress)
                }
            }
            Spacer(minLength: 8)
            actions
        }
        .padding(.horizontal, compact ? 6 : 16).padding(.vertical, compact ? 6 : 12)
    }

    @ViewBuilder private var actions: some View {
        let t = item.info
        HStack(spacing: 8) {
            if t.direction == .incoming && t.state == .pending {
                Button("Decline") { model.rejectTransfer(t.id) }.buttonStyle(.pill(.sunken, compact: true))
                Button("Accept") { model.acceptTransfer(t.id) }.buttonStyle(.pill(.primary, compact: true))
            } else if item.isActive {
                CircleButton(icon: "xmark", size: compact ? 30 : 38, kind: .sunken, help: "Cancel") { model.cancelTransfer(t.id) }
            } else if t.state == .completed, let p = t.path {
                CircleButton(icon: "magnifyingglass", size: compact ? 30 : 38, kind: .sunken, help: "Reveal in Finder") {
                    NSWorkspace.shared.activateFileViewerSelecting([URL(fileURLWithPath: p)])
                }
                if t.direction == .incoming && !compact {
                    CircleButton(icon: "arrow.up.forward.app", size: 38, kind: .sunken, help: "Open") { NSWorkspace.shared.open(URL(fileURLWithPath: p)) }
                }
            } else if !compact {
                StatusChip(text: stateLabel, kind: t.state == .failed ? .danger : .sunken, compact: true)
            }
        }
    }

    private var stateLabel: String {
        switch item.info.state {
        case .failed: "Failed"
        case .cancelled: "Cancelled"
        case .rejected: "Declined"
        default: ""
        }
    }

    private var color: Color {
        switch item.info.state {
        case .completed: Theme.success
        case .failed, .cancelled, .rejected: Theme.danger
        case .pending: Theme.warning
        case .inProgress: Theme.primary
        }
    }

    private var icon: String {
        switch item.info.state {
        case .completed: "checkmark"
        case .failed: "exclamationmark"
        case .cancelled, .rejected: "xmark"
        case .pending: "hourglass"
        case .inProgress: item.info.direction == .incoming ? "arrow.down" : "arrow.up"
        }
    }

    private var detail: String {
        let t = item.info
        let dir = t.direction == .incoming ? "from" : "to"
        let who = "\(dir) \(model.deviceName(t.deviceId))"
        switch t.state {
        case .inProgress:
            return "\(Fmt.bytes(t.bytesTransferred)) of \(Fmt.bytes(t.size)) · \(Fmt.speed(item.speed)) · \(who)"
        case .pending: return t.direction == .incoming ? "Wants to send \(Fmt.bytes(t.size)) · \(who)" : "Waiting for \(model.deviceName(t.deviceId)) to accept"
        case .completed: return "\(Fmt.bytes(t.size)) · \(who)"
        case .failed: return "Failed: \(t.error ?? "error") · \(who)"
        case .cancelled: return "Cancelled · \(who)"
        case .rejected: return "Declined · \(who)"
        }
    }
}

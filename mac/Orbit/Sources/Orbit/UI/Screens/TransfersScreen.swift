import AppKit
import OrbitCore
import SwiftUI

struct TransfersScreen: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        Page(title: "Transfers", subtitle: subtitle, maxWidth: 1100, scrolls: true) {
            CircleButton(icon: "folder", size: 38, help: "Open downloads folder") { NSWorkspace.shared.open(URL(fileURLWithPath: model.settings.downloadDir)) }
            Button { model.clearFinishedTransfers() } label: { Label("Clear finished", systemImage: "sparkles") }
                .buttonStyle(.pill(.secondary))
                .disabled(model.transfers.values.allSatisfy(\.isActive))
        } content: {
            VStack(alignment: .leading, spacing: 28) {
                if let d = model.primaryDevice, d.paired { DropBand(device: d) }
                if model.transfers.isEmpty {
                    EmptyState(icon: "arrow.up.arrow.down", title: "No transfers yet",
                               text: "Drop files on a device, use Finder → Services → Send to Phone with Orbit, or drag onto the Dock icon.")
                        .frame(height: 320)
                } else {
                    FlatSection("History", caption: "\(model.transfers.count)") {
                        RowStack(inset: 64) {
                            ForEach(model.sortedTransfers) { item in
                                TransferRow(item: item)
                            }
                        }
                        .padding(.horizontal, -12)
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

/// Dashed drop zone: "Drop files to send to Pixel 9". An outline, not a filled box.
struct DropBand: View {
    @Environment(AppModel.self) private var model
    let device: DeviceInfo
    @State private var targeted = false

    var body: some View {
        HStack(spacing: 18) {
            Image(systemName: targeted ? "arrow.down.doc" : "paperplane").font(.system(size: 26, weight: .light))
                .foregroundStyle(Theme.primary).frame(width: 40)
            VStack(alignment: .leading, spacing: 2) {
                Text(targeted ? "Release to send" : "Send to \(device.name)").type(.title2).foregroundStyle(Theme.ink)
                Text("Drop files here, or choose them.").type(.body).foregroundStyle(Theme.inkMuted)
            }
            Spacer()
            Button { model.pickAndSendFiles(device.id) } label: { Label("Choose files", systemImage: "plus") }
                .buttonStyle(.pill(.primary))
        }
        .padding(.horizontal, 24).padding(.vertical, 22)
        .background(
            RoundedRectangle(cornerRadius: Theme.rLG, style: .continuous)
                .strokeBorder(targeted ? Theme.primary : Theme.lineStrong, style: StrokeStyle(lineWidth: targeted ? 2 : 1.5, dash: [7, 6]))
        )
        .animation(Theme.spring, value: targeted)
        .dropDestination(for: URL.self) { urls, _ in model.sendFiles(urls, to: device.id); return true } isTargeted: { targeted = $0 }
        .disabled(!device.connected)
        .opacity(device.connected ? 1 : 0.55)
    }
}

struct TransferRow: View {
    @Environment(AppModel.self) private var model
    let item: TransferItem
    var compact = false

    var body: some View {
        let t = item.info
        HStack(spacing: compact ? 10 : 14) {
            ProgressRing(progress: item.isActive ? item.progress : (t.state == .completed ? 1 : 0), size: compact ? 30 : 36, line: compact ? 2.5 : 3, tint: color) {
                Image(systemName: icon).font(.system(size: compact ? 12 : 15, weight: .regular)).foregroundStyle(color)
            }
            .frame(width: compact ? 30 : 36)
            VStack(alignment: .leading, spacing: 2) {
                Text(t.name).font(compact ? .orbit(.label) : .orbit(.row)).foregroundStyle(Theme.ink).lineLimit(1).truncationMode(.middle)
                Text(detail).type(.caption).foregroundStyle(Theme.inkMuted).lineLimit(1)
                if item.isActive && !compact {
                    ProgressBar(value: item.progress, tint: color).padding(.top, 5)
                }
            }
            Spacer(minLength: 8)
            actions
        }
        .padding(.horizontal, compact ? 6 : 12).padding(.vertical, compact ? 7 : 13)
    }

    @ViewBuilder private var actions: some View {
        let t = item.info
        HStack(spacing: 8) {
            if t.direction == .incoming && t.state == .pending {
                Button("Decline") { model.rejectTransfer(t.id) }.buttonStyle(.pill(.secondary, compact: true))
                Button("Accept") { model.acceptTransfer(t.id) }.buttonStyle(.pill(.primary, compact: true))
            } else if item.isActive {
                CircleButton(icon: "xmark", size: compact ? 28 : 32, help: "Cancel") { model.cancelTransfer(t.id) }
            } else if t.state == .completed, let p = t.path {
                CircleButton(icon: "magnifyingglass", size: compact ? 28 : 32, help: "Reveal in Finder") {
                    NSWorkspace.shared.activateFileViewerSelecting([URL(fileURLWithPath: p)])
                }
                if t.direction == .incoming && !compact {
                    CircleButton(icon: "arrow.up.forward.app", size: 32, help: "Open") { NSWorkspace.shared.open(URL(fileURLWithPath: p)) }
                }
            } else if !compact {
                Tag(text: stateLabel, color: t.state == .failed ? Theme.danger : Theme.inkMuted)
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

import AppKit
import OrbitCore
import SwiftUI

struct TransfersScreen: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        VStack(alignment: .leading, spacing: 18) {
            HStack(alignment: .bottom) {
                SectionHeader(title: "Transfers", subtitle: subtitle)
                Spacer()
                Button { NSWorkspace.shared.open(URL(fileURLWithPath: model.settings.downloadDir)) } label: {
                    Label("Downloads", systemImage: "folder")
                }.buttonStyle(OrbitButtonStyle())
                Button { model.clearFinishedTransfers() } label: { Label("Clear finished", systemImage: "sparkles") }
                    .buttonStyle(OrbitButtonStyle())
                    .disabled(model.transfers.values.allSatisfy(\.isActive))
            }
            if let d = model.primaryDevice, d.paired {
                FileDropZone(device: d, height: 120)
            }
            if model.transfers.isEmpty {
                EmptyState(icon: "arrow.up.arrow.down.circle", title: "No transfers yet",
                           text: "Drop files on a device in Orbit, use Finder → Services → Send to Phone with Orbit, or drag onto the Dock icon.")
            } else {
                ScrollView(showsIndicators: false) {
                    LazyVStack(spacing: 10) {
                        ForEach(model.sortedTransfers) { item in
                            TransferRow(item: item)
                                .transition(.move(edge: .top).combined(with: .opacity))
                        }
                    }
                    .animation(.spring(response: 0.4, dampingFraction: 0.8), value: model.sortedTransfers.map(\.id))
                    .padding(.bottom, 20)
                }
            }
        }
        .padding(.horizontal, 30).padding(.top, 10)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }

    private var subtitle: String {
        let a = model.activeTransfers.count
        let total = model.activeTransfers.reduce(0.0) { $0 + $1.speed }
        if a == 0 { return "Files land in \((model.settings.downloadDir as NSString).abbreviatingWithTildeInPath)" }
        return "\(a) active · \(Fmt.speed(total))"
    }
}

struct TransferRow: View {
    @Environment(AppModel.self) private var model
    let item: TransferItem
    var compact = false
    @State private var hover = false

    var body: some View {
        let t = item.info
        let tint = color
        HStack(spacing: 14) {
            ZStack {
                ProgressRing(progress: item.progress, tint: tint, size: compact ? 34 : 46, line: compact ? 3 : 4)
                Image(systemName: icon)
                    .font(.system(size: compact ? 12 : 16, weight: .semibold))
                    .foregroundStyle(tint)
                    .contentTransition(.symbolEffect(.replace))
            }
            VStack(alignment: .leading, spacing: 3) {
                Text(t.name).font(.system(size: compact ? 12 : 14, weight: .semibold)).foregroundStyle(Color.fg).lineLimit(1).truncationMode(.middle)
                Text(detail).font(.system(size: compact ? 10 : 11, weight: .medium)).foregroundStyle(Color.fg.opacity(0.5)).lineLimit(1)
                if item.isActive && !compact {
                    GeometryReader { g in
                        ZStack(alignment: .leading) {
                            Capsule().fill(Color.fg.opacity(0.08))
                            Capsule().fill(LinearGradient(colors: [tint.opacity(0.6), tint], startPoint: .leading, endPoint: .trailing))
                                .frame(width: max(4, g.size.width * item.progress))
                                .glow(tint, radius: 4)
                        }
                    }
                    .frame(height: 4)
                    .animation(.easeOut(duration: 0.3), value: item.progress)
                }
            }
            Spacer(minLength: 8)
            actions
        }
        .padding(.horizontal, compact ? 10 : 16).padding(.vertical, compact ? 8 : 12)
        .background(RoundedRectangle(cornerRadius: compact ? 14 : 18, style: .continuous).fill(Color.fg.opacity(hover ? 0.08 : 0.045)))
        .overlay(RoundedRectangle(cornerRadius: compact ? 14 : 18, style: .continuous).strokeBorder(tint.opacity(item.isActive ? 0.35 : 0.1), lineWidth: 1))
        .onHover { hover = $0 }
    }

    @ViewBuilder private var actions: some View {
        let t = item.info
        HStack(spacing: 6) {
            if t.direction == .incoming && t.state == .pending {
                Button("Accept") { model.acceptTransfer(t.id) }.buttonStyle(OrbitButtonStyle(tint: Theme.mint, prominent: true))
                Button("Decline") { model.rejectTransfer(t.id) }.buttonStyle(OrbitButtonStyle())
            } else if item.isActive {
                Button { model.cancelTransfer(t.id) } label: { Image(systemName: "xmark") }
                    .buttonStyle(OrbitButtonStyle(tint: Theme.red)).help("Cancel")
            } else if t.state == .completed, let p = t.direction == .incoming ? t.path : t.path {
                Button { NSWorkspace.shared.activateFileViewerSelecting([URL(fileURLWithPath: p)]) } label: {
                    Image(systemName: "magnifyingglass")
                }
                .buttonStyle(OrbitButtonStyle()).help("Reveal in Finder")
                if t.direction == .incoming && !compact {
                    Button { NSWorkspace.shared.open(URL(fileURLWithPath: p)) } label: { Image(systemName: "arrow.up.forward.app") }
                        .buttonStyle(OrbitButtonStyle()).help("Open")
                }
            }
        }
    }

    private var color: Color {
        switch item.info.state {
        case .completed: Theme.mint
        case .failed, .cancelled, .rejected: Theme.red
        case .pending: Theme.amber
        case .inProgress: item.info.direction == .incoming ? Theme.cyan : Theme.violet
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
        case .completed: return "\(Fmt.bytes(t.size)) · \(who) · done"
        case .failed: return "Failed: \(t.error ?? "error") · \(who)"
        case .cancelled: return "Cancelled · \(who)"
        case .rejected: return "Declined · \(who)"
        }
    }
}

struct EmptyState: View {
    let icon: String
    let title: String
    let text: String
    var body: some View {
        VStack(spacing: 12) {
            Image(systemName: icon).font(.system(size: 44, weight: .light)).foregroundStyle(Theme.accent)
                .symbolEffect(.breathe, options: .repeat(.continuous))
            Text(title).font(.system(size: 17, weight: .bold)).foregroundStyle(Color.fg)
            Text(text).font(.system(size: 12)).foregroundStyle(Color.fg.opacity(0.5)).multilineTextAlignment(.center).frame(maxWidth: 380)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

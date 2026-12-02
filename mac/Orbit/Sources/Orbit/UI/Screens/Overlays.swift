import AppKit
import OrbitCore
import SwiftUI

/// ⌘K: every capability as IconTiles, grouped, with a search field.
struct ActionsSheet: View {
    @Environment(AppModel.self) private var model
    @State private var query = ""
    @FocusState private var focused: Bool

    var body: some View {
        let items = ActionCatalog.all(model).filter { $0.matches(query) }
        ModalBackdrop(onDismiss: { model.showActions = false }) {
            VStack(alignment: .leading, spacing: 18) {
                HStack(spacing: 14) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("All actions").type(.title1).foregroundStyle(Theme.ink)
                        Text(model.primaryDevice.map { "for \($0.name)" } ?? "No phone connected").type(.body).foregroundStyle(Theme.inkMuted)
                    }
                    Spacer()
                    CircleButton(icon: "xmark", size: 46, help: "Close") { model.showActions = false }
                        .keyboardShortcut(.cancelAction)
                }
                SearchField(text: $query, placeholder: "Search actions…", height: 50, focus: $focused)
                    .onSubmit { if let first = items.first { first.run(); model.showActions = false } }
                ScrollView(showsIndicators: false) {
                    VStack(alignment: .leading, spacing: 22) {
                        ForEach(ActionCatalog.groups, id: \.self) { g in
                            let list = items.filter { $0.group == g }
                            if !list.isEmpty {
                                VStack(alignment: .leading, spacing: 12) {
                                    Text(g).type(.headline).foregroundStyle(Theme.inkMuted)
                                    LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: 7), alignment: .leading, spacing: 16) {
                                        ForEach(list) { a in
                                            IconTile(icon: a.icon, title: a.title, size: 54) { a.run() }
                                        }
                                    }
                                }
                            }
                        }
                        if items.isEmpty {
                            Text("No actions match “\(query)”.").type(.body).foregroundStyle(Theme.inkMuted).frame(maxWidth: .infinity).padding(.top, 40)
                        }
                    }
                    .padding(.bottom, 8)
                }
            }
            .padding(28)
            .frame(width: 820, height: 660)
            .background(RoundedRectangle(cornerRadius: Theme.rXL, style: .continuous).fill(Theme.canvas))
            .shadow(color: .black.opacity(0.18), radius: 40, y: 20)
        }
        .onAppear { focused = true }
    }
}

/// Quick Look–style viewer for screenshots / photos from the phone.
struct ViewerOverlay: View {
    @Environment(AppModel.self) private var model
    let item: ViewerItem

    var body: some View {
        let url = URL(fileURLWithPath: item.path)
        ModalBackdrop(onDismiss: { model.phone.viewer = nil }) {
            VStack(spacing: 18) {
                HStack(spacing: 10) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(item.title).type(.title2).foregroundStyle(.white)
                        Text("\(item.subtitle) · \(url.lastPathComponent)").type(.caption).foregroundStyle(.white.opacity(0.75)).lineLimit(1)
                    }
                    Spacer()
                    Button { NSWorkspace.shared.open(url) } label: { Label("Open", systemImage: "arrow.up.forward.app") }.buttonStyle(.pill(.onPrimary))
                    Button { NSWorkspace.shared.activateFileViewerSelecting([url]) } label: { Label("Reveal", systemImage: "folder") }.buttonStyle(.pill(.onPrimary))
                    Button {
                        if let img = NSImage(contentsOf: url) { NSPasteboard.general.clearContents(); NSPasteboard.general.writeObjects([img]) }
                        model.toast("doc.on.doc.fill", "Image copied", nil, .success)
                    } label: { Label("Copy", systemImage: "doc.on.doc") }.buttonStyle(.pill(.onPrimary))
                    CircleButton(icon: "xmark", size: 44, kind: .onPrimary, help: "Close") { model.phone.viewer = nil }
                        .keyboardShortcut(.cancelAction)
                }
                // Downsampled for display: never decode a full-resolution photo just to show it.
                if let img = Thumbnail.load(url, maxPixel: 1800) {
                    Image(nsImage: img).resizable().interpolation(.high).aspectRatio(contentMode: .fit)
                        .clipShape(RoundedRectangle(cornerRadius: Theme.rLG, style: .continuous))
                        .frame(maxWidth: 1000, maxHeight: 600)
                        .onDrag { NSItemProvider(contentsOf: url) ?? NSItemProvider() }
                } else {
                    Text("Couldn't open the image").type(.body).foregroundStyle(.white.opacity(0.75)).frame(height: 300)
                }
            }
            .padding(24)
            .frame(maxWidth: 1060)
            .background(RoundedRectangle(cornerRadius: Theme.rXL, style: .continuous).fill(Theme.primary))
            .padding(40)
        }
    }
}

enum Thumbnail {
    static func load(_ url: URL, maxPixel: Int) -> NSImage? {
        guard let src = CGImageSourceCreateWithURL(url as CFURL, nil) else { return nil }
        let opts: [CFString: Any] = [kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceCreateThumbnailWithTransform: true,
                                     kCGImageSourceThumbnailMaxPixelSize: maxPixel]
        guard let cg = CGImageSourceCreateThumbnailAtIndex(src, 0, opts as CFDictionary) else { return nil }
        return NSImage(cgImage: cg, size: NSSize(width: cg.width, height: cg.height))
    }
}

/// Countdown for a delayed `system.power` from the phone.
struct PowerCountdownBanner: View {
    @Environment(AppModel.self) private var model
    let c: PowerCountdown

    var body: some View {
        ModalBackdrop {
            TimelineView(.periodic(from: .now, by: 0.5)) { ctx in
                let remaining = max(0, c.fireAt.timeIntervalSince(ctx.date))
                let left = Int(ceil(remaining))
                VStack(spacing: 20) {
                    ProgressRing(progress: remaining / 60, size: 160, line: 7, tint: Theme.danger) {
                        Text("\(left)").font(.outfit(56, .semibold)).foregroundStyle(Theme.ink)
                            .contentTransition(.numericText(countsDown: true))
                    }
                    VStack(spacing: 4) {
                        Text("\(SystemController.title(c.action)) in \(left) s").type(.title1).foregroundStyle(Theme.ink)
                        Text("Requested from \(c.from)").type(.body).foregroundStyle(Theme.inkMuted)
                    }
                    HStack(spacing: 10) {
                        Button { model.system.cancelCountdown() } label: { Text("Cancel").frame(width: 120) }
                            .buttonStyle(.pill(.primary)).keyboardShortcut(.cancelAction)
                        Button { model.system.fireNow() } label: { Text("Do it now").frame(width: 120) }
                            .buttonStyle(.pill(.danger))
                    }
                }
                .padding(36)
                .frame(width: 440)
                .background(RoundedRectangle(cornerRadius: Theme.rXL, style: .continuous).fill(Theme.surface))
            }
        }
    }
}

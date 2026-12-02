import AppKit
import OrbitCore
import SwiftUI

/// ⌘K: every capability as plain icon buttons, grouped under hairline-separated titles.
struct ActionsSheet: View {
    @Environment(AppModel.self) private var model
    @State private var query = ""
    @FocusState private var focused: Bool

    var body: some View {
        let items = ActionCatalog.all(model).filter { $0.matches(query) }
        ModalBackdrop(onDismiss: { model.showActions = false }) {
            VStack(alignment: .leading, spacing: 0) {
                VStack(alignment: .leading, spacing: 18) {
                    HStack(spacing: 14) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("All actions").type(.title1).foregroundStyle(Theme.ink)
                            Text(model.primaryDevice.map { "for \($0.name)" } ?? "No phone connected").type(.body).foregroundStyle(Theme.inkMuted)
                        }
                        Spacer()
                        CircleButton(icon: "xmark", size: 34, help: "Close") { model.showActions = false }
                            .keyboardShortcut(.cancelAction)
                    }
                    SearchField(text: $query, placeholder: "Search actions…", height: 42, focus: $focused)
                        .onSubmit { if let first = items.first { first.run(); model.showActions = false } }
                }
                .padding(28)
                Hairline()
                ScrollView(showsIndicators: false) {
                    VStack(alignment: .leading, spacing: 0) {
                        let groups = ActionCatalog.groups.filter { g in items.contains { $0.group == g } }
                        ForEach(Array(groups.enumerated()), id: \.element) { i, g in
                            if i > 0 { Hairline().padding(.vertical, 18) }
                            VStack(alignment: .leading, spacing: 10) {
                                Text(g).type(.label).foregroundStyle(Theme.inkMuted)
                                LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 4), count: 7), alignment: .leading, spacing: 6) {
                                    ForEach(items.filter { $0.group == g }) { a in
                                        ActionButton(icon: a.icon, title: a.title) { a.run() }
                                    }
                                }
                                .padding(.horizontal, -8)
                            }
                        }
                        if items.isEmpty {
                            Text("No actions match “\(query)”.").type(.body).foregroundStyle(Theme.inkMuted).frame(maxWidth: .infinity).padding(.top, 40)
                        }
                    }
                    .padding(28)
                }
            }
            .frame(width: 800, height: 640)
            .floatingPanel()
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
            VStack(spacing: 0) {
                HStack(spacing: 6) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(item.title).type(.title2).foregroundStyle(Theme.ink)
                        Text("\(item.subtitle) · \(url.lastPathComponent)").type(.caption).foregroundStyle(Theme.inkMuted).lineLimit(1)
                    }
                    Spacer(minLength: 16)
                    Button { NSWorkspace.shared.open(url) } label: { Label("Open", systemImage: "arrow.up.forward.app") }.buttonStyle(.pill(.plain))
                    Button { NSWorkspace.shared.activateFileViewerSelecting([url]) } label: { Label("Reveal", systemImage: "folder") }.buttonStyle(.pill(.plain))
                    Button {
                        if let img = NSImage(contentsOf: url) { NSPasteboard.general.clearContents(); NSPasteboard.general.writeObjects([img]) }
                        model.toast("doc.on.doc.fill", "Image copied", nil, .success)
                    } label: { Label("Copy", systemImage: "doc.on.doc") }.buttonStyle(.pill(.plain))
                    CircleButton(icon: "xmark", size: 34, help: "Close") { model.phone.viewer = nil }
                        .keyboardShortcut(.cancelAction)
                }
                .padding(.horizontal, 24).padding(.vertical, 18)
                Hairline()
                // Downsampled for display: never decode a full-resolution photo just to show it.
                Group {
                    if let img = Thumbnail.load(url, maxPixel: 1800) {
                        Image(nsImage: img).resizable().interpolation(.high).aspectRatio(contentMode: .fit)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                            .frame(maxWidth: 1000, maxHeight: 600)
                            .onDrag { NSItemProvider(contentsOf: url) ?? NSItemProvider() }
                    } else {
                        Text("Couldn't open the image").type(.body).foregroundStyle(Theme.inkMuted).frame(height: 300)
                    }
                }
                .padding(24)
            }
            .frame(maxWidth: 1060)
            .floatingPanel()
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
                    ProgressRing(progress: remaining / 60, size: 150, line: 5, tint: Theme.danger) {
                        Text("\(left)").font(.outfit(56, .semibold)).foregroundStyle(Theme.ink)
                            .contentTransition(.numericText(countsDown: true))
                    }
                    VStack(spacing: 4) {
                        Text("\(SystemController.title(c.action)) in \(left) s").type(.title1).foregroundStyle(Theme.ink)
                        Text("Requested from \(c.from)").type(.body).foregroundStyle(Theme.inkMuted)
                    }
                    HStack(spacing: 10) {
                        Button { model.system.cancelCountdown() } label: { Text("Cancel").frame(width: 120) }
                            .buttonStyle(.pill(.secondary)).keyboardShortcut(.cancelAction)
                        Button { model.system.fireNow() } label: { Text("Do it now").frame(width: 120) }
                            .buttonStyle(.pill(.danger))
                    }
                }
                .padding(36)
                .frame(width: 440)
                .floatingPanel()
            }
        }
    }
}

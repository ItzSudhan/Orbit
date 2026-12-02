import AppKit
import SwiftUI

struct FilesScreen: View {
    @Environment(AppModel.self) private var model
    @AppStorage("filesGrid") private var grid = true
    @State private var dropTargeted = false
    @State private var selection: String?

    var body: some View {
        let f = model.files
        Page(title: "Files", subtitle: model.primaryDevice.map { "Browsing \($0.name)" } ?? "Pair your phone to browse its storage") {
            if let d = model.primaryDevice, d.connected {
                ChoicePicker(options: [(true, ""), (false, "")], selection: $grid, icons: ["square.grid.2x2", "list.bullet"], help: "Grid or list")
                CircleButton(icon: "arrow.clockwise", size: 38, help: "Refresh") { f.refresh(d.id) }
                Button { f.pickAndUpload(d.id) } label: { Label("Upload", systemImage: "arrow.up.doc") }
                    .buttonStyle(.pill(.primary))
                    .disabled(f.path.isEmpty)
            }
        } content: {
            if let d = model.primaryDevice, d.connected {
                VStack(alignment: .leading, spacing: 14) {
                    breadcrumb(d.id)
                    Hairline()
                    ZStack {
                        content(d.id)
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                        if dropTargeted {
                            DropHighlight(text: f.path.isEmpty ? "Open a folder to upload" : "Upload to \((f.path as NSString).lastPathComponent)")
                        }
                    }
                    .dropDestination(for: URL.self) { urls, _ in f.upload(d.id, urls: urls); return true } isTargeted: { dropTargeted = $0 }
                }
                .onAppear { if f.entries.isEmpty && !f.loading { f.open(d.id, path: "", push: false) } }
            } else {
                EmptyState(icon: "folder", title: "Phone not connected", text: "Connect your phone to browse its photos, downloads and documents, and to upload files into any folder.")
            }
        }
    }

    private func breadcrumb(_ dev: String) -> some View {
        let f = model.files
        let comps = f.path.split(separator: "/").map(String.init)
        return HStack(spacing: 6) {
            CircleButton(icon: "chevron.left", size: 30, help: "Back") { f.back(dev) }.disabled(f.history.isEmpty)
                .padding(.leading, -6)
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 4) {
                    crumb("Phone", icon: "iphone.gen3", last: comps.isEmpty) { f.open(dev, path: "") }
                    ForEach(Array(comps.enumerated()), id: \.offset) { i, c in
                        Image(systemName: "chevron.right").font(.system(size: 9, weight: .semibold)).foregroundStyle(Theme.inkFaint)
                        crumb(c, last: i == comps.count - 1) { f.open(dev, path: "/" + comps[0...i].joined(separator: "/")) }
                    }
                }
            }
            Spacer()
            if f.loading { ProgressView().controlSize(.small) }
            Text("\(f.entries.count) items").type(.caption).foregroundStyle(Theme.inkMuted)
        }
    }

    private func crumb(_ t: String, icon: String? = nil, last: Bool, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 6) {
                if let icon { Image(systemName: icon).font(.system(size: 12)) }
                Text(t).font(.outfit(14, last ? .semibold : .medium))
            }
            .foregroundStyle(last ? Theme.ink : Theme.inkMuted)
            .padding(.horizontal, 6).frame(height: 30)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    @ViewBuilder private func content(_ dev: String) -> some View {
        let f = model.files
        if let e = f.error {
            EmptyState(icon: "exclamationmark.triangle", title: "Can't open this folder", text: e)
        } else if f.entries.isEmpty && !f.loading {
            EmptyState(icon: "folder", title: "Empty folder", text: f.path.isEmpty ? "The phone didn't report any storage roots." : "Drop files here to upload them.")
        } else if grid {
            ScrollView(showsIndicators: false) {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 128), spacing: 12)], spacing: 14) {
                    ForEach(f.entries) { e in
                        FileTile(entry: e, thumb: f.thumbnails[e.path], selected: selection == e.path, downloaded: f.downloads[e.path] != nil)
                            .onAppear { f.wantThumbnail(dev, e) }
                            .onTapGesture(count: 2) { activate(dev, e) }
                            .simultaneousGesture(TapGesture().onEnded { selection = e.path })
                            .contextMenu { menu(dev, e) }
                    }
                }
                .padding(.vertical, 8)
            }
        } else {
            ScrollView(showsIndicators: false) {
                LazyVStack(spacing: 0) {
                    ForEach(f.entries) { e in
                        ListRow(title: e.name, subtitle: e.dir ? "Folder" : "\(Fmt.bytes(e.size)) · \(e.modified?.formatted(date: .abbreviated, time: .shortened) ?? "")") {
                            if let t = f.thumbnails[e.path] {
                                Image(nsImage: t).resizable().aspectRatio(contentMode: .fill).frame(width: 34, height: 34)
                                    .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                            } else {
                                RowIcon(icon: e.symbol, tint: e.dir ? Theme.primary : Theme.inkMuted, size: 19)
                            }
                        } trailing: {
                            if f.downloads[e.path] != nil { Tag(text: "Downloaded", icon: "checkmark", color: Theme.success) }
                            if !e.dir {
                                CircleButton(icon: "arrow.down.to.line", size: 30, help: "Download") { f.download(dev, e) }
                            } else {
                                Image(systemName: "chevron.right").font(.system(size: 11, weight: .semibold)).foregroundStyle(Theme.inkFaint)
                            }
                        }
                        .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(selection == e.path ? Theme.primary.opacity(0.1) : .clear))
                        .onAppear { f.wantThumbnail(dev, e) }
                        .onTapGesture(count: 2) { activate(dev, e) }
                        .simultaneousGesture(TapGesture().onEnded { selection = e.path })
                        .contextMenu { menu(dev, e) }
                    }
                }
                .padding(.horizontal, -12)
            }
        }
    }

    private func activate(_ dev: String, _ e: RemoteEntry) {
        let f = model.files
        if e.dir { f.open(dev, path: e.path) }
        else if let local = f.downloads[e.path] { NSWorkspace.shared.open(URL(fileURLWithPath: local)) }
        else { f.download(dev, e) }
    }

    @ViewBuilder private func menu(_ dev: String, _ e: RemoteEntry) -> some View {
        let f = model.files
        if e.dir {
            Button("Open") { f.open(dev, path: e.path) }
        } else {
            Button("Download") { f.download(dev, e) }
            if let local = f.downloads[e.path] {
                Button("Open") { NSWorkspace.shared.open(URL(fileURLWithPath: local)) }
                Button("Reveal in Finder") { NSWorkspace.shared.activateFileViewerSelecting([URL(fileURLWithPath: local)]) }
            }
        }
        Divider()
        Button("Copy Path") { NSPasteboard.general.clearContents(); NSPasteboard.general.setString(e.path, forType: .string) }
    }
}

struct FileTile: View {
    let entry: RemoteEntry
    let thumb: NSImage?
    let selected: Bool
    let downloaded: Bool
    @State private var hover = false

    var body: some View {
        VStack(spacing: 8) {
            ZStack(alignment: .bottomTrailing) {
                Group {
                    if let thumb {
                        Image(nsImage: thumb).resizable().aspectRatio(contentMode: .fill)
                            .frame(width: 96, height: 96).clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    } else {
                        Image(systemName: entry.symbol).font(.system(size: 44, weight: .ultraLight))
                            .foregroundStyle(entry.dir ? Theme.primary : Theme.inkMuted)
                            .frame(width: 96, height: 96)
                    }
                }
                if downloaded {
                    Image(systemName: "checkmark.circle.fill").font(.system(size: 16)).foregroundStyle(Theme.success)
                        .background(Circle().fill(Theme.page).padding(1))
                        .offset(x: 4, y: 4)
                }
            }
            VStack(spacing: 1) {
                Text(entry.name).type(.label).foregroundStyle(Theme.ink).lineLimit(2).multilineTextAlignment(.center)
                if !entry.dir { Text(Fmt.bytes(entry.size)).type(.small).foregroundStyle(Theme.inkMuted) }
            }
            .frame(width: 118)
        }
        .padding(8)
        .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(selected ? Theme.primary.opacity(0.12) : (hover ? Theme.hover : .clear)))
        .onHover { hover = $0 }
        .help(entry.dir ? "Double-click to open" : "Double-click to download")
    }
}

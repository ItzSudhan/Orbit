import AppKit
import SwiftUI

struct FilesScreen: View {
    @Environment(AppModel.self) private var model
    @AppStorage("filesGrid") private var grid = true
    @State private var dropTargeted = false
    @State private var selection: String?

    var body: some View {
        let f = model.files
        ScreenScaffold(title: "Files", subtitle: model.primaryDevice.map { "Browsing \($0.name)" } ?? "Pair your phone to browse its storage") {
            if let d = model.primaryDevice, d.connected {
                CircleButton(icon: "arrow.clockwise", help: "Refresh") { f.refresh(d.id) }
                Button { f.pickAndUpload(d.id) } label: { Label("Upload", systemImage: "arrow.up.doc") }
                    .buttonStyle(.pill(.primary))
                    .disabled(f.path.isEmpty)
            }
        } content: {
            if let d = model.primaryDevice, d.connected {
                VStack(spacing: 14) {
                    breadcrumb(d.id)
                    ZStack(alignment: .bottom) {
                        content(d.id)
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                            .card(.surface)
                        if dropTargeted {
                            DropHighlight(text: f.path.isEmpty ? "Open a folder to upload" : "Upload to \((f.path as NSString).lastPathComponent)")
                        }
                        FloatingSwitch(left: "square.grid.2x2", right: "list.bullet", isLeft: $grid)
                            .shadow(color: .black.opacity(0.12), radius: 12, y: 6)
                            .padding(.bottom, 18)
                    }
                    .dropDestination(for: URL.self) { urls, _ in f.upload(d.id, urls: urls); return true } isTargeted: { dropTargeted = $0 }
                }
                .onAppear { if f.entries.isEmpty && !f.loading { f.open(d.id, path: "", push: false) } }
            } else {
                EmptyState(icon: "folder", title: "Phone not connected", text: "Connect your phone to browse its photos, downloads and documents, and to upload files into any folder.")
                    .card(.surface)
            }
        }
    }

    private func breadcrumb(_ dev: String) -> some View {
        let f = model.files
        let comps = f.path.split(separator: "/").map(String.init)
        return HStack(spacing: 8) {
            CircleButton(icon: "arrow.left", size: 44, help: "Back") { f.back(dev) }.disabled(f.history.isEmpty)
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                    crumb("Phone", icon: "iphone.gen3", last: comps.isEmpty) { f.open(dev, path: "") }
                    ForEach(Array(comps.enumerated()), id: \.offset) { i, c in
                        Image(systemName: "chevron.right").font(.system(size: 10, weight: .semibold)).foregroundStyle(Theme.inkFaint)
                        crumb(c, last: i == comps.count - 1) { f.open(dev, path: "/" + comps[0...i].joined(separator: "/")) }
                    }
                }
            }
            Spacer()
            if f.loading { ProgressView().controlSize(.small) }
            StatusChip(text: "\(f.entries.count) items", kind: .raised)
        }
    }

    private func crumb(_ t: String, icon: String? = nil, last: Bool, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 6) {
                if let icon { Image(systemName: icon).font(.system(size: 12)) }
                Text(t).font(.orbit(.label))
            }
            .foregroundStyle(last ? Theme.primaryInk : Theme.ink)
            .padding(.horizontal, 14).frame(height: 36)
            .background(Capsule().fill(last ? Theme.primary : Theme.surfaceRaised))
        }
        .buttonStyle(PressableStyle())
    }

    @ViewBuilder private func content(_ dev: String) -> some View {
        let f = model.files
        if let e = f.error {
            EmptyState(icon: "exclamationmark.triangle", title: "Can't open this folder", text: e)
        } else if f.entries.isEmpty && !f.loading {
            EmptyState(icon: "folder", title: "Empty folder", text: f.path.isEmpty ? "The phone didn't report any storage roots." : "Drop files here to upload them.")
        } else if grid {
            ScrollView(showsIndicators: false) {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 132), spacing: 14)], spacing: 16) {
                    ForEach(f.entries) { e in
                        FileTile(entry: e, thumb: f.thumbnails[e.path], selected: selection == e.path, downloaded: f.downloads[e.path] != nil)
                            .onAppear { f.wantThumbnail(dev, e) }
                            .onTapGesture(count: 2) { activate(dev, e) }
                            .simultaneousGesture(TapGesture().onEnded { selection = e.path })
                            .contextMenu { menu(dev, e) }
                    }
                }
                .padding(20).padding(.bottom, 70)
            }
        } else {
            ScrollView(showsIndicators: false) {
                LazyVStack(spacing: 0) {
                    ForEach(f.entries) { e in
                        ListRow(title: e.name, subtitle: e.dir ? "Folder" : "\(Fmt.bytes(e.size)) · \(e.modified?.formatted(date: .abbreviated, time: .shortened) ?? "")") {
                            Group {
                                if let t = f.thumbnails[e.path] {
                                    Image(nsImage: t).resizable().aspectRatio(contentMode: .fill).frame(width: 42, height: 42).clipShape(Circle())
                                } else {
                                    IconCircle(icon: e.symbol, size: 42, fill: e.dir ? Theme.primary.opacity(0.14) : Theme.surfaceSunken, tint: e.dir ? Theme.primary : Theme.ink)
                                }
                            }
                        } trailing: {
                            if f.downloads[e.path] != nil { StatusChip(text: "Downloaded", icon: "checkmark", kind: .success, compact: true) }
                            if !e.dir {
                                CircleButton(icon: "arrow.down", size: 34, kind: .sunken, help: "Download") { f.download(dev, e) }
                            } else {
                                Image(systemName: "chevron.right").foregroundStyle(Theme.inkFaint)
                            }
                        }
                        .background(RoundedRectangle(cornerRadius: Theme.rMD).fill(selection == e.path ? Theme.primary.opacity(0.1) : .clear).padding(.horizontal, 6))
                        .onAppear { f.wantThumbnail(dev, e) }
                        .onTapGesture(count: 2) { activate(dev, e) }
                        .simultaneousGesture(TapGesture().onEnded { selection = e.path })
                        .contextMenu { menu(dev, e) }
                    }
                }
                .padding(.vertical, 8).padding(.bottom, 70)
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
        VStack(spacing: 10) {
            ZStack(alignment: .topTrailing) {
                Group {
                    if let thumb {
                        Image(nsImage: thumb).resizable().aspectRatio(contentMode: .fill)
                            .frame(width: 108, height: 108).clipShape(RoundedRectangle(cornerRadius: Theme.rMD, style: .continuous))
                    } else {
                        ZStack {
                            RoundedRectangle(cornerRadius: Theme.rMD, style: .continuous).fill(entry.dir ? Theme.primary.opacity(0.12) : Theme.surfaceSunken)
                            Image(systemName: entry.symbol).font(.system(size: 34, weight: .light))
                                .foregroundStyle(entry.dir ? Theme.primary : Theme.inkMuted)
                        }
                        .frame(width: 108, height: 108)
                    }
                }
                if downloaded {
                    Image(systemName: "checkmark").font(.system(size: 10, weight: .bold)).foregroundStyle(.white)
                        .frame(width: 22, height: 22).background(Circle().fill(Theme.success)).offset(x: 6, y: -6)
                }
            }
            VStack(spacing: 1) {
                Text(entry.name).type(.label).foregroundStyle(Theme.ink).lineLimit(2).multilineTextAlignment(.center)
                if !entry.dir { Text(Fmt.bytes(entry.size)).type(.small).foregroundStyle(Theme.inkMuted) }
            }
            .frame(width: 124)
        }
        .padding(8)
        .background(RoundedRectangle(cornerRadius: Theme.rMD + 4, style: .continuous).fill(selected ? Theme.primary.opacity(0.12) : (hover ? Theme.surfaceSunken.opacity(0.6) : .clear)))
        .onHover { hover = $0 }
        .help(entry.dir ? "Double-click to open" : "Double-click to download")
    }
}

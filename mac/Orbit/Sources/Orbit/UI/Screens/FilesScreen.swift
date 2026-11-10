import AppKit
import SwiftUI

struct FilesScreen: View {
    @Environment(AppModel.self) private var model
    @AppStorage("filesGrid") private var grid = true
    @State private var dropTargeted = false
    @State private var selection: String?

    var body: some View {
        let f = model.files
        VStack(alignment: .leading, spacing: 16) {
            HStack(alignment: .bottom) {
                SectionHeader(title: "Files", subtitle: model.primaryDevice.map { "Browsing \($0.name)" } ?? "Pair your phone to browse its storage")
                Spacer()
                if let d = model.primaryDevice, d.connected {
                    Picker("", selection: $grid) {
                        Image(systemName: "square.grid.2x2").tag(true)
                        Image(systemName: "list.bullet").tag(false)
                    }
                    .pickerStyle(.segmented).frame(width: 90)
                    Button { f.refresh(d.id) } label: { Image(systemName: "arrow.clockwise") }.buttonStyle(OrbitButtonStyle())
                    Button { f.pickAndUpload(d.id) } label: { Label("Upload", systemImage: "arrow.up.doc") }
                        .buttonStyle(OrbitButtonStyle(prominent: true))
                        .disabled(f.path.isEmpty)
                }
            }
            if let d = model.primaryDevice, d.connected {
                breadcrumb(d.id)
                ZStack {
                    content(d.id)
                    if dropTargeted {
                        RoundedRectangle(cornerRadius: 26, style: .continuous)
                            .strokeBorder(Theme.periwinkle, style: StrokeStyle(lineWidth: 2, dash: [8, 6]))
                            .background(RoundedRectangle(cornerRadius: 26).fill(Theme.periwinkle.opacity(0.06)))
                            .overlay(Label(f.path.isEmpty ? "Open a folder to upload" : "Upload to \((f.path as NSString).lastPathComponent)", systemImage: "arrow.up.doc.fill")
                                .font(.system(size: 15, weight: .semibold)).foregroundStyle(Theme.periwinkle))
                            .allowsHitTesting(false)
                    }
                }
                .frame(maxHeight: .infinity)
                .glass(26)
                .dropDestination(for: URL.self) { urls, _ in f.upload(d.id, urls: urls); return true } isTargeted: { dropTargeted = $0 }
                .onAppear { if f.entries.isEmpty && !f.loading { f.open(d.id, path: "", push: false) } }
            } else {
                EmptyState(icon: "folder", title: "Phone not connected", text: "Connect your phone to browse its photos, downloads and documents, and to upload files into any folder.")
            }
        }
        .padding(.horizontal, 30).padding(.top, 10).padding(.bottom, 22)
    }

    private func breadcrumb(_ dev: String) -> some View {
        let f = model.files
        let comps = f.path.split(separator: "/").map(String.init)
        return HStack(spacing: 6) {
            Button { f.back(dev) } label: { Image(systemName: "chevron.left") }
                .buttonStyle(OrbitButtonStyle()).disabled(f.history.isEmpty)
            Button("Phone") { f.open(dev, path: "") }.buttonStyle(.plain).font(.system(size: 13, weight: .semibold)).foregroundStyle(Theme.periwinkle)
            ForEach(Array(comps.enumerated()), id: \.offset) { i, c in
                Image(systemName: "chevron.right").font(.system(size: 9, weight: .bold)).foregroundStyle(Color.fg.opacity(0.3))
                Button(c) { f.open(dev, path: "/" + comps[0...i].joined(separator: "/")) }
                    .buttonStyle(.plain).font(.system(size: 13, weight: i == comps.count - 1 ? .bold : .medium))
                    .foregroundStyle(i == comps.count - 1 ? Color.fg : Theme.periwinkle)
            }
            Spacer()
            if f.loading { ProgressView().controlSize(.small) }
            Text("\(f.entries.count) items").font(.system(size: 11)).foregroundStyle(Color.fg.opacity(0.45))
        }
    }

    @ViewBuilder private func content(_ dev: String) -> some View {
        let f = model.files
        if let e = f.error {
            EmptyState(icon: "exclamationmark.folder", title: "Can't open this folder", text: e)
        } else if f.entries.isEmpty && !f.loading {
            EmptyState(icon: "folder", title: "Empty folder", text: f.path.isEmpty ? "The phone didn't report any storage roots." : "Drop files here to upload them.")
        } else if grid {
            ScrollView(showsIndicators: false) {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 130), spacing: 16)], spacing: 18) {
                    ForEach(f.entries) { e in
                        FileTile(entry: e, thumb: f.thumbnails[e.path], selected: selection == e.path, downloaded: f.downloads[e.path] != nil)
                            .onAppear { f.wantThumbnail(dev, e) }
                            .onTapGesture(count: 2) { activate(dev, e) }
                            .simultaneousGesture(TapGesture().onEnded { selection = e.path })
                            .contextMenu { menu(dev, e) }
                    }
                }
                .padding(20)
            }
        } else {
            List(f.entries, selection: $selection) { e in
                HStack(spacing: 12) {
                    Group {
                        if let t = f.thumbnails[e.path] { Image(nsImage: t).resizable().aspectRatio(contentMode: .fill) }
                        else { Image(systemName: e.symbol).foregroundStyle(e.dir ? Theme.periwinkle : Color.fg.opacity(0.55)) }
                    }
                    .frame(width: 26, height: 26).clipShape(RoundedRectangle(cornerRadius: 5))
                    Text(e.name).foregroundStyle(Color.fg).lineLimit(1)
                    Spacer()
                    if f.downloads[e.path] != nil { Image(systemName: "checkmark.circle.fill").foregroundStyle(Theme.mint) }
                    Text(e.dir ? "—" : Fmt.bytes(e.size)).foregroundStyle(Color.fg.opacity(0.5)).frame(width: 80, alignment: .trailing)
                    Text(e.modified?.formatted(date: .abbreviated, time: .shortened) ?? "").foregroundStyle(Color.fg.opacity(0.5)).frame(width: 150, alignment: .trailing)
                }
                .font(.system(size: 12))
                .tag(e.path)
                .onAppear { f.wantThumbnail(dev, e) }
                .contextMenu { menu(dev, e) }
                .onTapGesture(count: 2) { activate(dev, e) }
            }
            .scrollContentBackground(.hidden)
            .padding(8)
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
                            .frame(width: 104, height: 104).clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                    } else {
                        ZStack {
                            RoundedRectangle(cornerRadius: 16, style: .continuous).fill(entry.dir ? Theme.periwinkle.opacity(0.12) : Color.inset)
                            Image(systemName: entry.symbol).font(.system(size: 36, weight: .light))
                                .foregroundStyle(entry.dir ? Theme.periwinkle : Color.fg.opacity(0.5))
                        }
                        .frame(width: 104, height: 104)
                    }
                }
                .shadow(color: Color.cardShadow, radius: hover ? 12 : 6, y: 4)
                if downloaded {
                    Image(systemName: "checkmark.circle.fill").font(.system(size: 18)).foregroundStyle(.white, Theme.mint).offset(x: 4, y: 4)
                }
            }
            VStack(spacing: 1) {
                Text(entry.name).font(.system(size: 12, weight: .medium)).foregroundStyle(Color.fg).lineLimit(2).multilineTextAlignment(.center)
                if !entry.dir { Text(Fmt.bytes(entry.size)).font(.system(size: 10)).foregroundStyle(Color.fg.opacity(0.45)) }
            }
            .frame(width: 124)
        }
        .padding(6)
        .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(selected ? Theme.periwinkle.opacity(0.12) : (hover ? Color.fg.opacity(0.04) : .clear)))
        .scaleEffect(hover ? 1.03 : 1)
        .animation(.spring(response: 0.3, dampingFraction: 0.7), value: hover)
        .onHover { hover = $0 }
        .help(entry.dir ? "Double-click to open" : "Double-click to download")
    }
}

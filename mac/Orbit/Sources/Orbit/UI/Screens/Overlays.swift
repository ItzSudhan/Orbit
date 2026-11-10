import AppKit
import OrbitCore
import SwiftUI

/// "See all": every capability as a button, grouped.
struct ActionsSheet: View {
    @Environment(AppModel.self) private var model
    @State private var shareText = ""

    var body: some View {
        ModalBackdrop(onDismiss: { model.showActions = false }) {
            VStack(alignment: .leading, spacing: 18) {
                HStack {
                    VStack(alignment: .leading, spacing: 3) {
                        Text("All actions").font(.system(size: 26, weight: .bold)).foregroundStyle(Color.fg)
                        Text(model.primaryDevice.map { "for \($0.name)" } ?? "No phone connected").font(.system(size: 13)).foregroundStyle(Color.fg.opacity(0.5))
                    }
                    Spacer()
                    Button { model.showActions = false } label: { Image(systemName: "xmark") }
                        .buttonStyle(OrbitButtonStyle()).keyboardShortcut(.cancelAction)
                }
                ScrollView(showsIndicators: false) {
                    VStack(alignment: .leading, spacing: 20) {
                        if let d = model.primaryDevice { groups(d) }
                        group("This Mac") {
                            tile("command", "Commands", Theme.violet) { go(.commands) }
                            tile("qrcode", "Pair device", Theme.periwinkle) { model.showActions = false; model.openQR() }
                            tile("safari", "Discover", Theme.cyan) { go(.discover) }
                            tile("arrow.up.arrow.down.circle", "Transfers", Theme.mint) { go(.transfers) }
                            tile("bell", "Notifications", Theme.pink) { go(.notifications) }
                            tile("gearshape", "Settings", Color.fg.opacity(0.6)) { go(.settings) }
                        }
                    }
                    .padding(.bottom, 6)
                }
            }
            .padding(28)
            .frame(width: 760, height: 640)
            .glass(32)
        }
    }

    private func go(_ s: AppSection) {
        model.showActions = false
        withAnimation { model.section = s }
    }

    @ViewBuilder private func groups(_ d: DeviceInfo) -> some View {
        let id = d.id
        let p = model.phone
        group("Essentials") {
            tile("dot.radiowaves.left.and.right", "Ping", Theme.cyan) { model.ping(id) }
            tile("mappin.circle.fill", "Find / Ring", Theme.pink) { model.findPhone(id) }
            tile("speaker.slash", "Stop ringing", Theme.pink) { model.stopFindPhone(id) }
            tile("list.clipboard.fill", "Send clipboard", Theme.violet) { model.sendClipboard(id) }
            tile("paperplane.fill", "Send files", Theme.mint) { model.pickAndSendFiles(id) }
            tile("link", "Share clipboard link", Theme.amber) {
                if let s = NSPasteboard.general.string(forType: .string), !s.isEmpty {
                    if let u = URL(string: s), u.scheme?.hasPrefix("http") == true { model.shareURL(id, s) } else { model.shareText(id, s) }
                    model.toast("paperplane.fill", "Shared with \(d.name)", s)
                }
            }
        }
        group("Phone screen & camera") {
            tile("iphone.gen3", "Live view", Theme.periwinkle) { go(.phone) }
            tile("camera.viewfinder", "Screenshot", Theme.cyan) { p.requestScreenshot(id) }
            tile("camera.fill", "Photo", Theme.mint) { p.takePhoto(id, front: false) }
            tile("person.crop.square", "Selfie", Theme.pink) { p.takePhoto(id, front: true) }
            tile("chevron.backward", "Back", Color.fg.opacity(0.6)) { p.key(id, "back") }
            tile("circle", "Home", Color.fg.opacity(0.6)) { p.key(id, "home") }
            tile("square.on.square", "Recents", Color.fg.opacity(0.6)) { p.key(id, "recents") }
            tile("bell.badge", "Shade", Color.fg.opacity(0.6)) { p.key(id, "notifications") }
        }
        group("Power & sound") {
            tile("lock.fill", "Lock phone", Theme.violet) { p.power(id, "lock") }
            tile("power", "Power menu", Theme.red) { p.power(id, "powermenu") }
            tile("bell", "Normal", Theme.cyan) { p.setRinger(id, "normal") }
            tile("iphone.radiowaves.left.and.right", "Vibrate", Theme.amber) { p.setRinger(id, "vibrate") }
            tile("bell.slash", "Silent", Theme.red) { p.setRinger(id, "silent") }
            tile("moon.fill", (p.status[id]?.dnd ?? false) ? "DND off" : "DND on", Theme.violet) { p.setDnd(id, !(p.status[id]?.dnd ?? false)) }
            tile("speaker.minus", "Volume −", Theme.cyan) { p.key(id, "volume_down") }
            tile("speaker.plus", "Volume +", Theme.cyan) { p.key(id, "volume_up") }
        }
        group("Communicate & files") {
            tile("message.fill", "Messages", Theme.mint) { go(.messages) }
            tile("person.2.fill", "Sync contacts", Theme.cyan) { model.send(id, "contacts.request", [:]); model.toast("person.2.fill", "Syncing contacts…") }
            tile("folder.fill", "Browse files", Theme.amber) { go(.files) }
            tile("play.circle.fill", "Media", Theme.pink) { go(.media) }
            tile("playpause.fill", "Play / pause", Theme.violet) { model.media.sendAction(id, "playpause") }
            tile("info.circle", "System info", Color.fg.opacity(0.6)) { model.send(id, "system.info.request", [:]); go(.phone) }
        }
    }

    private func group<C: View>(_ title: String, @ViewBuilder _ content: () -> C) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(title).font(.system(size: 14, weight: .bold)).foregroundStyle(Color.fg.opacity(0.75))
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 10), count: 6), spacing: 10) { content() }
        }
    }

    private func tile(_ icon: String, _ title: String, _ tint: Color, _ action: @escaping () -> Void) -> some View {
        ActionTile(icon: icon, title: title, tint: tint, disabled: false, action: action)
    }
}

/// Quick Look–style viewer for screenshots / photos from the phone.
struct ViewerOverlay: View {
    @Environment(AppModel.self) private var model
    let item: ViewerItem

    var body: some View {
        let url = URL(fileURLWithPath: item.path)
        ModalBackdrop(onDismiss: { model.phone.viewer = nil }) {
            VStack(spacing: 16) {
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(item.title).font(.system(size: 20, weight: .bold)).foregroundStyle(Color.fg)
                        Text("\(item.subtitle) · \(url.lastPathComponent)").font(.system(size: 12)).foregroundStyle(Color.fg.opacity(0.5)).lineLimit(1)
                    }
                    Spacer()
                    Button { NSWorkspace.shared.open(url) } label: { Label("Open", systemImage: "arrow.up.forward.app") }.buttonStyle(OrbitButtonStyle())
                    Button { NSWorkspace.shared.activateFileViewerSelecting([url]) } label: { Label("Reveal", systemImage: "folder") }.buttonStyle(OrbitButtonStyle())
                    Button {
                        if let img = NSImage(contentsOf: url) { NSPasteboard.general.clearContents(); NSPasteboard.general.writeObjects([img]) }
                        model.toast("doc.on.doc.fill", "Image copied", nil, .success)
                    } label: { Label("Copy", systemImage: "doc.on.doc") }.buttonStyle(OrbitButtonStyle())
                    Button { model.phone.viewer = nil } label: { Image(systemName: "xmark") }
                        .buttonStyle(OrbitButtonStyle(prominent: true)).keyboardShortcut(.cancelAction)
                }
                if let img = NSImage(contentsOf: url) {
                    Image(nsImage: img).resizable().interpolation(.high).aspectRatio(contentMode: .fit)
                        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                        .shadow(color: Color.cardShadow.opacity(2), radius: 20, y: 10)
                        .frame(maxWidth: 1000, maxHeight: 620)
                        .onDrag { NSItemProvider(contentsOf: url) ?? NSItemProvider() }
                } else {
                    Text("Couldn't open the image").foregroundStyle(Color.fg.opacity(0.5)).frame(height: 300)
                }
            }
            .padding(24)
            .frame(maxWidth: 1060)
            .glass(30)
            .padding(40)
        }
    }
}

/// Big countdown banner for a delayed `system.power` from the phone.
struct PowerCountdownBanner: View {
    @Environment(AppModel.self) private var model
    let c: PowerCountdown

    var body: some View {
        ModalBackdrop {
            TimelineView(.periodic(from: .now, by: 0.25)) { ctx in
                let left = max(0, Int(ceil(c.fireAt.timeIntervalSince(ctx.date))))
                VStack(spacing: 18) {
                    ZStack {
                        Circle().stroke(Color.fg.opacity(0.08), lineWidth: 10).frame(width: 150, height: 150)
                        Circle().trim(from: 0, to: CGFloat(max(0, c.fireAt.timeIntervalSince(ctx.date))) / 60)
                            .stroke(Theme.red, style: StrokeStyle(lineWidth: 10, lineCap: .round))
                            .rotationEffect(.degrees(-90)).frame(width: 150, height: 150)
                        Text("\(left)").font(.system(size: 60, weight: .bold, design: .rounded)).foregroundStyle(Color.fg)
                            .contentTransition(.numericText(countsDown: true))
                    }
                    VStack(spacing: 6) {
                        Text("\(SystemController.title(c.action)) in \(left) s").font(.system(size: 26, weight: .bold)).foregroundStyle(Color.fg)
                        Text("Requested from \(c.from)").font(.system(size: 13)).foregroundStyle(Color.fg.opacity(0.55))
                    }
                    HStack(spacing: 12) {
                        Button { model.system.cancelCountdown() } label: { Text("Cancel").frame(width: 130) }
                            .buttonStyle(OrbitButtonStyle(tint: Theme.periwinkle, prominent: true)).keyboardShortcut(.cancelAction)
                        Button { model.system.fireNow() } label: { Text("Do it now").frame(width: 130) }
                            .buttonStyle(OrbitButtonStyle(tint: Theme.red, prominent: true))
                    }
                }
                .padding(36)
                .frame(width: 460)
                .glass(32)
            }
        }
    }
}

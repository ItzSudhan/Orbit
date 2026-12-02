import AppKit
import SwiftUI

struct MediaScreen: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        @Bindable var settings = model.settings
        let phones = model.pairedDevices.filter { model.media.phone[$0.id].map { !$0.isEmpty } ?? false }
        ScreenScaffold(title: "Media", subtitle: "Control your phone's player, and let your phone control this Mac", maxWidth: 1200, scrolls: true) {
            if let d = model.primaryDevice, d.connected {
                CircleButton(icon: "arrow.clockwise", help: "Refresh") { model.send(d.id, "media.request", [:]); model.media.refreshMac { _ in } }
            }
        } content: {
            VStack(alignment: .leading, spacing: Theme.gap) {
                if phones.isEmpty {
                    HStack(spacing: 18) {
                        IconCircle(icon: "music.note", size: 64, fill: .white.opacity(0.2), tint: .white)
                        VStack(alignment: .leading, spacing: 3) {
                            Text("Nothing playing on your phone").type(.title2).foregroundStyle(.white)
                            Text("Start music on the phone and it shows up here with artwork and controls.").type(.body).foregroundStyle(.white.opacity(0.75))
                        }
                        Spacer()
                    }
                    .padding(28)
                    .card(.primary, radius: Theme.rXL)
                } else {
                    ForEach(phones, id: \.id) { d in
                        NowPlayingCard(deviceId: d.id, state: model.media.phone[d.id]!, tone: .primary)
                    }
                }

                SectionTitle(title: "This Mac", caption: "Music and Spotify") {
                    Toggle(isOn: $settings.shareMacMedia) { Text("Share with phone").type(.label).foregroundStyle(Theme.ink) }
                        .toggleStyle(.orbit).fixedSize()
                }
                .padding(.top, 10)
                if let mac = model.media.mac {
                    NowPlayingCard(deviceId: nil, state: mac, tone: .surface)
                } else {
                    ListContainer {
                        ListRow(title: model.media.automationDenied ? "Orbit can't read Music or Spotify" : "Nothing playing on this Mac",
                                subtitle: model.media.automationDenied
                                    ? "Allow Orbit under System Settings → Privacy & Security → Automation."
                                    : "When Music or Spotify plays, your phone can see and control it.", subtitleLines: 2) {
                            IconCircle(icon: model.media.automationDenied ? "lock" : "laptopcomputer", size: 42)
                        } trailing: {
                            if model.media.automationDenied {
                                Button("Open Settings") {
                                    NSWorkspace.shared.open(URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_Automation")!)
                                }
                                .buttonStyle(.pill(.accent, compact: true))
                            }
                        }
                    }
                }
            }
        }
        .onAppear { model.media.refreshMac { _ in } }
    }
}

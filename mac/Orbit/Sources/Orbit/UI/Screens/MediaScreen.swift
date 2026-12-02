import AppKit
import SwiftUI

struct MediaScreen: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        @Bindable var settings = model.settings
        let phones = model.pairedDevices.filter { model.media.phone[$0.id].map { !$0.isEmpty } ?? false }
        Page(title: "Media", subtitle: "Control your phone's player, and let your phone control this Mac", maxWidth: 1100, scrolls: true) {
            if let d = model.primaryDevice, d.connected {
                CircleButton(icon: "arrow.clockwise", size: 38, help: "Refresh") { model.send(d.id, "media.request", [:]); model.media.refreshMac { _ in } }
            }
        } content: {
            VStack(alignment: .leading, spacing: 0) {
                if phones.isEmpty {
                    HStack(spacing: 32) {
                        Artwork(state: nil, size: 168, radius: 22)
                        VStack(alignment: .leading, spacing: 6) {
                            Text("Phone").type(.label).foregroundStyle(Theme.primary)
                            Text("Nothing playing on your phone").type(.title1).foregroundStyle(Theme.ink)
                            Text("Start music on the phone and it shows up here with artwork and controls.").type(.body).foregroundStyle(Theme.inkMuted)
                        }
                        Spacer()
                    }
                } else {
                    ForEach(Array(phones.enumerated()), id: \.element.id) { i, d in
                        if i > 0 { Hairline().padding(.vertical, 28) }
                        NowPlayingView(deviceId: d.id, state: model.media.phone[d.id]!)
                    }
                }

                Hairline().padding(.vertical, 32)

                FlatSection(title: "This Mac", caption: "Music and Spotify") {
                    Toggle(isOn: $settings.shareMacMedia) { Text("Share with phone").type(.label).foregroundStyle(Theme.ink) }
                        .toggleStyle(.orbit).fixedSize()
                } content: {
                    if let mac = model.media.mac {
                        NowPlayingView(deviceId: nil, state: mac).padding(.top, 8)
                    } else {
                        ListRow(title: model.media.automationDenied ? "Orbit can't read Music or Spotify" : "Nothing playing on this Mac",
                                subtitle: model.media.automationDenied
                                    ? "Allow Orbit under System Settings → Privacy & Security → Automation."
                                    : "When Music or Spotify plays, your phone can see and control it.", subtitleLines: 2, hoverable: false) {
                            RowIcon(icon: model.media.automationDenied ? "lock" : "laptopcomputer", tint: Theme.inkMuted)
                        } trailing: {
                            if model.media.automationDenied {
                                Button("Open Settings") {
                                    NSWorkspace.shared.open(URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_Automation")!)
                                }
                                .buttonStyle(.pill(.secondary, compact: true))
                            }
                        }
                        .padding(.horizontal, -12)
                    }
                }
            }
        }
        .onAppear { model.media.refreshMac { _ in } }
    }
}

import AppKit
import SwiftUI

// MARK: - Release notes

/// Renders a GitHub release body: headings, bullet / numbered lists and paragraphs, with inline
/// markdown (bold, italics, code, links) via `AttributedString(markdown:)`.
struct ReleaseNotesView: View {
    let markdown: String
    var compact = false

    private enum Block: Hashable {
        case heading(Int, String)
        case bullet(Int, String)
        case numbered(String, String)
        case paragraph(String)
    }

    var body: some View {
        let blocks = Self.parse(markdown)
        if blocks.isEmpty {
            Text("No release notes.").type(.body).foregroundStyle(Theme.inkMuted)
        } else {
            VStack(alignment: .leading, spacing: compact ? 5 : 7) {
                ForEach(Array(blocks.enumerated()), id: \.offset) { i, b in
                    switch b {
                    case .heading(let level, let t):
                        Text(Self.inline(t))
                            .type(level <= 2 ? .headline : .label)
                            .foregroundStyle(Theme.ink)
                            .padding(.top, i == 0 ? 0 : 6)
                    case .bullet(let indent, let t):
                        HStack(alignment: .firstTextBaseline, spacing: 8) {
                            Circle().fill(Theme.primary).frame(width: 5, height: 5).alignmentGuide(.firstTextBaseline) { $0[.bottom] + 4 }
                            Text(Self.inline(t)).type(compact ? .caption : .body).foregroundStyle(Theme.ink)
                        }
                        .padding(.leading, CGFloat(indent) * 16)
                    case .numbered(let n, let t):
                        HStack(alignment: .firstTextBaseline, spacing: 6) {
                            Text(n).type(compact ? .caption : .body).foregroundStyle(Theme.primary).monospacedDigit()
                            Text(Self.inline(t)).type(compact ? .caption : .body).foregroundStyle(Theme.ink)
                        }
                    case .paragraph(let t):
                        Text(Self.inline(t)).type(compact ? .caption : .body).foregroundStyle(Theme.inkMuted)
                    }
                }
            }
            .tint(Theme.primary)
            .textSelection(.enabled)
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    static func inline(_ s: String) -> AttributedString {
        (try? AttributedString(markdown: s, options: .init(interpretedSyntax: .inlineOnlyPreservingWhitespace))) ?? AttributedString(s)
    }

    private static func parse(_ md: String) -> [Block] {
        var out: [Block] = []
        var para: [String] = []
        func flush() {
            if !para.isEmpty { out.append(.paragraph(para.joined(separator: " "))); para = [] }
        }
        for raw in md.replacingOccurrences(of: "\r\n", with: "\n").split(separator: "\n", omittingEmptySubsequences: false) {
            let line = String(raw)
            let t = line.trimmingCharacters(in: .whitespaces)
            if t.isEmpty || t.hasPrefix("<!--") || t.allSatisfy({ $0 == "-" || $0 == "*" || $0 == "_" }) && t.count >= 3 {
                flush(); continue
            }
            if t.hasPrefix("#") {
                flush()
                let level = t.prefix(while: { $0 == "#" }).count
                out.append(.heading(level, t.dropFirst(level).trimmingCharacters(in: .whitespaces)))
            } else if t.hasPrefix("- ") || t.hasPrefix("* ") || t.hasPrefix("+ ") {
                flush()
                let indent = line.prefix(while: { $0 == " " || $0 == "\t" }).count / 2
                out.append(.bullet(min(indent, 3), String(t.dropFirst(2))))
            } else if let dot = t.firstIndex(of: "."), t[..<dot].allSatisfy(\.isNumber), !t[..<dot].isEmpty,
                      t[t.index(after: dot)...].hasPrefix(" ") {
                flush()
                out.append(.numbered(String(t[...dot]), t[t.index(after: dot)...].trimmingCharacters(in: .whitespaces)))
            } else {
                para.append(t)
            }
        }
        flush()
        return out
    }
}

enum UpdateFmt {
    static func date(_ d: Date?) -> String {
        guard let d else { return "" }
        return d.formatted(date: .abbreviated, time: .omitted)
    }

    static func ago(_ d: Date?) -> String {
        guard let d else { return "Never" }
        if Date().timeIntervalSince(d) < 60 { return "Just now" }
        let f = RelativeDateTimeFormatter()
        f.unitsStyle = .full
        return f.localizedString(for: d, relativeTo: Date())
    }
}

// MARK: - Settings → Updates

/// Body of the Settings "Updates" card (the card chrome comes from SettingsScreen).
struct UpdatesSection: View {
    @Environment(AppModel.self) private var model
    @State private var expanded: Set<String> = []

    var body: some View {
        @Bindable var s = model.settings
        let u = model.updater
        VStack(alignment: .leading, spacing: 18) {
            HStack(spacing: 14) {
                AppIconImage().frame(width: 46, height: 46)
                VStack(alignment: .leading, spacing: 2) {
                    Text("Orbit \(u.currentVersion)").type(.headline).foregroundStyle(Theme.ink)
                    Text("Last checked: \(UpdateFmt.ago(s.updateLastChecked))").type(.caption).foregroundStyle(Theme.inkMuted)
                }
                Spacer()
                statusChip
            }

            Toggle(isOn: $s.autoCheckUpdates) {
                VStack(alignment: .leading, spacing: 1) {
                    Text("Check for updates automatically").type(.label).foregroundStyle(Theme.ink)
                    Text("Shortly after launch and every 12 hours, from GitHub Releases").type(.caption).foregroundStyle(Theme.inkMuted)
                }
            }
            .toggleStyle(.orbit)
            .onChange(of: s.autoCheckUpdates) { _, on in u.setAutoCheck(on) }

            HStack(spacing: 8) {
                Button { u.check(userInitiated: true) } label: {
                    HStack(spacing: 7) {
                        if u.checkState == .checking { ProgressView().controlSize(.small).tint(Theme.primaryInk) }
                        else { Image(systemName: "arrow.clockwise") }
                        Text(u.checkState == .checking ? "Checking…" : "Check now")
                    }
                }
                .buttonStyle(.pill(.primary, compact: true))
                .disabled(u.checkState == .checking || u.busy)
                if let a = u.available {
                    Button { u.showSheet = true } label: { Label("Update to \(a.version)…", systemImage: "arrow.down.circle") }
                        .buttonStyle(.pill(.accent, compact: true))
                }
                Spacer()
            }

            if case .failed(let msg) = u.checkState { calmNote("wifi.exclamationmark", msg) }
            switch u.phase {
            case .failed(let msg): calmNote("exclamationmark.circle", "Update failed: \(msg)")
            case .manual(let msg): calmNote("info.circle", msg)
            default: EmptyView()
            }

            if !u.history.isEmpty {
                VStack(alignment: .leading, spacing: 10) {
                    Text("What's new").type(.label).foregroundStyle(Theme.ink)
                    VStack(spacing: 0) {
                        ForEach(Array(u.history.enumerated()), id: \.element.id) { i, r in
                            releaseRow(r, open: expanded.contains(r.id) || (expanded.isEmpty && i == 0))
                            if i < u.history.count - 1 {
                                Rectangle().fill(Theme.surface).frame(height: 1).padding(.horizontal, 16)
                            }
                        }
                    }
                    .card(.sunken, radius: Theme.rMD, shadow: false)
                }
            }
        }
        .onAppear { u.loadHistoryIfStale() }
    }

    @ViewBuilder private var statusChip: some View {
        let u = model.updater
        if u.checkState == .checking {
            StatusChip(text: "Checking", icon: "arrow.clockwise", kind: .sunken, compact: true)
        } else if let a = u.available {
            StatusChip(text: "\(a.version) available", icon: "arrow.down.circle", kind: .accent, compact: true)
        } else if u.latest != nil {
            StatusChip(text: "Up to date", icon: "checkmark", kind: .success, compact: true)
        }
    }

    private func calmNote(_ icon: String, _ text: String) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 8) {
            Image(systemName: icon).font(.system(size: 12, weight: .medium)).foregroundStyle(Theme.inkMuted)
            Text(text).type(.caption).foregroundStyle(Theme.inkMuted).fixedSize(horizontal: false, vertical: true)
        }
        .padding(.horizontal, 14).padding(.vertical, 10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: Theme.rMD, style: .continuous).fill(Theme.surfaceSunken))
    }

    private func releaseRow(_ r: Release, open: Bool) -> some View {
        let current = SemVer.compare(r.version, model.updater.currentVersion) == .orderedSame
        return VStack(alignment: .leading, spacing: 10) {
            Button {
                withAnimation(Theme.spring) {
                    if expanded.isEmpty, let first = model.updater.history.first { expanded.insert(first.id) }
                    if expanded.contains(r.id) { expanded.remove(r.id) } else { expanded.insert(r.id) }
                }
            } label: {
                HStack(spacing: 10) {
                    StatusChip(text: r.tag, kind: current ? .primary : .raised, compact: true)
                    if current { Text("Installed").type(.caption).foregroundStyle(Theme.primary) }
                    Spacer()
                    Text(UpdateFmt.date(r.publishedAt)).type(.caption).foregroundStyle(Theme.inkMuted)
                    Image(systemName: "chevron.down").font(.system(size: 11, weight: .semibold)).foregroundStyle(Theme.inkMuted)
                        .rotationEffect(.degrees(open ? 0 : -90))
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            if open {
                ReleaseNotesView(markdown: r.body, compact: true)
                    .transition(.opacity)
            }
        }
        .padding(.horizontal, 16).padding(.vertical, 12)
    }
}

// MARK: - Home banner

struct UpdateBanner: View {
    @Environment(AppModel.self) private var model
    let release: Release

    var body: some View {
        HStack(spacing: 16) {
            IconCircle(icon: "arrow.down.circle", size: 48, fill: Theme.surfaceRaised, tint: Theme.ink)
            VStack(alignment: .leading, spacing: 2) {
                Text("Orbit \(release.version) is available").type(.headline).foregroundStyle(Theme.accentInk)
                Text(subtitle).type(.caption).foregroundStyle(Theme.accentInk.opacity(0.6)).lineLimit(1)
            }
            Spacer()
            Button { model.updater.showSheet = true } label: { Text("What's new") }
                .buttonStyle(.pill(.secondary, compact: true))
            Button { model.updater.showSheet = true } label: { Label("Update", systemImage: "arrow.down") }
                .buttonStyle(.pill(.primary, compact: true))
            CircleButton(icon: "xmark", size: 34, help: "Dismiss") {
                withAnimation(Theme.spring) { model.updater.dismissBanner() }
            }
        }
        .padding(.horizontal, 18).padding(.vertical, 14)
        .card(.accent)
    }

    private var subtitle: String {
        var parts = ["You have \(model.updater.currentVersion)"]
        let d = UpdateFmt.date(release.publishedAt)
        if !d.isEmpty { parts.append("released \(d)") }
        return parts.joined(separator: " · ")
    }
}

// MARK: - Update sheet

struct UpdateSheet: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let u = model.updater
        ModalBackdrop(onDismiss: { if !u.busy { close() } }) {
            if let r = u.available ?? u.latest {
                VStack(alignment: .leading, spacing: 18) {
                    HStack(spacing: 14) {
                        AppIconImage().frame(width: 58, height: 58)
                        VStack(alignment: .leading, spacing: 3) {
                            Text("Orbit \(r.version)").type(.title1).foregroundStyle(Theme.ink)
                            Text(meta(r)).type(.caption).foregroundStyle(Theme.inkMuted).lineLimit(1)
                        }
                        Spacer()
                        if u.available != nil { StatusChip(text: "New", icon: "sparkles", kind: .accent) }
                        CircleButton(icon: "xmark", size: 44, help: "Close") { close() }
                            .keyboardShortcut(.cancelAction)
                            .disabled(u.busy)
                    }
                    Text("What's new").type(.label).foregroundStyle(Theme.inkMuted)
                    ScrollView(showsIndicators: true) {
                        ReleaseNotesView(markdown: r.body).padding(20)
                    }
                    .frame(maxHeight: 320)
                    .fixedSize(horizontal: false, vertical: true)
                    .card(.sunken, radius: Theme.rLG, shadow: false)
                    footer(r)
                }
                .padding(28)
                .frame(width: 640)
                .background(RoundedRectangle(cornerRadius: Theme.rXL, style: .continuous).fill(Theme.surface))
                .shadow(color: .black.opacity(0.18), radius: 40, y: 20)
            }
        }
        .animation(Theme.spring, value: u.phase)
    }

    private func close() {
        model.updater.showSheet = false
        model.updater.resetPhase()
    }

    private func meta(_ r: Release) -> String {
        var parts: [String] = []
        let d = UpdateFmt.date(r.publishedAt)
        if !d.isEmpty { parts.append("Released \(d)") }
        if let a = r.macAsset { parts.append(Fmt.bytes(UInt64(max(0, a.size)))) }
        parts.append("you have \(model.updater.currentVersion)")
        return parts.joined(separator: " · ")
    }

    @ViewBuilder private func footer(_ r: Release) -> some View {
        let u = model.updater
        switch u.phase {
        case .downloading(let f):
            VStack(alignment: .leading, spacing: 10) {
                ProgressBar(value: f)
                HStack {
                    Text(downloadText(r, f)).type(.caption).foregroundStyle(Theme.inkMuted).monospacedDigit()
                    Spacer()
                    Button("Cancel") { u.cancelDownload() }.buttonStyle(.pill(.sunken, compact: true))
                }
            }
        case .preparing(let msg):
            busyRow(msg)
        case .relaunching:
            busyRow("Installing and restarting Orbit…")
        case .failed(let msg):
            HStack(spacing: 10) {
                note("exclamationmark.circle", msg)
                Button("Try again") { u.installAvailable() }.buttonStyle(.pill(.primary, compact: true))
            }
        case .manual(let msg):
            HStack(spacing: 10) {
                note("info.circle", msg)
                Button("OK") { close() }.buttonStyle(.pill(.primary, compact: true))
            }
        case .none:
            HStack(spacing: 10) {
                if let page = r.pageURL {
                    LinkButton(title: "View on GitHub", icon: "arrow.up.right") { NSWorkspace.shared.open(page) }
                }
                if r.macAsset == nil && u.available != nil {
                    Text("No macOS download in this release yet.").type(.caption).foregroundStyle(Theme.inkMuted)
                }
                Spacer()
                Button("Later") { close() }.buttonStyle(.pill(.sunken))
                if u.available != nil {
                    Button { u.installAvailable() } label: { Label("Update now", systemImage: "arrow.down.circle") }
                        .buttonStyle(.pill(.primary))
                        .keyboardShortcut(.defaultAction)
                        .disabled(r.macAsset == nil)
                }
            }
        }
    }

    private func busyRow(_ text: String) -> some View {
        HStack(spacing: 10) {
            ProgressView().controlSize(.small)
            Text(text).type(.label).foregroundStyle(Theme.ink)
            Spacer()
        }
        .frame(height: 40)
    }

    private func note(_ icon: String, _ text: String) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 8) {
            Image(systemName: icon).font(.system(size: 12, weight: .medium)).foregroundStyle(Theme.inkMuted)
            Text(text).type(.caption).foregroundStyle(Theme.inkMuted).fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: 0)
        }
    }

    private func downloadText(_ r: Release, _ f: Double) -> String {
        let total = UInt64(max(0, r.macAsset?.size ?? 0))
        return "Downloading… \(Int(f * 100))% · \(Fmt.bytes(UInt64(Double(total) * f))) of \(Fmt.bytes(total))"
    }
}

/// Thin capsule progress bar in the primary color.
struct ProgressBar: View {
    let value: Double
    var body: some View {
        GeometryReader { g in
            ZStack(alignment: .leading) {
                Capsule().fill(Theme.surfaceSunken)
                Capsule().fill(Theme.primary).frame(width: max(8, g.size.width * min(1, max(0, value))))
            }
        }
        .frame(height: 8)
        .animation(.easeOut(duration: 0.2), value: value)
    }
}

// MARK: - Menu bar

/// "Orbit X is available" row in the menu bar popover.
struct MenuUpdateRow: View {
    let release: Release
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 10) {
                IconCircle(icon: "arrow.down.circle", size: 32, fill: Theme.surfaceRaised, tint: Theme.ink)
                    .overlay(alignment: .topTrailing) { Circle().fill(Theme.danger).frame(width: 9, height: 9).offset(x: 1, y: -1) }
                VStack(alignment: .leading, spacing: 0) {
                    Text("Orbit \(release.version) is available").type(.label).foregroundStyle(Theme.accentInk).lineLimit(1)
                    Text("See what's new and update").type(.caption).foregroundStyle(Theme.accentInk.opacity(0.6)).lineLimit(1)
                }
                Spacer()
                Image(systemName: "chevron.right").font(.system(size: 11, weight: .semibold)).foregroundStyle(Theme.accentInk.opacity(0.6))
            }
            .padding(10)
            .card(.accent, radius: Theme.rMD, shadow: false)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

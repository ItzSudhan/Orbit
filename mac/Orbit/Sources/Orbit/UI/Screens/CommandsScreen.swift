import SwiftUI

struct CommandsScreen: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        @Bindable var settings = model.settings
        ScreenScaffold(title: "Commands", subtitle: "Buttons on your phone that run things on this Mac", scrolls: true) {
            CircleButton(icon: "arrow.left", help: "Back to Home") { withAnimation(Theme.spring) { model.section = .orbit } }
            Button {
                withAnimation(Theme.spring) {
                    settings.commands.append(UserCommand(id: UUID().uuidString, name: "New Command", icon: "bolt", command: "echo hello"))
                }
                model.commands.broadcastList()
            } label: { Label("Add command", systemImage: "plus") }
                .buttonStyle(.pill(.primary))
        } content: {
            VStack(alignment: .leading, spacing: Theme.gap) {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 360), spacing: Theme.gap)], spacing: Theme.gap) {
                    ForEach($settings.commands) { $cmd in
                        CommandEditor(cmd: $cmd) {
                            withAnimation(Theme.spring) { settings.commands.removeAll { $0.id == cmd.id } }
                            model.commands.broadcastList()
                        }
                        .transition(.scale(scale: 0.95).combined(with: .opacity))
                    }
                }

                SectionTitle(title: "Built-in", caption: "Offered to your phone") {
                    Toggle(isOn: $settings.builtinCommandsEnabled) { Text("Enabled").type(.label).foregroundStyle(Theme.ink) }
                        .toggleStyle(.orbit).fixedSize()
                        .onChange(of: settings.builtinCommandsEnabled) { model.commands.broadcastList() }
                }
                .padding(.top, 12)
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 96), spacing: 10)], alignment: .leading, spacing: 18) {
                    ForEach(BuiltinCommand.allCases, id: \.self) { b in
                        IconTile(icon: b.icon, title: b.name, disabled: !settings.builtinCommandsEnabled) { model.commands.runBuiltin(b) }
                    }
                }
                .padding(22)
                .card(.surface)
                Text("Commands run with /bin/zsh -lc as you. The list is pushed to connected phones on connect and whenever it changes.")
                    .type(.caption).foregroundStyle(Theme.inkMuted)
            }
        }
    }
}

struct CommandEditor: View {
    @Environment(AppModel.self) private var model
    @Binding var cmd: UserCommand
    let delete: () -> Void
    @State private var running = false
    @State private var pushTask: Task<Void, Never>?

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 14) {
                IconCircle(icon: cmd.icon.isEmpty ? "questionmark" : cmd.icon, size: 48, fill: Theme.primary, tint: .white)
                VStack(alignment: .leading, spacing: 3) {
                    TextField("Name", text: $cmd.name).textFieldStyle(.plain).font(.orbit(.headline)).foregroundStyle(Theme.ink)
                    TextField("SF Symbol (e.g. bolt)", text: $cmd.icon).textFieldStyle(.plain).font(.system(size: 12, design: .monospaced)).foregroundStyle(Theme.inkMuted)
                }
                Spacer()
                CircleButton(icon: running ? "hourglass" : "play", size: 40, kind: .sunken, help: "Run now") {
                    running = true
                    CommandsController.shell(cmd.command) { status, _ in
                        running = false
                        model.toast(status == 0 ? "checkmark.circle.fill" : "xmark.octagon.fill", "\(cmd.name) exited \(status)", nil, status == 0 ? .success : .danger)
                    }
                }
                CircleButton(icon: "trash", size: 40, kind: .sunken, help: "Delete", action: delete)
            }
            TextField("shell command", text: $cmd.command, axis: .vertical)
                .textFieldStyle(.plain)
                .font(.system(size: 13, design: .monospaced))
                .lineLimit(1...4)
                .padding(14)
                .background(RoundedRectangle(cornerRadius: Theme.rMD, style: .continuous).fill(Theme.surfaceSunken))
        }
        .padding(20)
        .card(.surface)
        .onChange(of: cmd) {
            pushTask?.cancel()
            pushTask = Task { @MainActor in
                try? await Task.sleep(for: .seconds(1))
                if !Task.isCancelled { model.commands.broadcastList() }
            }
        }
    }
}

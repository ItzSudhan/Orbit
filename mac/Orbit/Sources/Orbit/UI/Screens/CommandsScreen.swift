import SwiftUI

struct CommandsScreen: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        @Bindable var settings = model.settings
        Page(title: "Commands", subtitle: "Buttons on your phone that run things on this Mac", maxWidth: 1100, scrolls: true,
             back: { withAnimation(Theme.spring) { model.section = .orbit } }) {
            Button {
                withAnimation(Theme.spring) {
                    settings.commands.append(UserCommand(id: UUID().uuidString, name: "New Command", icon: "bolt", command: "echo hello"))
                }
                model.commands.broadcastList()
            } label: { Label("Add command", systemImage: "plus") }
                .buttonStyle(.pill(.primary))
        } content: {
            VStack(alignment: .leading, spacing: Theme.sectionGap) {
                FlatSection("Your commands", caption: "\(settings.commands.count)") {
                    if settings.commands.isEmpty {
                        Text("No commands yet. Add one to get a button for it on your phone.").type(.body).foregroundStyle(Theme.inkMuted)
                    } else {
                        RowStack(inset: 0) {
                            ForEach($settings.commands) { $cmd in
                                CommandEditor(cmd: $cmd) {
                                    withAnimation(Theme.spring) { settings.commands.removeAll { $0.id == cmd.id } }
                                    model.commands.broadcastList()
                                }
                                .transition(.opacity)
                            }
                        }
                    }
                }

                FlatSection(title: "Built-in", caption: "Offered to your phone") {
                    Toggle(isOn: $settings.builtinCommandsEnabled) { Text("Enabled").type(.label).foregroundStyle(Theme.ink) }
                        .toggleStyle(.orbit).fixedSize()
                        .onChange(of: settings.builtinCommandsEnabled) { model.commands.broadcastList() }
                } content: {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 92), spacing: 4)], alignment: .leading, spacing: 8) {
                        ForEach(BuiltinCommand.allCases, id: \.self) { b in
                            ActionButton(icon: b.icon, title: b.name, help: "Run “\(b.name)” now") { model.commands.runBuiltin(b) }
                                .disabled(!settings.builtinCommandsEnabled)
                        }
                    }
                    .padding(.leading, -8)
                }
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
        HStack(alignment: .top, spacing: 14) {
            Image(systemName: cmd.icon.isEmpty ? "questionmark" : cmd.icon).font(.system(size: 20, weight: .regular))
                .foregroundStyle(Theme.primary).frame(width: 36, height: 36)
            VStack(alignment: .leading, spacing: 8) {
                HStack(alignment: .firstTextBaseline, spacing: 12) {
                    TextField("Name", text: $cmd.name).textFieldStyle(.plain).font(.orbit(.headline)).foregroundStyle(Theme.ink)
                        .frame(maxWidth: 260)
                    TextField("SF Symbol (e.g. bolt)", text: $cmd.icon).textFieldStyle(.plain).font(.system(size: 12, design: .monospaced))
                        .foregroundStyle(Theme.inkMuted)
                        .help("SF Symbol name for the button icon")
                }
                TextField("shell command", text: $cmd.command, axis: .vertical)
                    .textFieldStyle(.plain)
                    .font(.system(size: 13, design: .monospaced))
                    .lineLimit(1...4)
                    .padding(.horizontal, 12).padding(.vertical, 9)
                    .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.field))
            }
            CircleButton(icon: running ? "hourglass" : "play", size: 34, help: "Run now") {
                running = true
                CommandsController.shell(cmd.command) { status, _ in
                    running = false
                    model.toast(status == 0 ? "checkmark.circle.fill" : "xmark.octagon.fill", "\(cmd.name) exited \(status)", nil, status == 0 ? .success : .danger)
                }
            }
            CircleButton(icon: "trash", size: 34, help: "Delete", action: delete)
        }
        .padding(.vertical, 16)
        .onChange(of: cmd) {
            pushTask?.cancel()
            pushTask = Task { @MainActor in
                try? await Task.sleep(for: .seconds(1))
                if !Task.isCancelled { model.commands.broadcastList() }
            }
        }
    }
}

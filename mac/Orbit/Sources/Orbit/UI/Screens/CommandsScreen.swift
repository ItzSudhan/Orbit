import SwiftUI

struct CommandsScreen: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        @Bindable var settings = model.settings
        ScrollView(showsIndicators: false) {
            VStack(alignment: .leading, spacing: 18) {
                HStack(alignment: .bottom) {
                    SectionHeader(title: "Commands", subtitle: "Buttons on your phone that run things on this Mac")
                    Spacer()
                    Button {
                        withAnimation(.spring(response: 0.4, dampingFraction: 0.75)) {
                            settings.commands.append(UserCommand(id: UUID().uuidString, name: "New Command", icon: "bolt.fill", command: "echo hello"))
                        }
                        model.commands.broadcastList()
                    } label: { Label("Add command", systemImage: "plus") }
                        .buttonStyle(OrbitButtonStyle(tint: Theme.cyan, prominent: true))
                }

                LazyVGrid(columns: [GridItem(.adaptive(minimum: 330), spacing: 12)], spacing: 12) {
                    ForEach($settings.commands) { $cmd in
                        CommandEditor(cmd: $cmd) {
                            withAnimation(.spring(response: 0.4, dampingFraction: 0.8)) { settings.commands.removeAll { $0.id == cmd.id } }
                            model.commands.broadcastList()
                        }
                        .transition(.scale(scale: 0.9).combined(with: .opacity))
                    }
                }

                HStack {
                    Text("BUILT-IN").font(.system(size: 11, weight: .bold)).tracking(1.5).foregroundStyle(Color.fg.opacity(0.45))
                    Spacer()
                    Toggle(isOn: $settings.builtinCommandsEnabled) { Text("Offer built-ins to phone").font(.system(size: 12)) }
                        .toggleStyle(.switch).controlSize(.small).tint(Theme.cyan)
                        .onChange(of: settings.builtinCommandsEnabled) { model.commands.broadcastList() }
                }
                .padding(.top, 8)
                LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 10), count: 4), spacing: 10) {
                    ForEach(BuiltinCommand.allCases, id: \.self) { b in
                        ActionTile(icon: b.icon, title: b.name, tint: Theme.violet, disabled: !settings.builtinCommandsEnabled) {
                            model.commands.runBuiltin(b)
                        }
                    }
                }
                Text("Commands run with /bin/zsh -lc as you. The list is pushed to connected phones on connect and whenever it changes.")
                    .font(.system(size: 11)).foregroundStyle(Color.fg.opacity(0.4))
            }
            .padding(.horizontal, 30).padding(.top, 10).padding(.bottom, 30)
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
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 12) {
                ZStack {
                    Circle().fill(Theme.cyan.opacity(0.16)).frame(width: 40, height: 40)
                    Image(systemName: cmd.icon.isEmpty ? "questionmark" : cmd.icon)
                        .font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.cyan)
                        .contentTransition(.symbolEffect(.replace))
                }
                VStack(alignment: .leading, spacing: 4) {
                    TextField("Name", text: $cmd.name).textFieldStyle(.plain).font(.system(size: 15, weight: .bold))
                    TextField("SF Symbol (e.g. bolt.fill)", text: $cmd.icon).textFieldStyle(.plain).font(.system(size: 11, design: .monospaced)).foregroundStyle(Color.fg.opacity(0.5))
                }
                Spacer()
                Button {
                    running = true
                    CommandsController.shell(cmd.command) { status, _ in
                        running = false
                        model.toast(status == 0 ? "checkmark.circle.fill" : "xmark.octagon.fill", "\(cmd.name) exited \(status)", nil, status == 0 ? .success : .danger)
                    }
                } label: {
                    Image(systemName: running ? "hourglass" : "play.fill").contentTransition(.symbolEffect(.replace))
                }
                .buttonStyle(OrbitButtonStyle(tint: Theme.mint)).help("Run now")
                Button(action: delete) { Image(systemName: "trash") }.buttonStyle(OrbitButtonStyle(tint: Theme.red)).help("Delete")
            }
            TextField("shell command", text: $cmd.command, axis: .vertical)
                .textFieldStyle(.plain)
                .font(.system(size: 12, design: .monospaced))
                .lineLimit(1...4)
                .padding(10)
                .background(RoundedRectangle(cornerRadius: 10).fill(Color.inset))
        }
        .padding(16)
        .glass(20)
        .onChange(of: cmd) {
            pushTask?.cancel()
            pushTask = Task { @MainActor in
                try? await Task.sleep(for: .seconds(1))
                if !Task.isCancelled { model.commands.broadcastList() }
            }
        }
    }
}

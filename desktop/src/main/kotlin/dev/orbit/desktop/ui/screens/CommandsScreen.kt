package dev.orbit.desktop.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.model.BuiltinCommand
import dev.orbit.desktop.model.Fmt
import dev.orbit.desktop.model.UserCommand
import dev.orbit.desktop.platform.Os
import dev.orbit.desktop.ui.components.CircleButton
import dev.orbit.desktop.ui.components.Divider
import dev.orbit.desktop.ui.components.IconCircle
import dev.orbit.desktop.ui.components.Label
import dev.orbit.desktop.ui.components.ListCard
import dev.orbit.desktop.ui.components.ListRow
import dev.orbit.desktop.ui.components.OrbitCard
import dev.orbit.desktop.ui.components.Pill
import dev.orbit.desktop.ui.components.PillButton
import dev.orbit.desktop.ui.components.PillField
import dev.orbit.desktop.ui.components.SectionTitle
import dev.orbit.desktop.ui.components.SettingRow
import dev.orbit.desktop.ui.components.Toggle
import dev.orbit.desktop.ui.components.Tone
import dev.orbit.desktop.ui.components.TopBar
import dev.orbit.desktop.ui.theme.Orbit
import dev.orbit.desktop.ui.theme.Radii
import dev.orbit.desktop.ui.theme.Space
import java.util.UUID

private val iconChoices = listOf("terminal", "rocket", "chart", "wave", "music", "lock", "sleep", "folder", "computer", "sparkles")

@Composable
fun CommandsScreen(model: AppModel) {
    var editing by remember { mutableStateOf<UserCommand?>(null) }
    ScreenFrame(scroll = false) {
        TopBar("Commands", "Run things on this PC from your phone") {
            PillButton("New command", { editing = UserCommand(UUID.randomUUID().toString(), "", "terminal", "") }, icon = "add")
        }
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                editing?.let { e -> Editor(model, e) { editing = null } }
                ListCard(Modifier.fillMaxWidth()) {
                    SectionTitle("Your commands", Modifier.padding6()) { Label("${model.settings.commands.size} shared", Orbit.type.caption, Orbit.colors.inkMuted) }
                    if (model.settings.commands.isEmpty()) Label("No commands yet. Add one to trigger it from your phone.", Orbit.type.body, Orbit.colors.inkMuted, modifier = Modifier.padding6())
                    model.settings.commands.forEachIndexed { i, cmd ->
                        if (i > 0) Divider()
                        ListRow(
                            cmd.name, subtitle = cmd.command,
                            leading = { IconCircle(cmd.icon, tone = Tone.Primary) },
                            trailing = {
                                CircleButton("play", { model.commands.runUser(cmd.name, cmd.command, "this PC") }, size = 38.dp, tone = Tone.Sunken)
                                CircleButton("edit", { editing = cmd }, size = 38.dp, tone = Tone.Sunken)
                                CircleButton("delete", {
                                    model.settings.update { s -> s.copy(commands = s.commands.orEmpty().filter { it.id != cmd.id }) }
                                    model.commands.broadcastList()
                                }, size = 38.dp, tone = Tone.Sunken)
                            },
                        )
                    }
                }
                ListCard(Modifier.fillMaxWidth()) {
                    val on = model.settings.data.builtinCommandsEnabled
                    SectionTitle("Built-in", Modifier.padding6()) {
                        Toggle(on, { v -> model.settings.update { it.copy(builtinCommandsEnabled = v) }; model.commands.broadcastList() })
                    }
                    BuiltinCommand.entries.forEachIndexed { i, b ->
                        if (i > 0) Divider()
                        ListRow(
                            b.title, subtitle = if (on) "Available on your phone" else "Hidden from your phone",
                            leading = { IconCircle(b.icon) },
                            trailing = { CircleButton("play", { model.commands.runBuiltin(b) }, size = 38.dp, tone = Tone.Sunken, enabled = Os.isWindows || b == BuiltinCommand.Mute) },
                        )
                    }
                }
            }
            Column(Modifier.width(360.dp).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                OrbitCard(Modifier.fillMaxWidth(), tone = Tone.Primary, radius = Radii.xl) {
                    Pill("Last run", tone = Tone.Accent, icon = "timer", height = 30.dp)
                    Spacer(Modifier.height(16.dp))
                    val lr = model.commands.lastRun
                    Label(lr?.name ?: "Nothing yet", Orbit.type.title1, Orbit.colors.primaryInk, maxLines = 1)
                    Label(lr?.let { (if (it.ok) "Succeeded · " else "Failed · ") + Fmt.ago(it.at) } ?: "Run a command from your phone's Commands tab", Orbit.type.body, Orbit.colors.primaryInk.copy(alpha = 0.8f))
                }
                ListCard(Modifier.fillMaxWidth()) {
                    val s = model.settings.data
                    SettingRow("mouse", "Remote input", model.input.lastEventAt?.let { "Last used ${Fmt.ago(it)}" } ?: "Touchpad, keyboard and presenter") {
                        Toggle(s.remoteInput, { v -> model.settings.update { it.copy(remoteInput = v) } })
                    }
                    model.input.presenterKey?.let { k ->
                        SettingRow("screen", "Presenter", "Last key: $k · ${Fmt.ago(model.input.presenterAt)}") {}
                    }
                    SettingRow("power", "Power control", "Shutdown, restart and sign-out from the phone, with a cancellable countdown") {
                        Toggle(s.allowPowerControl, { v -> model.settings.update { it.copy(allowPowerControl = v) } })
                    }
                }
                OrbitCard(Modifier.fillMaxWidth(), padding = PaddingValues(18.dp)) {
                    Label("How it works", Orbit.type.headline)
                    Spacer(Modifier.height(6.dp))
                    Label(
                        if (Os.isWindows) "Commands run with cmd /c as you, in your home folder. Use start to open apps, for example start notepad."
                        else "Commands run with the system shell as you.",
                        Orbit.type.caption, Orbit.colors.inkMuted,
                    )
                }
            }
        }
    }
}

private fun Modifier.padding6() = this.padding(horizontal = 10.dp, vertical = 6.dp)

@Composable
private fun Editor(model: AppModel, initial: UserCommand, onDone: () -> Unit) {
    var name by remember(initial.id) { mutableStateOf(initial.name) }
    var command by remember(initial.id) { mutableStateOf(initial.command) }
    var icon by remember(initial.id) { mutableStateOf(initial.icon) }
    val isNew = model.settings.commands.none { it.id == initial.id }
    OrbitCard(Modifier.fillMaxWidth(), radius = Radii.xl) {
        SectionTitle(if (isNew) "New command" else "Edit command")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillField(name, { name = it }, "Name, e.g. Open Notepad", Modifier.weight(1f), tone = Tone.Sunken)
            PillField(command, { command = it }, if (Os.isWindows) "start notepad" else "open -a Notes", Modifier.weight(1.4f), tone = Tone.Sunken)
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            iconChoices.forEach { ic -> CircleButton(ic, { icon = ic }, size = 40.dp, tone = if (ic == icon) Tone.Primary else Tone.Sunken) }
            Spacer(Modifier.weight(1f))
            PillButton("Cancel", onDone, tone = Tone.Sunken)
            PillButton("Save", {
                val cmd = UserCommand(initial.id, name.trim(), icon, command.trim())
                model.settings.update { s ->
                    val list = s.commands.orEmpty()
                    s.copy(commands = if (list.any { it.id == cmd.id }) list.map { if (it.id == cmd.id) cmd else it } else list + cmd)
                }
                model.commands.broadcastList()
                onDone()
            }, icon = "check", enabled = name.isNotBlank() && command.isNotBlank())
        }
    }
}


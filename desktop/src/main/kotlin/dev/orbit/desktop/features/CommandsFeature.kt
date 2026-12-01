package dev.orbit.desktop.features

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.model.BuiltinCommand
import dev.orbit.desktop.model.J
import dev.orbit.desktop.model.Log
import dev.orbit.desktop.model.Tint
import dev.orbit.desktop.platform.Os
import dev.orbit.desktop.platform.Win32
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

data class LastRun(val name: String, val at: Long, val ok: Boolean)

/** Commands the phone can trigger: user commands (`cmd /c` on Windows) + built-ins. */
class CommandsFeature(private val model: AppModel) {
    var lastRun by mutableStateOf<LastRun?>(null)

    val listBody: JsonObject
        get() {
            val s = model.settings.data
            val list = model.settings.commands.map { mapOf("id" to it.id, "name" to it.name, "icon" to it.icon) } +
                (if (s.builtinCommandsEnabled) BuiltinCommand.entries.map { mapOf("id" to it.id, "name" to it.title, "icon" to it.icon) } else emptyList())
            return J.obj("commands" to list)
        }

    fun sendList(deviceId: String) { model.send(deviceId, "command.list", listBody) }
    fun broadcastList() { model.broadcast("command.list", listBody) }

    fun run(id: String, from: String) {
        BuiltinCommand.of(id)?.let { b ->
            if (!model.settings.data.builtinCommandsEnabled) return
            Log.info("command.run builtin $id from $from")
            runBuiltin(b)
            lastRun = LastRun(b.title, System.currentTimeMillis(), true)
            model.toast("command", b.title, "Triggered by $from")
            return
        }
        val cmd = model.settings.commands.firstOrNull { it.id == id } ?: run { Log.warn("command.run unknown id $id"); return }
        runUser(cmd.name, cmd.command, from)
    }

    fun runUser(name: String, command: String, from: String) {
        Log.info("command.run $name: $command")
        model.toast("command", "Running $name", "Triggered by $from")
        model.scope.launch {
            val r = withContext(Dispatchers.IO) { Os.exec(Os.shellCommand(command), 120) }
            lastRun = LastRun(name, System.currentTimeMillis(), r.exit == 0)
            Log.info("command $name exited ${r.exit}: ${r.output.take(500)}")
            if (r.exit != 0) model.toast("warning", "$name failed", "exit ${r.exit}", Tint.Danger)
        }
    }

    fun runBuiltin(b: BuiltinCommand) {
        when (b) {
            BuiltinCommand.Lock -> SystemFeature.lock()
            BuiltinCommand.Sleep -> model.system.perform("sleep")
            BuiltinCommand.ScreenSaver -> model.system.perform("screensaver")
            BuiltinCommand.Mute -> if (Os.isWindows) Win32.tapKey(Win32.VK_VOLUME_MUTE) else model.system.toggleMuteFallback()
            BuiltinCommand.DisplayOff -> model.system.perform("displaysleep")
        }
    }
}

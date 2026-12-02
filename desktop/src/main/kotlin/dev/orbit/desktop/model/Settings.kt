package dev.orbit.desktop.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.orbit.desktop.platform.Os
import kotlinx.serialization.Serializable
import java.io.File
import java.util.UUID

/** A user command the phone can trigger (`command.list` / `command.run`). */
@Serializable
data class UserCommand(val id: String, val name: String, val icon: String, val command: String)

/** Built-in commands; ids are stable so the phone can keep shortcuts. */
enum class BuiltinCommand(val id: String, val title: String, val icon: String) {
    Lock("builtin.lock", "Lock PC", "lock"),
    Sleep("builtin.sleep", "Sleep", "sleep"),
    ScreenSaver("builtin.screensaver", "Screen Saver", "sparkles"),
    Mute("builtin.mute", "Toggle Mute", "mute"),
    DisplayOff("builtin.displayoff", "Turn Display Off", "display");

    companion object { fun of(id: String) = entries.firstOrNull { it.id == id } }
}

@Serializable
data class SettingsData(
    val deviceName: String = "",
    val relayUrl: String = "",
    val autoAcceptFiles: Boolean = true,
    val downloadDir: String = "",
    val clipboardSync: Boolean = true,
    val notificationMirroring: Boolean = true,
    val remoteInput: Boolean = true,
    val sharePcMedia: Boolean = true,
    val openSharedUrls: Boolean = true,
    val builtinCommandsEnabled: Boolean = true,
    val allowFileBrowsing: Boolean = true,
    val allowPowerControl: Boolean = true,
    val pauseMediaOnCall: Boolean = true,
    val allowScreenSharing: Boolean = true,
    /** "system" | "light" | "dark" */
    val appearance: String = "system",
    val closeToTray: Boolean = true,
    val trayHintShown: Boolean = false,
    /** Updater: check GitHub Releases on launch and every 12 h. */
    val autoUpdateCheck: Boolean = true,
    /** Last version we showed a tray notification for (one balloon per new version). */
    val updateNotifiedVersion: String = "",
    val lastUpdateCheck: Long = 0,
    val commands: List<UserCommand>? = null,
    /** Phone live view: max frame width in px (4096 = native), frames per second, JPEG quality 10–95. */
    val streamMaxWidth: Int = 720,
    val streamFps: Int = 20,
    val streamQuality: Int = 60,
)

/** Persistent settings in `<dataDir>/settings.json`, exposed as Compose state. */
class Settings(private val file: File?) {
    var data by mutableStateOf(load())
        private set

    private fun load(): SettingsData {
        val d = file?.takeIf { it.exists() }?.let { runCatching { J.json.decodeFromString(SettingsData.serializer(), it.readText()) }.getOrNull() } ?: SettingsData()
        return d.copy(
            deviceName = d.deviceName.ifBlank { Os.hostName },
            downloadDir = d.downloadDir.ifBlank { File(Os.downloadsDir, "Orbit").path },
            commands = d.commands ?: defaultCommands(),
        )
    }

    fun update(f: (SettingsData) -> SettingsData) {
        data = f(data)
        save()
    }

    private fun save() {
        val f = file ?: return
        runCatching {
            f.parentFile?.mkdirs()
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(J.json.encodeToString(SettingsData.serializer(), data))
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        }.onFailure { Log.warn("saving settings failed: ${it.message}") }
    }

    val commands: List<UserCommand> get() = data.commands ?: emptyList()

    companion object {
        fun defaultCommands(): List<UserCommand> = if (Os.isWindows) listOf(
            UserCommand(UUID.randomUUID().toString(), "Open Notepad", "terminal", "start notepad"),
            UserCommand(UUID.randomUUID().toString(), "Task Manager", "chart", "start taskmgr"),
        ) else listOf(
            UserCommand(UUID.randomUUID().toString(), "Open Terminal", "terminal", if (Os.isMac) "open -a Terminal" else "x-terminal-emulator"),
            UserCommand(UUID.randomUUID().toString(), "Say Hello", "wave", if (Os.isMac) "say 'Hello from your phone'" else "echo hello"),
        )
    }
}

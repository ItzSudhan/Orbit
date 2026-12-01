package dev.orbit.desktop.features

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.sun.jna.platform.win32.WinReg
import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.model.J
import dev.orbit.desktop.model.Log
import dev.orbit.desktop.model.Tint
import dev.orbit.desktop.model.bool
import dev.orbit.desktop.model.num
import dev.orbit.desktop.model.str
import dev.orbit.desktop.platform.Os
import dev.orbit.desktop.platform.Win32
import dev.orbit.desktop.platform.WinHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.lang.management.ManagementFactory

data class PowerCountdown(val action: String, val deviceId: String, val fireAt: Long, val from: String, val total: Int)

/**
 * This PC as seen by the phone: `system.power` (with a cancellable countdown), `system.info`,
 * `system.volume`. Also pauses PC media during calls.
 */
class SystemFeature(private val model: AppModel) {
    var countdown by mutableStateOf<PowerCountdown?>(null)
        private set
    var pcVolume by mutableStateOf(50)
        private set
    var pcMuted by mutableStateOf(false)
        private set
    private var timer: Job? = null
    private var pausedForCall = false

    companion object {
        val destructive = setOf("shutdown", "restart", "logout")
        val known = listOf("shutdown", "restart", "sleep", "lock", "logout", "screensaver", "displaysleep", "powermenu")

        fun title(action: String) = when (action) {
            "shutdown" -> "Shutting down"
            "restart" -> "Restarting"
            "logout" -> "Signing out"
            "sleep" -> "Going to sleep"
            "lock" -> "Locking"
            "screensaver" -> "Starting screen saver"
            "displaysleep" -> "Turning the display off"
            else -> action
        }

        fun lock() {
            when {
                Os.isWindows -> if (!Win32.lockWorkstation()) Os.spawn(listOf("rundll32.exe", "user32.dll,LockWorkStation"))
                Os.isMac -> Os.spawn(listOf("pmset", "displaysleepnow"))
                else -> Os.spawn(listOf("loginctl", "lock-session"))
            }
        }
    }

    // MARK: Power

    fun handlePower(deviceId: String, b: JsonObject) {
        val action = b.str("action") ?: ""
        val delay = (b.num("delaySec") ?: 0.0).toInt()
        if (action !in known || action == "powermenu") { reply(deviceId, action, false, if (action == "powermenu") "Not available on Windows" else "Unknown action"); return }
        if (action in destructive && !model.settings.data.allowPowerControl) {
            reply(deviceId, action, false, "Power control is turned off on this PC")
            model.toast("block", "Blocked $action from ${model.deviceName(deviceId)}", "Enable it in Settings", Tint.Warning)
            return
        }
        Log.info("system.power $action delay ${delay}s from ${model.deviceName(deviceId)}")
        if (delay > 0) {
            timer?.cancel()
            countdown = PowerCountdown(action, deviceId, System.currentTimeMillis() + delay * 1000L, model.deviceName(deviceId), delay)
            model.requestFront()
            timer = model.scope.launch {
                delay(delay * 1000L)
                fireCountdown()
            }
        } else {
            reply(deviceId, action, true)
            perform(action)
        }
    }

    private fun fireCountdown() {
        val c = countdown ?: return
        countdown = null
        reply(c.deviceId, c.action, true)
        perform(c.action)
    }

    fun cancelCountdown(fromPhone: Boolean = false) {
        val c = countdown ?: return
        timer?.cancel()
        countdown = null
        reply(c.deviceId, c.action, false, if (fromPhone) "Cancelled" else "Cancelled on the PC")
        model.toast("close", "${title(c.action)} cancelled", null, Tint.Warning)
    }

    fun fireNow() {
        timer?.cancel()
        fireCountdown()
    }

    private fun reply(deviceId: String, action: String, ok: Boolean, error: String? = null) {
        model.send(deviceId, "system.power.result", "action" to action, "ok" to ok, "error" to error)
    }

    fun perform(action: String) {
        if (model.demo) return
        if (Os.isWindows) when (action) {
            "shutdown" -> Os.spawn(listOf("shutdown.exe", "/s", "/t", "0"))
            "restart" -> Os.spawn(listOf("shutdown.exe", "/r", "/t", "0"))
            "logout" -> Os.spawn(listOf("shutdown.exe", "/l"))
            "lock" -> lock()
            "screensaver" -> Win32.startScreenSaver()
            "displaysleep" -> Win32.displayOff()
            "sleep" -> model.scope.launch(Dispatchers.IO) {
                // SetSuspendState(Suspend) via the helper; rundll32 fallback (hibernates if hibernation is on).
                if (WinHelper.call("sleep", timeoutMs = 8000) == null) Os.exec(listOf("rundll32.exe", "powrprof.dll,SetSuspendState", "0,1,0"))
            }
        } else if (Os.isMac) when (action) {
            "sleep" -> Os.spawn(listOf("pmset", "sleepnow"))
            "displaysleep", "lock" -> Os.spawn(listOf("pmset", "displaysleepnow"))
            "screensaver" -> Os.spawn(listOf("open", "-a", "ScreenSaverEngine"))
            else -> Log.warn("power $action is only performed on Windows builds")
        } else Log.warn("power $action not supported on this OS")
    }

    // MARK: Volume (Core Audio via the helper on Windows)

    fun handleVolume(deviceId: String, b: JsonObject) {
        val level = b.num("level")?.toInt()?.coerceIn(0, 100)
        val muted = b.bool("muted")
        model.scope.launch {
            withContext(Dispatchers.IO) {
                level?.let { WinHelper.call("volume.set", "level" to it) }
                muted?.let { WinHelper.call("mute.set", "muted" to it) }
            }
            answerVolume(deviceId)
        }
    }

    fun answerVolume(deviceId: String) {
        model.scope.launch {
            readVolume()
            model.send(deviceId, "system.volume.state", "level" to pcVolume, "muted" to pcMuted)
        }
    }

    private suspend fun readVolume() {
        val r = withContext(Dispatchers.IO) { WinHelper.call("volume.get") } as? JsonObject ?: return
        r.num("level")?.let { pcVolume = it.toInt() }
        r.bool("muted")?.let { pcMuted = it }
    }

    fun changePcVolume(level: Int) {
        pcVolume = level.coerceIn(0, 100)
        model.scope.launch(Dispatchers.IO) { WinHelper.call("volume.set", "level" to pcVolume) }
    }

    fun toggleMuteFallback() {
        if (Os.isMac) Os.spawn(listOf("osascript", "-e", "set volume output muted (not (output muted of (get volume settings)))"))
    }

    fun stopHelper() = WinHelper.stop()

    // MARK: System info

    fun answerInfo(deviceId: String) {
        model.scope.launch {
            val info = withContext(Dispatchers.IO) { collectInfo() }
            model.send(deviceId, "system.info", info)
        }
    }

    fun collectInfo(): JsonObject {
        val m = mutableMapOf<String, Any?>()
        if (Os.isWindows) {
            val cv = "SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion"
            val build = Win32.regString(WinReg.HKEY_LOCAL_MACHINE, cv, "CurrentBuild")?.toIntOrNull()
            val product = Win32.regString(WinReg.HKEY_LOCAL_MACHINE, cv, "ProductName") ?: "Windows"
            // ProductName still says "Windows 10" on Windows 11; the build number tells them apart.
            m["os"] = if (build != null && build >= 22000) product.replace("Windows 10", "Windows 11") else product
            m["osVersion"] = listOfNotNull(Win32.regString(WinReg.HKEY_LOCAL_MACHINE, cv, "DisplayVersion"), build?.let { "build $it" }).joinToString(" ")
            val bios = "HARDWARE\\DESCRIPTION\\System\\BIOS"
            m["model"] = listOfNotNull(Win32.regString(WinReg.HKEY_LOCAL_MACHINE, bios, "SystemManufacturer"), Win32.regString(WinReg.HKEY_LOCAL_MACHINE, bios, "SystemProductName"))
                .joinToString(" ").ifBlank { null }
            m["cpu"] = Win32.regString(WinReg.HKEY_LOCAL_MACHINE, "HARDWARE\\DESCRIPTION\\System\\CentralProcessor\\0", "ProcessorNameString")?.trim()
            m["uptimeSec"] = Win32.uptimeMs()?.div(1000)
        } else {
            m["os"] = System.getProperty("os.name")
            m["osVersion"] = System.getProperty("os.version")
            m["cpu"] = "${Runtime.getRuntime().availableProcessors()} cores (${System.getProperty("os.arch")})"
        }
        runCatching {
            val os = ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean
            m["memTotal"] = os.totalMemorySize
            m["memUsed"] = os.totalMemorySize - os.freeMemorySize
            val load = os.cpuLoad
            if (load >= 0) m["cpuLoad"] = (load * 100).toInt()
        }
        val root = if (Os.isWindows) File(System.getenv("SystemDrive")?.let { "$it\\" } ?: "C:\\") else File("/")
        m["diskTotal"] = root.totalSpace
        m["diskFree"] = root.usableSpace
        return J.obj(m)
    }

    // MARK: Calls

    fun callStateChanged(event: String) {
        if (!model.settings.data.pauseMediaOnCall) return
        when (event) {
            "ringing", "talking" -> if (!pausedForCall && model.media.pc?.playing == true) {
                pausedForCall = true
                model.media.pcAction("pause")
                Log.info("paused PC media for a call")
            }
            else -> if (pausedForCall) {
                pausedForCall = false
                model.media.pcAction("play")
            }
        }
    }
}

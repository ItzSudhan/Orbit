package dev.orbit.desktop.features

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.platform.Os
import dev.orbit.desktop.platform.Win32
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** This PC's battery (GetSystemPowerStatus on Windows). Polled once a minute, only while a phone is connected. */
class BatteryFeature(private val model: AppModel) {
    var hasBattery by mutableStateOf(false)
        private set
    var level by mutableStateOf(100)
        private set
    var charging by mutableStateOf(false)
        private set
    private var job: Job? = null
    private var lastSent: Pair<Int, Boolean>? = null

    fun readNow() {
        if (Os.isWindows) {
            Win32.powerStatus()?.let { hasBattery = it.hasBattery; level = it.level; charging = it.charging }
        } else if (Os.isMac) {
            // Development fallback: `pmset -g batt` → "… 82%; charging; …"
            val out = Os.exec(listOf("pmset", "-g", "batt"), 3).output
            val m = Regex("(\\d+)%;\\s*([a-zA-Z ]+);").find(out)
            if (m != null) {
                hasBattery = true
                level = m.groupValues[1].toInt()
                charging = m.groupValues[2].trim().let { it == "charging" || it == "charged" || it == "AC attached" }
            }
        }
    }

    fun setActive(active: Boolean) {
        if (model.demo) return
        if (active && job == null) {
            job = model.scope.launch {
                while (isActive) {
                    withContext(Dispatchers.IO) { readNow() }
                    sendIfChanged()
                    delay(60_000)
                }
            }
        } else if (!active) {
            job?.cancel()
            job = null
        }
    }

    private fun sendIfChanged() {
        if (lastSent != level to charging) sendNow()
    }

    fun sendNow() {
        if (!hasBattery) return
        val n = model.node ?: return
        runCatching { if (n.sendBattery(level.coerceIn(0, 100).toUByte(), charging).toInt() > 0) lastSent = level to charging }
    }
}

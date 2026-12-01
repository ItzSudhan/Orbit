package dev.orbit.desktop.features

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.model.Log
import dev.orbit.desktop.model.num
import dev.orbit.desktop.model.str
import dev.orbit.desktop.model.strs
import dev.orbit.desktop.platform.Os
import dev.orbit.desktop.platform.Win32
import kotlinx.serialization.json.JsonObject
import java.awt.GraphicsEnvironment
import java.awt.MouseInfo
import java.awt.Point
import java.awt.Robot
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * Remote mouse / keyboard / touchpad / presenter from the phone (`input.*`), via java.awt.Robot.
 * On Windows, Unicode text and smooth wheel scrolling use SendInput. Runs on one worker thread so
 * the UI never blocks on input injection.
 */
class InputFeature(private val model: AppModel) {
    var lastEventAt by mutableStateOf<Long?>(null)
    var presenterKey by mutableStateOf<String?>(null)
    var presenterAt by mutableStateOf<Long?>(null)

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "orbit-input").apply { isDaemon = true } }
    private val robot: Robot? by lazy {
        if (GraphicsEnvironment.isHeadless()) null else runCatching { Robot().apply { autoDelay = 0 } }.onFailure { Log.warn("Robot unavailable: ${it.message}") }.getOrNull()
    }
    private var dragging = false
    private var fracX = 0.0
    private var fracY = 0.0
    private var wheelAccY = 0.0
    private var wheelAccX = 0.0

    fun handle(type: String, b: JsonObject) {
        if (!model.settings.data.remoteInput) return
        val now = System.currentTimeMillis()
        lastEventAt = now
        if (type == "input.key") {
            val k = b.str("key") ?: ""
            if (k in setOf("left", "right", "up", "down", "pageup", "pagedown")) { presenterKey = k; presenterAt = now }
        }
        worker.execute {
            val r = robot ?: return@execute
            try {
                when (type) {
                    "input.move" -> move(r, b.num("dx") ?: 0.0, b.num("dy") ?: 0.0)
                    "input.click" -> click(r, b.str("button") ?: "left", (b.num("count") ?: 1.0).toInt())
                    "input.drag" -> drag(r, b.str("state") == "start")
                    "input.scroll" -> scroll(r, b.num("dx") ?: 0.0, b.num("dy") ?: 0.0)
                    "input.text" -> typeText(r, b.str("text") ?: "")
                    "input.key" -> key(r, b.str("key") ?: "", b.strs("modifiers"))
                    "input.pointer" -> pointer(r, b.num("x") ?: 0.5, b.num("y") ?: 0.5)
                }
            } catch (e: Exception) {
                Log.warn("$type failed: ${e.message}")
            }
        }
    }

    private fun cursor(): Point = MouseInfo.getPointerInfo()?.location ?: Point(0, 0)

    private fun move(r: Robot, dx: Double, dy: Double) {
        fracX += dx; fracY += dy
        val ix = fracX.toInt(); val iy = fracY.toInt()
        if (ix == 0 && iy == 0) return
        fracX -= ix; fracY -= iy
        val p = cursor()
        val target = clamp(Point(p.x + ix, p.y + iy))
        r.mouseMove(target.x, target.y)
    }

    private fun clamp(p: Point): Point {
        val screens = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { it.defaultConfiguration.bounds }
        if (screens.any { it.contains(p) }) return p
        val nearest = screens.minByOrNull { r ->
            val dx = maxOf(r.x - p.x, 0, p.x - (r.x + r.width)); val dy = maxOf(r.y - p.y, 0, p.y - (r.y + r.height)); dx * dx + dy * dy
        } ?: return p
        return Point(p.x.coerceIn(nearest.x, nearest.x + nearest.width - 1), p.y.coerceIn(nearest.y, nearest.y + nearest.height - 1))
    }

    private fun pointer(r: Robot, x: Double, y: Double) {
        val b = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration.bounds
        r.mouseMove(b.x + (x.coerceIn(0.0, 1.0) * (b.width - 1)).roundToInt(), b.y + (y.coerceIn(0.0, 1.0) * (b.height - 1)).roundToInt())
    }

    private fun buttonMask(button: String) = when (button) {
        "right" -> InputEvent.BUTTON3_DOWN_MASK
        "middle" -> InputEvent.BUTTON2_DOWN_MASK
        else -> InputEvent.BUTTON1_DOWN_MASK
    }

    private fun click(r: Robot, button: String, count: Int) {
        val m = buttonMask(button)
        repeat(count.coerceIn(1, 3)) {
            r.mousePress(m)
            r.mouseRelease(m)
        }
    }

    private fun drag(r: Robot, start: Boolean) {
        if (start == dragging) return
        dragging = start
        if (start) r.mousePress(InputEvent.BUTTON1_DOWN_MASK) else r.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
    }

    private fun scroll(r: Robot, dx: Double, dy: Double) {
        // Phone sends content-pixel deltas (positive dy = scroll down). Windows: 120 = one notch.
        if (Os.isWindows && Win32.wheel((dx * 2.4).roundToInt(), (-dy * 2.4).roundToInt())) return
        wheelAccY += dy; wheelAccX += dx
        val notches = (wheelAccY / 40).toInt()
        if (notches != 0) { wheelAccY -= notches * 40; r.mouseWheel(notches) }
    }

    private fun typeText(r: Robot, text: String) {
        if (Os.isWindows && Win32.typeUnicode(text)) return
        for (ch in text) typeChar(r, ch)
    }

    private fun typeChar(r: Robot, ch: Char) {
        if (ch == '\n') { tap(r, KeyEvent.VK_ENTER, emptyList()); return }
        val code = KeyEvent.getExtendedKeyCodeForChar(ch.code)
        if (code == KeyEvent.VK_UNDEFINED) return
        val shift = ch.isUpperCase() || ch in "~!@#$%^&*()_+{}|:\"<>?"
        runCatching { tap(r, code, if (shift) listOf(KeyEvent.VK_SHIFT) else emptyList()) }
    }

    private fun tap(r: Robot, code: Int, mods: List<Int>) {
        mods.forEach { r.keyPress(it) }
        r.keyPress(code)
        r.keyRelease(code)
        mods.reversed().forEach { r.keyRelease(it) }
    }

    private fun key(r: Robot, key: String, modifiers: List<String>) {
        val mods = modifiers.mapNotNull {
            when (it) {
                // Phones built for the Mac send "cmd" for copy/paste shortcuts: Ctrl is the Windows equivalent.
                "cmd" -> if (Os.isMac) KeyEvent.VK_META else KeyEvent.VK_CONTROL
                "ctrl" -> KeyEvent.VK_CONTROL
                "alt" -> KeyEvent.VK_ALT
                "shift" -> KeyEvent.VK_SHIFT
                "win", "meta" -> KeyEvent.VK_WINDOWS
                else -> null
            }
        }.distinct()
        val named = namedKeys[key.lowercase()]
        when {
            named != null -> tap(r, named, mods)
            key.length == 1 && mods.isNotEmpty() -> {
                val code = KeyEvent.getExtendedKeyCodeForChar(key.lowercase()[0].code)
                if (code != KeyEvent.VK_UNDEFINED) tap(r, code, mods + if (key[0].isUpperCase()) listOf(KeyEvent.VK_SHIFT) else emptyList())
            }
            key.isNotEmpty() -> typeText(r, key)
        }
    }

    private val namedKeys = mapOf(
        "enter" to KeyEvent.VK_ENTER, "return" to KeyEvent.VK_ENTER, "backspace" to KeyEvent.VK_BACK_SPACE,
        "tab" to KeyEvent.VK_TAB, "escape" to KeyEvent.VK_ESCAPE, "space" to KeyEvent.VK_SPACE,
        "up" to KeyEvent.VK_UP, "down" to KeyEvent.VK_DOWN, "left" to KeyEvent.VK_LEFT, "right" to KeyEvent.VK_RIGHT,
        "home" to KeyEvent.VK_HOME, "end" to KeyEvent.VK_END, "pageup" to KeyEvent.VK_PAGE_UP, "pagedown" to KeyEvent.VK_PAGE_DOWN,
        "delete" to KeyEvent.VK_DELETE,
        "f1" to KeyEvent.VK_F1, "f2" to KeyEvent.VK_F2, "f3" to KeyEvent.VK_F3, "f4" to KeyEvent.VK_F4,
        "f5" to KeyEvent.VK_F5, "f6" to KeyEvent.VK_F6, "f7" to KeyEvent.VK_F7, "f8" to KeyEvent.VK_F8,
        "f9" to KeyEvent.VK_F9, "f10" to KeyEvent.VK_F10, "f11" to KeyEvent.VK_F11, "f12" to KeyEvent.VK_F12,
    )
}

package dev.orbit.desktop.platform

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.BaseTSD
import com.sun.jna.platform.win32.KnownFolders
import com.sun.jna.platform.win32.Shell32Util
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinReg
import com.sun.jna.platform.win32.WinUser
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import dev.orbit.desktop.model.Log
import java.awt.Window

/**
 * Win32 bits through JNA. Every entry point checks [Os.isWindows] and swallows failures so the
 * app keeps running (and `./gradlew run` works on macOS for development).
 */
object Win32 {
    // Virtual keys
    const val VK_MEDIA_NEXT_TRACK = 0xB0
    const val VK_MEDIA_PREV_TRACK = 0xB1
    const val VK_MEDIA_STOP = 0xB2
    const val VK_MEDIA_PLAY_PAUSE = 0xB3
    const val VK_VOLUME_MUTE = 0xAD
    const val VK_VOLUME_DOWN = 0xAE
    const val VK_VOLUME_UP = 0xAF

    private const val KEYEVENTF_EXTENDEDKEY = 0x0001
    private const val KEYEVENTF_KEYUP = 0x0002
    private const val KEYEVENTF_UNICODE = 0x0004
    private const val MOUSEEVENTF_WHEEL = 0x0800
    private const val MOUSEEVENTF_HWHEEL = 0x1000
    private const val WM_SYSCOMMAND = 0x0112
    private const val SC_SCREENSAVE = 0xF140
    private const val SC_MONITORPOWER = 0xF170

    @Suppress("FunctionName")
    private interface Kernel32Ex : StdCallLibrary {
        fun GetSystemPowerStatus(status: SystemPowerStatus): Boolean
        fun GetTickCount64(): Long

        companion object {
            val INSTANCE: Kernel32Ex by lazy { Native.load("kernel32", Kernel32Ex::class.java) }
        }
    }

    @Suppress("FunctionName")
    private interface User32Ex : StdCallLibrary {
        fun keybd_event(bVk: Byte, bScan: Byte, dwFlags: Int, dwExtraInfo: BaseTSD.ULONG_PTR)

        companion object {
            val INSTANCE: User32Ex by lazy { Native.load("user32", User32Ex::class.java) }
        }
    }

    @Suppress("FunctionName")
    private interface Dwmapi : StdCallLibrary {
        fun DwmSetWindowAttribute(hwnd: WinDef.HWND, attr: Int, value: IntByReference, size: Int): Int

        companion object {
            val INSTANCE: Dwmapi by lazy { Native.load("dwmapi", Dwmapi::class.java) }
        }
    }

    @Structure.FieldOrder("ACLineStatus", "BatteryFlag", "BatteryLifePercent", "SystemStatusFlag", "BatteryLifeTime", "BatteryFullLifeTime")
    class SystemPowerStatus : Structure() {
        @JvmField var ACLineStatus: Byte = 0
        @JvmField var BatteryFlag: Byte = 0
        @JvmField var BatteryLifePercent: Byte = 0
        @JvmField var SystemStatusFlag: Byte = 0
        @JvmField var BatteryLifeTime: Int = 0
        @JvmField var BatteryFullLifeTime: Int = 0
    }

    data class Power(val hasBattery: Boolean, val level: Int, val charging: Boolean)

    fun powerStatus(): Power? {
        if (!Os.isWindows) return null
        return runCatching {
            val s = SystemPowerStatus()
            if (!Kernel32Ex.INSTANCE.GetSystemPowerStatus(s)) return null
            val flag = s.BatteryFlag.toInt() and 0xff
            val pct = s.BatteryLifePercent.toInt() and 0xff
            val ac = s.ACLineStatus.toInt() and 0xff
            val has = flag != 128 && flag != 255 && pct != 255
            Power(has, if (pct == 255) 100 else pct, ac == 1 && (flag and 8 != 0 || pct < 100))
        }.onFailure { Log.warn("GetSystemPowerStatus: ${it.message}") }.getOrNull()
    }

    fun uptimeMs(): Long? = if (!Os.isWindows) null else runCatching { Kernel32Ex.INSTANCE.GetTickCount64() }.getOrNull()

    /** Media / volume keys (VK_MEDIA_*). */
    fun tapKey(vk: Int) {
        if (!Os.isWindows) return
        runCatching {
            val u = User32Ex.INSTANCE
            u.keybd_event(vk.toByte(), 0, KEYEVENTF_EXTENDEDKEY, BaseTSD.ULONG_PTR(0))
            u.keybd_event(vk.toByte(), 0, KEYEVENTF_EXTENDEDKEY or KEYEVENTF_KEYUP, BaseTSD.ULONG_PTR(0))
        }.onFailure { Log.warn("keybd_event: ${it.message}") }
    }

    /** Type arbitrary Unicode text with SendInput(KEYEVENTF_UNICODE). */
    fun typeUnicode(text: String): Boolean {
        if (!Os.isWindows) return false
        return runCatching {
            for (ch in text) {
                if (ch == '\n') { /* Enter */
                    keyVk(0x0D); continue
                }
                for (up in listOf(false, true)) {
                    val inp = WinUser.INPUT()
                    inp.type = WinDef.DWORD(WinUser.INPUT.INPUT_KEYBOARD.toLong())
                    inp.input.setType("ki")
                    inp.input.ki.wVk = WinDef.WORD(0)
                    inp.input.ki.wScan = WinDef.WORD(ch.code.toLong())
                    inp.input.ki.dwFlags = WinDef.DWORD((KEYEVENTF_UNICODE or if (up) KEYEVENTF_KEYUP else 0).toLong())
                    inp.input.ki.time = WinDef.DWORD(0)
                    inp.input.ki.dwExtraInfo = BaseTSD.ULONG_PTR(0)
                    User32.INSTANCE.SendInput(WinDef.DWORD(1), arrayOf(inp), inp.size())
                }
            }
            true
        }.onFailure { Log.warn("SendInput unicode: ${it.message}") }.getOrDefault(false)
    }

    private fun keyVk(vk: Int) {
        User32Ex.INSTANCE.keybd_event(vk.toByte(), 0, 0, BaseTSD.ULONG_PTR(0))
        User32Ex.INSTANCE.keybd_event(vk.toByte(), 0, KEYEVENTF_KEYUP, BaseTSD.ULONG_PTR(0))
    }

    /** Smooth wheel scrolling (WHEEL_DELTA = 120 per notch; smaller values scroll less). */
    fun wheel(dx: Int, dy: Int): Boolean {
        if (!Os.isWindows) return false
        return runCatching {
            fun send(flags: Int, amount: Int) {
                if (amount == 0) return
                val inp = WinUser.INPUT()
                inp.type = WinDef.DWORD(WinUser.INPUT.INPUT_MOUSE.toLong())
                inp.input.setType("mi")
                inp.input.mi.dx = WinDef.LONG(0)
                inp.input.mi.dy = WinDef.LONG(0)
                inp.input.mi.mouseData = WinDef.DWORD(amount.toLong() and 0xffffffffL)
                inp.input.mi.dwFlags = WinDef.DWORD(flags.toLong())
                inp.input.mi.time = WinDef.DWORD(0)
                inp.input.mi.dwExtraInfo = BaseTSD.ULONG_PTR(0)
                User32.INSTANCE.SendInput(WinDef.DWORD(1), arrayOf(inp), inp.size())
            }
            send(MOUSEEVENTF_WHEEL, dy)
            send(MOUSEEVENTF_HWHEEL, dx)
            true
        }.getOrDefault(false)
    }

    fun lockWorkstation(): Boolean = Os.isWindows && runCatching { User32.INSTANCE.LockWorkStation().booleanValue() }.getOrDefault(false)

    private fun broadcastSysCommand(cmd: Int, lParam: Long) {
        runCatching {
            val broadcast = WinDef.HWND(Pointer.createConstant(0xFFFF))
            User32.INSTANCE.PostMessage(broadcast, WM_SYSCOMMAND, WinDef.WPARAM(cmd.toLong()), WinDef.LPARAM(lParam))
        }.onFailure { Log.warn("PostMessage: ${it.message}") }
    }

    fun startScreenSaver() { if (Os.isWindows) broadcastSysCommand(SC_SCREENSAVE, 0) }
    fun displayOff() { if (Os.isWindows) broadcastSysCommand(SC_MONITORPOWER, 2) }

    /** Windows 11: tint the standard title bar with the canvas colour (and dark mode for dark). */
    fun styleTitleBar(window: Window, dark: Boolean, captionRgb: Int, textRgb: Int) {
        if (!Os.isWindows) return
        runCatching {
            val hwnd = WinDef.HWND(Native.getComponentPointer(window))
            val dwm = Dwmapi.INSTANCE
            dwm.DwmSetWindowAttribute(hwnd, 20, IntByReference(if (dark) 1 else 0), 4) // DWMWA_USE_IMMERSIVE_DARK_MODE
            // COLORREF is 0x00BBGGRR
            fun bgr(rgb: Int) = ((rgb and 0xff) shl 16) or (rgb and 0xff00) or ((rgb shr 16) and 0xff)
            dwm.DwmSetWindowAttribute(hwnd, 35, IntByReference(bgr(captionRgb)), 4) // DWMWA_CAPTION_COLOR (Win11)
            dwm.DwmSetWindowAttribute(hwnd, 36, IntByReference(bgr(textRgb)), 4)    // DWMWA_TEXT_COLOR
            dwm.DwmSetWindowAttribute(hwnd, 34, IntByReference(-2), 4)            // DWMWA_BORDER_COLOR = none
        }.onFailure { Log.debug("DwmSetWindowAttribute: ${it.message}") }
    }

    fun regString(root: WinReg.HKEY, key: String, value: String): String? =
        if (!Os.isWindows) null else runCatching {
            if (Advapi32Util.registryValueExists(root, key, value)) Advapi32Util.registryGetStringValue(root, key, value) else null
        }.getOrNull()
}

object WinShell {
    /** Known folder path (handles OneDrive-redirected Desktop/Documents). */
    fun knownFolder(name: String): String? {
        if (!Os.isWindows) return null
        val id = when (name) {
            "Desktop" -> KnownFolders.FOLDERID_Desktop
            "Documents" -> KnownFolders.FOLDERID_Documents
            "Downloads" -> KnownFolders.FOLDERID_Downloads
            "Pictures" -> KnownFolders.FOLDERID_Pictures
            "Music" -> KnownFolders.FOLDERID_Music
            "Videos" -> KnownFolders.FOLDERID_Videos
            else -> return null
        }
        return runCatching { Shell32Util.getKnownFolderPath(id) }.getOrNull()
    }
}

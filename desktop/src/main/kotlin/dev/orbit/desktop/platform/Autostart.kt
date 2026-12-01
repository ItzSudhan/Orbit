package dev.orbit.desktop.platform

import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import dev.orbit.desktop.model.Log

/** Launch at sign-in: HKCU\Software\Microsoft\Windows\CurrentVersion\Run\Orbit = "<Orbit.exe>" --minimized */
object Autostart {
    private const val KEY = "Software\\Microsoft\\Windows\\CurrentVersion\\Run"
    private const val NAME = "Orbit"

    /** Path of the installed launcher (set by jpackage); null when running from Gradle. */
    val exePath: String? get() = System.getProperty("jpackage.app-path")

    val supported get() = Os.isWindows && exePath != null

    fun isEnabled(): Boolean = Os.isWindows && runCatching { Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, KEY, NAME) }.getOrDefault(false)

    fun setEnabled(on: Boolean): Boolean {
        if (!Os.isWindows) return false
        return runCatching {
            if (on) {
                val exe = exePath ?: return false
                Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, KEY, NAME, "\"$exe\" --minimized")
            } else if (Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, KEY, NAME)) {
                Advapi32Util.registryDeleteValue(WinReg.HKEY_CURRENT_USER, KEY, NAME)
            }
            true
        }.onFailure { Log.warn("autostart: ${it.message}") }.getOrDefault(false)
    }
}

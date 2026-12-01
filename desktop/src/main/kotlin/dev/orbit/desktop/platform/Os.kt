package dev.orbit.desktop.platform

import dev.orbit.desktop.model.Log
import java.awt.Desktop
import java.io.File
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** OS detection and small process helpers. Everything Windows-only is guarded by [Os.isWindows]. */
object Os {
    private val name = System.getProperty("os.name").lowercase()
    val isWindows = name.startsWith("windows")
    val isMac = name.contains("mac") || name.contains("darwin")
    val isLinux = !isWindows && !isMac

    /** "windows-x64", "macos-arm64", … the per-OS folder name used in appResources/. */
    val resourceDirName: String
        get() {
            val os = when {
                isWindows -> "windows"
                isMac -> "macos"
                else -> "linux"
            }
            val arch = System.getProperty("os.arch").lowercase().let { if (it == "aarch64" || it == "arm64") "arm64" else "x64" }
            return "$os-$arch"
        }

    val hostName: String by lazy {
        System.getenv("COMPUTERNAME")?.takeIf { it.isNotBlank() }?.let { pretty(it) }
            ?: runCatching { if (isMac) exec(listOf("scutil", "--get", "ComputerName"), 2).output.trim() else "" }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: runCatching { java.net.InetAddress.getLocalHost().hostName.substringBefore('.') }.getOrNull()
            ?: "My PC"
    }

    /** DESKTOP-AB12CD → keep; "SUDHANS-PC" → "Sudhans-PC" is nicer but we keep case for all-caps names with digits. */
    private fun pretty(s: String): String =
        if (s.all { !it.isLetter() || it.isUpperCase() } && s.none { it.isDigit() }) s.lowercase().replaceFirstChar { it.uppercase() } else s

    data class Result(val exit: Int, val output: String)

    /** Run a process and wait (output = stdout+stderr). Never throws. */
    fun exec(cmd: List<String>, timeoutSec: Long = 30, dir: File? = null): Result = try {
        val p = ProcessBuilder(cmd).redirectErrorStream(true).apply { if (dir != null) directory(dir) }.start()
        p.outputStream.close()
        val out = StringBuilder()
        val reader = thread(isDaemon = true, name = "exec-reader") {
            runCatching { p.inputStream.bufferedReader().forEachLine { if (out.length < 64_000) out.appendLine(it) } }
        }
        if (!p.waitFor(timeoutSec, TimeUnit.SECONDS)) {
            p.destroyForcibly()
            Result(-1, "timed out")
        } else {
            reader.join(500)
            Result(p.exitValue(), out.toString())
        }
    } catch (e: Exception) {
        Result(-1, e.message ?: e.toString())
    }

    /** Fire and forget. */
    fun spawn(cmd: List<String>) {
        thread(isDaemon = true, name = "spawn") {
            val r = exec(cmd, 120)
            if (r.exit != 0) Log.warn("${cmd.joinToString(" ")} exited ${r.exit}: ${r.output.take(300)}")
        }
    }

    /** A user shell command: `cmd /c` on Windows, a login zsh/sh elsewhere. */
    fun shellCommand(command: String): List<String> = when {
        isWindows -> listOf("cmd.exe", "/c", command)
        isMac -> listOf("/bin/zsh", "-lc", command)
        else -> listOf("/bin/sh", "-lc", command)
    }

    fun powershell(script: String): List<String> =
        listOf("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-Command", script)

    fun openUrl(url: String) {
        thread(isDaemon = true) {
            val ok = runCatching { Desktop.getDesktop().browse(URI(url)); true }.getOrDefault(false)
            if (!ok) when {
                isWindows -> exec(listOf("rundll32", "url.dll,FileProtocolHandler", url))
                isMac -> exec(listOf("open", url))
                else -> exec(listOf("xdg-open", url))
            }
        }
    }

    fun openFile(path: String) {
        thread(isDaemon = true) {
            val ok = runCatching { Desktop.getDesktop().open(File(path)); true }.getOrDefault(false)
            if (!ok) when {
                isWindows -> exec(listOf("explorer.exe", path))
                isMac -> exec(listOf("open", path))
                else -> exec(listOf("xdg-open", path))
            }
        }
    }

    /** Show a file selected in Explorer / Finder. */
    fun reveal(path: String) {
        thread(isDaemon = true) {
            when {
                isWindows -> exec(listOf("explorer.exe", "/select,", File(path).absolutePath))
                isMac -> exec(listOf("open", "-R", path))
                else -> exec(listOf("xdg-open", File(path).parent ?: path))
            }
        }
    }

    /** %APPDATA%\Orbit on Windows. On macOS a separate folder from the native Mac app. */
    val dataDir: File by lazy {
        System.getenv("ORBIT_DATA_DIR")?.takeIf { it.isNotBlank() }?.let { return@lazy File(it.replaceFirst("~", System.getProperty("user.home"))) }
        val home = System.getProperty("user.home")
        when {
            isWindows -> File(System.getenv("APPDATA") ?: "$home\\AppData\\Roaming", "Orbit")
            isMac -> File(home, "Library/Application Support/Orbit Desktop")
            else -> File(System.getenv("XDG_DATA_HOME") ?: "$home/.local/share", "orbit-desktop")
        }
    }

    val downloadsDir: File by lazy {
        val known = if (isWindows) WinShell.knownFolder("Downloads") else null
        File(known ?: (System.getProperty("user.home") + File.separator + "Downloads"))
    }
}

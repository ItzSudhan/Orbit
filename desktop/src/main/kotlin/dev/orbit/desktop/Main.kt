package dev.orbit.desktop

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import dev.orbit.desktop.ui.components.decodeImage
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberTrayState
import androidx.compose.ui.window.rememberWindowState
import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.model.Log
import dev.orbit.desktop.model.Section
import dev.orbit.desktop.platform.FilePicker
import dev.orbit.desktop.platform.Os
import dev.orbit.desktop.platform.Win32
import dev.orbit.desktop.ui.OrbitApp
import dev.orbit.desktop.ui.theme.DarkColors
import dev.orbit.desktop.ui.theme.LightColors
import java.awt.Dimension
import java.awt.EventQueue
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.io.File
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.channels.FileLock
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * Point JNA at the native orbit-core. Packaged apps: jpackage puts appResources/<os-arch>/ into
 * `compose.application.resources.dir`. From Gradle (run / screenshots) the property is set too;
 * as a last resort fall back to ./appResources/<os-arch>.
 */
fun configureNativeLibrary() {
    val dirs = listOfNotNull(
        System.getProperty("compose.application.resources.dir"),
        File("appResources/${Os.resourceDirName}").absolutePath,
        File("desktop/appResources/${Os.resourceDirName}").absolutePath,
    ).filter { File(it).isDirectory }
    val existing = System.getProperty("jna.library.path")?.takeIf { it.isNotBlank() }
    System.setProperty("jna.library.path", (listOfNotNull(existing) + dirs).joinToString(File.pathSeparator))
}

/**
 * Single instance: an exclusive lock in the data dir. The first instance listens on a loopback
 * port (written next to the lock); later launches poke it ("show") and exit.
 */
private object SingleInstance {
    private var lock: FileLock? = null
    private val lockFile get() = File(Os.dataDir, "instance.lock")
    private val portFile get() = File(Os.dataDir, "instance.port")

    fun acquire(onShow: () -> Unit): Boolean {
        Os.dataDir.mkdirs()
        val ch = RandomAccessFile(lockFile, "rw").channel
        lock = runCatching { ch.tryLock() }.getOrNull()
        if (lock == null) {
            runCatching {
                val port = portFile.readText().trim().toInt()
                Socket(InetAddress.getLoopbackAddress(), port).use { it.getOutputStream().write("show\n".toByteArray()) }
            }
            return false
        }
        runCatching {
            val server = ServerSocket(0, 4, InetAddress.getLoopbackAddress())
            portFile.writeText(server.localPort.toString())
            thread(name = "orbit-instance", isDaemon = true) {
                while (true) {
                    val s = runCatching { server.accept() }.getOrNull() ?: break
                    runCatching { s.use { if (it.getInputStream().bufferedReader().readLine() == "show") EventQueue.invokeLater(onShow) } }
                }
            }
        }
        return true
    }
}

/** Classpath PNG → Painter (window and tray icons). */
private fun iconPainter(path: String): Painter {
    val bytes = AppModel::class.java.getResourceAsStream("/$path")?.use { it.readBytes() }
    return BitmapPainter(decodeImage(bytes) ?: error("missing $path"))
}

fun main(args: Array<String>) {
    configureNativeLibrary()
    val startHidden = "--minimized" in args
    var showRequest by mutableStateOf(0)
    val demo = System.getenv("ORBIT_DEMO") == "1"
    if (!demo && !SingleInstance.acquire { showRequest++ }) {
        println("Orbit is already running; brought it to the front.")
        exitProcess(0)
    }

    val model = AppModel()
    application(exitProcessOnExit = true) {
        var windowOpen by remember { mutableStateOf(!startHidden) }
        val trayState = rememberTrayState()
        val sysDark = isSystemInDarkTheme()
        val dark = when (model.settings.data.appearance) { "dark" -> true; "light" -> false; else -> sysDark }

        fun open(target: Section? = null) {
            windowOpen = true
            model.windowVisible = true
            target?.let { model.navigate(it) }
        }

        fun quit() {
            runCatching { model.shutdown() }.onFailure { Log.warn("shutdown: ${it.message}") }
            exitApplication()
        }

        LaunchedEffect(Unit) {
            model.notifier.tray = trayState
            model.requestFront = { open() }
            model.requestExit = { quit() }
            model.launch()
        }
        LaunchedEffect(showRequest) { if (showRequest > 0) open() }
        // After the window (and its Skia surfaces) is disposed, collect once so the Serial GC hands
        // the freed heap back to the OS while Orbit idles in the tray.
        LaunchedEffect(windowOpen) {
            if (!windowOpen) { kotlinx.coroutines.delay(1500); System.gc() }
        }

        Tray(
            // Windows: the full-colour tile reads fine at 16px. macOS menu bar: the white glyph.
            icon = remember { iconPainter(if (Os.isMac) "icons/tray-mac.png" else "icons/tray.png") },
            state = trayState,
            tooltip = "Orbit",
            onAction = { open(model.notifier.consumeTarget()) },
            menu = {
                Item("Open Orbit", onClick = { open() })
                Item("Pair a device…", onClick = { open(); model.openQR() })
                Separator()
                val d = model.primaryDevice?.takeIf { it.connected }
                if (d != null) {
                    Item("Ping ${d.name}", onClick = { model.ping(d.id) })
                    Item("Find ${d.name}", onClick = { model.findPhone(d.id) })
                    Item("Send files to ${d.name}…", onClick = { model.pickAndSendFiles(d.id) })
                    Item("Send clipboard", onClick = { model.sendClipboard(d.id) })
                    Item("Phone screen", onClick = { open(Section.Phone) })
                } else {
                    Item(if (model.nodeRunning) "No phone connected" else "Orbit is offline", enabled = false, onClick = {})
                }
                Separator()
                Item("Settings", onClick = { open(Section.Settings) })
                Item("Quit Orbit", onClick = { quit() })
            },
        )

        if (windowOpen) {
            // The whole window (and its Compose scene / Skia surfaces) is disposed when closed to the
            // tray, so a hidden Orbit only keeps the model and the core alive.
            val state = rememberWindowState(size = DpSize(1340.dp, 900.dp), position = WindowPosition.PlatformDefault)
            Window(
                onCloseRequest = {
                    if (model.settings.data.closeToTray) {
                        windowOpen = false
                        model.windowVisible = false
                        if (!model.settings.data.trayHintShown) {
                            model.settings.update { it.copy(trayHintShown = true) }
                            model.notifier.post("Orbit is still running", "It lives in the tray, keeping your phone linked. Quit from the tray menu.", null, force = true)
                        }
                    } else quit()
                },
                state = state,
                title = "Orbit",
                icon = remember { iconPainter("icons/orbit.png") },
            ) {
                LaunchedEffect(Unit) {
                    window.minimumSize = Dimension(1120, 760)
                    FilePicker.owner = window
                    model.windowVisible = true
                }
                LaunchedEffect(showRequest) { window.toFront(); window.requestFocus() }
                LaunchedEffect(dark) {
                    val c = if (dark) DarkColors else LightColors
                    Win32.styleTitleBar(window, dark, c.canvas.toArgb() and 0xffffff, c.ink.toArgb() and 0xffffff)
                }
                DisposableEffect(Unit) {
                    val l = object : WindowAdapter() {
                        override fun windowGainedFocus(e: WindowEvent?) { model.notifier.windowFocused = true }
                        override fun windowLostFocus(e: WindowEvent?) { model.notifier.windowFocused = false }
                    }
                    window.addWindowFocusListener(l)
                    onDispose {
                        window.removeWindowFocusListener(l)
                        model.notifier.windowFocused = false
                        if (FilePicker.owner === window) FilePicker.owner = null
                    }
                }
                OrbitApp(model, dark)
            }
        }
    }
}

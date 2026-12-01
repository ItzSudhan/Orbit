package dev.orbit.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.model.Demo
import dev.orbit.desktop.model.Section
import dev.orbit.desktop.ui.OrbitApp
import org.jetbrains.skia.EncodedImageFormat
import uniffi.orbit_core.PairRequest
import java.io.File

/**
 * Renders screens offscreen with demo data: `./gradlew screenshots` (ORBIT_DEMO=1, headless).
 * Optional args after the output dir: section names to limit the run, e.g. `home phone`.
 */
fun main(args: Array<String>) {
    configureNativeLibrary()
    val out = File(args.firstOrNull() ?: "screenshots").apply { mkdirs() }
    val only = args.drop(1).map { it.lowercase() }.toSet()
    val model = AppModel(demo = true)
    model.launch()
    val w = 1340; val h = 900; val scale = 1.5f

    fun shot(name: String, dark: Boolean, setup: () -> Unit = {}, teardown: () -> Unit = {}, height: Int = h) {
        if (only.isNotEmpty() && only.none { name.contains(it) }) return
        setup()
        val scene = ImageComposeScene((w * scale).toInt(), (height * scale).toInt(), Density(scale)) { OrbitApp(model, dark) }
        var t = 0L
        repeat(40) { scene.render(t); t += 50_000_000L }
        val img = scene.render(t)
        val png = img.encodeToData(EncodedImageFormat.PNG) ?: error("encode failed")
        File(out, "$name-${if (dark) "dark" else "light"}.png").writeBytes(png.bytes)
        scene.close()
        teardown()
        println("wrote $name ${if (dark) "dark" else "light"}")
    }

    val sections = listOf(
        "01-home" to Section.Home, "02-devices" to Section.Devices, "03-messages" to Section.Messages, "04-files" to Section.Files,
        "05-phone" to Section.Phone, "06-notifications" to Section.Notifications, "07-media" to Section.Media,
        "08-transfers" to Section.Transfers, "09-commands" to Section.Commands, "10-settings" to Section.Settings,
    )
    for (dark in listOf(false, true)) {
        for ((name, s) in sections) shot(name, dark, { model.section = s })
        shot("11-pairing-qr", dark, { model.section = Section.Home; model.showQR = true }, { model.showQR = false })
        shot("12-pair-request", dark, {
            model.section = Section.Devices
            model.pairRequest = PairRequest(model.devices[Demo.NEAR]!!, "482915", true)
        }, { model.pairRequest = null })
    }
    for (dark in listOf(false, true)) {
        shot("14-settings-updates", dark, { model.section = Section.Settings }, height = 1700)
        shot("13-update-sheet", dark, { model.section = Section.Home; model.updater.showSheet = true }, { model.updater.showSheet = false })
    }
    kotlin.system.exitProcess(0)
}

package dev.orbit.desktop.features

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.model.Log
import dev.orbit.desktop.model.Tint
import dev.orbit.desktop.model.num
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.awt.BasicStroke
import java.awt.Color
import java.awt.GraphicsEnvironment
import java.awt.MouseInfo
import java.awt.Rectangle
import java.awt.RenderingHints
import java.awt.Robot
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.imageio.stream.MemoryCacheImageOutputStream

/**
 * The phone looks at this PC: `screen.capture` → screenshot file (purpose "screenshot");
 * `screen.stream.start` → channel-1 JPEG frames (Robot.createScreenCapture) until
 * `screen.stream.stop`. The capture thread only exists while a phone is viewing.
 */
class ScreenShare(private val model: AppModel) {
    var streamingTo by mutableStateOf<String?>(null)
        private set
    @Volatile private var thread: Thread? = null
    @Volatile private var running = false

    private fun robot(): Robot? = if (GraphicsEnvironment.isHeadless()) null else runCatching { Robot() }.getOrNull()
    private fun primaryBounds(): Rectangle = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration.bounds

    fun capture(deviceId: String) {
        model.scope.launch {
            val file = withContext(Dispatchers.IO) {
                runCatching {
                    val r = robot() ?: error("No display")
                    val mr = r.createMultiResolutionScreenCapture(primaryBounds())
                    val img = mr.resolutionVariants.maxByOrNull { it.getWidth(null) } as BufferedImage
                    val name = "PC Screenshot ${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd 'at' HH.mm.ss"))}.png"
                    val f = File(System.getProperty("java.io.tmpdir"), name)
                    ImageIO.write(img, "png", f)
                    f
                }.onFailure { Log.warn("screen.capture failed: ${it.message}") }.getOrNull()
            }
            if (file == null) {
                model.toast("warning", "Screenshot failed", null, Tint.Danger)
                return@launch
            }
            model.run("Send screenshot", deviceId) { it.sendFileWithOptions(deviceId, file.absolutePath, "screenshot", null) }
            model.toast("screenshot", "Screenshot sent to ${model.deviceName(deviceId)}")
        }
    }

    fun startStream(deviceId: String, b: JsonObject) {
        stopStream(notify = false)
        val maxWidth = (b.num("maxWidth") ?: 1280.0).toInt().coerceIn(160, 3840)
        val fps = (b.num("fps") ?: 15.0).toInt().coerceIn(1, 30)
        val quality = ((b.num("quality") ?: 60.0) / 100.0).toFloat().coerceIn(0.1f, 1f)
        val r = robot()
        if (r == null) {
            model.send(deviceId, "screen.stream.state", "active" to false, "error" to "No display available")
            return
        }
        running = true
        streamingTo = deviceId
        val node = model.node
        val t = Thread({
            val interval = 1000L / fps
            var errors = 0
            while (running) {
                val start = System.currentTimeMillis()
                try {
                    val bounds = primaryBounds()
                    val shot = r.createScreenCapture(bounds)
                    val scale = minOf(1.0, maxWidth.toDouble() / shot.width)
                    val w = ((shot.width * scale).toInt() and 1.inv()).coerceAtLeast(2)
                    val h = ((shot.height * scale).toInt() and 1.inv()).coerceAtLeast(2)
                    val frame = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
                    val g = frame.createGraphics()
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                    g.drawImage(shot, 0, 0, w, h, null)
                    // Robot captures don't include the cursor: draw a ring where it is.
                    MouseInfo.getPointerInfo()?.location?.let { p ->
                        val cx = ((p.x - bounds.x) * w.toDouble() / bounds.width).toInt()
                        val cy = ((p.y - bounds.y) * h.toDouble() / bounds.height).toInt()
                        val rad = maxOf(6, w / 110)
                        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                        g.color = Color(91, 127, 219, 110); g.fillOval(cx - rad, cy - rad, rad * 2, rad * 2)
                        g.color = Color.WHITE; g.stroke = BasicStroke(2f); g.drawOval(cx - rad, cy - rad, rad * 2, rad * 2)
                    }
                    g.dispose()
                    val jpeg = encodeJpeg(frame, quality)
                    val data = ByteArray(4 + jpeg.size)
                    data[0] = (w shr 8).toByte(); data[1] = w.toByte(); data[2] = (h shr 8).toByte(); data[3] = h.toByte()
                    System.arraycopy(jpeg, 0, data, 4, jpeg.size)
                    node?.sendFrame(deviceId, 1u, data)
                    errors = 0
                } catch (e: Exception) {
                    if (++errors > 20) {
                        Log.warn("screen stream failed: ${e.message}")
                        model.scope.launch {
                            model.send(deviceId, "screen.stream.state", "active" to false, "error" to (e.message ?: "capture failed"))
                            stopStream(notify = false)
                        }
                        break
                    }
                }
                val spent = System.currentTimeMillis() - start
                if (spent < interval) runCatching { Thread.sleep(interval - spent) }
            }
        }, "orbit-screen")
        t.isDaemon = true
        t.priority = Thread.NORM_PRIORITY - 1
        thread = t
        t.start()
        model.send(deviceId, "screen.stream.state", "active" to true)
        Log.info("screen stream → ${model.deviceName(deviceId)} max ${maxWidth}px @${fps}fps q${(quality * 100).toInt()}")
        model.toast("screen", "${model.deviceName(deviceId)} is viewing this screen", "$fps fps")
    }

    fun stopStream(notify: Boolean) {
        val to = streamingTo
        running = false
        thread?.interrupt()
        thread = null
        streamingTo = null
        if (notify && to != null) model.send(to, "screen.stream.state", "active" to false)
        if (to != null) Log.info("screen stream stopped")
    }

    companion object {
        fun encodeJpeg(img: BufferedImage, quality: Float): ByteArray {
            val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
            val bos = ByteArrayOutputStream()
            MemoryCacheImageOutputStream(bos).use { out ->
                writer.output = out
                val p = writer.defaultWriteParam
                p.compressionMode = ImageWriteParam.MODE_EXPLICIT
                p.compressionQuality = quality
                writer.write(null, IIOImage(img, null, null), p)
            }
            writer.dispose()
            return bos.toByteArray()
        }
    }
}

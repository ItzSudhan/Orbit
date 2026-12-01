package dev.orbit.desktop.features

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.model.Log
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import kotlin.math.PI
import kotlin.math.sin

/** The phone is looking for this PC: ring loudly (synthesized chime) until stopped (max 60 s). */
class FindMy(private val model: AppModel) {
    var ringingFrom by mutableStateOf<String?>(null)
        private set
    @Volatile private var playing = false

    fun ring(from: String) {
        Log.info("findmyphone from $from: ringing")
        ringingFrom = from
        model.requestFront()
        model.notifier.post("$from is looking for this PC", "Open Orbit to stop the sound", null, force = true)
        if (playing || model.demo) return
        playing = true
        Thread({
            try {
                val rate = 44100f
                val line = AudioSystem.getSourceDataLine(AudioFormat(rate, 16, 1, true, false))
                line.open(AudioFormat(rate, 16, 1, true, false), 8820)
                line.start()
                val started = System.currentTimeMillis()
                val notes = listOf(1318.5, 1568.0, 2093.0)
                while (playing && System.currentTimeMillis() - started < 60_000) {
                    for (f in notes) {
                        if (!playing) break
                        line.write(tone(f, 0.16, rate), 0, (rate * 0.16).toInt() * 2)
                    }
                    line.write(ByteArray((rate * 0.35).toInt() * 2), 0, (rate * 0.35).toInt() * 2)
                }
                line.drain(); line.close()
            } catch (e: Exception) {
                Log.warn("find-my sound failed: ${e.message}")
                repeat(3) { java.awt.Toolkit.getDefaultToolkit().beep() }
            } finally {
                playing = false
            }
        }, "orbit-findmy").apply { isDaemon = true }.start()
    }

    private fun tone(freq: Double, sec: Double, rate: Float): ByteArray {
        val n = (rate * sec).toInt()
        val out = ByteArray(n * 2)
        for (i in 0 until n) {
            val env = minOf(1.0, i / 400.0) * minOf(1.0, (n - i) / 800.0)
            val v = (sin(2 * PI * freq * i / rate) * 0.85 * env * Short.MAX_VALUE).toInt()
            out[2 * i] = v.toByte(); out[2 * i + 1] = (v shr 8).toByte()
        }
        return out
    }

    fun stop() {
        if (ringingFrom == null && !playing) return
        playing = false
        ringingFrom = null
    }
}

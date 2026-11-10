package dev.orbit.android.ui

import dev.orbit.android.data.OrbitRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Coalesces pointer motion into ~90 Hz `input.move` / `input.scroll` packets; clicks and keys go out immediately. */
object InputSender {
    private val lock = Any()
    private var mx = 0.0
    private var my = 0.0
    private var sx = 0.0
    private var sy = 0.0
    private var job: Job? = null

    private fun ensure() {
        if (job?.isActive == true) return
        job = OrbitRepository.scope.launch {
            var idle = 0
            while (isActive && idle < 200) {
                delay(11)
                if (flush()) idle = 0 else idle++
            }
        }
    }

    fun move(dx: Double, dy: Double) { synchronized(lock) { mx += dx; my += dy }; ensure() }
    fun scroll(dx: Double, dy: Double) { synchronized(lock) { sx += dx; sy += dy }; ensure() }

    private fun fmt(v: Double) = String.format(Locale.US, "%.2f", v)

    fun flush(): Boolean {
        val (a, b, c, d) = synchronized(lock) { val r = listOf(mx, my, sx, sy); mx = 0.0; my = 0.0; sx = 0.0; sy = 0.0; r }
        var sent = false
        if (a != 0.0 || b != 0.0) { OrbitRepository.sendToPrimary("input.move", """{"dx":${fmt(a)},"dy":${fmt(b)}}""", quiet = true); sent = true }
        if (c != 0.0 || d != 0.0) { OrbitRepository.sendToPrimary("input.scroll", """{"dx":${fmt(c)},"dy":${fmt(d)}}""", quiet = true); sent = true }
        return sent
    }

    fun click(button: String = "left", count: Int = 1) { flush(); OrbitRepository.sendToPrimary("input.click", """{"button":"$button","count":$count}""", quiet = true) }
    fun drag(start: Boolean) { flush(); OrbitRepository.sendToPrimary("input.drag", """{"state":"${if (start) "start" else "end"}"}""", quiet = true) }
    fun pointer(x: Double, y: Double) = OrbitRepository.sendToPrimary("input.pointer", """{"x":${String.format(Locale.US, "%.4f", x)},"y":${String.format(Locale.US, "%.4f", y)}}""", quiet = true)
    fun text(t: String) { if (t.isNotEmpty()) OrbitRepository.sendToPrimary("input.text", JSONObject().put("text", t).toString(), quiet = true) }
    fun key(key: String, modifiers: Collection<String> = emptyList()) =
        OrbitRepository.sendToPrimary("input.key", JSONObject().put("key", key).put("modifiers", JSONArray(modifiers.toList())).toString(), quiet = true)
}

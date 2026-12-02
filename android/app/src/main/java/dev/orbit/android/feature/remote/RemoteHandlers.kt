package dev.orbit.android.feature.remote

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.orbit.android.data.CoreX
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.data.TAG
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

/**
 * Phone side of PROTOCOL.md §6b: the Mac reading / controlling this phone. Packets the phone
 * merely receives as answers (fs.listing, screen.stream.state, system.volume.state, …) are not
 * handled here and return false.
 */
object RemoteHandlers {
    val capabilities: List<String> = listOf("fs", "screen", "remote", "sms", "contacts", "camera", "volume", "connectivity")

    private val main = Handler(Looper.getMainLooper())

    private fun io(block: () -> Unit) {
        OrbitRepository.scope.launch(Dispatchers.IO) {
            try { block() } catch (e: Exception) { Log.e(TAG, "remote handler failed", e) }
        }
    }

    /** Returns true if handled. Called on the orbit-events thread. */
    fun handle(ctx: Context, deviceId: String, type: String, body: JSONObject): Boolean {
        val c = ctx.applicationContext
        val cfg = OrbitRepository.cfg
        when (type) {
            // ---- remote input (accessibility) ----
            "remote.tap", "remote.longpress", "remote.swipe", "remote.scroll", "remote.key", "remote.text" -> {
                if (!cfg.remoteControl) { Log.w(TAG, "$type ignored: remote control disabled"); return true }
                val svc = OrbitAccessibilityService.instance
                if (svc == null) {
                    Log.w(TAG, "$type ignored: accessibility service not enabled")
                    RemoteNotify.info(c, "Enable Orbit remote control", "Your computer tried to control this phone. Turn on Orbit in Settings › Accessibility.")
                    return true
                }
                main.post {
                    val ok = when (type) {
                        "remote.tap" -> svc.tap(body.optDouble("x"), body.optDouble("y"))
                        "remote.longpress" -> svc.longPress(body.optDouble("x"), body.optDouble("y"))
                        "remote.swipe" -> svc.swipe(body.optDouble("x1"), body.optDouble("y1"), body.optDouble("x2"), body.optDouble("y2"), body.optLong("durationMs", 300))
                        "remote.scroll" -> svc.scroll(body.optDouble("x", 0.5), body.optDouble("y", 0.5), body.optDouble("dx"), body.optDouble("dy"))
                        "remote.key" -> svc.key(body.optString("key"))
                        else -> svc.typeText(body.optString("text"))
                    }
                    if (!ok) Log.w(TAG, "$type failed")
                }
            }

            // ---- screen ----
            "screen.capture" -> {
                if (!cfg.remoteControl) return true
                captureScreenshot(c, deviceId)
            }
            "screen.stream.start" -> {
                if (!cfg.remoteControl) { ProjectionHolder.sendState(deviceId, false, "Screen sharing is turned off on the phone"); return true }
                ProjectionHolder.request(c, ProjectionRequest(
                    deviceId = deviceId,
                    snapshot = false,
                    maxWidth = body.optInt("maxWidth", 1280).coerceIn(160, 4096),
                    fps = body.optInt("fps", 12).coerceIn(1, ProjectionHolder.MAX_FPS),
                    quality = body.optInt("quality", 60).coerceIn(10, 95),
                ))
            }
            "screen.stream.stop" -> ProjectionHolder.stop(c)
            "screen.stream.config" -> ProjectionHolder.reconfigure(
                deviceId,
                body.optInt("maxWidth", 0).takeIf { it > 0 },
                body.optInt("fps", 0).takeIf { it > 0 },
                body.optInt("quality", 0).takeIf { it > 0 },
            )

            // ---- camera ----
            "camera.capture" -> {
                if (!cfg.remoteControl) return true
                val facing = if (body.optString("facing") == "front") "front" else "back"
                main.post { CameraCaptureActivity.launch(c, deviceId, facing) }
            }

            // ---- sms / contacts ----
            "sms.conversations.request" -> if (cfg.smsSync) io { SmsBridge.conversations(c, deviceId) } else smsOff(deviceId, "sms.conversations", JSONObject().put("conversations", org.json.JSONArray()))
            "sms.messages.request" -> {
                val tid = body.optString("threadId")
                if (cfg.smsSync) io { SmsBridge.messages(c, deviceId, tid, body.optInt("limit", 50)) }
                else smsOff(deviceId, "sms.messages", JSONObject().put("threadId", tid).put("messages", org.json.JSONArray()))
            }
            "sms.send" -> {
                val address = body.optString("address")
                if (cfg.smsSync) io { SmsBridge.send(c, deviceId, address, body.optString("text")) }
                else smsOff(deviceId, "sms.sent", JSONObject().put("address", address).put("ok", false))
            }
            "contacts.request" -> if (cfg.smsSync) io { SmsBridge.contacts(c, deviceId) } else smsOff(deviceId, "contacts", JSONObject().put("contacts", org.json.JSONArray()))

            // ---- volume / ringer / dnd ----
            "system.volume" -> main.post {
                PhoneState.setVolume(c, body)
                main.postDelayed({ OrbitRepository.send(deviceId, "system.volume.state", PhoneState.volumeJson(c), quiet = true) }, 150)
            }
            "system.volume.request" -> OrbitRepository.send(deviceId, "system.volume.state", PhoneState.volumeJson(c), quiet = true)
            "phone.ringer" -> main.post { PhoneState.setRinger(c, body.optString("mode", "normal")) }
            "dnd" -> main.post {
                PhoneState.setDnd(c, body.optBoolean("enabled"))
                OrbitRepository.send(deviceId, "dnd", PhoneState.dndJson(c), quiet = true)
            }

            // ---- files ----
            "fs.roots", "fs.list", "fs.thumbnail", "fs.get" -> {
                val rid = body.optString("requestId")
                val path = body.optString("path")
                if (!cfg.fsSharing) {
                    if (type == "fs.roots" || type == "fs.list") {
                        OrbitRepository.send(deviceId, "fs.listing", JSONObject().put("requestId", rid).put("path", path)
                            .put("entries", org.json.JSONArray()).put("error", "File sharing is turned off on the phone").toString(), quiet = true)
                    }
                    return true
                }
                io {
                    when (type) {
                        "fs.roots" -> FileServer.roots(c, deviceId, rid)
                        "fs.list" -> FileServer.list(c, deviceId, rid, path)
                        "fs.thumbnail" -> FileServer.thumbnail(c, deviceId, rid, path, body.optInt("size", 160))
                        else -> FileServer.get(c, deviceId, path)
                    }
                }
            }
            else -> return false
        }
        return true
    }

    private fun smsOff(deviceId: String, replyType: String, body: JSONObject) {
        body.put("error", "SMS sync is turned off on the phone")
        OrbitRepository.send(deviceId, replyType, body.toString(), quiet = true)
    }

    /** Screenshot of this phone for the Mac: accessibility (API 30+, no prompt) or MediaProjection. */
    private fun captureScreenshot(c: Context, deviceId: String) {
        val svc = OrbitAccessibilityService.instance
        if (svc != null && Build.VERSION.SDK_INT >= 30) {
            main.post {
                svc.screenshot { bmp ->
                    if (bmp == null) {
                        ProjectionHolder.request(c, ProjectionRequest(deviceId, snapshot = true))
                    } else io {
                        saveScreenshot(c, bmp)?.let { CoreX.sendFileWithOptions(deviceId, it.path, "screenshot", null) }
                    }
                }
            }
        } else {
            main.post { ProjectionHolder.request(c, ProjectionRequest(deviceId, snapshot = true)) }
        }
    }

    /** Writes [bmp] as PNG into the capture cache dir. */
    internal fun saveScreenshot(ctx: Context, bmp: Bitmap): File? = runCatching {
        val f = File(captureDir(ctx), "Phone-Screenshot-${System.currentTimeMillis()}.png")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        Log.i(TAG, "screenshot saved ${f.length()} bytes")
        f
    }.onFailure { Log.w(TAG, "save screenshot failed", it) }.getOrNull()

    fun start(ctx: Context) {
        val c = ctx.applicationContext
        RemoteNotify.ensure(c)
        main.post { PhoneState.start(c) }
        // Clean captures older than a day.
        io {
            val cutoff = System.currentTimeMillis() - 24 * 3600_000L
            listOf(captureDir(c), File(c.cacheDir, "fs-out")).forEach { d ->
                d.listFiles()?.forEach { if (it.lastModified() < cutoff) it.deleteRecursively() }
            }
        }
    }

    fun stop(ctx: Context) {
        val c = ctx.applicationContext
        main.post { PhoneState.stop(c) }
        ProjectionHolder.stop(c)
    }

    /** Push volume + connectivity to a freshly connected device. */
    fun onConnected(ctx: Context, deviceId: String) {
        val c = ctx.applicationContext
        OrbitRepository.send(deviceId, "system.volume.state", PhoneState.volumeJson(c), quiet = true)
        PhoneState.pushConnectivity(c, deviceId)
    }
}

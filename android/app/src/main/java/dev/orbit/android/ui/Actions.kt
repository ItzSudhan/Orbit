package dev.orbit.android.ui

import android.content.Context
import android.net.Uri
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.feature.FileStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject
import uniffi.orbit_core.DeviceInfo

/** Small UI-facing wrappers around repository calls. */
object Actions {
    fun ping(d: DeviceInfo) {
        if (OrbitRepository.call("Ping") { it.sendPing(d.id, "Hello from ${OrbitRepository.cfg.deviceName}") } != null) {
            OrbitRepository.touch(d.id); OrbitRepository.emit("Pinged ${d.name}")
        }
    }

    fun ring(d: DeviceInfo) {
        if (OrbitRepository.call("Ring") { it.findMyPhone(d.id) } != null) { OrbitRepository.touch(d.id); OrbitRepository.emit("Ringing ${d.name}") }
    }

    fun stopRing(d: DeviceInfo) = OrbitRepository.send(d.id, "findmyphone.stop")

    fun shareUrl(d: DeviceInfo, url: String) {
        val u = url.trim().let { if (!it.contains("://")) "https://$it" else it }
        if (OrbitRepository.call("Share link") { it.shareUrl(d.id, u) } != null) { OrbitRepository.touch(d.id); OrbitRepository.emit("Opened on ${d.name}") }
    }

    fun shareText(d: DeviceInfo, text: String) {
        if (OrbitRepository.call("Share text") { it.shareText(d.id, text) } != null) { OrbitRepository.touch(d.id); OrbitRepository.emit("Sent to ${d.name}") }
    }

    fun mediaAction(d: DeviceInfo, action: String, value: Double? = null) {
        val body = JSONObject().put("action", action).apply { value?.let { put("value", it) } }
        OrbitRepository.send(d.id, "media.action", body.toString(), quiet = true)
    }

    /** Copies content URIs to cache (the core takes paths) and sends them. */
    fun sendUris(ctx: Context, d: DeviceInfo, uris: List<Uri>) {
        if (uris.isEmpty()) return
        OrbitRepository.scope.launch(Dispatchers.IO) {
            val files = uris.mapNotNull { FileStore.copyToCache(ctx, it) }
            if (files.isEmpty()) { OrbitRepository.emit("Couldn't read the selected files", true); return@launch }
            if (OrbitRepository.call("Send files") { it.sendFiles(d.id, files.map { f -> f.path }) } != null) {
                OrbitRepository.touch(d.id)
                OrbitRepository.emit("Sending ${files.size} file${if (files.size > 1) "s" else ""} to ${d.name}")
            }
        }
    }

    fun looksLikeUrl(s: String?): Boolean {
        val t = s?.trim() ?: return false
        return !t.contains(' ') && android.util.Patterns.WEB_URL.matcher(t).matches()
    }
}

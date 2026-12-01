package dev.orbit.desktop.platform

import dev.orbit.desktop.model.J
import dev.orbit.desktop.model.Log
import dev.orbit.desktop.model.bool
import dev.orbit.desktop.model.str
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import java.io.BufferedWriter
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/**
 * A long-lived PowerShell process (`orbit-helper.ps1`) for the Windows APIs that are awkward from
 * the JVM: Core Audio master volume/mute and WinRT GlobalSystemMediaTransportControls (now playing).
 * It is started lazily on first use and stopped with [stop] when no phone is connected, so it costs
 * nothing while idle. Every call blocks (call it off the UI thread) and returns null on failure.
 */
object WinHelper {
    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private val pending = ConcurrentHashMap<Long, CompletableFuture<JsonObject>>()
    private val ids = AtomicLong(1)
    private var ready = CompletableFuture<Boolean>()
    @Volatile private var failures = 0

    val available get() = Os.isWindows && failures < 3

    @Synchronized
    private fun ensure(): Boolean {
        if (!available) return false
        if (process?.isAlive == true) return true
        return try {
            val script = File(Os.dataDir, "orbit-helper.ps1")
            val bytes = WinHelper::class.java.getResourceAsStream("/scripts/orbit-helper.ps1")!!.readBytes()
            if (!script.exists() || !script.readBytes().contentEquals(bytes)) { script.parentFile.mkdirs(); script.writeBytes(bytes) }
            val p = ProcessBuilder(
                "powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-WindowStyle", "Hidden", "-File", script.absolutePath,
            ).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            process = p
            writer = p.outputStream.bufferedWriter(Charsets.UTF_8)
            ready = CompletableFuture()
            val r = ready
            thread(isDaemon = true, name = "orbit-helper-reader") {
                try {
                    p.inputStream.bufferedReader(Charsets.UTF_8).forEachLine { line ->
                        val o = J.parse(line.trimStart('﻿'))
                        if (o.bool("ready") == true) { r.complete(true); return@forEachLine }
                        val id = (o["id"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull() ?: return@forEachLine
                        pending.remove(id)?.complete(o)
                    }
                } catch (_: Exception) {}
                r.complete(false)
                pending.values.forEach { it.complete(JsonObject(mapOf("ok" to J.el(false)))) }
                pending.clear()
            }
            if (r.get(15, TimeUnit.SECONDS) != true) throw IllegalStateException("helper did not start")
            Log.info("windows helper started (pid ${p.pid()})")
            true
        } catch (e: Exception) {
            failures++
            Log.warn("windows helper failed to start: ${e.message}")
            stop()
            false
        }
    }

    /** Send a request; returns `result` or null. */
    fun call(cmd: String, vararg args: Pair<String, Any?>, timeoutMs: Long = 5000): JsonElement? {
        if (!ensure()) return null
        val id = ids.getAndIncrement()
        val f = CompletableFuture<JsonObject>()
        pending[id] = f
        return try {
            val req = J.obj(mapOf("id" to id, "cmd" to cmd) + args.toMap())
            synchronized(this) {
                writer!!.write(req.toString())
                writer!!.newLine()
                writer!!.flush()
            }
            val res = f.get(timeoutMs, TimeUnit.MILLISECONDS)
            if (res.bool("ok") == true) res["result"] ?: JsonNull else {
                Log.debug("helper $cmd: ${res.str("error")}")
                null
            }
        } catch (e: Exception) {
            pending.remove(id)
            Log.debug("helper $cmd failed: ${e.message}")
            null
        }
    }

    @Synchronized
    fun stop() {
        runCatching { writer?.close() }
        process?.let { p -> runCatching { if (!p.waitFor(1, TimeUnit.SECONDS)) p.destroy() } }
        process = null
        writer = null
    }
}

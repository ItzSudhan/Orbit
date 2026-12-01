package dev.orbit.desktop.features

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.model.Log
import dev.orbit.desktop.model.Tint
import dev.orbit.desktop.model.bool
import dev.orbit.desktop.model.num
import dev.orbit.desktop.model.objs
import dev.orbit.desktop.model.str
import dev.orbit.desktop.platform.FilePicker
import dev.orbit.desktop.platform.Os
import dev.orbit.desktop.platform.WinShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import uniffi.orbit_core.TransferInfo
import java.io.File
import java.nio.file.Files
import java.util.Base64
import java.util.UUID

data class RemoteEntry(val name: String, val path: String, val dir: Boolean, val size: Long, val modified: Long?, val mime: String?) {
    val isImage get() = mime?.startsWith("image/") == true || mime?.startsWith("video/") == true
    val kind: String
        get() = when {
            dir -> "folder"
            mime?.startsWith("image/") == true -> "image"
            mime?.startsWith("video/") == true -> "video"
            mime?.startsWith("audio/") == true -> "audio"
            mime?.contains("pdf") == true -> "pdf"
            mime?.contains("zip") == true || mime?.contains("compressed") == true -> "archive"
            mime?.startsWith("text/") == true -> "text"
            else -> "file"
        }
}

/** Browse the phone's files (fs.* requests) and serve this PC's files to the phone. */
class FilesFeature(private val model: AppModel) {
    var path by mutableStateOf("")
    val entries = mutableStateListOf<RemoteEntry>()
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    private val history = ArrayDeque<String>()
    var canGoBack by mutableStateOf(false)
    val thumbnails = mutableStateMapOf<String, ImageBitmap>()
    val downloads = mutableStateMapOf<String, String>()
    val pendingDownloads = mutableStateListOf<String>()
    private val pending = mutableMapOf<String, String>()
    private val thumbRequested = mutableSetOf<String>()
    private var lastDevice: String? = null

    fun open(deviceId: String, newPath: String, push: Boolean = true) {
        if (lastDevice != deviceId) { thumbnails.clear(); thumbRequested.clear(); history.clear(); lastDevice = deviceId }
        if (push && newPath != path) history.addLast(path)
        canGoBack = history.isNotEmpty()
        path = newPath
        loading = true
        error = null
        val rid = UUID.randomUUID().toString()
        pending[rid] = newPath
        if (newPath.isEmpty()) model.send(deviceId, "fs.roots", "requestId" to rid)
        else model.send(deviceId, "fs.list", "requestId" to rid, "path" to newPath)
    }

    fun back(deviceId: String) {
        val prev = history.removeLastOrNull() ?: return
        canGoBack = history.isNotEmpty()
        open(deviceId, prev, push = false)
    }

    fun refresh(deviceId: String) = open(deviceId, path, push = false)

    fun handleListing(b: JsonObject) {
        val rid = b.str("requestId") ?: ""
        val p = pending.remove(rid) ?: (if (b.str("path") == path) path else null)
        if (p == null || p != path) return
        loading = false
        error = b.str("error")
        entries.clear()
        entries.addAll(
            b.objs("entries").map { e ->
                RemoteEntry(e.str("name") ?: "?", e.str("path") ?: "", e.bool("dir") ?: false, (e.num("size") ?: 0.0).toLong(), e.num("modified")?.toLong(), e.str("mime"))
            }.sortedWith(compareBy({ !it.dir }, { it.name.lowercase() })),
        )
    }

    fun wantThumbnail(deviceId: String, e: RemoteEntry) {
        if (!e.isImage || thumbnails.containsKey(e.path) || !thumbRequested.add(e.path)) return
        model.send(deviceId, "fs.thumbnail", "requestId" to UUID.randomUUID().toString(), "path" to e.path, "size" to 200)
    }

    fun handleThumbnail(b: JsonObject) {
        val p = b.str("path") ?: return
        val bytes = b.str("jpeg")?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() } ?: return
        runCatching { thumbnails[p] = org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap() }
    }

    fun download(deviceId: String, e: RemoteEntry) {
        if (e.dir) return
        pendingDownloads += e.path
        model.send(deviceId, "fs.get", "path" to e.path)
        model.toast("download", "Downloading ${e.name}…", "from ${model.deviceName(deviceId)}")
    }

    fun upload(deviceId: String, files: List<File>) {
        val node = model.node
        if (path.isEmpty() || (node == null && !model.demo)) {
            model.toast("folder", "Open a folder first", "Uploads go into the folder you're viewing", Tint.Warning)
            return
        }
        var n = 0
        for (f in files.filter { it.isFile }) {
            if (runCatching { node?.sendFileWithOptions(deviceId, f.absolutePath, null, path) }.isSuccess) n++
        }
        if (n > 0) model.toast("upload", "Uploading $n file(s)", "into ${path.substringAfterLast('/')}")
    }

    fun pickAndUpload(deviceId: String) {
        val files = FilePicker.pickFiles("Upload to phone")
        if (files.isNotEmpty()) upload(deviceId, files)
    }

    fun received(t: TransferInfo) {
        val local = t.path ?: return
        val remote = pendingDownloads.firstOrNull { it.substringAfterLast('/') == t.name || t.name.startsWith(it.substringAfterLast('/').substringBeforeLast('.')) }
        if (remote != null) {
            pendingDownloads.remove(remote)
            downloads[remote] = local
        }
    }

    fun uploadFinished(t: TransferInfo) {
        val d = lastDevice ?: return
        if (t.targetDir == path) refresh(d)
    }

    // MARK: Serving this PC's files

    val pcRoots: List<Pair<String, File>>
        get() {
            val home = File(System.getProperty("user.home"))
            fun known(n: String) = File(WinShell.knownFolder(n) ?: File(home, n).path)
            val list = mutableListOf("Home" to home, "Desktop" to known("Desktop"), "Documents" to known("Documents"), "Downloads" to known("Downloads"), "Pictures" to known("Pictures"))
            if (Os.isWindows) {
                File.listRoots().forEach { r -> list += "Drive ${r.path.trimEnd('\\', '/')}" to r }
            } else if (Os.isMac) {
                list += "Volumes" to File("/Volumes")
            }
            return list.filter { it.second.exists() }.distinctBy { it.second.absolutePath }
        }

    /** Resolve symlinks / `..` and require the path to be inside a shared root. */
    fun allowed(raw: String): File? {
        if (raw.isBlank()) return null
        val f = runCatching { File(raw).canonicalFile }.getOrNull() ?: return null
        val p = f.path
        for ((_, root) in pcRoots) {
            val r = runCatching { root.canonicalPath }.getOrNull() ?: continue
            val prefix = if (r.endsWith(File.separator)) r else r + File.separator
            if (p.equals(r, ignoreCase = Os.isWindows) || p.startsWith(prefix, ignoreCase = Os.isWindows)) return f
        }
        return null
    }

    private fun deny(deviceId: String, type: String, b: JsonObject, why: String) {
        Log.warn("$type denied: $why")
        when (type) {
            "fs.thumbnail" -> model.send(deviceId, "fs.thumbnail.result", "requestId" to (b.str("requestId") ?: ""), "path" to (b.str("path") ?: ""), "error" to why)
            "fs.get" -> model.toast("block", "Blocked a file request", why, Tint.Warning)
            else -> model.send(deviceId, "fs.listing", "requestId" to (b.str("requestId") ?: ""), "path" to (b.str("path") ?: ""), "entries" to emptyList<Any>(), "error" to why)
        }
    }

    fun serve(deviceId: String, type: String, b: JsonObject) {
        if (!model.settings.data.allowFileBrowsing) { deny(deviceId, type, b, "Browsing this PC is turned off in Orbit settings"); return }
        val rid = b.str("requestId") ?: ""
        when (type) {
            "fs.roots" -> {
                val entries = pcRoots.map { (name, f) -> mapOf("name" to name, "path" to f.absolutePath, "dir" to true, "size" to 0, "modified" to f.lastModified()) }
                model.send(deviceId, "fs.listing", "requestId" to rid, "path" to "", "entries" to entries)
            }
            "fs.list" -> {
                val f = allowed(b.str("path") ?: "") ?: run { deny(deviceId, type, b, "Path is outside the shared folders"); return }
                val reqPath = b.str("path") ?: f.path
                model.scope.launch {
                    val (entries, err) = withContext(Dispatchers.IO) { list(f) }
                    model.send(deviceId, "fs.listing", "requestId" to rid, "path" to reqPath, "entries" to entries, "error" to err)
                }
            }
            "fs.thumbnail" -> {
                val f = allowed(b.str("path") ?: "") ?: run { deny(deviceId, type, b, "Path is outside the shared folders"); return }
                val px = (b.num("size") ?: 160.0).toInt().coerceIn(32, 512)
                val reqPath = b.str("path") ?: f.path
                model.scope.launch {
                    val jpeg = withContext(Dispatchers.IO) { runCatching { MediaFeature.toJpeg(f.readBytes(), px) }.getOrNull() }
                    if (jpeg != null) model.send(deviceId, "fs.thumbnail.result", "requestId" to rid, "path" to reqPath, "jpeg" to Base64.getEncoder().encodeToString(jpeg))
                    else model.send(deviceId, "fs.thumbnail.result", "requestId" to rid, "path" to reqPath, "error" to "No thumbnail")
                }
            }
            "fs.get" -> {
                val f = allowed(b.str("path") ?: "") ?: run { deny(deviceId, type, b, "Path is outside the shared folders"); return }
                if (!f.isFile) { deny(deviceId, type, b, "Not a file"); return }
                model.run("Send ${f.name}", deviceId) { it.sendFileWithOptions(deviceId, f.absolutePath, "fs", null) }
                Log.info("fs.get → sending ${f.path}")
            }
        }
    }

    private fun list(dir: File): Pair<List<Map<String, Any?>>, String?> {
        val items = dir.listFiles() ?: return emptyList<Map<String, Any?>>() to "Can't read this folder"
        val out = items.asSequence()
            .filter { !it.isHidden && !it.name.startsWith(".") && !(Os.isWindows && it.name.equals("desktop.ini", true)) }
            .take(3000)
            .map { f ->
                val dir2 = f.isDirectory
                mapOf(
                    "name" to f.name, "path" to f.absolutePath, "dir" to dir2,
                    "size" to if (dir2) 0L else f.length(), "modified" to f.lastModified(),
                    "mime" to if (dir2) null else mimeOf(f),
                )
            }.toList()
        return out to null
    }

    fun mimeOf(f: File): String? = runCatching { Files.probeContentType(f.toPath()) }.getOrNull() ?: when (f.extension.lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"; "png" -> "image/png"; "gif" -> "image/gif"; "webp" -> "image/webp"; "heic" -> "image/heic"; "bmp" -> "image/bmp"
        "mp4" -> "video/mp4"; "mov" -> "video/quicktime"; "mkv" -> "video/x-matroska"
        "mp3" -> "audio/mpeg"; "wav" -> "audio/wav"; "flac" -> "audio/flac"; "m4a" -> "audio/mp4"
        "pdf" -> "application/pdf"; "zip" -> "application/zip"; "txt", "md", "log" -> "text/plain"
        else -> null
    }

    /** A phone upload (incoming transfer with targetDir) finished: move it into that folder if allowed. */
    fun placeUpload(t: TransferInfo): String? {
        val dir = t.targetDir ?: return null
        val src = t.path ?: return null
        if (!model.settings.data.allowFileBrowsing) return null
        val target = allowed(dir)?.takeIf { it.isDirectory } ?: return null
        val name = File(src).name
        var dest = File(target, name)
        var i = 1
        while (dest.exists()) {
            dest = File(target, if (name.contains('.')) "${name.substringBeforeLast('.')} ($i).${name.substringAfterLast('.')}" else "$name ($i)")
            i++
        }
        return runCatching { Files.move(File(src).toPath(), dest.toPath()); dest.path }
            .onFailure { Log.warn("couldn't move upload into $target: ${it.message}") }.getOrNull()
    }
}

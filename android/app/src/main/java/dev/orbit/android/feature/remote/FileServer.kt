package dev.orbit.android.feature.remote

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.util.Log
import android.util.Size
import android.webkit.MimeTypeMap
import dev.orbit.android.data.CoreX
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.data.TAG
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Serves this phone's files to the Mac (fs.roots / fs.list / fs.thumbnail / fs.get).
 * With All-files access: real paths under the roots only. Otherwise: MediaStore collections as
 * virtual paths ("media:images", "media:images/<id>").
 */
internal object FileServer {
    private const val MEDIA = "media:"

    private fun fullAccess(ctx: Context) = RemotePermissions.allFilesGranted(ctx)

    @Suppress("DEPRECATION")
    private fun realRoots(): List<Pair<String, File>> {
        val ext = Environment.getExternalStorageDirectory()
        return listOf(
            "Internal storage" to ext,
            "DCIM" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
            "Pictures" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
            "Download" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "Music" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
            "Documents" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
        )
    }

    private data class Collection(val key: String, val name: String, val uri: Uri)

    private fun collections(): List<Collection> = buildList {
        add(Collection("images", "Pictures & photos", MediaStore.Images.Media.EXTERNAL_CONTENT_URI))
        add(Collection("video", "Videos", MediaStore.Video.Media.EXTERNAL_CONTENT_URI))
        add(Collection("audio", "Music & audio", MediaStore.Audio.Media.EXTERNAL_CONTENT_URI))
        if (Build.VERSION.SDK_INT >= 29) add(Collection("downloads", "Download", MediaStore.Downloads.EXTERNAL_CONTENT_URI))
    }

    /** Resolves [path] to a canonical file inside one of the roots, or null. */
    private fun safeFile(path: String): File? {
        if (path.isBlank()) return null
        val f = runCatching { File(path).canonicalFile }.getOrNull() ?: return null
        val ok = realRoots().any { (_, root) ->
            val r = runCatching { root.canonicalPath }.getOrNull() ?: return@any false
            f.path == r || f.path.startsWith("$r/")
        }
        return if (ok) f else null
    }

    private fun mimeOf(name: String): String? =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()).takeIf { !it.isNullOrEmpty() }

    private fun reply(deviceId: String, requestId: String, path: String, entries: JSONArray, error: String? = null) {
        val b = JSONObject().put("requestId", requestId).put("path", path).put("entries", entries)
        if (error != null) b.put("error", error)
        OrbitRepository.send(deviceId, "fs.listing", b.toString(), quiet = true)
    }

    private fun entry(name: String, path: String, dir: Boolean, size: Long, modified: Long, mime: String?) = JSONObject().apply {
        put("name", name); put("path", path); put("dir", dir); put("size", size); put("modified", modified)
        if (mime != null) put("mime", mime)
    }

    fun roots(ctx: Context, deviceId: String, requestId: String) {
        val arr = JSONArray()
        if (fullAccess(ctx)) {
            realRoots().filter { it.second.exists() }.forEach { (name, f) -> arr.put(entry(name, f.canonicalPath, true, 0, f.lastModified(), null)) }
        } else {
            collections().forEach { arr.put(entry(it.name, MEDIA + it.key, true, 0, 0, null)) }
        }
        reply(deviceId, requestId, "", arr)
    }

    fun list(ctx: Context, deviceId: String, requestId: String, path: String) {
        if (path.isEmpty()) return roots(ctx, deviceId, requestId)
        if (path.startsWith(MEDIA)) return listMedia(ctx, deviceId, requestId, path)
        if (!fullAccess(ctx)) return reply(deviceId, requestId, path, JSONArray(), "All files access is not granted on the phone")
        val dir = safeFile(path) ?: return reply(deviceId, requestId, path, JSONArray(), "Path is outside the shared folders")
        if (!dir.isDirectory) return reply(deviceId, requestId, path, JSONArray(), "Not a folder")
        val children = dir.listFiles()?.toList().orEmpty()
            .sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
            .take(3000)
        val arr = JSONArray()
        children.forEach { f ->
            arr.put(entry(f.name, f.path, f.isDirectory, if (f.isDirectory) 0 else f.length(), f.lastModified(), if (f.isDirectory) null else mimeOf(f.name)))
        }
        reply(deviceId, requestId, dir.path, arr)
    }

    private fun mediaCollection(path: String): Collection? {
        val key = path.removePrefix(MEDIA).substringBefore('/')
        return collections().firstOrNull { it.key == key }
    }

    private fun mediaUri(path: String): Uri? {
        val c = mediaCollection(path) ?: return null
        val id = path.substringAfter('/', "").toLongOrNull() ?: return null
        return ContentUris.withAppendedId(c.uri, id)
    }

    private fun listMedia(ctx: Context, deviceId: String, requestId: String, path: String) {
        val c = mediaCollection(path) ?: return reply(deviceId, requestId, path, JSONArray(), "Unknown folder")
        val arr = JSONArray()
        var error: String? = null
        runCatching {
            ctx.contentResolver.query(
                c.uri,
                arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED, MediaStore.MediaColumns.MIME_TYPE),
                null, null, "${MediaStore.MediaColumns.DATE_MODIFIED} DESC",
            )?.use { cur ->
                while (cur.moveToNext() && arr.length() < 1500) {
                    val id = cur.getLong(0)
                    val name = cur.getString(1) ?: "item-$id"
                    arr.put(entry(name, "$MEDIA${c.key}/$id", false, cur.getLong(2), cur.getLong(3) * 1000, cur.getString(4) ?: mimeOf(name)))
                }
            }
        }.onFailure { error = "Media permission not granted on the phone"; Log.w(TAG, "fs media list failed: ${it.message}") }
        if (arr.length() == 0 && error == null && !RemotePermissions.mediaPermissions.any { RemotePermissions.granted(ctx, it) }) {
            error = "Media permission not granted on the phone"
        }
        reply(deviceId, requestId, path, arr, error)
    }

    fun thumbnail(ctx: Context, deviceId: String, requestId: String, path: String, size: Int) {
        val px = size.coerceIn(32, 512)
        val res = JSONObject().put("requestId", requestId).put("path", path)
        val bmp: Bitmap? = runCatching {
            if (path.startsWith(MEDIA)) {
                val uri = mediaUri(path) ?: return@runCatching null
                if (Build.VERSION.SDK_INT >= 29) ctx.contentResolver.loadThumbnail(uri, Size(px, px), null)
                else ctx.contentResolver.openInputStream(uri)?.use { decodeSampled(it.readBytes(), px) }
            } else {
                if (!fullAccess(ctx)) return@runCatching null
                val f = safeFile(path)?.takeIf { it.isFile } ?: return@runCatching null
                val mime = mimeOf(f.name).orEmpty()
                when {
                    Build.VERSION.SDK_INT >= 29 && mime.startsWith("video/") -> ThumbnailUtils.createVideoThumbnail(f, Size(px, px), null)
                    Build.VERSION.SDK_INT >= 29 && mime.startsWith("audio/") -> ThumbnailUtils.createAudioThumbnail(f, Size(px, px), null)
                    Build.VERSION.SDK_INT >= 29 && mime.startsWith("image/") -> ThumbnailUtils.createImageThumbnail(f, Size(px, px), null)
                    mime.startsWith("image/") -> decodeSampled(f.readBytes(), px)
                    else -> null
                }
            }
        }.onFailure { Log.d(TAG, "thumbnail failed for $path: ${it.message}") }.getOrNull()
        if (bmp == null) res.put("jpeg", "").put("error", "No thumbnail")
        else {
            val out = ByteArrayOutputStream()
            scale(bmp, px).compress(Bitmap.CompressFormat.JPEG, 75, out)
            res.put("jpeg", Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))
        }
        OrbitRepository.send(deviceId, "fs.thumbnail.result", res.toString(), quiet = true)
    }

    fun get(ctx: Context, deviceId: String, path: String) {
        val file: File? = if (path.startsWith(MEDIA)) {
            val uri = mediaUri(path)
            uri?.let { copyMedia(ctx, it) }
        } else if (fullAccess(ctx)) safeFile(path)?.takeIf { it.isFile && it.canRead() } else null
        if (file == null) {
            Log.w(TAG, "fs.get rejected: $path")
            return
        }
        Log.i(TAG, "fs.get -> ${file.name}")
        CoreX.sendFileWithOptions(deviceId, file.path, "fs", null)
    }

    private fun copyMedia(ctx: Context, uri: Uri): File? = runCatching {
        val name = ctx.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "file"
        val dir = File(ctx.cacheDir, "fs-out/${System.nanoTime()}").apply { mkdirs() }
        val dest = File(dir, name.replace('/', '_'))
        ctx.contentResolver.openInputStream(uri)!!.use { input -> dest.outputStream().use { input.copyTo(it, 256 * 1024) } }
        dest
    }.onFailure { Log.w(TAG, "copy media failed", it) }.getOrNull()

    private fun decodeSampled(bytes: ByteArray, px: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        var sample = 1
        while (o.outWidth / (sample * 2) >= px && o.outHeight / (sample * 2) >= px) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun scale(b: Bitmap, max: Int): Bitmap {
        val s = minOf(1f, max.toFloat() / maxOf(b.width, b.height))
        return if (s >= 1f) b else Bitmap.createScaledBitmap(b, (b.width * s).toInt().coerceAtLeast(1), (b.height * s).toInt().coerceAtLeast(1), true)
    }
}

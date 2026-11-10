package dev.orbit.android.feature

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.data.TAG
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import uniffi.orbit_core.TransferInfo
import java.io.File
import java.util.UUID

/** Moves received files to the public Downloads/Orbit and copies outgoing content:// URIs to cache. */
object FileStore {
    const val AUTHORITY = "dev.orbit.android.files"

    fun publish(ctx: Context, t: TransferInfo, openViewer: Boolean = false) {
        val path = t.path ?: return
        OrbitRepository.scope.launch(Dispatchers.IO) {
            val src = File(path)
            if (!src.exists()) return@launch
            val uri = runCatching {
                toTargetDir(ctx, src, t.targetDir)
                    ?: if (Build.VERSION.SDK_INT >= 29) toMediaStore(ctx, src, t.mime) else toPublicLegacy(ctx, src)
            }.onFailure { Log.w(TAG, "publish ${src.name} failed", it) }.getOrNull()
            val final = uri ?: FileProvider.getUriForFile(ctx, AUTHORITY, src)
            Log.i(TAG, "received file available at $final (purpose=${t.purpose})")
            OrbitRepository.setTransferUri(t.id, final.toString())
            if (openViewer && t.mime.startsWith("image")) {
                if (androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                    runCatching {
                        ctx.startActivity(Intent(ctx, dev.orbit.android.ui.ImageViewerActivity::class.java)
                            .setData(final).putExtra("title", if (t.purpose == "photo") "Photo" else "Mac screenshot")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    }
                }
            }
        }
    }

    /** Honors `targetDir` (fs.put upload into a folder) when it is a real, writable folder on this phone. */
    private fun toTargetDir(ctx: Context, src: File, targetDir: String?): Uri? {
        if (targetDir.isNullOrBlank() || targetDir.startsWith("media:")) return null
        val dir = File(targetDir)
        if (!dir.isDirectory || !dir.canWrite()) return null
        val root = Environment.getExternalStorageDirectory().canonicalPath
        if (!dir.canonicalPath.startsWith(root)) return null
        var dest = File(dir, src.name)
        var i = 1
        while (dest.exists()) { dest = File(dir, "${src.nameWithoutExtension} ($i)${if (src.extension.isNotEmpty()) "." + src.extension else ""}"); i++ }
        src.copyTo(dest); src.delete()
        MediaScannerConnection.scanFile(ctx, arrayOf(dest.path), null, null)
        return FileProvider.getUriForFile(ctx, AUTHORITY, dest)
    }

    private fun toMediaStore(ctx: Context, src: File, mime: String): Uri? {
        val cr = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, src.name)
            put(MediaStore.Downloads.MIME_TYPE, mime.ifEmpty { "application/octet-stream" })
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Orbit")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
        cr.openOutputStream(uri)?.use { out -> src.inputStream().use { it.copyTo(out, 256 * 1024) } }
        cr.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        src.delete()
        return uri
    }

    private fun toPublicLegacy(ctx: Context, src: File): Uri? {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) return null
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Orbit").apply { mkdirs() }
        var dest = File(dir, src.name)
        var i = 1
        while (dest.exists()) { dest = File(dir, "${src.nameWithoutExtension} ($i)${if (src.extension.isNotEmpty()) "." + src.extension else ""}"); i++ }
        src.copyTo(dest)
        src.delete()
        MediaScannerConnection.scanFile(ctx, arrayOf(dest.path), null, null)
        return FileProvider.getUriForFile(ctx, AUTHORITY, dest)
    }

    fun open(ctx: Context, transferId: String) {
        val t = OrbitRepository.transfers.value[transferId] ?: return
        val uri = t.publicUri?.let(Uri::parse)
            ?: t.info.path?.let { File(it) }?.takeIf { it.exists() }?.let { FileProvider.getUriForFile(ctx, AUTHORITY, it) }
            ?: run { Toast.makeText(ctx, "File not found", Toast.LENGTH_SHORT).show(); return }
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, t.info.mime.ifEmpty { "*/*" })
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(i)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(ctx, "No app can open ${t.info.name}", Toast.LENGTH_SHORT).show()
        }
    }

    fun displayName(ctx: Context, uri: Uri): String {
        if (uri.scheme == "file") return File(uri.path ?: "file").name
        return runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"
    }

    /** The core takes filesystem paths, so content:// URIs are copied into cache first. */
    fun copyToCache(ctx: Context, uri: Uri): File? = runCatching {
        if (uri.scheme == "file") return@runCatching File(uri.path!!)
        val name = displayName(ctx, uri).replace('/', '_')
        val dir = File(ctx.cacheDir, "outgoing/${UUID.randomUUID()}").apply { mkdirs() }
        val dest = File(dir, name)
        ctx.contentResolver.openInputStream(uri)!!.use { input -> dest.outputStream().use { input.copyTo(it, 256 * 1024) } }
        dest
    }.onFailure { Log.w(TAG, "copy $uri failed", it) }.getOrNull()

    /** Removes cached outgoing copies older than a day. */
    fun cleanCache(ctx: Context) {
        val cutoff = System.currentTimeMillis() - 24 * 3600_000L
        File(ctx.cacheDir, "outgoing").listFiles()?.forEach { if (it.lastModified() < cutoff) it.deleteRecursively() }
    }
}

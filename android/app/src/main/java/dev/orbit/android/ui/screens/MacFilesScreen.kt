package dev.orbit.android.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.CoreX
import dev.orbit.android.data.FsEntry
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.feature.FileStore
import dev.orbit.android.ui.Features
import dev.orbit.android.ui.components.EmptyState
import dev.orbit.android.ui.components.GradientButton
import dev.orbit.android.ui.components.OrbitScreen
import dev.orbit.android.ui.components.glass
import dev.orbit.android.ui.components.rememberArtwork
import dev.orbit.android.ui.formatBytes
import dev.orbit.android.ui.theme.OrbitColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

/** Browse the Mac's files (fs.roots / fs.list / fs.thumbnail), download (fs.get) and upload into the open folder. */
@Composable
fun MacFilesScreen(back: () -> Unit) {
    val ctx = LocalContext.current
    val primary by OrbitRepository.primaryDevice.collectAsStateWithLifecycle()
    val listings by OrbitRepository.fsListings.collectAsStateWithLifecycle()
    val thumbs by OrbitRepository.fsThumbs.collectAsStateWithLifecycle()
    val stack = remember { mutableStateListOf<Pair<String, String>>() } // (name, path)
    var requestId by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }
    val d = primary
    val path = stack.lastOrNull()?.second ?: ""

    LaunchedEffect(path, d?.id, reload) {
        val dev = d ?: return@LaunchedEffect
        val rid = UUID.randomUUID().toString()
        requestId = rid
        if (path.isEmpty()) OrbitRepository.send(dev.id, "fs.roots", JSONObject().put("requestId", rid).toString(), quiet = true)
        else OrbitRepository.send(dev.id, "fs.list", JSONObject().put("requestId", rid).put("path", path).toString(), quiet = true)
    }
    val listing = listings[requestId]
    LaunchedEffect(listing) {
        val dev = d ?: return@LaunchedEffect
        listing?.entries?.filter { !it.dir && (it.mime?.startsWith("image") == true || it.name.substringAfterLast('.').lowercase() in setOf("jpg", "jpeg", "png", "heic", "gif", "webp")) }
            ?.filter { it.path !in thumbs }?.take(48)?.forEach {
                OrbitRepository.send(dev.id, "fs.thumbnail", JSONObject().put("requestId", UUID.randomUUID().toString()).put("path", it.path).put("size", 256).toString(), quiet = true)
            }
    }
    val upload = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val dev = d ?: return@rememberLauncherForActivityResult
        OrbitRepository.scope.launch(Dispatchers.IO) {
            uris.mapNotNull { FileStore.copyToCache(ctx, it) }.forEach { f -> CoreX.sendFileWithOptions(dev.id, f.path, "fs", path) }
            OrbitRepository.emit("Uploading ${uris.size} file(s) to ${stack.lastOrNull()?.first ?: "Mac"}")
        }
    }
    if (stack.isNotEmpty()) BackHandler { stack.removeAt(stack.lastIndex) }

    OrbitScreen("Mac files", back, feature = Features.MacFiles, subtitle = d?.name ?: "No Mac paired", actions = {
        IconButton({ reload++ }) { Icon(Icons.Rounded.Refresh, "Refresh", tint = OrbitColors.Ink) }
    }) {
        // breadcrumbs
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            Crumb("Mac", stack.isEmpty()) { stack.clear() }
            stack.forEachIndexed { i, (name, _) ->
                Icon(Icons.Rounded.ChevronRight, null, tint = OrbitColors.Sub, modifier = Modifier.size(18.dp))
                Crumb(name, i == stack.lastIndex) { while (stack.size > i + 1) stack.removeAt(stack.lastIndex) }
            }
        }
        if (path.isNotEmpty()) GradientButton("Upload here", Modifier.fillMaxWidth(), Icons.Rounded.Upload, enabled = d?.connected == true) { upload.launch(arrayOf("*/*")) }
        when {
            d == null || !d.connected -> EmptyState(Icons.Rounded.FolderOff, "Mac offline", "Connect to your Mac to browse its files.")
            listing == null -> Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = OrbitColors.Accent) }
            listing.error != null -> EmptyState(Icons.Rounded.FolderOff, "Can't open this folder", listing.error)
            listing.entries.isEmpty() -> EmptyState(Icons.Rounded.Folder, "Empty folder", "Nothing in here yet.")
            else -> {
                val sorted = listing.entries.sortedWith(compareByDescending<FsEntry> { it.dir }.thenBy { it.name.lowercase() })
                sorted.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { e ->
                            FileTile(e, thumbs[e.path], Modifier.weight(1f)) {
                                if (e.dir) stack.add(e.name to e.path)
                                else { OrbitRepository.send(d.id, "fs.get", JSONObject().put("path", e.path).toString()); OrbitRepository.emit("Downloading ${e.name} to Downloads/Orbit") }
                            }
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Crumb(text: String, current: Boolean, onClick: () -> Unit) {
    Text(
        text, style = MaterialTheme.typography.labelLarge, color = if (current) OrbitColors.AccentDeep else OrbitColors.Sub, maxLines = 1,
        modifier = Modifier.clip(CircleShape).background(if (current) OrbitColors.AccentSoft else androidx.compose.ui.graphics.Color.Transparent).clickable { onClick() }.padding(horizontal = 12.dp, vertical = 7.dp),
    )
}

@Composable
private fun FileTile(e: FsEntry, thumb: String?, modifier: Modifier, onClick: () -> Unit) {
    val art = rememberArtwork(thumb)
    val ext = e.name.substringAfterLast('.', "").lowercase()
    val (icon, color) = when {
        e.dir -> Icons.Rounded.Folder to OrbitColors.Accent
        e.mime?.startsWith("image") == true || ext in setOf("jpg", "jpeg", "png", "heic", "gif", "webp") -> Icons.Rounded.Image to OrbitColors.Pink
        e.mime?.startsWith("video") == true || ext in setOf("mp4", "mov", "mkv") -> Icons.Rounded.Movie to OrbitColors.Purple
        e.mime?.startsWith("audio") == true || ext in setOf("mp3", "m4a", "wav", "flac") -> Icons.Rounded.MusicNote to OrbitColors.Teal
        else -> Icons.AutoMirrored.Rounded.InsertDriveFile to OrbitColors.Blue
    }
    Column(modifier.glass(RoundedCornerShape(20.dp), elevation = 6.dp).clickable { onClick() }.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp)).background(color.copy(alpha = 0.10f)), contentAlignment = Alignment.Center) {
            if (art != null) Image(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Icon(icon, null, tint = color, modifier = Modifier.size(34.dp))
            if (!e.dir && art == null) Icon(Icons.Rounded.Download, null, tint = color.copy(alpha = 0.6f), modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).size(14.dp))
        }
        Text(e.name, style = MaterialTheme.typography.labelMedium, color = OrbitColors.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        if (!e.dir) Text(formatBytes(e.size), style = MaterialTheme.typography.labelSmall, color = OrbitColors.Sub)
    }
}

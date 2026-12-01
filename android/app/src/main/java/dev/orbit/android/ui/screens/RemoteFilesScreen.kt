package dev.orbit.android.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.CoreX
import dev.orbit.android.data.FsEntry
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.feature.FileStore
import dev.orbit.android.ui.components.CircleButton
import dev.orbit.android.ui.components.EmptyState
import dev.orbit.android.ui.components.IconCircle
import dev.orbit.android.ui.components.ListRow
import dev.orbit.android.ui.components.OrbitLazyScreen
import dev.orbit.android.ui.components.Pill
import dev.orbit.android.ui.components.PrimaryButton
import dev.orbit.android.ui.components.peerNoun
import dev.orbit.android.ui.components.rememberArtwork
import dev.orbit.android.ui.formatBytes
import dev.orbit.android.ui.relativeTime
import dev.orbit.android.ui.theme.Orbit
import dev.orbit.android.ui.theme.OrbitShapes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

private val imageExt = setOf("jpg", "jpeg", "png", "heic", "gif", "webp")

/** Browse the computer's files (fs.roots / fs.list / fs.thumbnail), download (fs.get) and upload into the open folder. */
@Composable
fun RemoteFilesScreen(back: () -> Unit) {
    val ctx = LocalContext.current
    val primary by OrbitRepository.primaryDevice.collectAsStateWithLifecycle()
    val listings by OrbitRepository.fsListings.collectAsStateWithLifecycle()
    val thumbs by OrbitRepository.fsThumbs.collectAsStateWithLifecycle()
    val stack = remember { mutableStateListOf<Pair<String, String>>() } // (name, path)
    var requestId by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }
    val d = primary
    val path = stack.lastOrNull()?.second ?: ""
    val c = Orbit.colors
    val noun = peerNoun(d)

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
        listing?.entries?.filter { !it.dir && (it.mime?.startsWith("image") == true || it.name.substringAfterLast('.').lowercase() in imageExt) }
            ?.filter { it.path !in thumbs }?.take(48)?.forEach {
                OrbitRepository.send(dev.id, "fs.thumbnail", JSONObject().put("requestId", UUID.randomUUID().toString()).put("path", it.path).put("size", 128).toString(), quiet = true)
            }
    }
    val upload = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val dev = d ?: return@rememberLauncherForActivityResult
        OrbitRepository.scope.launch(Dispatchers.IO) {
            uris.mapNotNull { FileStore.copyToCache(ctx, it) }.forEach { f -> CoreX.sendFileWithOptions(dev.id, f.path, "fs", path) }
            OrbitRepository.emit("Uploading ${uris.size} file(s) to ${stack.lastOrNull()?.first ?: noun}")
        }
    }
    if (stack.isNotEmpty()) BackHandler { stack.removeAt(stack.lastIndex) }
    val sorted = remember(listing) { listing?.entries?.sortedWith(compareByDescending<FsEntry> { it.dir }.thenBy { it.name.lowercase() }).orEmpty() }

    OrbitLazyScreen(
        "Files on ${d?.name ?: "your computer"}", back, subtitle = stack.lastOrNull()?.first ?: "Browse & download",
        action = { CircleButton(Icons.Outlined.Refresh, "Refresh", { reload++ }, size = 50.dp) },
        gap = 0.dp,
    ) {
        item(key = "crumbs") {
            LazyRow(Modifier.bleed(20.dp), contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                item(key = "root") { Pill(noun.replaceFirstChar { it.uppercase() }, selected = stack.isEmpty(), onClick = { stack.clear() }) }
                itemsIndexed(stack, key = { i, it -> "$i/${it.second}" }) { i, (name, _) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.ChevronRight, null, tint = c.inkMuted, modifier = Modifier.size(18.dp))
                        Pill(name, selected = i == stack.lastIndex, onClick = { while (stack.size > i + 1) stack.removeAt(stack.lastIndex) })
                    }
                }
            }
        }
        if (path.isNotEmpty()) item(key = "upload") {
            PrimaryButton("Upload here", { upload.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth().padding(top = 12.dp), Icons.Outlined.Upload, enabled = d?.connected == true)
        }
        when {
            d == null || !d.connected -> item(key = "offline") { EmptyState(modifier = Modifier.padding(top = 12.dp), icon = Icons.Outlined.FolderOff, text = "Connect to your $noun to browse its files.", title = "${noun.replaceFirstChar { it.uppercase() }} offline") }
            listing == null -> item(key = "loading") { Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = c.primary) } }
            listing.error != null -> item(key = "error") { EmptyState(Icons.Outlined.FolderOff, "Can't open this folder", listing.error, Modifier.padding(top = 12.dp)) }
            sorted.isEmpty() -> item(key = "empty") { EmptyState(Icons.Outlined.Folder, "Empty folder", "Nothing in here yet.", Modifier.padding(top = 12.dp)) }
            else -> {
                // One rounded container, rows rendered lazily: first/last rows carry the rounded corners.
                itemsIndexed(sorted, key = { _, e -> e.path }) { i, e ->
                    val shape = RoundedCornerShape(
                        topStart = if (i == 0) OrbitShapes.lg else 0.dp, topEnd = if (i == 0) OrbitShapes.lg else 0.dp,
                        bottomStart = if (i == sorted.lastIndex) OrbitShapes.lg else 0.dp, bottomEnd = if (i == sorted.lastIndex) OrbitShapes.lg else 0.dp,
                    )
                    Column(Modifier.fillMaxWidth().padding(top = if (i == 0) 12.dp else 0.dp).clip(shape).background(c.surface).padding(vertical = if (i == 0 || i == sorted.lastIndex) 3.dp else 0.dp)) {
                        FileRow(e, thumbs[e.path], divider = i > 0) {
                            if (e.dir) stack.add(e.name to e.path)
                            else { OrbitRepository.send(d.id, "fs.get", JSONObject().put("path", e.path).toString()); OrbitRepository.emit("Downloading ${e.name} to Downloads/Orbit") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FileRow(e: FsEntry, thumb: String?, divider: Boolean, onClick: () -> Unit) {
    val c = Orbit.colors
    val ext = e.name.substringAfterLast('.', "").lowercase()
    val icon = when {
        e.dir -> Icons.Outlined.Folder
        e.mime?.startsWith("image") == true || ext in imageExt -> Icons.Outlined.Image
        e.mime?.startsWith("video") == true || ext in setOf("mp4", "mov", "mkv") -> Icons.Outlined.Movie
        e.mime?.startsWith("audio") == true || ext in setOf("mp3", "m4a", "wav", "flac") -> Icons.Outlined.MusicNote
        else -> Icons.AutoMirrored.Outlined.InsertDriveFile
    }
    ListRow(
        e.name,
        subtitle = if (e.dir) "Folder" else listOfNotNull(formatBytes(e.size), e.modified.takeIf { it > 0 }?.let { relativeTime(it) }).joinToString(" · "),
        divider = divider, onClick = onClick,
        leading = {
            val art = rememberArtwork(thumb)
            if (art != null) Image(art, null, Modifier.size(42.dp).clip(CircleShape), contentScale = ContentScale.Crop)
            else IconCircle(icon, filled = e.dir)
        },
        trailing = { Icon(if (e.dir) Icons.Outlined.ChevronRight else Icons.Outlined.Download, null, tint = c.inkMuted, modifier = Modifier.size(20.dp)) },
    )
}

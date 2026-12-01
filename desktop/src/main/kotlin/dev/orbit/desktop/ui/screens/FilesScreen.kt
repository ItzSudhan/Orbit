package dev.orbit.desktop.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import dev.orbit.desktop.features.RemoteEntry
import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.model.Fmt
import dev.orbit.desktop.platform.FilePicker
import dev.orbit.desktop.platform.Os
import dev.orbit.desktop.ui.NeedsDevice
import dev.orbit.desktop.ui.components.CircleButton
import dev.orbit.desktop.ui.components.Divider
import dev.orbit.desktop.ui.components.EmptyState
import dev.orbit.desktop.ui.components.FloatingSwitch
import dev.orbit.desktop.ui.components.IconCircle
import dev.orbit.desktop.ui.components.Label
import dev.orbit.desktop.ui.components.ListCard
import dev.orbit.desktop.ui.components.ListRow
import dev.orbit.desktop.ui.components.OIcon
import dev.orbit.desktop.ui.components.OrbitCard
import dev.orbit.desktop.ui.components.Pill
import dev.orbit.desktop.ui.components.PillButton
import dev.orbit.desktop.ui.components.SectionTitle
import dev.orbit.desktop.ui.components.Toggle
import dev.orbit.desktop.ui.components.Tone
import dev.orbit.desktop.ui.components.TopBar
import dev.orbit.desktop.ui.components.pressable
import dev.orbit.desktop.ui.theme.Orbit
import dev.orbit.desktop.ui.theme.Radii
import dev.orbit.desktop.ui.theme.Space

@Composable
fun FilesScreen(model: AppModel) {
    val d = model.primaryDevice
    if (d == null || (!d.connected && model.files.entries.isEmpty())) { NeedsDevice(model, "file browsing"); return }
    val f = model.files
    LaunchedEffect(d.id) { if (f.path.isEmpty() && f.entries.isEmpty() && !f.loading) f.open(d.id, "") }
    var grid by remember { mutableStateOf(true) }
    ScreenFrame(scroll = false) {
        TopBar(
            "Files",
            subtitle = if (f.path.isEmpty()) "${d.name} · storage" else "${d.name} · ${f.path}",
            onBack = if (f.canGoBack) ({ f.back(d.id) }) else null,
        ) {
            FloatingSwitch("grid", "list", !grid, { grid = !it })
            CircleButton("refresh", { f.refresh(d.id) }, enabled = d.connected)
            PillButton("Upload here", { f.pickAndUpload(d.id) }, icon = "upload", enabled = d.connected && f.path.isNotEmpty())
        }
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
            Box(Modifier.weight(1f).fillMaxHeight()) {
                when {
                    f.error != null -> OrbitCard(Modifier.fillMaxSize()) { EmptyState("warning", "Couldn't open this folder", f.error ?: "") }
                    f.entries.isEmpty() -> OrbitCard(Modifier.fillMaxSize()) {
                        EmptyState("folder", if (f.loading) "Loading…" else "Empty folder", if (f.loading) "Asking ${d.name}" else "Drop files on Orbit to upload them here.")
                    }
                    grid -> LazyVerticalGrid(GridCells.Adaptive(176.dp), horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                        items(f.entries, key = { it.path }) { e -> EntryTile(model, d.id, e) }
                    }
                    else -> ListCard(Modifier.fillMaxSize()) {
                        LazyColumn {
                            items(f.entries, key = { it.path }) { e -> EntryRow(model, d.id, e) }
                        }
                    }
                }
            }
            PcSharing(model, Modifier.width(340.dp).fillMaxHeight())
        }
    }
}

private fun RemoteEntry.caption() = if (dir) "Folder" else listOfNotNull(Fmt.bytes(size), modified?.let { Fmt.ago(it) }).joinToString(" · ")

private fun open(model: AppModel, deviceId: String, e: RemoteEntry) {
    val f = model.files
    when {
        e.dir -> f.open(deviceId, e.path)
        f.downloads[e.path] != null -> Os.openFile(f.downloads[e.path]!!)
        else -> f.download(deviceId, e)
    }
}

@Composable
private fun EntryTile(model: AppModel, deviceId: String, e: RemoteEntry) {
    val f = model.files
    LaunchedEffect(e.path) { f.wantThumbnail(deviceId, e) }
    val thumb = f.thumbnails[e.path]
    val c = Orbit.colors
    OrbitCard(Modifier.fillMaxWidth(), padding = PaddingValues(10.dp), onClick = { open(model, deviceId, e) }) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.25f).clip(RoundedCornerShape(Radii.md)).background(if (e.dir) c.primarySoft.copy(alpha = 0.35f) else c.surfaceSunken), contentAlignment = Alignment.Center) {
            if (thumb != null) Image(thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else OIcon(e.kind, if (e.dir) c.primary else c.inkMuted, 38.dp)
            val state = when { f.downloads[e.path] != null -> "Saved"; e.path in f.pendingDownloads -> "…"; else -> null }
            if (state != null) Pill(state, Modifier.align(Alignment.TopEnd).padding(8.dp), tone = Tone.Accent, height = 26.dp)
        }
        Spacer(Modifier.height(10.dp))
        Label(e.name, Orbit.type.label, maxLines = 1, modifier = Modifier.padding(horizontal = 4.dp))
        Label(e.caption(), Orbit.type.caption, c.inkMuted, maxLines = 1, modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp))
    }
}

@Composable
private fun EntryRow(model: AppModel, deviceId: String, e: RemoteEntry) {
    val f = model.files
    ListRow(
        e.name, subtitle = e.caption(), onClick = { open(model, deviceId, e) },
        leading = { IconCircle(e.kind, tone = if (e.dir) Tone.Primary else Tone.Sunken) },
        trailing = {
            when {
                e.dir -> OIcon("chevron", Orbit.colors.inkMuted)
                f.downloads[e.path] != null -> {
                    CircleButton("open", { Os.openFile(f.downloads[e.path]!!) }, size = 36.dp, tone = Tone.Sunken)
                    CircleButton("folder", { Os.reveal(f.downloads[e.path]!!) }, size = 36.dp, tone = Tone.Sunken)
                }
                else -> CircleButton("download", { f.download(deviceId, e) }, size = 36.dp, tone = Tone.Sunken, enabled = e.path !in f.pendingDownloads)
            }
        },
    )
}

@Composable
private fun PcSharing(model: AppModel, modifier: Modifier) {
    val s = model.settings.data
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
        OrbitCard(Modifier.fillMaxWidth(), tone = Tone.Primary, radius = Radii.xl) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pill(if (s.allowFileBrowsing) "Shared" else "Private", tone = Tone.Accent, height = 30.dp, icon = "computer")
                Spacer(Modifier.weight(1f))
                Toggle(s.allowFileBrowsing, { v -> model.settings.update { it.copy(allowFileBrowsing = v) } }, onPrimary = true)
            }
            Spacer(Modifier.height(14.dp))
            Label("This PC's files", Orbit.type.title2, Orbit.colors.primaryInk)
            Label("Your phone can browse and download these folders from Orbit's Files tab.", Orbit.type.caption, Orbit.colors.primaryInk.copy(alpha = 0.8f))
        }
        ListCard(Modifier.fillMaxWidth()) {
            model.files.pcRoots.forEachIndexed { i, (name, file) ->
                if (i > 0) Divider(58.dp)
                ListRow(name, subtitle = file.path, leading = { IconCircle(if (name.startsWith("Drive")) "storage" else "folder", size = 36.dp) }, onClick = { Os.openFile(file.path) })
            }
        }
        OrbitCard(Modifier.fillMaxWidth(), padding = PaddingValues(18.dp)) {
            SectionTitle("Downloads")
            Label(s.downloadDir, Orbit.type.caption, Orbit.colors.inkMuted, maxLines = 2)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("Open", { java.io.File(s.downloadDir).mkdirs(); Os.openFile(s.downloadDir) }, icon = "folder", tone = Tone.Sunken, height = 40.dp)
                PillButton("Change", {
                    FilePicker.pickFolder("Save received files to", s.downloadDir)?.let { dir -> model.settings.update { it.copy(downloadDir = dir.path) }; if (!model.demo) model.restartNode() }
                }, icon = "edit", tone = Tone.Sunken, height = 40.dp)
            }
        }
    }
}


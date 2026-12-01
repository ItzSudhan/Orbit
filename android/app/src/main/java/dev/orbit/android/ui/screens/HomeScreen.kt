package dev.orbit.android.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.BatteryStd
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.WavingHand
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.LinkKind
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.feature.NotificationMirrorService
import dev.orbit.android.ui.Actions
import dev.orbit.android.ui.Feature
import dev.orbit.android.ui.Features
import dev.orbit.android.ui.components.Artwork
import dev.orbit.android.ui.components.BandPill
import dev.orbit.android.ui.components.BottomSpacer
import dev.orbit.android.ui.components.CircleButton
import dev.orbit.android.ui.components.GreetingHeader
import dev.orbit.android.ui.components.HeroCard
import dev.orbit.android.ui.components.IconCircle
import dev.orbit.android.ui.components.IconTile
import dev.orbit.android.ui.components.ListContainer
import dev.orbit.android.ui.components.ListRow
import dev.orbit.android.ui.components.LocalMutedColor
import dev.orbit.android.ui.components.MiniBars
import dev.orbit.android.ui.components.OrbitCard
import dev.orbit.android.ui.components.ProgressRing
import dev.orbit.android.ui.components.SearchField
import dev.orbit.android.ui.components.SectionHeader
import dev.orbit.android.ui.components.StatTile
import dev.orbit.android.ui.components.StatusChip
import dev.orbit.android.ui.components.Tone
import dev.orbit.android.ui.components.deviceIcon
import dev.orbit.android.ui.components.peerNoun
import dev.orbit.android.ui.components.platformLabel
import dev.orbit.android.ui.formatBytes
import dev.orbit.android.ui.relativeTime
import dev.orbit.android.ui.theme.Orbit
import dev.orbit.android.ui.theme.OrbitShapes
import dev.orbit.android.ui.theme.OrbitType
import dev.orbit.android.ui.theme.label
import uniffi.orbit_core.DeviceInfo
import uniffi.orbit_core.TransferState

private val Full = StaggeredGridItemSpan.FullLine

fun linkIcon(kind: LinkKind?) = when (kind) {
    LinkKind.WIFI -> Icons.Outlined.Wifi
    LinkKind.BLUETOOTH -> Icons.Outlined.Bluetooth
    LinkKind.RELAY -> Icons.Outlined.Cloud
    LinkKind.TAILSCALE -> Icons.Outlined.Hub
    null -> Icons.Outlined.Radar
}

@Composable
fun HomeScreen(go: (String) -> Unit) {
    val devices by OrbitRepository.sortedDevices.collectAsStateWithLifecycle()
    val primary by OrbitRepository.primaryDevice.collectAsStateWithLifecycle()
    val settings by OrbitRepository.settingsState.collectAsStateWithLifecycle()
    val mirrored by NotificationMirrorService.mirrored.collectAsStateWithLifecycle()
    val transfers by OrbitRepository.transfers.collectAsStateWithLifecycle()
    val commands by OrbitRepository.commands.collectAsStateWithLifecycle()
    val running by OrbitRepository.running.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var shareDialog by remember { mutableStateOf(false) }
    val p = primary
    val others = remember(devices, p?.id) { devices.filter { it.paired && it.id != p?.id } }
    val activeTransfers = transfers.values.count { it.info.state == TransferState.IN_PROGRESS || it.info.state == TransferState.PENDING }
    val onShare = { if (p != null) shareDialog = true else OrbitRepository.emit("No paired computer", true) }
    val run: (Feature) -> Unit = { f -> runFeature(f.route, go, onShare) }
    val showUpdate = rememberShowUpdateCard()

    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Adaptive(164.dp),
        state = rememberLazyStaggeredGridState(),
        modifier = Modifier.statusBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalItemSpacing = 12.dp,
    ) {
        item(key = "greeting", span = Full) {
            GreetingHeader(
                settings.deviceName, Icons.Rounded.PhoneAndroid, unread = mirrored > 0,
                onBell = { go("notifications") }, onAvatar = { go("settings") },
                caption = if (running) "Welcome back 👋" else "Warming up…",
            )
        }
        item(key = "search", span = Full) {
            SearchField(query, { query = it }, "Search actions, files, devices…", Modifier.padding(top = 6.dp))
        }
        if (query.isNotBlank()) {
            val q = query.trim()
            val hits = Features.all.distinctBy { it.key }.filter { it.title.contains(q, true) || it.subtitle.contains(q, true) }
            val devHits = devices.filter { it.name.contains(q, true) }
            item(key = "results", span = Full) {
                if (hits.isEmpty() && devHits.isEmpty()) {
                    Text("Nothing matches \"$q\"", style = OrbitType.body, color = Orbit.colors.inkMuted, modifier = Modifier.padding(8.dp))
                } else ListContainer {
                    devHits.forEachIndexed { i, d ->
                        ListRow(d.name, subtitle = if (d.paired) (if (d.connected) "Connected" else "Offline") else "Nearby · tap to pair", divider = i > 0,
                            leading = { IconCircle(deviceIcon(d), filled = d.connected) },
                            onClick = { if (d.paired) go("device/${d.id}") else go("pair") })
                    }
                    hits.forEachIndexed { i, f ->
                        ListRow(f.title, subtitle = f.subtitle, divider = i > 0 || devHits.isNotEmpty(), leading = { IconCircle(f.icon) }, onClick = { run(f) },
                            trailing = { Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, tint = Orbit.colors.inkMuted, modifier = Modifier.size(18.dp)) })
                    }
                }
            }
        } else {
            if (showUpdate) item(key = "update", span = Full) { UpdateHomeCard() }
            item(key = "features", span = Full) {
                LazyRow(
                    Modifier.bleed(20.dp).padding(top = 4.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(Features.quick, key = { it.key }) { f ->
                        val badge = when (f) {
                            Features.Files -> activeTransfers
                            Features.Commands -> p?.let { commands[it.id]?.size } ?: 0
                            Features.Notifications -> mirrored
                            else -> 0
                        }
                        IconTile(f.icon, f.title, { run(f) }, badge = badge.takeIf { it > 0 && f != Features.Commands })
                    }
                }
            }
            item(key = "hero", span = Full) {
                if (p != null) DeviceHero(p, go) else EmptyHero(go)
            }
            if (p != null) bento(p, go, activeTransfers)
            if (others.isNotEmpty()) {
                item(key = "others-h", span = Full) { SectionHeader("Other devices") }
                others.forEach { d -> item(key = "dev-${d.id}") { OtherDeviceCard(d, go) } }
            }
        }
        item(key = "bottom", span = Full) { Column { BottomSpacer(true) } }
    }
    if (shareDialog) p?.let { ShareLinkDialog(it) { shareDialog = false } }
}

@Composable
private fun DeviceHero(d: DeviceInfo, go: (String) -> Unit) {
    val ctx = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> Actions.sendUris(ctx, d, uris) }
    val kind = OrbitRepository.linkKind(d)
    val stat = buildList {
        d.battery?.let { add("${it.level}%" + if (it.charging) " · charging" else "") }
        add(platformLabel(d.platform))
    }.joinToString(" · ")
    HeroCard(
        title = d.name,
        chip = if (d.connected) kind?.label() ?: "Linked" else "Offline",
        chipIcon = if (d.connected) linkIcon(kind) else null,
        eyebrow = if (d.connected) "Connected via ${kind?.label() ?: "link"}" else "Last seen ${relativeTime(d.lastSeenMs?.toLong())}",
        stat = stat,
        glyph = deviceIcon(d),
        onOpen = { go("device/${d.id}") },
        bandLabel = "Quick actions",
        band = {
            BandPill("Ping", Icons.Outlined.WavingHand, { Actions.ping(d) }, Modifier.weight(1f))
            BandPill("Find", Icons.Outlined.Radar, { go("find") }, Modifier.weight(1f))
            BandPill("Send", Icons.Outlined.FileUpload, { picker.launch(arrayOf("*/*")) }, Modifier.weight(1f))
            BandPill("Clip", Icons.Outlined.ContentPaste, { go("clipboard") }, Modifier.weight(1f))
            BandPill("Lock", Icons.Outlined.Lock, { runFeature("lock", go) {} }, Modifier.weight(1f))
        },
    )
}

@Composable
private fun EmptyHero(go: (String) -> Unit) {
    HeroCard(
        title = "Bring your computer into orbit",
        chip = "Not paired",
        eyebrow = "Mac or Windows PC",
        stat = "Open Orbit on it, then scan its QR code",
        glyph = Icons.Rounded.Computer,
        onOpen = { go("pair") },
        band = {
            BandPill("Scan QR", Icons.Outlined.QrCodeScanner, { go("scan") }, Modifier.weight(1f))
            BandPill("Discover", Icons.Outlined.Explore, { go("pair") }, Modifier.weight(1f))
        },
    )
}

private fun androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope.bento(d: DeviceInfo, go: (String) -> Unit, activeTransfers: Int) {
    item(key = "battery") { BatteryTile(d) }
    item(key = "nowplaying") { NowPlayingTile(d, go) }
    item(key = "transfers") { TransfersTile(go) }
    item(key = "notifications") { NotificationsTile(go) }
    item(key = "screen") {
        StatTile(Icons.Outlined.Cast, "Screen", caption = "Watch & control your ${peerNoun(d)}", onClick = { go("screen") },
            trailing = { StatusChip("Live", dotColor = Orbit.colors.danger) })
    }
    item(key = "clipboard") { ClipboardTile(go) }
    item(key = "network") { NetworkTile(d) }
    item(key = "system") { SystemTile(d) }
}

@Composable
private fun BatteryTile(d: DeviceInfo) {
    val history by OrbitRepository.batteryHistory.collectAsStateWithLifecycle()
    val c = Orbit.colors
    val levels = history[d.id].orEmpty()
    val n = 18
    val bars = remember(levels) { List((n - levels.size).coerceAtLeast(0)) { -1f } + levels.takeLast(n).map { it / 100f } }
    val b = d.battery
    StatTile(
        if (b?.charging == true) Icons.Outlined.BatteryChargingFull else Icons.Outlined.BatteryStd, "Battery",
        value = b?.let { "${it.level}%" } ?: "—",
        caption = when { b == null -> "Not reported"; b.charging -> "Charging"; else -> "On battery" },
    ) {
        MiniBars(bars.map { if (it < 0) 0.18f else it }, color = { i, _ ->
            val v = bars[i]
            when { v < 0 -> c.chartGrey; v < 0.2f -> c.chartRed; i % 4 == 3 -> c.chartGrey; else -> c.primary }
        })
    }
}

@Composable
private fun NowPlayingTile(d: DeviceInfo, go: (String) -> Unit) {
    val media by OrbitRepository.macMedia.collectAsStateWithLifecycle()
    val m = media[d.id]
    val c = Orbit.colors
    OrbitCard(tone = Tone.Primary, padding = PaddingValues(16.dp), onClick = { go("media") }) {
        Row(verticalAlignment = Alignment.Top) {
            Artwork(m?.artworkB64, 48.dp, 16.dp)
            Spacer(Modifier.weight(1f))
            CircleButton(Icons.Rounded.NorthEast, "Open media", { go("media") }, size = 48.dp, container = Color.White, tint = Color(0xFF16171C))
        }
        Spacer(Modifier.height(16.dp))
        Text("Now playing", style = OrbitType.label, color = LocalMutedColor.current)
        Text(m?.title?.ifEmpty { null } ?: "Nothing playing", style = OrbitType.title2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(m?.artist?.ifEmpty { null } ?: m?.source?.ifEmpty { null } ?: d.name, style = OrbitType.caption, color = LocalMutedColor.current, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CircleButton(Icons.Rounded.SkipPrevious, "Previous", { Actions.mediaAction(d, "previous") }, size = 38.dp, container = c.primaryInk.copy(alpha = 0.2f), tint = c.primaryInk)
            CircleButton(if (m?.playing == true) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/pause", { Actions.mediaAction(d, "playpause") }, size = 44.dp, container = Color.White, tint = Color(0xFF16171C))
            CircleButton(Icons.Rounded.SkipNext, "Next", { Actions.mediaAction(d, "next") }, size = 38.dp, container = c.primaryInk.copy(alpha = 0.2f), tint = c.primaryInk)
        }
    }
}

@Composable
private fun TransfersTile(go: (String) -> Unit) {
    val transfers by OrbitRepository.transfers.collectAsStateWithLifecycle()
    val active = transfers.values.filter { it.info.state == TransferState.IN_PROGRESS || it.info.state == TransferState.PENDING }
    val total = transfers.size
    val done = transfers.values.count { it.info.state == TransferState.COMPLETED }
    val frac = if (active.isNotEmpty()) {
        val size = active.sumOf { it.info.size.toDouble() }.coerceAtLeast(1.0)
        (active.sumOf { it.info.bytesTransferred.toDouble() } / size).toFloat()
    } else if (total > 0) done.toFloat() / total else 0f
    StatTile(Icons.Outlined.SwapVert, "Transfers", caption = if (active.isNotEmpty()) "${active.size} in flight" else if (total > 0) "All done" else "Nothing yet", onClick = { go("files") }) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            ProgressRing(frac, size = 76.dp) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(if (active.isNotEmpty()) "${(frac * 100).toInt()}" else "$done", style = OrbitType.title2)
                    Text(if (active.isNotEmpty()) "%" else "/$total", style = OrbitType.caption, color = Orbit.colors.inkMuted, modifier = Modifier.padding(bottom = 3.dp))
                }
            }
        }
    }
}

@Composable
private fun NotificationsTile(go: (String) -> Unit) {
    val mirrored by NotificationMirrorService.mirrored.collectAsStateWithLifecycle()
    val connected by NotificationMirrorService.connected.collectAsStateWithLifecycle()
    StatTile(
        Icons.Outlined.NotificationsNone, "Notifications", badge = mirrored,
        caption = if (!connected) "Access needed" else if (mirrored > 0) "$mirrored mirrored now" else "Mirroring on",
        onClick = { go("notifications") },
    )
}

@Composable
private fun ClipboardTile(go: (String) -> Unit) {
    val history by OrbitRepository.clipHistory.collectAsStateWithLifecycle()
    val last = history.firstOrNull()
    StatTile(Icons.Outlined.ContentPaste, "Clipboard", value = last?.let { relativeTime(it.time) }, onClick = { go("clipboard") }) {
        Text(
            last?.text ?: "Copy on one device, paste on the other.",
            style = OrbitType.body, color = if (last == null) Orbit.colors.inkMuted else Orbit.colors.ink, maxLines = 3, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().background(Orbit.colors.surfaceSunken, androidx.compose.foundation.shape.RoundedCornerShape(OrbitShapes.md)).padding(12.dp),
        )
    }
}

@Composable
private fun NetworkTile(d: DeviceInfo) {
    val c = Orbit.colors
    val kind = OrbitRepository.linkKind(d)
    val strength = if (!d.connected) 0 else when (kind) { LinkKind.WIFI -> 5; LinkKind.TAILSCALE -> 4; LinkKind.BLUETOOTH -> 3; LinkKind.RELAY -> 2; null -> 1 }
    StatTile(linkIcon(kind), "Network", value = if (d.connected) kind?.label() ?: "Linked" else "Offline", caption = d.addresses.firstOrNull() ?: "No address yet") {
        Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
            repeat(5) { i ->
                Box(Modifier.weight(1f).height((12 + i * 8).dp).background(if (i < strength) c.primary else c.surfaceSunken, CircleShape))
            }
        }
    }
}

@Composable
private fun SystemTile(d: DeviceInfo) {
    val info by OrbitRepository.macInfo.collectAsStateWithLifecycle()
    val si = info[d.id]
    val c = Orbit.colors
    val cpu = si?.cpuLoad?.div(100f)
    val mem = if (si?.memTotal != null && si.memUsed != null && si.memTotal > 0) si.memUsed.toFloat() / si.memTotal else null
    val disk = if (si?.diskTotal != null && si.diskFree != null && si.diskTotal > 0) 1f - si.diskFree.toFloat() / si.diskTotal else null
    StatTile(
        Icons.Outlined.Memory, "System", value = si?.cpuLoad?.let { "$it%" } ?: "—",
        caption = si?.let { listOfNotNull(it.memUsed?.let { m -> "Mem ${formatBytes(m)}" }, it.uptimeSec?.let { u -> "up ${uptimeText(u)}" }).joinToString(" · ").ifEmpty { "${it.os} ${it.osVersion}" } }
            ?: "Waiting for system info",
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("CPU" to cpu, "Memory" to mem, "Disk" to disk).forEach { (label, f) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, style = OrbitType.caption, color = c.inkMuted, modifier = Modifier.width(52.dp))
                    Box(Modifier.weight(1f).height(6.dp).background(c.surfaceSunken, CircleShape)) {
                        if (f != null) Box(Modifier.fillMaxWidth(f.coerceIn(0.02f, 1f)).height(6.dp).background(if (f > 0.85f) c.chartRed else c.primary, CircleShape))
                    }
                }
            }
        }
    }
}

@Composable
private fun OtherDeviceCard(d: DeviceInfo, go: (String) -> Unit) {
    val c = Orbit.colors
    OrbitCard(radius = OrbitShapes.lg, padding = PaddingValues(16.dp), onClick = { go("device/${d.id}") }) {
        Row(verticalAlignment = Alignment.Top) {
            StatusChip(if (d.connected) "Online" else "Offline", dotColor = if (d.connected) c.success else c.inkFaint)
            Spacer(Modifier.weight(1f))
            CircleButton(Icons.Rounded.NorthEast, "Open", { go("device/${d.id}") }, size = 44.dp)
        }
        Spacer(Modifier.height(12.dp))
        Text(platformLabel(d.platform), style = OrbitType.caption, color = c.inkMuted)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(d.name, style = OrbitType.title2, color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Icon(deviceIcon(d), null, tint = c.primarySoft, modifier = Modifier.size(40.dp))
        }
        d.battery?.let { Text("${it.level}%${if (it.charging) " · charging" else ""}", style = OrbitType.caption, color = c.inkMuted) }
    }
}


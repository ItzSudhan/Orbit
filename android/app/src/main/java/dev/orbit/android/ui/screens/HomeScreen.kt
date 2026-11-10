package dev.orbit.android.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.LinkKind
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.feature.ClipboardBridge
import dev.orbit.android.ui.Actions
import dev.orbit.android.ui.Features
import dev.orbit.android.ui.components.BatteryRing
import dev.orbit.android.ui.components.BottomBarHeight
import dev.orbit.android.ui.components.EmptyState
import dev.orbit.android.ui.components.FeatureTile
import dev.orbit.android.ui.components.GlassCard
import dev.orbit.android.ui.components.GradientButton
import dev.orbit.android.ui.components.NowPlayingCard
import dev.orbit.android.ui.components.OrbitScene
import dev.orbit.android.ui.components.StatusDot
import dev.orbit.android.ui.components.TransportChips
import dev.orbit.android.ui.components.glass
import dev.orbit.android.ui.components.linkIcon
import dev.orbit.android.ui.components.sharedBoundsKey
import dev.orbit.android.ui.relativeTime
import dev.orbit.android.ui.theme.OrbitColors
import dev.orbit.android.ui.theme.label
import uniffi.orbit_core.DeviceInfo
import uniffi.orbit_core.DeviceType
import uniffi.orbit_core.TransferState
import uniffi.orbit_core.Transport
import java.util.Calendar

fun greeting(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 5..11 -> "Good morning 🌤️"
    in 12..16 -> "Good afternoon ☀️"
    in 17..21 -> "Good evening 🌙"
    else -> "Good night ✨"
}

@Composable
fun HomeScreen(go: (String) -> Unit) {
    val devices by OrbitRepository.sortedDevices.collectAsStateWithLifecycle()
    val activity by OrbitRepository.activity.collectAsStateWithLifecycle()
    val primary by OrbitRepository.primaryDevice.collectAsStateWithLifecycle()
    val running by OrbitRepository.running.collectAsStateWithLifecycle()
    val bleStatus by OrbitRepository.bleStatus.collectAsStateWithLifecycle()
    val p = primary

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(greeting().uppercase(), style = MaterialTheme.typography.labelSmall, color = OrbitColors.Sub)
                Spacer(Modifier.height(4.dp))
                val headline = when {
                    !running -> "Warming up…"
                    p?.connected == true -> "${shortName(p.name)} is in orbit"
                    p != null -> "${shortName(p.name)} is out of range"
                    else -> "Nothing in orbit yet"
                }
                AnimatedContent(headline, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "headline") {
                    Text(it, style = MaterialTheme.typography.headlineMedium, color = OrbitColors.Ink, maxLines = 2)
                }
            }
            Spacer(Modifier.width(12.dp))
            HeaderPill(Icons.Rounded.QrCodeScanner, "Pair", accent = true) { go("scan") }
        }

        OrbitScene(devices, activity, height = 330.dp, onDeviceTap = { d -> if (d.paired) go("device/${d.id}") else go("pair") })

        TransportLegend(devices, bleStatus)

        if (p != null) {
            DeviceCard(p, go)
        } else {
            EmptyState(Icons.Rounded.Laptop, "Bring your Mac into orbit", "Open Orbit on your Mac, then scan its QR code or pick it from the nearby list.") {
                Spacer(Modifier.height(4.dp))
                GradientButton("Add a Mac", icon = Icons.Rounded.Add) { go("pair") }
            }
        }
        Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
        Spacer(Modifier.height(BottomBarHeight + 28.dp))
    }
}

private fun shortName(n: String) = n.removeSuffix("'s MacBook").let { if (n.length > 18 && n.contains("MacBook")) "MacBook" else n }

@Composable
private fun HeaderPill(icon: ImageVector, text: String, accent: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier
            .glass(CircleShape, elevation = 8.dp, tint = if (accent) OrbitColors.AccentSoft else Color.Transparent)
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = OrbitColors.AccentDeep, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = OrbitColors.AccentDeep)
    }
}

/** Status pill: which transports are live right now. */
@Composable
fun TransportLegend(devices: List<DeviceInfo>, bleStatus: String) {
    val live = devices.filter { it.connected && it.paired }.flatMap { d -> d.transports.mapNotNull { OrbitRepository.linkKind(d, it) } }.toSet()
    Row(
        Modifier.fillMaxWidth().glass(CircleShape, elevation = 6.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(LinkKind.WIFI, LinkKind.BLUETOOTH, LinkKind.RELAY, LinkKind.TAILSCALE).forEach { k ->
            val on = k in live
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).clip(CircleShape).background(OrbitColors.link(k).copy(alpha = if (on) 1f else 0.3f)))
                Spacer(Modifier.width(6.dp))
                Text(
                    if (k == LinkKind.TAILSCALE && on) "Tailscale up" else k.label(),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (on) OrbitColors.Ink else OrbitColors.Sub,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                )
            }
        }
        if (bleStatus != "Off") Text("BLE: ${bleStatus.lowercase()}", style = MaterialTheme.typography.labelMedium, color = OrbitColors.Sub)
    }
}

@Composable
fun DeviceCard(d: DeviceInfo, go: (String) -> Unit) {
    val ctx = LocalContext.current
    val media by OrbitRepository.macMedia.collectAsStateWithLifecycle()
    val transfers by OrbitRepository.transfers.collectAsStateWithLifecycle()
    val commands by OrbitRepository.commands.collectAsStateWithLifecycle()
    var shareDialog by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> Actions.sendUris(ctx, d, uris) }

    GlassCard(Modifier.fillMaxWidth().sharedBoundsKey("device-${d.id}"), padding = PaddingValues(18.dp)) {
        // header
        Row(Modifier.clickable { go("device/${d.id}") }, verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(58.dp).glass(CircleShape, elevation = 8.dp), contentAlignment = Alignment.Center) {
                Icon(if (d.deviceType == DeviceType.DESKTOP) Icons.Rounded.Computer else Icons.Rounded.Laptop, null, tint = OrbitColors.Ink, modifier = Modifier.size(30.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(d.name, style = MaterialTheme.typography.titleLarge, color = OrbitColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(d.connected, OrbitColors.Green)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (d.connected) "Connected via ${OrbitRepository.linkKind(d)?.label() ?: "link"}" else "Offline · seen ${relativeTime(d.lastSeenMs?.toLong())}",
                        style = MaterialTheme.typography.bodyMedium, color = OrbitColors.Ink.copy(alpha = 0.8f),
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        TransportChips(d)
        Spacer(Modifier.height(14.dp))

        // battery + stats
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color(0xFFF8F9FE)).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BatteryRing(d.battery?.level?.toInt(), d.battery?.charging == true, size = 104.dp, stroke = 10.dp)
            Spacer(Modifier.width(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Stat(Icons.Rounded.Schedule, "Last seen", if (d.connected) "now" else relativeTime(d.lastSeenMs?.toLong()))
                Stat(Icons.Rounded.Layers, "Platform", "macOS" + (d.appVersion?.let { " • Orbit $it" } ?: ""))
                Stat(Icons.Rounded.LocationOn, "Address", d.addresses.firstOrNull() ?: (OrbitRepository.bestTransport(d)?.name?.lowercase() ?: "—"))
            }
        }
        val info by OrbitRepository.macInfo.collectAsStateWithLifecycle()
        info[d.id]?.let { si -> Spacer(Modifier.height(10.dp)); SysInfoRow(si) }

        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Quick actions", style = MaterialTheme.typography.titleMedium, color = OrbitColors.Ink, modifier = Modifier.weight(1f))
            Row(Modifier.clip(CircleShape).clickable { go("actions") }.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("See all", style = MaterialTheme.typography.labelLarge, color = OrbitColors.Accent)
                Spacer(Modifier.width(4.dp))
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = OrbitColors.Accent, modifier = Modifier.size(16.dp))
            }
        }
        Spacer(Modifier.height(10.dp))
        val active = transfers.values.count { it.info.state == TransferState.IN_PROGRESS || it.info.state == TransferState.PENDING }
        Features.quick.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                row.forEach { f ->
                    val badge = when (f) {
                        Features.Files -> if (active > 0) "$active" else null
                        Features.Commands -> commands[d.id]?.size?.takeIf { it > 0 }?.toString()
                        else -> null
                    }
                    FeatureTile(f, Modifier.weight(1f), badge) { runFeature(f.route, go) { shareDialog = true } }
                }
            }
        }

        // drop zone
        Column(
            Modifier.fillMaxWidth().padding(top = 4.dp)
                .drawBehind {
                    drawRoundRect(
                        OrbitColors.Faint, cornerRadius = CornerRadius(22.dp.toPx()),
                        style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx(), 7.dp.toPx()))),
                    )
                }
                .clip(RoundedCornerShape(22.dp))
                .clickable { picker.launch(arrayOf("*/*")) }
                .padding(vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Rounded.DownloadForOffline, null, tint = OrbitColors.Sub, modifier = Modifier.size(28.dp))
            Spacer(Modifier.height(6.dp))
            Text("Send files to ${shortName(d.name)}", style = MaterialTheme.typography.bodyMedium, color = OrbitColors.Ink, fontWeight = FontWeight.Medium)
            Text("or choose files…", style = MaterialTheme.typography.bodyMedium, color = OrbitColors.Accent)
        }
        Spacer(Modifier.height(14.dp))
        NowPlayingCard(media[d.id], onOpen = { go("media") }) { a -> Actions.mediaAction(d, a) }
    }

    if (shareDialog) ShareLinkDialog(d) { shareDialog = false }
}

@Composable
fun ShareLinkDialog(d: DeviceInfo, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val clip = remember { ClipboardBridge.read(ctx)?.takeIf { Actions.looksLikeUrl(it) } ?: "" }
    var url by remember { mutableStateOf(clip) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = { Text("Open a link on ${shortName(d.name)}") },
        text = { OutlinedTextField(url, { url = it }, singleLine = true, placeholder = { Text("https://…") }, colors = orbitFieldColors()) },
        confirmButton = { TextButton({ onDismiss(); if (url.isNotBlank()) Actions.shareUrl(d, url) }) { Text("Open") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun SysInfoRow(si: dev.orbit.android.data.SysInfo) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        @Composable
        fun cell(label: String, value: String, frac: Float?, color: Color, m: Modifier) {
            Column(m.clip(RoundedCornerShape(18.dp)).background(Color(0xFFF8F9FE)).padding(12.dp)) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = OrbitColors.Sub)
                Text(value, style = MaterialTheme.typography.titleSmall, color = OrbitColors.Ink, maxLines = 1)
                if (frac != null) {
                    Spacer(Modifier.height(6.dp))
                    Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(color.copy(alpha = 0.15f))) {
                        Box(Modifier.fillMaxWidth(frac.coerceIn(0f, 1f)).height(5.dp).clip(CircleShape).background(color))
                    }
                }
            }
        }
        cell("CPU", si.cpuLoad?.let { "$it%" } ?: "—", si.cpuLoad?.div(100f), OrbitColors.Accent, Modifier.weight(1f))
        val mem = if (si.memTotal != null && si.memUsed != null && si.memTotal > 0) si.memUsed.toFloat() / si.memTotal else null
        cell("Memory", si.memUsed?.let { dev.orbit.android.ui.formatBytes(it) } ?: "—", mem, OrbitColors.Purple, Modifier.weight(1f))
        val disk = if (si.diskTotal != null && si.diskFree != null && si.diskTotal > 0) 1f - si.diskFree.toFloat() / si.diskTotal else null
        cell("Disk", si.diskFree?.let { dev.orbit.android.ui.formatBytes(it) } ?: "—", disk, OrbitColors.Teal, Modifier.weight(1f))
        cell("Uptime", si.uptimeSec?.let { s -> if (s > 86400) "${s / 86400}d ${(s % 86400) / 3600}h" else "${s / 3600}h ${(s % 3600) / 60}m" } ?: "—", null, OrbitColors.Sub, Modifier.weight(1f))
    }
}

@Composable
private fun Stat(icon: ImageVector, label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = OrbitColors.Sub, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Column {
            Text(label, style = MaterialTheme.typography.bodySmall, color = OrbitColors.Sub)
            Text(value, style = MaterialTheme.typography.bodyMedium, color = OrbitColors.Ink, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}


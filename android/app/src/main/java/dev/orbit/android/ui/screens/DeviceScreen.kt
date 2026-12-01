package dev.orbit.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.BatteryStd
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.WavingHand
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.ui.Actions
import dev.orbit.android.ui.Features
import dev.orbit.android.ui.components.BottomSpacer
import dev.orbit.android.ui.components.CircleButton
import dev.orbit.android.ui.components.EmptyState
import dev.orbit.android.ui.components.IconCircle
import dev.orbit.android.ui.components.ListContainer
import dev.orbit.android.ui.components.ListRow
import dev.orbit.android.ui.components.OrbitCard
import dev.orbit.android.ui.components.PrimaryButton
import dev.orbit.android.ui.components.ProgressRing
import dev.orbit.android.ui.components.SectionHeader
import dev.orbit.android.ui.components.StatTile
import dev.orbit.android.ui.components.StatusChip
import dev.orbit.android.ui.components.Tone
import dev.orbit.android.ui.components.TopBar
import dev.orbit.android.ui.components.deviceIcon
import dev.orbit.android.ui.components.platformLabel
import dev.orbit.android.ui.formatBytes
import dev.orbit.android.ui.relativeTime
import dev.orbit.android.ui.theme.Orbit
import dev.orbit.android.ui.theme.OrbitType
import dev.orbit.android.ui.theme.label

private val Full = StaggeredGridItemSpan.FullLine

@Composable
fun DeviceScreen(id: String, back: () -> Unit, go: (String) -> Unit) {
    val devices by OrbitRepository.devices.collectAsStateWithLifecycle()
    val primary by OrbitRepository.primaryDevice.collectAsStateWithLifecycle()
    val info by OrbitRepository.macInfo.collectAsStateWithLifecycle()
    val d = devices[id]
    val c = Orbit.colors
    var confirmUnpair by remember { mutableStateOf(false) }
    var share by remember { mutableStateOf(false) }
    val isPrimary = primary?.id == id

    Column(Modifier.fillMaxSize()) {
        TopBar("Device card", back, action = if (d?.paired == true) ({
            CircleButton(if (isPrimary) Icons.Rounded.Star else Icons.Outlined.StarOutline, if (isPrimary) "Primary device" else "Make primary",
                { OrbitRepository.selectedDeviceId.value = id; OrbitRepository.emit("${d.name} is now the primary device") }, size = 50.dp,
                tint = if (isPrimary) c.primary else c.ink)
        }) else null)
        if (d == null) {
            Box(Modifier.padding(20.dp)) { EmptyState(Icons.Outlined.LinkOff, "This device is gone", "It's no longer known to Orbit.") }
            return@Column
        }
        val si = info[d.id]
        LazyVerticalStaggeredGrid(
            StaggeredGridCells.Adaptive(150.dp),
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalItemSpacing = 12.dp,
        ) {
            item(key = "identity", span = Full) {
                OrbitCard(padding = PaddingValues(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(58.dp).background(c.primary, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(deviceIcon(d), null, tint = c.primaryInk, modifier = Modifier.size(28.dp))
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(d.name, style = OrbitType.title2, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${platformLabel(d.platform)} · ${d.deviceType.name.lowercase()}" + (d.appVersion?.let { " · Orbit $it" } ?: ""), style = OrbitType.caption, color = c.inkMuted)
                        }
                        StatusChip(if (d.connected) "Online" else if (d.paired) "Offline" else "Nearby", dotColor = if (d.connected) c.success else c.inkFaint)
                    }
                }
            }
            if (d.identityMismatch) item(key = "mismatch", span = Full) {
                OrbitCard(tone = Tone.Accent) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.WarningAmber, null, modifier = Modifier.size(22.dp)); Spacer(Modifier.width(10.dp))
                        Text("Identity mismatch", style = OrbitType.headline)
                    }
                    Text("A link presented a different key than the paired one and was closed. Unpair and pair again only if you trust this device.", style = OrbitType.caption)
                }
            }
            item(key = "battery") {
                val b = d.battery
                StatTile(if (b?.charging == true) Icons.Outlined.BatteryChargingFull else Icons.Outlined.BatteryStd, "Battery", caption = when { b == null -> "Not reported"; b.charging -> "Charging"; else -> "On battery" }) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        ProgressRing((b?.level?.toInt() ?: 0) / 100f, size = 84.dp, stroke = 7.dp, color = if ((b?.level?.toInt() ?: 100) < 20) c.chartRed else c.primary) {
                            Text(b?.let { "${it.level}%" } ?: "—", style = OrbitType.headline, color = c.ink)
                        }
                    }
                }
            }
            item(key = "link") {
                val kind = OrbitRepository.linkKind(d)
                val kinds = d.transports.mapNotNull { OrbitRepository.linkKind(d, it) }.distinct()
                StatTile(linkIcon(kind), "Connection", value = if (d.connected) kind?.label() ?: "Linked" else "Offline",
                    caption = kinds.joinToString(" · ") { it.label() }.ifEmpty { "No live transports" })
            }
            item(key = "seen") { StatTile(Icons.Outlined.AccessTime, "Last seen", value = if (d.connected) "now" else relativeTime(d.lastSeenMs?.toLong())) }
            item(key = "address") { StatTile(Icons.Outlined.Lan, "Address", caption = d.addresses.ifEmpty { listOf("None known") }.joinToString("\n")) }
            if (si != null) {
                item(key = "cpu") { StatTile(Icons.Outlined.Memory, "CPU", value = si.cpuLoad?.let { "$it%" } ?: "—", caption = si.cpu ?: si.model) }
                item(key = "mem") { StatTile(Icons.Outlined.Memory, "Memory", value = si.memUsed?.let { formatBytes(it) } ?: "—", caption = si.memTotal?.let { "of ${formatBytes(it)}" }) }
                item(key = "disk") { StatTile(Icons.Outlined.Storage, "Disk free", value = si.diskFree?.let { formatBytes(it) } ?: "—", caption = si.diskTotal?.let { "of ${formatBytes(it)}" }) }
                item(key = "uptime") { StatTile(Icons.Outlined.Update, "Uptime", value = si.uptimeSec?.let { uptimeText(it) } ?: "—", caption = "${si.os} ${si.osVersion}") }
            }
            item(key = "actions", span = Full) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (d.paired) {
                        PrimaryButton("Ping", { Actions.ping(d) }, Modifier.weight(1f), Icons.Outlined.WavingHand, enabled = d.connected)
                        PrimaryButton("All actions", { go("actions") }, Modifier.weight(1f), Icons.Outlined.Link, tone = Tone.Raised)
                    } else {
                        PrimaryButton("Pair", { OrbitRepository.call("Pair") { it.requestPairing(d.id) } }, Modifier.weight(1f), Icons.Outlined.Link)
                    }
                }
            }
            if (d.paired && isPrimary) {
                item(key = "caps-h", span = Full) { SectionHeader("Capabilities") }
                items(Features.all.distinctBy { it.route }, key = { "cap-" + it.key }) { f ->
                    StatTile(f.icon, f.title, caption = f.subtitle, onClick = { runFeature(f.route, go) { share = true } })
                }
            } else if (d.paired) {
                item(key = "caps-note", span = Full) {
                    Text("Make ${d.name} the primary device (★) to use its actions.", style = OrbitType.caption, color = c.inkMuted, modifier = Modifier.padding(horizontal = 6.dp))
                }
            }
            item(key = "details", span = Full) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionHeader("Details")
                    ListContainer {
                        ListRow("Device ID", subtitle = d.id.chunked(4).joinToString(" "), leading = { IconCircle(Icons.Outlined.Fingerprint) })
                        if (d.capabilities.isNotEmpty()) ListRow("Capabilities", subtitle = d.capabilities.joinToString(" · "), subtitleLines = 6, divider = true, leading = { IconCircle(Icons.Outlined.Link) })
                    }
                    if (d.paired) PrimaryButton("Unpair ${d.name}", { confirmUnpair = true }, Modifier.fillMaxWidth(), Icons.Outlined.LinkOff, tone = Tone.Raised)
                }
            }
            item(key = "bottom", span = Full) { Column { BottomSpacer(false) } }
        }
    }
    if (share) d?.let { ShareLinkDialog(it) { share = false } }
    if (confirmUnpair && d != null) {
        AlertDialog(
            onDismissRequest = { confirmUnpair = false },
            containerColor = c.surface,
            title = { Text("Unpair ${d.name}?", style = OrbitType.title2, color = c.ink) },
            text = { Text("Both devices forget each other's keys. You can pair again later.", style = OrbitType.body, color = c.inkMuted) },
            confirmButton = { TextButton({ confirmUnpair = false; OrbitRepository.call("Unpair") { it.unpair(d.id) }; back() }) { Text("Unpair", color = c.danger, style = OrbitType.label) } },
            dismissButton = { TextButton({ confirmUnpair = false }) { Text("Cancel", color = c.inkMuted, style = OrbitType.label) } },
        )
    }
}

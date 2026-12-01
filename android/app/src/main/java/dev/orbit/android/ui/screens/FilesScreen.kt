package dev.orbit.android.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.data.TransferUi
import dev.orbit.android.feature.FileStore
import dev.orbit.android.ui.Actions
import dev.orbit.android.ui.components.CheckCircle
import dev.orbit.android.ui.components.CircleButton
import dev.orbit.android.ui.components.EmptyState
import dev.orbit.android.ui.components.IconCircle
import dev.orbit.android.ui.components.ListRow
import dev.orbit.android.ui.components.MiniBars
import dev.orbit.android.ui.components.OrbitLazyScreen
import dev.orbit.android.ui.components.Pill
import dev.orbit.android.ui.components.PrimaryButton
import dev.orbit.android.ui.components.ProgressRing
import dev.orbit.android.ui.components.SectionHeader
import dev.orbit.android.ui.components.StatTile
import dev.orbit.android.ui.components.Tone
import dev.orbit.android.ui.components.groupedRow
import dev.orbit.android.ui.components.peerNoun
import dev.orbit.android.ui.formatBytes
import dev.orbit.android.ui.theme.Orbit
import dev.orbit.android.ui.theme.OrbitType
import uniffi.orbit_core.TransferDirection
import uniffi.orbit_core.TransferState

private fun TransferUi.active() = info.state == TransferState.IN_PROGRESS || info.state == TransferState.PENDING

@Composable
fun FilesScreen(go: (String) -> Unit) {
    val ctx = LocalContext.current
    val transfers by OrbitRepository.transfers.collectAsStateWithLifecycle()
    val primary by OrbitRepository.primaryDevice.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> primary?.let { Actions.sendUris(ctx, it, uris) } }
    val list = remember(transfers) { transfers.values.reversed() }
    val active = remember(list) { list.filter { it.active() } }
    val done = remember(list) { list.filterNot { it.active() }.take(80) }
    val c = Orbit.colors
    // Throughput samples for the speed chart (only collected while this screen is visible).
    val speeds = remember { mutableStateListOf<Float>() }
    val speed = active.sumOf { it.bytesPerSec }
    LaunchedEffect(transfers) { speeds.add(speed.toFloat()); while (speeds.size > 20) speeds.removeAt(0) }

    OrbitLazyScreen("Transfers", null, subtitle = "Received files land in Downloads/Orbit", gap = 0.dp) {
        item(key = "buttons") {
            Row(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton("Send files", { picker.launch(arrayOf("*/*")) }, Modifier.weight(1f), Icons.Outlined.FileUpload, enabled = primary?.connected == true)
                PrimaryButton("Browse ${peerNoun(primary)}", { go("remotefiles") }, Modifier.weight(1f), Icons.Outlined.FolderOpen, tone = Tone.Raised, enabled = primary?.connected == true)
            }
        }
        item(key = "stats") {
            Row(Modifier.padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val total = active.sumOf { it.info.size.toDouble() }.coerceAtLeast(1.0)
                val frac = if (active.isEmpty()) 0f else (active.sumOf { it.info.bytesTransferred.toDouble() } / total).toFloat()
                StatTile(Icons.Outlined.SwapVert, "In flight", Modifier.weight(1f), caption = "${done.count { it.info.state == TransferState.COMPLETED }} completed") {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        ProgressRing(frac, size = 64.dp) { Text("${active.size}", style = OrbitType.title2, color = c.ink) }
                    }
                }
                StatTile(Icons.Outlined.Speed, "Speed", Modifier.weight(1f), value = if (speed > 0) "${formatBytes(speed.toLong())}/s" else "idle") {
                    val max = (speeds.maxOrNull() ?: 0f).coerceAtLeast(1f)
                    val bars = List((20 - speeds.size).coerceAtLeast(0)) { 0f } + speeds.map { it / max }
                    MiniBars(bars.map { it.coerceAtLeast(0.08f) }, color = { i, _ -> if (bars[i] <= 0f) c.chartGrey else c.primary })
                }
            }
        }
        if (list.isEmpty()) item(key = "empty") {
            EmptyState(Icons.Outlined.Inbox, "No transfers yet", "Send files from here, from the share sheet, or drop them on Orbit on your computer.", Modifier.padding(top = 8.dp))
        }
        if (active.isNotEmpty()) {
            item(key = "h-active") { SectionHeader("In flight", Modifier.padding(top = 8.dp, bottom = 12.dp)) }
            itemsIndexed(active, key = { _, t -> "a-" + t.info.id }) { i, t -> TransferRow(t, Modifier.groupedRow(i, active.lastIndex, c.surface), i > 0) }
        }
        if (done.isNotEmpty()) {
            item(key = "h-recent") { SectionHeader("Recent", Modifier.padding(top = 8.dp, bottom = 12.dp)) }
            itemsIndexed(done, key = { _, t -> "d-" + t.info.id }) { i, t -> TransferRow(t, Modifier.groupedRow(i, done.lastIndex, c.surface), i > 0) }
        }
    }
}

@Composable
private fun TransferRow(t: TransferUi, modifier: Modifier, divider: Boolean) {
    val ctx = LocalContext.current
    val c = Orbit.colors
    val i = t.info
    val incoming = i.direction == TransferDirection.INCOMING
    val frac = if (i.size > 0u) (i.bytesTransferred.toDouble() / i.size.toDouble()).toFloat() else 0f
    val failed = i.state == TransferState.FAILED || i.state == TransferState.REJECTED || i.state == TransferState.CANCELLED
    val status = when (i.state) {
        TransferState.IN_PROGRESS -> "${formatBytes(i.bytesTransferred.toLong())} of ${formatBytes(i.size.toLong())} · ${formatBytes(t.bytesPerSec.toLong())}/s"
        TransferState.PENDING -> if (incoming) "Waiting for you · ${formatBytes(i.size.toLong())}" else "Waiting for the other side…"
        TransferState.COMPLETED -> formatBytes(i.size.toLong()) + (if (incoming) " · tap to open" else " · sent") + (i.purpose?.let { " · $it" } ?: "")
        else -> "${i.state.name.lowercase().replaceFirstChar { it.uppercase() }}${i.error?.let { " · $it" } ?: ""}"
    }
    androidx.compose.foundation.layout.Column(modifier.fillMaxWidth()) {
        ListRow(
            i.name, subtitle = status, divider = divider, subtitleLines = 1,
            onClick = if (i.state == TransferState.COMPLETED && incoming) ({ FileStore.open(ctx, i.id) }) else null,
            leading = {
                when {
                    i.state == TransferState.IN_PROGRESS -> ProgressRing(frac, size = 42.dp, stroke = 4.dp) {
                        androidx.compose.material3.Icon(if (incoming) Icons.Outlined.ArrowDownward else Icons.Outlined.ArrowUpward, null, tint = c.primary, modifier = Modifier.padding(11.dp))
                    }
                    failed -> IconCircle(Icons.Outlined.ErrorOutline, tint = c.danger)
                    else -> IconCircle(if (incoming) Icons.Outlined.ArrowDownward else Icons.Outlined.ArrowUpward, filled = i.state == TransferState.COMPLETED)
                }
            },
            trailing = {
                when {
                    i.state == TransferState.PENDING && incoming -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Pill("Reject", height = 32.dp, tone = Tone.Sunken, onClick = { OrbitRepository.call("Reject") { it.rejectTransfer(i.id) } })
                        Pill("Accept", height = 32.dp, tone = Tone.Primary, onClick = { OrbitRepository.call("Accept") { it.acceptTransfer(i.id) } })
                    }
                    i.state == TransferState.IN_PROGRESS || i.state == TransferState.PENDING ->
                        CircleButton(Icons.Outlined.Close, "Cancel", { OrbitRepository.call("Cancel") { it.cancelTransfer(i.id) } }, size = 36.dp, container = c.surfaceSunken)
                    i.state == TransferState.COMPLETED -> CheckCircle(true)
                    else -> Spacer(Modifier.height(1.dp))
                }
            },
        )
    }
}

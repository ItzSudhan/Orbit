package dev.orbit.android.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.StrokeCap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.data.TransferUi
import dev.orbit.android.feature.FileStore
import dev.orbit.android.ui.Actions
import dev.orbit.android.ui.Features
import dev.orbit.android.ui.components.EmptyState
import dev.orbit.android.ui.components.GlassButton
import dev.orbit.android.ui.components.GlassCard
import dev.orbit.android.ui.components.GradientButton
import dev.orbit.android.ui.components.OrbitScreen
import dev.orbit.android.ui.components.SectionLabel
import dev.orbit.android.ui.components.TopLevelInset
import dev.orbit.android.ui.formatBytes
import dev.orbit.android.ui.theme.OrbitColors
import uniffi.orbit_core.TransferDirection
import uniffi.orbit_core.TransferState

@Composable
fun FilesScreen(back: () -> Unit, go: (String) -> Unit) {
    val ctx = LocalContext.current
    val transfers by OrbitRepository.transfers.collectAsStateWithLifecycle()
    val primary by OrbitRepository.primaryDevice.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> primary?.let { Actions.sendUris(ctx, it, uris) } }
    val list = transfers.values.reversed()
    val active = list.filter { it.info.state == TransferState.IN_PROGRESS || it.info.state == TransferState.PENDING }
    val done = list - active.toSet()

    OrbitScreen("Transfers", null, feature = Features.Files, subtitle = "Received files land in Downloads/Orbit", bottomInset = TopLevelInset) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GradientButton("Send files", Modifier.weight(1f), Icons.Rounded.FileUpload, enabled = primary?.connected == true) { picker.launch(arrayOf("*/*")) }
            GlassButton("Mac files", Modifier.weight(1f), Icons.Rounded.FolderOpen, enabled = primary?.connected == true) { go("macfiles") }
        }
        if (list.isEmpty()) EmptyState(Icons.Rounded.Inbox, "No transfers yet", "Send files from here, from the share sheet, or drop them on Orbit on your Mac.")
        if (active.isNotEmpty()) { SectionLabel("In flight"); active.forEach { TransferRow(it) } }
        if (done.isNotEmpty()) { SectionLabel("Recent"); done.take(60).forEach { TransferRow(it) } }
    }
}

@Composable
private fun TransferRow(t: TransferUi) {
    val ctx = LocalContext.current
    val i = t.info
    val incoming = i.direction == TransferDirection.INCOMING
    val frac = if (i.size > 0u) (i.bytesTransferred.toDouble() / i.size.toDouble()).toFloat() else 0f
    val p by animateFloatAsState(frac, label = "progress")
    val col = when (i.state) {
        TransferState.COMPLETED -> OrbitColors.Green
        TransferState.FAILED, TransferState.REJECTED, TransferState.CANCELLED -> OrbitColors.Red
        else -> OrbitColors.Accent
    }
    GlassCard(Modifier.fillMaxWidth().animateContentSize(), onClick = if (i.state == TransferState.COMPLETED && incoming) ({ FileStore.open(ctx, i.id) }) else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).clip(CircleShape).background(col.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Icon(if (incoming) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward, null, tint = col)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(i.name, color = OrbitColors.Ink, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val status = when (i.state) {
                    TransferState.IN_PROGRESS -> "${formatBytes(i.bytesTransferred.toLong())} of ${formatBytes(i.size.toLong())} · ${formatBytes(t.bytesPerSec.toLong())}/s"
                    TransferState.PENDING -> if (incoming) "Waiting for you · ${formatBytes(i.size.toLong())}" else "Waiting for the Mac…"
                    TransferState.COMPLETED -> formatBytes(i.size.toLong()) + (if (incoming) " · tap to open" else " · sent") + (i.purpose?.let { " · $it" } ?: "")
                    else -> "${i.state.name.lowercase().replaceFirstChar { it.uppercase() }}${i.error?.let { " · $it" } ?: ""}"
                }
                Text(status, color = OrbitColors.Sub, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (i.state == TransferState.IN_PROGRESS || (i.state == TransferState.PENDING && !incoming)) {
                IconButton({ OrbitRepository.call("Cancel") { it.cancelTransfer(i.id) } }) { Icon(Icons.Rounded.Close, "Cancel", tint = OrbitColors.Sub) }
            }
        }
        if (i.state == TransferState.IN_PROGRESS) {
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator({ p }, Modifier.fillMaxWidth().height(6.dp).clip(CircleShape), color = OrbitColors.Accent, trackColor = OrbitColors.AccentSoft, strokeCap = StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {})
        }
        if (i.state == TransferState.PENDING && incoming) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton({ OrbitRepository.call("Reject") { it.rejectTransfer(i.id) } }) { Text("Reject", color = OrbitColors.Red) }
                TextButton({ OrbitRepository.call("Accept") { it.acceptTransfer(i.id) } }) { Text("Accept", color = OrbitColors.Accent) }
            }
        }
    }
}

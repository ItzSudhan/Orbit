package dev.orbit.desktop.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.model.Fmt
import dev.orbit.desktop.model.TransferItem
import dev.orbit.desktop.platform.Os
import dev.orbit.desktop.ui.components.CircleButton
import dev.orbit.desktop.ui.components.EmptyState
import dev.orbit.desktop.ui.components.IconCircle
import dev.orbit.desktop.ui.components.Label
import dev.orbit.desktop.ui.components.ListCard
import dev.orbit.desktop.ui.components.ListRow
import dev.orbit.desktop.ui.components.Pill
import dev.orbit.desktop.ui.components.PillButton
import dev.orbit.desktop.ui.components.ProgressRing
import dev.orbit.desktop.ui.components.StatTile
import dev.orbit.desktop.ui.components.Toggle
import dev.orbit.desktop.ui.components.Tone
import dev.orbit.desktop.ui.components.TopBar
import dev.orbit.desktop.ui.theme.Orbit
import dev.orbit.desktop.ui.theme.Space
import uniffi.orbit_core.TransferDirection
import uniffi.orbit_core.TransferState

private fun kindOf(t: TransferItem): String {
    val m = t.info.mime
    val n = t.info.name.lowercase()
    return when {
        m.startsWith("image/") || n.endsWith(".jpg") || n.endsWith(".png") -> "image"
        m.startsWith("video/") || n.endsWith(".mp4") -> "video"
        m.startsWith("audio/") -> "audio"
        n.endsWith(".pdf") -> "pdf"
        n.endsWith(".zip") -> "archive"
        else -> "file"
    }
}

@Composable
fun TransfersScreen(model: AppModel) {
    val d = model.primaryDevice
    ScreenFrame(scroll = false) {
        TopBar("Transfers", "Files between this PC and your devices") {
            PillButton("Clear finished", { model.clearFinishedTransfers() }, icon = "delete", tone = Tone.Raised, enabled = model.transfers.values.any { !it.isActive })
            PillButton("Send files", { d?.let { model.pickAndSendFiles(it.id) } }, icon = "send", enabled = d?.connected == true)
        }
        val all = model.transfers.values
        val active = model.activeTransfers
        val received = all.filter { it.info.direction == TransferDirection.INCOMING && it.info.state == TransferState.COMPLETED }
        val sent = all.filter { it.info.direction == TransferDirection.OUTGOING && it.info.state == TransferState.COMPLETED }
        Row(horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
            StatTile("transfers", null, "Active", Modifier.weight(1f).height(170.dp), caption = if (active.isEmpty()) "Idle" else Fmt.speed(active.sumOf { it.speed }), tone = Tone.Primary,
                topRight = {
                    ProgressRing(if (active.isEmpty()) 0f else active.map { it.progress }.average().toFloat(), size = 66.dp, color = Orbit.colors.surfaceRaised, track = Orbit.colors.primarySoft) {
                        Label("${active.size}", Orbit.type.title2, Orbit.colors.primaryInk)
                    }
                })
            StatTile("download", "${received.size}", "Received", Modifier.weight(1f).height(170.dp), caption = Fmt.bytes(received.sumOf { it.info.size.toLong() }))
            StatTile("upload", "${sent.size}", "Sent", Modifier.weight(1f).height(170.dp), caption = Fmt.bytes(sent.sumOf { it.info.size.toLong() }))
            StatTile("check", null, "Auto-accept", Modifier.weight(1f).height(170.dp), caption = "Files from paired devices", topRight = {
                Toggle(model.settings.data.autoAcceptFiles, { v -> model.settings.update { it.copy(autoAcceptFiles = v) }; model.applyAutoAccept() })
            })
        }
        ListCard(Modifier.fillMaxSize()) {
            val list = model.sortedTransfers
            if (list.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState("transfers", "No transfers yet", "Drop files anywhere on Orbit to send them, or share from your phone.")
            } else LazyColumn {
                items(list, key = { it.id }) { t -> TransferRow(model, t) }
            }
        }
    }
}

@Composable
private fun TransferRow(model: AppModel, t: TransferItem) {
    val i = t.info
    val c = Orbit.colors
    val incoming = i.direction == TransferDirection.INCOMING
    val dir = if (incoming) "from" else "to"
    val sub = when (i.state) {
        TransferState.PENDING -> if (incoming) "${model.deviceName(i.deviceId)} wants to send this · ${Fmt.bytes(i.size)}" else "Waiting for ${model.deviceName(i.deviceId)}…"
        TransferState.IN_PROGRESS -> "${Fmt.bytes(i.bytesTransferred)} of ${Fmt.bytes(i.size)} · ${Fmt.speed(t.speed)} · $dir ${model.deviceName(i.deviceId)}"
        TransferState.COMPLETED -> "${Fmt.bytes(i.size)} · $dir ${model.deviceName(i.deviceId)} · ${Fmt.ago(t.finishedAt)}"
        TransferState.FAILED -> "Failed: ${i.error ?: "error"}"
        TransferState.CANCELLED -> "Cancelled"
        TransferState.REJECTED -> "Declined"
    }
    ListRow(
        i.name, subtitle = sub, modifier = Modifier.padding(vertical = 2.dp),
        leading = {
            if (t.isActive) ProgressRing(t.progress, size = 44.dp, stroke = 4.dp) { dev.orbit.desktop.ui.components.OIcon(if (incoming) "download" else "upload", c.ink, 18.dp) }
            else IconCircle(kindOf(t), tone = if (i.state == TransferState.COMPLETED) Tone.Sunken else Tone.Accent)
        },
        trailing = {
            when (i.state) {
                TransferState.PENDING -> if (incoming) {
                    PillButton("Accept", { model.acceptTransfer(i.id) }, height = 38.dp)
                    PillButton("Decline", { model.rejectTransfer(i.id) }, tone = Tone.Sunken, height = 38.dp)
                } else CircleButton("close", { model.cancelTransfer(i.id) }, size = 38.dp, tone = Tone.Sunken)
                TransferState.IN_PROGRESS -> {
                    Label("${(t.progress * 100).toInt()}%", Orbit.type.label, c.inkMuted)
                    CircleButton("close", { model.cancelTransfer(i.id) }, size = 38.dp, tone = Tone.Sunken)
                }
                TransferState.COMPLETED -> {
                    Pill(if (incoming) "Received" else "Sent", tone = Tone.Accent, height = 28.dp)
                    i.path?.let { p ->
                        CircleButton("open", { Os.openFile(p) }, size = 38.dp, tone = Tone.Sunken)
                        CircleButton("folder", { Os.reveal(p) }, size = 38.dp, tone = Tone.Sunken)
                    }
                }
                else -> Pill(if (i.state == TransferState.FAILED) "Failed" else "Stopped", tone = Tone.Sunken, height = 28.dp, textColor = if (i.state == TransferState.FAILED) c.danger else null)
            }
        },
    )
}

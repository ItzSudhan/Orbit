package dev.orbit.android.ui.screens

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.feature.ClipboardBridge
import dev.orbit.android.ui.Actions
import dev.orbit.android.ui.components.OrbitTextField
import dev.orbit.android.ui.components.peerNoun
import dev.orbit.android.ui.theme.Orbit
import dev.orbit.android.ui.theme.OrbitType
import org.json.JSONObject
import uniffi.orbit_core.DeviceInfo

/** Shared dispatcher for feature shortcuts (routes vs one-tap actions). */
fun runFeature(route: String, go: (String) -> Unit, onShare: () -> Unit) {
    val d = OrbitRepository.primary()
    when (route) {
        "ping" -> d?.let { Actions.ping(it) } ?: OrbitRepository.emit("No paired computer", true)
        "share" -> onShare()
        "screenshot" -> d?.let { if (OrbitRepository.send(it.id, "screen.capture")) OrbitRepository.emit("Capturing ${it.name}'s screen…") }
            ?: OrbitRepository.emit("No paired computer", true)
        "lock" -> d?.let { if (OrbitRepository.send(it.id, "system.power", JSONObject().put("action", "lock").toString())) OrbitRepository.emit("Locking ${it.name}") }
            ?: OrbitRepository.emit("No paired computer", true)
        else -> go(route)
    }
}

/** Starts QR pairing from a scanned or pasted `orbit://pair?d=…` URI. */
fun pairFromUri(uri: String): Boolean {
    val id = OrbitRepository.call("Pair from QR") { it.pairFromQr(uri.trim()) } ?: return false
    OrbitRepository.qrPairing.value = id
    return true
}

@Composable
fun ShareLinkDialog(d: DeviceInfo, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val clip = remember { ClipboardBridge.read(ctx)?.takeIf { Actions.looksLikeUrl(it) } ?: "" }
    var url by remember { mutableStateOf(clip) }
    val c = Orbit.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        title = { Text("Open a link on ${d.name}", style = OrbitType.title2, color = c.ink) },
        text = { OrbitTextField(url, { url = it }, placeholder = "https://…") },
        confirmButton = { TextButton({ onDismiss(); if (url.isNotBlank()) Actions.shareUrl(d, url) }) { Text("Open", color = c.primary, style = OrbitType.label) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel", color = c.inkMuted, style = OrbitType.label) } },
    )
}

/** Lets a horizontally scrolling row bleed past the parent's side padding. */
fun Modifier.bleed(h: Dp = 20.dp): Modifier = layout { m, cons ->
    val p = h.roundToPx()
    val placeable = m.measure(cons.copy(minWidth = cons.minWidth + 2 * p, maxWidth = cons.maxWidth + 2 * p))
    layout(placeable.width - 2 * p, placeable.height) { placeable.place(-p, 0) }
}

fun uptimeText(s: Long): String = if (s > 86400) "${s / 86400}d ${(s % 86400) / 3600}h" else "${s / 3600}h ${(s % 3600) / 60}m"

fun noPeer(d: DeviceInfo?) = "No ${peerNoun(d)} paired"

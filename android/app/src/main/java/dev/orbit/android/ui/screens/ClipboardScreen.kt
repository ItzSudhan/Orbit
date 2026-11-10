package dev.orbit.android.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.ClipDirection
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.feature.ClipboardBridge
import dev.orbit.android.ui.Actions
import dev.orbit.android.ui.Features
import dev.orbit.android.ui.MainActivity
import dev.orbit.android.ui.components.EmptyState
import dev.orbit.android.ui.components.GlassButton
import dev.orbit.android.ui.components.GlassCard
import dev.orbit.android.ui.components.GradientButton
import dev.orbit.android.ui.components.OrbitScreen
import dev.orbit.android.ui.components.SectionLabel
import dev.orbit.android.ui.relativeTime
import dev.orbit.android.ui.theme.OrbitColors
import kotlinx.coroutines.launch

@Composable
fun switchColors() = SwitchDefaults.colors(checkedTrackColor = OrbitColors.Accent, checkedThumbColor = androidx.compose.ui.graphics.Color.White)

@Composable
fun ClipboardScreen(back: () -> Unit) {
    val ctx = LocalContext.current
    val activity = ctx as? MainActivity
    val tick = activity?.focusTick?.value ?: 0
    val current = remember(tick) { ClipboardBridge.read(ctx) }
    val history by OrbitRepository.clipHistory.collectAsStateWithLifecycle()
    val settings by OrbitRepository.settingsState.collectAsStateWithLifecycle()
    val primary by OrbitRepository.primaryDevice.collectAsStateWithLifecycle()
    var compose by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    OrbitScreen("Clipboard", back, feature = Features.Clipboard, subtitle = "Copy on one, paste on the other") {
        GlassCard(Modifier.fillMaxWidth()) {
            Text("ON THIS PHONE", style = MaterialTheme.typography.labelSmall, color = OrbitColors.Sub)
            Spacer(Modifier.height(8.dp))
            Text(current ?: "Clipboard is empty", style = MaterialTheme.typography.bodyLarge, color = if (current == null) OrbitColors.Sub else OrbitColors.Ink, maxLines = 6, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(14.dp))
            GradientButton("Send to ${primary?.name ?: "Mac"}", Modifier.fillMaxWidth(), Icons.AutoMirrored.Rounded.Send, enabled = current != null && primary?.connected == true) {
                ClipboardBridge.send(ctx, current)?.let { OrbitRepository.emit("Clipboard sent to $it") }
            }
        }
        GlassCard(Modifier.fillMaxWidth()) {
            Text("SEND SOMETHING ELSE", style = MaterialTheme.typography.labelSmall, color = OrbitColors.Sub)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(compose, { compose = it }, Modifier.fillMaxWidth(), placeholder = { Text("Type text or a link…") }, colors = orbitFieldColors(), shape = MaterialTheme.shapes.large, minLines = 2)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassButton("As clipboard", Modifier.weight(1f), enabled = compose.isNotBlank()) { ClipboardBridge.send(ctx, compose); compose = "" }
                GlassButton(if (Actions.looksLikeUrl(compose)) "Open link" else "Share text", Modifier.weight(1f), enabled = compose.isNotBlank() && primary != null) {
                    primary?.let { d -> if (Actions.looksLikeUrl(compose)) Actions.shareUrl(d, compose) else Actions.shareText(d, compose) }; compose = ""
                }
            }
        }
        GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Auto-send copies", style = MaterialTheme.typography.titleSmall, color = OrbitColors.Ink)
                    Text("Android only lets Orbit read the clipboard while it's open. Use the Quick Settings tile or the notification button from anywhere.", style = MaterialTheme.typography.bodySmall, color = OrbitColors.Sub)
                }
                Switch(settings.clipboardAutoSend, { v -> scope.launch { OrbitRepository.settings.update { it.copy(clipboardAutoSend = v) } } }, colors = switchColors())
            }
        }
        SectionLabel("History")
        if (history.isEmpty()) EmptyState(Icons.Rounded.History, "Nothing yet", "Text you send or receive shows up here.")
        history.forEach { e ->
            GlassCard(Modifier.fillMaxWidth(), onClick = { ClipboardBridge.setFromRemote(ctx, e.text); OrbitRepository.emit("Copied") }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (e.direction == ClipDirection.SENT) Icons.AutoMirrored.Rounded.CallMade else Icons.AutoMirrored.Rounded.CallReceived, null,
                        tint = if (e.direction == ClipDirection.SENT) OrbitColors.Accent else OrbitColors.Teal, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text((if (e.direction == ClipDirection.SENT) "To " else "From ") + e.deviceName + " · " + relativeTime(e.time), style = MaterialTheme.typography.labelMedium, color = OrbitColors.Sub, modifier = Modifier.weight(1f))
                    Icon(Icons.Rounded.ContentCopy, null, tint = OrbitColors.Sub, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.height(6.dp))
                Text(e.text, color = OrbitColors.Ink, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}


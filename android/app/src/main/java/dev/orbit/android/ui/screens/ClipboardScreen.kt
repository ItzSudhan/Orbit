package dev.orbit.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallMade
import androidx.compose.material.icons.automirrored.outlined.CallReceived
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.Icon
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
import dev.orbit.android.ui.MainActivity
import dev.orbit.android.ui.components.EmptyState
import dev.orbit.android.ui.components.IconCircle
import dev.orbit.android.ui.components.ListRow
import dev.orbit.android.ui.components.OrbitCard
import dev.orbit.android.ui.components.OrbitLazyScreen
import dev.orbit.android.ui.components.OrbitSwitch
import dev.orbit.android.ui.components.OrbitTextField
import dev.orbit.android.ui.components.PrimaryButton
import dev.orbit.android.ui.components.SectionHeader
import dev.orbit.android.ui.components.StatusChip
import dev.orbit.android.ui.components.Tone
import dev.orbit.android.ui.components.groupedRow
import dev.orbit.android.ui.relativeTime
import dev.orbit.android.ui.theme.Orbit
import dev.orbit.android.ui.theme.OrbitShapes
import dev.orbit.android.ui.theme.OrbitType
import kotlinx.coroutines.launch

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
    val c = Orbit.colors

    OrbitLazyScreen("Clipboard", back, subtitle = "Copy on one, paste on the other", gap = 0.dp) {
        item(key = "current") {
            OrbitCard(Modifier.fillMaxWidth().padding(bottom = 12.dp), tone = Tone.Primary, radius = OrbitShapes.xl) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusChip("On this phone", Icons.Outlined.ContentPaste)
                }
                Spacer(Modifier.height(14.dp))
                Text(current ?: "Clipboard is empty", style = OrbitType.title2, maxLines = 5, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(16.dp))
                PrimaryButton(
                    "Send to ${primary?.name ?: "computer"}", { ClipboardBridge.send(ctx, current)?.let { OrbitRepository.emit("Clipboard sent to $it") } },
                    Modifier.fillMaxWidth(), Icons.AutoMirrored.Outlined.Send, tone = Tone.Raised, enabled = current != null && primary?.connected == true,
                )
            }
        }
        item(key = "compose") {
            OrbitCard(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                Text("Send something else", style = OrbitType.headline, color = c.ink)
                Spacer(Modifier.height(10.dp))
                OrbitTextField(compose, { compose = it }, placeholder = "Type text or a link…", singleLine = false, minLines = 2)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton("As clipboard", { ClipboardBridge.send(ctx, compose); compose = "" }, Modifier.weight(1f), Icons.Outlined.ContentCopy, tone = Tone.Sunken, enabled = compose.isNotBlank())
                    val url = Actions.looksLikeUrl(compose)
                    PrimaryButton(if (url) "Open link" else "Share text", {
                        primary?.let { d -> if (url) Actions.shareUrl(d, compose) else Actions.shareText(d, compose) }; compose = ""
                    }, Modifier.weight(1f), if (url) Icons.Outlined.Link else Icons.AutoMirrored.Outlined.Send, enabled = compose.isNotBlank() && primary != null)
                }
            }
        }
        item(key = "auto") {
            OrbitCard(Modifier.fillMaxWidth(), padding = androidx.compose.foundation.layout.PaddingValues(vertical = 4.dp)) {
                ListRow(
                    "Auto-send copies",
                    subtitle = "Android only lets Orbit read the clipboard while it's open. Use the Quick Settings tile or the notification button from anywhere.",
                    subtitleLines = 4,
                    trailing = { OrbitSwitch(settings.clipboardAutoSend, { v -> scope.launch { OrbitRepository.settings.update { it.copy(clipboardAutoSend = v) } } }) },
                )
            }
        }
        item(key = "h") { SectionHeader("History", Modifier.padding(top = 12.dp, bottom = 12.dp)) }
        if (history.isEmpty()) item(key = "empty") { EmptyState(Icons.Outlined.History, "Nothing yet", "Text you send or receive shows up here.") }
        itemsIndexed(history, key = { _, e -> "${e.time}-${e.text.hashCode()}" }) { i, e ->
            Column(Modifier.fillMaxWidth().groupedRow(i, history.lastIndex, c.surface)) {
                val sent = e.direction == ClipDirection.SENT
                ListRow(
                    e.text, subtitle = (if (sent) "To " else "From ") + e.deviceName + " · " + relativeTime(e.time), divider = i > 0,
                    onClick = { ClipboardBridge.setFromRemote(ctx, e.text); OrbitRepository.emit("Copied") },
                    leading = { IconCircle(if (sent) Icons.AutoMirrored.Outlined.CallMade else Icons.AutoMirrored.Outlined.CallReceived, filled = !sent) },
                    trailing = { Icon(Icons.Outlined.ContentCopy, "Copy", tint = c.inkMuted, modifier = Modifier.padding(4.dp)) },
                )
            }
        }
    }
}

package dev.orbit.desktop.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.model.Fmt
import dev.orbit.desktop.ui.NeedsDevice
import dev.orbit.desktop.ui.can
import dev.orbit.desktop.ui.components.Avatar
import dev.orbit.desktop.ui.components.CircleButton
import dev.orbit.desktop.ui.components.EmptyState
import dev.orbit.desktop.ui.components.Label
import dev.orbit.desktop.ui.components.ListCard
import dev.orbit.desktop.ui.components.ListRow
import dev.orbit.desktop.ui.components.OrbitCard
import dev.orbit.desktop.ui.components.PillButton
import dev.orbit.desktop.ui.components.PillField
import dev.orbit.desktop.ui.components.Tone
import dev.orbit.desktop.ui.components.TopBar
import dev.orbit.desktop.ui.theme.Orbit
import dev.orbit.desktop.ui.theme.Radii
import dev.orbit.desktop.ui.theme.Space

@Composable
fun MessagesScreen(model: AppModel) {
    val d = model.primaryDevice
    if (d == null || (!d.connected && model.messages.conversations.isEmpty())) { NeedsDevice(model, "messages"); return }
    val msgs = model.messages
    LaunchedEffect(d.id, d.connected) { if (d.connected) msgs.load(d.id) }
    var filter by remember { mutableStateOf("") }
    var composing by remember { mutableStateOf(false) }
    ScreenFrame(scroll = false) {
        TopBar("Messages", "SMS on ${d.name}" + if (!d.can("sms")) " · not supported" else "") {
            CircleButton("refresh", { msgs.load(d.id, force = true) }, enabled = d.connected)
            PillButton("New message", { composing = true; msgs.selected = null }, icon = "edit", enabled = d.connected)
        }
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
            Column(Modifier.width(380.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PillField(filter, { filter = it }, "Search conversations", Modifier.fillMaxWidth(), icon = "search")
                ListCard(Modifier.weight(1f).fillMaxWidth()) {
                    val list = msgs.conversations.filter { filter.isBlank() || msgs.displayName(it).contains(filter, true) || it.snippet.contains(filter, true) }
                    if (list.isEmpty()) {
                        EmptyState("messages", if (msgs.loadingList) "Loading…" else "No conversations", if (msgs.loadingList) "Fetching from ${d.name}" else "Messages on ${d.name} show up here.")
                    }
                    LazyColumn {
                        items(list, key = { it.threadId }) { c ->
                            val name = msgs.displayName(c)
                            ListRow(
                                name, subtitle = c.snippet, selected = msgs.selected == c.threadId,
                                onClick = { composing = false; msgs.open(d.id, c.threadId) },
                                leading = { Avatar(name, 44.dp, msgs.contactFor(c.address)?.photo) },
                                trailing = {
                                    Column(horizontalAlignment = Alignment.End) {
                                        Label(Fmt.clock(c.time), Orbit.type.caption, Orbit.colors.inkMuted)
                                        if (c.unread > 0) {
                                            Spacer(Modifier.height(4.dp))
                                            Box(Modifier.size(20.dp).clip(CircleShape).background(Orbit.colors.primary), contentAlignment = Alignment.Center) {
                                                Label("${c.unread}", Orbit.type.caption, Color.White)
                                            }
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
            Thread(model, d.id, composing, Modifier.weight(1f).fillMaxHeight()) { composing = false }
        }
    }
}

@Composable
private fun Thread(model: AppModel, deviceId: String, composing: Boolean, modifier: Modifier, onSent: () -> Unit) {
    val msgs = model.messages
    val conv = msgs.conversations.firstOrNull { it.threadId == msgs.selected }
    var to by remember { mutableStateOf("") }
    var text by remember(msgs.selected) { mutableStateOf("") }
    val c = Orbit.colors
    OrbitCard(modifier, radius = Radii.xl, padding = PaddingValues(0.dp)) {
        if (conv == null && !composing) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState("messages", "Pick a conversation", "Read and reply to texts from your PC.")
            }
            return@OrbitCard
        }
        // header
        Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            if (conv != null) {
                val name = msgs.displayName(conv)
                Avatar(name, 48.dp, msgs.contactFor(conv.address)?.photo)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Label(name, Orbit.type.title2, maxLines = 1)
                    Label(conv.address, Orbit.type.caption, c.inkMuted)
                }
            } else {
                Label("To", Orbit.type.headline)
                Spacer(Modifier.width(12.dp))
                PillField(to, { to = it }, "Phone number or contact name", Modifier.weight(1f), tone = Tone.Sunken, height = 46.dp)
            }
        }
        val thread = conv?.let { msgs.threads[it.threadId] }.orEmpty()
        val state = rememberLazyListState()
        LaunchedEffect(thread.size) { if (thread.isNotEmpty()) state.scrollToItem(thread.size - 1) }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp)) {
            LazyColumn(state = state, verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                items(thread, key = { it.id }) { m ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.outgoing) Arrangement.End else Arrangement.Start) {
                        Column(horizontalAlignment = if (m.outgoing) Alignment.End else Alignment.Start) {
                            Box(
                                Modifier.widthIn(max = 460.dp)
                                    .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = if (m.outgoing) 22.dp else 6.dp, bottomEnd = if (m.outgoing) 6.dp else 22.dp))
                                    .background(if (m.outgoing) c.primary else c.surfaceSunken).padding(horizontal = 16.dp, vertical = 11.dp),
                            ) { Label(m.body, Orbit.type.body, if (m.outgoing) Color.White else c.ink) }
                            Label(
                                (if (m.failed) "Failed · " else if (m.pending) "Sending… · " else "") + Fmt.clock(m.time),
                                Orbit.type.caption, if (m.failed) c.danger else c.inkMuted, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            fun send() {
                val body = text.trim()
                if (body.isEmpty()) return
                if (conv != null) msgs.send(deviceId, conv.address, body, conv.threadId)
                else if (to.isNotBlank()) {
                    val addr = msgs.contacts.firstOrNull { it.name.equals(to.trim(), true) }?.numbers?.firstOrNull() ?: to.trim()
                    msgs.send(deviceId, addr, body, null); to = ""; onSent()
                }
                text = ""
            }
            PillField(text, { text = it }, "Text message", Modifier.weight(1f), tone = Tone.Sunken, height = 52.dp, onSubmit = { send() })
            Spacer(Modifier.width(10.dp))
            CircleButton("send", { send() }, size = 52.dp, tone = Tone.Primary, enabled = text.isNotBlank())
        }
    }
}

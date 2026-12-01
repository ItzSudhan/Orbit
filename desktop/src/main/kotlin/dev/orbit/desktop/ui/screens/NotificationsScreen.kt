package dev.orbit.desktop.ui.screens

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.model.Fmt
import dev.orbit.desktop.model.PhoneNotification
import dev.orbit.desktop.ui.components.Avatar
import dev.orbit.desktop.ui.components.CircleButton
import dev.orbit.desktop.ui.components.EmptyState
import dev.orbit.desktop.ui.components.Hairline
import dev.orbit.desktop.ui.components.Label
import dev.orbit.desktop.ui.components.ListCard
import dev.orbit.desktop.ui.components.OrbitCard
import dev.orbit.desktop.ui.components.Pill
import dev.orbit.desktop.ui.components.PillButton
import dev.orbit.desktop.ui.components.PillField
import dev.orbit.desktop.ui.components.SettingRow
import dev.orbit.desktop.ui.components.StatTile
import dev.orbit.desktop.ui.components.Toggle
import dev.orbit.desktop.ui.components.Tone
import dev.orbit.desktop.ui.components.TopBar
import dev.orbit.desktop.ui.components.rememberImage
import dev.orbit.desktop.ui.theme.Orbit
import dev.orbit.desktop.ui.theme.Space

@Composable
fun NotificationsScreen(model: AppModel) {
    LaunchedEffect(Unit) { model.unreadNotifications = 0 }
    var filter by remember { mutableStateOf<String?>(null) }
    ScreenFrame(scroll = false) {
        TopBar("Notifications", "${model.notifications.size} from your phone") {
            PillButton("Clear all", { model.clearNotifications() }, icon = "delete", tone = Tone.Raised, enabled = model.notifications.isNotEmpty())
        }
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
            ListCard(Modifier.weight(1f).fillMaxHeight()) {
                val list = model.notifications.filter { filter == null || it.appName == filter }
                if (list.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        EmptyState("bell", "All caught up", "Notifications from your phone appear here and as Windows toasts. Reply right from the PC.")
                    }
                } else LazyColumn {
                    items(list, key = { it.key }) { n -> NotificationRow(model, n) }
                }
            }
            Column(Modifier.width(340.dp).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                StatTile("bell", "${model.notifications.size}", "Mirrored", Modifier.fillMaxWidth().height(150.dp), caption = "Newest ${model.notifications.firstOrNull()?.let { Fmt.ago(it.time) } ?: "–"}", tone = Tone.Primary)
                OrbitCard(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
                    Label("Apps", Orbit.type.headline, modifier = Modifier.padding(start = 6.dp, bottom = 8.dp))
                    val apps = model.notifications.groupingBy { it.appName }.eachCount().entries.sortedByDescending { it.value }
                    Pill("All", tone = if (filter == null) Tone.Primary else Tone.Sunken, onClick = { filter = null })
                    apps.forEach { (app, n) ->
                        Spacer(Modifier.height(6.dp))
                        Pill("$app · $n", tone = if (filter == app) Tone.Primary else Tone.Sunken, onClick = { filter = if (filter == app) null else app })
                    }
                }
                ListCard(Modifier.fillMaxWidth()) {
                    val s = model.settings.data
                    SettingRow("bell", "Show as Windows toasts", "Mirror new phone notifications") {
                        Toggle(s.notificationMirroring, { v -> model.settings.update { it.copy(notificationMirroring = v) } })
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationRow(model: AppModel, n: PhoneNotification) {
    var replying by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    val c = Orbit.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Avatar(n.appName, 44.dp, rememberImage(n.iconPng))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label(n.appName, Orbit.type.caption, c.inkMuted)
                    Label(" · ${Fmt.ago(n.time)} · ${model.deviceName(n.deviceId)}", Orbit.type.caption, c.inkFaint, maxLines = 1)
                }
                if (n.title.isNotBlank()) Label(n.title, Orbit.type.headline, maxLines = 1)
                if (n.text.isNotBlank()) Label(n.text, Orbit.type.body, c.ink.copy(alpha = 0.8f), maxLines = 3)
                if (n.replyable || n.actions.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (n.replyable) Pill("Reply", tone = if (replying) Tone.Primary else Tone.Sunken, icon = "reply", onClick = { replying = !replying })
                        n.actions.take(3).forEach { a -> Pill(a, tone = Tone.Sunken, onClick = { model.notificationAction(n, a) }) }
                    }
                }
                if (replying) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PillField(text, { text = it }, "Reply to ${n.title.ifBlank { n.appName }}", Modifier.weight(1f), tone = Tone.Sunken, height = 46.dp, onSubmit = {
                            model.reply(n, text); text = ""; replying = false
                        })
                        Spacer(Modifier.width(8.dp))
                        CircleButton("send", { model.reply(n, text); text = ""; replying = false }, size = 46.dp, tone = Tone.Primary, enabled = text.isNotBlank())
                    }
                }
            }
            if (n.dismissable) CircleButton("close", { model.dismissNotification(n) }, size = 36.dp, tone = Tone.Sunken)
        }
        Spacer(Modifier.height(12.dp))
        Hairline(Modifier.padding(start = 58.dp))
    }
}

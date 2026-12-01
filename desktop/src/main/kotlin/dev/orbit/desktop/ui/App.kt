package dev.orbit.desktop.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.DragData
import androidx.compose.ui.draganddrop.dragData
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.model.Section
import dev.orbit.desktop.ui.components.CircleButton
import dev.orbit.desktop.ui.components.Label
import dev.orbit.desktop.ui.components.Tone
import dev.orbit.desktop.ui.components.pressable
import dev.orbit.desktop.ui.screens.CommandsScreen
import dev.orbit.desktop.ui.screens.DevicesScreen
import dev.orbit.desktop.ui.screens.FilesScreen
import dev.orbit.desktop.ui.screens.HomeScreen
import dev.orbit.desktop.ui.screens.MediaScreen
import dev.orbit.desktop.ui.screens.MessagesScreen
import dev.orbit.desktop.ui.screens.NotificationsScreen
import dev.orbit.desktop.ui.screens.PhoneScreen
import dev.orbit.desktop.ui.screens.SettingsScreen
import dev.orbit.desktop.ui.screens.TransfersScreen
import dev.orbit.desktop.ui.theme.Orbit
import dev.orbit.desktop.ui.theme.OrbitTheme
import java.io.File
import java.net.URI

/** Root of the window: Sidebar + the current screen + overlays (toasts, pairing, countdown…). */
@Composable
fun OrbitApp(model: AppModel, dark: Boolean) {
    OrbitTheme(dark) {
        val c = Orbit.colors
        Row(Modifier.fillMaxSize().background(c.canvas)) {
            Sidebar(model)
            Box(Modifier.weight(1f).fillMaxHeight().fileDrop(model)) {
                AnimatedContent(
                    targetState = model.section,
                    transitionSpec = {
                        (fadeIn(tween(220)) + slideInVertically(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)) { 12 })
                            .togetherWith(fadeOut(tween(120)))
                    },
                    modifier = Modifier.fillMaxSize(),
                ) { s ->
                    when (s) {
                        Section.Home -> HomeScreen(model)
                        Section.Devices -> DevicesScreen(model)
                        Section.Messages -> MessagesScreen(model)
                        Section.Files -> FilesScreen(model)
                        Section.Phone -> PhoneScreen(model)
                        Section.Notifications -> NotificationsScreen(model)
                        Section.Media -> MediaScreen(model)
                        Section.Transfers -> TransfersScreen(model)
                        Section.Commands -> CommandsScreen(model)
                        Section.Settings -> SettingsScreen(model)
                    }
                }
                Overlays(model)
            }
        }
    }
}

/** Dropping files anywhere on the content sends them to the active device. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Modifier.fileDrop(model: AppModel): Modifier {
    var hovering by remember { mutableStateOf(false) }
    val target = remember(model) {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) { hovering = true }
            override fun onExited(event: DragAndDropEvent) { hovering = false }
            override fun onEnded(event: DragAndDropEvent) { hovering = false }
            override fun onDrop(event: DragAndDropEvent): Boolean {
                hovering = false
                val data = event.dragData() as? DragData.FilesList ?: return false
                val files = data.readFiles().mapNotNull { runCatching { File(URI(it)) }.getOrNull() }
                val d = model.primaryDevice
                if (d == null || !d.connected) {
                    model.toast("offline", "No phone connected", "Connect a device to send files", dev.orbit.desktop.model.Tint.Warning)
                    return true
                }
                if (model.section == Section.Files && model.files.path.isNotEmpty()) model.files.upload(d.id, files) else model.sendFiles(files, d.id)
                return true
            }
        }
    }
    val c = Orbit.colors
    return this
        .dragAndDropTarget(shouldStartDragAndDrop = { it.dragData() is DragData.FilesList }, target = target)
        .then(if (hovering) Modifier.padding(6.dp).border(2.dp, c.primary, RoundedCornerShape(28.dp)) else Modifier)
}

@Composable
private fun Sidebar(model: AppModel) {
    val c = Orbit.colors
    Column(
        Modifier.width(96.dp).fillMaxHeight().padding(top = 22.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        dev.orbit.desktop.ui.components.BrandMark(Modifier.size(58.dp).pressable({ model.navigate(Section.Home) }, RoundedCornerShape(16.dp)))
        Spacer(Modifier.height(18.dp))
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            (Section.sidebar + Section.Settings).forEach { s ->
                val badge = when (s) {
                    Section.Notifications -> model.unreadNotifications
                    Section.Messages -> model.messages.unreadTotal
                    Section.Transfers -> model.activeTransfers.size
                    else -> 0
                }
                SidebarItem(s, model.section == s, badge) { model.navigate(s) }
            }
        }
        Spacer(Modifier.height(8.dp))
        val n = model.connectedPaired.size
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (!model.nodeRunning) c.danger else if (n > 0) c.success else c.inkFaint))
        Spacer(Modifier.height(4.dp))
        Label(if (!model.nodeRunning) "off" else "$n", Orbit.type.caption, c.inkMuted)
    }
}

@Composable
private fun SidebarItem(s: Section, selected: Boolean, badge: Int, onClick: () -> Unit) {
    val c = Orbit.colors
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(80.dp).pressable(onClick)) {
        CircleButton(s.icon, onClick, size = 48.dp, tone = if (selected) Tone.Primary else Tone.Raised, badge = badge.takeIf { it > 0 })
        Spacer(Modifier.height(3.dp))
        Label(s.title, Orbit.type.caption.copy(fontSize = 11.sp), if (selected) c.ink else c.inkMuted, maxLines = 1, align = TextAlign.Center)
    }
}

/** Big centred caption used when a screen needs a connected device. */
@Composable
fun NeedsDevice(model: AppModel, what: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        dev.orbit.desktop.ui.components.EmptyState(
            "phone", "No phone connected",
            "Connect a paired phone to use $what. Make sure Orbit is running on it and both devices share a network, Tailscale or the relay.",
            Modifier.width(520.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                dev.orbit.desktop.ui.components.PillButton("Pair a device", { model.openQR() }, icon = "qr")
                dev.orbit.desktop.ui.components.PillButton("Devices", { model.navigate(Section.Devices) }, icon = "devices", tone = Tone.Raised)
            }
        }
    }
}

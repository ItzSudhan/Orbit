package dev.orbit.desktop.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.model.Net
import dev.orbit.desktop.model.SettingsData
import dev.orbit.desktop.platform.Autostart
import dev.orbit.desktop.platform.FilePicker
import dev.orbit.desktop.platform.Os
import dev.orbit.desktop.ui.components.CircleButton
import dev.orbit.desktop.ui.components.InfoLine
import dev.orbit.desktop.ui.components.Label
import dev.orbit.desktop.ui.components.ListCard
import dev.orbit.desktop.ui.components.OrbitCard
import dev.orbit.desktop.ui.components.Pill
import dev.orbit.desktop.ui.components.PillButton
import dev.orbit.desktop.ui.components.PillField
import dev.orbit.desktop.ui.components.SectionTitle
import dev.orbit.desktop.ui.components.SegmentPill
import dev.orbit.desktop.ui.components.SettingRow
import dev.orbit.desktop.ui.components.Toggle
import dev.orbit.desktop.ui.components.Tone
import dev.orbit.desktop.ui.components.TopBar
import dev.orbit.desktop.ui.theme.Orbit
import dev.orbit.desktop.ui.theme.Radii
import dev.orbit.desktop.ui.theme.Space

@Composable
fun SettingsScreen(model: AppModel) {
    ScreenFrame(maxWidth = 1320.dp) {
        TopBar("Settings", "Orbit ${AppModel.APP_VERSION} · ${if (Os.isWindows) "Windows" else System.getProperty("os.name")}")
        Row(horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                ThisPc(model)
                Features(model)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                dev.orbit.desktop.ui.UpdatesSection(model)
                Connection(model)
                FilesCard(model)
                About(model)
            }
        }
    }
}

@Composable
private fun SToggle(model: AppModel, get: (SettingsData) -> Boolean, set: SettingsData.(Boolean) -> SettingsData, after: () -> Unit = {}) {
    Toggle(get(model.settings.data), { v -> model.settings.update { it.set(v) }; after() })
}

@Composable
private fun ThisPc(model: AppModel) {
    var name by remember { mutableStateOf(model.settings.data.deviceName) }
    var autostart by remember { mutableStateOf(Autostart.isEnabled()) }
    OrbitCard(Modifier.fillMaxWidth(), radius = Radii.xl) {
        SectionTitle("This PC")
        Label("Device name", Orbit.type.label, Orbit.colors.inkMuted)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            PillField(name, { name = it }, "My PC", Modifier.weight(1f), tone = Tone.Sunken, onSubmit = {
                model.settings.update { it.copy(deviceName = name.trim()) }; model.applyDeviceName()
            })
            Spacer(Modifier.width(8.dp))
            PillButton("Rename", { model.settings.update { it.copy(deviceName = name.trim()) }; model.applyDeviceName() }, enabled = name.isNotBlank() && name.trim() != model.settings.data.deviceName)
        }
        Spacer(Modifier.height(18.dp))
        Label("Appearance", Orbit.type.label, Orbit.colors.inkMuted)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("system" to "System", "light" to "Light", "dark" to "Dark").forEach { (k, l) ->
                SegmentPill(null, l, model.settings.data.appearance == k, { model.settings.update { it.copy(appearance = k) } }, Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(12.dp))
        SettingRow("rocket", "Start with Windows", if (Autostart.supported) "Launch minimised to the tray when you sign in" else "Available in the installed Windows app") {
            Toggle(autostart, { v -> if (Autostart.setEnabled(v)) autostart = Autostart.isEnabled() }, enabled = Autostart.supported)
        }
        SettingRow("close", "Close to tray", "Keep Orbit linked in the background when the window closes") {
            SToggle(model, { it.closeToTray }, { copy(closeToTray = it) })
        }
    }
}

@Composable
private fun Features(model: AppModel) {
    ListCard(Modifier.fillMaxWidth()) {
        SectionTitle("Features", Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
        SettingRow("clipboard", "Clipboard sync", "Share copied text both ways") { SToggle(model, { it.clipboardSync }, { copy(clipboardSync = it) }) { model.clipboard.setActive(model.connectedPaired.isNotEmpty()) } }
        SettingRow("bell", "Notification toasts", "Show phone notifications on this PC") { SToggle(model, { it.notificationMirroring }, { copy(notificationMirroring = it) }) }
        SettingRow("mouse", "Remote input", "Let the phone move the mouse and type") { SToggle(model, { it.remoteInput }, { copy(remoteInput = it) }) }
        SettingRow("media", "Share PC media", "Show and control what's playing here") { SToggle(model, { it.sharePcMedia }, { copy(sharePcMedia = it) }) }
        SettingRow("link", "Open shared links", "Open URLs sent from the phone in the browser") { SToggle(model, { it.openSharedUrls }, { copy(openSharedUrls = it) }) }
        SettingRow("folder", "File browsing", "Let the phone browse this PC's folders") { SToggle(model, { it.allowFileBrowsing }, { copy(allowFileBrowsing = it) }) }
        SettingRow("screen", "Screen sharing", "Let the phone view and control this screen") { SToggle(model, { it.allowScreenSharing }, { copy(allowScreenSharing = it) }) }
        SettingRow("power", "Power control", "Shutdown, restart and sign-out from the phone") { SToggle(model, { it.allowPowerControl }, { copy(allowPowerControl = it) }) }
        SettingRow("call", "Pause media on calls", "Pause PC audio when the phone rings") { SToggle(model, { it.pauseMediaOnCall }, { copy(pauseMediaOnCall = it) }) }
    }
}

@Composable
private fun Connection(model: AppModel) {
    var relay by remember { mutableStateOf(model.settings.data.relayUrl) }
    val c = Orbit.colors
    OrbitCard(Modifier.fillMaxWidth(), radius = Radii.xl) {
        SectionTitle("Connection") {
            Pill(if (model.nodeRunning) "Online" else "Offline", tone = if (model.nodeRunning) Tone.Accent else Tone.Sunken, dotColor = if (model.nodeRunning) c.success else c.danger, height = 30.dp)
        }
        Label("Relay URL", Orbit.type.label, c.inkMuted)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            PillField(relay, { relay = it }, "wss://your-relay.workers.dev", Modifier.weight(1f), tone = Tone.Sunken, onSubmit = {
                model.settings.update { it.copy(relayUrl = relay.trim()) }; model.applyRelay()
            })
            Spacer(Modifier.width(8.dp))
            PillButton("Save", { model.settings.update { it.copy(relayUrl = relay.trim()) }; model.applyRelay() }, enabled = relay.trim() != model.settings.data.relayUrl)
        }
        Label("Used when the phone isn't on the same network or Tailscale. Traffic stays end-to-end encrypted.", Orbit.type.caption, c.inkMuted, modifier = Modifier.padding(top = 6.dp, start = 6.dp))
        Spacer(Modifier.height(16.dp))
        Label("Transports", Orbit.type.label, c.inkMuted)
        Spacer(Modifier.height(4.dp))
        val lan = model.localAddresses.filter { !Net.isTailscale(it) }
        val ts = model.localAddresses.filter { Net.isTailscale(it) }
        InfoLine("Wi-Fi / LAN", if (model.nodeRunning) (lan.joinToString(", ").ifEmpty { "No address" }) else "Off")
        InfoLine("Tailscale", ts.joinToString(", ").ifEmpty { "Not detected" })
        InfoLine("Relay", model.settings.data.relayUrl.ifBlank { "Not configured" })
        InfoLine("Bluetooth", if (Os.isWindows) "Not supported on Windows" else "Not supported in this app")
        InfoLine("Port", model.listenPort?.toString() ?: "–")
        model.nodeError?.let { InfoLine("Error", it) }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("Restart Orbit core", { model.restartNode() }, icon = "restart", tone = Tone.Sunken, height = 40.dp)
            PillButton("Pair a device", { model.openQR() }, icon = "qr", tone = Tone.Sunken, height = 40.dp)
        }
    }
}

@Composable
private fun FilesCard(model: AppModel) {
    val s = model.settings.data
    OrbitCard(Modifier.fillMaxWidth()) {
        SectionTitle("Received files")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label("Save to", Orbit.type.label, Orbit.colors.inkMuted)
                Label(s.downloadDir, Orbit.type.body, maxLines = 2)
            }
            CircleButton("folder", { java.io.File(s.downloadDir).mkdirs(); Os.openFile(s.downloadDir) }, size = 42.dp, tone = Tone.Sunken)
            Spacer(Modifier.width(8.dp))
            PillButton("Change", {
                FilePicker.pickFolder("Save received files to", s.downloadDir)?.let { dir -> model.settings.update { it.copy(downloadDir = dir.path) }; if (!model.demo) model.restartNode() }
            }, tone = Tone.Sunken, height = 42.dp)
        }
        Spacer(Modifier.height(8.dp))
        SettingRow("download", "Accept files automatically", "From paired devices only") {
            Toggle(s.autoAcceptFiles, { v -> model.settings.update { it.copy(autoAcceptFiles = v) }; model.applyAutoAccept() })
        }
    }
}

@Composable
private fun About(model: AppModel) {
    OrbitCard(Modifier.fillMaxWidth(), padding = PaddingValues(22.dp)) {
        SectionTitle("About")
        InfoLine("App", "Orbit ${AppModel.APP_VERSION}")
        InfoLine("Core", model.coreVersion.ifBlank { "–" })
        InfoLine("Device ID", model.selfId.chunked(4).take(8).joinToString(" ").ifEmpty { "–" })
        InfoLine("Data", Os.dataDir.path)
        Spacer(Modifier.height(10.dp))
        PillButton("Open data folder", { Os.dataDir.mkdirs(); Os.openFile(Os.dataDir.path) }, icon = "folder", tone = Tone.Sunken, height = 40.dp)
    }
}

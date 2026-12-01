package dev.orbit.desktop.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.model.Fmt
import dev.orbit.desktop.model.Section
import dev.orbit.desktop.model.label
import dev.orbit.desktop.model.linkLabel
import dev.orbit.desktop.platform.Os
import dev.orbit.desktop.ui.batteryLine
import dev.orbit.desktop.ui.can
import dev.orbit.desktop.ui.components.BatteryTile
import dev.orbit.desktop.ui.components.CircleButton
import dev.orbit.desktop.ui.components.DeviceIllustration
import dev.orbit.desktop.ui.components.Divider
import dev.orbit.desktop.ui.components.EmptyState
import dev.orbit.desktop.ui.components.IconCircle
import dev.orbit.desktop.ui.components.InfoLine
import dev.orbit.desktop.ui.components.Label
import dev.orbit.desktop.ui.components.LinkTile
import dev.orbit.desktop.ui.components.ListCard
import dev.orbit.desktop.ui.components.ListRow
import dev.orbit.desktop.ui.components.OrbitCard
import dev.orbit.desktop.ui.components.PhoneControls
import dev.orbit.desktop.ui.components.Pill
import dev.orbit.desktop.ui.components.PillButton
import dev.orbit.desktop.ui.components.PillField
import dev.orbit.desktop.ui.components.SectionTitle
import dev.orbit.desktop.ui.components.SignalTile
import dev.orbit.desktop.ui.components.StatTile
import dev.orbit.desktop.ui.components.Tone
import dev.orbit.desktop.ui.components.TopBar
import dev.orbit.desktop.ui.isHandheld
import dev.orbit.desktop.ui.platformLabel
import dev.orbit.desktop.ui.statusLine
import dev.orbit.desktop.ui.theme.Orbit
import dev.orbit.desktop.ui.theme.Radii
import dev.orbit.desktop.ui.theme.Space
import uniffi.orbit_core.DeviceInfo

@Composable
fun DevicesScreen(model: AppModel) {
    ScreenFrame(scroll = false) {
        TopBar("Devices", "${model.pairedDevices.size} paired · ${model.nearbyUnpaired.size} nearby") {
            PillButton("Pair a device", { model.openQR() }, icon = "qr")
        }
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
            DeviceList(model, Modifier.width(360.dp).fillMaxHeight())
            Box(Modifier.weight(1f).fillMaxHeight()) {
                val d = model.selectedDevice
                if (d == null) {
                    OrbitCard(Modifier.fillMaxSize()) {
                        EmptyState("devices", "No device selected", "Pick a device on the left, or pair a new one with the QR code.")
                    }
                } else DeviceDetail(model, d)
            }
        }
    }
}

@Composable
private fun DeviceList(model: AppModel, modifier: Modifier) {
    var address by remember { mutableStateOf("") }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.gap)) {
        ListCard(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val paired = model.pairedDevices
                val nearby = model.nearbyUnpaired
                Label("Paired", Orbit.type.label, Orbit.colors.inkMuted, modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 4.dp))
                if (paired.isEmpty()) Label("No paired devices yet", Orbit.type.body, Orbit.colors.inkMuted, modifier = Modifier.padding(12.dp))
                paired.forEachIndexed { i, d ->
                    if (i > 0) Divider()
                    DeviceRow(model, d)
                }
                Spacer(Modifier.height(12.dp))
                Label("Nearby", Orbit.type.label, Orbit.colors.inkMuted, modifier = Modifier.padding(start = 12.dp, bottom = 4.dp))
                if (nearby.isEmpty()) Label("Looking for Orbit devices on your networks…", Orbit.type.body, Orbit.colors.inkMuted, modifier = Modifier.padding(12.dp))
                nearby.forEachIndexed { i, d ->
                    if (i > 0) Divider()
                    DeviceRow(model, d)
                }
            }
        }
        OrbitCard(Modifier.fillMaxWidth(), padding = PaddingValues(18.dp)) {
            Label("Connect by address", Orbit.type.headline)
            Label("LAN or Tailscale IP; port 47820 is assumed.", Orbit.type.caption, Orbit.colors.inkMuted)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                PillField(address, { address = it }, "100.101.2.3", Modifier.weight(1f), tone = Tone.Sunken, height = 44.dp, onSubmit = { model.connect(address); address = "" })
                Spacer(Modifier.width(8.dp))
                CircleButton("send", { model.connect(address); address = "" }, size = 44.dp, tone = Tone.Primary, enabled = address.isNotBlank())
            }
            if (Os.isWindows) {
                Spacer(Modifier.height(8.dp))
                Label("Bluetooth links aren't available on Windows; use Wi-Fi, Tailscale or the relay.", Orbit.type.caption, Orbit.colors.inkMuted)
            }
        }
    }
}

@Composable
private fun DeviceRow(model: AppModel, d: DeviceInfo) {
    val c = Orbit.colors
    ListRow(
        d.name,
        subtitle = d.statusLine(),
        selected = model.selectedDeviceId == d.id,
        onClick = { model.selectedDeviceId = d.id },
        leading = {
            Box {
                IconCircle(if (d.isHandheld) "phone" else "laptop", tone = if (d.connected) Tone.Primary else Tone.Sunken)
                if (d.paired) Box(
                    Modifier.align(Alignment.BottomEnd).size(12.dp).clip(CircleShape).background(c.surface).padding(2.dp)
                        .clip(CircleShape).background(if (d.connected) c.success else c.inkFaint),
                )
            }
        },
        trailing = { d.battery?.let { Label("${it.level}%", Orbit.type.label, c.inkMuted) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeviceDetail(model: AppModel, d: DeviceInfo) {
    val c = Orbit.colors
    val on = d.paired && d.connected
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
        // Identity card
        OrbitCard(Modifier.fillMaxWidth(), radius = Radii.xl, padding = PaddingValues(22.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(84.dp).clip(CircleShape).background(c.primary), contentAlignment = Alignment.Center) {
                    DeviceIllustration(d.deviceType, Modifier.size(70.dp))
                }
                Spacer(Modifier.width(18.dp))
                Column(Modifier.weight(1f)) {
                    Label(d.name, Orbit.type.title1, maxLines = 1)
                    Label(d.statusLine(), Orbit.type.body, c.inkMuted, maxLines = 1)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (on) Pill(d.linkLabel() ?: "Online", tone = Tone.Accent, height = 30.dp, dotColor = c.success)
                        else Pill(if (d.paired) "Offline" else "Not paired", tone = Tone.Sunken, height = 30.dp)
                        d.appVersion?.let { Pill("Orbit $it", tone = Tone.Sunken, height = 30.dp) }
                        Pill(d.platformLabel, tone = Tone.Sunken, height = 30.dp)
                    }
                }
                if (d.paired) {
                    CircleButton("ping", { model.ping(d.id) }, size = 50.dp, enabled = on)
                    Spacer(Modifier.width(10.dp))
                    PillButton("Unpair", { model.unpair(d.id) }, icon = "unlink", tone = Tone.Sunken, height = 50.dp)
                } else {
                    val busy = d.id in model.pairingInFlight
                    PillButton(if (busy) "Waiting…" else "Pair", { model.requestPairing(d.id) }, icon = "link", enabled = !busy, height = 50.dp)
                }
            }
            if (d.identityMismatch) {
                Spacer(Modifier.height(14.dp))
                OrbitCard(tone = Tone.Accent, padding = PaddingValues(14.dp)) {
                    Label("This device presented a different key than when you paired. The link is blocked. Unpair and pair again if you reinstalled Orbit.", Orbit.type.body, c.accentInk)
                }
            }
        }
        if (!d.paired) {
            OrbitCard(Modifier.fillMaxWidth()) {
                EmptyState("link", "Pair to start", "Pairing compares a 6-digit code on both screens, then everything between ${d.name} and this PC is end-to-end encrypted.")
            }
            return@Column
        }
        // Capability bento
        val tileH = 178.dp
        Row(horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
            BatteryTile(model, d, Modifier.weight(1f).height(tileH))
            if (d.can("connectivity") && d.isHandheld) SignalTile(model, d, Modifier.weight(1f).height(tileH)) else LinkTile(model, d, Modifier.weight(1f).height(tileH))
            StatTile(
                "transfers", "${model.transfers.values.count { it.info.deviceId == d.id }}", "Transfers", Modifier.weight(1f).height(tileH),
                caption = "with ${d.name}", onClick = { model.navigate(Section.Transfers) },
            )
        }
        if (d.can("volume")) PhoneControls(model, d, Modifier.fillMaxWidth().height(200.dp))
        OrbitCard(Modifier.fillMaxWidth()) {
            SectionTitle("Actions")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                @Composable fun act(icon: String, label: String, enabled: Boolean = on, f: () -> Unit) =
                    PillButton(label, f, icon = icon, tone = Tone.Sunken, enabled = enabled)
                act("ping", "Ping") { model.ping(d.id) }
                act("ring", "Find") { model.findPhone(d.id) }
                act("send", "Send files") { model.pickAndSendFiles(d.id) }
                act("clipboard", "Send clipboard") { model.sendClipboard(d.id) }
                if (d.can("fs")) act("folder", "Browse files") { model.selectedDeviceId = d.id; model.navigate(Section.Files) }
                if (d.can("screen")) act("phone", "View screen") { model.selectedDeviceId = d.id; model.navigate(Section.Phone) }
                if (d.can("screen")) act("screenshot", "Screenshot") { model.phone.requestScreenshot(d.id) }
                if (d.can("camera")) act("camera", "Photo") { model.phone.takePhoto(d.id, false) }
                if (d.can("camera")) act("selfie", "Selfie") { model.phone.takePhoto(d.id, true) }
                if (d.can("sms")) act("messages", "Messages") { model.selectedDeviceId = d.id; model.navigate(Section.Messages) }
                if (d.can("power")) act("lock", "Lock") { model.lockPhone(d.id) }
            }
        }
        OrbitCard(Modifier.fillMaxWidth()) {
            SectionTitle("About") {
                CircleButton("refresh", { model.send(d.id, "system.info.request") }, size = 38.dp, tone = Tone.Sunken, enabled = on)
            }
            val info = model.phone.status[d.id]?.info.orEmpty()
            info.forEach { (k, v) -> InfoLine(k, v) }
            InfoLine("Platform", d.platformLabel)
            InfoLine("Links", d.transports.joinToString(", ") { it.label }.ifEmpty { "–" })
            InfoLine("Addresses", d.addresses.joinToString(", ").ifEmpty { "–" })
            d.batteryLine()?.let { InfoLine("Battery", it) }
            InfoLine("Last seen", Fmt.ago(d.lastSeenMs?.toLong()))
            InfoLine("Device ID", d.id.chunked(4).take(8).joinToString(" "))
        }
    }
}

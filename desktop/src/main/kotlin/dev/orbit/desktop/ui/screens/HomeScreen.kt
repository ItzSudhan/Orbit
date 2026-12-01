package dev.orbit.desktop.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.model.Section
import dev.orbit.desktop.ui.OrbitAction
import dev.orbit.desktop.ui.actionCatalog
import dev.orbit.desktop.ui.can
import dev.orbit.desktop.ui.components.AddDeviceCard
import dev.orbit.desktop.ui.components.BatteryTile
import dev.orbit.desktop.ui.components.CircleButton
import dev.orbit.desktop.ui.components.ClipboardTile
import dev.orbit.desktop.ui.components.DeviceCard
import dev.orbit.desktop.ui.components.HeroCard
import dev.orbit.desktop.ui.components.IconTile
import dev.orbit.desktop.ui.components.Label
import dev.orbit.desktop.ui.components.LinkTile
import dev.orbit.desktop.ui.components.MessagesTile
import dev.orbit.desktop.ui.components.NotificationsTile
import dev.orbit.desktop.ui.components.NowPlayingTile
import dev.orbit.desktop.ui.components.OIcon
import dev.orbit.desktop.ui.components.OrbitCard
import dev.orbit.desktop.ui.components.PhoneControls
import dev.orbit.desktop.ui.components.Pill
import dev.orbit.desktop.ui.components.PillButton
import dev.orbit.desktop.ui.components.PillField
import dev.orbit.desktop.ui.components.ScreenTile
import dev.orbit.desktop.ui.components.SectionTitle
import dev.orbit.desktop.ui.components.SendFilesTile
import dev.orbit.desktop.ui.components.SignalTile
import dev.orbit.desktop.ui.components.StatTile
import dev.orbit.desktop.ui.components.Tone
import dev.orbit.desktop.ui.components.TransfersTile
import dev.orbit.desktop.ui.components.cardShadow
import dev.orbit.desktop.ui.isHandheld
import dev.orbit.desktop.ui.theme.Orbit
import dev.orbit.desktop.ui.theme.Radii
import dev.orbit.desktop.ui.theme.Space
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape

/** Standard scrolling screen frame: centred column, max width, generous padding. */
@Composable
fun ScreenFrame(maxWidth: Dp = 1480.dp, scroll: Boolean = true, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = maxWidth).fillMaxWidth()
                .then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(start = 28.dp, end = 32.dp, top = 22.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
            content = content,
        )
    }
}

private fun greeting(): String {
    val h = java.time.LocalTime.now().hour
    return when {
        h < 5 -> "Up late 🌙"
        h < 12 -> "Good morning 👋"
        h < 18 -> "Welcome back 👋"
        else -> "Good evening 👋"
    }
}

@Composable
fun HomeScreen(model: AppModel) {
    var query by remember { mutableStateOf(model.search) }
    var showConnect by remember { mutableStateOf(false) }
    ScreenFrame {
        Header(model, query, { query = it; model.search = it }, { showConnect = !showConnect })
        if (showConnect) ConnectRow(model) { showConnect = false }
        if (model.nodeError != null) ErrorBanner(model)
        dev.orbit.desktop.ui.UpdateBanner(model)
        if (query.isBlank()) FeatureRow(model) else SearchResults(model, query) { query = ""; model.search = "" }
        Bento(model)
        Others(model)
    }
}

@Composable
private fun Header(model: AppModel, query: String, onQuery: (String) -> Unit, onConnect: () -> Unit) {
    val c = Orbit.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(68.dp).clip(CircleShape).background(c.primary), contentAlignment = Alignment.Center) {
            OIcon(if (model.battery.hasBattery) "laptop" else "desktop", Color.White, 30.dp)
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Label(greeting(), Orbit.type.body, c.inkMuted)
            Label(model.settings.data.deviceName, Orbit.type.title1, maxLines = 1)
        }
        PillField(query, onQuery, "Search actions, files, devices…", Modifier.width(380.dp).cardShadow(RoundedCornerShape(50)), icon = "search", height = 54.dp)
        Spacer(Modifier.width(12.dp))
        CircleButton("network", onConnect, size = 54.dp)
        Spacer(Modifier.width(10.dp))
        CircleButton("qr", { model.openQR() }, size = 54.dp)
        Spacer(Modifier.width(10.dp))
        CircleButton("bell", { model.navigate(Section.Notifications) }, size = 54.dp, dot = model.unreadNotifications > 0)
    }
}

@Composable
private fun ConnectRow(model: AppModel, onDone: () -> Unit) {
    var address by remember { mutableStateOf("") }
    OrbitCard(padding = PaddingValues(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label("Connect by address", Orbit.type.headline)
                Label("A LAN or Tailscale IP. Port 47820 is assumed.", Orbit.type.caption, Orbit.colors.inkMuted)
            }
            PillField(address, { address = it }, "100.101.2.3:47820", Modifier.width(300.dp), tone = Tone.Sunken, onSubmit = { model.connect(address); onDone() })
            Spacer(Modifier.width(10.dp))
            PillButton("Dial", { model.connect(address); onDone() }, enabled = address.isNotBlank())
        }
    }
}

@Composable
private fun ErrorBanner(model: AppModel) {
    OrbitCard(tone = Tone.Accent, padding = PaddingValues(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OIcon("warning", Orbit.colors.accentInk)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Label("Orbit couldn't start", Orbit.type.headline, Orbit.colors.accentInk)
                Label(model.nodeError ?: "", Orbit.type.caption, Orbit.colors.accentInk.copy(alpha = 0.7f), maxLines = 2)
            }
            PillButton("Retry", { model.restartNode() }, onPrimary = true)
        }
    }
}

@Composable
private fun FeatureRow(model: AppModel) {
    val d = model.primaryDevice
    val on = d?.connected == true
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        IconTile("folder", "Files", { model.navigate(Section.Files) })
        IconTile("clipboard", "Clipboard", { if (on) model.sendClipboard(d!!.id) })
        IconTile("phone", "Screen", { model.navigate(Section.Phone) })
        IconTile("media", "Media", { model.navigate(Section.Media) })
        IconTile("messages", "Messages", { model.navigate(Section.Messages) }, badge = model.messages.unreadTotal)
        IconTile("send", "Send", { if (on) model.pickAndSendFiles(d!!.id) })
        IconTile("ring", "Find", { if (on) model.findPhone(d!!.id) })
        IconTile("transfers", "Transfers", { model.navigate(Section.Transfers) }, badge = model.activeTransfers.size)
        IconTile("command", "Commands", { model.navigate(Section.Commands) })
        IconTile("settings", "Settings", { model.navigate(Section.Settings) })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchResults(model: AppModel, query: String, clear: () -> Unit) {
    val items: List<OrbitAction> = actionCatalog(model).filter { it.matches(query) }
    val devices = model.sortedDevices.filter { it.name.contains(query.trim(), ignoreCase = true) }
    OrbitCard(padding = PaddingValues(22.dp)) {
        SectionTitle("Results") { Label("${items.size + devices.size} for “${query.trim()}”", Orbit.type.caption, Orbit.colors.inkMuted) }
        if (items.isEmpty() && devices.isEmpty()) {
            Label("Nothing matches. Try “ping”, “files”, “volume” or a device name.", Orbit.type.body, Orbit.colors.inkMuted, modifier = Modifier.padding(vertical = 12.dp))
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                devices.forEach { d -> IconTile(if (d.isHandheld) "phone" else "laptop", d.name, { model.selectedDeviceId = d.id; clear(); model.navigate(Section.Devices) }) }
                items.forEach { a -> IconTile(a.icon, a.title, { a.run(); clear() }, modifier = Modifier.width(104.dp)) }
            }
        }
    }
}

@Composable
private fun Bento(model: AppModel) {
    val gap = Space.gap
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val col = (maxWidth - gap * 3) / 4
        val wide = col * 2 + gap
        val tileH = 186.dp
        val heroH = tileH * 2 + gap
        val d = model.selectedDevice?.takeIf { it.paired } ?: model.primaryDevice
        if (d != null) {
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    HeroCard(model, d, Modifier.width(wide).height(heroH)) { model.selectedDeviceId = d.id; model.navigate(Section.Devices) }
                    Column(Modifier.width(col), verticalArrangement = Arrangement.spacedBy(gap)) {
                        BatteryTile(model, d, Modifier.fillMaxWidth().height(tileH))
                        TransfersTile(model, Modifier.fillMaxWidth().height(tileH))
                    }
                    Column(Modifier.width(col), verticalArrangement = Arrangement.spacedBy(gap)) {
                        NotificationsTile(model, Modifier.fillMaxWidth().height(tileH))
                        if (d.can("connectivity") && d.isHandheld) SignalTile(model, d, Modifier.fillMaxWidth().height(tileH))
                        else LinkTile(model, d, Modifier.fillMaxWidth().height(tileH))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    NowPlayingTile(model, d, Modifier.width(wide).height(200.dp))
                    ClipboardTile(model, d, Modifier.width(col).height(200.dp))
                    if (d.can("screen")) ScreenTile(model, d, Modifier.width(col).height(200.dp))
                    else SendFilesTile(model, d, Modifier.width(col).height(200.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    if (d.can("volume")) PhoneControls(model, d, Modifier.width(wide).height(200.dp))
                    else StatTile("info", null, "About ${d.name}", Modifier.width(wide).height(200.dp), caption = d.addresses.joinToString(", "))
                    if (d.can("sms")) MessagesTile(model, Modifier.width(col).height(200.dp))
                    else StatTile("command", null, "Commands", Modifier.width(col).height(200.dp), caption = "${model.settings.commands.size} shared with your devices", onClick = { model.navigate(Section.Commands) })
                    if (d.can("screen")) SendFilesTile(model, d, Modifier.width(col).height(200.dp))
                    else StatTile("command", null, "Commands", Modifier.width(col).height(200.dp), onClick = { model.navigate(Section.Commands) })
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                PairHero(model, Modifier.width(wide).height(heroH))
                Column(Modifier.width(col), verticalArrangement = Arrangement.spacedBy(gap)) {
                    StatTile("devices", "${model.nearbyUnpaired.size}", "Nearby", Modifier.fillMaxWidth().height(tileH), caption = "Orbit devices on your networks", onClick = { model.navigate(Section.Devices) })
                    TransfersTile(model, Modifier.fillMaxWidth().height(tileH))
                }
                Column(Modifier.width(col), verticalArrangement = Arrangement.spacedBy(gap)) {
                    ClipboardTile(model, null, Modifier.fillMaxWidth().height(tileH))
                    StatTile(
                        "network", if (!model.nodeRunning) "Off" else if (model.hasTailscale) "Tailscale" else "LAN", "Network",
                        Modifier.fillMaxWidth().height(tileH), caption = model.localAddresses.firstOrNull() ?: "Not listening",
                    )
                }
            }
        }
    }
}

@Composable
private fun PairHero(model: AppModel, modifier: Modifier) {
    OrbitCard(modifier, tone = Tone.Primary, radius = Radii.xl, padding = PaddingValues(28.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Pill("Get started", tone = Tone.Accent, icon = "sparkles")
            Spacer(Modifier.weight(1f))
            dev.orbit.desktop.ui.components.BrandMark(Modifier.size(132.dp))
        }
        Spacer(Modifier.weight(1f))
        Label("Link your phone", Orbit.type.display, Color.White)
        Spacer(Modifier.height(6.dp))
        Label("Install Orbit on Android, then scan the code. Clipboard, notifications, files and more flow between them.", Orbit.type.body, Color.White.copy(alpha = 0.82f), modifier = Modifier.fillMaxWidth(0.8f))
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton("Show pairing code", { model.openQR() }, icon = "qr", onPrimary = true, height = 50.dp)
            PillButton("Nearby devices", { model.navigate(Section.Devices) }, icon = "devices", tone = Tone.Primary, height = 50.dp)
        }
    }
}

@Composable
private fun Others(model: AppModel) {
    val hero = (model.selectedDevice?.takeIf { it.paired } ?: model.primaryDevice)?.id
    val paired = model.pairedDevices.filter { it.id != hero }
    val nearby = model.nearbyUnpaired.take(6)
    Column {
        SectionTitle(if (paired.isEmpty()) "Devices" else "Other devices") {
            Label("${model.pairedDevices.size} paired · ${model.nearbyUnpaired.size} nearby", Orbit.type.caption, Orbit.colors.inkMuted)
        }
        val cards: List<@Composable (Modifier) -> Unit> =
            paired.map { d -> @Composable { m: Modifier -> DeviceCard(model, d, m) { model.selectedDeviceId = d.id; model.navigate(Section.Devices) } } } +
                nearby.map { d -> @Composable { m: Modifier -> DeviceCard(model, d, m) { model.selectedDeviceId = d.id; model.navigate(Section.Devices) } } } +
                listOf(@Composable { m: Modifier -> AddDeviceCard(model, m) })
        cards.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(bottom = Space.gap), horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
                row.forEach { it(Modifier.weight(1f).height(if (nearby.isNotEmpty()) 196.dp else 160.dp)) }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

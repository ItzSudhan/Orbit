package dev.orbit.desktop.ui.components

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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.model.Fmt
import dev.orbit.desktop.model.Section
import dev.orbit.desktop.model.linkLabel
import dev.orbit.desktop.ui.batteryLine
import dev.orbit.desktop.ui.can
import dev.orbit.desktop.ui.linkIcon
import dev.orbit.desktop.ui.platformLabel
import dev.orbit.desktop.ui.theme.Orbit
import dev.orbit.desktop.ui.theme.Radii
import uniffi.orbit_core.DeviceInfo

/** HeroCard for a paired device: link chip, eyebrow, name, battery line, illustration, quick actions band. */
@Composable
fun HeroCard(model: AppModel, d: DeviceInfo, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    val on = d.connected
    OrbitCard(modifier, tone = Tone.Primary, radius = Radii.xl, padding = PaddingValues(24.dp)) {
        Box(Modifier.fillMaxWidth().weight(1f)) {
            DeviceIllustration(d.deviceType, Modifier.align(Alignment.CenterEnd).offset(x = (-8).dp, y = 10.dp).fillMaxHeight(0.95f).width(230.dp))
            Column {
                Pill(
                    if (on) d.linkLabel() ?: "Online" else "Offline", tone = if (on) Tone.Accent else Tone.Raised,
                    icon = if (on) d.linkIcon else "offline",
                )
                Spacer(Modifier.weight(1f))
                Label(
                    if (on) "Connected via ${d.linkLabel()} · ${d.platformLabel}" else "Last seen ${Fmt.ago(d.lastSeenMs?.toLong())}",
                    Orbit.type.body, Color.White.copy(alpha = 0.8f), maxLines = 1,
                )
                Label(d.name, Orbit.type.display.copy(fontSize = 40.sp, lineHeight = 46.sp), Color.White, maxLines = 1, modifier = Modifier.fillMaxWidth(0.62f))
                Label(d.batteryLine()?.let { "Battery $it" } ?: d.platformLabel, Orbit.type.body, Color.White.copy(alpha = 0.8f), maxLines = 1)
                Spacer(Modifier.height(10.dp))
            }
            CircleButton("open", onOpen, Modifier.align(Alignment.TopEnd), size = 56.dp, tint = Color(0xFF16171C), fill = Color.White, tone = Tone.Raised)
        }
        Spacer(Modifier.height(14.dp))
        HeroBand("Quick actions", trailing = if (on) null else "Connect to use") {
            BandPill("ping", "Ping", { model.ping(d.id) }, on)
            BandPill("ring", "Find", { model.findPhone(d.id) }, on)
            BandPill("send", "Send file", { model.pickAndSendFiles(d.id) }, on)
            BandPill("clipboard", "Clipboard", { model.sendClipboard(d.id) }, on)
            if (d.can("screen")) BandPill("screenshot", "Screenshot", { model.phone.requestScreenshot(d.id) }, on)
            BandPill("lock", "Lock", { model.lockPhone(d.id) }, on && d.can("power"))
        }
    }
}

@Composable
fun BatteryTile(model: AppModel, d: DeviceInfo, modifier: Modifier = Modifier) {
    val b = d.battery
    val hist = model.batteryHistory[d.id].orEmpty()
    // Scale to the observed range so small changes are visible, like the reference BP chart.
    val raw = (if (hist.size >= 2) hist else List(22) { b?.level?.toInt() ?: 0 }).takeLast(22)
    val lo = (raw.minOrNull() ?: 0) - 8
    val hi = (raw.maxOrNull() ?: 100)
    val bars = raw.map { if (hist.size >= 2 && hi > lo + 8) 0.15f + 0.85f * (it - lo) / (hi - lo).toFloat() else it / 100f }
    val c = Orbit.colors
    StatTile(
        if (b?.charging == true) "charging" else "battery", b?.let { "${it.level}%" } ?: "–", "Battery", modifier,
        caption = when {
            b == null -> "Not reported"
            b.charging -> "Charging"
            else -> "On battery"
        },
        chart = {
            MiniBars(
                bars, Modifier.fillMaxSize(),
                colors = raw.mapIndexed { i, v -> if (b == null) c.chartGrey else if (v < 20) c.chartRed else if (i % 5 == 3) c.chartGrey else c.primary },
                barWidth = 4.dp,
            )
        },
    )
}

@Composable
fun TransfersTile(model: AppModel, modifier: Modifier = Modifier) {
    val active = model.activeTransfers
    val all = model.transfers.values
    val done = all.count { it.info.state == uniffi.orbit_core.TransferState.COMPLETED }
    val total = all.size
    val progress = if (active.isNotEmpty()) active.map { it.progress }.average().toFloat() else if (total > 0) done.toFloat() / total else 0f
    StatTile(
        "transfers", null, "Transfers", modifier,
        caption = when {
            active.isNotEmpty() -> "${active.size} active · ${Fmt.speed(active.sumOf { it.speed })}"
            total == 0 -> "Nothing sent yet"
            else -> "All done"
        },
        onClick = { model.navigate(Section.Transfers) },
        topRight = {
            ProgressRing(progress, size = 74.dp, stroke = 5.dp) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Label("$done", Orbit.type.title2)
                    Label("/$total", Orbit.type.caption, Orbit.colors.inkMuted, modifier = Modifier.padding(bottom = 3.dp))
                }
            }
        },
    )
}

@Composable
fun NotificationsTile(model: AppModel, modifier: Modifier = Modifier) {
    val last = model.notifications.firstOrNull()
    StatTile(
        "bell", null, "Notifications", modifier,
        caption = last?.let { "${it.appName}: ${it.title.ifEmpty { it.text }}" } ?: "All caught up",
        badge = model.unreadNotifications,
        onClick = { model.navigate(Section.Notifications) },
    )
}

@Composable
fun SignalTile(model: AppModel, d: DeviceInfo, modifier: Modifier = Modifier) {
    val st = model.phone.status[d.id]
    val net = when (st?.network) { "wifi" -> "Wi-Fi"; null -> null; else -> st.network.uppercase() }
    StatTile(
        "signal", net ?: "–", "Signal", modifier,
        caption = listOfNotNull(st?.carrier, "${d.linkLabel() ?: "No"} link").joinToString(" · "),
        chart = { SignalBars(st?.signal, Modifier.width(64.dp).fillMaxHeight().align(Alignment.BottomStart)) },
    )
}

@Composable
fun LinkTile(model: AppModel, d: DeviceInfo, modifier: Modifier = Modifier) {
    StatTile(d.linkIcon, d.linkLabel() ?: "–", "Link", modifier, caption = d.addresses.firstOrNull() ?: "No address")
}

@Composable
fun NowPlayingTile(model: AppModel, d: DeviceInfo?, modifier: Modifier = Modifier) {
    val s = d?.let { model.media.phone[it.id] }
    val now = if (s?.playing == true) rememberTicker(1000) else System.currentTimeMillis()
    OrbitCard(modifier, tone = Tone.Primary, radius = Radii.xl, padding = PaddingValues(22.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Artwork(s?.artworkJpeg, 76.dp, onPrimary = true)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Label("Now playing" + (s?.source?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""), Orbit.type.caption, Color.White.copy(alpha = 0.75f), maxLines = 1)
                Label(s?.title?.ifBlank { null } ?: "Nothing playing", Orbit.type.title2, Color.White, maxLines = 1)
                Label(s?.artist?.ifBlank { null } ?: (d?.let { "Start music on ${it.name}" } ?: "No phone connected"), Orbit.type.body, Color.White.copy(alpha = 0.8f), maxLines = 1)
            }
            CircleButton("open", { model.navigate(Section.Media) }, size = 52.dp, tone = Tone.Raised, tint = Color(0xFF16171C), fill = Color.White)
        }
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val id = d?.id
            CircleButton("previous", id?.let { { model.media.sendAction(it, "previous") } }, size = 46.dp, tone = Tone.Primary, tint = Color.White, enabled = s != null)
            Spacer(Modifier.width(8.dp))
            CircleButton(if (s?.playing == true) "pause" else "play", id?.let { { model.media.sendAction(it, "playpause") } }, size = 54.dp, tone = Tone.Raised, tint = Color(0xFF16171C), fill = Color.White, enabled = id != null)
            Spacer(Modifier.width(8.dp))
            CircleButton("next", id?.let { { model.media.sendAction(it, "next") } }, size = 46.dp, tone = Tone.Primary, tint = Color.White, enabled = s != null)
            Spacer(Modifier.width(18.dp))
            if (s != null && s.durationMs > 0) {
                Column(Modifier.weight(1f)) {
                    val pos = s.position(now)
                    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.28f))) {
                        Box(Modifier.fillMaxWidth((pos / s.durationMs).toFloat().coerceIn(0f, 1f)).height(6.dp).clip(RoundedCornerShape(50)).background(Color.White))
                    }
                    Spacer(Modifier.height(6.dp))
                    Row {
                        Label(Fmt.mmss(pos), Orbit.type.caption, Color.White.copy(alpha = 0.8f))
                        Spacer(Modifier.weight(1f))
                        Label(Fmt.mmss(s.durationMs), Orbit.type.caption, Color.White.copy(alpha = 0.8f))
                    }
                }
            }
        }
    }
}

@Composable
fun ClipboardTile(model: AppModel, d: DeviceInfo?, modifier: Modifier = Modifier) {
    val last = model.clipboardHistory.lastOrNull()
    val sync = model.settings.data.clipboardSync
    OrbitCard(modifier, padding = PaddingValues(18.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            IconCircle("clipboard")
            Spacer(Modifier.weight(1f))
            Pill(if (sync) "Sync on" else "Sync off", tone = if (sync) Tone.Accent else Tone.Sunken, height = 30.dp,
                onClick = { model.settings.update { it.copy(clipboardSync = !it.clipboardSync) } })
        }
        Spacer(Modifier.height(10.dp))
        Label(last?.text ?: "Copy something on either device and it shows up here.", Orbit.type.body, if (last == null) Orbit.colors.inkMuted else Orbit.colors.ink, maxLines = 2, modifier = Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label("Clipboard", Orbit.type.headline)
                Label(last?.let { (it.fromDevice?.let { id -> "from ${model.deviceName(id)}" } ?: "from this PC") + " · " + Fmt.ago(it.at) } ?: "Empty", Orbit.type.caption, Orbit.colors.inkMuted, maxLines = 1)
            }
            CircleButton("send", d?.takeIf { it.connected }?.let { { model.sendClipboard(it.id) } }, size = 42.dp, tone = Tone.Primary, enabled = d?.connected == true)
        }
    }
}

@Composable
fun ScreenTile(model: AppModel, d: DeviceInfo, modifier: Modifier = Modifier) {
    val live = model.phone.streaming && model.phone.frameDevice == d.id
    val sharing = model.screen.streamingTo != null
    StatTile(
        "phone", null, "Phone screen", modifier,
        caption = if (sharing) "Sharing this PC with ${model.deviceName(model.screen.streamingTo!!)}" else "See and control it live",
        onClick = { model.navigate(Section.Phone) },
        topRight = { Pill(if (live) "Live" else if (d.connected) "Ready" else "Offline", tone = if (d.connected) Tone.Accent else Tone.Sunken, dotColor = if (live) Orbit.colors.danger else null, height = 30.dp) },
    )
}

@Composable
fun MessagesTile(model: AppModel, modifier: Modifier = Modifier) {
    val conv = model.messages.conversations.firstOrNull()
    StatTile(
        "messages", null, "Messages", modifier,
        caption = conv?.let { "${model.messages.displayName(it)}: ${it.snippet}" } ?: "Text from your PC",
        badge = model.messages.unreadTotal,
        onClick = { model.navigate(Section.Messages) },
    )
}

@Composable
fun SendFilesTile(model: AppModel, d: DeviceInfo, modifier: Modifier = Modifier) {
    StatTile(
        "send", null, "Send files", modifier,
        caption = "Click to pick, or drop files anywhere in Orbit",
        onClick = if (d.connected) ({ model.pickAndSendFiles(d.id) }) else null,
        tone = Tone.Accent,
    )
}

/** Phone volume / ringer / DND controls. */
@Composable
fun PhoneControls(model: AppModel, d: DeviceInfo, modifier: Modifier = Modifier) {
    val st = model.phone.status[d.id]
    val c = Orbit.colors
    OrbitCard(modifier, padding = PaddingValues(22.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label("${d.name} sound", Orbit.type.headline, modifier = Modifier.weight(1f))
            Label(if (st?.muted == true) "Muted" else st?.volume?.let { "$it%" } ?: "–", Orbit.type.headline, c.inkMuted)
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircleButton(if (st?.muted == true) "mute" else "volume", { model.phone.setMuted(d.id, !(st?.muted ?: false)) }, size = 40.dp, tone = Tone.Sunken, enabled = d.connected)
            Spacer(Modifier.width(12.dp))
            OrbitSlider((st?.volume ?: 0) / 100f, { model.phone.setVolume(d.id, (it * 100).toInt()) }, Modifier.weight(1f))
        }
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("normal" to "Ring", "vibrate" to "Vibrate", "silent" to "Silent").forEach { (k, l) ->
                Pill(l, tone = if (st?.ringer == k) Tone.Primary else Tone.Sunken, onClick = { model.phone.setRinger(d.id, k) },
                    icon = when (k) { "normal" -> "bell"; "vibrate" -> "vibrate"; else -> "mute" })
            }
            Spacer(Modifier.weight(1f))
            OIcon("dnd", c.inkMuted, 20.dp)
            Spacer(Modifier.width(8.dp))
            Toggle(st?.dnd == true, { model.phone.setDnd(d.id, it) }, enabled = d.connected)
        }
    }
}

/** A smaller hero-like card for other paired devices (the "Cardiologist Dr. John" card). */
@Composable
fun DeviceCard(model: AppModel, d: DeviceInfo, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    OrbitCard(modifier, padding = PaddingValues(20.dp), onClick = onOpen) {
        Row(verticalAlignment = Alignment.Top) {
            Pill(
                if (!d.paired) "Nearby" else if (d.connected) d.linkLabel() ?: "Online" else "Offline",
                tone = if (d.connected) Tone.Accent else Tone.Sunken, height = 30.dp,
                dotColor = if (d.connected) Orbit.colors.success else null,
            )
            Spacer(Modifier.weight(1f))
            CircleButton("open", onOpen, size = 46.dp)
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Label(d.platformLabel + (d.batteryLine()?.let { " · $it" } ?: ""), Orbit.type.caption, Orbit.colors.inkMuted, maxLines = 1)
                Label(d.name, Orbit.type.title2, maxLines = 1)
            }
            DeviceIllustration(d.deviceType, Modifier.size(70.dp), onPrimary = false)
        }
        if (!d.paired) {
            Spacer(Modifier.height(10.dp))
            val busy = d.id in model.pairingInFlight
            PillButton(if (busy) "Waiting…" else "Pair", { model.requestPairing(d.id) }, Modifier.fillMaxWidth(), icon = "link", enabled = !busy, height = 40.dp)
        }
    }
}

@Composable
fun AddDeviceCard(model: AppModel, modifier: Modifier = Modifier) {
    OrbitCard(modifier, tone = Tone.Sunken, padding = PaddingValues(20.dp), onClick = { model.openQR() }) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(52.dp).clip(CircleShape).background(Orbit.colors.surfaceRaised), contentAlignment = Alignment.Center) { OIcon("add") }
                Spacer(Modifier.height(10.dp))
                Label("Pair a device", Orbit.type.headline)
                Label("Scan a QR code from your phone", Orbit.type.caption, Orbit.colors.inkMuted)
            }
        }
    }
}

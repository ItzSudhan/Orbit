package dev.orbit.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.orbit.desktop.features.SystemFeature
import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.model.Tint
import dev.orbit.desktop.platform.Os
import dev.orbit.desktop.ui.components.Avatar
import dev.orbit.desktop.ui.components.CircleButton
import dev.orbit.desktop.ui.components.DeviceIllustration
import dev.orbit.desktop.ui.components.IconCircle
import dev.orbit.desktop.ui.components.Label
import dev.orbit.desktop.ui.components.OrbitCard
import dev.orbit.desktop.ui.components.Pill
import dev.orbit.desktop.ui.components.PillButton
import dev.orbit.desktop.ui.components.ProgressRing
import dev.orbit.desktop.ui.components.QrCode
import dev.orbit.desktop.ui.components.Tone
import dev.orbit.desktop.ui.components.cardShadow
import dev.orbit.desktop.ui.components.decodeImage
import dev.orbit.desktop.ui.components.rememberTicker
import dev.orbit.desktop.ui.theme.Orbit
import dev.orbit.desktop.ui.theme.Radii
import java.io.File

@Composable
fun BoxScope.Overlays(model: AppModel) {
    model.call?.let { CallBanner(model, Modifier.align(Alignment.TopCenter).padding(top = 18.dp)) }
    Toasts(model, Modifier.align(Alignment.BottomEnd).padding(24.dp))
    model.findMy.ringingFrom?.let { from ->
        Scrim(null) { RingingCard(from) { model.findMy.stop() } }
    }
    model.system.countdown?.let { Scrim(null) { CountdownCard(model) } }
    model.phone.viewer?.let { v -> Scrim({ model.phone.viewer = null }) { ViewerCard(model, v) } }
    if (model.updater.showSheet) Scrim({ if (!model.updater.downloading) model.updater.showSheet = false }) { UpdateSheet(model) }
    if (model.showQR) Scrim({ model.closeQR() }) { QrCard(model) }
    model.pairRequest?.let { Scrim(null) { PairCard(model) } }
}

@Composable
private fun BoxScope.Scrim(onDismiss: (() -> Unit)?, content: @Composable () -> Unit) {
    val c = Orbit.colors
    Box(
        Modifier.matchParentSize().background(if (c.isDark) Color(0xAA05060A) else Color(0x6628376E))
            .clickable(remember { MutableInteractionSource() }, null) { onDismiss?.invoke() },
        contentAlignment = Alignment.Center,
    ) {
        AnimatedVisibility(true, enter = fadeIn() + scaleIn(initialScale = 0.96f)) {
            Box(Modifier.clickable(remember { MutableInteractionSource() }, null) {}) { content() }
        }
    }
}

@Composable
private fun Toasts(model: AppModel, modifier: Modifier) {
    val c = Orbit.colors
    Column(modifier.width(380.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.End) {
        model.toasts.forEach { t ->
            key(t.id) {
                AnimatedVisibility(true, enter = fadeIn() + slideInHorizontally { it / 3 }, exit = fadeOut() + slideOutHorizontally { it / 3 }) {
                    val shape = RoundedCornerShape(Radii.md + 4.dp)
                    Row(
                        Modifier.fillMaxWidth().cardShadow(shape).clip(shape).background(c.surfaceRaised)
                            .clickable { model.toasts.removeAll { it.id == t.id } }.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val tone = when (t.tint) { Tint.Accent -> Tone.Primary; Tint.Success -> Tone.Accent; Tint.Warning -> Tone.Accent; Tint.Danger -> Tone.Sunken }
                        IconCircle(t.icon, size = 40.dp, tone = tone, tint = if (t.tint == Tint.Danger) c.danger else null)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Label(t.title, Orbit.type.headline.copy(fontSize = 15.sp), maxLines = 2)
                            t.subtitle?.let { Label(it, Orbit.type.caption, c.inkMuted, maxLines = 2) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CallBanner(model: AppModel, modifier: Modifier) {
    val call = model.call ?: return
    val c = Orbit.colors
    val who = call.contact ?: call.number.ifEmpty { "Unknown" }
    val shape = RoundedCornerShape(50)
    Row(
        modifier.widthIn(min = 420.dp).cardShadow(shape).clip(shape).background(c.primary).padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(who, 48.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f, fill = false).padding(end = 16.dp)) {
            Label(if (call.event == "talking") "On a call" else "Incoming call", Orbit.type.caption, Color.White.copy(alpha = 0.8f))
            Label(who, Orbit.type.headline, Color.White, maxLines = 1)
        }
        Spacer(Modifier.weight(1f))
        CircleButton("mute", { model.phone.setMuted(call.deviceId, true) }, size = 44.dp, tone = Tone.Raised)
        Spacer(Modifier.width(8.dp))
        CircleButton("close", { model.call = null }, size = 44.dp, tone = Tone.Raised)
    }
}

@Composable
private fun RingingCard(from: String, onStop: () -> Unit) {
    OrbitCard(Modifier.width(420.dp), tone = Tone.Primary, radius = Radii.xl, padding = androidx.compose.foundation.layout.PaddingValues(28.dp)) {
        Pill("Find my PC", tone = Tone.Accent, icon = "ring")
        Spacer(Modifier.height(16.dp))
        Label("$from is looking for this PC", Orbit.type.title1, Color.White)
        Spacer(Modifier.height(6.dp))
        Label("Orbit is playing a sound at full volume.", Orbit.type.body, Color.White.copy(alpha = 0.8f))
        Spacer(Modifier.height(22.dp))
        PillButton("Stop ringing", onStop, icon = "stop", onPrimary = true, modifier = Modifier.fillMaxWidth(), height = 52.dp)
    }
}

@Composable
private fun CountdownCard(model: AppModel) {
    val cd = model.system.countdown ?: return
    val now = rememberTicker(250)
    val left = ((cd.fireAt - now) / 1000.0).coerceAtLeast(0.0)
    OrbitCard(Modifier.width(460.dp), radius = Radii.xl, padding = androidx.compose.foundation.layout.PaddingValues(28.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Pill("From ${cd.from}", tone = Tone.Accent, icon = "phone")
                Spacer(Modifier.height(14.dp))
                Label("${SystemFeature.title(cd.action)}…", Orbit.type.title1)
                Spacer(Modifier.height(4.dp))
                Label("Unsaved work may be lost. Cancel to keep this PC running.", Orbit.type.body, Orbit.colors.inkMuted)
            }
            Spacer(Modifier.width(16.dp))
            ProgressRing((left / cd.total).toFloat(), size = 104.dp, stroke = 7.dp) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Label("${kotlin.math.ceil(left).toInt()}", Orbit.type.display)
                    Label("s", Orbit.type.headline, Orbit.colors.inkMuted, modifier = Modifier.padding(bottom = 5.dp))
                }
            }
        }
        Spacer(Modifier.height(22.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton("Cancel", { model.system.cancelCountdown() }, Modifier.weight(1f), icon = "close", height = 52.dp)
            PillButton("Do it now", { model.system.fireNow() }, Modifier.weight(1f), icon = "power", tone = Tone.Sunken, height = 52.dp)
        }
    }
}

@Composable
private fun PairCard(model: AppModel) {
    val r = model.pairRequest ?: return
    val c = Orbit.colors
    OrbitCard(Modifier.width(520.dp), radius = Radii.xl, padding = androidx.compose.foundation.layout.PaddingValues(28.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Pill(if (r.incoming) "Pairing request" else "Pairing…", tone = Tone.Accent, icon = "link")
                Spacer(Modifier.height(14.dp))
                Label(r.device.name, Orbit.type.title1, maxLines = 1)
                Label(r.device.platformLabel + " · " + (r.device.addresses.firstOrNull() ?: "nearby"), Orbit.type.caption, c.inkMuted)
            }
            DeviceIllustration(r.device.deviceType, Modifier.size(96.dp), onPrimary = false)
        }
        Spacer(Modifier.height(18.dp))
        Label("Check that this code matches on both devices", Orbit.type.body, c.inkMuted)
        Spacer(Modifier.height(12.dp))
        DigitBoxes(r.sas)
        Spacer(Modifier.height(22.dp))
        if (r.incoming) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("Codes match, pair", { model.acceptPairing() }, Modifier.weight(1f), icon = "check", height = 52.dp)
                PillButton("Reject", { model.rejectPairing() }, Modifier.weight(0.6f), tone = Tone.Sunken, height = 52.dp)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Label("Confirm on ${r.device.name}…", Orbit.type.body, c.inkMuted, modifier = Modifier.weight(1f))
                PillButton("Cancel", { model.rejectPairing() }, tone = Tone.Sunken)
            }
        }
    }
}

/** The 6-digit comparison code as DayPill-style boxes. */
@Composable
fun DigitBoxes(code: String, onPrimary: Boolean = false) {
    val c = Orbit.colors
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        code.forEachIndexed { i, ch ->
            if (i == 3) Spacer(Modifier.width(8.dp))
            Box(
                Modifier.width(54.dp).height(68.dp).clip(RoundedCornerShape(50))
                    .background(if (onPrimary) Color.White else if (i < 3) c.primary else c.surfaceSunken),
                contentAlignment = Alignment.Center,
            ) { Label("$ch", Orbit.type.display.copy(fontSize = 28.sp), if (onPrimary) Color(0xFF16171C) else if (i < 3) Color.White else c.ink) }
        }
    }
}

@Composable
private fun QrCard(model: AppModel) {
    val c = Orbit.colors
    OrbitCard(Modifier.width(720.dp), tone = Tone.Primary, radius = Radii.xl, padding = androidx.compose.foundation.layout.PaddingValues(28.dp)) {
        Row {
            Column(Modifier.weight(1f).padding(end = 24.dp)) {
                Pill("Pair a phone", tone = Tone.Accent, icon = "qr")
                Spacer(Modifier.height(16.dp))
                Label("Scan with Orbit on your phone", Orbit.type.title1, Color.White)
                Spacer(Modifier.height(10.dp))
                listOf(
                    "Open Orbit on the phone and tap Pair.",
                    "Point the camera at this code.",
                    "Compare the 6-digit code on both screens.",
                ).forEachIndexed { i, s ->
                    Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(26.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
                            Label("${i + 1}", Orbit.type.label, Color.White)
                        }
                        Spacer(Modifier.width(10.dp))
                        Label(s, Orbit.type.body, Color.White.copy(alpha = 0.9f))
                    }
                }
                Spacer(Modifier.height(14.dp))
                Label("The code works on this network, over Tailscale and via the relay. It changes every few minutes.", Orbit.type.caption, Color.White.copy(alpha = 0.75f))
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton("New code", { model.rotateQR() }, icon = "refresh", onPrimary = true)
                    PillButton("Done", { model.closeQR() }, onPrimary = true)
                }
            }
            Box(Modifier.size(280.dp).clip(RoundedCornerShape(Radii.lg)).background(Color.White).padding(22.dp), contentAlignment = Alignment.Center) {
                val uri = model.qrUri
                when {
                    uri != null -> {
                        QrCode(uri, Modifier.fillMaxSize())
                        Box(Modifier.size(64.dp).clip(RoundedCornerShape(18.dp)).background(Color.White).padding(5.dp)) {
                            dev.orbit.desktop.ui.components.BrandMark(Modifier.fillMaxSize())
                        }
                    }
                    model.qrError != null -> Label(model.qrError!!, Orbit.type.body, c.danger, align = TextAlign.Center)
                    else -> Label("Preparing…", Orbit.type.body, Color(0xFF8A90A6))
                }
            }
        }
    }
}

@Composable
private fun ViewerCard(model: AppModel, v: dev.orbit.desktop.features.ViewerItem) {
    val img = remember(v.path) { runCatching { decodeImage(File(v.path).readBytes()) }.getOrNull() }
    OrbitCard(Modifier.widthIn(max = 900.dp), radius = Radii.xl, padding = androidx.compose.foundation.layout.PaddingValues(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label(v.title, Orbit.type.title2)
                Label(v.subtitle + " · " + File(v.path).name, Orbit.type.caption, Orbit.colors.inkMuted, maxLines = 1)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircleButton("open", { Os.openFile(v.path) }, size = 44.dp)
                CircleButton("folder", { Os.reveal(v.path) }, size = 44.dp)
                CircleButton("close", { model.phone.viewer = null }, size = 44.dp)
            }
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.heightIn(max = 620.dp).clip(RoundedCornerShape(Radii.md)).background(Orbit.colors.surfaceSunken), contentAlignment = Alignment.Center) {
            if (img != null) Image(img, null, Modifier.heightIn(max = 620.dp), contentScale = ContentScale.Fit)
            else Label("Couldn't open ${File(v.path).name}", Orbit.type.body, Orbit.colors.inkMuted, modifier = Modifier.padding(40.dp))
        }
    }
}


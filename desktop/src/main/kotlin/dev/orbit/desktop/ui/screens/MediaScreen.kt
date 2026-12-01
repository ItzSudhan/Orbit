package dev.orbit.desktop.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.orbit.desktop.features.MediaState
import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.model.Fmt
import dev.orbit.desktop.platform.Os
import dev.orbit.desktop.ui.components.Artwork
import dev.orbit.desktop.ui.components.CircleButton
import dev.orbit.desktop.ui.components.Label
import dev.orbit.desktop.ui.components.ListCard
import dev.orbit.desktop.ui.components.OIcon
import dev.orbit.desktop.ui.components.OrbitCard
import dev.orbit.desktop.ui.components.OrbitSlider
import dev.orbit.desktop.ui.components.Pill
import dev.orbit.desktop.ui.components.SettingRow
import dev.orbit.desktop.ui.components.Toggle
import dev.orbit.desktop.ui.components.Tone
import dev.orbit.desktop.ui.components.TopBar
import dev.orbit.desktop.ui.components.rememberTicker
import dev.orbit.desktop.ui.theme.Orbit
import dev.orbit.desktop.ui.theme.Radii
import dev.orbit.desktop.ui.theme.Space

@Composable
fun MediaScreen(model: AppModel) {
    val d = model.primaryDevice
    ScreenFrame(scroll = false) {
        TopBar("Media", "Control music on both sides")
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
            PhonePlayer(model, Modifier.weight(1.25f).fillMaxHeight())
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                PcPlayer(model, Modifier.fillMaxWidth().weight(1f))
                OrbitCard(Modifier.fillMaxWidth(), padding = PaddingValues(22.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Label("PC volume", Orbit.type.headline, modifier = Modifier.weight(1f))
                        Label(if (model.system.pcMuted) "Muted" else "${model.system.pcVolume}%", Orbit.type.headline, Orbit.colors.inkMuted)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OIcon(if (model.system.pcMuted) "mute" else "volume", Orbit.colors.inkMuted)
                        Spacer(Modifier.width(12.dp))
                        OrbitSlider(model.system.pcVolume / 100f, { model.system.changePcVolume((it * 100).toInt()) }, Modifier.weight(1f))
                    }
                }
                ListCard(Modifier.fillMaxWidth()) {
                    val s = model.settings.data
                    SettingRow("media", "Share this PC's media", if (d != null) "${d.name} can see and control what's playing here" else "Paired phones can control what's playing here") {
                        Toggle(s.sharePcMedia, { v -> model.settings.update { it.copy(sharePcMedia = v) } })
                    }
                    SettingRow("call", "Pause during calls", "Pause PC media when the phone rings") {
                        Toggle(s.pauseMediaOnCall, { v -> model.settings.update { it.copy(pauseMediaOnCall = v) } })
                    }
                }
            }
        }
    }
}

@Composable
private fun PhonePlayer(model: AppModel, modifier: Modifier) {
    val d = model.primaryDevice
    val s = d?.let { model.media.phone[it.id] }
    val now = if (s?.playing == true) rememberTicker(1000) else System.currentTimeMillis()
    OrbitCard(modifier, tone = Tone.Primary, radius = Radii.xl, padding = PaddingValues(28.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pill(d?.name ?: "No phone", tone = Tone.Accent, icon = "phone")
            Spacer(Modifier.weight(1f))
            s?.source?.takeIf { it.isNotBlank() }?.let { Pill(it, tone = Tone.Primary, textColor = Color.White) }
        }
        Spacer(Modifier.weight(0.5f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Artwork(s?.artworkJpeg, 200.dp, radius = Radii.lg, onPrimary = true)
            Spacer(Modifier.width(26.dp))
            Column(Modifier.weight(1f)) {
                Label("Now playing on ${d?.name ?: "your phone"}", Orbit.type.body, Color.White.copy(alpha = 0.75f))
                Label(s?.title?.ifBlank { null } ?: "Nothing playing", Orbit.type.display, Color.White, maxLines = 2)
                Label(listOf(s?.artist, s?.album).filter { !it.isNullOrBlank() }.joinToString(" · ").ifEmpty { "Start music on the phone" }, Orbit.type.headline, Color.White.copy(alpha = 0.8f), maxLines = 1)
            }
        }
        Spacer(Modifier.weight(1f))
        if (s != null && d != null) {
            val pos = s.position(now)
            if (s.durationMs > 0) {
                OrbitSlider((pos / s.durationMs).toFloat(), { model.media.sendAction(d.id, "seek", it * s.durationMs) }, onPrimary = true)
                Row {
                    Label(Fmt.mmss(pos), Orbit.type.caption, Color.White.copy(alpha = 0.8f))
                    Spacer(Modifier.weight(1f))
                    Label(Fmt.mmss(s.durationMs), Orbit.type.caption, Color.White.copy(alpha = 0.8f))
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircleButton("previous", { model.media.sendAction(d.id, "previous") }, size = 56.dp, tone = Tone.Primary, tint = Color.White)
                Spacer(Modifier.width(10.dp))
                CircleButton(if (s.playing) "pause" else "play", { model.media.sendAction(d.id, "playpause") }, size = 72.dp, tint = Color(0xFF16171C), fill = Color.White, iconSize = 30.dp)
                Spacer(Modifier.width(10.dp))
                CircleButton("next", { model.media.sendAction(d.id, "next") }, size = 56.dp, tone = Tone.Primary, tint = Color.White)
                Spacer(Modifier.width(28.dp))
                OIcon("volume", Color.White)
                Spacer(Modifier.width(12.dp))
                OrbitSlider((s.volume / 100).toFloat(), { model.media.sendAction(d.id, "volume", (it * 100).toDouble()) }, Modifier.weight(1f), onPrimary = true)
            }
        } else {
            Label("When the phone plays music, its controls show up here.", Orbit.type.body, Color.White.copy(alpha = 0.8f))
        }
    }
}

@Composable
private fun PcPlayer(model: AppModel, modifier: Modifier) {
    val s: MediaState? = model.media.pc
    val c = Orbit.colors
    OrbitCard(modifier, radius = Radii.xl, padding = PaddingValues(24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pill("This PC", tone = Tone.Sunken, icon = "computer")
            Spacer(Modifier.weight(1f))
            s?.source?.takeIf { it.isNotBlank() }?.let { Pill(it, tone = Tone.Accent) }
        }
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Artwork(s?.artworkJpeg, 96.dp)
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Label(s?.title ?: "Nothing playing", Orbit.type.title2, maxLines = 2)
                Label(
                    s?.artist?.ifBlank { null } ?: if (Os.isWindows) "Play something in Spotify, a browser or Media Player" else "PC media control is available on Windows",
                    Orbit.type.body, c.inkMuted, maxLines = 2,
                )
            }
        }
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CircleButton("previous", { model.media.pcAction("previous") }, size = 48.dp, tone = Tone.Sunken)
            CircleButton(if (s?.playing == true) "pause" else "play", { model.media.pcAction("playpause") }, size = 58.dp, tone = Tone.Primary)
            CircleButton("next", { model.media.pcAction("next") }, size = 48.dp, tone = Tone.Sunken)
        }
    }
}


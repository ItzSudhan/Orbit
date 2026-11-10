package dev.orbit.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.feature.NotificationMirrorService
import dev.orbit.android.feature.PhoneMediaBridge
import dev.orbit.android.ui.Actions
import dev.orbit.android.ui.Features
import dev.orbit.android.ui.components.Artwork
import dev.orbit.android.ui.components.GlassCard
import dev.orbit.android.ui.components.OrbitScreen
import dev.orbit.android.ui.components.RoundControl
import dev.orbit.android.ui.components.SectionLabel
import dev.orbit.android.ui.components.SettingRow
import dev.orbit.android.ui.components.TopLevelInset
import dev.orbit.android.ui.formatDuration
import dev.orbit.android.ui.theme.OrbitColors
import kotlinx.coroutines.delay
import org.json.JSONObject

@Composable
fun sliderColors() = SliderDefaults.colors(thumbColor = OrbitColors.Accent, activeTrackColor = OrbitColors.Accent, inactiveTrackColor = OrbitColors.AccentSoft)

@Composable
fun MediaScreen(back: () -> Unit) {
    val primary by OrbitRepository.primaryDevice.collectAsStateWithLifecycle()
    val mediaMap by OrbitRepository.macMedia.collectAsStateWithLifecycle()
    val volMap by OrbitRepository.macVolume.collectAsStateWithLifecycle()
    val phoneMedia by PhoneMediaBridge.current.collectAsStateWithLifecycle()
    val listener by NotificationMirrorService.connected.collectAsStateWithLifecycle()
    val d = primary
    val m = d?.let { mediaMap[it.id] }
    LaunchedEffect(d?.id, d?.connected) {
        if (d?.connected == true) { OrbitRepository.send(d.id, "media.request", quiet = true); OrbitRepository.send(d.id, "system.volume.request", quiet = true) }
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(m?.playing) { while (m?.playing == true) { delay(500); now = System.currentTimeMillis() } }

    OrbitScreen("Media", null, feature = Features.Media, subtitle = d?.let { "Playing on ${it.name}" } ?: "No Mac paired", bottomInset = TopLevelInset) {
        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Artwork(m?.artworkB64, 220.dp, 28.dp)
                Spacer(Modifier.height(4.dp))
                Text((m?.source?.ifEmpty { null } ?: "Mac").uppercase(), style = MaterialTheme.typography.labelSmall, color = OrbitColors.Sub)
                Text(m?.title?.ifEmpty { null } ?: "Nothing playing", style = MaterialTheme.typography.headlineSmall, color = OrbitColors.Ink, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(m?.artist?.ifEmpty { null }, m?.album?.ifEmpty { null }).joinToString(" — "), style = MaterialTheme.typography.bodyMedium, color = OrbitColors.Sub, maxLines = 1)
                if (m != null && m.durationMs > 0) {
                    val pos = (m.positionMs + if (m.playing) now - m.receivedAt else 0).coerceIn(0, m.durationMs)
                    var seeking by remember { mutableStateOf<Float?>(null) }
                    Slider(seeking ?: (pos.toFloat() / m.durationMs), { seeking = it }, onValueChangeFinished = {
                        seeking?.let { f -> d?.let { Actions.mediaAction(it, "seek", (f * m.durationMs).toDouble()) } }; seeking = null
                    }, colors = sliderColors())
                    Row(Modifier.fillMaxWidth()) {
                        Text(formatDuration(pos), color = OrbitColors.Sub, style = MaterialTheme.typography.labelSmall)
                        Spacer(Modifier.weight(1f))
                        Text(formatDuration(m.durationMs), color = OrbitColors.Sub, style = MaterialTheme.typography.labelSmall)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoundControl(Icons.Rounded.SkipPrevious, 52.dp) { d?.let { Actions.mediaAction(it, "previous") } }
                    RoundControl(if (m?.playing == true) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, 72.dp, filled = true) { d?.let { Actions.mediaAction(it, "playpause") } }
                    RoundControl(Icons.Rounded.SkipNext, 52.dp) { d?.let { Actions.mediaAction(it, "next") } }
                }
            }
        }
        SectionLabel("Mac volume")
        GlassCard(Modifier.fillMaxWidth()) {
            val v = d?.let { volMap[it.id] }
            var drag by remember { mutableStateOf<Float?>(null) }
            var lastSent by remember { mutableLongStateOf(0L) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton({ d?.let { OrbitRepository.send(it.id, "system.volume", JSONObject().put("muted", !(v?.muted ?: false)).toString()) } }) {
                    Icon(if (v?.muted == true) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp, "Mute", tint = OrbitColors.Accent)
                }
                Slider(drag ?: ((v?.level ?: m?.volume ?: 50) / 100f), { f ->
                    drag = f
                    val t = System.currentTimeMillis()
                    if (t - lastSent > 120) { lastSent = t; d?.let { OrbitRepository.send(it.id, "system.volume", JSONObject().put("level", (f * 100).toInt()).toString(), quiet = true) } }
                }, Modifier.weight(1f), onValueChangeFinished = {
                    drag?.let { f -> d?.let { OrbitRepository.send(it.id, "system.volume", JSONObject().put("level", (f * 100).toInt()).toString(), quiet = true) } }; drag = null
                }, colors = sliderColors())
                Spacer(Modifier.width(8.dp))
                Text("${((drag ?: ((v?.level ?: 50) / 100f)) * 100).toInt()}%", color = OrbitColors.Ink, style = MaterialTheme.typography.labelLarge)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                RoundControl(Icons.Rounded.FastRewind, 44.dp) { d?.let { Actions.mediaAction(it, "seek", ((m?.positionMs ?: 0) - 10_000).coerceAtLeast(0).toDouble()) } }
                RoundControl(Icons.Rounded.FastForward, 44.dp) { d?.let { Actions.mediaAction(it, "seek", ((m?.positionMs ?: 0) + 10_000).toDouble()) } }
            }
        }
        SectionLabel("This phone → Mac")
        GlassCard(Modifier.fillMaxWidth()) {
            SettingRow(
                phoneMedia?.title ?: "Nothing playing on the phone",
                if (!listener) "Grant notification access so your Mac can see and control phone media" else phoneMedia?.let { "${it.source} · ${if (it.playing) "playing" else "paused"}" } ?: "Your Mac sees what plays here",
                Icons.Rounded.PhoneAndroid,
            )
        }
    }
}

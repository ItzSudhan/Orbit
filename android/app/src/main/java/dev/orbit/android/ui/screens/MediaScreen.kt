package dev.orbit.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Forward10
import androidx.compose.material.icons.outlined.Replay10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.feature.NotificationMirrorService
import dev.orbit.android.feature.PhoneMediaBridge
import dev.orbit.android.ui.Actions
import dev.orbit.android.ui.components.Artwork
import dev.orbit.android.ui.components.CircleButton
import dev.orbit.android.ui.components.IconCircle
import dev.orbit.android.ui.components.ListContainer
import dev.orbit.android.ui.components.ListRow
import dev.orbit.android.ui.components.OrbitCard
import dev.orbit.android.ui.components.OrbitScreen
import dev.orbit.android.ui.components.SectionHeader
import dev.orbit.android.ui.components.SegmentPills
import dev.orbit.android.ui.components.StatusChip
import dev.orbit.android.ui.components.Tone
import dev.orbit.android.ui.components.orbitSliderColors
import dev.orbit.android.ui.components.peerNoun
import dev.orbit.android.ui.formatDuration
import dev.orbit.android.ui.theme.Orbit
import dev.orbit.android.ui.theme.OrbitShapes
import dev.orbit.android.ui.theme.OrbitType
import kotlinx.coroutines.delay
import org.json.JSONObject

@Composable
fun MediaScreen() {
    val primary by OrbitRepository.primaryDevice.collectAsStateWithLifecycle()
    val mediaMap by OrbitRepository.macMedia.collectAsStateWithLifecycle()
    val volMap by OrbitRepository.macVolume.collectAsStateWithLifecycle()
    val phoneMedia by PhoneMediaBridge.current.collectAsStateWithLifecycle()
    val listener by NotificationMirrorService.connected.collectAsStateWithLifecycle()
    val d = primary
    val m = d?.let { mediaMap[it.id] }
    val c = Orbit.colors
    LaunchedEffect(d?.id, d?.connected) {
        if (d?.connected == true) { OrbitRepository.send(d.id, "media.request", quiet = true); OrbitRepository.send(d.id, "system.volume.request", quiet = true) }
    }
    // Position ticker: only while something plays (and only while this screen is composed).
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(m?.playing) { while (m?.playing == true) { delay(1000); now = System.currentTimeMillis() } }

    OrbitScreen("Media", null, subtitle = d?.let { "Playing on ${it.name}" } ?: noPeer(null)) {
        OrbitCard(Modifier.fillMaxWidth(), tone = Tone.Primary, radius = OrbitShapes.xl, padding = PaddingValues(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusChip(if (m?.playing == true) "Playing" else "Paused", dotColor = if (m?.playing == true) c.danger else null)
                Spacer(Modifier.weight(1f))
                Text((m?.source?.ifEmpty { null } ?: peerNoun(d).replaceFirstChar { it.uppercase() }), style = OrbitType.label, color = c.primaryInk.copy(alpha = 0.8f))
            }
            Spacer(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Artwork(m?.artworkB64, 230.dp, OrbitShapes.lg, Modifier.widthIn(max = 260.dp).aspectRatio(1f))
            }
            Spacer(Modifier.height(16.dp))
            Text(m?.title?.ifEmpty { null } ?: "Nothing playing", style = OrbitType.title1, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            Text(listOfNotNull(m?.artist?.ifEmpty { null }, m?.album?.ifEmpty { null }).joinToString(" — "), style = OrbitType.body, color = c.primaryInk.copy(alpha = 0.75f), maxLines = 1, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            if (m != null && m.durationMs > 0) {
                val pos = (m.positionMs + if (m.playing) now - m.receivedAt else 0).coerceIn(0, m.durationMs)
                var seeking by remember { mutableStateOf<Float?>(null) }
                Slider(seeking ?: (pos.toFloat() / m.durationMs), { seeking = it }, onValueChangeFinished = {
                    seeking?.let { f -> d?.let { Actions.mediaAction(it, "seek", (f * m.durationMs).toDouble()) } }; seeking = null
                }, colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = c.primarySoft))
                Row(Modifier.fillMaxWidth()) {
                    Text(formatDuration(pos), style = OrbitType.caption, color = c.primaryInk.copy(alpha = 0.75f))
                    Spacer(Modifier.weight(1f))
                    Text(formatDuration(m.durationMs), style = OrbitType.caption, color = c.primaryInk.copy(alpha = 0.75f))
                }
            } else Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                val soft = c.primaryInk.copy(alpha = 0.2f)
                CircleButton(Icons.Outlined.Replay10, "Back 10 s", { d?.let { Actions.mediaAction(it, "seek", ((m?.positionMs ?: 0) - 10_000).coerceAtLeast(0).toDouble()) } }, size = 44.dp, container = soft, tint = c.primaryInk)
                CircleButton(Icons.Rounded.SkipPrevious, "Previous", { d?.let { Actions.mediaAction(it, "previous") } }, size = 54.dp, container = soft, tint = c.primaryInk)
                CircleButton(if (m?.playing == true) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/pause", { d?.let { Actions.mediaAction(it, "playpause") } }, size = 72.dp, container = Color.White, tint = Color(0xFF16171C))
                CircleButton(Icons.Rounded.SkipNext, "Next", { d?.let { Actions.mediaAction(it, "next") } }, size = 54.dp, container = soft, tint = c.primaryInk)
                CircleButton(Icons.Outlined.Forward10, "Forward 10 s", { d?.let { Actions.mediaAction(it, "seek", ((m?.positionMs ?: 0) + 10_000).toDouble()) } }, size = 44.dp, container = soft, tint = c.primaryInk)
            }
        }

        SectionHeader("${peerNoun(d).replaceFirstChar { it.uppercase() }} volume")
        OrbitCard(Modifier.fillMaxWidth()) {
            val v = d?.let { volMap[it.id] }
            var drag by remember { mutableStateOf<Float?>(null) }
            var lastSent by remember { mutableLongStateOf(0L) }
            fun setLevel(level: Int, quiet: Boolean = true) { d?.let { OrbitRepository.send(it.id, "system.volume", JSONObject().put("level", level).toString(), quiet = quiet) } }
            val level = ((drag ?: ((v?.level ?: m?.volume ?: 50) / 100f)) * 100).toInt()
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircleButton(if (v?.muted == true) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp, "Mute", {
                    d?.let { OrbitRepository.send(it.id, "system.volume", JSONObject().put("muted", !(v?.muted ?: false)).toString()) }
                }, size = 46.dp, container = if (v?.muted == true) c.primary else c.surfaceSunken, tint = if (v?.muted == true) c.primaryInk else c.ink)
                Slider(drag ?: ((v?.level ?: m?.volume ?: 50) / 100f), { f ->
                    drag = f
                    val t = System.currentTimeMillis()
                    if (t - lastSent > 120) { lastSent = t; setLevel((f * 100).toInt()) }
                }, Modifier.weight(1f).padding(horizontal = 8.dp), onValueChangeFinished = { drag?.let { f -> setLevel((f * 100).toInt()) }; drag = null }, colors = orbitSliderColors())
                Text("$level%", style = OrbitType.headline, color = c.ink)
            }
            Spacer(Modifier.height(10.dp))
            val presets = listOf(0, 25, 50, 75, 100)
            SegmentPills(presets.map { (if (it == 0) "mute" else "vol") to "$it" }, presets.indexOfFirst { kotlin.math.abs(it - level) <= 3 }, { i -> setLevel(presets[i], quiet = false) }, height = 54.dp)
        }

        SectionHeader("This phone")
        ListContainer {
            ListRow(
                phoneMedia?.title ?: "Nothing playing on the phone",
                subtitle = if (!listener) "Grant notification access so your computer can see and control phone media"
                else phoneMedia?.let { "${it.source} · ${if (it.playing) "playing" else "paused"}" } ?: "Your computer sees what plays here",
                leading = { IconCircle(Icons.Rounded.PhoneAndroid, filled = phoneMedia?.playing == true) },
            )
        }
    }
}


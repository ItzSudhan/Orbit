package dev.orbit.android.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.data.RemoteCommand
import dev.orbit.android.ui.Features
import dev.orbit.android.ui.components.EmptyState
import dev.orbit.android.ui.components.GlassCard
import dev.orbit.android.ui.components.Glow
import dev.orbit.android.ui.components.OrbitScreen
import dev.orbit.android.ui.theme.OrbitColors
import kotlinx.coroutines.launch
import org.json.JSONObject

private fun iconFor(name: String): ImageVector {
    val n = name.lowercase()
    return when {
        "lock" in n -> Icons.Rounded.Lock
        "sleep" in n || "moon" in n || "bed" in n -> Icons.Rounded.Bedtime
        "terminal" in n || "shell" in n -> Icons.Rounded.Terminal
        "music" in n || "play" in n -> Icons.Rounded.MusicNote
        "power" in n || "shut" in n -> Icons.Rounded.PowerSettingsNew
        "mute" in n || "volume" in n || "speaker" in n -> Icons.Rounded.VolumeOff
        "bright" in n || "display" in n || "sun" in n -> Icons.Rounded.Brightness6
        "wallpaper" in n || "photo" in n -> Icons.Rounded.Wallpaper
        "rocket" in n || "launch" in n -> Icons.Rounded.RocketLaunch
        else -> Icons.Rounded.Bolt
    }
}

@Composable
fun CommandsScreen(back: () -> Unit) {
    val primary by OrbitRepository.primaryDevice.collectAsStateWithLifecycle()
    val all by OrbitRepository.commands.collectAsStateWithLifecycle()
    val d = primary
    val list = d?.let { all[it.id] }.orEmpty()
    LaunchedEffect(d?.id, d?.connected) { if (d?.connected == true) OrbitRepository.send(d.id, "command.request", quiet = true) }
    OrbitScreen("Commands", back, feature = Features.Commands, subtitle = "Shortcuts you set up on your Mac", actions = {
        IconButton({ d?.let { OrbitRepository.send(it.id, "command.request") } }) { Icon(Icons.Rounded.Refresh, "Refresh", tint = OrbitColors.Ink) }
    }) {
        if (list.isEmpty()) EmptyState(Icons.Rounded.RocketLaunch, "No commands yet", "Add commands in Orbit on your Mac (Settings › Commands). They show up here as buttons.")
        list.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { c -> CommandTile(c, Modifier.weight(1f)) { d?.let { OrbitRepository.send(it.id, "command.run", JSONObject().put("id", c.id).toString()); OrbitRepository.emit("Ran ${c.name}") } } }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun CommandTile(c: RemoteCommand, modifier: Modifier, onRun: () -> Unit) {
    val pulse = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    GlassCard(modifier.graphicsLayer { scaleX = pulse.value; scaleY = pulse.value }, onClick = {
        onRun(); scope.launch { pulse.snapTo(0.9f); pulse.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 500f)) }
    }) {
        val emoji = c.icon.isNotEmpty() && c.icon.codePointAt(0) > 0x2000 && c.icon.length <= 4
        Glow(OrbitColors.Teal, 52.dp, Modifier.size(52.dp)) {
            if (emoji) Text(c.icon, fontSize = 24.sp) else Icon(iconFor(c.icon + " " + c.name), null, tint = OrbitColors.Teal, modifier = Modifier.size(26.dp))
        }
        Text(c.name, style = MaterialTheme.typography.titleSmall, color = OrbitColors.Ink, modifier = Modifier.padding(top = 12.dp).fillMaxWidth(), textAlign = TextAlign.Start, maxLines = 2)
    }
}

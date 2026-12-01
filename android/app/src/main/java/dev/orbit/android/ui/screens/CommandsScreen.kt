package dev.orbit.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Brightness6
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.ui.components.CircleButton
import dev.orbit.android.ui.components.EmptyState
import dev.orbit.android.ui.components.IconCircle
import dev.orbit.android.ui.components.ListRow
import dev.orbit.android.ui.components.OrbitLazyScreen
import dev.orbit.android.ui.components.groupedRow
import dev.orbit.android.ui.components.peerNoun
import dev.orbit.android.ui.theme.Orbit
import org.json.JSONObject

private fun iconFor(name: String): ImageVector {
    val n = name.lowercase()
    return when {
        "lock" in n -> Icons.Outlined.Lock
        "sleep" in n || "moon" in n || "bed" in n -> Icons.Outlined.Bedtime
        "terminal" in n || "shell" in n -> Icons.Outlined.Terminal
        "music" in n || "play" in n -> Icons.Outlined.MusicNote
        "power" in n || "shut" in n -> Icons.Outlined.PowerSettingsNew
        "mute" in n || "volume" in n || "speaker" in n -> Icons.Outlined.VolumeOff
        "bright" in n || "display" in n || "sun" in n -> Icons.Outlined.Brightness6
        "wallpaper" in n || "photo" in n -> Icons.Outlined.Wallpaper
        "rocket" in n || "launch" in n -> Icons.Outlined.RocketLaunch
        else -> Icons.Outlined.Bolt
    }
}

@Composable
fun CommandsScreen(back: () -> Unit) {
    val primary by OrbitRepository.primaryDevice.collectAsStateWithLifecycle()
    val all by OrbitRepository.commands.collectAsStateWithLifecycle()
    val d = primary
    val list = d?.let { all[it.id] }.orEmpty()
    val c = Orbit.colors
    LaunchedEffect(d?.id, d?.connected) { if (d?.connected == true) OrbitRepository.send(d.id, "command.request", quiet = true) }
    OrbitLazyScreen(
        "Commands", back, subtitle = "Shortcuts set up on your ${peerNoun(d)}", gap = 0.dp,
        action = { CircleButton(Icons.Outlined.Refresh, "Refresh", { d?.let { OrbitRepository.send(it.id, "command.request") } }, size = 50.dp) },
    ) {
        if (list.isEmpty()) item(key = "empty") {
            EmptyState(Icons.Outlined.RocketLaunch, "No commands yet", "Add commands in Orbit on your ${peerNoun(d)} (Settings › Commands). They show up here as buttons.")
        }
        itemsIndexed(list, key = { _, cmd -> cmd.id }) { i, cmd ->
            val run = { d?.let { OrbitRepository.send(it.id, "command.run", JSONObject().put("id", cmd.id).toString()); OrbitRepository.emit("Ran ${cmd.name}") }; Unit }
            Column(Modifier.fillMaxWidth().groupedRow(i, list.lastIndex, c.surface)) {
                ListRow(
                    cmd.name, subtitle = "Runs on ${d?.name ?: "your computer"}", divider = i > 0, onClick = run,
                    leading = {
                        val emoji = cmd.icon.isNotEmpty() && cmd.icon.codePointAt(0) > 0x2000 && cmd.icon.length <= 4
                        if (emoji) Box(Modifier.size(42.dp).background(c.surfaceSunken, CircleShape), contentAlignment = Alignment.Center) { Text(cmd.icon, fontSize = 20.sp) }
                        else IconCircle(iconFor(cmd.icon + " " + cmd.name))
                    },
                    trailing = { CircleButton(Icons.Rounded.PlayArrow, "Run", run, size = 40.dp, container = c.primary, tint = c.primaryInk) },
                )
            }
        }
    }
}

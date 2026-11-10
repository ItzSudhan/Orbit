package dev.orbit.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.ui.Actions
import dev.orbit.android.ui.Features
import dev.orbit.android.ui.components.FeatureTile
import dev.orbit.android.ui.components.OrbitScreen
import dev.orbit.android.ui.components.SectionLabel
import dev.orbit.android.ui.theme.OrbitColors

/** "See all": every capability, grouped. */
@Composable
fun ActionsScreen(back: () -> Unit, go: (String) -> Unit) {
    val primary by OrbitRepository.primaryDevice.collectAsStateWithLifecycle()
    var share by remember { mutableStateOf(false) }
    val onShare = { if (primary != null) share = true else OrbitRepository.emit("No paired Mac", true) }
    OrbitScreen("All actions", back, subtitle = primary?.let { "For ${it.name}" } ?: "Pair a Mac to use these") {
        Features.groups.forEach { (group, items) ->
            SectionLabel(group)
            items.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { f ->
                        FeatureTile(f, Modifier.weight(1f)) { runFeature(f.route, go, onShare) }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        Text("Tip: edit Quick Settings to add the Send clipboard and Mac screenshot tiles.", color = OrbitColors.Sub)
    }
    if (share) primary?.let { ShareLinkDialog(it) { share = false } }
}

/** Shared dispatcher for feature tiles (routes vs one-tap actions). */
fun runFeature(route: String, go: (String) -> Unit, onShare: () -> Unit) {
    val d = OrbitRepository.primary()
    when (route) {
        "ping" -> d?.let { Actions.ping(it) } ?: OrbitRepository.emit("No paired Mac", true)
        "share" -> onShare()
        "screenshot" -> d?.let { if (OrbitRepository.send(it.id, "screen.capture")) OrbitRepository.emit("Capturing ${it.name}'s screen…") } ?: OrbitRepository.emit("No paired Mac", true)
        else -> go(route)
    }
}

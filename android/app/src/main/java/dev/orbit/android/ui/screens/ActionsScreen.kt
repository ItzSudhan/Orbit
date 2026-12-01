package dev.orbit.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.ui.Features
import dev.orbit.android.ui.components.IconTile
import dev.orbit.android.ui.components.OrbitCard
import dev.orbit.android.ui.components.OrbitScreen
import dev.orbit.android.ui.components.SearchField
import dev.orbit.android.ui.theme.Orbit
import dev.orbit.android.ui.theme.OrbitType

/** "All actions": every capability, grouped, as IconTile grids. */
@Composable
fun ActionsScreen(back: () -> Unit, go: (String) -> Unit) {
    val primary by OrbitRepository.primaryDevice.collectAsStateWithLifecycle()
    var share by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val onShare = { if (primary != null) share = true else OrbitRepository.emit("No paired computer", true) }
    val c = Orbit.colors
    OrbitScreen("All actions", back, subtitle = primary?.let { "For ${it.name}" } ?: "Pair a computer to use these") {
        SearchField(query, { query = it }, "Search actions…")
        Features.groups.forEach { (group, items0) ->
            val items = items0.filter { query.isBlank() || it.title.contains(query, true) || it.subtitle.contains(query, true) }
            if (items.isEmpty()) return@forEach
            OrbitCard(Modifier.fillMaxWidth(), padding = PaddingValues(start = 12.dp, end = 12.dp, top = 16.dp, bottom = 12.dp)) {
                Text(group, style = OrbitType.headline, color = c.ink, modifier = Modifier.padding(start = 8.dp, bottom = 12.dp))
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val cols = (maxWidth / 88.dp).toInt().coerceIn(3, 8)
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        items.chunked(cols).forEach { row ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                                row.forEach { f ->
                                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                        IconTile(f.icon, f.title, { runFeature(f.route, go, onShare) }, size = 56.dp)
                                    }
                                }
                                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }
        Text("Tip: add the Send clipboard and Screenshot tiles to Quick Settings.", style = OrbitType.caption, color = c.inkMuted, modifier = Modifier.padding(horizontal = 6.dp))
    }
    if (share) primary?.let { ShareLinkDialog(it) { share = false } }
}

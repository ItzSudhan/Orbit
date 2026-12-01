package dev.orbit.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.DesktopAccessDisabled
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.ui.components.OrbitCard
import dev.orbit.android.ui.components.OrbitScreen
import dev.orbit.android.ui.components.PrimaryButton
import dev.orbit.android.ui.components.ProgressRing
import dev.orbit.android.ui.components.SectionHeader
import dev.orbit.android.ui.components.SegmentPills
import dev.orbit.android.ui.components.StatTile
import dev.orbit.android.ui.components.StatusChip
import dev.orbit.android.ui.components.Tone
import dev.orbit.android.ui.components.peerNoun
import dev.orbit.android.ui.theme.Orbit
import dev.orbit.android.ui.theme.OrbitShapes
import dev.orbit.android.ui.theme.OrbitType
import kotlinx.coroutines.delay
import org.json.JSONObject

private data class PowerAction(val id: String, val label: String, val icon: ImageVector, val confirm: Boolean, val delayable: Boolean)

private val actions = listOf(
    PowerAction("lock", "Lock", Icons.Outlined.Lock, false, false),
    PowerAction("sleep", "Sleep", Icons.Outlined.Bedtime, false, true),
    PowerAction("displaysleep", "Display off", Icons.Outlined.DesktopAccessDisabled, false, false),
    PowerAction("screensaver", "Screen saver", Icons.Outlined.Wallpaper, false, false),
    PowerAction("restart", "Restart", Icons.Outlined.RestartAlt, true, true),
    PowerAction("shutdown", "Shut down", Icons.Outlined.PowerSettingsNew, true, true),
    PowerAction("logout", "Log out", Icons.AutoMirrored.Outlined.Logout, true, true),
)

private val delays = listOf(0, 60, 300, 900, 1800)

@Composable
fun PowerScreen(back: () -> Unit) {
    val primary by OrbitRepository.primaryDevice.collectAsStateWithLifecycle()
    val pending by OrbitRepository.pendingPower.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf<PowerAction?>(null) }
    var delayIdx by remember { mutableIntStateOf(0) }
    val d = primary
    val c = Orbit.colors
    fun fire(a: PowerAction, delaySec: Int) {
        val dev = d ?: return
        val body = JSONObject().put("action", a.id).apply { if (delaySec > 0) put("delaySec", delaySec) }
        if (OrbitRepository.send(dev.id, "system.power", body.toString())) {
            OrbitRepository.pendingPower.value = if (delaySec > 0) a.id to (System.currentTimeMillis() + delaySec * 1000L) else null
            if (delaySec == 0) OrbitRepository.emit("${a.label} sent to ${dev.name}")
        }
    }
    OrbitScreen("Power", back, subtitle = d?.name ?: noPeer(null)) {
        pending?.let { (action, at) ->
            var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
            val total = remember(at) { (at - System.currentTimeMillis()).coerceAtLeast(1) }
            LaunchedEffect(at) { while (System.currentTimeMillis() < at) { delay(1000); now = System.currentTimeMillis() }; OrbitRepository.pendingPower.value = null }
            val left = ((at - now) / 1000).coerceAtLeast(0)
            OrbitCard(Modifier.fillMaxWidth(), tone = Tone.Primary, radius = OrbitShapes.xl) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        StatusChip("Scheduled", dotColor = c.danger)
                        Spacer(Modifier.height(10.dp))
                        Text(actions.firstOrNull { it.id == action }?.label ?: action, style = OrbitType.title1)
                        Text("on ${d?.name ?: "your computer"}", style = OrbitType.body, color = c.primaryInk.copy(alpha = 0.8f))
                    }
                    ProgressRing((at - now).toFloat() / total, size = 84.dp, color = androidx.compose.ui.graphics.Color.White, track = c.primarySoft) {
                        Text("${left / 60}:${(left % 60).toString().padStart(2, '0')}", style = OrbitType.headline, color = c.primaryInk)
                    }
                }
                Spacer(Modifier.height(14.dp))
                PrimaryButton("Cancel", { d?.let { OrbitRepository.send(it.id, "system.power.cancel") }; OrbitRepository.pendingPower.value = null }, Modifier.fillMaxWidth(), tone = Tone.Raised)
            }
        }
        SectionHeader("When")
        SegmentPills(delays.map { s -> if (s == 0) null to "Now" else "in" to "${s / 60} min" }, delayIdx, { delayIdx = it })
        Text("Delays apply to sleep, restart, shut down and log out.", style = OrbitType.caption, color = c.inkMuted, modifier = Modifier.padding(horizontal = 6.dp))
        SectionHeader("Actions")
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cols = (maxWidth / 160.dp).toInt().coerceIn(2, 4)
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                actions.chunked(cols).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { a ->
                            StatTile(
                                a.icon, a.label, Modifier.weight(1f),
                                caption = if (a.confirm) "Asks first" else "Instant",
                                tone = if (a.id == "shutdown") Tone.Primary else Tone.Surface,
                                onClick = {
                                    val delaySec = if (a.delayable) delays[delayIdx] else 0
                                    if (d?.connected != true) OrbitRepository.emit("Not connected", true) else if (a.confirm) confirm = a else fire(a, delaySec)
                                },
                            )
                        }
                        repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        Text("Some actions need Orbit on your ${peerNoun(d)} to have the right system permissions.", style = OrbitType.caption, color = c.inkMuted, modifier = Modifier.padding(horizontal = 6.dp))
    }
    confirm?.let { a ->
        val delaySec = if (a.delayable) delays[delayIdx] else 0
        ModalBottomSheet(onDismissRequest = { confirm = null }, containerColor = c.surface) {
            Column(Modifier.fillMaxWidth().padding(24.dp).navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(76.dp).background(c.primary, CircleShape), contentAlignment = Alignment.Center) { Icon(a.icon, null, tint = c.primaryInk, modifier = Modifier.size(34.dp)) }
                Text("${a.label} ${d?.name ?: "computer"}?", style = OrbitType.title2, color = c.ink, textAlign = TextAlign.Center)
                Text(if (delaySec > 0) "In ${delaySec / 60} min. Unsaved work may be lost." else "Unsaved work may be lost.", style = OrbitType.body, color = c.inkMuted)
                SegmentPills(delays.map { s -> if (s == 0) null to "Now" else "in" to "${s / 60}m" }, delayIdx, { delayIdx = it }, height = 52.dp)
                PrimaryButton(if (delaySec > 0) "${a.label} in ${delaySec / 60} min" else "${a.label} now", { fire(a, delaySec); confirm = null }, Modifier.fillMaxWidth(), a.icon, danger = a.id == "shutdown")
                PrimaryButton("Cancel", { confirm = null }, Modifier.fillMaxWidth(), tone = Tone.Sunken)
            }
        }
    }
}


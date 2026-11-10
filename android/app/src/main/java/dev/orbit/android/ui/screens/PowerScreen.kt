package dev.orbit.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.DesktopAccessDisabled
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.ui.Features
import dev.orbit.android.ui.components.GlassButton
import dev.orbit.android.ui.components.GlassCard
import dev.orbit.android.ui.components.GradientButton
import dev.orbit.android.ui.components.OrbitScreen
import dev.orbit.android.ui.components.SectionLabel
import dev.orbit.android.ui.theme.OrbitColors
import kotlinx.coroutines.delay
import org.json.JSONObject

private data class PowerAction(val id: String, val label: String, val icon: ImageVector, val color: Color, val confirm: Boolean)

private val actions = listOf(
    PowerAction("shutdown", "Shut down", Icons.Rounded.PowerSettingsNew, OrbitColors.Red, true),
    PowerAction("restart", "Restart", Icons.Rounded.RestartAlt, OrbitColors.Orange, true),
    PowerAction("sleep", "Sleep", Icons.Rounded.Bedtime, OrbitColors.Accent, false),
    PowerAction("lock", "Lock", Icons.Rounded.Lock, OrbitColors.Blue, false),
    PowerAction("logout", "Log out", Icons.AutoMirrored.Rounded.Logout, OrbitColors.Purple, true),
    PowerAction("screensaver", "Screen saver", Icons.Rounded.Wallpaper, OrbitColors.Teal, false),
    PowerAction("displaysleep", "Display off", Icons.Rounded.DesktopAccessDisabled, OrbitColors.Sub, false),
)

@Composable
fun PowerScreen(back: () -> Unit) {
    val primary by OrbitRepository.primaryDevice.collectAsStateWithLifecycle()
    val pending by OrbitRepository.pendingPower.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf<PowerAction?>(null) }
    val d = primary
    fun fire(a: PowerAction, delaySec: Int) {
        val dev = d ?: return
        val body = JSONObject().put("action", a.id).apply { if (delaySec > 0) put("delaySec", delaySec) }
        if (OrbitRepository.send(dev.id, "system.power", body.toString())) {
            OrbitRepository.pendingPower.value = if (delaySec > 0) a.id to (System.currentTimeMillis() + delaySec * 1000L) else null
            if (delaySec == 0) OrbitRepository.emit("${a.label} sent to ${dev.name}")
        }
    }
    OrbitScreen("Power", back, feature = Features.Power, subtitle = d?.let { "Control ${it.name}" } ?: "No Mac paired") {
        pending?.let { (action, at) ->
            var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
            LaunchedEffect(at) { while (System.currentTimeMillis() < at) { delay(250); now = System.currentTimeMillis() }; OrbitRepository.pendingPower.value = null }
            val left = ((at - now) / 1000).coerceAtLeast(0)
            GlassCard(Modifier.fillMaxWidth(), tint = OrbitColors.Red.copy(alpha = 0.05f)) {
                Text("${actions.firstOrNull { it.id == action }?.label ?: action} in ${left / 60}:${(left % 60).toString().padStart(2, '0')}", style = MaterialTheme.typography.headlineSmall, color = OrbitColors.Ink)
                Spacer(Modifier.height(10.dp))
                GradientButton("Cancel", Modifier.fillMaxWidth(), colors = listOf(OrbitColors.Red, OrbitColors.Pink)) {
                    d?.let { OrbitRepository.send(it.id, "system.power.cancel") }; OrbitRepository.pendingPower.value = null
                }
            }
        }
        actions.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { a ->
                    GlassCard(Modifier.weight(1f), onClick = { if (d?.connected != true) OrbitRepository.emit("Not connected", true) else if (a.confirm) confirm = a else fire(a, 0) }) {
                        Box(Modifier.size(54.dp).clip(CircleShape).background(a.color.copy(alpha = 0.13f)), contentAlignment = Alignment.Center) {
                            Icon(a.icon, null, tint = a.color, modifier = Modifier.size(28.dp))
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(a.label, style = MaterialTheme.typography.titleMedium, color = OrbitColors.Ink)
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        SectionLabel("Notes")
        Text("Shut down, restart and log out ask for confirmation and can be delayed. Some actions need Orbit for Mac to have Accessibility / Automation permission.", color = OrbitColors.Sub, style = MaterialTheme.typography.bodySmall)
    }
    confirm?.let { a ->
        ModalBottomSheet(onDismissRequest = { confirm = null }, containerColor = Color.White) {
            Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(72.dp).clip(CircleShape).background(a.color.copy(alpha = 0.13f)), contentAlignment = Alignment.Center) { Icon(a.icon, null, tint = a.color, modifier = Modifier.size(36.dp)) }
                Text("${a.label} ${d?.name ?: "Mac"}?", style = MaterialTheme.typography.headlineSmall, color = OrbitColors.Ink, textAlign = TextAlign.Center)
                Text("Unsaved work on the Mac may be lost.", color = OrbitColors.Sub)
                GradientButton("${a.label} now", Modifier.fillMaxWidth(), a.icon, colors = listOf(a.color, a.color.copy(alpha = 0.8f))) { fire(a, 0); confirm = null }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassButton("In 1 min", Modifier.weight(1f)) { fire(a, 60); confirm = null }
                    GlassButton("In 5 min", Modifier.weight(1f)) { fire(a, 300); confirm = null }
                }
                GlassButton("Cancel", Modifier.fillMaxWidth(), tint = OrbitColors.Sub) { confirm = null }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

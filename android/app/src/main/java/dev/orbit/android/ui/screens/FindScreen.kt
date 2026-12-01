package dev.orbit.android.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.feature.Ringer
import dev.orbit.android.ui.Actions
import dev.orbit.android.ui.components.IconCircle
import dev.orbit.android.ui.components.ListRow
import dev.orbit.android.ui.components.LocalAnimationsEnabled
import dev.orbit.android.ui.components.OrbitCard
import dev.orbit.android.ui.components.OrbitScreen
import dev.orbit.android.ui.components.Pill
import dev.orbit.android.ui.components.StatusChip
import dev.orbit.android.ui.components.Tone
import dev.orbit.android.ui.components.orbitArcs
import dev.orbit.android.ui.components.peerNoun
import dev.orbit.android.ui.components.pressable
import dev.orbit.android.ui.components.rememberAnimTime
import dev.orbit.android.ui.theme.Orbit
import dev.orbit.android.ui.theme.OrbitShapes
import dev.orbit.android.ui.theme.OrbitType

@Composable
fun FindScreen(back: () -> Unit) {
    val primary by OrbitRepository.primaryDevice.collectAsStateWithLifecycle()
    val ringing by OrbitRepository.ringing.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var active by remember { mutableStateOf(false) }
    // Pulses animate only while ringing and the screen is resumed.
    val time = rememberAnimTime(active && LocalAnimationsEnabled.current)
    val d = primary
    val c = Orbit.colors
    OrbitScreen("Find", back, subtitle = d?.name ?: noPeer(null)) {
        OrbitCard(Modifier.fillMaxWidth(), tone = Tone.Primary, radius = OrbitShapes.xl, padding = PaddingValues(22.dp)) {
            StatusChip(if (active) "Ringing" else if (d?.connected == true) "Ready" else "Offline", dotColor = if (active) c.danger else if (d?.connected == true) c.success else c.inkFaint)
            Spacer(Modifier.height(10.dp))
            Text("Ring your ${peerNoun(d)}", style = OrbitType.title1)
            Text(d?.let { "${it.name} plays a loud sound until you stop it." } ?: "Pair a computer first.", style = OrbitType.body, color = c.primaryInk.copy(alpha = 0.8f))
            Box(Modifier.fillMaxWidth().height(260.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(260.dp)) {
                    orbitArcs(Color.White.copy(alpha = 0.08f))
                    val t = time.value
                    for (k in 0 until 3) {
                        val p = if (active) ((t / 1.4f) + k / 3f) % 1f else 0.25f + k * 0.25f
                        drawCircle(Color.White.copy(alpha = (1 - p) * if (active) 0.5f else 0.18f), size.minDimension / 2 * (0.4f + 0.6f * p), style = Stroke(1.5.dp.toPx()))
                    }
                }
                Column(
                    Modifier.size(140.dp).pressable({
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        d?.let { if (active) Actions.stopRing(it) else Actions.ring(it) }
                        active = !active
                    }, enabled = d?.connected == true, pressedScale = 0.94f, shape = CircleShape).background(Color.White, CircleShape),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                ) {
                    Icon(if (active) Icons.Rounded.Stop else Icons.Outlined.WifiTethering, null, tint = if (active) c.danger else Color(0xFF16171C), modifier = Modifier.size(44.dp))
                    Text(if (active) "Stop" else "Ring", style = OrbitType.headline, color = Color(0xFF16171C), textAlign = TextAlign.Center)
                }
            }
        }
        OrbitCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = 6.dp)) {
            ListRow(
                "Find this phone", subtitle = "Your computer can ring this phone at full alarm volume, even on silent.", subtitleLines = 3,
                leading = { IconCircle(Icons.Rounded.PhoneAndroid, filled = true) },
            )
            ListRow(
                if (ringing) "Ringing now" else "Test the alarm", subtitle = "Plays the find-my-phone sound here", divider = true,
                leading = { IconCircle(Icons.Outlined.NotificationsActive) },
                trailing = { Pill(if (ringing) "Stop" else "Test", tone = if (ringing) Tone.Accent else Tone.Primary, height = 34.dp, onClick = { if (ringing) Ringer.stop(ctx) else Ringer.start(ctx, "Test") }) },
            )
        }
    }
}

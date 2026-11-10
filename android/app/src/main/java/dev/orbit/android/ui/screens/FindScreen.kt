package dev.orbit.android.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.feature.Ringer
import dev.orbit.android.ui.Actions
import dev.orbit.android.ui.Features
import dev.orbit.android.ui.components.GlassButton
import dev.orbit.android.ui.components.GlassCard
import dev.orbit.android.ui.components.OrbitScreen
import dev.orbit.android.ui.components.SettingRow
import dev.orbit.android.ui.components.rememberAnimTime
import dev.orbit.android.ui.theme.OrbitColors

@Composable
fun FindScreen(back: () -> Unit) {
    val primary by OrbitRepository.primaryDevice.collectAsStateWithLifecycle()
    val ringing by OrbitRepository.ringing.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var active by remember { mutableStateOf(false) }
    val time = rememberAnimTime()
    val d = primary
    OrbitScreen("Find", back, feature = Features.Find, subtitle = d?.let { "Make ${it.name} play a sound" } ?: "No Mac paired") {
        Box(Modifier.fillMaxWidth().size(300.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(300.dp)) {
                val t = time.value
                for (k in 0 until 3) {
                    val p = ((t / (if (active) 1.4f else 3f)) + k / 3f) % 1f
                    drawCircle(OrbitColors.Pink.copy(alpha = (1 - p) * if (active) 0.5f else 0.2f), size.minDimension / 2 * (0.35f + 0.65f * p), style = Stroke(2.dp.toPx()))
                }
            }
            Box(
                Modifier.size(150.dp).shadow(24.dp, CircleShape, ambientColor = OrbitColors.Pink, spotColor = OrbitColors.Pink).clip(CircleShape)
                    .background(Brush.linearGradient(listOf(Color(0xFFFF7AA8), OrbitColors.Pink)))
                    .clickable(enabled = d?.connected == true) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        d?.let { if (active) Actions.stopRing(it) else Actions.ring(it) }
                        active = !active
                    },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(if (active) Icons.Rounded.Stop else Icons.Rounded.WifiTethering, null, tint = Color.White, modifier = Modifier.size(52.dp))
                    Text(if (active) "Stop" else "Ring Mac", color = Color.White, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        GlassCard(Modifier.fillMaxWidth()) {
            SettingRow("Find this phone from your Mac", "Your Mac can ring this phone at full alarm volume, even on silent.", Icons.Rounded.PhoneAndroid)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassButton(if (ringing) "Stop ringing" else "Test ring", Modifier.weight(1f), Icons.Rounded.NotificationsActive) {
                    if (ringing) Ringer.stop(ctx) else Ringer.start(ctx, "Test")
                }
            }
        }
    }
}


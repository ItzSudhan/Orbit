package dev.orbit.android.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.ui.theme.MonoDigits
import dev.orbit.android.ui.theme.OrbitColors
import kotlinx.coroutines.delay

/** In-app pairing UI (incoming SAS confirmation, outgoing "confirm on Mac", QR progress). */
@Composable
fun PairingOverlay() {
    val req by OrbitRepository.pairRequest.collectAsStateWithLifecycle()
    val qr by OrbitRepository.qrPairing.collectAsStateWithLifecycle()
    val devices by OrbitRepository.devices.collectAsStateWithLifecycle()
    val visible = req != null || qr != null
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(req?.incoming, req?.sas) { if (req?.incoming == true) haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
    val dismiss = {
        req?.let { r -> if (r.incoming) OrbitRepository.call("Reject pairing", quiet = true) { it.rejectPairing(r.device.id) } }
        OrbitRepository.pairRequest.value = null
        OrbitRepository.qrPairing.value = null
    }
    if (visible) BackHandler { dismiss() }
    AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier.fillMaxSize().background(Color(0x661B1E3C))
                .clickable(remember { MutableInteractionSource() }, null) {},
            contentAlignment = Alignment.Center,
        ) {
            AnimatedVisibility(visible, enter = scaleIn(spring(dampingRatio = 0.6f), initialScale = 0.8f) + fadeIn(), exit = scaleOut() + fadeOut()) {
                val r = req
                val name = r?.device?.name ?: qr?.let { devices[it]?.name } ?: "your Mac"
                GlassCard(Modifier.padding(24.dp).fillMaxWidth(), padding = PaddingValues(26.dp)) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Glow(OrbitColors.Violet, 96.dp, Modifier.size(96.dp)) {
                            Icon(Icons.Rounded.Laptop, null, tint = OrbitColors.Accent, modifier = Modifier.size(44.dp))
                        }
                        when {
                            r != null && r.incoming -> {
                                Text("Pair with $name?", style = MaterialTheme.typography.headlineSmall, color = OrbitColors.Ink, textAlign = TextAlign.Center)
                                Text("Make sure $name shows the same code.", style = MaterialTheme.typography.bodyMedium, color = OrbitColors.TextLo, textAlign = TextAlign.Center)
                                SasDigits(r.sas)
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    GlassButton("Reject", Modifier.weight(1f), Icons.Rounded.Close, tint = OrbitColors.Red) { dismiss() }
                                    GradientButton("Accept", Modifier.weight(1f), Icons.Rounded.Check, colors = listOf(OrbitColors.Teal, OrbitColors.Cyan)) {
                                        OrbitRepository.call("Accept pairing") { it.acceptPairing(r.device.id) }
                                        OrbitRepository.pairRequest.value = null
                                    }
                                }
                            }
                            r != null && qr == r.device.id -> {
                                Text("Pairing with $name", style = MaterialTheme.typography.headlineSmall, color = OrbitColors.Ink)
                                Text("Secure code ${r.sas.chunked(3).joinToString(" ")} · confirming automatically", color = OrbitColors.TextLo, textAlign = TextAlign.Center)
                                CircularProgressIndicator(color = OrbitColors.Cyan)
                            }
                            r != null -> {
                                Text("Confirm on $name", style = MaterialTheme.typography.headlineSmall, color = OrbitColors.Ink)
                                Text("Accept the request on your Mac if it shows this code:", color = OrbitColors.TextLo, textAlign = TextAlign.Center)
                                SasDigits(r.sas)
                                GlassButton("Hide", Modifier.fillMaxWidth()) { OrbitRepository.pairRequest.value = null }
                            }
                            else -> {
                                Text("Reaching $name…", style = MaterialTheme.typography.headlineSmall, color = OrbitColors.Ink)
                                Text("Trying every address and the relay. This can take a few seconds.", color = OrbitColors.TextLo, textAlign = TextAlign.Center)
                                CircularProgressIndicator(color = OrbitColors.Cyan)
                                GlassButton("Hide", Modifier.fillMaxWidth()) { OrbitRepository.qrPairing.value = null }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SasDigits(sas: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        sas.forEachIndexed { i, ch ->
            if (i == 3) Spacer(Modifier.width(10.dp))
            val anim = remember(sas) { Animatable(0f) }
            LaunchedEffect(sas) { delay(i * 70L); anim.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 300f)) }
            Box(
                Modifier
                    .graphicsLayer { scaleX = anim.value; scaleY = anim.value; alpha = anim.value.coerceIn(0f, 1f) }
                    .size(width = 40.dp, height = 54.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(OrbitColors.AccentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Text(ch.toString(), style = MonoDigits, fontSize = 30.sp, color = OrbitColors.AccentDeep)
            }
        }
    }
}

@Composable
fun OrbitSnackbar(data: SnackbarData) {
    val error = data.visuals.message.contains("fail", true) || data.visuals.message.contains("not ", true)
    Row(
        Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp), tint = if (error) OrbitColors.Red.copy(alpha = 0.06f) else Color.Transparent)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (error) Icons.Rounded.ErrorOutline else Icons.Rounded.Check, null, tint = if (error) OrbitColors.Red else OrbitColors.Lime, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(data.visuals.message, color = OrbitColors.Ink, style = MaterialTheme.typography.bodyMedium)
    }
    Spacer(Modifier.height(4.dp))
}

package dev.orbit.android.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.ui.theme.Orbit
import dev.orbit.android.ui.theme.OrbitShapes
import dev.orbit.android.ui.theme.OrbitType
import kotlinx.coroutines.delay

/** In-app pairing UI (incoming SAS confirmation, outgoing "confirm on computer", QR progress). */
@Composable
fun PairingOverlay() {
    val req by OrbitRepository.pairRequest.collectAsStateWithLifecycle()
    val qr by OrbitRepository.qrPairing.collectAsStateWithLifecycle()
    val devices by OrbitRepository.devices.collectAsStateWithLifecycle()
    val visible = req != null || qr != null
    val haptic = LocalHapticFeedback.current
    val c = Orbit.colors
    LaunchedEffect(req?.incoming, req?.sas) { if (req?.incoming == true) haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
    val dismiss = {
        req?.let { r -> if (r.incoming) OrbitRepository.call("Reject pairing", quiet = true) { it.rejectPairing(r.device.id) } }
        OrbitRepository.pairRequest.value = null
        OrbitRepository.qrPairing.value = null
    }
    if (visible) BackHandler { dismiss() }
    AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier.fillMaxSize().background(Color(0x8012141C)).clickable(remember { MutableInteractionSource() }, null) {},
            contentAlignment = Alignment.Center,
        ) {
            AnimatedVisibility(visible, enter = scaleIn(spring(dampingRatio = 0.8f, stiffness = 380f), initialScale = 0.9f) + fadeIn(), exit = scaleOut(targetScale = 0.95f) + fadeOut()) {
                val r = req
                val dev = r?.device ?: qr?.let { devices[it] }
                val name = dev?.name ?: "your computer"
                OrbitCard(Modifier.padding(20.dp).widthIn(max = 460.dp).fillMaxWidth(), radius = OrbitShapes.xl, padding = PaddingValues(24.dp)) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Box(Modifier.size(84.dp).background(c.primary, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(deviceIcon(dev), null, tint = c.primaryInk, modifier = Modifier.size(40.dp))
                        }
                        when {
                            r != null && r.incoming -> {
                                Text("Pair with $name?", style = OrbitType.title2, color = c.ink, textAlign = TextAlign.Center)
                                Text("Make sure $name shows the same code.", style = OrbitType.body, color = c.inkMuted, textAlign = TextAlign.Center)
                                SasDigits(r.sas)
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    PrimaryButton("Reject", { dismiss() }, Modifier.weight(1f), Icons.Rounded.Close, tone = Tone.Sunken)
                                    PrimaryButton("Accept", {
                                        OrbitRepository.call("Accept pairing") { it.acceptPairing(r.device.id) }
                                        OrbitRepository.pairRequest.value = null
                                    }, Modifier.weight(1f), Icons.Rounded.Check)
                                }
                            }
                            r != null && qr == r.device.id -> {
                                Text("Pairing with $name", style = OrbitType.title2, color = c.ink, textAlign = TextAlign.Center)
                                Text("Secure code ${r.sas.chunked(3).joinToString(" ")} · confirming automatically", style = OrbitType.body, color = c.inkMuted, textAlign = TextAlign.Center)
                                CircularProgressIndicator(color = c.primary, trackColor = c.surfaceSunken)
                            }
                            r != null -> {
                                Text("Confirm on $name", style = OrbitType.title2, color = c.ink, textAlign = TextAlign.Center)
                                Text("Accept the request on your ${peerNoun(dev)} if it shows this code:", style = OrbitType.body, color = c.inkMuted, textAlign = TextAlign.Center)
                                SasDigits(r.sas)
                                PrimaryButton("Hide", { OrbitRepository.pairRequest.value = null }, Modifier.fillMaxWidth(), tone = Tone.Sunken)
                            }
                            else -> {
                                Text("Reaching $name…", style = OrbitType.title2, color = c.ink, textAlign = TextAlign.Center)
                                Text("Trying every address and the relay. This can take a few seconds.", style = OrbitType.body, color = c.inkMuted, textAlign = TextAlign.Center)
                                CircularProgressIndicator(color = c.primary, trackColor = c.surfaceSunken)
                                PrimaryButton("Hide", { OrbitRepository.qrPairing.value = null }, Modifier.fillMaxWidth(), tone = Tone.Sunken)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The 6-digit SAS code as DayPill-style boxes that pop in one after another. */
@Composable
fun SasDigits(sas: String, modifier: Modifier = Modifier) {
    val c = Orbit.colors
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        sas.forEachIndexed { i, ch ->
            if (i == 3 && sas.length == 6) Spacer(Modifier.width(6.dp))
            val anim = remember(sas) { Animatable(0f) }
            LaunchedEffect(sas) { delay(i * 60L); anim.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 380f)) }
            DayPill(
                top = "${i + 1}", main = ch.toString(), selected = i == 0 || i == 3, onClick = null,
                modifier = Modifier.graphicsLayer { scaleX = anim.value; scaleY = anim.value; alpha = anim.value.coerceIn(0f, 1f) },
                unselectedColor = c.surfaceSunken, mainStyle = OrbitType.title2, height = 70.dp,
            )
        }
    }
}

@Composable
fun OrbitSnackbar(data: SnackbarData) {
    val msg = data.visuals.message
    val error = msg.contains("fail", true) || msg.contains("not ", true) || msg.contains("can't", true) || msg.contains("couldn't", true)
    val c = Orbit.colors
    val bg = if (c.isDark) c.surfaceRaised else c.ink
    Row(
        Modifier.cardShadow(c, CircleShape, 12.dp).background(bg, CircleShape).padding(start = 8.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(32.dp).background(if (error) c.danger else c.accent, CircleShape), contentAlignment = Alignment.Center) {
            Icon(if (error) Icons.Rounded.ErrorOutline else Icons.Rounded.Check, null, tint = if (error) Color.White else c.accentInk, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(msg, color = if (c.isDark) c.ink else c.canvas, style = OrbitType.label, maxLines = 2)
    }
}


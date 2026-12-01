package dev.orbit.android.ui.screens

import androidx.compose.animation.AnimatedContent
import dev.orbit.android.R
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.rounded.LaptopMac
import androidx.compose.material.icons.rounded.LaptopWindows
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.service.OrbitService
import dev.orbit.android.ui.components.OrbitCard
import dev.orbit.android.ui.components.PermissionList
import dev.orbit.android.ui.components.PrimaryButton
import dev.orbit.android.ui.components.StatusChip
import dev.orbit.android.ui.components.Tone
import dev.orbit.android.ui.theme.Orbit
import dev.orbit.android.ui.theme.OrbitShapes
import dev.orbit.android.ui.theme.OrbitType
import kotlinx.coroutines.launch

@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = Orbit.colors
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(20.dp).widthIn(max = 640.dp).fillMaxWidth(),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            repeat(2) { i ->
                Box(Modifier.padding(4.dp).height(6.dp).width(if (i == step) 28.dp else 10.dp).background(if (i == step) c.primary else c.inkFaint, CircleShape))
            }
        }
        AnimatedContent(
            step, Modifier.weight(1f),
            transitionSpec = { (slideInHorizontally(spring(dampingRatio = 0.85f, stiffness = 380f)) { it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 4 } + fadeOut()) },
            label = "onboard",
        ) { s ->
            when (s) {
                0 -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Spacer(Modifier.height(12.dp))
                    WelcomeHero()
                    Spacer(Modifier.height(24.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(painterResource(R.drawable.orbit_tile), contentDescription = null, modifier = Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)))
                        Spacer(Modifier.width(8.dp))
                        Text("Welcome to Orbit", style = OrbitType.label, color = c.inkMuted)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("Your phone and computer,\nin one orbit", style = OrbitType.display, color = c.ink, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Clipboard, notifications, files, media and your computer's screen — over Wi-Fi, Tailscale, Bluetooth or the relay, end-to-end encrypted. Works with Mac and Windows.",
                        style = OrbitType.body, color = c.inkMuted, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
                else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Spacer(Modifier.height(8.dp))
                    Text("Choose what Orbit can do", style = OrbitType.title1, color = c.ink)
                    Text("Everything is optional. You can change these later in Settings.", style = OrbitType.body, color = c.inkMuted)
                    OrbitCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = 6.dp)) { PermissionList() }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        PrimaryButton(if (step == 0) "Get started" else "Find my computer", {
            if (step == 0) step = 1 else scope.launch {
                OrbitRepository.settings.update { it.copy(onboardingDone = true) }
                OrbitService.start(ctx)
                onDone()
            }
        }, Modifier.fillMaxWidth(), Icons.AutoMirrored.Outlined.ArrowForward)
        if (step == 1) PrimaryButton("Back", { step = 0 }, Modifier.fillMaxWidth().padding(top = 8.dp), tone = Tone.Sunken, height = 46.dp)
    }
}

/** Primary hero with orbit lines, the phone at the centre and a Mac and a PC in orbit. */
@Composable
private fun WelcomeHero() {
    val c = Orbit.colors
    OrbitCard(Modifier.fillMaxWidth().aspectRatio(1.05f), tone = Tone.Primary, radius = OrbitShapes.xl, padding = PaddingValues(0.dp)) {
        Box(Modifier.fillMaxSize()) {
            Canvas(Modifier.fillMaxSize()) {
                val s = Stroke(1.5.dp.toPx())
                val col = Color.White.copy(alpha = 0.22f)
                val cx = size.width / 2; val cy = size.height / 2
                listOf(0.42f, 0.66f, 0.9f).forEach { k ->
                    drawOval(col, Offset(cx - size.width * k / 2, cy - size.height * k * 0.36f), Size(size.width * k, size.height * k * 0.72f), style = s)
                }
            }
            StatusChip("End-to-end encrypted", modifier = Modifier.align(Alignment.TopStart).padding(18.dp))
            Bubble(Icons.Rounded.PhoneAndroid, 92.dp, Modifier.align(Alignment.Center), filled = true)
            Bubble(Icons.Rounded.LaptopMac, 64.dp, Modifier.align(Alignment.Center).offset(x = (-108).dp, y = (-58).dp))
            Bubble(Icons.Rounded.LaptopWindows, 64.dp, Modifier.align(Alignment.Center).offset(x = 112.dp, y = 46.dp))
            Bubble(Icons.Outlined.ContentPaste, 44.dp, Modifier.align(Alignment.Center).offset(x = 96.dp, y = (-86).dp), soft = true)
            Bubble(Icons.Outlined.NotificationsNone, 44.dp, Modifier.align(Alignment.Center).offset(x = (-104).dp, y = 78.dp), soft = true)
            Bubble(Icons.Outlined.PlayCircle, 40.dp, Modifier.align(Alignment.Center).offset(x = 8.dp, y = 112.dp), soft = true)
        }
    }
}

@Composable
private fun Bubble(icon: ImageVector, size: androidx.compose.ui.unit.Dp, modifier: Modifier, filled: Boolean = false, soft: Boolean = false) {
    val c = Orbit.colors
    val bg = when { filled -> c.accent; soft -> c.primarySoft; else -> Color.White }
    val fg = when { filled -> c.accentInk; soft -> Color.White; else -> Color(0xFF16171C) }
    Box(modifier.size(size).background(bg, CircleShape), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(size * 0.46f))
    }
}

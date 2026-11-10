package dev.orbit.android.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.service.OrbitService
import dev.orbit.android.ui.components.GlassCard
import dev.orbit.android.ui.components.GradientButton
import dev.orbit.android.ui.components.OrbitScene
import dev.orbit.android.ui.components.PermissionList
import dev.orbit.android.ui.theme.OrbitColors
import kotlinx.coroutines.launch

@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    var step by remember { mutableIntStateOf(0) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(20.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            repeat(2) { i ->
                Box(Modifier.padding(4.dp).height(6.dp).width(if (i == step) 28.dp else 10.dp).clip(CircleShape).background(if (i == step) OrbitColors.Accent else OrbitColors.Faint))
            }
        }
        AnimatedContent(step, Modifier.weight(1f), transitionSpec = { (slideInHorizontally { it / 3 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 3 } + fadeOut()) }, label = "onboard") { s ->
            when (s) {
                0 -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    OrbitScene(emptyList(), emptyMap(), height = 300.dp)
                    Text("WELCOME TO ORBIT", style = MaterialTheme.typography.labelSmall, color = OrbitColors.Sub)
                    Spacer(Modifier.height(6.dp))
                    Text("Your phone and Mac,\nin one orbit", style = MaterialTheme.typography.headlineLarge, color = OrbitColors.Ink, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(10.dp))
                    Text("Clipboard, notifications, files, media, the Mac's screen and more — over Wi-Fi, Tailscale, Bluetooth or the relay, end-to-end encrypted.",
                        style = MaterialTheme.typography.bodyMedium, color = OrbitColors.Sub, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 12.dp))
                }
                else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Spacer(Modifier.height(8.dp))
                    Text("Choose what Orbit can do", style = MaterialTheme.typography.headlineMedium, color = OrbitColors.Ink)
                    Text("Everything is optional. You can change these later in Settings.", color = OrbitColors.Sub)
                    GlassCard(Modifier.fillMaxWidth()) { PermissionList() }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        GradientButton(if (step == 0) "Get started" else "Find my Mac", Modifier.fillMaxWidth(), Icons.AutoMirrored.Rounded.ArrowForward) {
            if (step == 0) step = 1 else scope.launch {
                OrbitRepository.settings.update { it.copy(onboardingDone = true) }
                OrbitService.start(ctx)
                onDone()
            }
        }
        if (step == 1) TextButton({ step = 0 }, Modifier.align(Alignment.CenterHorizontally)) { Text("Back", color = OrbitColors.Sub) }
    }
}

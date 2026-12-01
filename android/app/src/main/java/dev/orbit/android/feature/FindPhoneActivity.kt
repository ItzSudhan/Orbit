package dev.orbit.android.feature

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.ui.components.rememberAnimTime
import dev.orbit.android.ui.theme.OrbitTheme

/** Full-screen "your Mac is looking for this phone" with a giant Stop button. Shown over the lock screen. */
class FindPhoneActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        OrbitRepository.init(this)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            OrbitTheme {
                val ringing by OrbitRepository.ringing.collectAsStateWithLifecycle()
                LaunchedEffect(ringing) { if (!ringing) finish() }
                val time = rememberAnimTime(true)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF6E8FE6), Color(0xFF5B7FDB)))), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        for (k in 0 until 4) {
                            val p = ((time.value / 1.6f) + k / 4f) % 1f
                            drawCircle(Color.White.copy(alpha = (1 - p) * 0.35f), size.minDimension * (0.2f + 0.6f * p), style = Stroke(3.dp.toPx()))
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text("Found me!", color = Color.White, style = dev.orbit.android.ui.theme.OrbitType.display)
                        Text("Your computer is looking for this phone", color = Color.White.copy(alpha = 0.85f))
                        Spacer(Modifier.height(48.dp))
                        Box(
                            Modifier.size(180.dp).clip(CircleShape).background(Color.White).clickable { Ringer.stop(this@FindPhoneActivity); finish() },
                            contentAlignment = Alignment.Center,
                        ) { Text("STOP", color = Color(0xFF16171C), fontSize = 36.sp, style = MaterialTheme.typography.headlineLarge) }
                    }
                }
            }
        }
    }
}

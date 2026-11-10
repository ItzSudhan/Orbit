package dev.orbit.android.feature

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.service.OrbitService
import dev.orbit.android.ui.Actions
import dev.orbit.android.ui.components.StatusDot
import dev.orbit.android.ui.components.glass
import dev.orbit.android.ui.theme.OrbitColors
import dev.orbit.android.ui.theme.OrbitTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import uniffi.orbit_core.DeviceInfo

/** Share-sheet target: files (single / multiple, any type), text and URLs → pick a device. */
class ShareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        OrbitRepository.init(this)
        if (OrbitRepository.node == null) OrbitService.start(this)
        val uris: List<Uri> = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> emptyList()
        }
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { uris.isEmpty() }
        val what = when {
            uris.size == 1 -> FileStore.displayName(this, uris[0])
            uris.size > 1 -> "${uris.size} files"
            text != null && Actions.looksLikeUrl(text) -> text.trim()
            text != null -> "“${text.take(80)}”"
            else -> { finish(); return }
        }
        setContent {
            OrbitTheme {
                val devices by OrbitRepository.sortedDevices.collectAsStateWithLifecycle()
                var busy by remember { mutableStateOf(false) }
                val scope = rememberCoroutineScope()
                fun send(d: DeviceInfo) {
                    busy = true
                    scope.launch {
                        withTimeoutOrNull(5000) { OrbitRepository.running.first { it } }
                        withTimeoutOrNull(4000) { OrbitRepository.devices.first { it[d.id]?.connected == true } }
                        val ok = withContext(Dispatchers.IO) {
                            when {
                                uris.isNotEmpty() -> {
                                    val files = uris.mapNotNull { FileStore.copyToCache(this@ShareActivity, it) }
                                    files.isNotEmpty() && OrbitRepository.call("Send", quiet = true) { it.sendFiles(d.id, files.map { f -> f.path }) } != null
                                }
                                Actions.looksLikeUrl(text) -> OrbitRepository.call("Share", quiet = true) { it.shareUrl(d.id, text!!.trim()) } != null
                                else -> OrbitRepository.call("Share", quiet = true) { it.shareText(d.id, text!!) } != null
                            }
                        }
                        Toast.makeText(applicationContext, if (ok) "Sent to ${d.name}" else "Couldn't reach ${d.name}", Toast.LENGTH_SHORT).show()
                        finish()
                    }
                }
                Box(Modifier.fillMaxSize().background(Color(0x551B1E3C)).clickable(remember { MutableInteractionSource() }, null) { finish() }, contentAlignment = Alignment.BottomCenter) {
                    Column(
                        Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp).glass(RoundedCornerShape(30.dp)).clickable(remember { MutableInteractionSource() }, null) {}.padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("SEND WITH ORBIT", style = MaterialTheme.typography.labelSmall, color = OrbitColors.Sub)
                        Text(what, style = MaterialTheme.typography.titleLarge, color = OrbitColors.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val paired = devices.filter { it.paired }
                        if (busy) Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(22.dp), color = OrbitColors.Accent, strokeWidth = 2.dp); Spacer(Modifier.width(12.dp)); Text("Sending…", color = OrbitColors.Ink)
                        }
                        else if (paired.isEmpty()) Text("No paired Mac yet. Open Orbit to pair.", color = OrbitColors.Sub)
                        else paired.forEach { d ->
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xFFF6F7FD)).clickable { send(d) }.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(44.dp).clip(CircleShape).background(OrbitColors.AccentSoft), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Laptop, null, tint = OrbitColors.Accent)
                                }
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(d.name, color = OrbitColors.Ink, style = MaterialTheme.typography.titleMedium)
                                    Text(if (d.connected) "Connected" else "Offline — will try anyway", color = OrbitColors.Sub, style = MaterialTheme.typography.bodySmall)
                                }
                                StatusDot(d.connected, OrbitColors.Green)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Quick Settings tile: one-tap Mac screenshot (opens the viewer when it arrives). */
class ScreenshotTileService : TileService() {
    override fun onClick() {
        super.onClick()
        OrbitRepository.init(this)
        val d = OrbitRepository.primary()
        val ok = d != null && OrbitRepository.send(d.id, "screen.capture", quiet = true)
        Toast.makeText(applicationContext, if (ok) "Capturing ${d!!.name}'s screen…" else "Mac not connected", Toast.LENGTH_SHORT).show()
        if (ok) {
            // Collapse the shade so the viewer is visible when the screenshot lands.
            val i = Intent(this, dev.orbit.android.ui.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(android.app.PendingIntent.getActivity(this, 1, i, android.app.PendingIntent.FLAG_IMMUTABLE))
            else @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated") startActivityAndCollapse(i)
        }
    }
}

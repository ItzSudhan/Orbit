package dev.orbit.android.ui

import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.ui.components.PrimaryButton
import dev.orbit.android.ui.components.Tone
import dev.orbit.android.ui.theme.OrbitTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Full-screen zoomable viewer for Mac screenshots / photos (already saved to Downloads/Orbit). */
class ImageViewerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        OrbitRepository.init(this)
        val uri = intent.data ?: run { finish(); return }
        val title = intent.getStringExtra("title") ?: "Image"
        setContent {
            OrbitTheme {
                val bmp by produceState<ImageBitmap?>(null, uri) {
                    value = withContext(Dispatchers.IO) {
                        runCatching {
                            // Downsample to ~2x the screen's long edge (enough for zoom) to keep memory low.
                            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                            val dm = resources.displayMetrics
                            val target = 2 * maxOf(dm.widthPixels, dm.heightPixels)
                            var sample = 1
                            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= target) sample *= 2
                            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts)?.asImageBitmap() }
                        }.getOrNull()
                    }
                }
                var scale by remember { mutableFloatStateOf(1f) }
                var offset by remember { mutableStateOf(Offset.Zero) }
                val state = rememberTransformableState { zoom, pan, _ ->
                    scale = (scale * zoom).coerceIn(1f, 8f)
                    offset = if (scale == 1f) Offset.Zero else offset + pan
                }
                Box(Modifier.fillMaxSize().background(Color(0xFF0B0C18))) {
                    val b = bmp
                    if (b == null) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
                    else Image(
                        b, title,
                        Modifier.fillMaxSize().transformable(state)
                            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f }) }
                            .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
                        contentScale = ContentScale.Fit,
                    )
                    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton({ finish() }, Modifier.background(Color.White.copy(alpha = 0.12f), CircleShape)) { Icon(Icons.Rounded.Close, "Close", tint = Color.White) }
                        Text(title, color = Color.White, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 12.dp).weight(1f))
                    }
                    Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PrimaryButton("Saved", { OrbitRepository.emit("Saved to Downloads/Orbit") }, icon = Icons.Rounded.Download, tone = Tone.Raised, height = 46.dp)
                        GlassButton("Share", icon = Icons.Rounded.Share) {
                            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(contentResolver.getType(uri) ?: "image/*")
                                .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share"))
                        }
                        GlassButton("Open", icon = Icons.Rounded.OpenInNew) {
                            runCatching { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                        }
                    }
                }
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun GlassButton(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) =
    PrimaryButton(text, onClick, icon = icon, tone = Tone.Raised, height = 46.dp)

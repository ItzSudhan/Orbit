package dev.orbit.android.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import dev.orbit.android.data.TAG
import dev.orbit.android.ui.components.EmptyState
import dev.orbit.android.ui.components.GradientButton
import dev.orbit.android.ui.components.glass
import dev.orbit.android.ui.components.rememberAnimTime
import dev.orbit.android.ui.theme.OrbitColors
import java.util.concurrent.Executors

/** CameraX + ML Kit (bundled model) QR scanner for `orbit://pair?d=…`. */
@Composable
fun QrScanScreen(back: () -> Unit) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(Manifest.permission.CAMERA) }
    var done by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current

    Box(Modifier.fillMaxSize()) {
        if (granted) {
            CameraPreview { text ->
                if (!done && text.startsWith("orbit://pair")) {
                    done = true
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (pairFromUri(text)) back() else done = false
                }
            }
            ScanFrame()
            Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(28.dp).glass(MaterialThemeShape()).padding(18.dp)) {
                Text("Point at the QR code in Orbit on your Mac", color = OrbitColors.Ink, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                Text("Works across networks through the relay", color = OrbitColors.Sub, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
        } else {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                EmptyState(Icons.Rounded.CameraAlt, "Camera access", "Orbit needs the camera to scan your Mac's pairing code. Nothing is recorded.") {
                    GradientButton("Allow camera") { launcher.launch(Manifest.permission.CAMERA) }
                }
            }
        }
        IconButton(onClick = back, modifier = Modifier.statusBarsPadding().padding(12.dp).glass(CircleShape, elevation = 6.dp)) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = OrbitColors.Ink)
        }
    }
}

@Composable
private fun MaterialThemeShape() = androidx.compose.foundation.shape.RoundedCornerShape(22.dp)

@Composable
private fun CameraPreview(onCode: (String) -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember { BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()) }
    val view = remember { PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    DisposableEffect(owner) {
        val future = ProcessCameraProvider.getInstance(ctx)
        future.addListener({
            val provider = future.get()
            val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
            val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            analysis.setAnalyzer(executor) { proxy ->
                @androidx.annotation.OptIn(androidx.camera.core.ExperimentalGetImage::class)
                val media = proxy.image
                if (media == null) { proxy.close(); return@setAnalyzer }
                scanner.process(InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees))
                    .addOnSuccessListener { codes -> codes.firstNotNullOfOrNull { it.rawValue }?.let(onCode) }
                    .addOnCompleteListener { proxy.close() }
            }
            runCatching {
                provider.unbindAll()
                provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            }.onFailure { Log.w(TAG, "camera bind failed", it) }
        }, ContextCompat.getMainExecutor(ctx))
        onDispose {
            runCatching { future.get().unbindAll() }
            executor.shutdown()
            scanner.close()
        }
    }
    AndroidView({ view }, Modifier.fillMaxSize())
}

@Composable
private fun ScanFrame() {
    val time = rememberAnimTime()
    Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        val s = size.minDimension * 0.68f
        val tl = Offset((size.width - s) / 2, (size.height - s) / 2.3f)
        drawRect(Color(0x991B1E3C))
        drawRoundRect(Color.Transparent, tl, Size(s, s), CornerRadius(36.dp.toPx()), blendMode = BlendMode.Clear)
        val len = s * 0.18f
        val w = 5.dp.toPx()
        val c = Color.White
        listOf(tl, Offset(tl.x + s, tl.y), Offset(tl.x, tl.y + s), Offset(tl.x + s, tl.y + s)).forEachIndexed { i, p ->
            val dx = if (i % 2 == 0) len else -len
            val dy = if (i < 2) len else -len
            drawLine(c, p, Offset(p.x + dx, p.y), w, StrokeCap.Round)
            drawLine(c, p, Offset(p.x, p.y + dy), w, StrokeCap.Round)
        }
        val f = (kotlin.math.sin(time.value * 2f) * 0.5f + 0.5f)
        val y = tl.y + s * (0.08f + 0.84f * f)
        drawLine(Brush.horizontalGradient(listOf(Color.Transparent, OrbitColors.Accent, Color.Transparent), tl.x, tl.x + s), Offset(tl.x + 16f, y), Offset(tl.x + s - 16f, y), 3.dp.toPx())
        drawRoundRect(Color.White.copy(alpha = 0.25f), tl, Size(s, s), CornerRadius(36.dp.toPx()), style = Stroke(1.dp.toPx()))
    }
}


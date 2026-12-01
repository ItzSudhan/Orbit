package dev.orbit.android.feature.remote

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import dev.orbit.android.data.CoreX
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.data.TAG
import java.io.File

/**
 * Minimal transparent activity: binds CameraX ImageCapture, takes one photo for the Mac
 * (`camera.capture`), sends it with purpose "photo" and finishes. Background camera access is
 * not allowed on Android, so this runs as a (briefly) visible activity.
 */
class CameraCaptureActivity : ComponentActivity() {
    private var done = false
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        OrbitRepository.init(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (android.os.Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        RemoteNotify.cancel(this, RemoteNotify.ID_CAMERA)
        val deviceId = intent.getStringExtra(EXTRA_DEVICE)
        val front = intent.getStringExtra(EXTRA_FACING) == "front"
        if (deviceId == null || !RemotePermissions.cameraGranted(this)) {
            Log.w(TAG, "camera.capture: ${if (deviceId == null) "no device" else "camera permission missing"}")
            if (deviceId != null) RemoteNotify.info(this, "Camera permission needed", "Your computer asked for a photo. Open Orbit and allow camera access.")
            finish(); return
        }
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                val capture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
                val selector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                provider.unbindAll()
                provider.bindToLifecycle(this, selector, capture)
                // Give auto-exposure / focus a moment to settle.
                main.postDelayed({ shoot(capture, deviceId) }, 900)
            } catch (e: Exception) {
                Log.w(TAG, "camera bind failed", e)
                finish()
            }
        }, ContextCompat.getMainExecutor(this))
        main.postDelayed({ if (!done) { Log.w(TAG, "camera.capture timed out"); finish() } }, 15_000)
    }

    private fun shoot(capture: ImageCapture, deviceId: String) {
        val file = File(captureDir(this), "Photo-${System.currentTimeMillis()}.jpg")
        capture.takePicture(ImageCapture.OutputFileOptions.Builder(file).build(), ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    done = true
                    Log.i(TAG, "camera.capture saved ${file.length()} bytes")
                    CoreX.sendFileWithOptions(deviceId, file.path, "photo", null)
                    finish()
                }

                override fun onError(exception: ImageCaptureException) {
                    done = true
                    Log.w(TAG, "camera.capture failed", exception)
                    finish()
                }
            })
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }

    companion object {
        const val EXTRA_DEVICE = "device"
        const val EXTRA_FACING = "facing"

        fun launch(ctx: Context, deviceId: String, facing: String) {
            val i = Intent(ctx, CameraCaptureActivity::class.java)
                .putExtra(EXTRA_DEVICE, deviceId).putExtra(EXTRA_FACING, facing)
                .addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY)
            RemoteNotify.launchOrNotify(ctx, i, RemoteNotify.ID_CAMERA, "Your computer wants a photo", "Tap to take it with the ${facing} camera")
        }
    }
}

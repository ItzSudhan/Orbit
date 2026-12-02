package dev.orbit.android.feature.remote

import android.app.Activity
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.orbit.android.R
import dev.orbit.android.data.CoreX
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.data.TAG
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

/** What the next MediaProjection session should do. */
internal data class ProjectionRequest(
    val deviceId: String,
    val snapshot: Boolean,
    val maxWidth: Int = 1280,
    val fps: Int = 12,
    val quality: Int = 60,
)

internal object ProjectionHolder {
    @Volatile var pending: ProjectionRequest? = null

    fun sendState(deviceId: String, active: Boolean, error: String? = null) {
        val b = JSONObject().put("active", active)
        if (error != null) b.put("error", error)
        OrbitRepository.send(deviceId, "screen.stream.state", b.toString(), quiet = true)
    }

    /** Asks for MediaProjection consent (Android 14+ requires it for every session). */
    fun request(ctx: Context, req: ProjectionRequest) {
        pending = req
        val i = Intent(ctx, ProjectionConsentActivity::class.java)
        RemoteNotify.launchOrNotify(
            ctx, i, RemoteNotify.ID_CONSENT,
            if (req.snapshot) "Your computer wants a screenshot" else "Your computer wants to view this screen",
            "Tap to allow screen capture",
        )
    }

    fun stop(ctx: Context) {
        ctx.stopService(Intent(ctx, ScreenCaptureService::class.java))
    }

    /** `screen.stream.config`: change size / fps / quality of the running stream, no new consent. */
    fun reconfigure(deviceId: String, maxWidth: Int?, fps: Int?, quality: Int?) {
        ScreenCaptureService.running?.reconfigure(deviceId, maxWidth, fps, quality)
    }

    const val MAX_FPS = 30
}

/** Transparent activity that shows the system screen-capture consent dialog. */
class ProjectionConsentActivity : ComponentActivity() {
    private val launcher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val req = ProjectionHolder.pending
        RemoteNotify.cancel(this, RemoteNotify.ID_CONSENT)
        if (req == null) { finish(); return@registerForActivityResult }
        if (res.resultCode == Activity.RESULT_OK && res.data != null) {
            val svc = Intent(this, ScreenCaptureService::class.java)
                .putExtra(ScreenCaptureService.EXTRA_CODE, res.resultCode)
                .putExtra(ScreenCaptureService.EXTRA_DATA, res.data)
            ContextCompat.startForegroundService(this, svc)
        } else {
            ProjectionHolder.pending = null
            ProjectionHolder.sendState(req.deviceId, false, "Screen capture was declined on the phone")
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        val mpm = getSystemService(MediaProjectionManager::class.java)
        runCatching { launcher.launch(mpm.createScreenCaptureIntent()) }.onFailure {
            ProjectionHolder.pending?.let { r -> ProjectionHolder.sendState(r.deviceId, false, "Screen capture unavailable: ${it.message}") }
            ProjectionHolder.pending = null
            finish()
        }
    }
}

/**
 * Foreground service (type mediaProjection) streaming JPEG frames on channel 1, or capturing a
 * single screenshot. Started only after the user consented.
 */
class ScreenCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var req: ProjectionRequest? = null
    private var width = 0
    private var height = 0
    private var screenW = 0
    private var screenH = 0
    private var dpi = 0
    private var lastFrameAt = 0L
    private var disconnectedSince = 0L
    private var scratch: Bitmap? = null
    @Volatile private var stopping = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val r = ProjectionHolder.pending
        val code = intent?.getIntExtra(EXTRA_CODE, 0) ?: 0
        @Suppress("DEPRECATION")
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java) else intent?.getParcelableExtra(EXTRA_DATA)
        goForeground(r?.snapshot == true)
        if (r == null || data == null || projection != null) {
            if (projection == null) stopSelf()
            return START_NOT_STICKY
        }
        ProjectionHolder.pending = null
        req = r
        try {
            start(code, data, r)
        } catch (e: Exception) {
            Log.e(TAG, "screen capture failed", e)
            ProjectionHolder.sendState(r.deviceId, false, "Screen capture failed: ${e.message}")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun goForeground(snapshot: Boolean) {
        RemoteNotify.ensure(this)
        val n = NotificationCompat.Builder(this, RemoteNotify.CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_orbit)
            .setColor(0xFF6E7BF2.toInt())
            .setContentTitle(if (snapshot) "Taking a screenshot for your computer" else "Sharing this screen with your computer")
            .setContentText("Orbit · end-to-end encrypted")
            .setOngoing(true)
            .setSilent(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
        ServiceCompat.startForeground(this, RemoteNotify.ID_CAPTURE, n, type)
    }

    private fun start(code: Int, data: Intent, r: ProjectionRequest) {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val p = mpm.getMediaProjection(code, data) ?: throw IllegalStateException("no projection")
        projection = p
        val t = HandlerThread("orbit-screen").apply { start() }
        thread = t
        val h = Handler(t.looper)
        handler = h
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                Log.i(TAG, "media projection stopped")
                if (!stopping) stopSelf()
            }
        }, h)

        val wm = getSystemService(WindowManager::class.java)
        val (sw, sh) = if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.maximumWindowMetrics.bounds; b.width() to b.height()
        } else {
            val m = DisplayMetrics(); @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(m); m.widthPixels to m.heightPixels
        }
        screenW = sw; screenH = sh
        dpi = resources.displayMetrics.densityDpi
        sizeFor(r)
        val ir = newReader(h)
        display = p.createVirtualDisplay("orbit-screen", width, height, dpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, ir.surface, null, h)
        if (!r.snapshot) {
            ProjectionHolder.sendState(r.deviceId, true)
            h.postDelayed(watchdog, 2000)
            Log.i(TAG, "screen stream started ${width}x$height @${r.fps}fps q${r.quality}")
        }
    }

    private fun sizeFor(r: ProjectionRequest) {
        val maxW = if (r.snapshot) screenW else r.maxWidth.coerceIn(160, screenW)
        val scale = maxW.toFloat() / screenW
        width = (screenW * scale).toInt() and 1.inv()
        height = (screenH * scale).toInt() and 1.inv()
    }

    /** A reader at the current size whose frames go out at the current request's fps/quality. */
    private fun newReader(h: Handler): ImageReader {
        val ir = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        reader = ir
        ir.setOnImageAvailableListener({ rd ->
            val img = runCatching { rd.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            try {
                val r = req ?: return@setOnImageAvailableListener
                val now = SystemClock.elapsedRealtime()
                val interval = 1000L / r.fps.coerceIn(1, ProjectionHolder.MAX_FPS)
                if (!r.snapshot && now - lastFrameAt < interval) return@setOnImageAvailableListener
                lastFrameAt = now
                val bmp = toBitmap(img)
                if (r.snapshot) {
                    snapshotDone(r, bmp)
                } else {
                    sendFrame(r, bmp)
                }
            } catch (e: Exception) {
                Log.w(TAG, "frame failed: ${e.message}")
            } finally {
                img.close()
            }
        }, h)
        return ir
    }

    fun reconfigure(deviceId: String, maxWidth: Int?, fps: Int?, quality: Int?) {
        val h = handler ?: return
        h.post {
            val cur = req ?: return@post
            if (cur.snapshot || cur.deviceId != deviceId || stopping) return@post
            val next = cur.copy(
                maxWidth = maxWidth?.coerceIn(160, 4096) ?: cur.maxWidth,
                fps = fps?.coerceIn(1, ProjectionHolder.MAX_FPS) ?: cur.fps,
                quality = quality?.coerceIn(10, 95) ?: cur.quality,
            )
            req = next
            val oldW = width
            sizeFor(next)
            if (width != oldW) {
                val old = reader
                old?.setOnImageAvailableListener(null, null)
                val ir = newReader(h)
                display?.resize(width, height, dpi)
                display?.surface = ir.surface
                old?.close()
                scratch = null
            }
            Log.i(TAG, "screen stream reconfigured ${width}x$height @${next.fps}fps q${next.quality}")
        }
    }

    private val watchdog = object : Runnable {
        override fun run() {
            val r = req ?: return
            val connected = OrbitRepository.devices.value[r.deviceId]?.connected == true
            val now = SystemClock.elapsedRealtime()
            if (!connected) {
                if (disconnectedSince == 0L) disconnectedSince = now
                if (now - disconnectedSince > 5000) { Log.i(TAG, "screen stream: device gone, stopping"); stopSelf(); return }
            } else disconnectedSince = 0L
            handler?.postDelayed(this, 2000)
        }
    }

    private fun toBitmap(img: android.media.Image): Bitmap {
        val plane = img.planes[0]
        val pixelStride = plane.pixelStride
        val rowPadding = plane.rowStride - pixelStride * img.width
        val fullW = img.width + rowPadding / pixelStride
        var b = scratch
        if (b == null || b.width != fullW || b.height != img.height) {
            b = Bitmap.createBitmap(fullW, img.height, Bitmap.Config.ARGB_8888)
            scratch = b
        }
        plane.buffer.rewind()
        b.copyPixelsFromBuffer(plane.buffer)
        return if (fullW == img.width) b else Bitmap.createBitmap(b, 0, 0, img.width, img.height)
    }

    private fun sendFrame(r: ProjectionRequest, bmp: Bitmap) {
        val out = ByteArrayOutputStream(64 * 1024)
        out.write(width shr 8 and 0xff); out.write(width and 0xff)
        out.write(height shr 8 and 0xff); out.write(height and 0xff)
        bmp.compress(Bitmap.CompressFormat.JPEG, r.quality.coerceIn(10, 95), out)
        CoreX.sendFrame(r.deviceId, CoreX.CHANNEL_SCREEN, out.toByteArray())
    }

    private fun snapshotDone(r: ProjectionRequest, bmp: Bitmap) {
        if (stopping) return
        stopping = true
        val f = RemoteHandlers.saveScreenshot(this, bmp)
        if (f != null) CoreX.sendFileWithOptions(r.deviceId, f.path, "screenshot", null)
        stopSelf()
    }

    override fun onDestroy() {
        stopping = true
        handler?.removeCallbacks(watchdog)
        reader?.setOnImageAvailableListener(null, null)
        display?.release()
        reader?.close()
        projection?.let { runCatching { it.stop() } }
        thread?.quitSafely()
        req?.let { if (!it.snapshot) { ProjectionHolder.sendState(it.deviceId, false); Log.i(TAG, "screen stream stopped") } }
        projection = null; display = null; reader = null; req = null
        if (running === this) running = null
        super.onDestroy()
    }

    override fun onCreate() {
        super.onCreate()
        running = this
    }

    companion object {
        @Volatile var running: ScreenCaptureService? = null
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
    }
}

/** Cache dir for captures sent to the Mac. */
internal fun captureDir(ctx: Context): File = File(ctx.cacheDir, "captures").apply { mkdirs() }

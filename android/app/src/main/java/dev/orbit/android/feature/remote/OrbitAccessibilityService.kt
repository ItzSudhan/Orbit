package dev.orbit.android.feature.remote

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Path
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.RequiresApi
import dev.orbit.android.data.TAG
import kotlin.math.abs

/**
 * Executes `remote.*` from the paired Mac: gestures via dispatchGesture on normalized
 * coordinates, global actions, text into the focused field, and screenshots (API 30+).
 */
class OrbitAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.i(TAG, "accessibility service connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    /** Real display size in pixels (includes system bars). */
    fun screenSize(): Pair<Int, Int> {
        val wm = getSystemService(WindowManager::class.java)
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.maximumWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val m = DisplayMetrics()
            @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(m)
            m.widthPixels to m.heightPixels
        }
    }

    private fun px(x: Double, y: Double): Pair<Float, Float> {
        val (w, h) = screenSize()
        return (x.coerceIn(0.0, 1.0) * (w - 1)).toFloat() to (y.coerceIn(0.0, 1.0) * (h - 1)).toFloat()
    }

    private fun stroke(path: Path, duration: Long): Boolean {
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, duration.coerceIn(1, 59_000))).build()
        return dispatchGesture(g, null, null)
    }

    fun tap(x: Double, y: Double): Boolean {
        val (px, py) = px(x, y)
        return stroke(Path().apply { moveTo(px, py) }, 40)
    }

    fun longPress(x: Double, y: Double): Boolean {
        val (px, py) = px(x, y)
        return stroke(Path().apply { moveTo(px, py) }, 700)
    }

    fun swipe(x1: Double, y1: Double, x2: Double, y2: Double, durationMs: Long): Boolean {
        val (a, b) = px(x1, y1)
        val (c, d) = px(x2, y2)
        return stroke(Path().apply { moveTo(a, b); lineTo(c, d) }, durationMs.coerceAtLeast(50))
    }

    /**
     * Scroll content by (dx, dy). Values with |v| <= 1 are fractions of the screen, larger values
     * are points. Positive dy scrolls content down (finger moves up), like a Mac wheel.
     */
    fun scroll(x: Double, y: Double, dx: Double, dy: Double): Boolean {
        val (w, h) = screenSize()
        val density = resources.displayMetrics.density
        fun toPx(v: Double, size: Int) = if (abs(v) <= 1.0) v * size else v * density
        val (sx, sy) = px(x, y)
        val ex = (sx - toPx(dx, w).toFloat()).coerceIn(0f, (w - 1).toFloat())
        val ey = (sy - toPx(dy, h).toFloat()).coerceIn(0f, (h - 1).toFloat())
        if (abs(ex - sx) < 2 && abs(ey - sy) < 2) return false
        return stroke(Path().apply { moveTo(sx, sy); lineTo(ex, ey) }, 220)
    }

    fun key(key: String): Boolean {
        val am = getSystemService(AudioManager::class.java)
        return when (key) {
            "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
            "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
            "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            "notifications" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            "quicksettings" -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
            "lock" -> Build.VERSION.SDK_INT >= 28 && performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            "screenshot" -> Build.VERSION.SDK_INT >= 28 && performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
            "backspace" -> editFocused { cur -> if (cur.isEmpty()) null else cur.dropLast(1) }
            "enter" -> {
                val node = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                if (node != null && Build.VERSION.SDK_INT >= 30 &&
                    node.actionList.any { it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id }
                ) node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                else editFocused { it + "\n" }
            }
            "volume_up" -> { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI); true }
            "volume_down" -> { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI); true }
            else -> false
        }
    }

    /** Rewrites the focused editable field's text; [f] returns null to do nothing. */
    private fun editFocused(f: (String) -> String?): Boolean {
        val node = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        if (!node.isEditable) return false
        val current = if (Build.VERSION.SDK_INT >= 26 && node.isShowingHintText) "" else node.text?.toString().orEmpty()
        val next = f(current) ?: return false
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, next) }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    /** Appends [text] to the focused editable field. */
    fun typeText(text: String): Boolean {
        val node = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: return false.also { Log.w(TAG, "remote.text: no focused field") }
        if (!node.isEditable) return false.also { Log.w(TAG, "remote.text: focused node not editable") }
        val current = if (Build.VERSION.SDK_INT >= 26 && node.isShowingHintText) "" else node.text?.toString().orEmpty()
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, current + text)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    /** API 30+: screenshot without a consent dialog. Callback on the main thread. */
    @RequiresApi(30)
    fun screenshot(onResult: (Bitmap?) -> Unit) {
        takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                val hw = result.hardwareBuffer
                val bmp = runCatching {
                    Bitmap.wrapHardwareBuffer(hw, result.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                }.getOrNull()
                hw.close()
                onResult(bmp)
            }

            override fun onFailure(errorCode: Int) {
                Log.w(TAG, "accessibility screenshot failed: $errorCode")
                onResult(null)
            }
        })
    }

    companion object {
        @Volatile var instance: OrbitAccessibilityService? = null
        fun isEnabled(ctx: Context): Boolean = instance != null || RemotePermissions.accessibilityEnabled(ctx)
    }
}

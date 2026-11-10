package dev.orbit.android.feature.remote

import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.os.SystemClock
import android.util.Log
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.data.TAG
import org.json.JSONObject

/** Phone side of `system.power` (no root: lock / power menu only) and `system.info.request`. */
object SystemHandlers {
    private val main = Handler(Looper.getMainLooper())

    fun handle(ctx: Context, deviceId: String, type: String, body: JSONObject): Boolean {
        when (type) {
            "system.power" -> {
                val action = body.optString("action")
                main.post {
                    val svc = OrbitAccessibilityService.instance
                    val ok: Boolean
                    var err: String? = null
                    when (action) {
                        "lock", "screensaver", "displaysleep" -> {
                            ok = svc != null && Build.VERSION.SDK_INT >= 28 && svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
                            if (!ok) err = if (svc == null) "Enable Orbit in Accessibility settings on the phone" else "Lock needs Android 9+"
                        }
                        "powermenu" -> {
                            ok = svc?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG) == true
                            if (!ok) err = "Enable Orbit in Accessibility settings on the phone"
                        }
                        else -> { ok = false; err = "Android does not allow apps to $action without root" }
                    }
                    Log.i(TAG, "system.power $action -> ok=$ok ${err ?: ""}")
                    OrbitRepository.send(deviceId, "system.power.result",
                        JSONObject().put("action", action).put("ok", ok).apply { err?.let { put("error", it) } }.toString(), quiet = true)
                }
            }
            "system.power.cancel" -> Unit
            "system.info.request" -> OrbitRepository.send(deviceId, "system.info", info(ctx).toString(), quiet = true)
            else -> return false
        }
        return true
    }

    fun info(ctx: Context): JSONObject {
        val am = ctx.getSystemService(ActivityManager::class.java)
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val st = StatFs(Environment.getDataDirectory().path)
        return JSONObject()
            .put("os", "Android")
            .put("osVersion", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            .put("model", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
            .put("cpu", Build.SUPPORTED_ABIS.firstOrNull() ?: "")
            .put("memTotal", mi.totalMem)
            .put("memUsed", mi.totalMem - mi.availMem)
            .put("diskTotal", st.totalBytes)
            .put("diskFree", st.availableBytes)
            .put("uptimeSec", SystemClock.elapsedRealtime() / 1000)
    }
}

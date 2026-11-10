package dev.orbit.android.feature

import android.app.Notification
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Base64
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.data.TAG
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * Mirrors phone notifications to the Mac (`notification` / `notification.remove`) and executes
 * `notification.dismiss` / `reply` / `action` coming back. Also the token MediaSessionManager needs.
 */
class NotificationMirrorService : NotificationListenerService() {
    private val active = ConcurrentHashMap<String, StatusBarNotification>()
    private val sentHash = ConcurrentHashMap<String, Int>()
    private val iconCache = ConcurrentHashMap<String, String>()

    override fun onListenerConnected() {
        super.onListenerConnected()
        OrbitRepository.init(this)
        instance = this
        connected.value = true
        Log.i(TAG, "notification listener connected")
        runCatching { activeNotifications?.forEach { active[it.key] = it } }
        PhoneMediaBridge.attach(this)
    }

    override fun onListenerDisconnected() {
        instance = null
        connected.value = false
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        connected.value = false
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!shouldForward(sbn)) return
        active[sbn.key] = sbn
        forward(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        active.remove(sbn.key)
        if (sentHash.remove(sbn.key) != null) {
            mirrored.value = sentHash.size
            OrbitRepository.broadcast("notification.remove", JSONObject().put("id", sbn.key).toString())
        }
    }

    private fun shouldForward(sbn: StatusBarNotification): Boolean {
        val s = OrbitRepository.cfg
        if (!s.notificationMirroring) return false
        if (sbn.packageName == packageName) return false
        if (sbn.packageName in s.blockedApps) return false
        val n = sbn.notification
        if (sbn.isOngoing) return false
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return false
        if (n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0) return false
        val e = n.extras
        val title = e.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = e.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        return title.isNotBlank() || text.isNotBlank()
    }

    private fun forward(sbn: StatusBarNotification) {
        if (OrbitRepository.connectedPaired().isEmpty()) return
        val body = build(sbn)
        val hash = body.toString().hashCode()
        if (sentHash[sbn.key] == hash) return
        val count = OrbitRepository.broadcast("notification", body.toString())
        if (count > 0) {
            sentHash[sbn.key] = hash
            mirrored.value = sentHash.size
            Log.i(TAG, "notification -> ${sbn.packageName}: ${body.optString("title")}")
        }
    }

    private fun build(sbn: StatusBarNotification): JSONObject {
        val n = sbn.notification
        val e: Bundle = n.extras
        val title = (e.getCharSequence(Notification.EXTRA_TITLE) ?: e.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE))?.toString().orEmpty()
        val text = (e.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: e.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        val actions = JSONArray()
        var replyable = false
        n.actions?.forEach { a ->
            val inputs = a.remoteInputs
            if (inputs != null && inputs.any { it.allowFreeFormInput }) replyable = true
            else a.title?.toString()?.takeIf { it.isNotBlank() }?.let { actions.put(it) }
        }
        return JSONObject().apply {
            put("id", sbn.key)
            put("appId", sbn.packageName)
            put("appName", appName(sbn.packageName))
            put("title", title)
            put("text", text)
            put("time", sbn.postTime)
            put("dismissable", sbn.isClearable)
            put("replyable", replyable)
            put("actions", actions)
            icon(sbn)?.let { put("icon", it) }
        }
    }

    private fun appName(pkg: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    private fun icon(sbn: StatusBarNotification): String? {
        val large = runCatching { sbn.notification.getLargeIcon()?.loadDrawable(this) }.getOrNull()
        if (large != null) return toPngB64(large)
        return iconCache.getOrPut(sbn.packageName) {
            runCatching { toPngB64(packageManager.getApplicationIcon(sbn.packageName)) }.getOrNull() ?: ""
        }.ifEmpty { null }
    }

    fun resendAll() {
        sentHash.clear()
        runCatching { activeNotifications?.forEach { if (shouldForward(it)) { active[it.key] = it; forward(it) } } }
    }

    fun dismiss(id: String) {
        Log.i(TAG, "notification.dismiss $id")
        runCatching { cancelNotification(id) }.onFailure { Log.w(TAG, "dismiss failed", it) }
        active.remove(id)
        sentHash.remove(id)
        mirrored.value = sentHash.size
    }

    fun reply(id: String, text: String) {
        val sbn = active[id] ?: return Unit.also { Log.w(TAG, "reply: unknown notification $id") }
        val action = sbn.notification.actions?.firstOrNull { a -> a.remoteInputs?.any { it.allowFreeFormInput } == true }
            ?: return Unit.also { Log.w(TAG, "reply: no reply action") }
        val intent = Intent()
        val results = Bundle()
        action.remoteInputs.forEach { results.putCharSequence(it.resultKey, text) }
        RemoteInput.addResultsToIntent(action.remoteInputs, intent, results)
        runCatching { action.actionIntent.send(this, 0, intent) }
            .onSuccess { Log.i(TAG, "replied to $id") }
            .onFailure { Log.w(TAG, "reply failed", it) }
    }

    fun action(id: String, title: String) {
        val sbn = active[id] ?: return Unit.also { Log.w(TAG, "action: unknown notification $id") }
        val a = sbn.notification.actions?.firstOrNull { it.title?.toString() == title }
            ?: return Unit.also { Log.w(TAG, "action: no action '$title'") }
        runCatching { a.actionIntent.send() }
            .onSuccess { Log.i(TAG, "ran action '$title' on $id") }
            .onFailure { Log.w(TAG, "action failed", it) }
    }

    companion object {
        @Volatile var instance: NotificationMirrorService? = null
        val connected = MutableStateFlow(false)
        /** Notifications currently mirrored to the Mac (bottom bar badge). */
        val mirrored = MutableStateFlow(0)

        fun isEnabled(ctx: Context) = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

        fun toPngB64(d: Drawable, max: Int = 96): String {
            val bmp = drawableToBitmap(d, max)
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }

        fun drawableToBitmap(d: Drawable, max: Int): Bitmap {
            if (d is BitmapDrawable && d.bitmap != null) return scale(d.bitmap, max)
            val w = d.intrinsicWidth.takeIf { it > 0 } ?: max
            val h = d.intrinsicHeight.takeIf { it > 0 } ?: max
            val s = minOf(1f, max.toFloat() / maxOf(w, h))
            val bmp = Bitmap.createBitmap((w * s).toInt().coerceAtLeast(1), (h * s).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            d.setBounds(0, 0, c.width, c.height)
            d.draw(c)
            return bmp
        }

        fun scale(b: Bitmap, max: Int): Bitmap {
            val s = minOf(1f, max.toFloat() / maxOf(b.width, b.height))
            return if (s >= 1f) b else Bitmap.createScaledBitmap(b, (b.width * s).toInt().coerceAtLeast(1), (b.height * s).toInt().coerceAtLeast(1), true)
        }
    }
}

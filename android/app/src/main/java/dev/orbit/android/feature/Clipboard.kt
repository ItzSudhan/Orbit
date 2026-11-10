package dev.orbit.android.feature

import android.app.Activity
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.TileService
import android.widget.Toast
import dev.orbit.android.data.ClipDirection
import dev.orbit.android.data.ClipEntry
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.service.OrbitService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

object ClipboardBridge {
    @Volatile private var lastRemote: String? = null

    fun setFromRemote(ctx: Context, text: String) {
        lastRemote = text
        ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Orbit", text))
    }

    /** Android 10+ only returns the clipboard while we are focused (foreground activity / IME). */
    fun read(ctx: Context): String? = runCatching {
        ctx.getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(ctx)?.toString()?.takeIf { it.isNotEmpty() }
    }.getOrNull()

    fun readIfNotRemote(ctx: Context): String? = read(ctx)?.takeIf { it != lastRemote }

    /** Sends [text] (or the current clipboard) to the primary device. Returns the device name on success. */
    fun send(ctx: Context, text: String? = read(ctx)): String? {
        val t = text ?: run { OrbitRepository.emit("Clipboard is empty", true); return null }
        val d = OrbitRepository.primary() ?: run { OrbitRepository.emit("No paired device", true); return null }
        OrbitRepository.call("Send clipboard") { it.sendClipboard(d.id, t) } ?: return null
        OrbitRepository.touch(d.id)
        OrbitRepository.addClip(ClipEntry(t, ClipDirection.SENT, d.name))
        return d.name
    }
}

/**
 * Transparent activity used by the notification action and the Quick Settings tile: Android 10+
 * only lets a focused app read the clipboard, so we take focus for a moment, read, send, finish.
 */
class ClipboardSendActivity : Activity() {
    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        OrbitRepository.init(this)
        if (OrbitRepository.node == null) OrbitService.start(this)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || done) return
        done = true
        val text = ClipboardBridge.read(this)
        val app = applicationContext
        CoroutineScope(Dispatchers.Main).launch {
            withTimeoutOrNull(4000) { OrbitRepository.running.first { it } }
            withTimeoutOrNull(3000) { OrbitRepository.devices.first { m -> m.values.any { it.paired && it.connected } } }
            val sent = if (text == null) null else ClipboardBridge.send(app, text)
            Toast.makeText(app, when {
                text == null -> "Clipboard is empty"
                sent != null -> "Clipboard sent to $sent"
                else -> "Couldn't send clipboard"
            }, Toast.LENGTH_SHORT).show()
        }
        finish()
        if (Build.VERSION.SDK_INT >= 34) overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        else @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }
}

/** Quick Settings tile: "Send clipboard". */
class ClipboardTileService : TileService() {
    override fun onClick() {
        super.onClick()
        val intent = Intent(this, ClipboardSendActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(intent)
        }
    }
}

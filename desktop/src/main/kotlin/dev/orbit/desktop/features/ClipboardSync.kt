package dev.orbit.desktop.features

import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.model.ClipEntry
import dev.orbit.desktop.model.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection

/**
 * Two-way clipboard sync. AWT has no reliable change notification on Windows, so the clipboard is
 * polled every 1.2 s, and only while a paired device is connected (no work at all when idle).
 * Echo loops are avoided by remembering the last text that crossed the link.
 */
class ClipboardSync(private val model: AppModel) {
    private var job: Job? = null
    private var lastSeen: String? = null
    private var lastSynced: String? = null

    fun setActive(active: Boolean) {
        if (model.demo) return
        if (active && job == null) {
            lastSeen = read()
            job = model.scope.launch {
                while (isActive) {
                    delay(1200)
                    poll()
                }
            }
        } else if (!active) {
            job?.cancel()
            job = null
        }
    }

    fun stop() = setActive(false)

    fun read(): String? = try {
        val cb = Toolkit.getDefaultToolkit().systemClipboard
        if (cb.isDataFlavorAvailable(DataFlavor.stringFlavor)) cb.getData(DataFlavor.stringFlavor) as? String else null
    } catch (_: Exception) {
        null // busy (another app holds it) or non-text
    }

    private suspend fun poll() {
        if (!model.settings.data.clipboardSync) return
        val text = withContext(Dispatchers.IO) { read() } ?: return
        if (text == lastSeen) return
        lastSeen = text
        if (text.isEmpty() || text == lastSynced) return
        if (text.toByteArray().size > 900_000) { Log.warn("clipboard too large to sync"); return }
        lastSynced = text
        val targets = model.connectedPaired
        for (d in targets) runCatching { model.node?.sendClipboard(d.id, text) }.onSuccess { model.pulse(d.id) }
        if (targets.isNotEmpty()) {
            record(text, null)
            Log.info("clipboard → ${targets.size} device(s) (${text.length} chars)")
        }
    }

    fun noteSent(text: String, deviceId: String) {
        lastSynced = text
        lastSeen = text
        record(text, null)
    }

    /** Text from the phone: set the clipboard without echoing it back. */
    fun applyRemote(text: String, fromDevice: String, announce: Boolean, force: Boolean = false) {
        if (!force && !model.settings.data.clipboardSync) return
        lastSynced = text
        lastSeen = text
        record(text, fromDevice)
        if (model.demo) return
        try {
            Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
        } catch (e: Exception) {
            Log.warn("setting clipboard failed: ${e.message}")
        }
        Log.info("clipboard ← ${model.deviceName(fromDevice)} (${text.length} chars)")
        if (announce) model.toast("clipboard", "Clipboard from ${model.deviceName(fromDevice)}", text.take(80))
    }

    private fun record(text: String, from: String?) {
        model.clipboardHistory.removeAll { it.text == text }
        model.clipboardHistory.add(0, ClipEntry(text, from))
        if (model.clipboardHistory.size > 20) model.clipboardHistory.removeRange(20, model.clipboardHistory.size)
    }
}

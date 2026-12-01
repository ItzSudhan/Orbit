package dev.orbit.desktop.features

import androidx.compose.ui.window.Notification
import androidx.compose.ui.window.TrayState
import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.model.Section

/**
 * OS notifications. On Windows `TrayIcon.displayMessage` (what Compose's TrayState uses) shows a
 * native toast attributed to Orbit.exe; clicking it fires the tray action, which opens the window
 * at [lastTarget] (e.g. the Notifications screen, where reply/actions live).
 * Skipped while the Orbit window is focused: the in-app toast covers that case.
 */
class OsNotifier(private val model: AppModel) {
    var tray: TrayState? = null
    var windowFocused = false
    var lastTarget: Section? = null
        private set

    fun post(title: String, body: String, target: Section?, force: Boolean = false) {
        if (model.demo) return
        if (windowFocused && model.windowVisible && !force) return
        lastTarget = target
        tray?.sendNotification(Notification(title.ifBlank { "Orbit" }, body.take(240), Notification.Type.None))
    }

    /** Called from the tray action / toast click. */
    fun consumeTarget(): Section? = lastTarget.also { lastTarget = null }
}

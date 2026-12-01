package dev.orbit.android.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.Screenshot
import androidx.compose.material.icons.outlined.Slideshow
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.WavingHand
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.vector.ImageVector

@Immutable
data class Feature(val key: String, val route: String, val title: String, val subtitle: String, val icon: ImageVector)

/** Every capability the app exposes. Routes are nav destinations or one-tap actions (see runFeature). */
object Features {
    val Ping = Feature("ping", "ping", "Ping", "Say hi to your computer", Icons.Outlined.WavingHand)
    val Find = Feature("find", "find", "Find", "Ring your computer", Icons.Outlined.Radar)
    val Clipboard = Feature("clipboard", "clipboard", "Clipboard", "Copy here, paste there", Icons.Outlined.ContentPaste)
    val Files = Feature("send", "files", "Send files", "Transfers & downloads", Icons.Outlined.FileUpload)
    val Share = Feature("share", "share", "Share link", "Open a URL on your computer", Icons.Outlined.Link)
    val Media = Feature("media", "media", "Media", "Control what's playing", Icons.Outlined.PlayCircle)
    val Touchpad = Feature("touchpad", "touchpad", "Remote", "Touchpad, mouse & clicks", Icons.Outlined.TouchApp)
    val Commands = Feature("commands", "commands", "Commands", "Run shortcuts on your computer", Icons.Outlined.RocketLaunch)
    val Notifications = Feature("notifications", "notifications", "Notifications", "Mirror phone notifications", Icons.Outlined.NotificationsNone)
    val Screen = Feature("screen", "screen", "Screen", "Watch & control live", Icons.Outlined.Cast)
    val Screenshot = Feature("screenshot", "screenshot", "Screenshot", "Grab your computer's screen", Icons.Outlined.Screenshot)
    val RemoteFiles = Feature("remotefiles", "remotefiles", "Browse", "Browse & download its files", Icons.Outlined.FolderOpen)
    val Power = Feature("power", "power", "Power", "Sleep, lock, restart", Icons.Outlined.PowerSettingsNew)
    val Keyboard = Feature("keyboard", "keyboard", "Keyboard", "Type on your computer", Icons.Outlined.Keyboard)
    val Presentation = Feature("presentation", "presentation", "Slides", "Presentation remote", Icons.Outlined.Slideshow)
    val Volume = Feature("volume", "media", "Volume", "Volume & media keys", Icons.AutoMirrored.Outlined.VolumeUp)
    val Transfers = Feature("transfers", "files", "Transfers", "Progress & history", Icons.Outlined.SwapVert)

    /** Home shortcut row: the main features. */
    val quick = listOf(Files, Clipboard, Touchpad, Screen, Media, Commands, RemoteFiles, Power, Keyboard, Presentation, Find, Notifications)

    /** "All actions", grouped. */
    val groups = listOf(
        "Share" to listOf(Files, Share, Clipboard),
        "View & control" to listOf(Screen, Screenshot, Touchpad, Keyboard, Presentation),
        "Media & volume" to listOf(Media, Volume),
        "Files" to listOf(RemoteFiles, Transfers),
        "Commands" to listOf(Commands),
        "Power" to listOf(Power),
        "Find" to listOf(Find, Ping),
        "Phone" to listOf(Notifications),
    )

    val all = groups.flatMap { it.second }
}

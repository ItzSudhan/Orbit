package dev.orbit.android.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Assignment
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.SettingsInputAntenna
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.DesktopMac
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.SwapVert
import dev.orbit.android.ui.components.Feature
import dev.orbit.android.ui.theme.OrbitColors

object Features {
    val Ping = Feature("ping", "Ping", "Say hi", Icons.Rounded.SettingsInputAntenna, listOf(OrbitColors.Blue))
    val Find = Feature("find", "Find", "Ring your Mac", Icons.Rounded.Place, listOf(OrbitColors.Pink))
    val Clipboard = Feature("clipboard", "Clipboard", "Copy here, paste there", Icons.Rounded.Assignment, listOf(OrbitColors.Purple))
    val Files = Feature("files", "Send files", "Transfers & downloads", Icons.Rounded.Send, listOf(OrbitColors.Green))
    val Share = Feature("share", "Share link", "Open a URL on the Mac", Icons.Rounded.Link, listOf(OrbitColors.Orange))
    val Media = Feature("media", "Media", "Control what's playing", Icons.Rounded.PlayCircle, listOf(OrbitColors.Blue))
    val Touchpad = Feature("touchpad", "Touchpad", "Mouse, keyboard, slides", Icons.Rounded.TouchApp, listOf(OrbitColors.Accent))
    val Commands = Feature("commands", "Commands", "Run Mac shortcuts", Icons.Rounded.RocketLaunch, listOf(OrbitColors.Teal))
    val Notifications = Feature("notifications", "Notifications", "Mirror to your Mac", Icons.Rounded.Notifications, listOf(OrbitColors.Amber))
    val Transfers = Feature("files", "Transfers", "Files in flight", Icons.Rounded.Send, listOf(OrbitColors.Green))

    val MacScreen = Feature("macscreen", "Mac screen", "Watch & control live", Icons.Rounded.DesktopMac, listOf(OrbitColors.AccentDeep))
    val Screenshot = Feature("screenshot", "Screenshot", "Grab the Mac's screen", Icons.Rounded.Screenshot, listOf(OrbitColors.Purple))
    val MacFiles = Feature("macfiles", "Mac files", "Browse & download", Icons.Rounded.FolderOpen, listOf(OrbitColors.Orange))
    val Power = Feature("power", "Power", "Sleep, lock, restart", Icons.Rounded.PowerSettingsNew, listOf(OrbitColors.Red))
    val Keyboard = Feature("keyboard", "Keyboard", "Type on the Mac", Icons.Rounded.Keyboard, listOf(OrbitColors.Blue))
    val Presentation = Feature("presentation", "Slides", "Presentation remote", Icons.Rounded.Slideshow, listOf(OrbitColors.Pink))
    val Volume = Feature("media", "Volume", "Mac volume & media", Icons.Rounded.VolumeUp, listOf(OrbitColors.Teal))
    val TransfersF = Feature("files", "Transfers", "Progress & history", Icons.Rounded.SwapVert, listOf(OrbitColors.Green))

    /** Home grid: the most used actions. */
    val quick = listOf(Ping, Find, Clipboard, Files, Share, Media, MacScreen, Screenshot, Touchpad)

    /** "See all" sheet, grouped. */
    val groups = listOf(
        "Share" to listOf(Files, Share, Clipboard),
        "View & control" to listOf(MacScreen, Screenshot, Touchpad, Keyboard, Presentation),
        "Media & volume" to listOf(Media, Volume),
        "Files" to listOf(MacFiles, TransfersF),
        "Commands" to listOf(Commands),
        "Power" to listOf(Power),
        "Find" to listOf(Find, Ping),
        "Phone" to listOf(Notifications),
    )
}

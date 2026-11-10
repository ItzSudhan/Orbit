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

    val quick = listOf(Ping, Find, Clipboard, Files, Share, Media, Touchpad, Commands, Notifications)
}

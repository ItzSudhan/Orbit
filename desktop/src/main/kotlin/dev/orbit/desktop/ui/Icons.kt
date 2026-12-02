package dev.orbit.desktop.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.automirrored.outlined.TextSnippet
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeDown
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.graphics.vector.ImageVector

/** Material Symbols (Outlined) by the short names used across the app. */
object OrbitIcons {
    fun of(name: String): ImageVector = when (name) {
        "home" -> Icons.Outlined.Home
        "devices" -> Icons.Outlined.Devices
        "messages" -> Icons.Outlined.ChatBubbleOutline
        "folder" -> Icons.Outlined.Folder
        "phone" -> Icons.Outlined.PhoneAndroid
        "tablet" -> Icons.Outlined.TabletAndroid
        "laptop" -> Icons.Outlined.LaptopWindows
        "desktop" -> Icons.Outlined.DesktopWindows
        "bell" -> Icons.Outlined.Notifications
        "media" -> Icons.Outlined.PlayCircle
        "transfers" -> Icons.Outlined.SwapVert
        "command" -> Icons.Outlined.Terminal
        "terminal" -> Icons.Outlined.Terminal
        "settings" -> Icons.Outlined.Settings
        "shield" -> Icons.Outlined.Shield
        "link" -> Icons.Outlined.Link
        "unlink" -> Icons.Outlined.LinkOff
        "close" -> Icons.Outlined.Close
        "warning" -> Icons.Outlined.WarningAmber
        "ping" -> Icons.Outlined.WifiTethering
        "text" -> Icons.AutoMirrored.Outlined.TextSnippet
        "call" -> Icons.Outlined.Call
        "download" -> Icons.Outlined.Download
        "upload" -> Icons.Outlined.Upload
        "check" -> Icons.Outlined.CheckCircle
        "block" -> Icons.Outlined.Block
        "send" -> Icons.AutoMirrored.Outlined.Send
        "offline" -> Icons.Outlined.CloudOff
        "ring" -> Icons.Outlined.PhonelinkRing
        "clipboard" -> Icons.Outlined.ContentPaste
        "network" -> Icons.Outlined.Lan
        "lock" -> Icons.Outlined.Lock
        "reply" -> Icons.AutoMirrored.Outlined.Reply
        "screenshot" -> Icons.Outlined.Screenshot
        "camera" -> Icons.Outlined.PhotoCamera
        "selfie" -> Icons.Outlined.CameraFront
        "screen" -> Icons.Outlined.ScreenShare
        "chart" -> Icons.Outlined.BarChart
        "wave" -> Icons.Outlined.WavingHand
        "sleep" -> Icons.Outlined.Bedtime
        "sparkles" -> Icons.Outlined.AutoAwesome
        "mute" -> Icons.AutoMirrored.Outlined.VolumeOff
        "volume" -> Icons.AutoMirrored.Outlined.VolumeUp
        "volumedown" -> Icons.AutoMirrored.Outlined.VolumeDown
        "display" -> Icons.Outlined.DesktopAccessDisabled
        "power" -> Icons.Outlined.PowerSettingsNew
        "restart" -> Icons.Outlined.RestartAlt
        "logout" -> Icons.Outlined.Logout
        "search" -> Icons.Outlined.Search
        "open" -> Icons.Outlined.NorthEast
        "back" -> Icons.AutoMirrored.Outlined.ArrowBack
        "play" -> Icons.Outlined.PlayArrow
        "pause" -> Icons.Outlined.Pause
        "next" -> Icons.Outlined.SkipNext
        "previous" -> Icons.Outlined.SkipPrevious
        "battery" -> Icons.Outlined.Battery5Bar
        "charging" -> Icons.Outlined.BatteryChargingFull
        "qr" -> Icons.Outlined.QrCode2
        "wifi" -> Icons.Outlined.Wifi
        "cloud" -> Icons.Outlined.Cloud
        "bluetooth" -> Icons.Outlined.Bluetooth
        "tailscale" -> Icons.Outlined.VpnLock
        "image" -> Icons.Outlined.Image
        "video" -> Icons.Outlined.Movie
        "audio" -> Icons.Outlined.MusicNote
        "pdf" -> Icons.Outlined.PictureAsPdf
        "archive" -> Icons.Outlined.FolderZip
        "file" -> Icons.AutoMirrored.Outlined.InsertDriveFile
        "more" -> Icons.Outlined.MoreHoriz
        "add" -> Icons.Outlined.Add
        "delete" -> Icons.Outlined.DeleteOutline
        "refresh" -> Icons.Outlined.Refresh
        "keyboard" -> Icons.Outlined.Keyboard
        "dnd" -> Icons.Outlined.DoNotDisturbOn
        "info" -> Icons.Outlined.Info
        "edit" -> Icons.Outlined.Edit
        "chevron" -> Icons.Outlined.ChevronRight
        "mouse" -> Icons.Outlined.Mouse
        "tune" -> Icons.Outlined.Tune
        "recents" -> Icons.Outlined.CropSquare
        "homekey" -> Icons.Outlined.RadioButtonUnchecked
        "vibrate" -> Icons.Outlined.Vibration
        "signal" -> Icons.Outlined.SignalCellularAlt
        "memory" -> Icons.Outlined.Memory
        "storage" -> Icons.Outlined.Storage
        "timer" -> Icons.Outlined.Timer
        "copy" -> Icons.Outlined.ContentCopy
        "stop" -> Icons.Outlined.Stop
        "palette" -> Icons.Outlined.Palette
        "rocket" -> Icons.Outlined.RocketLaunch
        "computer" -> Icons.Outlined.Computer
        "music" -> Icons.Outlined.MusicNote
        "screenoff" -> Icons.Outlined.StopScreenShare
        "hourglass" -> Icons.Outlined.HourglassEmpty
        "grid" -> Icons.Outlined.GridView
        "list" -> Icons.Outlined.ViewAgenda
        else -> Icons.Outlined.Circle
    }
}

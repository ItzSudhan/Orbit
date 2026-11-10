package dev.orbit.android.ui.components

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.orbit.android.feature.NotificationMirrorService
import dev.orbit.android.feature.remote.RemotePermissions
import dev.orbit.android.service.OrbitService
import dev.orbit.android.ui.theme.OrbitColors

class PermItem(
    val key: String, val title: String, val why: String, val icon: ImageVector, val color: Color,
    val granted: (Context) -> Boolean,
    val runtime: Array<String>? = null,
    val open: ((Context) -> Unit)? = null,
)

private fun g(c: Context, vararg p: String) = p.all { RemotePermissions.granted(c, it) }

@SuppressLint("BatteryLife")
fun permissionItems(): List<PermItem> = buildList {
    if (Build.VERSION.SDK_INT >= 33) add(PermItem("post", "Notifications", "Connection status, pairing requests, incoming files", Icons.Rounded.Notifications, OrbitColors.Accent,
        { g(it, Manifest.permission.POST_NOTIFICATIONS) }, arrayOf(Manifest.permission.POST_NOTIFICATIONS)))
    add(PermItem("listener", "Notification access", "Mirror notifications to the Mac and share phone media", Icons.Rounded.NotificationsActive, OrbitColors.Amber,
        { NotificationMirrorService.isEnabled(it) }, open = { it.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }))
    add(PermItem("a11y", "Remote control (Accessibility)", "Let your Mac tap, swipe, type and lock this phone", Icons.Rounded.TouchApp, OrbitColors.Purple,
        { RemotePermissions.accessibilityEnabled(it) }, open = { RemotePermissions.openAccessibilitySettings(it) }))
    add(PermItem("files", "All files access", "Browse this phone's storage from the Mac", Icons.Rounded.Folder, OrbitColors.Orange,
        { RemotePermissions.allFilesGranted(it) }, open = { RemotePermissions.openAllFilesSettings(it) }))
    add(PermItem("media", "Photos & media", "Fallback file browsing and thumbnails", Icons.Rounded.Photo, OrbitColors.Pink,
        { g(it, *RemotePermissions.mediaPermissions) }, RemotePermissions.mediaPermissions))
    add(PermItem("sms", "SMS & contacts", "Read and send texts from the Mac (sideload builds)", Icons.Rounded.Sms, OrbitColors.Green,
        { g(it, *RemotePermissions.smsPermissions) && g(it, Manifest.permission.READ_CONTACTS) }, RemotePermissions.smsPermissions + Manifest.permission.READ_CONTACTS))
    add(PermItem("phone", "Phone calls", "Show incoming and missed calls on the Mac", Icons.Rounded.Phone, OrbitColors.Teal,
        { g(it, Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_CALL_LOG) }, arrayOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_CALL_LOG)))
    add(PermItem("camera", "Camera", "Scan pairing codes; let the Mac take a photo", Icons.Rounded.CameraAlt, OrbitColors.Blue,
        { g(it, Manifest.permission.CAMERA) }, arrayOf(Manifest.permission.CAMERA)))
    val bt = if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT) else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    add(PermItem("bt", "Nearby devices", "Bluetooth LE link when Wi-Fi is unavailable", Icons.Rounded.Bluetooth, OrbitColors.Purple,
        { g(it, *bt) }, bt))
    add(PermItem("dnd", "Do Not Disturb access", "Let the Mac toggle Do Not Disturb", Icons.Rounded.DoNotDisturbOn, OrbitColors.Sub,
        { RemotePermissions.dndAccessGranted(it) }, open = { RemotePermissions.openDndSettings(it) }))
    add(PermItem("battery", "Run in background", "Keep the link alive with battery optimization off", Icons.Rounded.BatteryChargingFull, OrbitColors.Teal,
        { it.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(it.packageName) },
        open = { runCatching { it.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${it.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }))
}

/** Re-evaluates on every resume (users come back from system settings). */
@Composable
fun rememberResumeTick(): Int {
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    return tick
}

@Composable
fun PermissionList(items: List<PermItem> = remember { permissionItems() }) {
    val ctx = LocalContext.current
    val tick = rememberResumeTick()
    var bump by remember { mutableIntStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        bump++
        OrbitService.start(ctx, OrbitService.ACTION_BLE_RESTART)
    }
    Column {
        items.forEach { p ->
            val ok = remember(tick, bump) { runCatching { p.granted(ctx) }.getOrDefault(false) }
            Row(
                Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                    .clickable(enabled = !ok) { if (p.runtime != null) launcher.launch(p.runtime) else p.open?.invoke(ctx) }
                    .padding(vertical = 10.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(p.color.copy(alpha = 0.13f)), contentAlignment = Alignment.Center) {
                    Icon(p.icon, null, tint = p.color, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.title, style = MaterialTheme.typography.titleSmall, color = OrbitColors.Ink)
                    Text(p.why, style = MaterialTheme.typography.bodySmall, color = OrbitColors.Sub)
                }
                Spacer(Modifier.width(8.dp))
                if (ok) Box(Modifier.size(28.dp).clip(CircleShape).background(OrbitColors.Green.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Check, "Granted", tint = OrbitColors.Green, modifier = Modifier.size(18.dp))
                } else Text("Allow", color = Color.White, style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.clip(CircleShape).background(OrbitColors.Accent).padding(horizontal = 14.dp, vertical = 7.dp))
            }
        }
    }
}

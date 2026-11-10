package dev.orbit.android.ui.screens

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.feature.NotificationMirrorService
import dev.orbit.android.ui.Features
import dev.orbit.android.ui.components.GlassCard
import dev.orbit.android.ui.components.GradientButton
import dev.orbit.android.ui.components.OrbitScreen
import dev.orbit.android.ui.components.SectionLabel
import dev.orbit.android.ui.components.SettingRow
import dev.orbit.android.ui.components.TopLevelInset
import dev.orbit.android.ui.components.rememberResumeTick
import dev.orbit.android.ui.theme.OrbitColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class AppEntry(val pkg: String, val label: String, val icon: Drawable?)

@Composable
fun NotificationsScreen(back: () -> Unit) {
    val ctx = LocalContext.current
    val tick = rememberResumeTick()
    val enabled = remember(tick) { NotificationMirrorService.isEnabled(ctx) }
    val settings by OrbitRepository.settingsState.collectAsStateWithLifecycle()
    val mirrored by NotificationMirrorService.mirrored.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = ctx.packageManager
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pm.queryIntentActivities(launcher, PackageManager.MATCH_ALL).map { it.activityInfo.packageName }.distinct()
                .filter { it != ctx.packageName }
                .map { p -> AppEntry(p, runCatching { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() }.getOrDefault(p), runCatching { pm.getApplicationIcon(p) }.getOrNull()) }
                .sortedBy { it.label.lowercase() }
        }
    }
    OrbitScreen("Notifications", null, feature = Features.Notifications, subtitle = if (mirrored > 0) "$mirrored on your Mac right now" else "Mirror phone notifications to your Mac", bottomInset = TopLevelInset) {
        if (!enabled) {
            GlassCard(Modifier.fillMaxWidth(), tint = OrbitColors.Amber.copy(alpha = 0.05f)) {
                SettingRow("Notification access needed", "Android asks you to switch Orbit on in a system list. Find Orbit and allow it.", Icons.Rounded.NotificationsActive)
                Spacer(Modifier.height(8.dp))
                GradientButton("Open notification access", Modifier.fillMaxWidth()) {
                    ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }
            }
        }
        GlassCard(Modifier.fillMaxWidth()) {
            SettingRow("Mirror notifications", "Reply, dismiss and run actions from the Mac") {
                Switch(settings.notificationMirroring, { v -> scope.launch { OrbitRepository.settings.update { it.copy(notificationMirroring = v) } } }, colors = switchColors())
            }
            SettingRow("Share phone media", "Your Mac sees and controls what plays here") {
                Switch(settings.mirrorMedia, { v -> scope.launch { OrbitRepository.settings.update { it.copy(mirrorMedia = v) } } }, colors = switchColors())
            }
            SettingRow("Calls", "Ringing and missed calls appear on the Mac") {
                Switch(settings.telephony, { v -> scope.launch { OrbitRepository.settings.update { it.copy(telephony = v) } } }, colors = switchColors())
            }
        }
        SectionLabel("Apps")
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Search apps") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) }, colors = orbitFieldColors(), shape = MaterialTheme.shapes.extraLarge)
        GlassCard(Modifier.fillMaxWidth()) {
            val filtered = apps.filter { query.isBlank() || it.label.contains(query, true) }
            if (filtered.isEmpty()) Text("Loading apps…", color = OrbitColors.Sub)
            filtered.forEach { a ->
                val on = a.pkg !in settings.blockedApps
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    val bmp = remember(a.pkg) { a.icon?.let { NotificationMirrorService.drawableToBitmap(it, 96).asImageBitmap() } }
                    if (bmp != null) Image(bmp, null, Modifier.size(36.dp).clip(CircleShape)) else Spacer(Modifier.size(36.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) { Text(a.label, color = OrbitColors.Ink, style = MaterialTheme.typography.titleSmall) }
                    Switch(on, { v ->
                        scope.launch { OrbitRepository.settings.update { s -> s.copy(blockedApps = if (v) s.blockedApps - a.pkg else s.blockedApps + a.pkg) } }
                    }, colors = switchColors())
                }
            }
        }
    }
}

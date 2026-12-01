package dev.orbit.android.ui.screens

import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.feature.NotificationMirrorService
import dev.orbit.android.ui.components.CheckCircle
import dev.orbit.android.ui.components.IconCircle
import dev.orbit.android.ui.components.ListRow
import dev.orbit.android.ui.components.OrbitCard
import dev.orbit.android.ui.components.OrbitLazyScreen
import dev.orbit.android.ui.components.OrbitSwitch
import dev.orbit.android.ui.components.PrimaryButton
import dev.orbit.android.ui.components.SearchField
import dev.orbit.android.ui.components.SectionHeader
import dev.orbit.android.ui.components.StatusChip
import dev.orbit.android.ui.components.Tone
import dev.orbit.android.ui.components.groupedRow
import dev.orbit.android.ui.components.rememberResumeTick
import dev.orbit.android.ui.theme.Orbit
import dev.orbit.android.ui.theme.OrbitShapes
import dev.orbit.android.ui.theme.OrbitType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class AppEntry(val pkg: String, val label: String)

/** Small icon cache so scrolling the app list doesn't re-decode icons (max ~64 × 30 KB). */
private val iconCache = LruCache<String, ImageBitmap>(64)

@Composable
fun NotificationsScreen() {
    val ctx = LocalContext.current
    val tick = rememberResumeTick()
    val enabled = remember(tick) { NotificationMirrorService.isEnabled(ctx) }
    val settings by OrbitRepository.settingsState.collectAsStateWithLifecycle()
    val mirrored by NotificationMirrorService.mirrored.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var apps by remember { mutableStateOf<List<AppEntry>?>(null) }
    var query by remember { mutableStateOf("") }
    val c = Orbit.colors
    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = ctx.packageManager
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pm.queryIntentActivities(launcher, PackageManager.MATCH_ALL).map { it.activityInfo.packageName }.distinct()
                .filter { it != ctx.packageName }
                .map { p -> AppEntry(p, runCatching { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() }.getOrDefault(p)) }
                .sortedBy { it.label.lowercase() }
        }
    }
    val filtered = remember(apps, query) { apps.orEmpty().filter { query.isBlank() || it.label.contains(query, true) } }

    OrbitLazyScreen("Notifications", null, subtitle = if (mirrored > 0) "$mirrored on your computer right now" else "Mirror to your computer", gap = 0.dp) {
        if (!enabled) item(key = "access") {
            OrbitCard(Modifier.fillMaxWidth().padding(bottom = 12.dp), tone = Tone.Primary, radius = OrbitShapes.xl) {
                StatusChip("Access needed", Icons.Outlined.NotificationsActive)
                Spacer(Modifier.height(12.dp))
                Text("Let Orbit read notifications", style = OrbitType.title2)
                Text("Android asks you to switch Orbit on in a system list. Find Orbit and allow it.", style = OrbitType.body, color = c.primaryInk.copy(alpha = 0.8f))
                Spacer(Modifier.height(14.dp))
                PrimaryButton("Open notification access", { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }, Modifier.fillMaxWidth(), tone = Tone.Raised)
            }
        }
        item(key = "toggles") {
            OrbitCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = 6.dp)) {
                ListRow("Mirror notifications", subtitle = "Reply, dismiss and run actions from your computer", leading = { IconCircle(Icons.Outlined.NotificationsNone, filled = settings.notificationMirroring) },
                    trailing = { OrbitSwitch(settings.notificationMirroring, { v -> scope.launch { OrbitRepository.settings.update { it.copy(notificationMirroring = v) } } }) })
                ListRow("Share phone media", subtitle = "Your computer sees and controls what plays here", divider = true, leading = { IconCircle(Icons.Outlined.PlayCircle, filled = settings.mirrorMedia) },
                    trailing = { OrbitSwitch(settings.mirrorMedia, { v -> scope.launch { OrbitRepository.settings.update { it.copy(mirrorMedia = v) } } }) })
                ListRow("Calls", subtitle = "Ringing and missed calls appear on your computer", divider = true, leading = { IconCircle(Icons.Outlined.Call, filled = settings.telephony) },
                    trailing = { OrbitSwitch(settings.telephony, { v -> scope.launch { OrbitRepository.settings.update { it.copy(telephony = v) } } }) })
            }
        }
        item(key = "apps-h") { SectionHeader("Apps", Modifier.padding(top = 12.dp, bottom = 12.dp)) }
        item(key = "search") { SearchField(query, { query = it }, "Search apps", Modifier.padding(bottom = 12.dp)) }
        if (apps == null) item(key = "loading") { Text("Loading apps…", style = OrbitType.body, color = c.inkMuted, modifier = Modifier.padding(8.dp)) }
        itemsIndexed(filtered, key = { _, a -> a.pkg }) { i, a ->
            val on = a.pkg !in settings.blockedApps
            val toggle = { scope.launch { OrbitRepository.settings.update { s -> s.copy(blockedApps = if (on) s.blockedApps + a.pkg else s.blockedApps - a.pkg) } }; Unit }
            Column(Modifier.fillMaxWidth().groupedRow(i, filtered.lastIndex, c.surface)) {
                ListRow(
                    a.label, subtitle = if (on) "Mirrored" else "Muted", divider = i > 0, onClick = toggle,
                    leading = { AppIcon(a.pkg) },
                    trailing = { CheckCircle(on) },
                )
            }
        }
    }
}

@Composable
private fun AppIcon(pkg: String) {
    val ctx = LocalContext.current
    val bmp by produceState(iconCache.get(pkg), pkg) {
        if (value == null) value = withContext(Dispatchers.IO) {
            runCatching { NotificationMirrorService.drawableToBitmap(ctx.packageManager.getApplicationIcon(pkg), 72).asImageBitmap() }.getOrNull()
                ?.also { iconCache.put(pkg, it) }
        }
    }
    val b = bmp
    if (b != null) Image(b, null, Modifier.size(42.dp).clip(CircleShape)) else IconCircle(Icons.Outlined.NotificationsNone)
}

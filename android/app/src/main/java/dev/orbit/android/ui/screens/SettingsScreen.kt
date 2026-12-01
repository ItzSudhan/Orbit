package dev.orbit.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryStd
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.FolderShared
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.ScreenShare
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.BuildConfig
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.data.OrbitSettings
import dev.orbit.android.ui.components.IconCircle
import dev.orbit.android.ui.components.ListContainer
import dev.orbit.android.ui.components.ListRow
import dev.orbit.android.ui.components.OrbitCard
import dev.orbit.android.ui.components.OrbitScreen
import dev.orbit.android.ui.components.OrbitSwitch
import dev.orbit.android.ui.components.OrbitTextField
import dev.orbit.android.ui.components.PermissionList
import dev.orbit.android.ui.components.PrimaryButton
import dev.orbit.android.ui.components.SectionHeader
import dev.orbit.android.ui.components.StatusChip
import dev.orbit.android.ui.components.Tone
import dev.orbit.android.ui.theme.Orbit
import dev.orbit.android.ui.theme.OrbitShapes
import dev.orbit.android.ui.theme.OrbitType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.orbit_core.orbitCoreVersion
import uniffi.orbit_core.orbitProtocolVersion
import java.net.HttpURLConnection
import java.net.URL

@Composable
fun SettingsScreen() {
    val s by OrbitRepository.settingsState.collectAsStateWithLifecycle()
    val selfId by OrbitRepository.selfId.collectAsStateWithLifecycle()
    val addrs by OrbitRepository.localAddresses.collectAsStateWithLifecycle()
    val ble by OrbitRepository.bleStatus.collectAsStateWithLifecycle()
    val running by OrbitRepository.running.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    fun set(f: (OrbitSettings) -> OrbitSettings) = scope.launch { OrbitRepository.settings.update(f) }
    var name by remember(s.deviceName) { mutableStateOf(s.deviceName) }
    var relay by remember(s.relayUrl) { mutableStateOf(s.relayUrl) }
    var relayStatus by remember { mutableStateOf<String?>(null) }
    val c = Orbit.colors

    OrbitScreen("Settings", null, subtitle = "Orbit ${BuildConfig.VERSION_NAME}") {
        // Profile card
        OrbitCard(Modifier.fillMaxWidth(), tone = Tone.Primary, radius = OrbitShapes.xl) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp).background(androidx.compose.ui.graphics.Color.White, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.PhoneAndroid, null, tint = androidx.compose.ui.graphics.Color(0xFF16171C), modifier = Modifier.size(26.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("This phone", style = OrbitType.label, color = c.primaryInk.copy(alpha = 0.75f))
                    Text(s.deviceName, style = OrbitType.title2, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(8.dp))
                StatusChip(if (running) "Online" else "Starting", dotColor = if (running) c.success else c.inkFaint)
            }
            Spacer(Modifier.height(16.dp))
            OrbitTextField(name, { name = it }, label = "Device name")
            Spacer(Modifier.height(10.dp))
            PrimaryButton("Save name", { set { it.copy(deviceName = name.trim()) } }, Modifier.fillMaxWidth(), tone = Tone.Raised, enabled = name.isNotBlank() && name != s.deviceName)
        }

        SectionHeader("Features")
        ListContainer {
            @Composable
            fun toggle(title: String, sub: String, v: Boolean, icon: ImageVector, first: Boolean = false, f: (Boolean) -> Unit) =
                ListRow(title, subtitle = sub, divider = !first, leading = { IconCircle(icon, filled = v) }, trailing = { OrbitSwitch(v, f) }, onClick = { f(!v) })
            toggle("Auto-accept files", "From paired devices; otherwise you'll be asked", s.autoAcceptFiles, Icons.Outlined.Download, first = true) { v -> set { it.copy(autoAcceptFiles = v) } }
            toggle("Auto-send clipboard", "When you copy while Orbit is open", s.clipboardAutoSend, Icons.Outlined.ContentPaste) { v -> set { it.copy(clipboardAutoSend = v) } }
            toggle("Open shared links directly", "Otherwise show a notification", s.openUrlsDirectly, Icons.Outlined.Link) { v -> set { it.copy(openUrlsDirectly = v) } }
            toggle("Report battery", "Your computer shows this phone's battery", s.batteryReporting, Icons.Outlined.BatteryStd) { v -> set { it.copy(batteryReporting = v) } }
            toggle("Share phone files", "Let your computer browse and download files", s.fsSharing, Icons.Outlined.FolderShared) { v -> set { it.copy(fsSharing = v) } }
            toggle("Remote control & screen", "Let your computer view the screen, tap, type and use the camera", s.remoteControl, Icons.Outlined.ScreenShare) { v -> set { it.copy(remoteControl = v) } }
            toggle("SMS & contacts", "Let your computer read and send texts", s.smsSync, Icons.Outlined.Sms) { v -> set { it.copy(smsSync = v) } }
            toggle("Bluetooth LE link", "Status: $ble", s.bleEnabled, Icons.Outlined.Bluetooth) { v -> set { it.copy(bleEnabled = v) } }
            toggle("Wallpaper accent", "Use your wallpaper's color instead of periwinkle", s.dynamicColor, Icons.Outlined.Palette) { v -> set { it.copy(dynamicColor = v) } }
            if (BuildConfig.DEBUG) toggle("Debug: auto-accept pairing", "Accept every incoming pairing request (testing only)", s.debugAutoAcceptPairing, Icons.Outlined.BugReport) { v -> set { it.copy(debugAutoAcceptPairing = v) } }
        }

        SectionHeader("Relay")
        OrbitCard(Modifier.fillMaxWidth()) {
            Text("A relay links your devices when they're on different networks. Everything stays end-to-end encrypted.", style = OrbitType.caption, color = c.inkMuted)
            Spacer(Modifier.height(12.dp))
            OrbitTextField(relay, { relay = it; relayStatus = null }, label = "Relay URL", placeholder = "wss://orbit-relay.example.workers.dev", leading = Icons.Outlined.Cloud)
            relayStatus?.let { Text(it, style = OrbitType.caption, color = if (it.startsWith("✓")) c.success else c.danger, modifier = Modifier.fillMaxWidth()) }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton("Test", {
                    relayStatus = "Testing…"
                    scope.launch { relayStatus = withContext(Dispatchers.IO) { testRelay(relay) } }
                }, Modifier.weight(1f), tone = Tone.Sunken, enabled = relay.isNotBlank())
                PrimaryButton("Save", { set { it.copy(relayUrl = relay.trim()) } }, Modifier.weight(1f), enabled = relay != s.relayUrl)
            }
        }

        SectionHeader("Permissions")
        OrbitCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = 6.dp)) { PermissionList() }

        UpdatesSection(s.autoUpdateCheck) { v -> set { it.copy(autoUpdateCheck = v) } }

        SectionHeader("About")
        ListContainer {
            ListRow("Device ID", subtitle = selfId?.chunked(4)?.joinToString(" ") ?: "—", leading = { IconCircle(Icons.Outlined.Fingerprint) })
            ListRow("Addresses", subtitle = addrs.ifEmpty { listOf("—") }.joinToString("\n"), subtitleLines = 8, divider = true, leading = { IconCircle(Icons.Outlined.Lan) })
            ListRow("Core", subtitle = "orbit-core ${runCatching { orbitCoreVersion() }.getOrDefault("?")} · protocol v${runCatching { orbitProtocolVersion() }.getOrDefault(0u)}",
                divider = true, leading = { IconCircle(Icons.Outlined.Info) })
        }
    }
}

private fun testRelay(url: String): String = runCatching {
    val base = url.trim().replaceFirst("wss://", "https://").replaceFirst("ws://", "http://").trimEnd('/')
    val c = URL("$base/health").openConnection() as HttpURLConnection
    c.connectTimeout = 5000; c.readTimeout = 5000
    val code = c.responseCode
    val body = c.inputStream.bufferedReader().readText().trim()
    if (code == 200 && body.startsWith("ok")) "✓ Relay is healthy" else "Relay answered $code: ${body.take(60)}"
}.getOrElse { "Can't reach relay: ${it.message}" }

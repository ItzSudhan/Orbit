package dev.orbit.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.BuildConfig
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.data.OrbitSettings
import dev.orbit.android.ui.components.GlassButton
import dev.orbit.android.ui.components.GlassCard
import dev.orbit.android.ui.components.OrbitScreen
import dev.orbit.android.ui.components.PermissionList
import dev.orbit.android.ui.components.SectionLabel
import dev.orbit.android.ui.components.SettingRow
import dev.orbit.android.ui.components.TopLevelInset
import dev.orbit.android.ui.theme.OrbitColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.orbit_core.orbitCoreVersion
import uniffi.orbit_core.orbitProtocolVersion
import java.net.HttpURLConnection
import java.net.URL

@Composable
fun SettingsScreen(back: () -> Unit) {
    val s by OrbitRepository.settingsState.collectAsStateWithLifecycle()
    val selfId by OrbitRepository.selfId.collectAsStateWithLifecycle()
    val addrs by OrbitRepository.localAddresses.collectAsStateWithLifecycle()
    val ble by OrbitRepository.bleStatus.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    fun set(f: (OrbitSettings) -> OrbitSettings) = scope.launch { OrbitRepository.settings.update(f) }
    var name by remember(s.deviceName) { mutableStateOf(s.deviceName) }
    var relay by remember(s.relayUrl) { mutableStateOf(s.relayUrl) }
    var relayStatus by remember { mutableStateOf<String?>(null) }

    @Composable
    fun toggle(title: String, sub: String, v: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, f: (Boolean) -> Unit) =
        SettingRow(title, sub, icon) { Switch(v, f, colors = switchColors()) }

    OrbitScreen("Settings", null, subtitle = "Orbit ${BuildConfig.VERSION_NAME}", bottomInset = TopLevelInset) {
        SectionLabel("This phone")
        GlassCard(Modifier.fillMaxWidth()) {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Device name") }, colors = orbitFieldColors(), shape = MaterialTheme.shapes.large)
            Spacer(Modifier.height(8.dp))
            GlassButton("Save name", Modifier.fillMaxWidth(), enabled = name.isNotBlank() && name != s.deviceName) { set { it.copy(deviceName = name.trim()) } }
        }
        SectionLabel("Relay")
        GlassCard(Modifier.fillMaxWidth()) {
            Text("A relay links your devices when they're on different networks. Everything stays end-to-end encrypted.", color = OrbitColors.Sub, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(relay, { relay = it; relayStatus = null }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Relay URL") }, placeholder = { Text("wss://orbit-relay.example.workers.dev") }, colors = orbitFieldColors(), shape = MaterialTheme.shapes.large)
            relayStatus?.let { Text(it, color = if (it.startsWith("✓")) OrbitColors.Green else OrbitColors.Red, style = MaterialTheme.typography.bodySmall) }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassButton("Test", Modifier.weight(1f), Icons.Rounded.Cloud, enabled = relay.isNotBlank()) {
                    relayStatus = "Testing…"
                    scope.launch { relayStatus = withContext(Dispatchers.IO) { testRelay(relay) } }
                }
                GlassButton("Save", Modifier.weight(1f), enabled = relay != s.relayUrl) { set { it.copy(relayUrl = relay.trim()) } }
            }
        }
        SectionLabel("Features")
        GlassCard(Modifier.fillMaxWidth()) {
            toggle("Auto-accept files", "From paired devices; otherwise you'll be asked", s.autoAcceptFiles, Icons.Rounded.Download) { v -> set { it.copy(autoAcceptFiles = v) } }
            toggle("Auto-send clipboard", "When you copy while Orbit is open", s.clipboardAutoSend) { v -> set { it.copy(clipboardAutoSend = v) } }
            toggle("Open shared links directly", "Otherwise show a notification", s.openUrlsDirectly) { v -> set { it.copy(openUrlsDirectly = v) } }
            toggle("Report battery", "Your Mac shows this phone's battery", s.batteryReporting) { v -> set { it.copy(batteryReporting = v) } }
            toggle("Share phone files", "Let the Mac browse and download files", s.fsSharing) { v -> set { it.copy(fsSharing = v) } }
            toggle("Remote control & screen", "Let the Mac view the screen, tap, type and use the camera", s.remoteControl) { v -> set { it.copy(remoteControl = v) } }
            toggle("SMS & contacts", "Let the Mac read and send texts", s.smsSync) { v -> set { it.copy(smsSync = v) } }
            toggle("Bluetooth LE link", "Status: $ble", s.bleEnabled, Icons.Rounded.Bluetooth) { v -> set { it.copy(bleEnabled = v) } }
            toggle("Wallpaper colors", "Use Material You dynamic color", s.dynamicColor, Icons.Rounded.Palette) { v -> set { it.copy(dynamicColor = v) } }
            if (BuildConfig.DEBUG) toggle("Debug: auto-accept pairing", "Accept every incoming pairing request (testing only)", s.debugAutoAcceptPairing) { v -> set { it.copy(debugAutoAcceptPairing = v) } }
        }
        SectionLabel("Permissions")
        GlassCard(Modifier.fillMaxWidth()) { PermissionList() }
        SectionLabel("About")
        GlassCard(Modifier.fillMaxWidth()) {
            SettingRow("Device ID", selfId?.chunked(4)?.joinToString(" ") ?: "—", Icons.Rounded.Fingerprint)
            SettingRow("Addresses", addrs.ifEmpty { listOf("—") }.joinToString("\n"), Icons.Rounded.Lan)
            SettingRow("Core", "orbit-core ${runCatching { orbitCoreVersion() }.getOrDefault("?")} · protocol v${runCatching { orbitProtocolVersion() }.getOrDefault(0u)}", Icons.Rounded.Info)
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

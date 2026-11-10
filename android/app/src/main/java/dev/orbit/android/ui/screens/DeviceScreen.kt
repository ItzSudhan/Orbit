package dev.orbit.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material.icons.rounded.WavingHand
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.ui.components.BatteryRing
import dev.orbit.android.ui.components.GlassButton
import dev.orbit.android.ui.components.GlassCard
import dev.orbit.android.ui.components.GradientButton
import dev.orbit.android.ui.components.OrbitScreen
import dev.orbit.android.ui.components.SectionLabel
import dev.orbit.android.ui.components.SettingRow
import dev.orbit.android.ui.components.TransportChips
import dev.orbit.android.ui.components.sharedBoundsKey
import dev.orbit.android.ui.relativeTime
import dev.orbit.android.ui.theme.OrbitColors

@Composable
fun DeviceScreen(id: String, back: () -> Unit, go: (String) -> Unit) {
    val devices by OrbitRepository.devices.collectAsStateWithLifecycle()
    val selected by OrbitRepository.selectedDeviceId.collectAsStateWithLifecycle()
    val primary by OrbitRepository.primaryDevice.collectAsStateWithLifecycle()
    val d = devices[id]
    var confirmUnpair by remember { mutableStateOf(false) }
    OrbitScreen(d?.name ?: "Device", back, subtitle = d?.let { "${it.platform.name.lowercase().replace("macos", "macOS")} · ${it.deviceType.name.lowercase()}" }) {
        if (d == null) { Text("This device is gone.", color = OrbitColors.TextLo); return@OrbitScreen }
        GlassCard(Modifier.fillMaxWidth().sharedBoundsKey("device-${d.id}")) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                BatteryRing(d.battery?.level?.toInt(), d.battery?.charging == true, size = 150.dp, stroke = 12.dp)
                Text(if (d.connected) "Connected" else "Offline", style = MaterialTheme.typography.titleMedium, color = if (d.connected) OrbitColors.Lime else OrbitColors.TextLo)
                TransportChips(d)
            }
        }
        if (d.identityMismatch) {
            GlassCard(Modifier.fillMaxWidth(), tint = OrbitColors.Red.copy(alpha = 0.15f)) {
                SettingRow("Identity mismatch", "A link presented a different key than the paired one and was closed. Unpair and pair again only if you trust this device.", Icons.Rounded.Warning)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (d.paired) {
                GradientButton("Ping", Modifier.weight(1f), Icons.Rounded.WavingHand, enabled = d.connected) {
                    if (OrbitRepository.call("Ping") { it.sendPing(d.id, "Hello from ${OrbitRepository.cfg.deviceName}") } != null) {
                        OrbitRepository.touch(d.id); OrbitRepository.emit("Pinged ${d.name}")
                    }
                }
                val isPrimary = primary?.id == d.id
                GlassButton(if (isPrimary) "Primary" else "Make primary", Modifier.weight(1f), Icons.Rounded.Star, tint = if (isPrimary) OrbitColors.Amber else OrbitColors.Ink) {
                    OrbitRepository.selectedDeviceId.value = d.id
                }
            } else {
                GradientButton("Pair", Modifier.weight(1f), Icons.Rounded.Link) { OrbitRepository.call("Pair") { it.requestPairing(d.id) } }
            }
        }
        val info by OrbitRepository.macInfo.collectAsStateWithLifecycle()
        info[d.id]?.let { si ->
            SectionLabel("System")
            GlassCard(Modifier.fillMaxWidth()) {
                Text("${si.model} · ${si.os} ${si.osVersion}", color = OrbitColors.Ink, style = MaterialTheme.typography.titleSmall)
                androidx.compose.foundation.layout.Spacer(Modifier.height(10.dp))
                SysInfoRow(si)
            }
        }
        GlassButton("All actions", Modifier.fillMaxWidth(), Icons.Rounded.Link) { go("actions") }
        SectionLabel("Details")
        GlassCard(Modifier.fillMaxWidth()) {
            SettingRow("Device ID", d.id.chunked(4).joinToString(" "), Icons.Rounded.Fingerprint)
            SettingRow("Addresses", d.addresses.ifEmpty { listOf("none known") }.joinToString("\n"), Icons.Rounded.Lan)
            SettingRow("Last seen", relativeTime(d.lastSeenMs?.toLong()) + (d.appVersion?.let { " · Orbit $it" } ?: ""), Icons.Rounded.Update)
            if (d.capabilities.isNotEmpty()) SettingRow("Capabilities", d.capabilities.joinToString(" · "), Icons.Rounded.Link)
        }
        if (d.paired) {
            Spacer(Modifier.height(4.dp))
            GlassButton("Unpair ${d.name}", Modifier.fillMaxWidth(), Icons.Rounded.LinkOff, tint = OrbitColors.Red) { confirmUnpair = true }
        }
        if (selected == null) Unit
    }
    if (confirmUnpair && d != null) {
        AlertDialog(
            onDismissRequest = { confirmUnpair = false },
            title = { Text("Unpair ${d.name}?") },
            text = { Text("Both devices forget each other's keys. You can pair again later.") },
            confirmButton = { TextButton({ confirmUnpair = false; OrbitRepository.call("Unpair") { it.unpair(d.id) }; back() }) { Text("Unpair", color = OrbitColors.Red) } },
            dismissButton = { TextButton({ confirmUnpair = false }) { Text("Cancel") } },
        )
    }
}

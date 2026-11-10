package dev.orbit.android.ui.screens

import android.content.ClipboardManager
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cable
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.ui.components.GlassButton
import dev.orbit.android.ui.components.GlassCard
import dev.orbit.android.ui.components.GradientButton
import dev.orbit.android.ui.components.OrbitScreen
import dev.orbit.android.ui.components.SectionLabel
import dev.orbit.android.ui.components.SettingRow
import dev.orbit.android.ui.components.StatusDot
import dev.orbit.android.ui.theme.OrbitColors

@Composable
fun orbitFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = OrbitColors.Accent,
    unfocusedBorderColor = OrbitColors.Faint,
    focusedContainerColor = Color(0xFFFAFBFF),
    unfocusedContainerColor = Color(0xFFF8F9FE),
    cursorColor = OrbitColors.Accent,
    focusedTextColor = OrbitColors.Ink,
    unfocusedTextColor = OrbitColors.Ink,
)

/** Starts QR pairing from a scanned or pasted `orbit://pair?d=…` URI. */
fun pairFromUri(uri: String): Boolean {
    val id = OrbitRepository.call("Pair from QR") { it.pairFromQr(uri.trim()) } ?: return false
    OrbitRepository.qrPairing.value = id
    return true
}

@Composable
fun PairScreen(back: () -> Unit, go: (String) -> Unit) {
    val devices by OrbitRepository.sortedDevices.collectAsStateWithLifecycle()
    val addrs by OrbitRepository.localAddresses.collectAsStateWithLifecycle()
    var manual by remember { mutableStateOf("") }
    var link by remember { mutableStateOf("") }
    val nearby = devices.filterNot { it.paired }
    val paired = devices.filter { it.paired }

    OrbitScreen("Discover", null, subtitle = "Scan, tap, or type an address", bottomInset = dev.orbit.android.ui.components.TopLevelInset) {
        GradientButton("Scan QR code", Modifier.fillMaxWidth(), Icons.Rounded.QrCodeScanner, height = 58.dp) { go("scan") }

        SectionLabel("Nearby")
        GlassCard(Modifier.fillMaxWidth().animateContentSize(), padding = PaddingValues(12.dp)) {
            if (nearby.isEmpty()) {
                Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(true, OrbitColors.Cyan); Spacer(Modifier.width(10.dp))
                    Text("Searching your network… make sure Orbit is open on your Mac.", color = OrbitColors.TextLo, style = MaterialTheme.typography.bodyMedium)
                }
            }
            nearby.forEach { d ->
                SettingRow(d.name, (if (d.connected) "Reachable" else "Seen") + " · " + (d.addresses.firstOrNull() ?: "discovered"), Icons.Rounded.Laptop, onClick = {
                    OrbitRepository.call("Pair") { it.requestPairing(d.id) }
                }) { Text("Pair", color = OrbitColors.Cyan, style = MaterialTheme.typography.labelLarge) }
            }
        }

        SectionLabel("Connect by address")
        GlassCard(Modifier.fillMaxWidth()) {
            Text("Type your Mac's IP and port — handy for Tailscale (100.x.y.z) or other networks.", color = OrbitColors.TextLo, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.size(10.dp))
            val connect = {
                val a = manual.trim().let { if (it.isNotEmpty() && !it.contains(':')) "$it:47820" else it }
                if (a.isNotEmpty() && OrbitRepository.call("Connect") { it.connectAddress(a) } != null) OrbitRepository.emit("Dialing $a…")
            }
            OutlinedTextField(
                manual, { manual = it }, Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("100.101.2.3:47820") }, leadingIcon = { Icon(Icons.Rounded.Cable, null) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { connect() }), colors = orbitFieldColors(),
                shape = MaterialTheme.shapes.large,
            )
            Spacer(Modifier.size(10.dp))
            GlassButton("Connect", Modifier.fillMaxWidth(), Icons.Rounded.ChevronRight) { connect() }
        }

        SectionLabel("Pairing link")
        GlassCard(Modifier.fillMaxWidth()) {
            OutlinedTextField(
                link, { link = it }, Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("orbit://pair?d=…") }, leadingIcon = { Icon(Icons.Rounded.Link, null) }, colors = orbitFieldColors(),
                shape = MaterialTheme.shapes.large,
            )
            Spacer(Modifier.size(10.dp))
            val ctx = androidx.compose.ui.platform.LocalContext.current
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassButton("Paste", Modifier.weight(1f)) {
                    ctx.getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.let { link = it }
                }
                GlassButton("Pair", Modifier.weight(1f), enabled = link.startsWith("orbit://")) { if (pairFromUri(link)) back() }
            }
        }

        SectionLabel("This phone")
        GlassCard(Modifier.fillMaxWidth()) {
            SettingRow(OrbitRepository.cfg.deviceName, addrs.ifEmpty { listOf("No network addresses") }.joinToString("\n"), Icons.Rounded.PhoneAndroid)
        }

        if (paired.isNotEmpty()) {
            SectionLabel("Paired")
            GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp)) {
                paired.forEach { d ->
                    SettingRow(d.name, if (d.connected) "Connected" else "Offline", Icons.Rounded.Radar, onClick = { go("device/${d.id}") }) {
                        Icon(Icons.Rounded.ChevronRight, null, tint = OrbitColors.TextLo)
                    }
                }
            }
        }
    }
}

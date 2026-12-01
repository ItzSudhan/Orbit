package dev.orbit.android.ui.screens

import android.content.ClipboardManager
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Cable
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.ui.components.BandPill
import dev.orbit.android.ui.components.CheckCircle
import dev.orbit.android.ui.components.HeroCard
import dev.orbit.android.ui.components.IconCircle
import dev.orbit.android.ui.components.ListContainer
import dev.orbit.android.ui.components.ListRow
import dev.orbit.android.ui.components.OrbitCard
import dev.orbit.android.ui.components.OrbitScreen
import dev.orbit.android.ui.components.OrbitTextField
import dev.orbit.android.ui.components.Pill
import dev.orbit.android.ui.components.PrimaryButton
import dev.orbit.android.ui.components.SectionHeader
import dev.orbit.android.ui.components.Tone
import dev.orbit.android.ui.components.deviceIcon
import dev.orbit.android.ui.components.deviceKindLabel
import dev.orbit.android.ui.components.platformLabel
import dev.orbit.android.ui.theme.Orbit
import dev.orbit.android.ui.theme.OrbitShapes
import dev.orbit.android.ui.theme.OrbitType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Encodes [text] as a 1-px-per-module QR bitmap (scaled up with nearest-neighbour when drawn). */
private fun qrBitmap(text: String, fg: Int, bg: Int): Bitmap? = runCatching {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M))
    val px = IntArray(m.width * m.height) { i -> if (m[i % m.width, i / m.width]) fg else bg }
    Bitmap.createBitmap(px, m.width, m.height, Bitmap.Config.ARGB_8888)
}.getOrNull()

@Composable
fun PairScreen(back: () -> Unit, go: (String) -> Unit) {
    val devices by OrbitRepository.sortedDevices.collectAsStateWithLifecycle()
    val addrs by OrbitRepository.localAddresses.collectAsStateWithLifecycle()
    var manual by remember { mutableStateOf("") }
    var link by remember { mutableStateOf("") }
    var showCode by remember { mutableStateOf(false) }
    val nearby = devices.filterNot { it.paired }
    val paired = devices.filter { it.paired }
    val c = Orbit.colors
    val ctx = LocalContext.current

    OrbitScreen("Discover", null, subtitle = "Pair a Mac or Windows PC") {
        HeroCard(
            title = "Scan your computer's code",
            chip = "Pairing", chipIcon = Icons.Outlined.QrCode2,
            eyebrow = "Open Orbit on your Mac or PC",
            stat = "Works across networks via the relay",
            glyph = Icons.Outlined.QrCodeScanner,
            onOpen = { go("scan") }, onClick = { go("scan") },
            band = {
                BandPill("Scan QR", Icons.Outlined.QrCodeScanner, { go("scan") }, Modifier.weight(1f))
                BandPill(if (showCode) "Hide my code" else "Show my code", Icons.Outlined.QrCode2, { showCode = !showCode }, Modifier.weight(1f))
            },
        )
        if (showCode) MyCodeCard()

        SectionHeader("Nearby")
        ListContainer {
            if (nearby.isEmpty()) {
                ListRow("Searching your network…", subtitle = "Make sure Orbit is open on your computer.",
                    leading = { CircularProgressIndicator(Modifier.size(26.dp), color = c.primary, trackColor = c.surfaceSunken, strokeWidth = 2.5.dp) })
            }
            nearby.forEachIndexed { i, d ->
                ListRow(
                    d.name, subtitle = "${deviceKindLabel(d)} · " + (if (d.connected) "reachable" else "seen") + " · " + (d.addresses.firstOrNull() ?: "discovered"),
                    divider = i > 0, leading = { IconCircle(deviceIcon(d)) },
                    onClick = { OrbitRepository.call("Pair") { it.requestPairing(d.id) } },
                    trailing = { Pill("Pair", tone = Tone.Primary, height = 32.dp, onClick = { OrbitRepository.call("Pair") { it.requestPairing(d.id) } }) },
                )
            }
        }

        SectionHeader("Connect by address")
        OrbitCard {
            Text("Type your computer's IP and port — handy for Tailscale (100.x.y.z) or other networks.", style = OrbitType.caption, color = c.inkMuted)
            Spacer(Modifier.height(12.dp))
            val connect = {
                val a = manual.trim().let { if (it.isNotEmpty() && !it.contains(':')) "$it:47820" else it }
                if (a.isNotEmpty() && OrbitRepository.call("Connect") { it.connectAddress(a) } != null) OrbitRepository.emit("Dialing $a…")
            }
            OrbitTextField(
                manual, { manual = it }, placeholder = "100.101.2.3:47820", leading = Icons.Outlined.Cable,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { connect() }),
            )
            Spacer(Modifier.height(12.dp))
            PrimaryButton("Connect", { connect() }, Modifier.fillMaxWidth(), Icons.AutoMirrored.Outlined.ArrowForward, enabled = manual.isNotBlank())
        }

        SectionHeader("Pairing link")
        OrbitCard {
            OrbitTextField(link, { link = it }, placeholder = "orbit://pair?d=…", leading = Icons.Outlined.Link)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton("Paste", {
                    ctx.getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.let { link = it }
                }, Modifier.weight(1f), Icons.Outlined.ContentPaste, tone = Tone.Sunken)
                PrimaryButton("Pair", { if (pairFromUri(link)) back() }, Modifier.weight(1f), enabled = link.startsWith("orbit://"))
            }
        }

        SectionHeader("This phone")
        ListContainer {
            ListRow(OrbitRepository.cfg.deviceName, subtitle = addrs.ifEmpty { listOf("No network addresses") }.joinToString("\n"), subtitleLines = 6,
                leading = { IconCircle(Icons.Rounded.PhoneAndroid, filled = true) })
        }

        if (paired.isNotEmpty()) {
            SectionHeader("Paired")
            ListContainer {
                paired.forEachIndexed { i, d ->
                    ListRow(d.name, subtitle = "${deviceKindLabel(d)} · " + if (d.connected) "connected" else "offline", divider = i > 0,
                        leading = { IconCircle(deviceIcon(d), filled = d.connected) }, onClick = { go("device/${d.id}") },
                        trailing = { CheckCircle(d.connected) })
                }
            }
        }
    }
}

/**
 * This phone's own pairing QR. The node stays in the relay pairing room only while this card is
 * visible (stopPairingQr on dispose), so it costs nothing otherwise.
 */
@Composable
private fun MyCodeCard() {
    val c = Orbit.colors
    var uri by remember { mutableStateOf<String?>(null) }
    var rotate by remember { mutableIntStateOf(0) }
    LaunchedEffect(rotate) {
        uri = withContext(Dispatchers.IO) {
            OrbitRepository.call("Pairing code") { if (rotate == 0) it.pairingQrUri() else it.rotatePairingQr() }
        }
    }
    DisposableEffect(Unit) { onDispose { OrbitRepository.call("Pairing code", quiet = true) { it.stopPairingQr() } } }
    val bmp = remember(uri) { uri?.let { qrBitmap(it, android.graphics.Color.BLACK, android.graphics.Color.WHITE) }?.asImageBitmap() }
    OrbitCard(tone = Tone.Primary, radius = OrbitShapes.xl, padding = PaddingValues(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                Text("Show this to your computer", style = OrbitType.title2)
                Text("In Orbit on your Mac or PC, choose “Scan phone”.", style = OrbitType.caption, color = c.primaryInk.copy(alpha = 0.75f))
            }
            dev.orbit.android.ui.components.CircleButton(Icons.Outlined.Refresh, "New code", { rotate++ }, size = 44.dp, container = Color.White, tint = Color(0xFF16171C))
        }
        Spacer(Modifier.height(16.dp))
        Box(
            Modifier.align(Alignment.CenterHorizontally).widthIn(max = 280.dp).fillMaxWidth().aspectRatio(1f)
                .background(Color.White, RoundedCornerShape(OrbitShapes.lg)).padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (bmp != null) Image(bmp, "Pairing QR code", Modifier.fillMaxSize(), filterQuality = FilterQuality.None)
            else CircularProgressIndicator(color = c.primary)
        }
    }
}


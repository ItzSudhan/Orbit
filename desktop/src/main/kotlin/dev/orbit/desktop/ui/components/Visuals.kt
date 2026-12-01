package dev.orbit.desktop.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import dev.orbit.desktop.ui.theme.Orbit
import uniffi.orbit_core.DeviceType

fun decodeImage(bytes: ByteArray?): ImageBitmap? =
    bytes?.let { runCatching { org.jetbrains.skia.Image.makeFromEncoded(it).toComposeImageBitmap() }.getOrNull() }

@Composable
fun rememberImage(bytes: ByteArray?): ImageBitmap? = remember(bytes) { decodeImage(bytes) }

/** The app icon (design/icon/orbit-512.png), decoded once. */
private val brandBitmap: ImageBitmap? by lazy {
    decodeImage(Thread.currentThread().contextClassLoader?.getResourceAsStream("icons/orbit.png")?.use { it.readBytes() }
        ?: ImageBitmap::class.java.getResourceAsStream("/icons/orbit.png")?.use { it.readBytes() })
}

/** The Orbit brand mark: the real app icon tile (sidebar, pairing hero, QR badge). */
@Composable
fun BrandMark(modifier: Modifier = Modifier) {
    val img = brandBitmap
    if (img != null) Image(img, contentDescription = "Orbit", modifier = modifier, contentScale = ContentScale.Fit)
    else Box(modifier.clip(RoundedCornerShape(22)).background(Orbit.colors.primary))
}

/** A stylised device drawn with soft white/periwinkle shapes (sits on the right of a HeroCard). */
@Composable
fun DeviceIllustration(type: DeviceType, modifier: Modifier = Modifier, onPrimary: Boolean = true) {
    val c = Orbit.colors
    val body = if (onPrimary) Color.White.copy(alpha = 0.95f) else c.surfaceRaised
    val screen = if (onPrimary) c.primarySoft else c.surfaceSunken
    val glow = if (onPrimary) Color.White.copy(alpha = 0.14f) else c.primary.copy(alpha = 0.08f)
    Canvas(modifier) {
        val w = size.width; val h = size.height
        drawCircle(glow, radius = minOf(w, h) * 0.48f, center = Offset(w * 0.5f, h * 0.55f))
        when (type) {
            DeviceType.LAPTOP, DeviceType.DESKTOP -> {
                val sw = w * 0.78f; val sh = sw * 0.6f
                val x = (w - sw) / 2; val y = h * 0.18f
                drawRoundRect(body, Offset(x, y), Size(sw, sh), CornerRadius(14f, 14f))
                drawRoundRect(screen, Offset(x + 8f, y + 8f), Size(sw - 16f, sh - 16f), CornerRadius(8f, 8f))
                drawRoundRect(body, Offset(x - sw * 0.08f, y + sh + 4f), Size(sw * 1.16f, 12f), CornerRadius(6f, 6f))
            }
            else -> {
                val tablet = type == DeviceType.TABLET
                val ph = h * 0.86f; val pw = ph * if (tablet) 0.74f else 0.5f
                val x = (w - pw) / 2 + w * 0.04f; val y = (h - ph) / 2 + h * 0.04f
                rotateAround(-8f, Offset(w / 2, h / 2)) {
                    drawRoundRect(body, Offset(x, y), Size(pw, ph), CornerRadius(pw * 0.17f, pw * 0.17f))
                    val inset = pw * 0.06f
                    drawRoundRect(screen, Offset(x + inset, y + inset), Size(pw - inset * 2, ph - inset * 2), CornerRadius(pw * 0.12f, pw * 0.12f))
                    // a few soft "widgets" on the screen
                    val wx = x + inset * 2.2f; val ww = pw - inset * 4.4f
                    drawRoundRect(Color.White.copy(alpha = 0.55f), Offset(wx, y + ph * 0.16f), Size(ww * 0.55f, ph * 0.05f), CornerRadius(20f, 20f))
                    drawRoundRect(Color.White.copy(alpha = 0.85f), Offset(wx, y + ph * 0.26f), Size(ww, ph * 0.18f), CornerRadius(18f, 18f))
                    for (i in 0 until 3) drawCircle(Color.White.copy(alpha = 0.7f), radius = ww * 0.11f, center = Offset(wx + ww * (0.15f + i * 0.35f), y + ph * 0.62f))
                    drawCircle(c.accent, radius = ww * 0.11f, center = Offset(wx + ww * 0.15f, y + ph * 0.78f))
                    drawCircle(Color.White.copy(alpha = 0.7f), radius = ww * 0.11f, center = Offset(wx + ww * 0.5f, y + ph * 0.78f))
                    drawCircle(Color.White.copy(alpha = 0.7f), radius = ww * 0.11f, center = Offset(wx + ww * 0.85f, y + ph * 0.78f))
                }
            }
        }
    }
}

private inline fun androidx.compose.ui.graphics.drawscope.DrawScope.rotateAround(deg: Float, pivot: Offset, block: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit) {
    drawContext.transform.rotate(deg, pivot)
    block()
    drawContext.transform.rotate(-deg, pivot)
}

/** Album art or a soft placeholder. */
@Composable
fun Artwork(bytes: ByteArray?, size: Dp, modifier: Modifier = Modifier, radius: Dp = 18.dp, onPrimary: Boolean = false) {
    val img = rememberImage(bytes)
    Box(
        modifier.size(size).clip(RoundedCornerShape(radius)).background(if (onPrimary) Color.White.copy(alpha = 0.2f) else Orbit.colors.surfaceSunken),
        contentAlignment = Alignment.Center,
    ) {
        if (img != null) Image(img, null, Modifier.size(size), contentScale = ContentScale.Crop)
        else OIcon("music", if (onPrimary) Color.White else Orbit.colors.inkMuted, size * 0.4f)
    }
}

/** Initials avatar (contacts, apps without an icon). */
@Composable
fun Avatar(name: String, size: Dp = 44.dp, image: ImageBitmap? = null, modifier: Modifier = Modifier) {
    val c = Orbit.colors
    val palette = listOf(c.primary, c.primarySoft, c.accent, c.chartGrey, c.success)
    val bg = palette[(name.hashCode() and 0x7fffffff) % palette.size]
    Box(modifier.size(size).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        if (image != null) Image(image, null, Modifier.size(size), contentScale = ContentScale.Crop)
        else {
            val initials = name.split(' ', '-').filter { it.isNotBlank() && it[0].isLetterOrDigit() }.take(2).joinToString("") { it.take(1).uppercase() }.ifEmpty { "#" }
            Label(initials, Orbit.type.label.copy(fontSize = (size.value * 0.36f).sp, fontWeight = FontWeight.SemiBold), if (bg == c.accent || bg == c.chartGrey) c.accentInk else Color.White)
        }
    }
}

/** QR code drawn with rounded modules (high error correction so a centre badge can sit on top). */
@Composable
fun QrCode(text: String, modifier: Modifier = Modifier, color: Color = Color(0xFF16171C)) {
    val matrix = remember(text) {
        runCatching {
            QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.H, EncodeHintType.MARGIN to 0))
        }.getOrNull()
    }
    Canvas(modifier) {
        val m = matrix ?: return@Canvas
        val n = m.width
        val cell = size.minDimension / n
        fun finder(x: Int, y: Int) = (x < 7 && y < 7) || (x >= n - 7 && y < 7) || (x < 7 && y >= n - 7)
        for (y in 0 until n) for (x in 0 until n) {
            if (m.get(x, y) && !finder(x, y)) {
                drawRoundRect(color, Offset(x * cell + cell * 0.08f, y * cell + cell * 0.08f), Size(cell * 0.84f, cell * 0.84f), CornerRadius(cell * 0.3f, cell * 0.3f))
            }
        }
        for ((fx, fy) in listOf(0 to 0, n - 7 to 0, 0 to n - 7)) {
            val o = Offset(fx * cell, fy * cell)
            drawRoundRect(color, o + Offset(cell * 0.5f, cell * 0.5f), Size(cell * 6f, cell * 6f), CornerRadius(cell * 2f, cell * 2f), style = Stroke(cell))
            drawRoundRect(color, o + Offset(cell * 2f, cell * 2f), Size(cell * 3f, cell * 3f), CornerRadius(cell * 1f, cell * 1f))
        }
    }
}

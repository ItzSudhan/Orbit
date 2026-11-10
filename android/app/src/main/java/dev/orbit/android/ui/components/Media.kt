package dev.orbit.android.ui.components

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.orbit.android.data.MediaState
import dev.orbit.android.ui.theme.OrbitColors

@Composable
fun rememberArtwork(b64: String?): ImageBitmap? = remember(b64) {
    b64?.let { runCatching { Base64.decode(it, Base64.DEFAULT).let { bytes -> BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() } }.getOrNull() }
}

@Composable
fun Artwork(b64: String?, size: Dp, corner: Dp = 18.dp) {
    val art = rememberArtwork(b64)
    Box(
        Modifier.size(size).clip(RoundedCornerShape(corner))
            .background(Brush.linearGradient(listOf(Color(0xFF8E7CF8), Color(0xFFF07AC0)))),
        contentAlignment = Alignment.Center,
    ) {
        if (art != null) Image(art, null, Modifier.size(size), contentScale = ContentScale.Crop)
        else Icon(Icons.Rounded.MusicNote, null, tint = Color.White, modifier = Modifier.size(size * 0.45f))
    }
}

@Composable
fun RoundControl(icon: androidx.compose.ui.graphics.vector.ImageVector, size: Dp, filled: Boolean = false, onClick: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    Box(
        Modifier.size(size).clip(CircleShape)
            .background(if (filled) OrbitColors.Ink else Color.Transparent)
            .clickable { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick() },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = if (filled) Color.White else OrbitColors.Ink, modifier = Modifier.size(size * 0.5f)) }
}

/** Compact now-playing card (reference design): gradient artwork, source, title, prev/play/next. */
@Composable
fun NowPlayingCard(state: MediaState?, modifier: Modifier = Modifier, onOpen: () -> Unit = {}, onAction: (String) -> Unit) {
    GlassCard(modifier.fillMaxWidth(), padding = PaddingValues(16.dp), onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Artwork(state?.artworkB64, 64.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text((state?.source?.ifEmpty { null } ?: "Mac").uppercase(), style = MaterialTheme.typography.labelSmall, color = OrbitColors.Sub, maxLines = 1)
                    if (state?.playing == true) { Spacer(Modifier.width(4.dp)); Icon(Icons.Rounded.GraphicEq, null, tint = OrbitColors.Green, modifier = Modifier.size(14.dp)) }
                }
                Text(state?.title?.ifEmpty { null } ?: "Nothing playing", style = MaterialTheme.typography.titleMedium, color = OrbitColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(state?.artist ?: "", style = MaterialTheme.typography.bodySmall, color = OrbitColors.Sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoundControl(Icons.Rounded.FastRewind, 34.dp) { onAction("previous") }
                    RoundControl(if (state?.playing == true) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, 38.dp, filled = true) { onAction("playpause") }
                    RoundControl(Icons.Rounded.FastForward, 34.dp) { onAction("next") }
                }
            }
        }
    }
}

package dev.orbit.android.ui.components

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.orbit.android.ui.theme.Orbit

@Composable
fun rememberArtwork(b64: String?): ImageBitmap? = remember(b64) {
    b64?.let { runCatching { Base64.decode(it, Base64.DEFAULT).let { bytes -> BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() } }.getOrNull() }
}

/** Album art in a rounded square; falls back to a soft periwinkle tile with a note. */
@Composable
fun Artwork(b64: String?, size: Dp, corner: Dp = 18.dp, modifier: Modifier = Modifier) {
    val art = rememberArtwork(b64)
    val c = Orbit.colors
    Box(modifier.size(size).clip(RoundedCornerShape(corner)).background(c.primarySoft), contentAlignment = Alignment.Center) {
        if (art != null) Image(art, null, Modifier.size(size), contentScale = ContentScale.Crop)
        else Icon(Icons.Rounded.MusicNote, null, tint = c.primaryInk, modifier = Modifier.size(size * 0.42f))
    }
}

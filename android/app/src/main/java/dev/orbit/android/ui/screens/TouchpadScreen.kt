package dev.orbit.android.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.ui.Features
import dev.orbit.android.ui.InputSender
import dev.orbit.android.ui.components.GlassCard
import dev.orbit.android.ui.components.OrbitScreen
import dev.orbit.android.ui.components.TouchpadSurface
import dev.orbit.android.ui.components.glass
import dev.orbit.android.ui.theme.OrbitColors

enum class PadMode(val label: String, val icon: ImageVector) {
    TOUCHPAD("Touchpad", Icons.Rounded.TouchApp), KEYBOARD("Keyboard", Icons.Rounded.Keyboard), SLIDES("Slides", Icons.Rounded.Slideshow)
}

@Composable
fun TouchpadScreen(back: () -> Unit, initial: PadMode = PadMode.TOUCHPAD) {
    var mode by remember { mutableStateOf(initial) }
    val primary by OrbitRepository.primaryDevice.collectAsStateWithLifecycle()
    val feature = when (initial) { PadMode.TOUCHPAD -> Features.Touchpad; PadMode.KEYBOARD -> Features.Keyboard; PadMode.SLIDES -> Features.Presentation }
    OrbitScreen(mode.label, back, feature = feature, subtitle = primary?.let { if (it.connected) "Controlling ${it.name}" else "${it.name} is offline" } ?: "No Mac paired", scroll = false) {
        ModeSwitch(mode) { mode = it }
        AnimatedContent(mode, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "padmode", modifier = Modifier.weight(1f)) { m ->
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                when (m) {
                    PadMode.TOUCHPAD -> TouchpadPane()
                    PadMode.KEYBOARD -> KeyboardPane()
                    PadMode.SLIDES -> SlidesPane()
                }
            }
        }
        Spacer(Modifier.navigationBarsPadding().height(8.dp))
    }
}

@Composable
private fun ModeSwitch(mode: PadMode, onMode: (PadMode) -> Unit) {
    Row(Modifier.fillMaxWidth().glass(CircleShape, elevation = 6.dp).padding(5.dp)) {
        PadMode.entries.forEach { m ->
            val sel = m == mode
            Row(
                Modifier.weight(1f).clip(CircleShape).background(if (sel) OrbitColors.Accent else Color.Transparent).clickable { onMode(m) }.padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(m.icon, null, tint = if (sel) Color.White else OrbitColors.Sub, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(m.label, color = if (sel) Color.White else OrbitColors.Sub, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun ColumnScope.TouchpadPane() {
    var sens by remember { mutableFloatStateOf(1f) }
    Box(Modifier.fillMaxWidth().weight(1f).glass(RoundedCornerShape(30.dp))) {
        Text(
            "Move · tap to click · two-finger tap for right click\ntwo fingers to scroll · long-press to drag",
            color = OrbitColors.Sub.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.Center).padding(24.dp),
        )
        TouchpadSurface(Modifier.fillMaxSize(), sensitivity = sens)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PadButton("Left", Modifier.weight(1f)) { InputSender.click("left") }
        PadButton("Right", Modifier.weight(1f)) { InputSender.click("right") }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Speed", color = OrbitColors.Sub, style = MaterialTheme.typography.labelMedium)
        Slider(sens, { sens = it }, valueRange = 0.4f..2.5f, modifier = Modifier.padding(start = 12.dp),
            colors = SliderDefaults.colors(thumbColor = OrbitColors.Accent, activeTrackColor = OrbitColors.Accent))
    }
}

@Composable
fun PadButton(text: String, modifier: Modifier = Modifier, height: Int = 56, filled: Boolean = false, icon: ImageVector? = null, onClick: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    Box(
        modifier.height(height.dp).glass(RoundedCornerShape(20.dp), elevation = 6.dp, tint = if (filled) OrbitColors.AccentSoft else Color.Transparent)
            .clickable { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick() },
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) Icon(icon, text, tint = OrbitColors.Ink, modifier = Modifier.size((height * 0.5f).coerceAtMost(72f).dp))
        else Text(text, color = OrbitColors.Ink, style = MaterialTheme.typography.labelLarge)
    }
}

private const val SENTINEL = "​​"

@Composable
fun ColumnScope.KeyboardPane() {
    val mods = remember { mutableStateListOf<String>() }
    var field by remember { mutableStateOf(TextFieldValue(SENTINEL, TextRange(SENTINEL.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    fun key(k: String) { InputSender.key(k, mods.toList()); if (mods.isNotEmpty()) mods.clear() }

    GlassCard(Modifier.fillMaxWidth()) {
        Text("Type here — every key goes straight to your Mac", color = OrbitColors.Sub, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(10.dp))
        BasicTextField(
            field,
            onValueChange = { v ->
                val old = field.text
                val new = v.text
                if (new.length < old.length) repeat(old.length - new.length) { key("backspace") }
                else if (new.length > old.length) {
                    val added = new.substring(old.length.coerceAtMost(new.length))
                    if (mods.isNotEmpty() && added.length == 1) key(added.lowercase())
                    else added.split('\n').forEachIndexed { i, part -> if (i > 0) key("enter"); InputSender.text(part) }
                }
                field = TextFieldValue(SENTINEL, TextRange(SENTINEL.length))
            },
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFFF6F7FD)).padding(16.dp).focusRequester(focus),
            textStyle = TextStyle(color = OrbitColors.Ink, fontSize = 18.sp),
            cursorBrush = SolidColor(OrbitColors.Accent),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Text, imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { key("enter") }),
        )
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("cmd" to "⌘ cmd", "shift" to "⇧ shift", "alt" to "⌥ opt", "ctrl" to "⌃ ctrl").forEach { (m, label) ->
            val on = m in mods
            Text(
                label, color = if (on) Color.White else OrbitColors.Ink, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.clip(CircleShape).background(if (on) OrbitColors.Accent else Color.White)
                    .border(1.dp, OrbitColors.CardBorder, CircleShape).clickable { if (on) mods.remove(m) else mods.add(m) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }
    val rows = listOf(
        listOf("esc" to "escape", "tab" to "tab", "space" to "space", "⌫" to "backspace", "⏎" to "enter"),
        listOf("home" to "home", "end" to "end", "pg↑" to "pageup", "pg↓" to "pagedown", "del" to "delete"),
        listOf("←" to "left", "↑" to "up", "↓" to "down", "→" to "right"),
        listOf("F1" to "f1", "F2" to "f2", "F3" to "f3", "F4" to "f4", "F5" to "f5", "F6" to "f6"),
        listOf("F7" to "f7", "F8" to "f8", "F9" to "f9", "F10" to "f10", "F11" to "f11", "F12" to "f12"),
    )
    rows.forEach { r ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { r.forEach { (label, k) -> PadButton(label, Modifier.weight(1f), height = 46) { key(k) } } }
    }
    Spacer(Modifier.imePadding())
}

@Composable
private fun ColumnScope.SlidesPane() {
    DisposableEffect(Unit) {
        OrbitRepository.volumeKeysForSlides.value = true
        onDispose { OrbitRepository.volumeKeysForSlides.value = false }
    }
    Text("Volume keys also flip slides while this is open.", color = OrbitColors.Sub, style = MaterialTheme.typography.bodySmall)
    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        PadButton("Previous", Modifier.weight(1f).fillMaxSize(), height = 10000, icon = Icons.AutoMirrored.Rounded.KeyboardArrowLeft) { InputSender.key("left") }
        PadButton("Next", Modifier.weight(1.4f).fillMaxSize(), height = 10000, filled = true, icon = Icons.AutoMirrored.Rounded.KeyboardArrowRight) { InputSender.key("right") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PadButton("Start ▶", Modifier.weight(1f)) { InputSender.key("enter", listOf("cmd", "alt")) }
        PadButton("Black", Modifier.weight(1f)) { InputSender.key("b") }
        PadButton("End", Modifier.weight(1f)) { InputSender.key("escape") }
    }
}

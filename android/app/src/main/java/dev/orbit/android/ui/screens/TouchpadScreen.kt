package dev.orbit.android.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Slideshow
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.ui.InputSender
import dev.orbit.android.ui.components.OrbitCard
import dev.orbit.android.ui.components.Pill
import dev.orbit.android.ui.components.SegmentPills
import dev.orbit.android.ui.components.Tone
import dev.orbit.android.ui.components.TopBar
import dev.orbit.android.ui.components.TouchpadSurface
import dev.orbit.android.ui.components.isWindows
import dev.orbit.android.ui.components.orbitSliderColors
import dev.orbit.android.ui.components.pressable
import dev.orbit.android.ui.components.toneColors
import dev.orbit.android.ui.theme.Orbit
import dev.orbit.android.ui.theme.OrbitShapes
import dev.orbit.android.ui.theme.OrbitType
import uniffi.orbit_core.DeviceInfo

enum class PadMode(val label: String, val icon: ImageVector) {
    TOUCHPAD("Touchpad", Icons.Outlined.TouchApp), KEYBOARD("Keyboard", Icons.Outlined.Keyboard), SLIDES("Slides", Icons.Outlined.Slideshow)
}

@Composable
fun TouchpadScreen(back: () -> Unit, initial: PadMode = PadMode.TOUCHPAD) {
    var mode by remember { mutableStateOf(initial) }
    val primary by OrbitRepository.primaryDevice.collectAsStateWithLifecycle()
    val d = primary
    Column(Modifier.fillMaxSize()) {
        TopBar("Remote", back, subtitle = d?.let { if (it.connected) "Controlling ${it.name}" else "${it.name} is offline" } ?: noPeer(null))
        Column(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp).align(Alignment.CenterHorizontally).widthIn(max = 720.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SegmentPills(PadMode.entries.map { null to it.label }, mode.ordinal, { mode = PadMode.entries[it] }, height = 48.dp)
            AnimatedContent(mode, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "padmode", modifier = Modifier.weight(1f)) { m ->
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (m) {
                        PadMode.TOUCHPAD -> TouchpadPane()
                        PadMode.KEYBOARD -> Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) { KeyboardPane(d) }
                        PadMode.SLIDES -> SlidesPane(d)
                    }
                }
            }
            Spacer(Modifier.navigationBarsPadding().height(8.dp))
        }
    }
}

@Composable
private fun ColumnScope.TouchpadPane() {
    var sens by remember { mutableFloatStateOf(1f) }
    val c = Orbit.colors
    Box(Modifier.fillMaxWidth().weight(1f).background(c.surface, RoundedCornerShape(OrbitShapes.xl))) {
        Text(
            "Move · tap to click · two-finger tap for right click\ntwo fingers to scroll · long-press to drag",
            color = c.inkFaint, style = OrbitType.caption, textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.Center).padding(24.dp),
        )
        TouchpadSurface(Modifier.fillMaxSize(), sensitivity = sens)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PadButton("Left", Modifier.weight(1f)) { InputSender.click("left") }
        PadButton("Right", Modifier.weight(1f)) { InputSender.click("right") }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Speed", color = c.inkMuted, style = OrbitType.label)
        Slider(sens, { sens = it }, valueRange = 0.4f..2.5f, modifier = Modifier.padding(start = 12.dp), colors = orbitSliderColors())
    }
}

@Composable
fun PadButton(text: String, modifier: Modifier = Modifier, height: Int = 56, filled: Boolean = false, icon: ImageVector? = null, onClick: () -> Unit) {
    val (bg, fg, _) = toneColors(if (filled) Tone.Primary else Tone.Raised)
    val shape = RoundedCornerShape(if (height > 100) OrbitShapes.xl else OrbitShapes.md)
    Box(
        modifier.height(height.dp).pressable(onClick, pressedScale = 0.95f, shape = shape).background(bg, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) Icon(icon, text, tint = fg, modifier = Modifier.size((height * 0.5f).coerceAtMost(72f).dp))
        else Text(text, color = fg, style = OrbitType.label)
    }
}

private const val SENTINEL = "​​"

/** Live keyboard: every key goes straight to the computer. Modifier labels follow the peer's OS. */
@Composable
fun ColumnScope.KeyboardPane(peer: DeviceInfo?, inCard: Boolean = false) {
    val c = Orbit.colors
    val mods = remember { mutableStateListOf<String>() }
    var field by remember { mutableStateOf(TextFieldValue(SENTINEL, TextRange(SENTINEL.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    fun key(k: String) { InputSender.key(k, mods.toList()); if (mods.isNotEmpty()) mods.clear() }
    val win = isWindows(peer)

    // Already inside a card (live screen viewer): no second card around the field.
    val typeBox: @Composable (@Composable ColumnScope.() -> Unit) -> Unit = { content ->
        if (inCard) Column(Modifier.fillMaxWidth(), content = content)
        else OrbitCard(Modifier.fillMaxWidth(), tone = Tone.Raised, padding = androidx.compose.foundation.layout.PaddingValues(16.dp), content = content)
    }
    typeBox {
        Text("Type here — every key goes straight to ${peer?.name ?: "your computer"}", color = c.inkMuted, style = OrbitType.caption)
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
            modifier = Modifier.fillMaxWidth().background(c.surfaceSunken, RoundedCornerShape(OrbitShapes.md)).padding(16.dp).focusRequester(focus),
            textStyle = OrbitType.body.copy(color = c.ink),
            cursorBrush = SolidColor(c.primary),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Text, imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { key("enter") }),
        )
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val labels = if (win) listOf("cmd" to "⊞ Win", "shift" to "⇧ Shift", "alt" to "Alt", "ctrl" to "Ctrl")
        else listOf("cmd" to "⌘ cmd", "shift" to "⇧ shift", "alt" to "⌥ opt", "ctrl" to "⌃ ctrl")
        labels.forEach { (m, label) ->
            Pill(label, selected = m in mods, height = 40.dp, onClick = { if (m in mods) mods.remove(m) else mods.add(m) })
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
private fun ColumnScope.SlidesPane(peer: DeviceInfo?) {
    DisposableEffect(Unit) {
        OrbitRepository.volumeKeysForSlides.value = true
        onDispose { OrbitRepository.volumeKeysForSlides.value = false }
    }
    val c = Orbit.colors
    Text("Volume keys also flip slides while this is open.", color = c.inkMuted, style = OrbitType.caption)
    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PadButton("Previous", Modifier.weight(1f).fillMaxSize(), height = 10000, icon = Icons.AutoMirrored.Rounded.KeyboardArrowLeft) { InputSender.key("left") }
        PadButton("Next", Modifier.weight(1.4f).fillMaxSize(), height = 10000, filled = true, icon = Icons.AutoMirrored.Rounded.KeyboardArrowRight) { InputSender.key("right") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        // Keynote starts with ⌘⌥⏎; PowerPoint on Windows with F5.
        PadButton("Start ▶", Modifier.weight(1f)) { if (isWindows(peer)) InputSender.key("f5") else InputSender.key("enter", listOf("cmd", "alt")) }
        PadButton("Black", Modifier.weight(1f)) { InputSender.key("b") }
        PadButton("End", Modifier.weight(1f)) { InputSender.key("escape") }
    }
}

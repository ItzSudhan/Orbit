package dev.orbit.android.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.orbit.android.BuildConfig
import dev.orbit.android.ui.components.CircleButton
import dev.orbit.android.ui.components.IconCircle
import dev.orbit.android.ui.components.ListContainer
import dev.orbit.android.ui.components.ListRow
import dev.orbit.android.ui.components.LocalMutedColor
import dev.orbit.android.ui.components.OrbitCard
import dev.orbit.android.ui.components.OrbitSwitch
import dev.orbit.android.ui.components.Pill
import dev.orbit.android.ui.components.PrimaryButton
import dev.orbit.android.ui.components.SectionHeader
import dev.orbit.android.ui.components.StatusChip
import dev.orbit.android.ui.components.Tone
import dev.orbit.android.ui.formatBytes
import dev.orbit.android.ui.relativeTime
import dev.orbit.android.ui.theme.Orbit
import dev.orbit.android.ui.theme.OrbitShapes
import dev.orbit.android.ui.theme.OrbitType
import dev.orbit.android.update.InstallState
import dev.orbit.android.update.Release
import dev.orbit.android.update.UpdateUi
import dev.orbit.android.update.Updater
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private fun releaseDate(iso: String): String = runCatching {
    DateTimeFormatter.ofPattern("MMM d, yyyy").withZone(ZoneId.systemDefault()).format(Instant.parse(iso))
}.getOrDefault("")

private fun statusLine(u: UpdateUi): String = when {
    u.checking -> "Checking for updates…"
    u.available != null -> "Orbit ${u.available!!.version} is available · checked ${relativeTime(u.lastChecked)}"
    u.lastChecked == 0L -> "Not checked yet"
    u.latest == null -> "No releases published yet · checked ${relativeTime(u.lastChecked)}"
    else -> "You're up to date · checked ${relativeTime(u.lastChecked)}"
}

// ---------------------------------------------------------------- Settings → Updates

@Composable
fun ColumnScope.UpdatesSection(auto: Boolean, onAuto: (Boolean) -> Unit) {
    val u by Updater.state.collectAsStateWithLifecycle()
    val c = Orbit.colors
    LaunchedEffect(Unit) { Updater.refreshHistoryIfStale() }
    val avail = u.available

    SectionHeader("Updates")
    ListContainer {
        ListRow(
            "Orbit ${BuildConfig.VERSION_NAME}", subtitle = statusLine(u), subtitleLines = 3,
            leading = { IconCircle(if (avail != null) Icons.Rounded.SystemUpdateAlt else Icons.Outlined.Verified, filled = avail != null) },
            trailing = {
                if (u.checking) CircularProgressIndicator(Modifier.size(22.dp), color = c.primary, strokeWidth = 2.5.dp, trackColor = c.surfaceSunken)
                else Pill("Check now", tone = Tone.Sunken, onClick = { Updater.checkNow() })
            },
        )
        if (avail != null) {
            ListRow(
                "Update to ${avail.version}", subtitle = "See what's new and install", divider = true,
                leading = { IconCircle(Icons.Outlined.NewReleases, filled = true) },
                trailing = { Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, tint = c.inkMuted, modifier = Modifier.size(18.dp)) },
                onClick = { Updater.openSheet() },
            )
        }
        ListRow(
            "Check for updates automatically", subtitle = "When you open Orbit (at most every 6 hours) and once a day", divider = true,
            leading = { IconCircle(Icons.Outlined.Autorenew, filled = auto) },
            trailing = { OrbitSwitch(auto, onAuto) }, onClick = { onAuto(!auto) },
        )
    }
    u.error?.let { CalmNote(it) }

    if (u.history.isNotEmpty()) {
        SectionHeader("What's new")
        u.history.forEachIndexed { i, r -> ReleaseCard(r, startExpanded = i == 0) }
    }
}

/** Quiet, non-alarming message (offline, rate limited…). */
@Composable
private fun CalmNote(text: String, modifier: Modifier = Modifier) {
    val c = Orbit.colors
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(OrbitShapes.md)).background(c.surfaceSunken).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Info, null, tint = c.inkMuted, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, style = OrbitType.caption.copy(fontSize = 13.sp), color = c.inkMuted)
    }
}

@Composable
private fun ReleaseCard(r: Release, startExpanded: Boolean) {
    val c = Orbit.colors
    var expanded by rememberSaveable(r.tag) { mutableStateOf(startExpanded) }
    val cmp = Updater.compareVersions(r.version, BuildConfig.VERSION_NAME)
    OrbitCard(Modifier.fillMaxWidth().animateContentSize(), padding = PaddingValues(18.dp), onClick = { expanded = !expanded }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(r.name.ifBlank { r.tag }, style = OrbitType.headline)
                Text(listOf(r.tag, releaseDate(r.publishedAt)).filter { it.isNotBlank() }.distinct().joinToString(" · "), style = OrbitType.caption, color = c.inkMuted)
            }
            when {
                cmp == 0 -> Pill("Installed", tone = Tone.Sunken, height = 28.dp)
                cmp > 0 -> StatusChip("New")
            }
            Spacer(Modifier.width(6.dp))
            Icon(if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null, tint = c.inkMuted)
        }
        if (expanded) {
            Spacer(Modifier.height(10.dp))
            MarkdownText(r.body.ifBlank { "_No release notes._" })
        }
    }
}

// ---------------------------------------------------------------- Home card

/** True when Home should show the "Orbit X is available" card. */
@Composable
fun rememberShowUpdateCard(): Boolean {
    val u by Updater.state.collectAsStateWithLifecycle()
    val a = u.available
    return a != null && u.dismissed != a.version
}

@Composable
fun UpdateHomeCard() {
    val u by Updater.state.collectAsStateWithLifecycle()
    val r = u.available ?: return
    val c = Orbit.colors
    OrbitCard(Modifier.fillMaxWidth(), tone = Tone.Accent, padding = PaddingValues(start = 16.dp, top = 14.dp, end = 12.dp, bottom = 14.dp), onClick = { Updater.openSheet() }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).background(Color.White.copy(alpha = 0.7f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.SystemUpdateAlt, null, tint = c.accentInk, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text("Orbit ${r.version} is available", style = OrbitType.headline)
                Text("See what's new and update", style = OrbitType.caption, color = LocalMutedColor.current)
            }
            CircleButton(Icons.Rounded.Close, "Dismiss", { Updater.dismiss(r.version) }, size = 36.dp, container = Color.White.copy(alpha = 0.55f), tint = c.accentInk)
        }
    }
}

// ---------------------------------------------------------------- update sheet

@Composable
fun UpdateSheetHost() {
    val u by Updater.state.collectAsStateWithLifecycle()
    if (!u.sheet) return
    val r = u.available ?: u.latest
    val ctx = LocalContext.current
    val uri = LocalUriHandler.current
    val c = Orbit.colors
    ModalBottomSheet(
        onDismissRequest = { Updater.closeSheet() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surface,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 20.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp).background(c.primary, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.SystemUpdateAlt, null, tint = c.primaryInk, modifier = Modifier.size(26.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (r != null) "Orbit ${r.version}" else "Orbit", style = OrbitType.title2, color = c.ink)
                    val meta = buildList {
                        add("You have ${BuildConfig.VERSION_NAME}")
                        r?.apk?.let { add(formatBytes(it.size)) }
                        r?.publishedAt?.let { releaseDate(it) }?.takeIf { it.isNotBlank() }?.let { add(it) }
                    }.joinToString(" · ")
                    Text(meta, style = OrbitType.caption, color = c.inkMuted)
                }
            }
            if (r == null) {
                CalmNote("No releases are published yet.")
                PrimaryButton("Close", { Updater.closeSheet() }, Modifier.fillMaxWidth(), tone = Tone.Sunken)
                return@Column
            }
            Column(
                // Notes sit straight on the sheet: their code blocks are the only boxes (no box in a box in a sheet).
                Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 4.dp),
            ) {
                Text("What's new", style = OrbitType.label, color = c.inkMuted)
                Spacer(Modifier.height(8.dp))
                MarkdownText(r.body.ifBlank { "_No release notes._" })
            }
            if (u.available == null) {
                CalmNote("You're on the latest version.")
                PrimaryButton("Close", { Updater.closeSheet() }, Modifier.fillMaxWidth(), tone = Tone.Sunken)
                return@Column
            }
            u.installNote?.let { CalmNote(it) }
            when (val st = u.install) {
                InstallState.Idle -> {
                    if (r.apk == null) {
                        CalmNote("This release doesn't include an Android download yet.")
                        PrimaryButton("View on GitHub", { runCatching { uri.openUri(r.htmlUrl) } }, Modifier.fillMaxWidth(), Icons.AutoMirrored.Rounded.OpenInNew, tone = Tone.Sunken)
                    } else {
                        PrimaryButton("Update now", { Updater.startUpdate(ctx) }, Modifier.fillMaxWidth(), Icons.Rounded.Download)
                        PrimaryButton("Later", { Updater.closeSheet() }, Modifier.fillMaxWidth(), tone = Tone.Sunken)
                    }
                }
                InstallState.NeedsPermission -> {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(OrbitShapes.md)).background(c.surfaceSunken).padding(16.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(Icons.Outlined.Shield, null, tint = c.primary, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("Allow Orbit to install updates", style = OrbitType.headline, color = c.ink)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Android asks before an app installs updates itself. On the next screen, turn on " +
                                    "\"Allow from this source\" for Orbit, then come back. The update continues on its own.",
                                style = OrbitType.caption.copy(fontSize = 13.sp, lineHeight = 18.sp), color = c.inkMuted,
                            )
                        }
                    }
                    PrimaryButton("Open settings", { runCatching { ctx.startActivity(Updater.unknownSourcesIntent(ctx)) } }, Modifier.fillMaxWidth())
                    PrimaryButton("Later", { Updater.closeSheet() }, Modifier.fillMaxWidth(), tone = Tone.Sunken)
                }
                is InstallState.Downloading -> {
                    val frac = if (st.total > 0) st.read.toFloat() / st.total else 0f
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row {
                            Text("Downloading…", style = OrbitType.label, color = c.ink, modifier = Modifier.weight(1f))
                            Text("${formatBytes(st.read)} of ${formatBytes(st.total)}", style = OrbitType.label, color = c.inkMuted)
                        }
                        ProgressBar(frac)
                    }
                    PrimaryButton("Cancel", { Updater.cancelDownload() }, Modifier.fillMaxWidth(), tone = Tone.Sunken)
                }
                InstallState.Installing -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), color = c.primary, strokeWidth = 2.5.dp, trackColor = c.surfaceSunken)
                        Spacer(Modifier.width(12.dp))
                        Text("Confirm the update in Android's installer. Orbit closes briefly while it updates.", style = OrbitType.caption.copy(fontSize = 13.sp), color = c.inkMuted)
                    }
                    if (Updater.confirmIntent != null) {
                        PrimaryButton("Open installer", { Updater.openInstaller(ctx) }, Modifier.fillMaxWidth())
                    }
                }
                is InstallState.Failed -> {
                    CalmNote(st.message)
                    PrimaryButton("Try again", { Updater.startUpdate(ctx) }, Modifier.fillMaxWidth(), Icons.Rounded.Download)
                    PrimaryButton("Later", { Updater.closeSheet() }, Modifier.fillMaxWidth(), tone = Tone.Sunken)
                }
            }
        }
    }
}

@Composable
private fun ProgressBar(fraction: Float) {
    val c = Orbit.colors
    val p by animateFloatAsState(fraction.coerceIn(0f, 1f), label = "dl")
    Box(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape).background(c.surfaceSunken)) {
        Box(Modifier.fillMaxWidth(p).fillMaxHeight().clip(CircleShape).background(c.primary))
    }
}

// ---------------------------------------------------------------- tiny markdown renderer

private sealed interface MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Bullet(val marker: String, val indent: Int, val text: String) : MdBlock
    data class Para(val text: String) : MdBlock
    data class Code(val text: String) : MdBlock
    data object Rule : MdBlock
}

private fun parseMarkdown(md: String): List<MdBlock> {
    val out = mutableListOf<MdBlock>()
    val para = StringBuilder()
    fun flush() { if (para.isNotBlank()) out += MdBlock.Para(para.toString().trim()); para.clear() }
    val lines = md.replace("\r\n", "\n").replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "").lines()
    var i = 0
    while (i < lines.size) {
        val raw = lines[i]
        val line = raw.trimEnd()
        val t = line.trimStart()
        val indent = (line.length - t.length) / 2
        when {
            t.startsWith("```") -> {
                flush()
                val code = StringBuilder()
                i++
                while (i < lines.size && !lines[i].trimStart().startsWith("```")) { code.appendLine(lines[i]); i++ }
                out += MdBlock.Code(code.toString().trimEnd())
            }
            t.isEmpty() -> flush()
            Regex("^#{1,6}\\s").containsMatchIn(t) -> { flush(); out += MdBlock.Heading(t.takeWhile { it == '#' }.length, t.trimStart('#').trim().trimEnd('#').trim()) }
            Regex("^([-*_])(\\s*\\1){2,}\\s*$").matches(t) -> { flush(); out += MdBlock.Rule }
            Regex("^[-*+]\\s+").containsMatchIn(t) -> { flush(); out += MdBlock.Bullet("•", indent, t.replaceFirst(Regex("^[-*+]\\s+"), "").replaceFirst(Regex("^\\[[ xX]]\\s+"), "")) }
            Regex("^\\d+[.)]\\s+").containsMatchIn(t) -> { flush(); out += MdBlock.Bullet(t.substringBefore(' ').trimEnd(')').let { if (it.endsWith('.')) it else "$it." }, indent, t.substringAfter(' ').trim()) }
            t.startsWith(">") -> { para.append(t.trimStart('>').trim()).append(' ') }
            else -> para.append(t).append(' ')
        }
        i++
    }
    flush()
    return out
}

/** Inline markdown: **bold**, *italic*, `code`, [links](url), bare URLs. */
private fun inlineMarkdown(s: String, link: TextLinkStyles, code: SpanStyle): AnnotatedString = buildAnnotatedString {
    var i = 0
    fun urlEnd(from: Int): Int {
        var e = from
        while (e < s.length && !s[e].isWhitespace() && s[e] != '<' && s[e] != '>') e++
        while (e > from && s[e - 1] in ".,;:!?)\"'") e--
        return e
    }
    while (i < s.length) {
        val ch = s[i]
        if ((s.startsWith("**", i) || s.startsWith("__", i))) {
            val d = s.substring(i, i + 2)
            val end = s.indexOf(d, i + 2)
            if (end > i + 2) { withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(inlineMarkdown(s.substring(i + 2, end), link, code)) }; i = end + 2; continue }
        }
        if (ch == '`') {
            val end = s.indexOf('`', i + 1)
            if (end > i) { withStyle(code) { append(s.substring(i + 1, end)) }; i = end + 1; continue }
        }
        if (ch == '[' || (ch == '!' && s.startsWith("![", i))) {
            val start = if (ch == '!') i + 1 else i
            val close = s.indexOf("](", start)
            val endP = if (close > 0) s.indexOf(')', close) else -1
            if (close > start && endP > close) {
                val label = s.substring(start + 1, close)
                val url = s.substring(close + 2, endP).trim().substringBefore(' ')
                withLink(LinkAnnotation.Url(url, link)) { append(inlineMarkdown(label.ifBlank { url }, link, code)) }
                i = endP + 1; continue
            }
        }
        if (ch == '*' && i + 1 < s.length && !s[i + 1].isWhitespace()) {
            val end = s.indexOf('*', i + 1)
            if (end > i + 1) { withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(inlineMarkdown(s.substring(i + 1, end), link, code)) }; i = end + 1; continue }
        }
        if (ch == '_' && (i == 0 || !s[i - 1].isLetterOrDigit()) && i + 1 < s.length && !s[i + 1].isWhitespace()) {
            val end = s.indexOf('_', i + 1)
            if (end > i + 1 && (end + 1 >= s.length || !s[end + 1].isLetterOrDigit())) {
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(inlineMarkdown(s.substring(i + 1, end), link, code)) }; i = end + 1; continue
            }
        }
        if (s.startsWith("https://", i) || s.startsWith("http://", i)) {
            val end = urlEnd(i)
            val url = s.substring(i, end)
            withLink(LinkAnnotation.Url(url, link)) { append(url.removePrefix("https://").removePrefix("http://")) }
            i = end; continue
        }
        append(ch); i++
    }
}

@Composable
fun MarkdownText(md: String, modifier: Modifier = Modifier) {
    val c = Orbit.colors
    val blocks = remember(md) { parseMarkdown(md) }
    val link = TextLinkStyles(SpanStyle(color = c.primary, fontWeight = FontWeight.Medium, textDecoration = TextDecoration.Underline))
    val code = SpanStyle(fontFamily = FontFamily.Monospace, background = c.surfaceSunken, fontSize = 13.sp)
    val body = OrbitType.body.copy(fontSize = 14.sp, lineHeight = 20.sp, color = c.ink)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        blocks.forEachIndexed { idx, b ->
            when (b) {
                is MdBlock.Heading -> Text(
                    inlineMarkdown(b.text, link, code),
                    style = if (b.level <= 2) OrbitType.headline else OrbitType.label.copy(fontWeight = FontWeight.SemiBold),
                    color = c.ink, modifier = Modifier.padding(top = if (idx == 0) 0.dp else 6.dp),
                )
                is MdBlock.Bullet -> Row(Modifier.padding(start = (b.indent * 14).dp)) {
                    Text(b.marker, style = body, color = c.primary, modifier = Modifier.width(if (b.marker == "•") 14.dp else 22.dp))
                    Text(inlineMarkdown(b.text, link, code), style = body, modifier = Modifier.weight(1f))
                }
                is MdBlock.Para -> Text(inlineMarkdown(b.text, link, code), style = body)
                is MdBlock.Code -> Text(
                    b.text, style = body.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(c.surfaceSunken).padding(10.dp),
                )
                MdBlock.Rule -> Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(c.inkFaint.copy(alpha = 0.5f)))
            }
        }
    }
}

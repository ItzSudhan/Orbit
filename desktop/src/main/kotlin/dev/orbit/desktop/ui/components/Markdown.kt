package dev.orbit.desktop.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.orbit.desktop.ui.theme.Orbit

/**
 * Release notes as simple markdown: `#`/`##`/`###` headings, `-`/`*`/`1.` bullets, **bold**,
 * `code` and [links](url). Anything else renders as plain text.
 */
@Composable
fun Markdown(text: String, modifier: Modifier = Modifier, color: Color = Orbit.colors.ink) {
    val c = Orbit.colors
    val link = TextLinkStyles(SpanStyle(color = c.primary, textDecoration = TextDecoration.Underline))
    val blocks = remember(text) { text.replace("\r\n", "\n").lines() }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (raw in blocks) {
            val line = raw.trimEnd()
            val t = line.trimStart()
            when {
                t.isEmpty() -> Spacer(Modifier.width(1.dp).padding(top = 2.dp))
                t.startsWith("#") -> {
                    val level = t.takeWhile { it == '#' }.length
                    val style = when (level) { 1 -> Orbit.type.title2; 2 -> Orbit.type.headline.copy(fontSize = Orbit.type.headline.fontSize * 1.05f); else -> Orbit.type.headline }
                    Text(inline(t.drop(level).trim(), link), style = style, color = color, modifier = Modifier.padding(top = if (level <= 2) 6.dp else 4.dp))
                }
                t.startsWith("- ") || t.startsWith("* ") || t.startsWith("+ ") || Regex("^\\d+[.)] ").containsMatchIn(t) -> {
                    val numbered = t.first().isDigit()
                    val marker = if (numbered) t.substringBefore(' ') else "•"
                    val indent = (line.length - t.length).coerceAtMost(8) * 4
                    Row(Modifier.padding(start = indent.dp)) {
                        Text(marker, style = Orbit.type.body, color = c.inkMuted, modifier = Modifier.width(if (numbered) 22.dp else 16.dp))
                        Text(inline(t.substringAfter(' ').trim(), link), style = Orbit.type.body, color = color)
                    }
                }
                else -> Text(inline(t, link), style = Orbit.type.body, color = color)
            }
        }
    }
}

private val inlineRe = Regex("""\*\*(.+?)\*\*|__(.+?)__|`([^`]+)`|\[([^\]]+)]\(([^)\s]+)\)""")

private fun inline(s: String, link: TextLinkStyles): AnnotatedString = buildAnnotatedString {
    var i = 0
    for (m in inlineRe.findAll(s)) {
        append(s.substring(i, m.range.first))
        val g = m.groupValues
        when {
            g[1].isNotEmpty() || g[2].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(g[1].ifEmpty { g[2] }) }
            g[3].isNotEmpty() -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(g[3]) }
            else -> withLink(LinkAnnotation.Url(g[5], link)) { append(g[4]) }
        }
        i = m.range.last + 1
    }
    append(s.substring(i))
}

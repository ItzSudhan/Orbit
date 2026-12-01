package dev.orbit.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.orbit.desktop.features.Release
import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.model.Fmt
import dev.orbit.desktop.platform.Os
import dev.orbit.desktop.ui.components.BrandMark
import dev.orbit.desktop.ui.components.CircleButton
import dev.orbit.desktop.ui.components.Divider
import dev.orbit.desktop.ui.components.Label
import dev.orbit.desktop.ui.components.Markdown
import dev.orbit.desktop.ui.components.OrbitCard
import dev.orbit.desktop.ui.components.Pill
import dev.orbit.desktop.ui.components.PillButton
import dev.orbit.desktop.ui.components.SectionTitle
import dev.orbit.desktop.ui.components.SettingRow
import dev.orbit.desktop.ui.components.Toggle
import dev.orbit.desktop.ui.components.Tone
import dev.orbit.desktop.ui.theme.Orbit
import dev.orbit.desktop.ui.theme.Radii
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val dateFmt = DateTimeFormatter.ofPattern("d MMM yyyy")
fun releaseDate(ms: Long?): String = ms?.let { dateFmt.format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())) } ?: ""

/** Dismissible "Orbit X is available" card on Home. */
@Composable
fun UpdateBanner(model: AppModel) {
    val u = model.updater
    val r = u.available ?: return
    if (u.bannerDismissedFor == r.version) return
    OrbitCard(Modifier.fillMaxWidth(), tone = Tone.Accent, padding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 12.dp), onClick = { u.showSheet = true }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BrandMark(Modifier.size(48.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Label("Orbit ${r.version} is available", Orbit.type.headline, Orbit.colors.accentInk)
                Label("You have ${u.current}. See what's new and update in one click.", Orbit.type.caption, Orbit.colors.accentInk.copy(alpha = 0.7f))
            }
            PillButton("What's new", { u.showSheet = true }, icon = "sparkles", height = 42.dp)
            Spacer(Modifier.width(8.dp))
            CircleButton("close", { u.bannerDismissedFor = r.version }, size = 42.dp, fill = Color.White, tint = Color(0xFF16171C))
        }
    }
}

/** The update sheet: release notes + "Update now" with a download progress bar. */
@Composable
fun UpdateSheet(model: AppModel) {
    val u = model.updater
    val r = u.available ?: u.latest ?: return
    val c = Orbit.colors
    OrbitCard(Modifier.width(620.dp), radius = Radii.xl, padding = PaddingValues(26.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BrandMark(Modifier.size(64.dp))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Pill("Update", tone = Tone.Accent, icon = "sparkles", height = 28.dp)
                Spacer(Modifier.height(6.dp))
                Label("Orbit ${r.version}", Orbit.type.title1)
                Label(listOf(releaseDate(r.publishedAt), "You have ${u.current}").filter { it.isNotBlank() }.joinToString(" · "), Orbit.type.caption, c.inkMuted)
            }
            CircleButton("close", { u.showSheet = false }, size = 42.dp, tone = Tone.Sunken)
        }
        Spacer(Modifier.height(16.dp))
        Box(Modifier.fillMaxWidth().heightIn(max = 340.dp).clip(RoundedCornerShape(Radii.md)).background(c.surfaceSunken).padding(18.dp)) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (r.body.isBlank()) Label("No release notes.", Orbit.type.body, c.inkMuted) else Markdown(r.body)
            }
        }
        Spacer(Modifier.height(16.dp))
        if (u.downloading) {
            Label("Downloading ${r.msiName ?: "installer"}… ${(u.progress * 100).toInt()}%", Orbit.type.label, c.inkMuted)
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(c.surfaceSunken)) {
                Box(Modifier.fillMaxWidth(u.progress).height(8.dp).clip(RoundedCornerShape(50)).background(c.primary))
            }
            Spacer(Modifier.height(14.dp))
        }
        u.installError?.let {
            Label(it, Orbit.type.label, c.danger)
            Spacer(Modifier.height(10.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            val isNewer = u.available != null
            PillButton(
                when { !isNewer -> "Up to date"; !Os.isWindows -> "Open release page"; u.downloading -> "Downloading…"; else -> "Update now" },
                { u.install(r) }, Modifier.weight(1f), icon = if (Os.isWindows) "download" else "open", height = 50.dp,
                enabled = isNewer && !u.downloading,
            )
            PillButton("Later", { u.showSheet = false }, tone = Tone.Sunken, height = 50.dp)
        }
        if (Os.isWindows && r.msiSize != null) {
            Spacer(Modifier.height(8.dp))
            Label("${Fmt.bytes(r.msiSize)} installer. Orbit restarts when it's done.", Orbit.type.caption, c.inkMuted)
        }
    }
}

/** Settings › Updates: version, last checked, auto toggle, check now, recent releases. */
@Composable
fun UpdatesSection(model: AppModel) {
    val u = model.updater
    val c = Orbit.colors
    LaunchedEffect(Unit) { u.loadHistory() }
    OrbitCard(Modifier.fillMaxWidth(), radius = Radii.xl) {
        SectionTitle("Updates") {
            val a = u.available
            if (a != null) Pill("${a.version} available", tone = Tone.Accent, icon = "sparkles", height = 30.dp, onClick = { u.showSheet = true })
            else Pill("Up to date", tone = Tone.Sunken, height = 30.dp)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            BrandMark(Modifier.size(56.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Label("Orbit ${u.current}", Orbit.type.title2)
                Label(
                    when {
                        u.checking -> "Checking…"
                        u.error != null -> u.error!!
                        else -> "Last checked ${Fmt.ago(u.lastChecked)}"
                    },
                    Orbit.type.caption, if (u.error != null && !u.checking) c.danger else c.inkMuted,
                )
            }
            PillButton(if (u.checking) "Checking…" else "Check now", { u.checkNow() }, icon = "refresh", tone = Tone.Sunken, enabled = !u.checking, height = 42.dp)
        }
        Spacer(Modifier.height(6.dp))
        SettingRow("refresh", "Check for updates automatically", "On launch and every 12 hours") {
            Toggle(model.settings.data.autoUpdateCheck, { v -> model.settings.update { it.copy(autoUpdateCheck = v) } })
        }
        Spacer(Modifier.height(10.dp))
        Label("What's new", Orbit.type.headline)
        Spacer(Modifier.height(6.dp))
        if (u.history.isEmpty()) {
            Label(if (u.historyLoading) "Loading releases…" else "No releases to show yet.", Orbit.type.body, c.inkMuted)
        }
        u.history.take(5).forEachIndexed { i, r -> if (i > 0) Divider(0.dp); ReleaseEntry(r, current = r.version == u.current) }
    }
}

@Composable
private fun ReleaseEntry(r: Release, current: Boolean) {
    val c = Orbit.colors
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label(r.tag, Orbit.type.headline)
            Spacer(Modifier.width(10.dp))
            Label(releaseDate(r.publishedAt), Orbit.type.caption, c.inkMuted, modifier = Modifier.weight(1f))
            if (current) Pill("Installed", tone = Tone.Sunken, height = 26.dp)
        }
        if (r.body.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Markdown(r.body)
        }
    }
}

package dev.orbit.android.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DesktopMac
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LaptopMac
import androidx.compose.material.icons.rounded.LaptopWindows
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.TabletAndroid
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.orbit.android.ui.theme.Orbit
import uniffi.orbit_core.DeviceInfo
import uniffi.orbit_core.DeviceType
import uniffi.orbit_core.Platform

// ---------------------------------------------------------------- peers

/** Short noun for a peer: "Mac", "PC" or "computer". */
fun peerNoun(d: DeviceInfo?): String = when (d?.platform) {
    Platform.MACOS -> "Mac"
    Platform.WINDOWS -> "PC"
    else -> "computer"
}

fun platformLabel(p: Platform): String = when (p) {
    Platform.MACOS -> "macOS"
    Platform.WINDOWS -> "Windows"
    Platform.ANDROID -> "Android"
    Platform.OTHER -> "Other"
}

fun isWindows(d: DeviceInfo?) = d?.platform == Platform.WINDOWS

/** Platform label that falls back to the device kind when the platform isn't known yet. */
fun deviceKindLabel(d: DeviceInfo): String = if (d.platform != Platform.OTHER) platformLabel(d.platform) else when (d.deviceType) {
    DeviceType.PHONE -> "Phone"
    DeviceType.TABLET -> "Tablet"
    else -> "Computer"
}

/** Glyph for a device: Mac / Windows laptop or desktop, phone, tablet. */
fun deviceIcon(d: DeviceInfo?): ImageVector {
    if (d == null) return Icons.Rounded.Computer
    return when (d.deviceType) {
        DeviceType.PHONE -> Icons.Rounded.PhoneAndroid
        DeviceType.TABLET -> Icons.Rounded.TabletAndroid
        DeviceType.DESKTOP -> if (d.platform == Platform.WINDOWS) Icons.Rounded.DesktopWindows else if (d.platform == Platform.MACOS) Icons.Rounded.DesktopMac else Icons.Rounded.Computer
        else -> if (d.platform == Platform.WINDOWS) Icons.Rounded.LaptopWindows else if (d.platform == Platform.MACOS) Icons.Rounded.LaptopMac else Icons.Rounded.Computer
    }
}

// ---------------------------------------------------------------- scaffolds

val BottomNavHeight = 66.dp
/** Bottom space reserved on top-level screens so content scrolls clear of the floating nav. */
val TopLevelInset = BottomNavHeight + 28.dp

@Composable
fun BottomSpacer(topLevel: Boolean) {
    Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
    Spacer(Modifier.height(if (topLevel) TopLevelInset else 20.dp))
}

/** Screen with a [TopBar] and a scrolling column body (20 dp gutters, 12 dp gaps). */
@Composable
fun OrbitScreen(
    title: String,
    onBack: (() -> Unit)?,
    subtitle: String? = null,
    action: (@Composable () -> Unit)? = null,
    scroll: Boolean = true,
    topLevel: Boolean = onBack == null,
    gap: Dp = 12.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        TopBar(title, onBack, subtitle = subtitle, action = action)
        val body = Modifier.fillMaxWidth().weight(1f).let { if (scroll) it.verticalScroll(rememberScrollState()) else it }
        Box(body, contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 20.dp).padding(top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                content()
                if (scroll) BottomSpacer(topLevel)
            }
        }
    }
}

/** Same chrome as [OrbitScreen] but with a lazy body for long lists. */
@Composable
fun OrbitLazyScreen(
    title: String,
    onBack: (() -> Unit)?,
    subtitle: String? = null,
    action: (@Composable () -> Unit)? = null,
    topLevel: Boolean = onBack == null,
    gap: Dp = 12.dp,
    content: LazyListScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        TopBar(title, onBack, subtitle = subtitle, action = action)
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp),
            verticalArrangement = Arrangement.spacedBy(gap),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            content()
            item(key = "bottom-spacer") { Column { BottomSpacer(topLevel) } }
        }
    }
}

// ---------------------------------------------------------------- bottom nav

data class NavItem(val route: String, val icon: ImageVector, val selectedIcon: ImageVector, val label: String)

val bottomItems = listOf(
    NavItem("home", Icons.Outlined.Home, Icons.Rounded.Home, "Home"),
    NavItem("pair", Icons.Outlined.Explore, Icons.Rounded.Explore, "Discover"),
    NavItem("notifications", Icons.Outlined.NotificationsNone, Icons.Rounded.Notifications, "Notifications"),
    NavItem("media", Icons.Outlined.PlayCircle, Icons.Rounded.PlayCircle, "Media"),
    NavItem("files", Icons.Outlined.SwapVert, Icons.Rounded.SwapVert, "Transfers"),
    NavItem("settings", Icons.Outlined.Settings, Icons.Rounded.Settings, "Settings"),
)

/** Floating pill of circles; the selected item is a filled primary circle. */
@Composable
fun BottomNav(current: String?, badges: Map<String, Int>, modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
    val c = Orbit.colors
    Row(
        modifier.navigationBarsPadding().padding(bottom = 12.dp)
            .cardShadow(c, CircleShape, 18.dp)
            .background(c.surfaceRaised, CircleShape)
            .padding(7.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        bottomItems.forEach { item ->
            val selected = current == item.route
            val bg by animateColorAsState(if (selected) c.primary else Color.Transparent, orbitSpring(), label = "navbg")
            val tint by animateColorAsState(if (selected) c.primaryInk else c.ink, orbitSpring(), label = "navfg")
            Box(Modifier.size(52.dp)) {
                Box(
                    Modifier.fillMaxSize().pressable({ if (!selected) onSelect(item.route) }, pressedScale = 0.9f, shape = CircleShape).background(bg, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(if (selected) item.selectedIcon else item.icon, item.label, tint = tint, modifier = Modifier.size(23.dp)) }
                val n = badges[item.route] ?: 0
                if (n > 0) CountBadge(n, Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp).size(20.dp))
            }
        }
    }
}

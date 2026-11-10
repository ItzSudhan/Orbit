package dev.orbit.android.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.TripOrigin
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.orbit.android.ui.theme.OrbitColors

data class NavItem(val route: String, val icon: ImageVector, val label: String)

val bottomItems = listOf(
    NavItem("home", Icons.Rounded.TripOrigin, "Orbit"),
    NavItem("pair", Icons.Rounded.Explore, "Discover"),
    NavItem("notifications", Icons.Rounded.Notifications, "Notifications"),
    NavItem("media", Icons.Rounded.PlayCircleOutline, "Media"),
    NavItem("files", Icons.Rounded.SwapVert, "Transfers"),
    NavItem("settings", Icons.Rounded.Settings, "Settings"),
)

val BottomBarHeight = 68.dp

/** Floating rounded icon-only navigation bar. */
@Composable
fun FloatingBottomBar(current: String?, badges: Map<String, Int>, modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
    val haptic = LocalHapticFeedback.current
    Row(
        modifier
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .fillMaxWidth()
            .height(BottomBarHeight)
            .frosted(RoundedCornerShape(30.dp))
            .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        bottomItems.forEach { item ->
            val selected = current == item.route
            val bg by animateColorAsState(if (selected) OrbitColors.Accent else Color.Transparent, label = "navbg")
            val tint by animateColorAsState(if (selected) Color.White else OrbitColors.Sub, label = "navtint")
            val scale by animateFloatAsState(if (selected) 1f else 0.92f, spring(dampingRatio = 0.5f, stiffness = 400f), label = "navscale")
            Box(
                Modifier
                    .size(48.dp)
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .then(if (selected) Modifier.shadow(10.dp, RoundedCornerShape(16.dp), ambientColor = OrbitColors.Accent, spotColor = OrbitColors.Accent) else Modifier)
                    .clip(RoundedCornerShape(16.dp))
                    .background(bg)
                    .clickable(remember { MutableInteractionSource() }, null) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onSelect(item.route)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(item.icon, item.label, tint = tint, modifier = Modifier.size(24.dp))
                val n = badges[item.route] ?: 0
                if (n > 0) {
                    Box(
                        Modifier.align(Alignment.TopEnd).offset(x = (-4).dp, y = 4.dp).size(17.dp).clip(CircleShape).background(OrbitColors.Pink),
                        contentAlignment = Alignment.Center,
                    ) { Text(if (n > 9) "9+" else "$n", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}
val TopLevelInset = BottomBarHeight + 24.dp

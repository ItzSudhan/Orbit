package dev.orbit.android.ui

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.feature.ClipboardBridge
import dev.orbit.android.feature.NotificationMirrorService
import dev.orbit.android.service.OrbitService
import dev.orbit.android.ui.components.BottomNav
import dev.orbit.android.ui.components.LocalAnimationsEnabled
import dev.orbit.android.ui.components.LocalMutedColor
import dev.orbit.android.ui.components.OrbitSnackbar
import dev.orbit.android.ui.components.PairingOverlay
import dev.orbit.android.ui.components.bottomItems
import dev.orbit.android.ui.components.rememberResumed
import dev.orbit.android.ui.screens.ActionsScreen
import dev.orbit.android.ui.screens.ClipboardScreen
import dev.orbit.android.ui.screens.CommandsScreen
import dev.orbit.android.ui.screens.DeviceScreen
import dev.orbit.android.ui.screens.FilesScreen
import dev.orbit.android.ui.screens.FindScreen
import dev.orbit.android.ui.screens.HomeScreen
import dev.orbit.android.ui.screens.MediaScreen
import dev.orbit.android.ui.screens.NotificationsScreen
import dev.orbit.android.ui.screens.OnboardingScreen
import dev.orbit.android.ui.screens.PadMode
import dev.orbit.android.ui.screens.PairScreen
import dev.orbit.android.ui.screens.PowerScreen
import dev.orbit.android.ui.screens.QrScanScreen
import dev.orbit.android.ui.screens.RemoteFilesScreen
import dev.orbit.android.ui.screens.RemoteScreenScreen
import dev.orbit.android.ui.screens.SettingsScreen
import dev.orbit.android.ui.screens.TouchpadScreen
import dev.orbit.android.ui.theme.Orbit
import dev.orbit.android.ui.theme.OrbitTheme
import dev.orbit.android.ui.screens.UpdateSheetHost
import dev.orbit.android.update.Updater

class MainActivity : ComponentActivity() {
    private val pendingRoute = mutableStateOf<String?>(null)
    /** Bumped on window focus so screens can re-read the clipboard (Android 10+ focus rule). */
    val focusTick = mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        OrbitRepository.init(this)
        if (OrbitRepository.cfg.onboardingDone) OrbitService.start(this)
        pendingRoute.value = routeFrom(intent)
        setContent {
            val settings by OrbitRepository.settingsState.collectAsStateWithLifecycle()
            OrbitTheme(dynamic = settings.dynamicColor) {
                OrbitRoot(if (settings.onboardingDone) "home" else "onboarding", pendingRoute.value) { pendingRoute.value = null }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        pendingRoute.value = routeFrom(intent)
    }

    /** "update" (from the update notification) opens the update sheet instead of a screen. */
    private fun routeFrom(intent: Intent?): String? {
        val r = intent?.getStringExtra(EXTRA_ROUTE)
        if (r == "update") { Updater.openSheet(); return null }
        return r
    }

    override fun onStart() {
        super.onStart()
        Updater.onForeground()
    }

    override fun onResume() {
        super.onResume()
        Updater.onResume(this)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) focusTick.value++
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (OrbitRepository.volumeKeysForSlides.value) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> { OrbitRepository.sendToPrimary("input.key", """{"key":"left","modifiers":[]}""", quiet = true); return true }
                KeyEvent.KEYCODE_VOLUME_DOWN -> { OrbitRepository.sendToPrimary("input.key", """{"key":"right","modifiers":[]}""", quiet = true); return true }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    companion object {
        const val EXTRA_ROUTE = "route"
    }
}

@Composable
private fun OrbitRoot(start: String, deepLink: String?, consumed: () -> Unit) {
    val nav = rememberNavController()
    val resumed = rememberResumed()
    val snackbar = remember { SnackbarHostState() }
    val c = Orbit.colors
    LaunchedEffect(Unit) {
        OrbitRepository.events.collect { e -> snackbar.showSnackbar(e.message, withDismissAction = false, duration = SnackbarDuration.Short) }
    }
    LaunchedEffect(deepLink) {
        if (deepLink != null) { runCatching { nav.navigate(legacyRoute(deepLink)) { launchSingleTop = true } }; consumed() }
    }
    CompositionLocalProvider(LocalAnimationsEnabled provides resumed, LocalContentColor provides c.ink, LocalMutedColor provides c.inkMuted) {
        Box(Modifier.fillMaxSize().background(c.canvas)) {
            OrbitNav(nav, start)
            // Canvas-colored scrim so content scrolls softly under the transparent status bar.
            Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(Brush.verticalGradient(listOf(c.canvas, c.canvas.copy(alpha = 0.7f)))))
            val entry by nav.currentBackStackEntryAsState()
            val route = entry?.destination?.route
            val mirrored by NotificationMirrorService.mirrored.collectAsStateWithLifecycle()
            AnimatedVisibility(
                route in topLevelRoutes, Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(spring(dampingRatio = 0.8f, stiffness = 380f)) { it } + fadeIn(),
                exit = slideOutVertically(tween(180)) { it } + fadeOut(tween(150)),
            ) {
                BottomNav(route, mapOf("notifications" to mirrored)) { r ->
                    nav.navigate(r) { popUpTo("home") { saveState = true }; launchSingleTop = true; restoreState = true }
                }
            }
            PairingOverlay()
            UpdateSheetHost()
            SnackbarHost(
                snackbar,
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = if (route in topLevelRoutes) 92.dp else 16.dp),
            ) { OrbitSnackbar(it) }
        }
    }
}

private val topLevelRoutes = bottomItems.map { it.route }.toSet()

/** Old notification deep links used Mac-specific route names. */
private fun legacyRoute(r: String) = when (r) { "macscreen" -> "screen"; "macfiles" -> "remotefiles"; else -> r }

@Composable
private fun OrbitNav(nav: NavHostController, start: String) {
    val back: () -> Unit = { nav.popBackStack() }
    val go: (String) -> Unit = { r -> nav.navigate(r) { launchSingleTop = true } }
    val enterSpring = spring<IntOffset>(dampingRatio = 0.8f, stiffness = 380f)
    NavHost(
        nav, startDestination = start,
        enterTransition = { fadeIn(tween(220)) + slideInVertically(enterSpring) { (it * 0.015f).toInt().coerceAtMost(36) } },
        exitTransition = { fadeOut(tween(160)) },
        popEnterTransition = { fadeIn(tween(220)) },
        popExitTransition = { fadeOut(tween(160)) + slideOutVertically(tween(200)) { (it * 0.015f).toInt().coerceAtMost(36) } },
    ) {
        composable("onboarding") {
            OnboardingScreen(onDone = { nav.navigate("home") { popUpTo("onboarding") { inclusive = true } } })
        }
        composable("home") { HomeScreen(go) }
        composable("pair") { PairScreen(back, go) }
        composable("scan") { QrScanScreen(back) }
        composable("device/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
            DeviceScreen(entry.arguments?.getString("id").orEmpty(), back, go)
        }
        composable("clipboard") { ClipboardScreen(back) }
        composable("files") { FilesScreen(go) }
        composable("touchpad") { TouchpadScreen(back) }
        composable("keyboard") { TouchpadScreen(back, PadMode.KEYBOARD) }
        composable("presentation") { TouchpadScreen(back, PadMode.SLIDES) }
        composable("screen") { RemoteScreenScreen(back) }
        composable("remotefiles") { RemoteFilesScreen(back) }
        composable("power") { PowerScreen(back) }
        composable("actions") { ActionsScreen(back, go) }
        composable("media") { MediaScreen() }
        composable("commands") { CommandsScreen(back) }
        composable("find") { FindScreen(back) }
        composable("notifications") { NotificationsScreen() }
        composable("settings") { SettingsScreen() }
    }
}

/** Reads the clipboard while focused (used by the Clipboard screen). */
fun readClipboard(activity: ComponentActivity): String? = ClipboardBridge.read(activity)

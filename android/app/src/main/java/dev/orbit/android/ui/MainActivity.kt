package dev.orbit.android.ui

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.background
import dev.orbit.android.ui.theme.OrbitColors
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.feature.ClipboardBridge
import dev.orbit.android.service.OrbitService
import dev.orbit.android.ui.components.AuroraBackground
import dev.orbit.android.ui.components.LocalAnimationsEnabled
import dev.orbit.android.ui.components.LocalHaze
import dev.orbit.android.ui.components.LocalNavScope
import dev.orbit.android.ui.components.LocalSharedScope
import dev.orbit.android.ui.components.OrbitSnackbar
import dev.orbit.android.ui.components.PairingOverlay
import dev.orbit.android.ui.components.rememberResumed
import dev.orbit.android.ui.screens.ClipboardScreen
import dev.orbit.android.ui.screens.CommandsScreen
import dev.orbit.android.ui.screens.DeviceScreen
import dev.orbit.android.ui.screens.FilesScreen
import dev.orbit.android.ui.screens.FindScreen
import dev.orbit.android.ui.screens.HomeScreen
import dev.orbit.android.ui.screens.MediaScreen
import dev.orbit.android.ui.screens.NotificationsScreen
import dev.orbit.android.ui.screens.OnboardingScreen
import dev.orbit.android.ui.screens.PairScreen
import dev.orbit.android.ui.screens.QrScanScreen
import dev.orbit.android.ui.screens.SettingsScreen
import dev.orbit.android.ui.screens.TouchpadScreen
import dev.orbit.android.ui.screens.PadMode
import dev.orbit.android.ui.screens.MacScreenScreen
import dev.orbit.android.ui.screens.MacFilesScreen
import dev.orbit.android.ui.screens.PowerScreen
import dev.orbit.android.ui.screens.ActionsScreen
import dev.orbit.android.ui.components.FloatingBottomBar
import dev.orbit.android.ui.components.bottomItems
import dev.orbit.android.feature.NotificationMirrorService
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.activity.SystemBarStyle
import dev.orbit.android.ui.theme.OrbitTheme

class MainActivity : ComponentActivity() {
    private val pendingRoute = mutableStateOf<String?>(null)
    /** Bumped on window focus so screens can re-read the clipboard (Android 10+ focus rule). */
    val focusTick = mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        OrbitRepository.init(this)
        if (OrbitRepository.cfg.onboardingDone) OrbitService.start(this)
        pendingRoute.value = intent?.getStringExtra(EXTRA_ROUTE)
        setContent {
            val settings by OrbitRepository.settingsState.collectAsStateWithLifecycle()
            OrbitTheme(dynamic = settings.dynamicColor) {
                OrbitRoot(if (settings.onboardingDone) "home" else "onboarding", pendingRoute.value) { pendingRoute.value = null }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        pendingRoute.value = intent.getStringExtra(EXTRA_ROUTE)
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
    val haze = remember { HazeState() }
    val resumed = rememberResumed()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        OrbitRepository.events.collect { e -> snackbar.showSnackbar(e.message, withDismissAction = false, duration = SnackbarDuration.Short) }
    }
    LaunchedEffect(deepLink) {
        if (deepLink != null) { runCatching { nav.navigate(deepLink) { launchSingleTop = true } }; consumed() }
    }
    CompositionLocalProvider(LocalAnimationsEnabled provides resumed, LocalHaze provides haze) {
        Box(Modifier.fillMaxSize()) {
            AuroraBackground(Modifier.fillMaxSize().hazeSource(haze))
            OrbitNav(nav, start)
            // Soft scrim so scrolled content fades under the transparent status bar.
            Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(
                androidx.compose.ui.graphics.Brush.verticalGradient(listOf(OrbitColors.Bg, OrbitColors.Bg.copy(alpha = 0.85f)))))
            val entry by nav.currentBackStackEntryAsState()
            val route = entry?.destination?.route
            val mirrored by NotificationMirrorService.mirrored.collectAsStateWithLifecycle()
            AnimatedVisibility(
                route in bottomItems.map { it.route }, Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut(),
            ) {
                FloatingBottomBar(route, mapOf("notifications" to mirrored)) { r ->
                    if (r != route) nav.navigate(r) { popUpTo("home") { saveState = true }; launchSingleTop = true; restoreState = true }
                }
            }
            PairingOverlay()
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 96.dp)) { OrbitSnackbar(it) }
        }
    }
}

@Composable
private fun OrbitNav(nav: NavHostController, start: String) {
    val back: () -> Unit = { if (!nav.popBackStack()) Unit }
    val go: (String) -> Unit = { r -> nav.navigate(r) { launchSingleTop = true } }
    SharedTransitionLayout {
        CompositionLocalProvider(LocalSharedScope provides this) {
            NavHost(
                nav, startDestination = start,
                enterTransition = { fadeIn(tween(260)) + scaleIn(initialScale = 0.96f, animationSpec = tween(320)) },
                exitTransition = { fadeOut(tween(200)) + scaleOut(targetScale = 1.02f, animationSpec = tween(260)) },
                popEnterTransition = { fadeIn(tween(260)) + scaleIn(initialScale = 1.02f, animationSpec = tween(300)) },
                popExitTransition = { fadeOut(tween(200)) + scaleOut(targetScale = 0.94f, animationSpec = tween(260)) },
            ) {
                fun screen(route: String, content: @Composable () -> Unit) = composable(route) {
                    CompositionLocalProvider(LocalNavScope provides this) { content() }
                }
                screen("onboarding") {
                    OnboardingScreen(onDone = {
                        nav.navigate("home") { popUpTo("onboarding") { inclusive = true } }
                    })
                }
                screen("home") { HomeScreen(go) }
                screen("pair") { PairScreen(back, go) }
                screen("scan") { QrScanScreen(back) }
                composable("device/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
                    CompositionLocalProvider(LocalNavScope provides this) {
                        DeviceScreen(entry.arguments?.getString("id").orEmpty(), back, go)
                    }
                }
                screen("clipboard") { ClipboardScreen(back) }
                screen("files") { FilesScreen(back, go) }
                screen("touchpad") { TouchpadScreen(back) }
                screen("keyboard") { TouchpadScreen(back, PadMode.KEYBOARD) }
                screen("presentation") { TouchpadScreen(back, PadMode.SLIDES) }
                screen("macscreen") { MacScreenScreen(back) }
                screen("macfiles") { MacFilesScreen(back) }
                screen("power") { PowerScreen(back) }
                screen("actions") { ActionsScreen(back, go) }
                screen("media") { MediaScreen(back) }
                screen("commands") { CommandsScreen(back) }
                screen("find") { FindScreen(back) }
                screen("notifications") { NotificationsScreen(back) }
                screen("settings") { SettingsScreen(back) }
            }
        }
    }
}

/** Reads the clipboard while focused (used by the Clipboard screen). */
fun readClipboard(activity: ComponentActivity): String? = ClipboardBridge.read(activity)

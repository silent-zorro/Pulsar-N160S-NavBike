package com.rahulgorai.navbike.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.TwoWheeler
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.rahulgorai.navbike.ui.screens.AlertAppsScreen
import com.rahulgorai.navbike.ui.screens.FeaturesScreen
import com.rahulgorai.navbike.ui.screens.OButtonScreen
import com.rahulgorai.navbike.ui.screens.PermissionsScreen
import com.rahulgorai.navbike.ui.screens.RideScreen
import com.rahulgorai.navbike.ui.screens.SettingsScreen
import com.rahulgorai.navbike.ui.screens.TestScreen
import com.rahulgorai.navbike.ui.theme.NavBikeBorders
import com.rahulgorai.navbike.ui.theme.NavBikeMotion

object Routes {
    const val RIDE = "ride"
    const val FEATURES = "features"
    const val TEST = "test"
    const val SETTINGS = "settings"
    const val PERMISSIONS = "permissions"
    const val ALERT_APPS = "alert_apps"
    const val O_BUTTON = "o_button"
}

private data class TopLevelTab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    TopLevelTab(Routes.RIDE, "Ride", Icons.Outlined.TwoWheeler),
    TopLevelTab(Routes.FEATURES, "Features", Icons.Outlined.Explore),
    TopLevelTab(Routes.TEST, "Test", Icons.Outlined.Science),
    TopLevelTab(Routes.SETTINGS, "Settings", Icons.Outlined.Tune),
)
private val tabRoutes = tabs.map { it.route }
private val NavigationBarBodyHeight = 92.dp
private val PillTabHeight = 56.dp

/**
 * App shell, same structure as Remiit: the bottom navigation is an overlay pill rather than a
 * Scaffold slot, so showing or hiding it never re-measures the screens beneath it.
 */
@Composable
fun NavBikeApp() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = currentRoute in tabRoutes

    val density = LocalDensity.current
    val systemBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var barBody by remember { mutableStateOf(NavigationBarBodyHeight) }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize()) {
            NavBikeNavHost(navController, tabBottomInset = barBody)
            AnimatedVisibility(
                visible = showBottomBar,
                enter = slideInVertically(Push.spec()) { it } + fadeIn(Push.spec()),
                exit = slideOutVertically(Push.spec()) { it } + fadeOut(Push.spec()),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                PillBar(
                    currentRoute = currentRoute,
                    onSelect = { route -> navController.switchTab(route, currentRoute) },
                    modifier = Modifier.onSizeChanged { size ->
                        val body = with(density) { size.height.toDp() } - systemBottomInset
                        if (body > 0.dp) barBody = body
                    },
                )
            }
        }
    }
}

@Composable
private fun PillBar(currentRoute: String?, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = NavBikeBorders.container(),
            shadowElevation = 8.dp,
        ) {
            BoxWithConstraints(Modifier.padding(6.dp)) {
                val slotWidth = maxWidth / tabs.size
                val selectedIndex = tabs.indexOfFirst { it.route == currentRoute }
                var lastIndex by remember { mutableIntStateOf(0) }
                if (selectedIndex >= 0) lastIndex = selectedIndex
                val indicatorOffset by animateDpAsState(
                    targetValue = slotWidth * lastIndex,
                    animationSpec = NavBikeMotion.spatial(),
                    label = "tab-indicator",
                )
                Box(
                    Modifier
                        .offset(x = indicatorOffset)
                        .width(slotWidth)
                        .height(PillTabHeight)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                )
                Row(Modifier.fillMaxWidth().height(PillTabHeight), verticalAlignment = Alignment.CenterVertically) {
                    tabs.forEachIndexed { index, tab ->
                        PillTab(tab, index == lastIndex, { onSelect(tab.route) }, Modifier.weight(1f).fillMaxHeight())
                    }
                }
            }
        }
    }
}

@Composable
private fun PillTab(tab: TopLevelTab, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val content by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = NavBikeMotion.effects(),
        label = "tab-content",
    )
    Column(
        modifier = modifier.clip(CircleShape).selectable(selected = selected, role = Role.Tab, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(tab.icon, contentDescription = null, tint = content, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(3.dp))
        Text(tab.label, style = MaterialTheme.typography.labelSmall, color = content, maxLines = 1, softWrap = false)
    }
}

private fun NavHostController.switchTab(route: String, currentRoute: String?) {
    if (route == currentRoute) return
    navigate(route) {
        popUpTo(Routes.RIDE) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/** Horizontal travel only — Remiit's push motion, ease-in-out over 420 ms. */
private object Push {
    private val Easing = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)
    private const val DURATION_MILLIS = 420
    private const val PARALLAX_DIVISOR = 3
    fun <T> spec() = tween<T>(durationMillis = DURATION_MILLIS, easing = Easing)

    private fun AnimatedContentTransitionScope<NavBackStackEntry>.tabDirection(): Int? {
        val from = tabRoutes.indexOf(initialState.destination.route)
        val to = tabRoutes.indexOf(targetState.destination.route)
        if (from < 0 || to < 0 || from == to) return null
        return if (to > from) 1 else -1
    }
    private fun arriving(d: Int) = slideInHorizontally(spec()) { w -> if (d > 0) w else -w }
    private fun leaving(d: Int) = slideOutHorizontally(spec()) { w -> if (d > 0) -w else w }

    fun enter(s: AnimatedContentTransitionScope<NavBackStackEntry>) = with(s) { tabDirection()?.let(::arriving) ?: slideInHorizontally(spec()) { it } }
    fun exit(s: AnimatedContentTransitionScope<NavBackStackEntry>) = with(s) { tabDirection()?.let(::leaving) ?: slideOutHorizontally(spec()) { -it / PARALLAX_DIVISOR } }
    fun popEnter(s: AnimatedContentTransitionScope<NavBackStackEntry>) = with(s) { tabDirection()?.let(::arriving) ?: slideInHorizontally(spec()) { -it / PARALLAX_DIVISOR } }
    fun popExit(s: AnimatedContentTransitionScope<NavBackStackEntry>) = with(s) { tabDirection()?.let(::leaving) ?: slideOutHorizontally(spec()) { it } }
}

@Composable
private fun NavBikeNavHost(nav: NavHostController, tabBottomInset: Dp) {
    NavHost(
        navController = nav,
        startDestination = Routes.RIDE,
        enterTransition = { Push.enter(this) },
        exitTransition = { Push.exit(this) },
        popEnterTransition = { Push.popEnter(this) },
        popExitTransition = { Push.popExit(this) },
    ) {
        composable(Routes.RIDE) {
            RideScreen(onOpenPermissions = { nav.navigate(Routes.PERMISSIONS) }, bottomInset = tabBottomInset)
        }
        composable(Routes.FEATURES) {
            FeaturesScreen(
                onPickApps = { nav.navigate(Routes.ALERT_APPS) },
                onOpenSettings = { nav.switchTab(Routes.SETTINGS, Routes.FEATURES) },
                onOpenOButton = { nav.navigate(Routes.O_BUTTON) },
                bottomInset = tabBottomInset,
            )
        }
        composable(Routes.TEST) { TestScreen(bottomInset = tabBottomInset) }
        composable(Routes.SETTINGS) {
            SettingsScreen(onOpenPermissions = { nav.navigate(Routes.PERMISSIONS) }, bottomInset = tabBottomInset)
        }
        composable(Routes.PERMISSIONS) { PermissionsScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.ALERT_APPS) { AlertAppsScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.O_BUTTON) { OButtonScreen(onBack = { nav.popBackStack() }) }
    }
}

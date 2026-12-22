package cc.fbjorn.anagnostes.ui

import androidx.compose.material.icons.Icons
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.material.icons.filled.HourglassFull
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.AutoStories
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import cc.fbjorn.anagnostes.AppContainer
import cc.fbjorn.anagnostes.R
import cc.fbjorn.anagnostes.ui.catalogs.FeedScreen
import cc.fbjorn.anagnostes.ui.catalogs.ServerEditScreen
import cc.fbjorn.anagnostes.ui.catalogs.ServersScreen
import cc.fbjorn.anagnostes.ui.library.LibraryScreen
import cc.fbjorn.anagnostes.ui.settings.SettingsScreen
import cc.fbjorn.anagnostes.ui.stats.StatsScreen
import kotlinx.serialization.Serializable

@Serializable object LibraryRoute

@Serializable object StatsRoute

@Serializable object SettingsRoute

@Serializable object CatalogsGraph

@Serializable object ServersRoute

@Serializable data class ServerEditRoute(
    val serverId: Long = 0,
    val prefillTitle: String? = null,
    val prefillUrl: String? = null,
)

/** One page of a catalog. [searchQuery] is set when the page shows search results. */
@Serializable data class FeedRoute(
    val serverId: Long,
    val url: String,
    val title: String,
    val searchQuery: String? = null,
)

/** ViewModel created from the [AppContainer]; scoped to the current navigation destination. */
@Composable
inline fun <reified VM : ViewModel> appViewModel(key: String? = null, crossinline create: (AppContainer) -> VM): VM {
    val container = (LocalContext.current.applicationContext as cc.fbjorn.anagnostes.AnagnostesApp).container
    return viewModel(key = key) { create(container) }
}

private enum class TopLevel { LIBRARY, CATALOGS, STATS, SETTINGS }

private val NavDestination?.topLevel: TopLevel
    get() = when {
        this?.hierarchy?.any { it.hasRoute(CatalogsGraph::class) } == true -> TopLevel.CATALOGS
        this?.hasRoute(StatsRoute::class) == true -> TopLevel.STATS
        this?.hasRoute(SettingsRoute::class) == true -> TopLevel.SETTINGS
        else -> TopLevel.LIBRARY
    }

// Transitions. Switching tabs is a quick cross-fade; going deeper inside a tab slides the new page
// in from the side and back out the same way (a back swipe drags it along). Replaces Navigation's
// defaults: a slow 700 ms fade, and a back swipe that shrinks the page away.

private const val SLIDE_MS = 250
private const val FADE_MS = 150

private val AnimatedContentTransitionScope<NavBackStackEntry>.switchesTab: Boolean
    get() = initialState.destination.topLevel != targetState.destination.topLevel

private fun AnimatedContentTransitionScope<NavBackStackEntry>.enter(forward: Boolean): EnterTransition =
    if (switchesTab) fadeIn(tween(FADE_MS, easing = LinearOutSlowInEasing))
    else slideInHorizontally(tween(SLIDE_MS, easing = FastOutSlowInEasing)) { w -> if (forward) w / 4 else -w / 4 } +
        fadeIn(tween(SLIDE_MS, easing = LinearOutSlowInEasing))

private fun AnimatedContentTransitionScope<NavBackStackEntry>.exit(forward: Boolean): ExitTransition =
    if (switchesTab) fadeOut(tween(FADE_MS / 2))
    else slideOutHorizontally(tween(SLIDE_MS, easing = FastOutSlowInEasing)) { w -> if (forward) -w / 4 else w / 4 } +
        fadeOut(tween(SLIDE_MS / 2))

/**
 * Root of the UI. [NavigationSuiteScaffold] shows a bottom bar on phones and a navigation
 * rail on unfolded foldables / tablets, switching live when the window size changes.
 *
 * [shelfRequested] brings up the shelf from wherever the app was; [onShelfShown] is called once it shows.
 */
@Composable
fun AnagnostesRoot(shelfRequested: Boolean, onShelfShown: () -> Unit) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    val current = destination.topLevel

    val tabs = listOf(
        NavTab(TopLevel.LIBRARY, R.string.tab_library, Icons.Filled.AutoStories, Icons.Outlined.AutoStories) {
            navController.navigateTopLevel(LibraryRoute)
        },
        NavTab(TopLevel.CATALOGS, R.string.tab_catalogs, Icons.Filled.Explore, Icons.Outlined.Explore) {
            navController.navigateTopLevel(CatalogsGraph)
        },
        NavTab(TopLevel.STATS, R.string.tab_stats, Icons.Filled.HourglassFull, Icons.Outlined.HourglassEmpty) {
            navController.navigateTopLevel(StatsRoute)
        },
        NavTab(TopLevel.SETTINGS, R.string.tab_settings, Icons.Filled.Tune, Icons.Outlined.Tune) {
            navController.navigateTopLevel(SettingsRoute)
        },
    )
    // Phones get the floating pill below; wider windows keep the suite's navigation rail.
    val suiteType = NavigationSuiteScaffoldDefaults.navigationSuiteType(currentWindowAdaptiveInfo())
    val pill = suiteType == NavigationSuiteType.NavigationBar ||
        suiteType == NavigationSuiteType.ShortNavigationBarCompact ||
        suiteType == NavigationSuiteType.ShortNavigationBarMedium

    NavigationSuiteScaffold(
        layoutType = if (pill) NavigationSuiteType.None else suiteType,
        navigationSuiteItems = {
            tabs.forEach { tab ->
                val selected = current == tab.level
                item(
                    selected = selected,
                    onClick = tab.onClick,
                    icon = { Icon(if (selected) tab.selectedIcon else tab.icon, contentDescription = null) },
                    label = { Text(stringResource(tab.label)) },
                )
            }
        },
    ) {
      Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
       Box(
           Modifier.weight(1f).then(
               // The pill sits below the system bar's inset, so the screens above must not pad for it.
               if (pill) Modifier.consumeWindowInsets(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
               else Modifier,
           ),
       ) {
        NavHost(
            navController = navController,
            startDestination = LibraryRoute,
            enterTransition = { enter(forward = true) },
            exitTransition = { exit(forward = true) },
            popEnterTransition = { enter(forward = false) },
            popExitTransition = { exit(forward = false) },
            // A back swipe has transitions of its own (by default the page shrinks away); use the same as back.
            predictivePopEnterTransition = { enter(forward = false) },
            predictivePopExitTransition = { exit(forward = false) },
        ) {
            composable<LibraryRoute> {
                LibraryScreen(
                    onBrowseCatalogs = { navController.navigateTopLevel(CatalogsGraph) },
                    shelfRequested = shelfRequested,
                    onShelfShown = onShelfShown,
                )
            }
            composable<StatsRoute> { StatsScreen() }
            composable<SettingsRoute> { SettingsScreen() }
            navigation<CatalogsGraph>(startDestination = ServersRoute) {
                composable<ServersRoute> {
                    ServersScreen(
                        onOpenServer = { server ->
                            navController.navigate(FeedRoute(server.id, server.url, server.title))
                        },
                        onAddServer = { title, url -> navController.navigate(ServerEditRoute(prefillTitle = title, prefillUrl = url)) },
                        onEditServer = { id -> navController.navigate(ServerEditRoute(serverId = id)) },
                    )
                }
                composable<ServerEditRoute> { entry ->
                    ServerEditScreen(
                        route = entry.toRoute(),
                        onDone = { navController.popBackStack() },
                    )
                }
                composable<FeedRoute> { entry ->
                    val route = entry.toRoute<FeedRoute>()
                    FeedScreen(
                        route = route,
                        onBack = { navController.popBackStack() },
                        onHome = { navController.popBackStack<ServersRoute>(inclusive = false) },
                        onOpenFeed = { url, title -> navController.navigate(FeedRoute(route.serverId, url, title)) },
                        onOpenSearch = { url, query ->
                            navController.navigate(FeedRoute(route.serverId, url, query, searchQuery = query))
                        },
                        onEditServer = { navController.navigate(ServerEditRoute(serverId = route.serverId)) },
                    )
                }
            }
        }
       }
       if (pill) PillNavigationBar(tabs, current)
      }
    }
    // After NavHost, which sets the graph.
    LaunchedEffect(shelfRequested) {
        if (shelfRequested && navController.currentDestination.topLevel != TopLevel.LIBRARY) navController.navigateTopLevel(LibraryRoute)
    }
}

private class NavTab(
    val level: TopLevel,
    @StringRes val label: Int,
    val selectedIcon: ImageVector,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

/** Floating ink-colored bar with rounded ends; the selected tab is a paper-colored pill with its label. */
@Composable
private fun PillNavigationBar(tabs: List<NavTab>, current: TopLevel) {
    // Light theme: an ink bar with a paper pill. Dark theme: a bright bar would glare at night, so a
    // raised brown bar with an amber pill instead.
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    val ink = if (dark) colors.surfaceContainerHighest else colors.inverseSurface
    val paper = if (dark) colors.onSurface else colors.inverseOnSurface
    val pillColor = if (dark) colors.primary else paper
    val pillContent = if (dark) colors.onPrimary else ink
    Surface(
        color = ink,
        contentColor = paper.copy(alpha = 0.7f),
        shape = CircleShape,
        shadowElevation = 6.dp,
        modifier = Modifier
            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 12.dp)
            .fillMaxWidth()
            .height(60.dp),
    ) {
        Row(
            Modifier.selectableGroup().padding(horizontal = 8.dp),
            // Outer tabs sit as close to the ends as to the top and bottom (8 dp), with even gaps between.
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { tab ->
                val selected = tab.level == current
                val bg by animateColorAsState(if (selected) pillColor else Color.Transparent, label = "tab")
                val fg by animateColorAsState(if (selected) pillContent else paper.copy(alpha = 0.72f), label = "tabText")
                val label = stringResource(tab.label)
                Row(
                    Modifier
                        .height(44.dp)
                        .clip(CircleShape)
                        .background(bg)
                        .selectable(selected = selected, role = Role.Tab, onClick = tab.onClick)
                        .semantics { contentDescription = label }
                        .animateContentSize()
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(if (selected) tab.selectedIcon else tab.icon, contentDescription = null, tint = fg)
                    if (selected) {
                        Spacer(Modifier.width(8.dp))
                        Text(label, color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }
        }
    }
}

private fun NavHostController.navigateTopLevel(route: Any) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

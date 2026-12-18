package cc.fbjorn.anagnostes.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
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
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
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
 */
@Composable
fun AnagnostesRoot() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    val current = destination.topLevel

    NavigationSuiteScaffold(
        navigationSuiteItems = {
            item(
                selected = current == TopLevel.LIBRARY,
                onClick = { navController.navigateTopLevel(LibraryRoute) },
                icon = {
                    Icon(
                        if (current == TopLevel.LIBRARY) Icons.AutoMirrored.Filled.LibraryBooks else Icons.AutoMirrored.Outlined.LibraryBooks,
                        contentDescription = null,
                    )
                },
                label = { Text(stringResource(R.string.tab_library)) },
            )
            item(
                selected = current == TopLevel.CATALOGS,
                onClick = { navController.navigateTopLevel(CatalogsGraph) },
                icon = {
                    Icon(
                        if (current == TopLevel.CATALOGS) Icons.Filled.TravelExplore else Icons.Outlined.TravelExplore,
                        contentDescription = null,
                    )
                },
                label = { Text(stringResource(R.string.tab_catalogs)) },
            )
            item(
                selected = current == TopLevel.STATS,
                onClick = { navController.navigateTopLevel(StatsRoute) },
                icon = {
                    Icon(
                        if (current == TopLevel.STATS) Icons.Filled.Schedule else Icons.Outlined.Schedule,
                        contentDescription = null,
                    )
                },
                label = { Text(stringResource(R.string.tab_stats)) },
            )
            item(
                selected = current == TopLevel.SETTINGS,
                onClick = { navController.navigateTopLevel(SettingsRoute) },
                icon = {
                    Icon(
                        if (current == TopLevel.SETTINGS) Icons.Filled.Settings else Icons.Outlined.Settings,
                        contentDescription = null,
                    )
                },
                label = { Text(stringResource(R.string.tab_settings)) },
            )
        },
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
                LibraryScreen(onBrowseCatalogs = { navController.navigateTopLevel(CatalogsGraph) })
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
}

private fun NavHostController.navigateTopLevel(route: Any) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

package cc.fbjorn.anagnostes.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.filled.TravelExplore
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
import kotlinx.serialization.Serializable

@Serializable object LibraryRoute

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

private enum class TopLevel { LIBRARY, CATALOGS }

/**
 * Root of the UI. [NavigationSuiteScaffold] shows a bottom bar on phones and a navigation
 * rail on unfolded foldables / tablets, switching live when the window size changes.
 */
@Composable
fun AnagnostesRoot() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    val current = when {
        destination?.hierarchy?.any { it.hasRoute(CatalogsGraph::class) } == true -> TopLevel.CATALOGS
        else -> TopLevel.LIBRARY
    }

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
        },
    ) {
        NavHost(navController = navController, startDestination = LibraryRoute) {
            composable<LibraryRoute> {
                LibraryScreen(onBrowseCatalogs = { navController.navigateTopLevel(CatalogsGraph) })
            }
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

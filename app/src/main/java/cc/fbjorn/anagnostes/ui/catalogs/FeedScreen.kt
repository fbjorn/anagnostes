package cc.fbjorn.anagnostes.ui.catalogs

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.navigation.NavigableListDetailPaneScaffold
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.fbjorn.anagnostes.R
import cc.fbjorn.anagnostes.data.LibraryBook
import cc.fbjorn.anagnostes.data.db.CatalogBookmarkEntity
import cc.fbjorn.anagnostes.data.db.BookState
import cc.fbjorn.anagnostes.data.net.OpdsError
import cc.fbjorn.anagnostes.opds.MimeTypes
import cc.fbjorn.anagnostes.opds.OpdsEntry
import cc.fbjorn.anagnostes.opds.OpdsLink
import cc.fbjorn.anagnostes.opds.OpenSearch
import cc.fbjorn.anagnostes.opds.TypedSearch
import cc.fbjorn.anagnostes.ui.FeedRoute
import cc.fbjorn.anagnostes.ui.appViewModel
import cc.fbjorn.anagnostes.ui.components.BookCover
import cc.fbjorn.anagnostes.ui.components.ErrorPane
import cc.fbjorn.anagnostes.ui.components.LoadingPane
import cc.fbjorn.anagnostes.ui.components.MessagePane
import cc.fbjorn.anagnostes.ui.components.SearchField
import cc.fbjorn.anagnostes.ui.components.errorTitle
import cc.fbjorn.anagnostes.ui.components.rememberElapsedSeconds
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun FeedScreen(
    route: FeedRoute,
    onBack: () -> Unit,
    onHome: () -> Unit,
    onOpenFeed: (url: String, title: String) -> Unit,
    onOpenSearch: (url: String, query: String) -> Unit,
    onEditServer: () -> Unit,
) {
    val vm = appViewModel { FeedViewModel(route, it.opdsClient, it.servers, it.library) }
    val state by vm.state.collectAsStateWithLifecycle()
    val libraryState by vm.libraryState.collectAsStateWithLifecycle()
    val bookmarks by vm.bookmarks.collectAsStateWithLifecycle()
    val isBookmarked by vm.isBookmarked.collectAsStateWithLifecycle()
    val isRoot by vm.isRoot.collectAsStateWithLifecycle()
    var showBookmarks by rememberSaveable { mutableStateOf(false) }
    val navigator = rememberListDetailPaneScaffoldNavigator<String>()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current

    var searchMode by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }

    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val download: (OpdsEntry, OpdsLink) -> Unit = { entry, link ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        vm.download(entry, link)
    }

    val searchUnavailable = stringResource(R.string.search_unavailable)
    val searchFailed = stringResource(R.string.search_failed)
    LaunchedEffect(state.message) {
        when (state.message) {
            FeedMessage.SEARCH_UNAVAILABLE -> snackbar.showSnackbar(searchUnavailable)
            FeedMessage.SEARCH_FAILED -> snackbar.showSnackbar(searchFailed)
            null -> return@LaunchedEffect
        }
        vm.messageShown()
    }

    val title = when {
        route.searchQuery != null -> stringResource(R.string.search_results_title, route.searchQuery)
        else -> route.title.ifBlank { state.feed?.title.orEmpty() }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        if (searchMode) {
                            SearchField(
                                query = query,
                                onQueryChange = { query = it },
                                onSearch = {
                                    vm.search(query) { url ->
                                        searchMode = false
                                        onOpenSearch(url, query.trim())
                                    }
                                },
                            )
                        } else {
                            Column {
                                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                state.feed?.totalResults?.let {
                                    Text(
                                        stringResource(R.string.results_count, it),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = {
                            when {
                                searchMode -> searchMode = false
                                navigator.canNavigateBack() -> scope.launch { navigator.navigateBack() }
                                else -> onBack()
                            }
                        }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                    },
                    actions = {
                        if (searchMode) {
                            IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, stringResource(R.string.clear)) }
                        } else {
                            // Straight back to the list of catalogs, from however deep in this one.
                            IconButton(onClick = onHome) { Icon(Icons.Outlined.Home, stringResource(R.string.catalog_home)) }
                            if (state.canSearch) {
                                IconButton(onClick = { searchMode = true }) {
                                    Icon(Icons.Outlined.Search, stringResource(R.string.search))
                                }
                            }
                            IconButton(onClick = { vm.toggleBookmark(title) }) {
                                if (isBookmarked) {
                                    Icon(Icons.Filled.Bookmark, stringResource(R.string.catalog_bookmark_remove), tint = MaterialTheme.colorScheme.primary)
                                } else {
                                    Icon(Icons.Outlined.BookmarkBorder, stringResource(R.string.catalog_bookmark_add))
                                }
                            }
                            if (bookmarks.isNotEmpty()) {
                                IconButton(onClick = { showBookmarks = true }) {
                                    Icon(Icons.Outlined.Bookmarks, stringResource(R.string.catalog_bookmarks))
                                }
                            }
                        }
                    },
                )
                val typedSearch = state.typedSearch
                if (searchMode && typedSearch != null) {
                    TypedSearchButtons(typedSearch, enabled = query.isNotBlank()) { template ->
                        searchMode = false
                        onOpenSearch(OpenSearch.expand(template, query), query.trim())
                    }
                }
                // Visible whenever any request runs while content is already on screen.
                // (Before the first page arrives the full-screen LoadingPane is shown instead.)
                if ((state.busy && state.feed != null) || state.preparingSearch) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        },
    ) { padding ->
        val feed = state.feed
        val loading = state.loading
        val error = state.error
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                feed == null && loading != null -> LoadingPane(
                    title = if (route.searchQuery != null) {
                        stringResource(R.string.searching_for, route.searchQuery)
                    } else {
                        stringResource(R.string.loading_catalog, title)
                    },
                    startedAt = loading.startedAt,
                    onCancel = vm::cancel,
                )
                feed == null && error != null -> ErrorPane(error, onRetry = vm::load) {
                    if (error is OpdsError.AuthRequired) {
                        OutlinedButton(onClick = onEditServer) {
                            Icon(Icons.Outlined.Settings, null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.edit_credentials))
                        }
                    }
                }
                feed == null -> Unit
                state.entries.isEmpty() -> MessagePane(
                    icon = Icons.Outlined.Inbox,
                    title = stringResource(if (route.searchQuery != null) R.string.search_no_results else R.string.feed_empty),
                )
                else -> NavigableListDetailPaneScaffold(
                    navigator = navigator,
                    listPane = {
                        AnimatedPane {
                            EntryList(
                                state = state,
                                libraryState = libraryState,
                                selectedId = navigator.currentDestination?.contentKey,
                                bookmarkCount = if (isRoot) bookmarks.size else 0,
                                onShowBookmarks = { showBookmarks = true },
                                onLoadMore = vm::loadMore,
                                onFacet = { link -> onOpenFeed(link.href, link.title ?: title) },
                                onEntryClick = { entry ->
                                    val nav = entry.navigationLink
                                    if (!entry.isPublication && nav != null) {
                                        onOpenFeed(nav.href, entry.title)
                                    } else {
                                        scope.launch { navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, entry.id) }
                                    }
                                },
                            )
                        }
                    },
                    detailPane = {
                        AnimatedPane {
                            val entry = navigator.currentDestination?.contentKey?.let { id -> state.entries.firstOrNull { it.id == id } }
                            if (entry == null) {
                                MessagePane(icon = Icons.Outlined.Inbox, title = stringResource(R.string.select_book))
                            } else {
                                EntryDetails(
                                    entry = entry,
                                    libraryState = libraryState,
                                    onDownload = { link -> download(entry, link) },
                                    onRetry = vm::retryDownload,
                                    onOpenFeed = onOpenFeed,
                                )
                            }
                        }
                    },
                )
            }
        }
    }

    if (showBookmarks) {
        BookmarksSheet(
            bookmarks = bookmarks,
            currentUrl = route.url,
            onDismiss = { showBookmarks = false },
            onOpen = { bookmark ->
                showBookmarks = false
                if (bookmark.url != route.url) onOpenFeed(bookmark.url, bookmark.title)
            },
            onRemove = { vm.removeBookmark(it.id) },
        )
    }
}

/** Under the search field: look for what is typed among books or among authors. */
@Composable
private fun TypedSearchButtons(search: TypedSearch, enabled: Boolean, onSearch: (template: String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilledTonalButton(onClick = { onSearch(search.booksTemplate) }, enabled = enabled, modifier = Modifier.weight(1f)) {
            Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.search_books), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        FilledTonalButton(onClick = { onSearch(search.authorsTemplate) }, enabled = enabled, modifier = Modifier.weight(1f)) {
            Icon(Icons.Outlined.Person, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.search_authors), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The catalog pages bookmarked in this server: tap to open one, or remove it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookmarksSheet(
    bookmarks: List<CatalogBookmarkEntity>,
    currentUrl: String,
    onDismiss: () -> Unit,
    onOpen: (CatalogBookmarkEntity) -> Unit,
    onRemove: (CatalogBookmarkEntity) -> Unit,
) {
    // Removing the last bookmark leaves nothing to show.
    LaunchedEffect(bookmarks.isEmpty()) { if (bookmarks.isEmpty()) onDismiss() }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            stringResource(R.string.catalog_bookmarks),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            items(bookmarks, key = { it.id }) { bookmark ->
                val current = bookmark.url == currentUrl
                ListItem(
                    modifier = Modifier.clickable { onOpen(bookmark) },
                    leadingContent = { Icon(Icons.Filled.Bookmark, null, tint = MaterialTheme.colorScheme.primary) },
                    headlineContent = { Text(bookmark.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    supportingContent = {
                        Text(
                            if (current) stringResource(R.string.catalog_bookmarks_current) else bookmark.url,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    trailingContent = {
                        IconButton(onClick = { onRemove(bookmark) }) {
                            Icon(Icons.Outlined.Close, stringResource(R.string.catalog_bookmark_remove))
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun EntryList(
    state: FeedState,
    libraryState: Map<String, LibraryBook>,
    selectedId: String?,
    bookmarkCount: Int,
    onShowBookmarks: () -> Unit,
    onLoadMore: () -> Unit,
    onFacet: (OpdsLink) -> Unit,
    onEntryClick: (OpdsEntry) -> Unit,
) {
    val listState = rememberLazyListState()
    val nearEnd by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= info.totalItemsCount - 5
        }
    }
    // Infinite scroll: fetch the next page when the end of the list comes into view.
    LaunchedEffect(nearEnd, state.nextUrl, state.loadMoreError) {
        if (nearEnd && state.nextUrl != null && state.loadMoreError == null) onLoadMore()
    }

    val facetGroups = state.feed?.facetGroups.orEmpty()
    LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.fillMaxSize()) {
        // On the server's root page: a way into the pages bookmarked in this catalog.
        if (bookmarkCount > 0) {
            item(key = "bookmarks") {
                ListItem(
                    modifier = Modifier.clickable(onClick = onShowBookmarks),
                    leadingContent = { Icon(Icons.Outlined.Bookmarks, null, tint = MaterialTheme.colorScheme.primary) },
                    headlineContent = { Text(stringResource(R.string.catalog_bookmarks_count, bookmarkCount)) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
                )
                HorizontalDivider()
            }
        }
        // Keys use positions: servers may repeat facet links or group names.
        facetGroups.forEachIndexed { groupIndex, group ->
            item(key = "facet-$groupIndex") {
                Column(Modifier.padding(vertical = 4.dp)) {
                    group.title?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(group.facets.distinctBy { it.href }) { facet ->
                            FilterChip(
                                selected = facet.activeFacet,
                                onClick = { if (!facet.activeFacet) onFacet(facet) },
                                label = {
                                    Text(listOfNotNull(facet.title ?: "?", facet.count?.toString()).joinToString(" · "))
                                },
                            )
                        }
                    }
                }
            }
        }
        if (facetGroups.isNotEmpty()) item(key = "facet-divider") { HorizontalDivider(Modifier.padding(top = 4.dp)) }

        items(state.entries, key = { it.id }) { entry ->
            EntryRow(
                entry = entry,
                inLibrary = entry.acquisitionLinks.any { libraryState[it.href]?.book?.state == BookState.READY },
                selected = entry.id == selectedId,
                onClick = { onEntryClick(entry) },
            )
        }

        item(key = "footer") {
            val more = state.loadingMore
            val moreError = state.loadMoreError
            when {
                more != null -> LoadingMoreRow(more.startedAt)
                moreError != null -> Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(errorTitle(moreError), Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = onLoadMore) { Text(stringResource(R.string.retry)) }
                }
            }
        }
    }
}

@Composable
private fun LoadingMoreRow(startedAt: Long) {
    val elapsed = rememberElapsedSeconds(startedAt)
    Row(
        Modifier.fillMaxWidth().padding(20.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(12.dp))
        Text(
            stringResource(R.string.loading_more_elapsed, elapsed),
            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
        )
    }
}

@Composable
private fun EntryRow(entry: OpdsEntry, inLibrary: Boolean, selected: Boolean, onClick: () -> Unit) {
    val container = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
    if (entry.isPublication) {
        val formats = entry.readableAcquisitionLinks.map { MimeTypes.formatOf(it).label }.distinct().joinToString(" · ")
        ListItem(
            modifier = Modifier.clickable(onClick = onClick),
            colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = container),
            leadingContent = {
                BookCover(entry.thumbnailUrl, entry.title, Modifier.width(48.dp).height(72.dp))
            },
            overlineContent = if (formats.isNotEmpty()) ({ Text(formats) }) else null,
            headlineContent = { Text(entry.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            supportingContent = if (entry.authors.isNotEmpty()) ({ Text(entry.authorNames, maxLines = 1, overflow = TextOverflow.Ellipsis) }) else null,
            trailingContent = if (inLibrary) ({
                Icon(Icons.Outlined.CheckCircle, stringResource(R.string.in_library), tint = MaterialTheme.colorScheme.primary)
            }) else null,
        )
    } else {
        val description = entry.description?.let { if (it.isHtml) htmlToPlain(it.value) else it.value }
        ListItem(
            modifier = Modifier.clickable(onClick = onClick),
            colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = container),
            leadingContent = {
                if (entry.thumbnailUrl != null) {
                    BookCover(entry.thumbnailUrl, entry.title, Modifier.size(40.dp))
                } else {
                    Icon(Icons.Outlined.Folder, null, tint = MaterialTheme.colorScheme.primary)
                }
            },
            headlineContent = { Text(entry.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            supportingContent = description?.takeIf { it.isNotBlank() }?.let { { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    entry.navigationLink?.count?.let {
                        Text(it.toString(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                }
            },
        )
    }
}

package cc.fbjorn.anagnostes.ui.catalogs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cc.fbjorn.anagnostes.data.LibraryBook
import cc.fbjorn.anagnostes.data.LibraryRepository
import cc.fbjorn.anagnostes.data.ServerRepository
import cc.fbjorn.anagnostes.data.db.CatalogBookmarkEntity
import cc.fbjorn.anagnostes.data.net.OpdsClient
import cc.fbjorn.anagnostes.opds.Flibusta
import cc.fbjorn.anagnostes.opds.OpdsEntry
import cc.fbjorn.anagnostes.opds.OpdsFeed
import cc.fbjorn.anagnostes.opds.OpdsLink
import cc.fbjorn.anagnostes.opds.OpenSearch
import cc.fbjorn.anagnostes.opds.TypedSearch
import cc.fbjorn.anagnostes.opds.mergeEntries
import cc.fbjorn.anagnostes.ui.FeedRoute
import cc.fbjorn.anagnostes.ui.components.CancelledByUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A request in flight and since when (shown to the user). */
data class PendingRequest(val startedAt: Long = System.currentTimeMillis())

data class FeedState(
    /** First page of the feed: title, links, facets, search. */
    val feed: OpdsFeed? = null,
    /** Entries of all pages loaded so far. */
    val entries: List<OpdsEntry> = emptyList(),
    val nextUrl: String? = null,
    /** Initial load or refresh in progress. */
    val loading: PendingRequest? = null,
    val error: Throwable? = null,
    val loadingMore: PendingRequest? = null,
    val loadMoreError: Throwable? = null,
    /** Resolving the search template (may download an OpenSearch description). */
    val preparingSearch: Boolean = false,
    val serverSearchTemplate: String? = null,
    /** Separate searches for books and for authors, in catalogs known to have them. */
    val typedSearch: TypedSearch? = null,
    val message: FeedMessage? = null,
) {
    val canSearch: Boolean get() = feed?.searchLink != null || serverSearchTemplate != null || typedSearch != null
    /** Anything at all is happening on the network: drives the top progress bar. */
    val busy: Boolean get() = loading != null || loadingMore != null || preparingSearch
}

enum class FeedMessage { SEARCH_UNAVAILABLE, SEARCH_FAILED }

@OptIn(ExperimentalCoroutinesApi::class)
class FeedViewModel(
    private val route: FeedRoute,
    private val client: OpdsClient,
    private val servers: ServerRepository,
    private val library: LibraryRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(FeedState())
    val state: StateFlow<FeedState> = _state.asStateFlow()

    /** Shelf state of every acquisition link visible in this feed, keyed by URL. */
    val libraryState: StateFlow<Map<String, LibraryBook>> = _state
        .map { s -> s.entries.flatMap { e -> e.acquisitionLinks.map { it.href } } }
        .distinctUntilChanged()
        .flatMapLatest { urls -> library.observeByDownloadUrls(urls) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    /** Catalog pages bookmarked in this server, newest first. */
    val bookmarks: StateFlow<List<CatalogBookmarkEntity>> = servers.observeBookmarks(route.serverId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Whether the page on screen is bookmarked. */
    val isBookmarked: StateFlow<Boolean> = bookmarks
        .map { list -> list.any { it.url == route.url } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    /** True when this page is the server's root catalog. */
    val isRoot: StateFlow<Boolean> = servers.observe(route.serverId)
        .map { it != null && it.url == route.url && route.searchQuery == null }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private var loadJob: Job? = null
    private var moreJob: Job? = null
    private var searchJob: Job? = null
    private var feedSearchTemplate: String? = null

    init {
        viewModelScope.launch {
            servers.observe(route.serverId).collect { server ->
                _state.update {
                    it.copy(serverSearchTemplate = server?.searchTemplate, typedSearch = server?.let { s -> Flibusta.typedSearch(s.url) })
                }
            }
        }
        load()
    }

    fun load() {
        loadJob?.cancel()
        moreJob?.cancel()
        _state.update { it.copy(loading = PendingRequest(), error = null, loadMoreError = null, loadingMore = null) }
        loadJob = viewModelScope.launch {
            try {
                val feed = client.fetchFeed(route.url)
                _state.update {
                    it.copy(feed = feed, entries = feed.entries, nextUrl = feed.nextPageUrl, loading = null, error = null)
                }
                rememberServerDetails(feed)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = null, error = e) }
            }
        }
    }

    /** Stops a slow request; the screen then offers to retry. */
    fun cancel() {
        loadJob?.cancel()
        _state.update { s -> s.copy(loading = null, error = if (s.feed == null) CancelledByUser() else s.error) }
    }

    fun loadMore() {
        val s = _state.value
        val next = s.nextUrl ?: return
        if (s.loadingMore != null || s.loading != null) return
        _state.update { it.copy(loadingMore = PendingRequest(), loadMoreError = null) }
        moreJob = viewModelScope.launch {
            try {
                val page = client.fetchFeed(next)
                _state.update { st ->
                    st.copy(
                        entries = mergeEntries(st.entries, page.entries),
                        // Stop if a broken server returns the same "next" link forever.
                        nextUrl = page.nextPageUrl?.takeIf { it != next },
                        loadingMore = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loadingMore = null, loadMoreError = e) }
            }
        }
    }

    /**
     * Builds the search URL. A search link in the current feed wins (it may be scoped,
     * e.g. "search in this author"); otherwise the catalog-wide template saved for the server.
     */
    fun search(query: String, onReady: (url: String) -> Unit) {
        if (query.isBlank()) return
        searchJob?.cancel()
        _state.update { it.copy(preparingSearch = true) }
        searchJob = viewModelScope.launch {
            val template = try {
                feedSearchTemplate
                    ?: _state.value.feed?.searchLink?.let { client.resolveSearchTemplate(it, retry = true) }?.also { feedSearchTemplate = it }
                    ?: _state.value.serverSearchTemplate
                    ?: _state.value.typedSearch?.booksTemplate
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(preparingSearch = false, message = FeedMessage.SEARCH_FAILED) }
                return@launch
            }
            _state.update { it.copy(preparingSearch = false) }
            if (template == null) {
                _state.update { it.copy(message = FeedMessage.SEARCH_UNAVAILABLE) }
            } else {
                onReady(OpenSearch.expand(template, query))
            }
        }
    }

    /** Bookmarks the page on screen under [title], or removes its bookmark. */
    fun toggleBookmark(title: String) {
        viewModelScope.launch {
            if (bookmarks.value.any { it.url == route.url }) {
                servers.removeBookmark(route.serverId, route.url)
            } else {
                servers.addBookmark(route.serverId, route.url, title.ifBlank { route.url })
            }
        }
    }

    fun removeBookmark(id: Long) {
        viewModelScope.launch { servers.removeBookmark(id) }
    }

    fun messageShown() = _state.update { it.copy(message = null) }

    fun download(entry: OpdsEntry, link: OpdsLink) {
        viewModelScope.launch { library.download(route.serverId, entry, link) }
    }

    fun retryDownload(bookId: Long) {
        viewModelScope.launch { library.retry(bookId) }
    }

    /** Caches the catalog-wide search template and icon so other pages can use them. */
    private fun rememberServerDetails(feed: OpdsFeed) {
        viewModelScope.launch {
            val server = servers.get(route.serverId) ?: return@launch
            if (server.iconUrl == null && feed.iconUrl != null && route.url == server.url) {
                servers.setIconUrl(server.id, feed.iconUrl)
            }
            if (server.searchTemplate == null) {
                val link = feed.searchLink ?: return@launch
                val template = runCatching { client.resolveSearchTemplate(link) }.getOrNull() ?: return@launch
                feedSearchTemplate = template
                servers.setSearchTemplate(server.id, template)
            }
        }
    }
}

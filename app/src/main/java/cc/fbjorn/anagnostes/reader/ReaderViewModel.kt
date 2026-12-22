@file:OptIn(ExperimentalReadiumApi::class, FlowPreview::class)

package cc.fbjorn.anagnostes.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cc.fbjorn.anagnostes.data.db.BookDao
import cc.fbjorn.anagnostes.data.db.BookEntity
import cc.fbjorn.anagnostes.data.db.BookmarkDao
import cc.fbjorn.anagnostes.data.db.BookmarkEntity
import cc.fbjorn.anagnostes.data.db.ReadingSessionDao
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.positions
import org.readium.r2.shared.publication.services.search.search
import org.readium.r2.shared.util.getOrElse
import java.io.File

/** Everything the reader needs once the book is open. */
class ReaderSession(
    val book: BookEntity,
    val publication: Publication,
    /** Readium positions, the pages until screen pages are counted. */
    val positions: List<Locator>,
    val outline: BookOutline,
    val initialLocator: Locator?,
    val navigatorFactory: EpubNavigatorFactory,
) {
    fun withOutline(outline: BookOutline) = ReaderSession(book, publication, positions, outline, initialLocator, navigatorFactory)
}

sealed interface ReaderState {
    data object Loading : ReaderState
    data class Failed(val message: String?) : ReaderState
    class Ready(val session: ReaderSession) : ReaderState
}

/** What is drawn over the text. [NONE] means the text is shown full screen. */
enum class Panel { NONE, MENU, CONTENTS, SETTINGS, SEARCH }

/** Where the reader currently is. */
data class ReadingPosition(val locator: Locator, val page: Int?, val chapter: ChapterInfo?)

data class SearchResult(
    val locator: Locator,
    val chapter: String?,
    val page: Int?,
    val before: String,
    val match: String,
    val after: String,
)

data class SearchState(
    /** The query the results belong to (null before the first search). */
    val query: String? = null,
    val running: Boolean = false,
    val results: List<SearchResult> = emptyList(),
    /** True when the search stopped at [MAX_SEARCH_RESULTS]. */
    val truncated: Boolean = false,
    val error: String? = null,
)

/** One-off instructions for the navigator, which lives in the activity. */
sealed interface ReaderCommand {
    data class GoTo(val locator: Locator, val highlight: Boolean = false) : ReaderCommand
    /** Follow a link from the text the way Readium would have. */
    data class Follow(val link: Link) : ReaderCommand
    /** Remove the highlight a search result left in the text. */
    data object ClearHighlight : ReaderCommand
}

const val MIN_SEARCH_LENGTH = 4
const val MAX_SEARCH_RESULTS = 500

class ReaderViewModel(
    private val bookId: Long,
    private val books: BookDao,
    private val bookmarkDao: BookmarkDao,
    readingSessions: ReadingSessionDao,
    private val inlineHeadings: InlineHeadingsStore,
    private val opener: PublicationOpenerHolder,
    /** Shared by every book; the settings panel edits it directly. */
    val settingsStore: ReaderSettingsStore,
    private val appScope: CoroutineScope,
) : ViewModel() {

    private val _state = MutableStateFlow<ReaderState>(ReaderState.Loading)
    val state: StateFlow<ReaderState> = _state.asStateFlow()

    private val _panel = MutableStateFlow(Panel.NONE)
    val panel: StateFlow<Panel> = _panel.asStateFlow()

    val settings: StateFlow<ReaderSettings> = settingsStore.settings

    private val locator = MutableStateFlow<Locator?>(null)

    private val timer = ReadingTimer(bookId, readingSessions)

    /** Locator to (re)create the navigator at: the live one if the reader was already open, else the saved one. */
    val restoreLocator: Locator? get() = locator.value ?: session?.initialLocator

    val position: StateFlow<ReadingPosition?> = combine(locator, _state) { loc, state ->
        val outline = (state as? ReaderState.Ready)?.session?.outline
        if (loc == null) null
        else {
            val page = outline?.pageOf(loc)
            ReadingPosition(loc, page, page?.let { outline.chapterAt(it) })
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val bookmarks: StateFlow<List<BookmarkEntity>> = bookmarkDao.observe(bookId)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Page of each bookmark (by id) as pages are now: they change with the screen and the font. */
    val bookmarkPages: StateFlow<Map<Long, Int>> = combine(bookmarks, _state) { marks, state ->
        val outline = (state as? ReaderState.Ready)?.session?.outline ?: return@combine emptyMap()
        marks.mapNotNull { mark ->
            val loc = runCatching { Locator.fromJSON(JSONObject(mark.locator)) }.getOrNull() ?: return@mapNotNull null
            outline.pageOf(loc)?.let { mark.id to it }
        }.toMap()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Bookmarks on the page being read. */
    val pageBookmarks: StateFlow<List<BookmarkEntity>> = combine(bookmarks, bookmarkPages, position) { marks, pages, pos ->
        val page = pos?.page ?: return@combine emptyList()
        marks.filter { (pages[it.id] ?: it.position) == page }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _search = MutableStateFlow(SearchState())
    val search: StateFlow<SearchState> = _search.asStateFlow()
    private var searchJob: Job? = null

    private val _commands = Channel<ReaderCommand>(Channel.BUFFERED)
    val commands: Flow<ReaderCommand> = _commands.receiveAsFlow()

    private val _footnote = MutableStateFlow<Footnote?>(null)
    /** Note shown in a sheet over the text, opened from a link in the text. */
    val footnote: StateFlow<Footnote?> = _footnote.asStateFlow()

    private val session: ReaderSession? get() = (_state.value as? ReaderState.Ready)?.session

    /** What the outline is built from: headings found in the text, and screen pages once counted. */
    private var scan = BookScan()
    private var screenPages: ScreenPages? = null
    private val scanned = CompletableDeferred<Unit>()
    private var outlineJob: Job? = null

    init {
        load()
        // Save the reading position shortly after the reader stops turning pages.
        viewModelScope.launch {
            locator.filterNotNull().debounce(800).distinctUntilChanged().collect { save(it) }
        }
    }

    private fun load() {
        viewModelScope.launch {
            val book = books.get(bookId)
            val file = book?.filePath?.let(::File)?.takeIf { it.exists() }
            if (book == null || file == null) {
                _state.value = ReaderState.Failed(null)
                return@launch
            }
            val publication = opener.open(book, file).getOrElse {
                _state.value = ReaderState.Failed(it.message)
                return@launch
            }
            val cachedScan = inlineHeadings.cached(book)
            scan = cachedScan ?: BookScan()
            val positions = publication.positions()
            val outline = withContext(Dispatchers.Default) {
                BookOutline(positions, publication.tableOfContents, publication.readingOrder, scan)
            }
            // Makes it the "last book" for the home-screen widget even before the first page turn.
            books.markOpened(bookId, System.currentTimeMillis())
            val initial = book.lastLocator?.let { json ->
                runCatching { Locator.fromJSON(JSONObject(json)) }.getOrNull()
            }
            _state.value = ReaderState.Ready(
                ReaderSession(book, publication, positions, outline, initial, EpubNavigatorFactory(publication)),
            )
            if (cachedScan == null) findInlineHeadings()
            scanned.complete(Unit)
        }
    }

    /**
     * First opening of the book: looks for headings inside chapters and where the TOC's sub-chapters
     * start, then adds them to the contents.
     */
    private suspend fun findInlineHeadings() {
        val s = session ?: return
        val found = runCatching { inlineHeadings.scanAndSave(s.book, s.publication) }.getOrNull()
        if (found == null || found.isEmpty) return
        scan = found
        rebuildOutline()
    }

    /** What was found in the book's text, once it has been looked through. */
    suspend fun awaitScan(): BookScan {
        scanned.await()
        return scan
    }

    /**
     * Screen pages of the book, counted for the current screen and text
     * settings; null to go back to Readium positions (scrolling mode, where there are no screens).
     */
    fun onScreenPages(pages: ScreenPages?) {
        if (pages == screenPages) return
        screenPages = pages
        rebuildOutline()
    }

    private val _countingPages = MutableStateFlow(false)
    /** True while screen pages are being counted: the page numbers shown are from before. */
    val countingPages: StateFlow<Boolean> = _countingPages.asStateFlow()

    fun onCountingPages(counting: Boolean) { _countingPages.value = counting }

    private fun rebuildOutline() {
        val s = session ?: return
        val screens = screenPages
        val found = scan
        outlineJob?.cancel()
        outlineJob = viewModelScope.launch {
            val outline = withContext(Dispatchers.Default) {
                val readingOrder = s.publication.readingOrder
                BookOutline(
                    positions = screens?.let { screenPageLocators(readingOrder, it.counts) } ?: s.positions,
                    tableOfContents = s.publication.tableOfContents,
                    readingOrder = readingOrder,
                    scan = screens?.locate(found, readingOrder.map { it.url().removeFragment().toString() }) ?: found,
                    readiumPositions = screens == null,
                )
            }
            // The navigator is already up and only made once, so a new session only refreshes the overlay.
            session?.let { _state.value = ReaderState.Ready(it.withOutline(outline)) }
        }
    }

    // --- Position -----------------------------------------------------------------------------

    fun onLocatorChanged(new: Locator) {
        locator.value = new
        timer.active()
    }

    // --- Reading time -------------------------------------------------------------------------

    fun onReaderShown() = timer.start()

    /** A touch or a key press: the user is still reading. */
    fun onUserActive() = timer.active()

    fun onReaderHidden() {
        val session = timer.stop() ?: return
        // Only time spent with the book actually open counts.
        if (_state.value is ReaderState.Ready) appScope.launch { timer.save(session) }
    }

    /** Saves right away, e.g. when the activity goes to the background. */
    fun flushProgress() {
        locator.value?.let { loc -> appScope.launch { save(loc) } }
    }

    private suspend fun save(loc: Locator) {
        books.updateReadingProgress(
            id = bookId,
            locator = loc.toJSON().toString(),
            progression = (loc.locations.totalProgression ?: 0.0).toFloat().coerceIn(0f, 1f),
            readAt = System.currentTimeMillis(),
        )
    }

    fun goTo(target: Locator, highlight: Boolean = false) {
        _commands.trySend(ReaderCommand.GoTo(target, highlight))
    }

    fun goToPage(page: Int) {
        session?.outline?.locatorForPage(page)?.let { goTo(it) }
    }

    fun goToEntry(entry: TocEntry) {
        val s = session ?: return
        val target = entry.locator
            ?: s.publication.locatorFromLink(entry.link)
            ?: entry.position?.let { s.outline.locatorForPage(it) }
            ?: return
        goTo(target)
        _panel.value = Panel.NONE
    }

    // --- Links and notes ----------------------------------------------------------------------

    /** A link in the text was tapped: notes open in a sheet, anything else is followed. */
    fun onInternalLink(link: Link, noteContent: String?) {
        val s = session ?: return
        viewModelScope.launch {
            val note = withContext(Dispatchers.Default) {
                runCatching { Footnotes.resolve(s.publication, link, noteContent) }.getOrNull()
            }
            if (note != null) _footnote.value = note
            else _commands.trySend(ReaderCommand.Follow(link))
        }
    }

    fun dismissFootnote() { _footnote.value = null }

    /** Jumps to the note in the book, e.g. to read a long one or see what's around it. */
    fun openFootnoteInBook() {
        val note = _footnote.value ?: return
        _footnote.value = null
        _commands.trySend(ReaderCommand.Follow(note.link))
    }

    // --- Panels -------------------------------------------------------------------------------

    fun showPanel(panel: Panel) { _panel.value = panel }

    fun toggleMenu() {
        _panel.value = if (_panel.value == Panel.NONE) Panel.MENU else Panel.NONE
    }

    /** Back navigation inside the overlay. Returns false when there is nothing to close. */
    fun back(): Boolean {
        _panel.value = when (_panel.value) {
            Panel.NONE -> return false
            Panel.MENU -> Panel.NONE
            else -> Panel.MENU
        }
        return true
    }

    // --- Bookmarks ----------------------------------------------------------------------------

    fun toggleBookmark() {
        val pos = position.value ?: return
        val existing = pageBookmarks.value
        viewModelScope.launch {
            if (existing.isNotEmpty()) {
                existing.forEach { bookmarkDao.delete(it.id) }
            } else {
                val text = pos.locator.text
                val snippet = (text.highlight ?: text.after)?.replace(WHITESPACE, " ")?.trim()?.take(160)
                bookmarkDao.insert(
                    BookmarkEntity(
                        bookId = bookId,
                        locator = pos.locator.toJSON().toString(),
                        position = pos.page,
                        progression = pos.locator.locations.totalProgression ?: 0.0,
                        chapter = pos.chapter?.label ?: pos.locator.title,
                        snippet = snippet?.ifEmpty { null },
                    ),
                )
            }
        }
    }

    fun openBookmark(bookmark: BookmarkEntity) {
        val target = runCatching { Locator.fromJSON(JSONObject(bookmark.locator)) }.getOrNull() ?: return
        goTo(target)
        _panel.value = Panel.NONE
    }

    fun deleteBookmark(bookmark: BookmarkEntity) {
        viewModelScope.launch { bookmarkDao.delete(bookmark.id) }
    }

    // --- Settings -----------------------------------------------------------------------------


    private val _brightnessDrag = MutableStateFlow<Float?>(null)
    /** Brightness being set by an edge swipe right now, shown in an indicator; null when not swiping. */
    val brightnessDrag: StateFlow<Float?> = _brightnessDrag.asStateFlow()

    /** An edge swipe moved to [level], or ended (null): the last level is then kept in the settings. */
    fun onBrightnessSwipe(level: Float?) {
        if (level != null) {
            _brightnessDrag.value = level
        } else {
            val last = _brightnessDrag.value ?: return
            _brightnessDrag.value = null
            settingsStore.update { it.copy(brightness = last) }
        }
    }

    // --- Search -------------------------------------------------------------------------------

    fun search(query: String) {
        val q = query.trim()
        val s = session ?: return
        if (q.length < MIN_SEARCH_LENGTH) return
        searchJob?.cancel()
        _search.value = SearchState(query = q, running = true)
        searchJob = viewModelScope.launch(Dispatchers.Default) {
            val iterator = s.publication.search(q)
            if (iterator == null) {
                _search.update { it.copy(running = false, error = "not searchable") }
                return@launch
            }
            try {
                while (isActive) {
                    val page = iterator.next().getOrElse { err ->
                        _search.update { it.copy(error = err.message) }
                        null
                    } ?: break
                    val found = page.locators.map { it.toSearchResult(s.outline) }
                    var full = false
                    _search.update {
                        val all = (it.results + found).take(MAX_SEARCH_RESULTS)
                        full = all.size >= MAX_SEARCH_RESULTS
                        it.copy(results = all, truncated = full)
                    }
                    if (full) break
                }
            } finally {
                iterator.close()
                _search.update { it.copy(running = false) }
            }
        }
    }

    /** Forgets the search: its results, and the match highlighted in the text. */
    fun clearSearch() {
        searchJob?.cancel()
        _search.value = SearchState()
        _commands.trySend(ReaderCommand.ClearHighlight)
    }

    fun openSearchResult(result: SearchResult) {
        goTo(result.locator, highlight = true)
        _panel.value = Panel.NONE
    }

    override fun onCleared() {
        searchJob?.cancel()
        session?.publication?.close()
    }
}

private val WHITESPACE = Regex("\\s+")

private fun Locator.toSearchResult(outline: BookOutline): SearchResult {
    val page = outline.pageOf(this)
    return SearchResult(
        locator = this,
        chapter = page?.let { outline.chapterAt(it).label } ?: title,
        page = page,
        before = trimBefore(text.before.orEmpty().replace(WHITESPACE, " ")),
        match = text.highlight.orEmpty().replace(WHITESPACE, " "),
        after = trimAfter(text.after.orEmpty().replace(WHITESPACE, " ")),
    )
}

private val SENTENCE_END = Regex("[.!?…][\"'»”’)]*\\s")

/** Starts the text before a match at a sentence boundary when there is one, so snippets read as whole sentences. */
private fun trimBefore(text: String): String {
    val boundary = SENTENCE_END.find(text)
    return if (boundary != null && boundary.range.last < text.length - 1) text.substring(boundary.range.last + 1)
    else if (text.isNotEmpty()) "…" + text.trimStart()
    else text
}

/** Ends the text after a match at the last sentence boundary when there is one. */
private fun trimAfter(text: String): String {
    val boundary = SENTENCE_END.findAll(text).lastOrNull()
    return if (boundary != null && boundary.range.first > 0) text.substring(0, boundary.range.last).trimEnd()
    else if (text.isNotEmpty()) text.trimEnd() + "…"
    else text
}

package cc.fbjorn.anagnostes.ui.library

import android.text.format.Formatter
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Surface
import androidx.lifecycle.viewmodel.compose.viewModel
import cc.fbjorn.anagnostes.data.db.LastBook
import cc.fbjorn.anagnostes.reader.ReaderActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.TaskAlt
import cc.fbjorn.anagnostes.data.ShelfPrefs
import cc.fbjorn.anagnostes.data.db.BookEntity
import cc.fbjorn.anagnostes.ui.stats.readingTimeText
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import java.text.DateFormat
import java.util.Date
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import cc.fbjorn.anagnostes.data.BookImporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import cc.fbjorn.anagnostes.ui.theme.BookFont
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.navigation.NavigableListDetailPaneScaffold
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.Density
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import cc.fbjorn.anagnostes.R
import cc.fbjorn.anagnostes.data.LibraryBook
import cc.fbjorn.anagnostes.data.LibraryRepository
import cc.fbjorn.anagnostes.data.db.BookState
import cc.fbjorn.anagnostes.formats.BookFormat
import cc.fbjorn.anagnostes.ui.appViewModel
import cc.fbjorn.anagnostes.ui.components.BookCover
import cc.fbjorn.anagnostes.ui.components.MessagePane
import cc.fbjorn.anagnostes.ui.components.SearchField
import cc.fbjorn.anagnostes.data.matchesShelfQuery
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Any file: providers label FB2 books as octet-stream, zip or XML. The importer checks the content. */
private val BOOK_PICKER_TYPES = arrayOf("*/*")

/** Whether the "Continue" bar was closed; scoped to the activity, so it shows again when the app is reopened. */
class ContinueBarState : ViewModel() {
    var dismissed by mutableStateOf(false)
}

/**
 * What the shelf shows: [books] after filtering, [hiddenFinished] read books left out.
 * [searching]: a search query is typed; it looks through read books too, hidden or not.
 */
data class Shelf(val books: List<LibraryBook>, val hiddenFinished: Int, val searching: Boolean = false)

class LibraryViewModel(
    private val library: LibraryRepository,
    private val importer: BookImporter,
    private val shelfPrefs: ShelfPrefs,
    private val appScope: CoroutineScope,
) : ViewModel() {
    val hideFinished = shelfPrefs.hideFinished

    /** Shelf search; null while the search box is closed. */
    private val _query = MutableStateFlow<String?>(null)
    val query: StateFlow<String?> = _query

    fun setQuery(query: String?) { _query.value = query }

    val shelf = combine(library.observeBooks(), shelfPrefs.hideFinished, _query) { books, hide, query ->
        when {
            !query.isNullOrBlank() -> Shelf(
                books.filter { matchesShelfQuery(it.book.title, it.book.authors, query) }, 0, searching = true,
            )
            !hide -> Shelf(books, 0)
            else -> books.partition { it.book.finishedAt == null }.let { (shown, read) -> Shelf(shown, read.size) }
        }
    }
        .map<Shelf, Shelf?> { it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun setHideFinished(hide: Boolean) = shelfPrefs.setHideFinished(hide)

    val lastBook = library.observeLastBook().distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun setFinished(id: Long, finished: Boolean) { viewModelScope.launch { library.setFinished(id, finished) } }

    fun rename(id: Long, title: String) { viewModelScope.launch { library.rename(id, title) } }

    fun readingTime(id: Long) = library.readingTime(id)

    fun resetReadingTime(id: Long) { viewModelScope.launch { library.resetReadingTime(id) } }

    /** Files being imported right now. */
    val importing = importer.inProgress

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    /** Imports in the app scope, so leaving the screen doesn't abort the copy. */
    fun import(uris: List<Uri>) {
        if (uris.isEmpty()) return
        appScope.launch {
            val results = importer.import(uris)
            _message.value = importer.summarize(results)
        }
    }

    fun messageShown() { _message.value = null }

    fun delete(id: Long) { viewModelScope.launch { library.delete(id) } }
    fun retry(id: Long) { viewModelScope.launch { library.retry(id) } }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun LibraryScreen(
    onBrowseCatalogs: () -> Unit,
    /** The shelf itself was asked for: an open book page closes, then [onShelfShown] is called. */
    shelfRequested: Boolean,
    onShelfShown: () -> Unit,
) {
    val vm = appViewModel { LibraryViewModel(it.library, it.importer, it.shelfPrefs, it.appScope) }
    val shelf by vm.shelf.collectAsStateWithLifecycle()
    val hideFinished by vm.hideFinished.collectAsStateWithLifecycle()
    val importing by vm.importing.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    // The system file picker.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> vm.import(uris) }
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            vm.messageShown()
        }
    }
    val navigator = rememberListDetailPaneScaffoldNavigator<Long>()
    LaunchedEffect(shelfRequested) {
        if (!shelfRequested) return@LaunchedEffect
        while (navigator.canNavigateBack()) navigator.navigateBack()
        onShelfShown()
    }
    val scope = rememberCoroutineScope()
    var toDelete by remember { mutableStateOf<LibraryBook?>(null) }
    var toRename by remember { mutableStateOf<LibraryBook?>(null) }
    /** Book whose reading time is about to be reset, with that time (for the confirmation). */
    var toResetTime by remember { mutableStateOf<Pair<LibraryBook, Long>?>(null) }
    val context = LocalContext.current
    // Closing the bar lasts while the app is open: the state lives as long as the activity.
    val continueState = viewModel<ContinueBarState>(viewModelStoreOwner = context as ComponentActivity)
    val lastBook by vm.lastBook.collectAsStateWithLifecycle()
    // Not over an open book page on a phone (the detail pane covers the shelf then).
    val continueBook = lastBook.takeIf { !continueState.dismissed && !navigator.canNavigateBack() }
    val appSettings = (context.applicationContext as cc.fbjorn.anagnostes.AnagnostesApp).container.appSettings
    val shelfColumns = appSettings.settings.collectAsStateWithLifecycle().value.shelfColumns
    val query by vm.query.collectAsStateWithLifecycle()
    // Back closes the search box (after the book page, which the navigator closes first).
    BackHandler(enabled = query != null && !navigator.canNavigateBack()) { vm.setQuery(null) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        // On a phone the book page covers the shelf: no search box over it.
                        val q = query?.takeIf { !navigator.canNavigateBack() }
                        // The keyboard comes up when the box opens, not when coming back to it.
                        if (q != null) SearchField(q, vm::setQuery, placeholder = stringResource(R.string.shelf_search_hint), autoFocus = q.isEmpty())
                        else Text(stringResource(R.string.tab_library))
                    },
                    // How many books the shelf shows (read ones hidden or not); not over a search or a book page.
                    subtitle = {
                        val count = shelf?.books?.size
                        if (query == null && !navigator.canNavigateBack() && count != null && count > 0) {
                            val shown = pluralStringResource(R.plurals.shelf_count, count, count)
                            // Read books hidden from the shelf are counted apart: they are not among those shown.
                            val hidden = shelf?.hiddenFinished ?: 0
                            Text(if (hidden > 0) shown + " · " + stringResource(R.string.shelf_count_finished, hidden) else shown)
                        }
                    },
                    navigationIcon = {
                        if (navigator.canNavigateBack() || query != null) {
                            IconButton(onClick = {
                                if (navigator.canNavigateBack()) scope.launch { navigator.navigateBack() }
                                else vm.setQuery(null)
                            }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                            }
                        }
                    },
                    actions = {
                        val q = query
                        // A book's page over the shelf (phone): the shelf's own controls don't apply to it.
                        val onBookPage = navigator.canNavigateBack()
                        // The book whose page is open (on a tablet, next to the shelf).
                        val openBook = navigator.currentDestination?.contentKey?.let { id -> shelf?.books?.firstOrNull { it.id == id } }
                        if (!onBookPage && q != null) {
                            if (q.isNotEmpty()) {
                                IconButton(onClick = { vm.setQuery("") }) { Icon(Icons.Outlined.Close, stringResource(R.string.clear)) }
                            }
                        } else {
                            if (!onBookPage) {
                                IconButton(onClick = { vm.setQuery("") }) {
                                    Icon(Icons.Outlined.Search, stringResource(R.string.shelf_search))
                                }
                                IconButton(onClick = { picker.launch(BOOK_PICKER_TYPES) }) {
                                    Icon(Icons.Outlined.Add, stringResource(R.string.add_books))
                                }
                            }
                            if (!onBookPage || openBook != null) {
                                var menu by remember { mutableStateOf(false) }
                                Box {
                                    IconButton(onClick = { menu = true }) {
                                        Icon(Icons.Outlined.MoreVert, stringResource(R.string.more))
                                    }
                                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                        if (openBook != null) {
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.book_rename)) },
                                                leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                                                onClick = {
                                                    menu = false
                                                    toRename = openBook
                                                },
                                            )
                                        }
                                        if (!onBookPage) {
                                            DropdownMenuItem(
                                                text = { Text(stringResource(if (hideFinished) R.string.shelf_show_finished else R.string.shelf_hide_finished)) },
                                                leadingIcon = {
                                                    Icon(if (hideFinished) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff, null)
                                                },
                                                onClick = {
                                                    menu = false
                                                    vm.setHideFinished(!hideFinished)
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    },
                )
                if (importing > 0) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(
                        stringResource(R.string.importing_books),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
            }
        },
    ) { padding ->
        val list = shelf?.books
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                list == null -> Unit
                list.isEmpty() && shelf?.searching == true -> MessagePane(
                    icon = Icons.Outlined.SearchOff,
                    title = stringResource(R.string.shelf_search_nothing),
                )
                list.isEmpty() && shelf?.hiddenFinished != 0 -> MessagePane(
                    icon = Icons.Outlined.TaskAlt,
                    title = stringResource(R.string.shelf_all_finished),
                    message = stringResource(R.string.shelf_all_finished_hint),
                ) {
                    OutlinedButton(onClick = { vm.setHideFinished(false) }) { Text(stringResource(R.string.shelf_show_finished)) }
                }
                list.isEmpty() -> MessagePane(
                    icon = Icons.Outlined.AutoStories,
                    title = stringResource(R.string.library_empty),
                    message = stringResource(R.string.library_empty_hint),
                ) {
                    Button(onClick = onBrowseCatalogs) { Text(stringResource(R.string.browse_catalogs)) }
                    OutlinedButton(onClick = { picker.launch(BOOK_PICKER_TYPES) }) { Text(stringResource(R.string.add_books)) }
                }
                else -> NavigableListDetailPaneScaffold(
                    navigator = navigator,
                    listPane = {
                        AnimatedPane {
                            LazyVerticalGrid(
                                columns = ShelfCells(shelfColumns),
                                // Room under the Continue bar for the last row.
                                contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = if (continueBook != null) 104.dp else 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalArrangement = Arrangement.spacedBy(20.dp),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                items(list, key = { it.id }) { item ->
                                    val showDetails = { scope.launch { navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, item.id) } }
                                    ShelfItem(
                                        item = item,
                                        selected = navigator.currentDestination?.contentKey == item.id,
                                        // A tap shows the book's page; reading starts from there or from the Continue bar.
                                        onClick = { showDetails() },
                                    )
                                }
                            }
                        }
                    },
                    detailPane = {
                        AnimatedPane {
                            val selected = navigator.currentDestination?.contentKey?.let { id -> list.firstOrNull { it.id == id } }
                            if (selected == null) {
                                MessagePane(icon = Icons.AutoMirrored.Outlined.MenuBook, title = stringResource(R.string.select_book))
                            } else {
                                val readingTime by remember(selected.id) { vm.readingTime(selected.id) }.collectAsStateWithLifecycle(0L)
                                BookDetails(
                                    selected,
                                    readingTime = readingTime,
                                    onDelete = { toDelete = selected },
                                    onRetry = { vm.retry(selected.id) },
                                    onSetFinished = { vm.setFinished(selected.id, it) },
                                    onResetReadingTime = { toResetTime = selected to readingTime },
                                )
                            }
                        }
                    },
                )
            }
            AnimatedVisibility(
                visible = continueBook != null,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                // Keeps the last book on screen while sliding away.
                val book = remember { mutableStateOf<LastBook?>(null) }.apply { continueBook?.let { value = it } }.value
                if (book != null) ContinueBar(
                    book,
                    onOpen = { context.startActivity(ReaderActivity.intent(context, book.id)) },
                    onDismiss = { continueState.dismissed = true },
                )
            }
        }
    }

    toDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text(stringResource(R.string.delete_book_title)) },
            text = { Text(stringResource(R.string.delete_book_message, item.book.title)) },
            confirmButton = {
                TextButton(onClick = {
                    vm.delete(item.id)
                    toDelete = null
                    scope.launch { if (navigator.canNavigateBack()) navigator.navigateBack() }
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    toRename?.let { item ->
        RenameBookDialog(
            title = item.book.title,
            onDismiss = { toRename = null },
            onRename = { newTitle ->
                vm.rename(item.id, newTitle)
                toRename = null
            },
        )
    }

    toResetTime?.let { (item, time) ->
        AlertDialog(
            onDismissRequest = { toResetTime = null },
            title = { Text(stringResource(R.string.book_reset_reading_time_title)) },
            text = { Text(stringResource(R.string.book_reset_reading_time_message, readingTimeText(time), item.book.title)) },
            confirmButton = {
                TextButton(onClick = {
                    vm.resetReadingTime(item.id)
                    toResetTime = null
                }) { Text(stringResource(R.string.book_reset_reading_time)) }
            },
            dismissButton = { TextButton(onClick = { toResetTime = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun ShelfItem(item: LibraryBook, selected: Boolean, onClick: () -> Unit) {
    val book = item.book
    Column(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(4.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
            BookCover(book.coverPath ?: book.coverUrl, book.title, Modifier.fillMaxSize())
            if (book.finishedAt != null) {
                Icon(
                    Icons.Outlined.CheckCircle,
                    stringResource(R.string.book_finished),
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(50))
                        .padding(2.dp)
                        .size(18.dp),
                )
            }
            when (book.state) {
                BookState.DOWNLOADING -> Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center,
                ) {
                    val p = item.progress
                    if (p != null) CircularProgressIndicator(progress = { p }, color = Color.White)
                    else CircularProgressIndicator(color = Color.White)
                }
                BookState.FAILED -> Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Outlined.ErrorOutline, null, tint = Color.White, modifier = Modifier.size(36.dp)) }
                BookState.READY -> if (book.isUnsupported) {
                    // Can't be read here: a faded cover with a "no" sign and the format in the error colour.
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)))
                    Icon(
                        Icons.Outlined.Block,
                        stringResource(R.string.format_not_supported, book.formatLabel),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.Center).size(36.dp),
                    )
                    Text(
                        book.formatLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                            .background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(4.dp))
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                } else if (book.lastReadAt != null) {
                    // Reading progress along the bottom of the cover.
                    LinearProgressIndicator(
                        progress = { book.progression },
                        drawStopIndicator = {},
                        gapSize = 0.dp,
                        trackColor = Color.Black.copy(alpha = 0.35f),
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp),
                    )
                } else book.format?.let { f ->
                    val label = runCatching { BookFormat.valueOf(f).label }.getOrDefault(f)
                    Text(
                        label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                            .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp))
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(book.title, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = BookFont), maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (book.authors.isNotBlank()) {
            Text(
                book.authors,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (book.finishedAt != null) {
            Text(stringResource(R.string.book_finished), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        } else if (book.state == BookState.READY && book.lastReadAt != null) {
            Text(
                readingProgressLabel(book.progression),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun readingProgressLabel(progression: Float): String {
    val percent = (progression * 100).roundToInt()
    return if (percent >= 100) stringResource(R.string.reader_finished) else stringResource(R.string.reader_progress_percent, percent)
}

@Composable
private fun BookDetails(
    item: LibraryBook,
    readingTime: Long,
    onDelete: () -> Unit,
    onRetry: () -> Unit,
    onSetFinished: (Boolean) -> Unit,
    onResetReadingTime: () -> Unit,
) {
    val book = item.book
    val context = LocalContext.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row {
            BookCover(book.coverPath ?: book.coverUrl, book.title, Modifier.width(120.dp).height(180.dp))
            Spacer(Modifier.width(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(book.title, style = MaterialTheme.typography.titleLarge)
                if (book.authors.isNotBlank()) {
                    Text(book.authors, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                }
                book.series?.let { series ->
                    Text(
                        book.seriesIndex?.let { stringResource(R.string.series_entry, series, it) } ?: series,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                val format = book.format?.let { runCatching { BookFormat.valueOf(it).label }.getOrDefault(it) }
                val meta = listOfNotNull(
                    format,
                    book.fileSize.takeIf { it > 0 }?.let { Formatter.formatShortFileSize(context, it) },
                    book.language?.uppercase(),
                    book.issued?.take(10),
                )
                if (meta.isNotEmpty()) {
                    Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                book.fileName?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        when (book.state) {
            BookState.DOWNLOADING -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.downloading), style = MaterialTheme.typography.bodyMedium)
                val p = item.progress
                if (p != null) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
                OutlinedButton(onClick = onDelete) { Text(stringResource(R.string.cancel_download)) }
            }
            BookState.FAILED -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.download_failed, book.error.orEmpty()),
                    color = MaterialTheme.colorScheme.error,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onRetry) {
                        Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.retry))
                    }
                    OutlinedButton(onClick = onDelete) { Text(stringResource(R.string.remove)) }
                }
            }
            BookState.READY -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // The main action, big and first: reading should be one tap from this page.
                if (book.isReadable) {
                    val started = book.lastReadAt != null && book.finishedAt == null
                    Button(
                        onClick = { openReader(context, book) },
                        contentPadding = PaddingValues(horizontal = 24.dp),
                        modifier = Modifier.fillMaxWidth().widthIn(max = 480.dp).height(56.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(24.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(
                            stringResource(if (started) R.string.continue_reading else R.string.read),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                }
                if (book.isUnsupported) {
                    Text(
                        stringResource(R.string.format_not_supported, book.formatLabel),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                val finishedAt = book.finishedAt
                if (book.lastReadAt != null || finishedAt != null) {
                    if (finishedAt == null) LinearProgressIndicator(progress = { book.progression }, modifier = Modifier.fillMaxWidth())
                    val status = if (finishedAt != null) {
                        stringResource(R.string.book_finished_on, DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(finishedAt)))
                    } else readingProgressLabel(book.progression)
                    Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (readingTime > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.book_reading_time, readingTimeText(readingTime)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = onResetReadingTime) { Text(stringResource(R.string.book_reset_reading_time)) }
                    }
                }
                // The other actions in one row under it, as wide as the Read button.
                Row(Modifier.fillMaxWidth().widthIn(max = 480.dp)) {
                    BookAction(Icons.Outlined.Share, stringResource(R.string.share), Modifier.weight(1f)) { shareBook(context, book) }
                    val finished = book.finishedAt != null
                    BookAction(
                        icon = if (finished) Icons.Filled.CheckCircle else Icons.Outlined.TaskAlt,
                        label = stringResource(R.string.book_finished_toggle),
                        modifier = Modifier.weight(1f),
                        checked = finished,
                    ) { onSetFinished(!finished) }
                    BookAction(Icons.Outlined.Delete, stringResource(R.string.delete), Modifier.weight(1f), onClick = onDelete)
                }
            }
        }

        book.categories?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        book.summary?.let { summary ->
            val text = remember(summary) { if (book.summaryIsHtml) AnnotatedString.fromHtml(summary) else AnnotatedString(summary) }
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.widthIn(max = 720.dp))
        }
    }
}

/** Asks for a new title, the current one typed in and selected so it can be replaced or edited. */
@Composable
private fun RenameBookDialog(title: String, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    var value by remember { mutableStateOf(TextFieldValue(title, TextRange(0, title.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val newTitle = value.text.trim()
    val canSave = newTitle.isNotEmpty() && newTitle != title
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.book_rename)) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(stringResource(R.string.book_rename_label)) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (canSave) onRename(newTitle) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = { TextButton(onClick = { onRename(newTitle) }, enabled = canSave) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * One of the actions on a book's page: an icon over a short label. With [checked] set it is a toggle,
 * shown in the accent colour while on.
 */
@Composable
private fun BookAction(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    checked: Boolean? = null,
    onClick: () -> Unit,
) {
    val color = if (checked == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    val interaction = if (checked != null) {
        Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = { onClick() })
    } else {
        Modifier.clickable(role = Role.Button, onClick = onClick)
    }
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .then(interaction)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, null, tint = color)
        Text(label, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** "PDF", "MOBI"…: the format's name for a shelf book. */
private val BookEntity.formatLabel: String
    get() = format?.let { f -> runCatching { BookFormat.valueOf(f).label }.getOrDefault(f) } ?: BookFormat.UNKNOWN.label

/**
 * Shelf grid: exactly [columns] books in a row on a phone. A wider pane (tablet, unfolded foldable)
 * keeps tiles about as wide as on a 600 dp screen and fits more of them.
 */
private class ShelfCells(private val columns: Int) : GridCells {
    override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> {
        val phone = (600 - 32).dp.roundToPx() // the widest phone, less the grid's padding
        val count = if (availableSize <= phone) columns
        else maxOf(columns, (availableSize + spacing) / ((phone + spacing) / columns))
        val free = availableSize - spacing * (count - 1)
        return List(count) { i -> free / count + if (i < free % count) 1 else 0 }
    }

    override fun equals(other: Any?) = other is ShelfCells && other.columns == columns
    override fun hashCode() = columns
}

/** "Continue <book>" along the bottom of the shelf: the book read last, as on the home-screen widget. */
@Composable
private fun ContinueBar(book: LastBook, onOpen: () -> Unit, onDismiss: () -> Unit) {
    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        shadowElevation = 6.dp,
        modifier = Modifier.padding(12.dp).widthIn(max = 560.dp).fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            BookCover(book.coverPath, book.title, Modifier.width(40.dp).height(60.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.continue_reading),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.75f),
                )
                Text(book.title, style = MaterialTheme.typography.titleSmall.copy(fontFamily = BookFont), maxLines = 1, overflow = TextOverflow.Ellipsis)
                LinearProgressIndicator(
                    progress = { book.progression },
                    drawStopIndicator = {},
                    modifier = Modifier.padding(top = 6.dp).fillMaxWidth(),
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Outlined.Close, stringResource(R.string.close))
            }
        }
    }
}

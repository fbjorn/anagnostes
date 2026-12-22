package cc.fbjorn.anagnostes.reader.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.fbjorn.anagnostes.R
import cc.fbjorn.anagnostes.reader.MAX_SEARCH_RESULTS
import cc.fbjorn.anagnostes.reader.MIN_SEARCH_LENGTH
import cc.fbjorn.anagnostes.reader.ReaderViewModel
import cc.fbjorn.anagnostes.reader.SearchResult
import cc.fbjorn.anagnostes.ui.components.MessagePane

/** Full-text search in the book. Results stay around until a new search or an emptied field, so the reader can come back to them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchPanel(vm: ReaderViewModel, onBack: () -> Unit) {
    val search by vm.search.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf(search.query.orEmpty()) }
    var tooShort by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) { if (search.query == null) focus.requestFocus() }

    fun submit() {
        if (query.trim().length < MIN_SEARCH_LENGTH) {
            tooShort = true
            return
        }
        tooShort = false
        keyboard?.hide()
        vm.search(query)
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                    },
                    title = {
                        TextField(
                            value = query,
                            onValueChange = {
                                if (it.isEmpty() && query.isNotEmpty()) vm.clearSearch()
                                query = it
                                if (tooShort && it.trim().length >= MIN_SEARCH_LENGTH) tooShort = false
                            },
                            placeholder = { Text(stringResource(R.string.reader_search_hint)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { submit() }),
                            trailingIcon = {
                                if (query.isNotEmpty()) {
                                    IconButton(onClick = {
                                        query = ""
                                        tooShort = false
                                        vm.clearSearch()
                                        focus.requestFocus()
                                    }) { Icon(Icons.Outlined.Close, stringResource(R.string.clear)) }
                                }
                            },
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                            ),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        )
                    },
                )
                if (search.running) LinearProgressIndicator(Modifier.fillMaxWidth())
                else Spacer(Modifier.height(4.dp))
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            val results = search.results
            when {
                tooShort -> MessagePane(
                    icon = Icons.Outlined.SearchOff,
                    title = stringResource(R.string.reader_search_too_short, MIN_SEARCH_LENGTH),
                )
                search.query == null -> Unit
                results.isEmpty() && !search.running -> MessagePane(
                    icon = Icons.Outlined.SearchOff,
                    title = stringResource(R.string.reader_search_nothing, search.query.orEmpty()),
                    message = search.error,
                )
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        Text(
                            when {
                                search.truncated -> stringResource(R.string.reader_search_truncated, MAX_SEARCH_RESULTS)
                                else -> pluralStringResource(R.plurals.reader_search_count, results.size, results.size)
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    itemsIndexed(results) { index, result ->
                        if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        SearchResultItem(result, onClick = { vm.openSearchResult(result) })
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultItem(result: SearchResult, onClick: () -> Unit) {
    val highlight = SpanStyle(
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        background = MaterialTheme.colorScheme.primaryContainer,
    )
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row {
            Text(
                result.chapter.orEmpty(),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            result.page?.let {
                Spacer(Modifier.width(12.dp))
                Text(
                    stringResource(R.string.reader_page_short, it),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Snippet(result, highlight)
    }
}

private const val SNIPPET_LINES = 6

/** Lines of context kept above the match when the text before it has to be cut. */
private const val LINES_BEFORE_MATCH = 2

/** The match with its context, the text before it cut short when it would push the match out of sight. */
@Composable
private fun Snippet(result: SearchResult, highlight: SpanStyle) {
    val style = MaterialTheme.typography.bodyMedium
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        val text = remember(result, highlight, style, width) {
            fitSnippet(result, highlight) { measurer.measure(it, style, constraints = Constraints(maxWidth = width)) }
        }
        Text(text, style = style, maxLines = SNIPPET_LINES, overflow = TextOverflow.Ellipsis)
    }
}

private fun fitSnippet(
    result: SearchResult,
    highlight: SpanStyle,
    measure: (AnnotatedString) -> TextLayoutResult,
): AnnotatedString {
    fun build(before: String) = buildAnnotatedString {
        append(before)
        withStyle(highlight) { append(result.match) }
        append(result.after)
    }
    var before = result.before
    // A cut can rewrap the text, so check again; a couple of rounds settle it.
    repeat(3) {
        val layout = measure(build(before))
        val matchEnd = (before.length + result.match.length - 1).coerceAtLeast(0)
        // Fine as long as the match is whole and a line of what follows shows too.
        if (layout.getLineForOffset(matchEnd) <= SNIPPET_LINES - 2) return build(before)
        val dropLines = layout.getLineForOffset(before.length) - LINES_BEFORE_MATCH
        if (dropLines <= 0) return build(before)
        val cut = layout.getLineStart(dropLines)
        if (cut <= 0 || cut > before.length) return build(before)
        before = "…" + before.substring(cut).trimStart()
    }
    return build(before)
}

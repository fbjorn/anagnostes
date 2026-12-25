package cc.fbjorn.anagnostes.reader.ui

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.fbjorn.anagnostes.R
import cc.fbjorn.anagnostes.data.db.BookmarkEntity
import cc.fbjorn.anagnostes.reader.ReaderSession
import cc.fbjorn.anagnostes.reader.ReaderViewModel
import cc.fbjorn.anagnostes.reader.ReadingPosition
import cc.fbjorn.anagnostes.reader.TocEntry
import cc.fbjorn.anagnostes.ui.components.MessagePane

/** Table of contents and bookmarks, full screen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContentsPanel(vm: ReaderViewModel, session: ReaderSession, position: ReadingPosition?, onBack: () -> Unit) {
    val bookmarks by vm.bookmarks.collectAsStateWithLifecycle()
    val bookmarkPages by vm.bookmarkPages.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(session.book.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                    },
                )
                PrimaryTabRow(selectedTabIndex = tab) {
                    Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(stringResource(R.string.reader_contents)) })
                    Tab(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    stringResource(R.string.reader_bookmarks),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (bookmarks.isNotEmpty()) CountPill(bookmarks.size, selected = tab == 1)
                            }
                        },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (tab) {
                0 -> TocList(session, position, onOpen = vm::goToEntry)
                else -> BookmarkList(bookmarks, bookmarkPages, onOpen = vm::openBookmark, onDelete = vm::deleteBookmark)
            }
        }
    }
}

/** How many items a tab holds, in a small rounded pill after its name. */
@Composable
private fun CountPill(count: Int, selected: Boolean) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = if (selected) colors.primary else colors.surfaceContainerHighest,
        contentColor = if (selected) colors.onPrimary else colors.onSurfaceVariant,
        shape = CircleShape,
        modifier = Modifier.padding(start = 8.dp),
    ) {
        Box(Modifier.defaultMinSize(minWidth = 20.dp).padding(horizontal = 6.dp, vertical = 2.dp), contentAlignment = Alignment.Center) {
            Text(count.toString(), style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun TocList(session: ReaderSession, position: ReadingPosition?, onOpen: (TocEntry) -> Unit) {
    val toc = session.outline.toc
    if (toc.isEmpty()) {
        MessagePane(icon = Icons.AutoMirrored.Outlined.List, title = stringResource(R.string.reader_no_contents))
        return
    }
    val current = position?.chapter?.let { it.section ?: it.entry }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = ((current?.index ?: 0) - 3).coerceAtLeast(0))
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
        items(toc, key = { it.index }) { entry ->
            val isCurrent = entry.index == current?.index
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .clip(RoundedCornerShape(12.dp))
                    // The chapter being read stands out as a filled row.
                    .background(if (isCurrent) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                    .selectable(selected = isCurrent) { onOpen(entry) }
                    .padding(start = 8.dp + 20.dp * entry.depth.coerceAtMost(4), end = 8.dp, top = 14.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    entry.title,
                    style = if (entry.depth == 0) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isCurrent) FontWeight.Bold else null,
                    color = if (isCurrent) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                entry.position?.let {
                    Spacer(Modifier.width(12.dp))
                    Text(
                        it.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isCurrent) FontWeight.Bold else null,
                        color = if (isCurrent) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun BookmarkList(
    bookmarks: List<BookmarkEntity>,
    /** Page of each bookmark as pages are now, by id. */
    pages: Map<Long, Int>,
    onOpen: (BookmarkEntity) -> Unit,
    onDelete: (BookmarkEntity) -> Unit,
) {
    if (bookmarks.isEmpty()) {
        MessagePane(
            icon = Icons.Outlined.BookmarkBorder,
            title = stringResource(R.string.reader_no_bookmarks),
            message = stringResource(R.string.reader_no_bookmarks_hint),
        )
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(bookmarks, key = { it.id }) { bookmark ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onOpen(bookmark) }
                    .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Bookmark, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        bookmark.chapter ?: stringResource(R.string.reader_bookmark_untitled),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    bookmark.snippet?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    val date = DateUtils.getRelativeTimeSpanString(bookmark.createdAt).toString()
                    Text(
                        (pages[bookmark.id] ?: bookmark.position)?.let { stringResource(R.string.reader_bookmark_meta, it, date) } ?: date,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { onDelete(bookmark) }) {
                    Icon(Icons.Outlined.Delete, stringResource(R.string.reader_remove_bookmark))
                }
            }
        }
    }
}

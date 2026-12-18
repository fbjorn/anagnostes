package cc.fbjorn.anagnostes.ui.settings

// TEMPORARY: to be removed in one of the next releases, once no one has books from before the
// catalogs offered only EPUB and FB2. Everything about it is here and in
// res/values*/strings_unsupported_cleanup.xml; SettingsScreen only calls [UnsupportedBooksCleanup].
// To remove: delete these three files and that call.

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.fbjorn.anagnostes.AnagnostesApp
import cc.fbjorn.anagnostes.R
import cc.fbjorn.anagnostes.data.db.BookEntity
import cc.fbjorn.anagnostes.formats.BookFormat
import cc.fbjorn.anagnostes.ui.library.isUnsupported
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings item that deletes the books on the shelf the reader can't open (PDF, MOBI…), after a
 * confirmation listing them. Shows nothing while there are none.
 */
@Composable
fun UnsupportedBooksCleanup() {
    val context = LocalContext.current
    val container = (context.applicationContext as AnagnostesApp).container
    val library = container.library
    val books by remember {
        library.observeBooks().map { list -> list.map { it.book }.filter { it.isUnsupported } }
    }.collectAsStateWithLifecycle(emptyList())
    var confirming by rememberSaveable { mutableStateOf(false) }

    if (books.isEmpty()) return

    Row(
        Modifier
            .fillMaxWidth()
            .clickable { confirming = true }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.DeleteSweep, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.cleanup_unsupported), style = MaterialTheme.typography.bodyLarge)
            Text(
                pluralStringResource(R.plurals.cleanup_unsupported_hint, books.size, books.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            icon = { Icon(Icons.Outlined.DeleteSweep, null) },
            title = { Text(pluralStringResource(R.plurals.cleanup_unsupported_title, books.size, books.size)) },
            text = {
                Column {
                    Text(stringResource(R.string.cleanup_unsupported_message))
                    Spacer(Modifier.padding(top = 12.dp))
                    HorizontalDivider()
                    // Scrolls when the list is long; the buttons stay in view.
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(books, key = { it.id }) { BookLine(it) }
                    }
                    HorizontalDivider()
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    val ids = books.map { it.id }
                    val deleted = context.resources.getQuantityString(R.plurals.cleanup_unsupported_done, ids.size, ids.size)
                    // App scope: the deletion finishes even if the user leaves Settings.
                    container.appScope.launch {
                        ids.forEach { library.delete(it) }
                        withContext(Dispatchers.Main) { Toast.makeText(context.applicationContext, deleted, Toast.LENGTH_SHORT).show() }
                    }
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun BookLine(book: BookEntity) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(book.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (book.authors.isNotBlank()) {
                Text(
                    book.authors,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(
            book.format?.let { f -> runCatching { BookFormat.valueOf(f).label }.getOrDefault(f) } ?: BookFormat.UNKNOWN.label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

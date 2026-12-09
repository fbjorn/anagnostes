package cc.fbjorn.anagnostes.ui.catalogs

import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import cc.fbjorn.anagnostes.R
import cc.fbjorn.anagnostes.data.LibraryBook
import cc.fbjorn.anagnostes.data.db.BookState
import cc.fbjorn.anagnostes.formats.BookFormat
import cc.fbjorn.anagnostes.opds.MimeTypes
import cc.fbjorn.anagnostes.opds.OpdsEntry
import cc.fbjorn.anagnostes.opds.OpdsLink
import cc.fbjorn.anagnostes.opds.Rel
import cc.fbjorn.anagnostes.ui.components.BookCover

/** Acquisitions we can fetch directly; buy/borrow/subscribe go through the browser. */
private val directRels = setOf(Rel.ACQUISITION, Rel.ACQUISITION_OPEN_ACCESS, "http://opds-spec.org/acquisition/sample")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EntryDetails(
    entry: OpdsEntry,
    libraryState: Map<String, LibraryBook>,
    onDownload: (OpdsLink) -> Unit,
    onRetry: (bookId: Long) -> Unit,
    onOpenFeed: (url: String, title: String) -> Unit,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row {
            BookCover(entry.coverUrl ?: entry.thumbnailUrl, entry.title, Modifier.width(120.dp).height(180.dp))
            Spacer(Modifier.width(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(entry.title, style = MaterialTheme.typography.titleLarge)
                if (entry.authors.isNotEmpty()) {
                    Text(entry.authorNames, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                }
                val meta = listOfNotNull(entry.issued?.take(10), entry.publisher, entry.language?.uppercase())
                if (meta.isNotEmpty()) {
                    Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        if (entry.acquisitionLinks.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.formats), style = MaterialTheme.typography.titleSmall)
                // Supported formats first, EPUB before FB2.
                entry.acquisitionLinks.sortedBy { link ->
                    val format = MimeTypes.formatOf(link.effectiveType)
                    when {
                        format == BookFormat.EPUB -> 0
                        format.supported -> 1
                        else -> 2
                    }
                }.forEach { link ->
                    AcquisitionRow(link, libraryState[link.href], onDownload = { onDownload(link) }, onRetry = onRetry)
                }
            }
        }

        if (entry.categories.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                entry.categories.forEach { AssistChip(onClick = {}, label = { Text(it) }) }
            }
        }

        entry.description?.let { text ->
            val annotated = remember(text) { if (text.isHtml) AnnotatedString.fromHtml(text.value) else AnnotatedString(text.value) }
            Text(annotated, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.widthIn(max = 720.dp))
        }

        val related = entry.relatedLinks
        if (related.isNotEmpty()) {
            HorizontalDivider()
            Column {
                Text(stringResource(R.string.related), style = MaterialTheme.typography.titleSmall)
                related.forEach { link ->
                    TextButton(onClick = { onOpenFeed(link.href, link.title ?: entry.title) }) {
                        Text(link.title ?: link.href)
                    }
                }
            }
        }
    }
}

@Composable
private fun AcquisitionRow(link: OpdsLink, book: LibraryBook?, onDownload: () -> Unit, onRetry: (Long) -> Unit) {
    val context = LocalContext.current
    val format = MimeTypes.formatOf(link.effectiveType)
    // Unknown types: the link title or the raw media type says more than "FILE".
    val label = if (format == BookFormat.UNKNOWN) link.title ?: MimeTypes.normalize(link.effectiveType) ?: format.label else format.label
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (!format.supported) {
                Text(
                    stringResource(R.string.format_not_supported, label),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        when {
            link.rel !in directRels -> OutlinedButton(onClick = {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, link.href.toUri()))
                } catch (e: ActivityNotFoundException) {
                    Toast.makeText(context, R.string.no_app_to_open, Toast.LENGTH_SHORT).show()
                }
            }) {
                Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.open_in_browser))
            }
            book == null -> FilledTonalButton(onClick = onDownload) {
                Icon(Icons.Outlined.Download, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.download))
            }
            book.book.state == BookState.DOWNLOADING -> Row(verticalAlignment = Alignment.CenterVertically) {
                val p = book.progress
                if (p != null) CircularProgressIndicator(progress = { p }, modifier = Modifier.size(24.dp), strokeWidth = 3.dp)
                else CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (p != null) "${(p * 100).toInt()}%" else stringResource(R.string.downloading),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            book.book.state == BookState.READY -> Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.in_library), color = MaterialTheme.colorScheme.primary)
            }
            else -> OutlinedButton(onClick = { onRetry(book.id) }) {
                Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.retry))
            }
        }
    }
}

/** Plain-text version of an HTML description, for one-line previews. */
fun htmlToPlain(html: String): String = AnnotatedString.fromHtml(html).text.replace(Regex("\\s+"), " ").trim()

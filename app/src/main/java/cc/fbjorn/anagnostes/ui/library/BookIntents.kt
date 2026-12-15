package cc.fbjorn.anagnostes.ui.library

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import cc.fbjorn.anagnostes.R
import cc.fbjorn.anagnostes.data.db.BookEntity
import cc.fbjorn.anagnostes.data.db.BookState
import cc.fbjorn.anagnostes.reader.ReaderActivity
import cc.fbjorn.anagnostes.formats.BookFormat
import cc.fbjorn.anagnostes.opds.MimeTypes
import java.io.File

private fun BookEntity.contentUri(context: Context): Uri? {
    val file = filePath?.let(::File)?.takeIf { it.exists() } ?: return null
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}

private fun BookEntity.mimeType(): String =
    MimeTypes.mimeOf(format?.let { runCatching { BookFormat.valueOf(it) }.getOrNull() } ?: BookFormat.UNKNOWN)

/** Shares the book file through a content:// URI (works with messengers, mail, cloud drives…). */
fun shareBook(context: Context, book: BookEntity) {
    val uri = book.contentUri(context) ?: return Toast.makeText(context, R.string.file_missing, Toast.LENGTH_SHORT).show()
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = book.mimeType()
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, book.title)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, book.title))
}

/** Our own reader handles EPUB and FB2 files that finished downloading. */
val BookEntity.isReadable: Boolean
    get() = state == BookState.READY && filePath != null &&
        format?.let { runCatching { BookFormat.valueOf(it) }.getOrNull() }?.supported == true

/** On the shelf, but in a format the reader doesn't open (added before catalogs offered only EPUB and FB2). */
val BookEntity.isUnsupported: Boolean
    get() = state == BookState.READY && format?.let { runCatching { BookFormat.valueOf(it) }.getOrNull() }?.supported != true

fun openReader(context: Context, book: BookEntity) {
    if (book.filePath?.let(::File)?.exists() != true) {
        Toast.makeText(context, R.string.file_missing, Toast.LENGTH_SHORT).show()
        return
    }
    context.startActivity(ReaderActivity.intent(context, book.id))
}

/** Opens the book in another installed reader app. */
fun openBookWith(context: Context, book: BookEntity) {
    val uri = book.contentUri(context) ?: return Toast.makeText(context, R.string.file_missing, Toast.LENGTH_SHORT).show()
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, book.mimeType())
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        context.startActivity(Intent.createChooser(intent, book.title))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, R.string.no_app_to_open, Toast.LENGTH_SHORT).show()
    }
}

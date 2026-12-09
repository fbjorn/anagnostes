package cc.fbjorn.anagnostes.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import cc.fbjorn.anagnostes.R
import cc.fbjorn.anagnostes.data.db.BookDao
import cc.fbjorn.anagnostes.data.db.BookEntity
import cc.fbjorn.anagnostes.data.db.BookState
import cc.fbjorn.anagnostes.download.BookFinalizer
import cc.fbjorn.anagnostes.download.BookStorage
import cc.fbjorn.anagnostes.formats.BookFiles
import cc.fbjorn.anagnostes.formats.BookFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * Adds book files from other apps (share sheet, "open with", the system file picker) to the shelf.
 * The file type is detected from its contents (names and MIME types from other apps are unreliable);
 * only supported formats (EPUB, FB2) are kept.
 */
class BookImporter(
    private val context: Context,
    private val dao: BookDao,
    private val history: BookHistory,
    private val storage: BookStorage,
) {
    sealed interface Result {
        data class Added(val book: BookEntity) : Result
        data class Duplicate(val book: BookEntity) : Result
        /** [format] is what the file turned out to be (UNKNOWN if not a book at all). */
        data class Unsupported(val name: String, val format: BookFormat) : Result
        data class Failed(val name: String, val error: Throwable) : Result
    }

    private val _inProgress = MutableStateFlow(0)
    /** Number of files being imported right now (drives the shelf's progress indicator). */
    val inProgress: StateFlow<Int> = _inProgress.asStateFlow()

    private fun importable(format: BookFormat) = format.supported

    suspend fun import(uris: List<Uri>): List<Result> {
        _inProgress.update { it + uris.size }
        return uris.map { uri ->
            try {
                import(uri)
            } finally {
                _inProgress.update { it - 1 }
            }
        }
    }

    private suspend fun import(uri: Uri): Result = withContext(Dispatchers.IO) {
        val name = displayName(uri) ?: uri.lastPathSegment ?: "book"
        val temp = storage.importTempFile()
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw IllegalStateException("Cannot open $uri")
            input.use { inp -> temp.outputStream().use { out -> inp.copyTo(out) } }

            val format = BookFiles.detect(temp)
            if (!importable(format)) {
                temp.delete()
                return@withContext Result.Unsupported(name, format)
            }
            val hash = BookFinalizer.sha256(temp)
            dao.findByHash(hash)?.let { existing ->
                temp.delete()
                return@withContext Result.Duplicate(existing)
            }
            val fallbackTitle = name.removeSuffix(".zip").removeSuffix(".fb2").removeSuffix(".epub").ifBlank { name }
            val book = BookFinalizer(storage).finalize(
                temp,
                BookEntity(title = fallbackTitle, authors = "", state = BookState.READY),
                format,
                preferFileMetadata = true,
            )
            val id = dao.insert(book)
            // The same file read before and taken off the shelf: bring back its reading time, bookmarks and position.
            history.restore(id, book.contentHash)
            Result.Added(dao.get(id) ?: book.copy(id = id))
        } catch (e: CancellationException) {
            temp.delete()
            throw e
        } catch (e: Exception) {
            temp.delete()
            Result.Failed(name, e)
        }
    }

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() }

    /** One short, human-readable line summarizing an import. */
    fun summarize(results: List<Result>): String {
        val res = context.resources
        if (results.size == 1) {
            return when (val r = results.single()) {
                is Result.Added -> res.getString(R.string.import_added_one, r.book.title)
                is Result.Duplicate -> res.getString(R.string.import_duplicate_one, r.book.title)
                is Result.Unsupported ->
                    if (r.format == BookFormat.UNKNOWN || r.format == BookFormat.ZIP) res.getString(R.string.import_unsupported_one, r.name)
                    else res.getString(R.string.import_unsupported_format, r.name, r.format.label)
                is Result.Failed -> res.getString(R.string.import_failed_one, r.name)
            }
        }
        val added = results.count { it is Result.Added }
        val skipped = results.size - added
        val addedText = res.getQuantityString(R.plurals.import_added_many, added, added)
        return if (skipped == 0) addedText else addedText + " " + res.getQuantityString(R.plurals.import_skipped_many, skipped, skipped)
    }
}

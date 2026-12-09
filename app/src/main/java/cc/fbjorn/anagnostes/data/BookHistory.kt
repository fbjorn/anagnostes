package cc.fbjorn.anagnostes.data

import cc.fbjorn.anagnostes.data.db.BookEntity
import cc.fbjorn.anagnostes.data.db.RemovedBookDao
import cc.fbjorn.anagnostes.data.db.RemovedBookEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Keeps the reading history of books taken off the shelf and gives it back when the same file
 * (by content hash) is added again, imported or downloaded. Reading time is never thrown away:
 * it stays in the statistics either way.
 */
class BookHistory(private val dao: RemovedBookDao) {

    /** Removes the book's row; its files are the caller's. Returns the cover file to keep, if any. */
    suspend fun remove(book: BookEntity): String? {
        val keep = book.contentHash != null || dao.hasSessions(book.id)
        val record = if (!keep) null else RemovedBookEntity(
            bookId = book.id,
            contentHash = book.contentHash,
            title = book.title,
            authors = book.authors,
            coverPath = book.coverPath,
            coverUrl = book.coverUrl,
            lastLocator = book.lastLocator,
            progression = book.progression,
            lastReadAt = book.lastReadAt,
            finishedAt = book.finishedAt,
        )
        dao.remove(book, record)
        return record?.coverPath
    }

    /** Gives book [bookId], just added with file [hash], the history of the same file removed before. */
    suspend fun restore(bookId: Long, hash: String?) {
        if (hash == null) return
        val used = dao.restore(bookId, hash)
        withContext(Dispatchers.IO) {
            used.forEach { r -> r.coverPath?.let { File(it).delete() } }
        }
    }
}

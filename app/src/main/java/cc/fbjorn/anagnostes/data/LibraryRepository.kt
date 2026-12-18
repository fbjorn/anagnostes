package cc.fbjorn.anagnostes.data

import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import cc.fbjorn.anagnostes.data.db.BookDao
import cc.fbjorn.anagnostes.data.db.BookEntity
import cc.fbjorn.anagnostes.data.db.BookState
import cc.fbjorn.anagnostes.data.db.ReadingSessionDao
import cc.fbjorn.anagnostes.download.BookStorage
import cc.fbjorn.anagnostes.download.DownloadWorker
import cc.fbjorn.anagnostes.reader.convertedKey
import cc.fbjorn.anagnostes.opds.OpdsEntry
import cc.fbjorn.anagnostes.opds.OpdsLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

/** A book on the shelf plus live download progress (0..1, or null when unknown). */
data class LibraryBook(val book: BookEntity, val progress: Float?) {
    val id get() = book.id
}

class LibraryRepository(
    private val dao: BookDao,
    private val readingSessions: ReadingSessionDao,
    private val history: BookHistory,
    private val workManager: WorkManager,
    private val storage: BookStorage,
) {
    private val progress: Flow<Map<Long, Float?>> =
        workManager.getWorkInfosByTagFlow(DownloadWorker.TAG).map { infos ->
            infos.filter { it.state == WorkInfo.State.RUNNING }.associate { info ->
                val id = info.progress.getLong(DownloadWorker.KEY_BOOK_ID, -1)
                val p = info.progress.getFloat(DownloadWorker.KEY_PROGRESS, -1f)
                id to p.takeIf { it >= 0f }
            }
        }

    /** The book to continue: the one read last, as on the home-screen widget. */
    fun observeLastBook() = dao.observeLastBook()

    fun observeBooks(): Flow<List<LibraryBook>> =
        combine(dao.observeAll(), progress) { books, progress ->
            books.map { LibraryBook(it, progress[it.id]) }
        }

    /** Library state of the given acquisition URLs, keyed by URL. */
    fun observeByDownloadUrls(urls: List<String>): Flow<Map<String, LibraryBook>> =
        if (urls.isEmpty()) flowOf(emptyMap())
        else combine(dao.observeByDownloadUrls(urls), progress) { books, progress ->
            books.mapNotNull { b -> b.downloadUrl?.let { it to LibraryBook(b, progress[b.id]) } }.toMap()
        }

    suspend fun get(id: Long): BookEntity? = dao.get(id)

    suspend fun setFinished(id: Long, finished: Boolean) =
        dao.setFinished(id, if (finished) System.currentTimeMillis() else null)

    /** Gives the book the title the user typed; blank titles are ignored. */
    suspend fun rename(id: Long, title: String) {
        title.trim().takeIf { it.isNotEmpty() }?.let { dao.setTitle(id, it) }
    }

    /** Milliseconds spent reading the book. */
    fun readingTime(id: Long): Flow<Long> = readingSessions.observeBookTotal(id)

    /** Forgets the time spent reading the book; it comes off the statistics too. */
    suspend fun resetReadingTime(id: Long) = readingSessions.deleteForBook(id)

    /** Adds the book to the shelf and starts downloading it. Returns the book id. */
    suspend fun download(serverId: Long, entry: OpdsEntry, link: OpdsLink): Long {
        dao.findByDownloadUrl(link.href)?.let { existing ->
            if (existing.state == BookState.FAILED) retry(existing.id)
            return existing.id
        }
        val description = entry.description
        val id = dao.insert(
            BookEntity(
                title = entry.title,
                authors = entry.authorNames,
                summary = description?.value,
                summaryIsHtml = description?.isHtml == true,
                language = entry.language,
                publisher = entry.publisher,
                issued = entry.issued,
                categories = entry.categories.joinToString(", ").ifEmpty { null },
                serverId = serverId,
                entryId = entry.id,
                downloadUrl = link.href,
                declaredMime = link.effectiveType,
                coverUrl = entry.coverUrl,
            ),
        )
        enqueue(id)
        return id
    }

    suspend fun retry(bookId: Long) {
        val book = dao.get(bookId) ?: return
        dao.update(book.copy(state = BookState.DOWNLOADING, error = null))
        enqueue(bookId)
    }

    /** Cancels a running download (if any) and removes the book and its files. */
    suspend fun delete(bookId: Long) {
        val book = dao.get(bookId) ?: return
        workManager.cancelUniqueWork(DownloadWorker.uniqueName(bookId))
        // Reading time, bookmarks and the "read" mark are kept, see BookHistory; so is the cover, for the statistics.
        val keptCover = history.remove(book)
        withContext(Dispatchers.IO) {
            book.filePath?.let { File(it).delete() }
            book.coverPath?.takeIf { it != keptCover }?.let { File(it).delete() }
            storage.tempFile(bookId).delete()
            storage.deleteConverted(convertedKey(book))
        }
    }

    private fun enqueue(bookId: Long) {
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.KEY_BOOK_ID to bookId))
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .addTag(DownloadWorker.TAG)
            .build()
        workManager.enqueueUniqueWork(DownloadWorker.uniqueName(bookId), ExistingWorkPolicy.REPLACE, request)
    }
}

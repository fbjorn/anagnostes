package cc.fbjorn.anagnostes.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ServerDao {
    @Query("SELECT * FROM servers ORDER BY position, id")
    fun observeAll(): Flow<List<ServerEntity>>

    @Query("SELECT * FROM servers WHERE id = :id")
    suspend fun get(id: Long): ServerEntity?

    @Query("SELECT * FROM servers WHERE id = :id")
    fun observe(id: Long): Flow<ServerEntity?>

    @Upsert
    suspend fun upsert(server: ServerEntity): Long

    @Query("UPDATE servers SET searchTemplate = :template WHERE id = :id")
    suspend fun setSearchTemplate(id: Long, template: String?)

    @Query("UPDATE servers SET iconUrl = :iconUrl WHERE id = :id")
    suspend fun setIconUrl(id: Long, iconUrl: String?)

    @Query("DELETE FROM servers WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface BookDao {
    /** Most recently opened first; a book never opened counts from when it was added, so new books show at the top. */
    @Query("SELECT * FROM books ORDER BY MAX(COALESCE(lastReadAt, 0), addedAt) DESC")
    fun observeAll(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE id = :id")
    suspend fun get(id: Long): BookEntity?

    @Query("SELECT * FROM books WHERE downloadUrl IN (:urls)")
    fun observeByDownloadUrls(urls: List<String>): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE downloadUrl = :url LIMIT 1")
    suspend fun findByDownloadUrl(url: String): BookEntity?

    @Query("SELECT * FROM books WHERE contentHash = :hash LIMIT 1")
    suspend fun findByHash(hash: String): BookEntity?

    @Insert
    suspend fun insert(book: BookEntity): Long

    @Update
    suspend fun update(book: BookEntity)

    @Query("UPDATE books SET lastLocator = :locator, progression = :progression, lastReadAt = :readAt WHERE id = :id")
    suspend fun updateReadingProgress(id: Long, locator: String, progression: Float, readAt: Long)

    @Query("UPDATE books SET lastReadAt = :at WHERE id = :id")
    suspend fun markOpened(id: Long, at: Long)

    @Query("UPDATE books SET finishedAt = :at WHERE id = :id")
    suspend fun setFinished(id: Long, at: Long?)

    @Query(LAST_BOOK_QUERY)
    suspend fun lastBook(): LastBook?

    @Query(LAST_BOOK_QUERY)
    fun observeLastBook(): Flow<LastBook?>

    @Delete
    suspend fun delete(book: BookEntity)
}

/** What the home-screen widget shows. */
data class LastBook(val id: Long, val title: String, val authors: String, val coverPath: String?)

/** The most recently opened book the reader can open. */
private const val LAST_BOOK_QUERY =
    "SELECT id, title, authors, coverPath FROM books " +
        "WHERE state = 'READY' AND format = 'EPUB' AND filePath IS NOT NULL AND lastReadAt IS NOT NULL " +
        "ORDER BY lastReadAt DESC LIMIT 1"

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId ORDER BY progression, createdAt")
    fun observe(bookId: Long): Flow<List<BookmarkEntity>>

    @Insert
    suspend fun insert(bookmark: BookmarkEntity): Long

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM bookmarks WHERE bookId = :bookId")
    suspend fun deleteForBook(bookId: Long)
}

@Dao
interface CatalogBookmarkDao {
    @Query("SELECT * FROM catalog_bookmarks WHERE serverId = :serverId ORDER BY createdAt DESC")
    fun observe(serverId: Long): Flow<List<CatalogBookmarkEntity>>

    /** Ignores a page that is already bookmarked. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(bookmark: CatalogBookmarkEntity): Long

    @Query("DELETE FROM catalog_bookmarks WHERE serverId = :serverId AND url = :url")
    suspend fun delete(serverId: Long, url: String)

    @Query("DELETE FROM catalog_bookmarks WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM catalog_bookmarks WHERE serverId = :serverId")
    suspend fun deleteForServer(serverId: Long)
}

@Dao
interface InlineHeadingsDao {
    @Query("SELECT * FROM inline_headings WHERE bookId = :bookId")
    suspend fun get(bookId: Long): InlineHeadingsEntity?

    @Upsert
    suspend fun upsert(row: InlineHeadingsEntity)

    @Query("DELETE FROM inline_headings WHERE bookId = :bookId")
    suspend fun deleteForBook(bookId: Long)
}

/** Reading time of one book. */
data class BookReadingTime(val bookId: Long, val title: String, val authors: String, val coverPath: String?, val coverUrl: String?, val total: Long)

@Dao
abstract class ReadingSessionDao {
    /**
     * Saves a stretch of reading. Coming back to the book within [mergeGap] of leaving it (the
     * screen went off, a quick look at another app) continues the last session; otherwise a new
     * one starts, unless it is shorter than [minDuration].
     */
    @Transaction
    open suspend fun record(session: ReadingSessionEntity, mergeGap: Long, minDuration: Long) {
        val last = latest()
        if (last != null && last.bookId == session.bookId && session.startedAt - last.endedAt in 0..mergeGap) {
            extend(last.id, session.duration, session.endedAt)
        } else if (session.duration >= minDuration) {
            insert(session)
        }
    }

    /**
     * The session that ended last, whatever the book: only it can be continued. Only the newest
     * session is ever extended, so the newest id is also the one that ended last.
     */
    @Query("SELECT * FROM reading_sessions ORDER BY id DESC LIMIT 1")
    protected abstract suspend fun latest(): ReadingSessionEntity?

    @Query("UPDATE reading_sessions SET duration = duration + :duration, endedAt = :endedAt WHERE id = :id")
    protected abstract suspend fun extend(id: Long, duration: Long, endedAt: Long)

    @Insert
    protected abstract suspend fun insert(session: ReadingSessionEntity)

    @Query("DELETE FROM reading_sessions WHERE bookId = :bookId")
    abstract suspend fun deleteForBook(bookId: Long)

    /** All sessions started at [from] or later, oldest first. */
    @Query("SELECT * FROM reading_sessions WHERE startedAt >= :from ORDER BY startedAt")
    abstract fun observeSince(from: Long): Flow<List<ReadingSessionEntity>>

    @Query("SELECT COALESCE(SUM(duration), 0) FROM reading_sessions")
    abstract fun observeTotal(): Flow<Long>

    @Query("SELECT COALESCE(SUM(duration), 0) FROM reading_sessions WHERE bookId = :bookId")
    abstract fun observeBookTotal(bookId: Long): Flow<Long>

    /** Books by the time spent reading them, most first (books removed from the shelf are left out). */
    @Query(
        "SELECT b.id AS bookId, b.title, b.authors, b.coverPath, b.coverUrl, SUM(s.duration) AS total " +
            "FROM reading_sessions s JOIN books b ON b.id = s.bookId GROUP BY b.id ORDER BY total DESC",
    )
    abstract fun observeByBook(): Flow<List<BookReadingTime>>
}

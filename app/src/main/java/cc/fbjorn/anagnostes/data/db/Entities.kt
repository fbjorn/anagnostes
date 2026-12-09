package cc.fbjorn.anagnostes.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "servers")
data class ServerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    /** Root catalog URL. */
    val url: String,
    val username: String? = null,
    /** Password encrypted with an Android Keystore key, see CredentialCipher. */
    val encryptedPassword: String? = null,
    /** Absolute OpenSearch template discovered from the catalog, cached so search works on every page. */
    val searchTemplate: String? = null,
    val iconUrl: String? = null,
    val position: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
)

enum class BookState { DOWNLOADING, READY, FAILED }

@Entity(
    tableName = "books",
    indices = [Index("downloadUrl"), Index("addedAt"), Index("contentHash")],
)
data class BookEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val authors: String,
    val summary: String? = null,
    val summaryIsHtml: Boolean = false,
    val language: String? = null,
    val publisher: String? = null,
    val issued: String? = null,
    val categories: String? = null,
    val series: String? = null,
    val seriesIndex: String? = null,
    /** Server the book came from (null for books imported in other ways). */
    val serverId: Long? = null,
    val entryId: String? = null,
    /** Acquisition URL for catalog downloads; null for files imported from the device. */
    val downloadUrl: String? = null,
    /** Media type announced by the catalog for the acquisition link. */
    val declaredMime: String? = null,
    val coverUrl: String? = null,
    val coverPath: String? = null,
    /** Absolute path of the downloaded file, set once the download finished. */
    val filePath: String? = null,
    val fileName: String? = null,
    /** BookFormat name. */
    val format: String? = null,
    val fileSize: Long = 0,
    /** SHA-256 of the file, to recognise the same book whether downloaded or imported. */
    val contentHash: String? = null,
    val state: BookState = BookState.DOWNLOADING,
    val error: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
    /** Last reading position: a Readium Locator serialized as JSON. */
    val lastLocator: String? = null,
    /** How far into the book the reader got, 0..1 (Readium total progression). */
    @ColumnInfo(defaultValue = "0") val progression: Float = 0f,
    val lastReadAt: Long? = null,
    /** When the book was marked as read; null while it isn't. */
    val finishedAt: Long? = null,
)

@Entity(tableName = "bookmarks", indices = [Index("bookId")])
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: Long,
    /** Readium Locator serialized as JSON. */
    val locator: String,
    /** 1-based page the bookmark was made on; pages move with the screen and font, so only a fallback for [locator]. */
    val position: Int?,
    /** Total progression 0..1, used for ordering. */
    val progression: Double,
    val chapter: String? = null,
    /** A bit of the page text, to recognise the bookmark in the list. */
    val snippet: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

/** A catalog page (feed) the user saved to come back to, inside the server it belongs to. */
@Entity(
    tableName = "catalog_bookmarks",
    indices = [Index(value = ["serverId", "url"], unique = true)],
)
data class CatalogBookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val serverId: Long,
    /** Absolute feed URL. */
    val url: String,
    val title: String,
    val createdAt: Long = System.currentTimeMillis(),
)

/**
 * Headings found inside the chapters of a book (see InlineHeadings), cached because finding them
 * means reading the whole book. One row per book; stale when the file or the scanner changes.
 */
@Entity(tableName = "inline_headings")
data class InlineHeadingsEntity(
    @PrimaryKey val bookId: Long,
    /** InlineHeadings.VERSION the row was made with. */
    val scanVersion: Int,
    /** Identifies the file the row was made from (content hash, or size when there is none). */
    val fileKey: String,
    /** The headings as a JSON array. */
    val headings: String,
)

/**
 * A stretch of reading: from opening the reader (or coming back to it) to leaving it. [duration]
 * counts only active time, so a screen left on without touching it doesn't add up (see ReadingTimer).
 * Coming back to the same book shortly after leaving it continues the session instead of starting
 * one (see ReadingSessionDao.record).
 */
@Entity(tableName = "reading_sessions", indices = [Index("bookId"), Index("startedAt")])
data class ReadingSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: Long,
    val startedAt: Long,
    /** When the reader was last left, wall clock. 0 for sessions saved before it was kept. */
    @ColumnInfo(defaultValue = "0") val endedAt: Long = 0,
    /** Milliseconds actually spent reading. */
    val duration: Long,
)

/**
 * What is kept of a book taken off the shelf: its reading sessions and bookmarks stay under
 * [bookId], so the time spent reading it stays in the statistics, and adding the same file again
 * (same [contentHash]) brings back the time, the bookmarks, the position and the "read" mark.
 */
@Entity(tableName = "removed_books", indices = [Index("contentHash")])
data class RemovedBookEntity(
    /** Id the book had on the shelf; reading_sessions and bookmarks still point to it. */
    @PrimaryKey val bookId: Long,
    val contentHash: String?,
    val title: String,
    val authors: String,
    /** The book's cover file, kept for the statistics until the book comes back. */
    val coverPath: String? = null,
    val coverUrl: String? = null,
    val lastLocator: String? = null,
    val progression: Float = 0f,
    val lastReadAt: Long? = null,
    val finishedAt: Long? = null,
    val removedAt: Long = System.currentTimeMillis(),
)

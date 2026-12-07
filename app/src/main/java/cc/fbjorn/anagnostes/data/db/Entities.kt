package cc.fbjorn.anagnostes.data.db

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
)

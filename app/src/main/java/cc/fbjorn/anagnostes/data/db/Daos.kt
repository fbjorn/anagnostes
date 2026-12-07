package cc.fbjorn.anagnostes.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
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
    @Query("SELECT * FROM books ORDER BY addedAt DESC")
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

    @Delete
    suspend fun delete(book: BookEntity)
}

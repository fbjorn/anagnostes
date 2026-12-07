package cc.fbjorn.anagnostes.data

import cc.fbjorn.anagnostes.data.auth.AuthRegistry
import cc.fbjorn.anagnostes.data.auth.CredentialCipher
import cc.fbjorn.anagnostes.data.db.CatalogBookmarkDao
import cc.fbjorn.anagnostes.data.db.CatalogBookmarkEntity
import cc.fbjorn.anagnostes.data.db.ServerDao
import cc.fbjorn.anagnostes.data.db.ServerEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

class ServerRepository(
    private val dao: ServerDao,
    private val bookmarks: CatalogBookmarkDao,
    private val cipher: CredentialCipher,
    private val auth: AuthRegistry,
    private val scope: CoroutineScope,
) {
    /** Keeps [AuthRegistry] in sync with the stored servers. */
    fun start() {
        scope.launch {
            dao.observeAll().collect { servers ->
                auth.update(
                    servers.mapNotNull { s ->
                        val user = s.username?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                        val password = s.encryptedPassword?.let(cipher::decrypt).orEmpty()
                        AuthRegistry.Entry(s.id, s.url, user, password)
                    },
                )
            }
        }
    }

    fun observeServers(): Flow<List<ServerEntity>> = dao.observeAll()

    fun observe(id: Long): Flow<ServerEntity?> = dao.observe(id)

    suspend fun get(id: Long): ServerEntity? = dao.get(id)

    /**
     * Saves a server. A null [newPassword] keeps the stored password (the edit form never shows it);
     * a blank username removes the credentials.
     */
    suspend fun save(
        id: Long,
        title: String,
        url: String,
        username: String?,
        newPassword: String?,
        searchTemplate: String? = null,
    ): Long {
        val existing = if (id != 0L) dao.get(id) else null
        val user = username?.trim()?.takeIf { it.isNotEmpty() }
        val encrypted = when {
            user == null -> null
            newPassword != null -> newPassword.takeIf { it.isNotEmpty() }?.let(cipher::encrypt)
            else -> existing?.encryptedPassword
        }
        val urlChanged = existing != null && existing.url != url
        val entity = (existing ?: ServerEntity(title = title, url = url)).copy(
            title = title.trim(),
            url = url.trim(),
            username = user,
            encryptedPassword = encrypted,
            searchTemplate = searchTemplate ?: existing?.searchTemplate?.takeUnless { urlChanged },
        )
        val newId = dao.upsert(entity)
        return if (entity.id != 0L) entity.id else newId
    }

    suspend fun setSearchTemplate(id: Long, template: String?) = dao.setSearchTemplate(id, template)

    suspend fun setIconUrl(id: Long, iconUrl: String?) = dao.setIconUrl(id, iconUrl)

    /** Deletes the server and the catalog pages bookmarked in it. */
    suspend fun delete(id: Long) {
        bookmarks.deleteForServer(id)
        dao.delete(id)
    }

    fun observeBookmarks(serverId: Long): Flow<List<CatalogBookmarkEntity>> = bookmarks.observe(serverId)

    suspend fun addBookmark(serverId: Long, url: String, title: String) {
        bookmarks.insert(CatalogBookmarkEntity(serverId = serverId, url = url, title = title))
    }

    suspend fun removeBookmark(serverId: Long, url: String) = bookmarks.delete(serverId, url)

    suspend fun removeBookmark(id: Long) = bookmarks.delete(id)
}

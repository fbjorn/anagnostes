package cc.fbjorn.anagnostes

import android.content.Context
import androidx.work.WorkManager
import cc.fbjorn.anagnostes.data.BookHistory
import cc.fbjorn.anagnostes.data.BookImporter
import cc.fbjorn.anagnostes.data.LibraryRepository
import cc.fbjorn.anagnostes.data.ServerRepository
import cc.fbjorn.anagnostes.data.AppSettingsStore
import cc.fbjorn.anagnostes.data.ShelfPrefs
import cc.fbjorn.anagnostes.data.auth.AuthRegistry
import cc.fbjorn.anagnostes.data.auth.CredentialCipher
import cc.fbjorn.anagnostes.data.db.AppDatabase
import cc.fbjorn.anagnostes.data.net.OpdsClient
import cc.fbjorn.anagnostes.data.net.createHttpClient
import cc.fbjorn.anagnostes.download.BookStorage
import cc.fbjorn.anagnostes.reader.PublicationOpenerHolder
import cc.fbjorn.anagnostes.reader.ReaderSettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Manual dependency injection: one instance per process, owned by [AnagnostesApp]. */
class AppContainer(context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val database = AppDatabase.create(context)
    val authRegistry = AuthRegistry()
    val httpClient = createHttpClient(authRegistry)
    val opdsClient = OpdsClient(httpClient, authRegistry)
    val bookStorage = BookStorage(context)
    val servers = ServerRepository(database.servers(), database.catalogBookmarks(), CredentialCipher(), authRegistry, appScope)
    val history = BookHistory(database.removedBooks())
    val library = LibraryRepository(database.books(), database.readingSessions(), history, WorkManager.getInstance(context), bookStorage)
    val importer = BookImporter(context, database.books(), history, bookStorage)
    val readerSettings = ReaderSettingsStore(context)
    val shelfPrefs = ShelfPrefs(context)
    val appSettings = AppSettingsStore(context)
    val publications = PublicationOpenerHolder(context, bookStorage)
}

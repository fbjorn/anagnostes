package cc.fbjorn.anagnostes.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ServerEntity::class, BookEntity::class, BookmarkEntity::class, CatalogBookmarkEntity::class, InlineHeadingsEntity::class, ReadingSessionEntity::class, RemovedBookEntity::class],
    version = 8,
    exportSchema = true,
    autoMigrations = [
        // v2: nullable downloadUrl (imported files), contentHash, series
        AutoMigration(from = 1, to = 2),
        // v3: reading progress on books, bookmarks table
        AutoMigration(from = 2, to = 3),
        // v4: catalog_bookmarks table (saved catalog pages per server)
        AutoMigration(from = 3, to = 4),
        // v5: inline_headings table (headings found inside chapters, cached per book)
        AutoMigration(from = 4, to = 5),
        // v6: finishedAt on books, reading_sessions table (reading time)
        AutoMigration(from = 5, to = 6),
        // v7: endedAt on reading_sessions (to continue a session when coming back soon)
        AutoMigration(from = 6, to = 7),
        // v8: removed_books table (history of books taken off the shelf, restored by content hash)
        AutoMigration(from = 7, to = 8),
    ],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun servers(): ServerDao
    abstract fun books(): BookDao
    abstract fun bookmarks(): BookmarkDao
    abstract fun catalogBookmarks(): CatalogBookmarkDao
    abstract fun inlineHeadings(): InlineHeadingsDao
    abstract fun readingSessions(): ReadingSessionDao
    abstract fun removedBooks(): RemovedBookDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "anagnostes.db").build()
    }
}

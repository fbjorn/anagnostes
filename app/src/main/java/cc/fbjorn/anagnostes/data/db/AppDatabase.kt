package cc.fbjorn.anagnostes.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ServerEntity::class, BookEntity::class, BookmarkEntity::class],
    version = 3,
    exportSchema = true,
    autoMigrations = [
        // v2: nullable downloadUrl (imported files), contentHash, series
        AutoMigration(from = 1, to = 2),
        // v3: reading progress on books, bookmarks table
        AutoMigration(from = 2, to = 3),
    ],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun servers(): ServerDao
    abstract fun books(): BookDao
    abstract fun bookmarks(): BookmarkDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "anagnostes.db").build()
    }
}

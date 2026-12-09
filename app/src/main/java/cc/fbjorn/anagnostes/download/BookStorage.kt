package cc.fbjorn.anagnostes.download

import android.content.Context
import java.io.File
import java.util.UUID

/**
 * Where books live. App-specific external storage needs no permissions and is visible
 * to the user under Android/data/<package>/files/books. Files are removed with the app.
 */
class BookStorage(context: Context) {
    val booksDir: File = (context.getExternalFilesDir("books") ?: File(context.filesDir, "books")).apply { mkdirs() }
    val coversDir: File = File(context.filesDir, "covers").apply { mkdirs() }

    /** A non-existing file named `<baseName>.<ext>`, adding " (2)", " (3)"… when needed. */
    fun uniqueBookFile(baseName: String, extension: String): File {
        var candidate = File(booksDir, "$baseName.$extension")
        var n = 2
        while (candidate.exists()) {
            candidate = File(booksDir, "$baseName ($n).$extension")
            n++
        }
        return candidate
    }

    /** EPUBs the reader makes from FB2 books. Not backed up: they are made again when missing. */
    val convertedDir: File = File(context.noBackupFilesDir, "converted").apply { mkdirs() }

    /** The EPUB made from the book with [key] by converter [version]. */
    fun convertedFile(key: String, version: Int) = File(convertedDir, "$key-v$version.epub")

    /** Removes every EPUB made from the book with [key] (all converter versions). */
    fun deleteConverted(key: String) {
        convertedDir.listFiles { f -> f.name.startsWith("$key-") }?.forEach { it.delete() }
    }

    fun tempFile(bookId: Long) = File(booksDir, ".download-$bookId.part")

    fun importTempFile(): File = File.createTempFile(".import-", ".part", booksDir)

    /** A new file for a cover image (unique, so deleting one book never removes another's cover). */
    fun newCoverFile(): File = File(coversDir, "${UUID.randomUUID()}.img")
}

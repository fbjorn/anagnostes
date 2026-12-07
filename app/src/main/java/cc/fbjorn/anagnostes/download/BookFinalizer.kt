package cc.fbjorn.anagnostes.download

import cc.fbjorn.anagnostes.data.db.BookEntity
import cc.fbjorn.anagnostes.data.db.BookState
import cc.fbjorn.anagnostes.formats.BookFiles
import cc.fbjorn.anagnostes.formats.BookFormat
import cc.fbjorn.anagnostes.formats.BookMetadata
import java.io.File
import java.security.MessageDigest

/**
 * Turns a freshly downloaded or imported temp file into a shelf entry: reads the metadata
 * embedded in the book, moves the file to a readable name and saves the embedded cover.
 *
 * Blocking: call on an IO dispatcher.
 */
class BookFinalizer(private val storage: BookStorage) {

    /**
     * @param preferFileMetadata true for imported files (the file is the only real source);
     *   false for catalog downloads, where the catalog's data wins and the file only fills gaps.
     */
    fun finalize(temp: File, book: BookEntity, format: BookFormat, preferFileMetadata: Boolean): BookEntity {
        val meta = BookFiles.readMetadata(temp, format)
        val hash = sha256(temp)
        val merged = if (meta == null) book else merge(book, meta, preferFileMetadata)

        val target = storage.uniqueBookFile(FileNames.bookBaseName(merged.authors, merged.title), format.extension)
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
        val coverPath = meta?.cover?.let { cover ->
            runCatching { storage.newCoverFile().apply { writeBytes(cover.bytes) }.absolutePath }.getOrNull()
        }
        return merged.copy(
            state = BookState.READY,
            error = null,
            filePath = target.absolutePath,
            fileName = target.name,
            format = format.name,
            fileSize = target.length(),
            contentHash = hash,
            coverPath = coverPath ?: merged.coverPath,
        )
    }

    private fun merge(book: BookEntity, meta: BookMetadata, preferFile: Boolean): BookEntity {
        fun pick(current: String?, fromFile: String?): String? {
            val c = current?.takeIf { it.isNotBlank() }
            val f = fromFile?.takeIf { it.isNotBlank() }
            return if (preferFile) f ?: c else c ?: f
        }
        val fileAuthors = meta.authors.joinToString(", ").ifBlank { null }
        val useFileSummary = if (preferFile) meta.description != null else book.summary.isNullOrBlank() && meta.description != null
        return book.copy(
            title = pick(book.title, meta.title) ?: book.title,
            authors = pick(book.authors, fileAuthors).orEmpty(),
            summary = if (useFileSummary) meta.description else book.summary,
            summaryIsHtml = if (useFileSummary) meta.descriptionIsHtml else book.summaryIsHtml,
            language = pick(book.language, meta.language),
            publisher = pick(book.publisher, meta.publisher),
            issued = pick(book.issued, meta.date),
            categories = pick(book.categories, meta.subjects.joinToString(", ").ifBlank { null }),
            series = pick(book.series, meta.series),
            seriesIndex = if (pick(book.series, meta.series) == meta.series) meta.seriesIndex ?: book.seriesIndex else book.seriesIndex,
        )
    }

    companion object {
        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}

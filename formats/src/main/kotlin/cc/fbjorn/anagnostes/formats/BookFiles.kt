package cc.fbjorn.anagnostes.formats

import java.io.File
import java.util.zip.ZipFile

/**
 * Detects book formats from file contents and extracts embedded metadata.
 * Detection knows more formats than we support, so users get told what a file is.
 */
object BookFiles {

    /** Format by content (magic bytes / structure), independent of file name or MIME type. */
    fun detect(file: File): BookFormat {
        val head = ByteArray(1024)
        val n = file.inputStream().use { it.read(head) }
        if (n < 4) return BookFormat.UNKNOWN
        if (head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() && head[2].toInt() == 3 && head[3].toInt() == 4) {
            return detectZip(file)
        }
        if (String(head, 0, 4, Charsets.ISO_8859_1) == "%PDF") return BookFormat.PDF
        if (String(head, 0, 4, Charsets.ISO_8859_1) == "AT&T") return BookFormat.DJVU
        // XML: look for the FictionBook root in the first KB (any 8-bit/ASCII-compatible encoding).
        val text = String(head, 0, n, Charsets.ISO_8859_1).let { if (it.startsWith("ï»¿")) it.substring(3) else it }
        if (text.contains("<FictionBook")) return BookFormat.FB2
        // UTF-16 encoded XML
        if (String(head, 0, n, Charsets.UTF_16).contains("<FictionBook")) return BookFormat.FB2
        return BookFormat.UNKNOWN
    }

    private fun detectZip(file: File): BookFormat = try {
        ZipFile(file).use { zip ->
            val mimetype = zip.getEntry("mimetype")?.let { e -> zip.getInputStream(e).use { String(it.readBytes()).trim() } }
            when {
                mimetype == "application/epub+zip" || zip.getEntry("META-INF/container.xml") != null -> BookFormat.EPUB
                zip.entries().asSequence().any { !it.isDirectory && it.name.endsWith(".fb2", ignoreCase = true) } -> BookFormat.FB2_ZIP
                else -> BookFormat.ZIP
            }
        }
    } catch (e: Exception) {
        BookFormat.UNKNOWN
    }

    /** Embedded metadata, or null if the file can't be read (or the format has no reader yet). */
    fun readMetadata(file: File, format: BookFormat): BookMetadata? = try {
        when (format) {
            BookFormat.EPUB -> ZipFile(file).use { EpubMetadata.read(it) }
            BookFormat.FB2 -> file.inputStream().buffered().use { Fb2Metadata.read(it) }
            BookFormat.FB2_ZIP -> ZipFile(file).use { zip ->
                val entry = zip.entries().asSequence().firstOrNull { !it.isDirectory && it.name.endsWith(".fb2", ignoreCase = true) }
                    ?: throw FormatException("No .fb2 file in the archive")
                zip.getInputStream(entry).buffered().use { Fb2Metadata.read(it) }
            }
            else -> null
        }
    } catch (e: Exception) {
        null
    }
}

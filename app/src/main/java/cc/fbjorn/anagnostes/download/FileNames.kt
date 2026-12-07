package cc.fbjorn.anagnostes.download

import cc.fbjorn.anagnostes.formats.BookFormat
import cc.fbjorn.anagnostes.opds.MimeTypes
import java.net.URLDecoder

object FileNames {
    private val forbidden = Regex("""[\\/:*?"<>|\u0000-\u001F]""")

    /** Extracts the file name from a `Content-Disposition` header (RFC 6266, incl. `filename*`). */
    fun fromContentDisposition(header: String?): String? {
        if (header.isNullOrBlank()) return null
        Regex("""filename\*\s*=\s*([^']*)'[^']*'([^;]+)""", RegexOption.IGNORE_CASE).find(header)?.let { m ->
            val charset = m.groupValues[1].ifBlank { "UTF-8" }
            return runCatching { URLDecoder.decode(m.groupValues[2].trim().trim('"'), charset) }.getOrNull()
                ?.takeIf { it.isNotBlank() }
        }
        Regex("""filename\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE).find(header)?.let {
            return it.groupValues[1].takeIf { n -> n.isNotBlank() }
        }
        Regex("""filename\s*=\s*([^;]+)""", RegexOption.IGNORE_CASE).find(header)?.let {
            return it.groupValues[1].trim().takeIf { n -> n.isNotBlank() }
        }
        return null
    }

    /**
     * Decides the format of a downloaded file: the server's file name is the most reliable source
     * (it distinguishes `.fb2` from `.fb2.zip`), then the catalog's declared type, then the
     * response Content-Type.
     */
    fun detectFormat(serverFileName: String?, declaredMime: String?, responseMime: String?, url: String): BookFormat {
        MimeTypes.formatOfFileName(serverFileName).takeIf { it != BookFormat.UNKNOWN }?.let { return it }
        MimeTypes.formatOf(declaredMime).takeIf { it != BookFormat.UNKNOWN }?.let { return it }
        MimeTypes.formatOf(responseMime).takeIf { it != BookFormat.UNKNOWN && it != BookFormat.ZIP }?.let { return it }
        MimeTypes.formatOfFileName(url.substringBefore('?').substringAfterLast('/')).takeIf { it != BookFormat.UNKNOWN }
            ?.let { return it }
        return MimeTypes.formatOf(responseMime)
    }

    fun sanitize(name: String, maxLength: Int = 120): String =
        name.replace(forbidden, "_").replace(Regex("\\s+"), " ").trim().trim('.').take(maxLength).trim()

    /** "Author - Title" (readable when the file is shared or browsed). */
    fun bookBaseName(authors: String, title: String): String {
        val firstAuthor = authors.split(',').firstOrNull()?.trim().orEmpty()
        val base = listOf(firstAuthor, title.trim()).filter { it.isNotEmpty() }.joinToString(" - ")
        return sanitize(base).ifEmpty { "book" }
    }
}

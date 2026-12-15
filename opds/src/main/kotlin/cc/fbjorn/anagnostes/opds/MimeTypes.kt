package cc.fbjorn.anagnostes.opds

import cc.fbjorn.anagnostes.formats.BookFormat

object MimeTypes {
    const val OPENSEARCH = "application/opensearchdescription+xml"
    const val ATOM = "application/atom+xml"

    private val formats = mapOf(
        "application/epub+zip" to BookFormat.EPUB,
        "application/epub" to BookFormat.EPUB,
        "application/x-fictionbook+xml" to BookFormat.FB2,
        "application/x-fictionbook" to BookFormat.FB2,
        "application/fb2+xml" to BookFormat.FB2,
        "application/fb2" to BookFormat.FB2,
        "text/fb2+xml" to BookFormat.FB2,
        "text/xml+fb2" to BookFormat.FB2,
        "application/fb2+zip" to BookFormat.FB2_ZIP,
        "application/x-zip-compressed-fb2" to BookFormat.FB2_ZIP,
        "application/x-fictionbook+zip" to BookFormat.FB2_ZIP,
        "application/fb2.zip" to BookFormat.FB2_ZIP,
        "application/pdf" to BookFormat.PDF,
        "application/x-mobipocket-ebook" to BookFormat.MOBI,
        "application/x-mobi8-ebook" to BookFormat.AZW3,
        "application/vnd.amazon.ebook" to BookFormat.AZW3,
        "application/x-mobi" to BookFormat.MOBI,
        "image/vnd.djvu" to BookFormat.DJVU,
        "image/x-djvu" to BookFormat.DJVU,
        "application/x-cbz" to BookFormat.CBZ,
        "application/vnd.comicbook+zip" to BookFormat.CBZ,
        "application/x-cbr" to BookFormat.CBR,
        "application/vnd.comicbook-rar" to BookFormat.CBR,
        "application/rtf" to BookFormat.RTF,
        "text/rtf" to BookFormat.RTF,
        "text/plain" to BookFormat.TXT,
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to BookFormat.DOCX,
        "text/html" to BookFormat.HTML,
        "application/xhtml+xml" to BookFormat.HTML,
        "application/zip" to BookFormat.ZIP,
        "application/x-zip-compressed" to BookFormat.ZIP,
    )

    private val canonicalMime = mapOf(
        BookFormat.EPUB to "application/epub+zip",
        BookFormat.FB2 to "application/x-fictionbook+xml",
        BookFormat.FB2_ZIP to "application/zip",
        BookFormat.PDF to "application/pdf",
        BookFormat.MOBI to "application/x-mobipocket-ebook",
        BookFormat.AZW3 to "application/vnd.amazon.ebook",
        BookFormat.DJVU to "image/vnd.djvu",
        BookFormat.CBZ to "application/vnd.comicbook+zip",
        BookFormat.CBR to "application/vnd.comicbook-rar",
        BookFormat.RTF to "application/rtf",
        BookFormat.TXT to "text/plain",
        BookFormat.DOCX to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        BookFormat.HTML to "text/html",
        BookFormat.ZIP to "application/zip",
    )

    /** Lower-cases a media type and drops parameters (`;profile=...`, `;charset=...`). */
    fun normalize(type: String?): String? =
        type?.substringBefore(';')?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    fun formatOf(type: String?): BookFormat = formats[normalize(type)] ?: BookFormat.UNKNOWN

    /** Guesses the format from a file name, e.g. `Some_Book.123.fb2.zip`. */
    fun formatOfFileName(name: String?): BookFormat {
        val lower = name?.lowercase() ?: return BookFormat.UNKNOWN
        if (lower.endsWith(".fb2.zip")) return BookFormat.FB2_ZIP
        val ext = lower.substringAfterLast('.', "")
        return BookFormat.entries.firstOrNull { it.extension == ext } ?: BookFormat.UNKNOWN
    }

    /**
     * The format of the file an acquisition link gives. The media type decides, except when it is
     * vague (`application/zip`, `application/octet-stream`, none): catalogs often serve FB2.ZIP that
     * way, so the link's file name (`…/book.fb2.zip`, `…/fb2`) and title (`fb2.zip`) are checked too.
     */
    fun formatOf(link: OpdsLink): BookFormat {
        val byType = formatOf(link.effectiveType)
        if (byType != BookFormat.UNKNOWN && byType != BookFormat.ZIP) return byType
        val zipped = byType == BookFormat.ZIP
        val path = link.href.substringBefore('#').substringBefore('?').trimEnd('/').substringAfterLast('/')
        // The leading dot makes a bare `fb2` or `fb2.zip` path segment (Flibusta-style `/b/123/fb2`) a name too.
        val byName = formatOfFileName(".$path").takeIf { it != BookFormat.UNKNOWN && it != BookFormat.ZIP }
            ?: formatOfTitle(link.title)
        return when {
            byName == null || byName == BookFormat.UNKNOWN -> byType
            // A zip download of an FB2 is an FB2.ZIP.
            zipped && byName == BookFormat.FB2 -> BookFormat.FB2_ZIP
            else -> byName
        }
    }

    private fun formatOfTitle(title: String?): BookFormat? {
        val words = title?.lowercase()?.split(Regex("[^a-z0-9.]+"))?.map { it.trim('.') } ?: return null
        return when {
            words.any { it == "fb2.zip" || it == "fb2zip" } -> BookFormat.FB2_ZIP
            "fb2" in words -> if ("zip" in words) BookFormat.FB2_ZIP else BookFormat.FB2
            "epub" in words -> BookFormat.EPUB
            else -> null
        }
    }

    /** A media type for the format that other apps are likely to understand (for sharing). */
    fun mimeOf(format: BookFormat): String = canonicalMime[format] ?: "application/octet-stream"
}

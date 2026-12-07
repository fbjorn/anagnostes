package cc.fbjorn.anagnostes.opds

/** Book format, as far as the reader is concerned. */
enum class BookFormat(val label: String, val extension: String, val supported: Boolean) {
    EPUB("EPUB", "epub", true),
    FB2("FB2", "fb2", true),
    FB2_ZIP("FB2.ZIP", "fb2.zip", true),
    PDF("PDF", "pdf", false),
    MOBI("MOBI", "mobi", false),
    AZW3("AZW3", "azw3", false),
    DJVU("DJVU", "djvu", false),
    CBZ("CBZ", "cbz", false),
    CBR("CBR", "cbr", false),
    RTF("RTF", "rtf", false),
    TXT("TXT", "txt", false),
    DOCX("DOCX", "docx", false),
    HTML("HTML", "html", false),
    ZIP("ZIP", "zip", false),
    UNKNOWN("FILE", "bin", false),
}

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

    /** A media type for the format that other apps are likely to understand (for sharing). */
    fun mimeOf(format: BookFormat): String = canonicalMime[format] ?: "application/octet-stream"
}

package cc.fbjorn.anagnostes.formats

/** Book format, as far as the reader is concerned. */
enum class BookFormat(val label: String, val extension: String, val supported: Boolean) {
    EPUB("EPUB", "epub", true),
    // FB2 is recognised (catalog labels, detection) but not supported for now: the app focuses on EPUB.
    FB2("FB2", "fb2", false),
    FB2_ZIP("FB2.ZIP", "fb2.zip", false),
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

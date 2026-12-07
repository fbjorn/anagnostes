package cc.fbjorn.anagnostes.formats

/** Metadata embedded in a book file (EPUB OPF package / FB2 `<description>`). */
data class BookMetadata(
    val title: String? = null,
    val authors: List<String> = emptyList(),
    /** Annotation / description; HTML when [descriptionIsHtml]. */
    val description: String? = null,
    val descriptionIsHtml: Boolean = false,
    val language: String? = null,
    val publisher: String? = null,
    val date: String? = null,
    val subjects: List<String> = emptyList(),
    val series: String? = null,
    val seriesIndex: String? = null,
    val identifiers: List<String> = emptyList(),
    val cover: CoverImage? = null,
)

class CoverImage(val bytes: ByteArray, val mimeType: String?) {
    override fun toString() = "CoverImage(${bytes.size} bytes, $mimeType)"
}

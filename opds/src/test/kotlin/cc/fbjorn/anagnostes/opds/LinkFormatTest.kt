package cc.fbjorn.anagnostes.opds

import cc.fbjorn.anagnostes.formats.BookFormat
import org.junit.Assert.assertEquals
import org.junit.Test

class LinkFormatTest {
    private fun format(href: String, type: String? = null, title: String? = null, indirect: List<String> = emptyList()) =
        MimeTypes.formatOf(OpdsLink(href, Rel.ACQUISITION, type, title, indirectTypes = indirect))

    @Test
    fun `media type decides when it is specific`() {
        assertEquals(BookFormat.EPUB, format("https://x/b/1/epub", "application/epub+zip"))
        assertEquals(BookFormat.FB2_ZIP, format("https://x/b/1/fb2", "application/fb2+zip"))
        assertEquals(BookFormat.FB2, format("https://x/b/1", "application/x-fictionbook+xml"))
        assertEquals(BookFormat.MOBI, format("https://x/b/1/mobi", "application/x-mobipocket-ebook"))
    }

    @Test
    fun `zip download of an fb2 is fb2 zip`() {
        assertEquals(BookFormat.FB2_ZIP, format("https://x/get/Book.123.fb2.zip", "application/zip"))
        assertEquals(BookFormat.FB2_ZIP, format("https://x/b/123/fb2", "application/zip"))
        assertEquals(BookFormat.FB2_ZIP, format("https://x/b/123/fb2.zip?x=1", "application/zip"))
        assertEquals(BookFormat.FB2_ZIP, format("https://x/download/123", "application/zip", title = "Скачать fb2.zip"))
        assertEquals(BookFormat.FB2_ZIP, format("https://x/download/123", "application/zip", title = "FB2"))
        assertEquals(BookFormat.FB2_ZIP, format("https://x/download/123", "application/octet-stream", title = "fb2+zip"))
    }

    @Test
    fun `indirect acquisition uses the innermost type`() {
        assertEquals(BookFormat.FB2_ZIP, format("https://x/b/1", "application/zip", indirect = listOf("application/fb2+zip")))
    }

    @Test
    fun `vague zip stays zip`() {
        assertEquals(BookFormat.ZIP, format("https://x/download/123", "application/zip"))
        assertEquals(BookFormat.ZIP, format("https://x/b/123/rtf.zip", "application/zip"))
    }

    @Test
    fun `only readable formats are offered`() {
        val entry = OpdsEntry(
            id = "1", title = "Book", authors = emptyList(), updated = null, summary = null, content = null,
            categories = emptyList(), language = null, publisher = null, issued = null,
            links = listOf(
                OpdsLink("https://x/b/1/fb2", Rel.ACQUISITION, "application/zip"),
                OpdsLink("https://x/b/1/epub", Rel.ACQUISITION, "application/epub+zip"),
                OpdsLink("https://x/b/1/mobi", Rel.ACQUISITION, "application/x-mobipocket-ebook"),
                OpdsLink("https://x/b/1/pdf", Rel.ACQUISITION, "application/pdf"),
                OpdsLink("https://x/b/1/download", Rel.ACQUISITION, "application/zip"),
            ),
        )
        assertEquals(listOf("https://x/b/1/fb2", "https://x/b/1/epub"), entry.readableAcquisitionLinks.map { it.href })
    }
}

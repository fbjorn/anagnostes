package cc.fbjorn.anagnostes.opds

import cc.fbjorn.anagnostes.formats.BookFormat

import org.junit.Assert.assertEquals
import org.junit.Test

class OpenSearchTest {

    @Test
    fun `absolutizes relative template keeping placeholders`() {
        assertEquals(
            "https://lib.example.org/opds/search?searchTerms={searchTerms}",
            OpenSearch.absolutizeTemplate("/opds/search?searchTerms={searchTerms}", "https://lib.example.org/opds/root"),
        )
        assertEquals(
            "http://host:8083/opds/search/{searchTerms}",
            OpenSearch.absolutizeTemplate("search/{searchTerms}", "http://host:8083/opds/"),
        )
    }

    @Test
    fun `expands search terms with percent-encoding`() {
        assertEquals(
            "https://x.org/s?q=%D0%B2%D0%BE%D0%B9%D0%BD%D0%B0%20%D0%B8%20%D0%BC%D0%B8%D1%80&p=",
            OpenSearch.expand("https://x.org/s?q={searchTerms}&p={startPage?}", " война и мир "),
        )
    }

    @Test
    fun `fills required parameters with defaults`() {
        assertEquals(
            "https://x.org/s/a%2Bb?start=1&lang=*&count=",
            OpenSearch.expand("https://x.org/s/{searchTerms}?start={startPage}&lang={language}&count={count}", "a+b"),
        )
    }

    @Test
    fun `maps media types to formats`() {
        assertEquals(BookFormat.FB2_ZIP, MimeTypes.formatOf("application/fb2+zip"))
        assertEquals(BookFormat.EPUB, MimeTypes.formatOf("Application/EPUB+zip; charset=binary"))
        assertEquals(BookFormat.FB2, MimeTypes.formatOf("application/x-fictionbook+xml"))
        assertEquals(BookFormat.FB2_ZIP, MimeTypes.formatOfFileName("Tolstoy_Voina.12345.fb2.zip"))
        assertEquals(BookFormat.EPUB, MimeTypes.formatOfFileName("book.EPUB"))
        assertEquals(BookFormat.UNKNOWN, MimeTypes.formatOf(null))
    }
}

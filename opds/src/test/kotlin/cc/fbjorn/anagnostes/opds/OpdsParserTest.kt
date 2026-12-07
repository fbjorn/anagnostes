package cc.fbjorn.anagnostes.opds

import cc.fbjorn.anagnostes.formats.BookFormat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpdsParserTest {

    private fun fixture(name: String): ByteArray =
        requireNotNull(javaClass.classLoader!!.getResourceAsStream(name)) { "missing $name" }.readBytes()

    @Test
    fun `parses navigation feed and resolves links`() {
        val feed = OpdsParser.parseFeed(fixture("navigation.xml"), "https://lib.example.org/opds")

        assertEquals("Книжная полка", feed.title)
        assertEquals("https://lib.example.org/favicon.ico", feed.iconUrl)
        assertEquals("https://lib.example.org/opds", feed.startUrl)
        assertEquals(2, feed.entries.size)

        val news = feed.entries[0]
        assertFalse(news.isPublication)
        assertEquals("https://lib.example.org/opds/new/0/new", news.navigationLink?.href)
        assertEquals("Новые поступления за неделю", news.description?.value)

        val authors = feed.entries[1]
        assertEquals("https://lib.example.org/authors", authors.navigationLink?.href)
        assertEquals(1200, authors.navigationLink?.count)
    }

    @Test
    fun `prefers direct atom search template over opensearch description`() {
        val feed = OpdsParser.parseFeed(fixture("navigation.xml"), "https://lib.example.org/opds")
        assertEquals("https://lib.example.org/opds/search?searchTerms={searchTerms}", feed.searchLink?.href)
    }

    @Test
    fun `parses acquisition feed with books, facets and pagination`() {
        val feed = OpdsParser.parseFeed(fixture("acquisition.xml"), "https://lib.example.org/opds/search?searchTerms=x")

        assertEquals(42, feed.totalResults)
        assertEquals(20, feed.itemsPerPage)
        assertTrue(feed.nextPageUrl!!.startsWith("https://lib.example.org/opds/search?searchTerms=%D1%82"))

        val groups = feed.facetGroups
        assertEquals(listOf("Sort", "Language"), groups.map { it.title })
        assertTrue(groups[0].facets[0].activeFacet)
        assertEquals("https://lib.example.org/opds/search?sort=date", groups[0].facets[1].href)
        assertEquals(30, groups[1].facets[0].count)

        val book = feed.entries[0]
        assertTrue(book.isPublication)
        assertEquals("Война и мир", book.title)
        assertEquals("Лев Толстой, Translator Person", book.authorNames)
        assertEquals("https://lib.example.org/a/1", book.authors[0].uri)
        assertEquals(listOf("Классическая проза"), book.categories)
        assertEquals("ru", book.language)
        assertEquals("1869", book.issued)
        assertEquals("Эксмо", book.publisher)
        assertEquals("https://lib.example.org/i/12345/cover.jpg", book.coverUrl)
        assertEquals("https://lib.example.org/i/12345/thumb.jpg", book.thumbnailUrl)
        val description = book.description!!
        assertTrue(description.isHtml)
        assertEquals("<p>Роман-эпопея &amp; не только.</p>", description.value)

        val formats = book.acquisitionLinks.map { MimeTypes.formatOf(it.effectiveType) }
        assertEquals(listOf(BookFormat.FB2_ZIP, BookFormat.EPUB, BookFormat.MOBI), formats)
        assertEquals(listOf("Все книги автора"), book.relatedLinks.map { it.title })
    }

    @Test
    fun `parses xhtml content and indirect acquisition`() {
        val feed = OpdsParser.parseFeed(fixture("acquisition.xml"), "https://lib.example.org/")
        val book = feed.entries[1]
        assertEquals("<p>Happy families are <b>all alike</b> &amp; more.</p>", book.description!!.value)
        val buy = book.acquisitionLinks[1]
        assertEquals("http://opds-spec.org/acquisition/buy", buy.rel)
        assertEquals(listOf("application/vnd.adobe.adept+xml", "application/epub+zip"), buy.indirectTypes)
        assertEquals("application/epub+zip", buy.effectiveType)
        assertNull(book.coverUrl)
    }

    @Test
    fun `falls back to relaxed parsing for sloppy feeds`() {
        val feed = OpdsParser.parseFeed(fixture("sloppy.xml"), "http://192.168.1.10:8080/catalog/")
        assertTrue(feed.title.startsWith("Sloppy"))
        val book = feed.entries.single()
        assertEquals("en", book.language)
        assertEquals("http://192.168.1.10:8080/catalog/book%20one.fb2", book.acquisitionLinks.single().href)
        // Missing <id> falls back to the first link
        assertEquals(book.acquisitionLinks.single().href, book.id)
    }

    @Test(expected = NotOpdsException::class)
    fun `rejects html pages`() {
        OpdsParser.parseFeed(fixture("html.xml"), "https://lib.example.org/")
    }

    @Test(expected = OpdsParseException::class)
    fun `rejects garbage`() {
        OpdsParser.parseFeed("not xml at all".toByteArray(), "https://lib.example.org/")
    }

    @Test
    fun `parses opensearch description and picks opds template`() {
        val osd = OpdsParser.parseOpenSearch(fixture("opensearch.xml"), "https://lib.example.org/opds/opensearch.xml")
        assertEquals("Library", osd.shortName)
        assertEquals("https://lib.example.org/opds/search.xml?q={searchTerms}&start={startIndex?}&lang={language}", osd.bestTemplate)
    }
}

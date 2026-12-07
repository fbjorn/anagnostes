package cc.fbjorn.anagnostes.opds

import org.junit.Assert.assertEquals
import org.junit.Test

class EntryMergeTest {
    private fun entry(id: String, title: String = "Book", href: String = "https://x/$id") = OpdsEntry(
        id = id, title = title, authors = emptyList(), updated = null, summary = null, content = null,
        categories = emptyList(), language = null, publisher = null, issued = null,
        links = listOf(OpdsLink(href, Rel.ACQUISITION, "application/epub+zip")),
    )

    @Test
    fun `drops exact duplicates within a page`() {
        val merged = mergeEntries(emptyList(), listOf(entry("a"), entry("b"), entry("a")))
        assertEquals(listOf("a", "b"), merged.map { it.id })
    }

    @Test
    fun `suffixes different entries sharing an id`() {
        val merged = mergeEntries(emptyList(), listOf(entry("a", "One"), entry("a", "Two"), entry("a", "Three")))
        assertEquals(listOf("a", "a#2", "a#3"), merged.map { it.id })
        assertEquals(listOf("One", "Two", "Three"), merged.map { it.title })
    }

    @Test
    fun `dedupes against earlier pages, including suffixed entries`() {
        val page1 = mergeEntries(emptyList(), listOf(entry("a", "One"), entry("a", "Two")))
        val merged = mergeEntries(page1, listOf(entry("a", "Two"), entry("a", "One"), entry("a", "Four"), entry("c")))
        assertEquals(listOf("a", "a#2", "a#3", "c"), merged.map { it.id })
        assertEquals("Four", merged[2].title)
    }

    @Test
    fun `parser output has unique ids`() {
        val xml = """
            <feed xmlns="http://www.w3.org/2005/Atom"><title>t</title>
              <entry><id>tag:book:1</id><title>X</title><link rel="http://opds-spec.org/acquisition" href="/b/1" type="application/epub+zip"/></entry>
              <entry><id>tag:book:1</id><title>X</title><link rel="http://opds-spec.org/acquisition" href="/b/1" type="application/epub+zip"/></entry>
            </feed>
        """.trimIndent()
        val feed = OpdsParser.parseFeed(xml.toByteArray(), "https://x/")
        assertEquals(1, feed.entries.size)
    }
}

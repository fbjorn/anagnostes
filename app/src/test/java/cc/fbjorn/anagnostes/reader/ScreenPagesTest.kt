package cc.fbjorn.anagnostes.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenPagesTest {

    private val hrefs = listOf("cover.xhtml", "ch1.xhtml", "ch2.xhtml")

    // By bytes the heading is at 88.4% of 25 screens: the 23rd. It's really on the 22nd.
    private val scan = BookScan(
        headings = listOf(InlineHeading("ch1.xhtml", "6", progression = 0.8837)),
        anchors = listOf(TocAnchor("ch2.xhtml", "s2", progression = 0.5)),
    )

    @Test
    fun `headings and anchors are on the screen they were found on`() {
        val found = ScreenPages(listOf(1, 25, 10), headings = listOf(21), anchors = listOf(7)).locate(scan, hrefs)
        assertEquals(22, pageIndexAt(scan.headings[0].progression, 25))
        assertEquals(21, pageIndexAt(found.headings[0].progression, 25))
        assertEquals(7, pageIndexAt(found.anchors[0].progression, 10))
    }

    @Test
    fun `every screen of a resource maps back to itself`() {
        for (count in 1..300) for (screen in 0 until count) {
            val found = ScreenPages(listOf(1, count, 1), headings = listOf(screen)).locate(scan, hrefs)
            assertEquals(screen, pageIndexAt(found.headings[0].progression, count))
        }
    }

    @Test
    fun `what was not found keeps the guess`() {
        assertEquals(scan, ScreenPages(listOf(1, 25, 10), listOf(null), listOf(null)).locate(scan, hrefs))
        assertEquals(scan, ScreenPages(listOf(1, 25, 10)).locate(scan, hrefs))
    }
}

package cc.fbjorn.anagnostes.reader

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionHandleFixTest {

    private fun inject(html: String) = String(SelectionHandleFix.inject(html.toByteArray()))

    @Test
    fun `goes first in the head, before the book's styles`() {
        val out = inject("<html><head lang=\"ru\"><link href=\"a.css\"/></head><body><p>Привет</p></body></html>")
        assertTrue(out.startsWith("<html><head lang=\"ru\"><link\trel=\"stylesheet\""))
        assertTrue(out.endsWith("/><link href=\"a.css\"/></head><body><p>Привет</p></body></html>"))
    }

    @Test
    fun `a book without styles still looks like one to Readium`() {
        val out = inject("<html><head><title/></head><body><p>a</p></body></html>")
        assertFalse(out.contains("<link ") || out.contains(" style=") || out.contains("<style"))
    }

    @Test
    fun `other encodings keep their bytes`() {
        val body = "</head><body>Привет</body>".toByteArray(charset("windows-1251"))
        val out = SelectionHandleFix.inject("<head>".toByteArray() + body)
        assertArrayEquals(body, out.copyOfRange(out.size - body.size, out.size))
    }

    @Test
    fun `files without a head are left alone`() {
        for (html in listOf("<html><body><header>a</header></body></html>", "<html><head/><body/></html>")) {
            assertEquals(html, inject(html))
        }
    }
}

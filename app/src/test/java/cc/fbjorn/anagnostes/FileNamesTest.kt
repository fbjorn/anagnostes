package cc.fbjorn.anagnostes

import cc.fbjorn.anagnostes.download.FileNames
import cc.fbjorn.anagnostes.formats.BookFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FileNamesTest {

    @Test
    fun `parses content disposition variants`() {
        assertEquals("Tolstoy_Voina.12345.fb2.zip", FileNames.fromContentDisposition("""attachment; filename="Tolstoy_Voina.12345.fb2.zip""""))
        assertEquals("book.epub", FileNames.fromContentDisposition("attachment; filename=book.epub"))
        assertEquals("Война и мир.epub", FileNames.fromContentDisposition("attachment; filename=\"fallback.epub\"; filename*=UTF-8''%D0%92%D0%BE%D0%B9%D0%BD%D0%B0%20%D0%B8%20%D0%BC%D0%B8%D1%80.epub"))
        assertNull(FileNames.fromContentDisposition("inline"))
        assertNull(FileNames.fromContentDisposition(null))
    }

    @Test
    fun `detects format, preferring the server file name`() {
        // Flibusta-style: declared fb2+zip, served as application/zip with a .fb2.zip name
        assertEquals(BookFormat.FB2_ZIP, FileNames.detectFormat("a.fb2.zip", "application/fb2+zip", "application/zip", "https://x/b/1/fb2"))
        // No Content-Disposition: declared type wins over generic octet-stream
        assertEquals(BookFormat.EPUB, FileNames.detectFormat(null, "application/epub+zip", "application/octet-stream", "https://x/get/1"))
        // Nothing declared: response type, then URL
        assertEquals(BookFormat.FB2, FileNames.detectFormat(null, null, "application/x-fictionbook+xml", "https://x/1"))
        assertEquals(BookFormat.EPUB, FileNames.detectFormat(null, null, "application/octet-stream", "https://x/files/book.epub?token=1"))
        // A login page
        assertEquals(BookFormat.HTML, FileNames.detectFormat(null, null, "text/html; charset=utf-8", "https://x/login"))
    }

    @Test
    fun `builds safe readable names`() {
        assertEquals("Лев Толстой - Война и мир", FileNames.bookBaseName("Лев Толстой, Translator", "Война и мир"))
        assertEquals("A_B - What_ A_B", FileNames.bookBaseName("A/B", "What? A:B"))
        assertEquals("book", FileNames.bookBaseName("", "  "))
    }
}

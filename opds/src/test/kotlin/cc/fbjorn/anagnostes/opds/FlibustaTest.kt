package cc.fbjorn.anagnostes.opds

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FlibustaTest {
    @Test
    fun `searches books and authors directly`() {
        val search = Flibusta.typedSearch("https://flibusta.is/opds")!!
        assertEquals(
            "https://flibusta.is/opds/search?searchType=books&searchTerm=%D0%BB%D0%B5%D0%BC%20%26",
            OpenSearch.expand(search.booksTemplate, " лем & "),
        )
        assertEquals(
            "https://flibusta.is/opds/search?searchType=authors&searchTerm=lem",
            OpenSearch.expand(search.authorsTemplate, "lem"),
        )
    }

    @Test
    fun `recognizes the host only`() {
        assertNotNull(Flibusta.typedSearch("http://flibusta/opds"))
        assertNotNull(Flibusta.typedSearch("http://www.Flibusta.net:8080/opds/"))
        assertNull(Flibusta.typedSearch("https://notflibusta.org/opds"))
        assertNull(Flibusta.typedSearch("https://lib.example.org/flibusta/opds"))
        assertNull(Flibusta.typedSearch("not a url"))
    }
}

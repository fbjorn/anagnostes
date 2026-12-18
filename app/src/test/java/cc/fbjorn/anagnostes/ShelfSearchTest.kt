package cc.fbjorn.anagnostes

import cc.fbjorn.anagnostes.data.matchesShelfQuery
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShelfSearchTest {
    private fun matches(query: String) = matchesShelfQuery("Война и мир", "Лев Толстой", query)

    @Test fun blankQueryMatchesEverything() {
        assertTrue(matches(""))
        assertTrue(matches("   "))
    }

    @Test fun matchesTitleOrAuthorIgnoringCase() {
        assertTrue(matches("ВОЙНА"))
        assertTrue(matches("толст"))
    }

    @Test fun everyWordMustMatchSomewhere() {
        assertTrue(matches("толстой  мир"))
        assertFalse(matches("толстой мастер"))
    }

    @Test fun yoMatchesYe() {
        assertTrue(matchesShelfQuery("Ёжик в тумане", "Козлов", "ежик"))
        assertTrue(matchesShelfQuery("Ежик в тумане", "Козлов", "ёжик"))
    }

    @Test fun latinCaseInsensitive() {
        assertTrue(matchesShelfQuery("The Hobbit", "J. R. R. Tolkien", "tolkien HOBBIT"))
    }
}

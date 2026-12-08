package cc.fbjorn.anagnostes.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InlineHeadingsTest {

    private fun scan(body: String) = scanAll(body).headings

    private fun scanAll(body: String, anchorIds: Set<String> = emptySet()) = InlineHeadings.scanResource(
        "OEBPS/ch1.xhtml",
        """<?xml version="1.0" encoding="utf-8"?>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title/><link rel="stylesheet" href="style.css" type="text/css"/></head>
<body>$body</body></html>""".toByteArray(),
        anchorIds,
    )

    @Test
    fun `finds fb2 subtitles with text around them`() {
        val found = scan(
            """<div class="title"><p>Глава первая</p></div>
<p class="subtitle">1</p><p>Начало текста.</p>
<p class="subtitle" id="s2">2</p><p>Продолжение.</p>""",
        )
        assertEquals(listOf("1", "2"), found.map { it.title })
        assertFalse(found[0].atStart)
        assertTrue(found[0].before.contains("Глава первая"))
        assertEquals("1", found[0].highlight)
        assertTrue(found[0].after.startsWith("Начало"))
        assertNull(found[0].id)
        assertEquals("s2", found[1].id)
        assertTrue(found[0].progression < found[1].progression)
        assertTrue(found[1].progression in 0.0..1.0)
    }

    @Test
    fun `marks the chapter title at the start and skips notes and empty or long ones`() {
        val found = scan(
            """<h2>Глава 1</h2><p>Текст.</p>
<aside epub:type="footnote"><p class="subtitle">Примечание</p></aside>
<p class="subtitle">* * *</p>
<p class="subtitle">${"очень длинный ".repeat(20)}</p>
<div class="subtitle"><h3>Часть</h3></div>""",
        )
        assertEquals(listOf("Глава 1", "Часть"), found.map { it.title })
        assertTrue(found[0].atStart)
        assertFalse(found[1].atStart)
    }

    @Test
    fun `progression counts bytes, not characters`() {
        // Cyrillic is two bytes per letter in UTF-8: the subtitle sits past the middle by bytes.
        val found = scan("<p>${"я".repeat(500)}</p><p class=\"subtitle\">1</p><p>${"a".repeat(200)}</p>")
        assertTrue(found.single().progression > 0.6)
    }

    @Test
    fun `finds where the toc's anchors are`() {
        val found = scanAll(
            "<h2 id=\"c1\">Глава</h2><p>${"текст ".repeat(100)}</p><h3 id=\"s2\">Раздел</h3><p>${"x".repeat(100)}</p>",
            anchorIds = setOf("c1", "s2", "missing"),
        )
        assertEquals(listOf("c1", "s2"), found.anchors.map { it.id })
        assertTrue(found.anchors[0].progression < found.anchors[1].progression)
        assertTrue(found.anchors[1].progression > 0.5)
    }

    @Test
    fun `round-trips through json`() {
        val found = scanAll("<p>a</p><p class=\"subtitle\" id=\"x\">1</p>", anchorIds = setOf("x"))
        assertEquals(1, found.anchors.size)
        assertEquals(found, InlineHeadings.decode(InlineHeadings.encode(found)))
    }
}

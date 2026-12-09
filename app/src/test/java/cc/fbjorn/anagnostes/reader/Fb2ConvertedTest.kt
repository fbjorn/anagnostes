package cc.fbjorn.anagnostes.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The reader's own features on books converted from FB2 by `Fb2Epub`. The files below are its
 * output, as `Fb2EpubTest` checks it (the converter can't run here: Android's stub XmlPullParser).
 */
class Fb2ConvertedTest {

    private fun xhtml(title: String, body: String) = """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE html>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" lang="ru" xml:lang="ru">
<head>
<title>$title</title>
<link rel="stylesheet" type="text/css" href="style.css"/>
</head>
<body>
$body
</body>
</html>
""".toByteArray()

    private val chapter = xhtml(
        "Глава 1",
        """<h1 id="ch1">Глава 1</h1>
<p>Текст<a href="notes0.xhtml#n1" epub:type="noteref" class="noteref">1</a>.</p>
<p class="subtitle">I</p>
<p>Первая часть.</p>
<p class="subtitle">II</p>
<p>Вторая часть.</p>""",
    )

    private val notes = xhtml(
        "Примечания",
        """<h1>Примечания</h1>
<aside epub:type="footnote" class="note" id="n1">
<p class="note-title"><strong>1</strong></p>
<p>Текст <em>сноски</em>.</p>
</aside>""",
    )

    @Test
    fun `subtitles are found as sub-chapters, the chapter title is at the start`() {
        val found = InlineHeadings.scanResource("OEBPS/part0000.xhtml", chapter).headings
        assertEquals(listOf("Глава 1", "I", "II"), found.map { it.title })
        assertTrue(found[0].atStart)
        assertTrue(found[1].progression < found[2].progression)
    }

    @Test
    fun `notes open in the sheet and the notes page has no sub-chapters`() {
        val html = Footnotes.noteHtml(notes, "n1")
        assertNotNull(html)
        assertTrue(html!!, html.contains("Текст <em>сноски</em>"))
        assertNull(Footnotes.noteHtml(notes, "missing"))
        val headings = InlineHeadings.scanResource("OEBPS/notes0.xhtml", notes).headings
        assertEquals(listOf("Примечания"), headings.map { it.title })
    }
}

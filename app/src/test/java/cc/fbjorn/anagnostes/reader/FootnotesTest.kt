package cc.fbjorn.anagnostes.reader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FootnotesTest {

    private fun doc(body: String) = """<?xml version="1.0" encoding="UTF-8"?>
<html xmlns="http://www.w3.org/1999/xhtml"><head><title/></head>
<body>$body</body></html>""".toByteArray()

    @Test
    fun `fb2 notes wrapped in a span with blocks inside`() {
        val notes = doc(
            """<div class="title1"><p>Примечания</p></div>
<span id="n1"><div class="title"><p>1</p></div><p>Первое примечание.</p></span>
<span id="n2"><div class="title"><p>2</p></div><p>Второе примечание.</p></span>""",
        )
        val note = Footnotes.noteHtml(notes, "n1")
        assertNotNull(note)
        assertTrue(note!!.contains("Первое примечание."))
        assertFalse(note.contains("Второе"))
    }

    @Test
    fun `anchor inside a paragraph takes the paragraph`() {
        val note = Footnotes.noteHtml(doc("""<p><a id="n1"></a>Текст примечания.</p><p>Другое.</p>"""), "n1")
        assertTrue(note!!.contains("Текст примечания."))
        assertFalse(note.contains("Другое"))
    }

    @Test
    fun `self-closing tags don't swallow the document`() {
        // <title/> would make the HTML parser read the whole file as the title's text.
        val note = Footnotes.noteHtml(doc("""<p><a id="n1"/>Текст примечания.</p><p>Другое.</p>"""), "n1")
        assertTrue(note!!.contains("Текст примечания."))
        assertFalse(note.contains("Другое"))
    }

    @Test
    fun `headings are followed, not shown as notes`() {
        assertNull(Footnotes.noteHtml(doc("""<h2 id="ch3">Глава 3</h2><p>Текст.</p>"""), "ch3"))
    }
}

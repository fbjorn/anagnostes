package cc.fbjorn.anagnostes.formats

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory

class Fb2EpubTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10, 0, 0, 0, 0)

    private fun fb2(encoding: String = "UTF-8"): ByteArray {
        val image = Base64.getMimeEncoder().encodeToString(png)
        return """<?xml version="1.0" encoding="$encoding"?>
            <FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0" xmlns:l="http://www.w3.org/1999/xlink">
              <description>
                <title-info>
                  <author><first-name>Лев</first-name><last-name>Толстой</last-name></author>
                  <book-title>Война и мир</book-title>
                  <coverpage><image l:href="#cover.png"/></coverpage>
                  <lang>ru</lang>
                </title-info>
                <document-info><id>abc-123</id></document-info>
              </description>
              <body>
                <title><p>Лев Толстой</p><p>Война и мир</p></title>
                <epigraph><p>Эпиграф</p><text-author>Автор</text-author></epigraph>
                <section id="part1">
                  <title><p>Том первый</p></title>
                  <section id="ch1">
                    <title><p>Глава 1</p><p>Салон</p></title>
                    <p>— Eh bien, mon prince<a l:href="#n1" type="note">[1]</a>.&nbsp;Текст &amp; <emphasis>курсив</emphasis>.</p>
                    <subtitle>I</subtitle>
                    <p>Первая часть главы.${"\u0001"}</p>
                    <subtitle>II</subtitle>
                    <p>Вторая часть главы <a l:href="#ch2">ссылка</a>.</p>
                    <image l:href="#pic.png"/>
                    <poem><title><p>Стихи</p></title><stanza><v>Строка один</v><v>Строка два</v></stanza></poem>
                  </section>
                  <section id="ch2">
                    <title><p>Глава 2</p></title>
                    <section><title><p>Глубокий раздел</p></title><p>Глубоко.</p></section>
                    <p>После раздела<a l:href="#n2">2</a> и<a l:href="n1">*</a>.</p>
                  </section>
                </section>
                <section><p>Без заголовка, но верхний уровень.</p></section>
              </body>
              <body name="notes">
                <title><p>Примечания</p></title>
                <section id="n1"><title><p>1</p></title><p>Ну что, князь (франц.).</p></section>
                <section id="n2"><title><p>2</p></title><p>Вторая сноска.</p></section>
              </body>
              <binary id="cover.png" content-type="image/png">$image</binary>
              <binary id="pic.png" content-type="image/png">$image</binary>
            </FictionBook>""".trimIndent().toByteArray(charset(encoding))
    }

    private fun convert(bytes: ByteArray): Map<String, ByteArray> {
        val out = ByteArrayOutputStream()
        Fb2Epub.convert(ByteArrayInputStream(bytes), out)
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            var e: ZipEntry? = zip.nextEntry
            while (e != null) {
                entries[e.name] = zip.readBytes()
                e = zip.nextEntry
            }
        }
        return entries
    }

    private fun text(files: Map<String, ByteArray>, name: String) = String(files.getValue("OEBPS/$name"), Charsets.UTF_8)

    @Test
    fun `writes a well-formed EPUB with chapters, notes and images`() {
        val files = convert(fb2("windows-1251"))
        assertEquals("mimetype", files.keys.first())
        assertEquals("application/epub+zip", String(files.getValue("mimetype")))

        // Every XML file parses as XML (the reader's WebView would show an error page otherwise).
        val builder = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder()
        for ((name, bytes) in files) {
            if (name.endsWith(".xhtml") || name.endsWith(".opf") || name.endsWith(".xml")) builder.parse(ByteArrayInputStream(bytes))
        }

        val opf = text(files, "content.opf")
        val spine = Regex("idref=\"([^\"]+)\"").findAll(opf.substringAfter("<spine>")).map { it.groupValues[1] }.toList()
        // Cover, title page, volume, two chapters, the untitled top-level section, notes.
        assertEquals(listOf("cover-page", "i-part0000_xhtml", "i-part0001_xhtml", "i-part0002_xhtml", "i-part0003_xhtml", "i-part0004_xhtml", "i-notes0_xhtml"), spine)
        assertTrue(opf.contains("properties=\"cover-image\""))
        assertTrue(opf.contains("<dc:language>ru</dc:language>"))
        assertTrue(opf.contains("urn:fb2:abc-123"))
        assertArrayEquals(png, files.getValue("OEBPS/images/cover.png"))
        assertArrayEquals(png, files.getValue("OEBPS/images/pic.png"))

        val ch1 = text(files, "part0002.xhtml")
        assertTrue(ch1, ch1.contains("<h2 id=\"ch1\">Глава 1<br/>Салон</h2>"))
        assertTrue(ch1.contains("<p class=\"subtitle\">I</p>"))
        assertTrue(ch1.contains("<a href=\"notes0.xhtml#n1\" epub:type=\"noteref\" class=\"noteref\">[1]</a>"))
        assertTrue(ch1.contains("<a href=\"part0003.xhtml#ch2\">ссылка</a>"))
        assertTrue(ch1.contains(" Текст &amp; <em>курсив</em>"))
        assertTrue(ch1.contains("<img src=\"images/pic.png\""))
        assertTrue(ch1.contains("<p class=\"v\">Строка один</p>"))
        assertFalse(ch1.contains("\u0001"))
        assertFalse(ch1.contains("<title/>"))

        // A link without type="note" to the notes body is a note too.
        assertTrue(text(files, "part0003.xhtml").contains("epub:type=\"noteref\" class=\"noteref\">2</a>"))
        // So is a link to a note's id without the "#".
        assertTrue(text(files, "part0003.xhtml").contains("<a href=\"notes0.xhtml#n1\" epub:type=\"noteref\" class=\"noteref\">*</a>"))

        val notes = text(files, "notes0.xhtml")
        assertTrue(notes.contains("<h1>Примечания</h1>"))
        assertTrue(notes.contains("<aside epub:type=\"footnote\" class=\"note\" id=\"n1\">"))
        assertTrue(notes.contains("<p class=\"note-title\"><strong>1</strong></p>"))

        val nav = text(files, "nav.xhtml")
        val titles = Regex(">([^<>]+)</a>").findAll(nav).map { it.groupValues[1] }.toList()
        assertEquals(listOf("Том первый", "Глава 1. Салон", "Глава 2", "Глубокий раздел", "Примечания"), titles)
        assertTrue(nav.contains("href=\"part0003.xhtml#toc-1\""))
        assertTrue(text(files, "part0003.xhtml").contains("<div class=\"section\" id=\"toc-1\">\n<h3>Глубокий раздел</h3>"))
    }

    @Test
    fun `plain fb2 and fb2 zip files give the same book`() {
        val plain = tmp.newFile("book.fb2").apply { writeBytes(fb2("windows-1251")) }
        val zipped = tmp.newFile("book.fb2.zip")
        ZipOutputStream(zipped.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("Tolstoy.fb2"))
            zip.write(plain.readBytes())
            zip.closeEntry()
        }
        assertEquals(BookFormat.FB2, BookFiles.detect(plain))
        assertEquals(BookFormat.FB2_ZIP, BookFiles.detect(zipped))
        val fromPlain = tmp.newFile("a.epub").also { Fb2Epub.convert(plain, BookFormat.FB2, it) }
        val fromZip = tmp.newFile("b.epub").also { Fb2Epub.convert(zipped, BookFormat.FB2_ZIP, it) }
        assertTrue(fromPlain.length() > 0)
        assertArrayEquals(fromPlain.readBytes(), fromZip.readBytes())
    }

    @Test
    fun `same input gives the same output`() {
        val a = convert(fb2())
        val b = convert(fb2())
        assertEquals(a.keys, b.keys)
        for (k in a.keys) assertArrayEquals(k, a.getValue(k), b.getValue(k))
    }

    @Test
    fun `cuts a long book without sections into several files`() {
        val paragraphs = (1..4000).joinToString("") { "<p>Абзац номер $it, в котором довольно много слов для объёма.</p>" }
        val book = """<?xml version="1.0" encoding="UTF-8"?>
            <FictionBook><description><title-info><book-title>Длинная</book-title></title-info></description>
            <body><section>$paragraphs</section></body></FictionBook>""".toByteArray()
        val files = convert(book)
        val parts = files.keys.filter { it.startsWith("OEBPS/part") }
        assertTrue(parts.toString(), parts.size > 1)
        // Nothing lost between the files.
        val all = parts.joinToString("") { String(files.getValue(it)) }
        assertEquals(4000, Regex("<p>Абзац номер").findAll(all).count())
    }
}

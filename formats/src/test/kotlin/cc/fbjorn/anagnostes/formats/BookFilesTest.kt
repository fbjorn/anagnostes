package cc.fbjorn.anagnostes.formats

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BookFilesTest {
    @get:Rule val tmp = TemporaryFolder()

    private val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 1, 2, 3, 4)

    private fun zip(name: String, entries: List<Pair<String, ByteArray>>): File {
        val file = tmp.newFile(name)
        ZipOutputStream(file.outputStream()).use { out ->
            entries.forEachIndexed { i, (path, data) ->
                val entry = ZipEntry(path)
                if (i == 0 && path == "mimetype") {
                    entry.method = ZipEntry.STORED
                    entry.size = data.size.toLong()
                    entry.crc = CRC32().apply { update(data) }.value
                }
                out.putNextEntry(entry)
                out.write(data)
                out.closeEntry()
            }
        }
        return file
    }

    private val container = """<?xml version="1.0"?>
        <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
          <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
        </container>""".toByteArray()

    @Test
    fun `reads epub2 metadata with calibre series and meta cover`() {
        val opf = """<?xml version="1.0" encoding="UTF-8"?>
            <package xmlns="http://www.idpf.org/2007/opf" version="2.0" unique-identifier="uid">
              <metadata xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:opf="http://www.idpf.org/2007/opf">
                <dc:title>Anna Karenina</dc:title>
                <dc:creator opf:role="aut" opf:file-as="Tolstoy, Leo">Leo Tolstoy</dc:creator>
                <dc:creator opf:role="trl">Constance Garnett</dc:creator>
                <dc:description>&lt;p&gt;Happy families are all alike.&lt;/p&gt;</dc:description>
                <dc:language>en</dc:language>
                <dc:publisher>Penguin</dc:publisher>
                <dc:date opf:event="publication">1878-01-01</dc:date>
                <dc:subject>Fiction</dc:subject>
                <dc:subject>Classics</dc:subject>
                <dc:identifier id="uid">urn:isbn:9780143035008</dc:identifier>
                <meta name="calibre:series" content="Russian classics"/>
                <meta name="calibre:series_index" content="2.0"/>
                <meta name="cover" content="cover-img"/>
              </metadata>
              <manifest>
                <item id="cover-img" href="images/My%20Cover.png" media-type="image/png"/>
                <item id="ch1" href="text/ch1.xhtml" media-type="application/xhtml+xml"/>
              </manifest>
            </package>""".toByteArray()
        val file = zip(
            "book.epub",
            listOf(
                "mimetype" to "application/epub+zip".toByteArray(),
                "META-INF/container.xml" to container,
                "OEBPS/content.opf" to opf,
                "OEBPS/images/My Cover.png" to png,
            ),
        )
        assertEquals(BookFormat.EPUB, BookFiles.detect(file))
        val meta = BookFiles.readMetadata(file, BookFormat.EPUB)!!
        assertEquals("Anna Karenina", meta.title)
        assertEquals(listOf("Leo Tolstoy"), meta.authors)
        assertEquals("<p>Happy families are all alike.</p>", meta.description)
        assertTrue(meta.descriptionIsHtml)
        assertEquals("en", meta.language)
        assertEquals("Penguin", meta.publisher)
        assertEquals("1878-01-01", meta.date)
        assertEquals(listOf("Fiction", "Classics"), meta.subjects)
        assertEquals("Russian classics", meta.series)
        assertEquals("2", meta.seriesIndex)
        assertArrayEquals(png, meta.cover!!.bytes)
        assertEquals("image/png", meta.cover!!.mimeType)
    }

    @Test
    fun `reads epub3 metadata with refined roles, collection and cover-image`() {
        val opf = """<?xml version="1.0" encoding="UTF-8"?>
            <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
              <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:title id="t">Dune</dc:title>
                <dc:creator id="c1">Frank Herbert</dc:creator>
                <meta refines="#c1" property="role" scheme="marc:relators">aut</meta>
                <dc:creator id="c2">Some Illustrator</dc:creator>
                <meta refines="#c2" property="role" scheme="marc:relators">ill</meta>
                <dc:description>Plain text description</dc:description>
                <meta property="belongs-to-collection" id="coll">Dune Chronicles</meta>
                <meta refines="#coll" property="group-position">1</meta>
              </metadata>
              <manifest>
                <item id="img" href="../cover.png" media-type="image/png" properties="cover-image"/>
              </manifest>
            </package>""".toByteArray()
        val file = zip(
            "dune.bin",
            listOf(
                "mimetype" to "application/epub+zip".toByteArray(),
                "META-INF/container.xml" to container,
                "OEBPS/content.opf" to opf,
                "cover.png" to png,
            ),
        )
        assertEquals(BookFormat.EPUB, BookFiles.detect(file))
        val meta = BookFiles.readMetadata(file, BookFormat.EPUB)!!
        assertEquals("Dune", meta.title)
        assertEquals(listOf("Frank Herbert"), meta.authors)
        assertEquals("Plain text description", meta.description)
        assertEquals(false, meta.descriptionIsHtml)
        assertEquals("Dune Chronicles", meta.series)
        assertEquals("1", meta.seriesIndex)
        assertArrayEquals(png, meta.cover!!.bytes)
    }

    private fun fb2(encoding: String = "UTF-8", withCover: Boolean = true): ByteArray {
        val cover = Base64.getMimeEncoder().encodeToString(png)
        return """<?xml version="1.0" encoding="$encoding"?>
            <FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0" xmlns:l="http://www.w3.org/1999/xlink">
              <description>
                <title-info>
                  <genre>prose_classic</genre>
                  <author><first-name>Лев</first-name><middle-name>Николаевич</middle-name><last-name>Толстой</last-name></author>
                  <author><nickname>anon</nickname></author>
                  <book-title>Война и мир</book-title>
                  <annotation><p>Роман-<emphasis>эпопея</emphasis> &amp; не только.</p><empty-line/><p>Том 1</p></annotation>
                  <date value="1869-01-01">1869</date>
                  ${if (withCover) "<coverpage><image l:href=\"#cover.png\"/></coverpage>" else ""}
                  <lang>ru</lang>
                  <sequence name="Война и мир" number="1"/>
                </title-info>
                <publish-info><publisher>Эксмо</publisher><year>2010</year><isbn>978-5-699</isbn></publish-info>
              </description>
              <body><section><p>Eh bien, mon prince.</p></section></body>
              <binary id="other.jpg" content-type="image/jpeg">AAAA</binary>
              <binary id="cover.png" content-type="image/png">$cover</binary>
            </FictionBook>""".trimIndent().toByteArray(charset(encoding))
    }

    @Test
    fun `reads fb2 in windows-1251 with cover binary`() {
        val file = tmp.newFile("book.fb2").apply { writeBytes(fb2("windows-1251")) }
        assertEquals(BookFormat.FB2, BookFiles.detect(file))
        val meta = BookFiles.readMetadata(file, BookFormat.FB2)!!
        assertEquals("Война и мир", meta.title)
        assertEquals(listOf("Лев Николаевич Толстой", "anon"), meta.authors)
        assertEquals("<p>Роман-<i>эпопея</i> &amp; не только.</p><br><p>Том 1</p>", meta.description)
        assertTrue(meta.descriptionIsHtml)
        assertEquals("ru", meta.language)
        assertEquals("1869-01-01", meta.date)
        assertEquals("Эксмо", meta.publisher)
        assertEquals(listOf("prose_classic"), meta.subjects)
        assertEquals("Война и мир", meta.series)
        assertEquals("1", meta.seriesIndex)
        assertEquals(listOf("978-5-699"), meta.identifiers)
        assertArrayEquals(png, meta.cover!!.bytes)
        assertEquals("image/png", meta.cover!!.mimeType)
    }

    @Test
    fun `reads zipped fb2`() {
        val file = zip("book.fb2.zip", listOf("Tolstoy.Voina_i_mir.fb2" to fb2(withCover = false)))
        assertEquals(BookFormat.FB2_ZIP, BookFiles.detect(file))
        val meta = BookFiles.readMetadata(file, BookFormat.FB2_ZIP)!!
        assertEquals("Война и мир", meta.title)
        assertNull(meta.cover)
    }

    @Test
    fun `rejects other files`() {
        assertEquals(BookFormat.PDF, BookFiles.detect(tmp.newFile("a").apply { writeText("%PDF-1.7 ...") }))
        assertEquals(BookFormat.UNKNOWN, BookFiles.detect(tmp.newFile("b").apply { writeText("<html><body>hi</body></html>") }))
        assertEquals(BookFormat.ZIP, BookFiles.detect(zip("c.zip", listOf("readme.txt" to "hi".toByteArray()))))
        assertNull(BookFiles.readMetadata(tmp.newFile("d").apply { writeText("garbage") }, BookFormat.FB2))
    }
}

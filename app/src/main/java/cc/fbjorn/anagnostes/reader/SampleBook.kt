package cc.fbjorn.anagnostes.reader

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * A short made-up chapter, as an EPUB, that the reading settings preview (Settings tab) shows
 * through the same Readium navigator as real books, so fonts, margins and hyphenation look the same.
 */
object SampleBook {
    /** Bump when the text or markup changes, so the cached file is written again. */
    private const val VERSION = 1

    suspend fun file(context: Context): File = withContext(Dispatchers.IO) {
        val ru = Locale.getDefault().language == "ru"
        val lang = if (ru) "ru" else "en"
        val target = File(context.cacheDir, "sample-book/sample-$lang-v$VERSION.epub")
        if (target.isFile && target.length() > 0) return@withContext target
        target.parentFile?.apply { deleteRecursively(); mkdirs() }
        val temp = File(target.path + ".part")
        write(temp, lang, if (ru) RU else EN)
        temp.renameTo(target)
        target
    }

    private class Text(val title: String, val heading: String, val paragraphs: List<String>)

    private fun write(file: File, lang: String, text: Text) {
        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            // The mimetype entry comes first and uncompressed, as EPUB requires.
            val mimetype = "application/epub+zip".toByteArray()
            zip.putNextEntry(ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mimetype.size.toLong()
                crc = CRC32().apply { update(mimetype) }.value
            })
            zip.write(mimetype)
            fun add(name: String, content: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
            }
            add(
                "META-INF/container.xml",
                """<?xml version="1.0" encoding="UTF-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
</container>""",
            )
            add(
                "OEBPS/content.opf",
                """<?xml version="1.0" encoding="UTF-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id" xml:lang="$lang">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:identifier id="id">anagnostes-sample-$lang</dc:identifier>
    <dc:title>${text.title}</dc:title>
    <dc:language>$lang</dc:language>
    <meta property="dcterms:modified">2026-01-01T00:00:00Z</meta>
  </metadata>
  <manifest>
    <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
    <item id="chapter" href="chapter.xhtml" media-type="application/xhtml+xml"/>
  </manifest>
  <spine><itemref idref="chapter"/></spine>
</package>""",
            )
            add(
                "OEBPS/nav.xhtml",
                """<?xml version="1.0" encoding="UTF-8"?>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" lang="$lang" xml:lang="$lang">
<head><title>${text.title}</title></head>
<body><nav epub:type="toc"><ol><li><a href="chapter.xhtml">${text.heading}</a></li></ol></nav></body>
</html>""",
            )
            add(
                "OEBPS/chapter.xhtml",
                """<?xml version="1.0" encoding="UTF-8"?>
<html xmlns="http://www.w3.org/1999/xhtml" lang="$lang" xml:lang="$lang">
<head><title>${text.heading}</title></head>
<body>
<h2>${text.heading}</h2>
${text.paragraphs.joinToString("\n") { "<p>$it</p>" }}
</body>
</html>""",
            )
        }
    }

    private val RU = Text(
        title = "Образец текста",
        heading = "Глава первая",
        paragraphs = listOf(
            "Утро выдалось тихим. Над рекой ещё держался туман, и мост казался нарисованным на мокрой бумаге: перила проступали по одному, будто кто-то медленно вспоминал, как они выглядят.",
            "Анна шла к библиотеке короткой дорогой — мимо закрытой пекарни, через двор с качелями, вдоль длинного забора, на котором кто-то давно написал мелом <i>«не забудь»</i>. Она так и не узнала, кому адресована надпись, и каждый раз немного надеялась, что ей.",
            "В читальном зале пахло пылью и яблоками. Смотритель кивнул, не поднимая глаз от каталога, и Анна заняла своё место у окна. Отсюда было видно, как туман уходит вверх по склону, открывая крыши, трубы и неожиданно яркий жёлтый флюгер.",
            "— Опять за той же книгой? — спросил смотритель, когда она вернулась с полки.",
            "— За той же, — улыбнулась она. — Каждый раз она немного другая.",
            "Он хмыкнул, но спорить не стал. Он и сам знал, что хорошие книги меняются вместе с читателем: в двадцать лет в них видишь приключения, в сорок — ошибки, а в семьдесят — людей, которых когда-то любил.",
            "К полудню солнце добралось до подоконника. Анна перевернула страницу, потом ещё одну, и город за стеклом постепенно стал таким же далёким и негромким, как шум воды под мостом.",
        ),
    )

    private val EN = Text(
        title = "Sample text",
        heading = "Chapter One",
        paragraphs = listOf(
            "The morning was quiet. Mist still hung over the river, and the bridge looked as if it had been painted on wet paper: the railings appeared one at a time, as though someone were slowly remembering what they looked like.",
            "Anna took the short way to the library — past the closed bakery, across the yard with the swings, along the long fence where someone had once chalked <i>“don’t forget”</i>. She never found out who the words were meant for, and every time she secretly hoped they were meant for her.",
            "The reading room smelled of dust and apples. The keeper nodded without looking up from the catalogue, and Anna took her usual seat by the window. From there she could watch the mist climb the hill, uncovering roofs, chimneys and an unexpectedly bright yellow weather vane.",
            "“The same book again?” the keeper asked when she came back from the shelves.",
            "“The same one,” she smiled. “It’s a little different every time.”",
            "He grunted but didn’t argue. He knew it too: good books change along with their readers. At twenty you see adventures in them, at forty mistakes, and at seventy the people you once loved.",
            "By noon the sun had reached the windowsill. Anna turned a page, then another, and the town beyond the glass grew as distant and soft as the sound of water under the bridge.",
        ),
    )
}

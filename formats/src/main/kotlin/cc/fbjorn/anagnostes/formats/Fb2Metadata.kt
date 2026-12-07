package cc.fbjorn.anagnostes.formats

import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.util.Base64

/**
 * Reads `<description>` of a FictionBook 2 file: title-info (title, authors, genres, annotation,
 * language, series, cover reference) and publish-info. The cover itself is a base64 `<binary>`
 * at the end of the file, referenced from `<coverpage><image l:href="#id"/>`.
 */
object Fb2Metadata {

    fun read(input: InputStream): BookMetadata {
        val parser = Xml.parser(input)
        if (!parser.moveToRoot() || parser.localName() != "FictionBook") throw FormatException("Not a FictionBook file")
        var meta = BookMetadata()
        var coverId: String? = null
        var publisherInfo = BookMetadata()
        parser.forEachChild {
            when (parser.localName()) {
                "description" -> parser.forEachChild {
                    when (parser.localName()) {
                        "title-info" -> {
                            val (info, cover) = readTitleInfo(parser)
                            meta = info
                            coverId = cover
                        }
                        "publish-info" -> publisherInfo = readPublishInfo(parser)
                        else -> parser.skip()
                    }
                }
                "binary" -> {
                    val id = parser.attr("id")
                    if (coverId != null && id == coverId && meta.cover == null) {
                        val type = parser.attr("content-type")
                        val data = parser.readRawText()
                        runCatching { Base64.getMimeDecoder().decode(data) }.getOrNull()
                            ?.takeIf { it.isNotEmpty() }
                            ?.let { meta = meta.copy(cover = CoverImage(it, type)) }
                    } else {
                        parser.skip()
                    }
                }
                else -> parser.skip()
            }
        }
        return meta.copy(
            publisher = meta.publisher ?: publisherInfo.publisher,
            date = meta.date ?: publisherInfo.date,
            identifiers = meta.identifiers + publisherInfo.identifiers,
        )
    }

    private fun readTitleInfo(parser: XmlPullParser): Pair<BookMetadata, String?> {
        var title: String? = null
        val authors = mutableListOf<String>()
        val genres = mutableListOf<String>()
        var annotation: String? = null
        var lang: String? = null
        var date: String? = null
        var series: String? = null
        var seriesIndex: String? = null
        var coverId: String? = null
        parser.forEachChild {
            when (parser.localName()) {
                "book-title" -> title = parser.readText().clean()
                "author" -> readAuthor(parser)?.let(authors::add)
                "genre" -> parser.readText().clean()?.let(genres::add)
                "annotation" -> annotation = readRich(parser).clean()
                "lang" -> lang = parser.readText().clean()
                "date" -> {
                    // <date value="2005-01-01">1 Jan 2005</date>: prefer the machine-readable value
                    val value = parser.attr("value").clean()
                    val text = parser.readText().clean()
                    date = value ?: text
                }
                "sequence" -> {
                    if (series == null) {
                        series = parser.attr("name").clean()
                        seriesIndex = parser.attr("number").clean()
                    }
                    parser.skip()
                }
                "coverpage" -> parser.forEachChild {
                    if (parser.localName() == "image" && coverId == null) {
                        coverId = parser.attr("href")?.removePrefix("#")
                    }
                    parser.skip()
                }
                else -> parser.skip()
            }
        }
        return BookMetadata(
            title = title,
            authors = authors,
            description = annotation,
            descriptionIsHtml = annotation != null,
            language = lang,
            date = date,
            subjects = genres,
            series = series,
            seriesIndex = seriesIndex,
        ) to coverId
    }

    private fun readPublishInfo(parser: XmlPullParser): BookMetadata {
        var publisher: String? = null
        var year: String? = null
        val ids = mutableListOf<String>()
        parser.forEachChild {
            when (parser.localName()) {
                "publisher" -> publisher = parser.readText().clean()
                "year" -> year = parser.readText().clean()
                "isbn" -> parser.readText().clean()?.let(ids::add)
                else -> parser.skip()
            }
        }
        return BookMetadata(publisher = publisher, date = year, identifiers = ids)
    }

    private fun readAuthor(parser: XmlPullParser): String? {
        var first: String? = null
        var middle: String? = null
        var last: String? = null
        var nick: String? = null
        parser.forEachChild {
            when (parser.localName()) {
                "first-name" -> first = parser.readText().clean()
                "middle-name" -> middle = parser.readText().clean()
                "last-name" -> last = parser.readText().clean()
                "nickname" -> nick = parser.readText().clean()
                else -> parser.skip()
            }
        }
        return listOfNotNull(first, middle, last).joinToString(" ").clean() ?: nick
    }

    /** Converts FB2 rich text (annotation) to simple HTML. */
    private fun readRich(parser: XmlPullParser): String {
        val sb = StringBuilder()
        val depth = parser.depth
        val htmlTag = mapOf("p" to "p", "emphasis" to "i", "strong" to "b", "strikethrough" to "s", "subtitle" to "p")
        while (true) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> when (val tag = parser.localName()) {
                    "empty-line" -> sb.append("<br>")
                    else -> htmlTag[tag]?.let { sb.append('<').append(it).append('>') }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.depth == depth) break
                    htmlTag[parser.localName()]?.let { sb.append("</").append(it).append('>') }
                }
                XmlPullParser.TEXT, XmlPullParser.CDSECT, XmlPullParser.ENTITY_REF -> sb.append(escapeHtml(parser.text.orEmpty()))
                XmlPullParser.END_DOCUMENT -> break
            }
        }
        return sb.toString()
    }

    /** Text of a `<binary>` element without whitespace normalization. */
    private fun XmlPullParser.readRawText(): String {
        val sb = StringBuilder()
        val depth = depth
        while (true) {
            when (next()) {
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> text?.let(sb::append)
                XmlPullParser.END_TAG -> if (this.depth == depth) break
                XmlPullParser.END_DOCUMENT -> break
            }
        }
        return sb.toString()
    }
}

class FormatException(message: String) : Exception(message)

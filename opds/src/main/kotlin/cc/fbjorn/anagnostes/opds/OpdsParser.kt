package cc.fbjorn.anagnostes.opds

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.InputStream

open class OpdsParseException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** The server answered with something that is not an OPDS feed (typically an HTML page). */
class NotOpdsException(val rootElement: String) :
    OpdsParseException("Expected an OPDS (Atom) feed but got <$rootElement>")

/**
 * Lenient OPDS 1.x parser.
 *
 * Real-world catalogs are often sloppy (undeclared namespace prefixes, HTML entities,
 * missing ids, relative links), so the parser:
 *  - matches elements and attributes by local name, ignoring namespaces;
 *  - retries in non-namespace-aware "relaxed" mode if strict parsing fails;
 *  - resolves every link against [baseUrl] (the final URL after redirects).
 */
object OpdsParser {

    fun parseFeed(input: InputStream, baseUrl: String): OpdsFeed =
        parseFeed(input.readBytes(), baseUrl)

    fun parseFeed(bytes: ByteArray, baseUrl: String): OpdsFeed =
        withParser(bytes) { parser -> FeedReader(parser, baseUrl).readDocument() }

    fun parseOpenSearch(input: InputStream, baseUrl: String): OpenSearchDescription =
        parseOpenSearch(input.readBytes(), baseUrl)

    fun parseOpenSearch(bytes: ByteArray, baseUrl: String): OpenSearchDescription =
        withParser(bytes) { parser -> readOpenSearch(parser, baseUrl) }

    private fun <T> withParser(bytes: ByteArray, block: (XmlPullParser) -> T): T {
        val strict = try {
            return block(newParser(bytes, namespaces = true, relaxed = false))
        } catch (e: NotOpdsException) {
            throw e
        } catch (e: Exception) {
            e
        }
        try {
            return block(newParser(bytes, namespaces = false, relaxed = true))
        } catch (e: NotOpdsException) {
            throw e
        } catch (e: Exception) {
            throw OpdsParseException("Malformed XML: ${strict.message}", strict)
        }
    }

    private fun newParser(bytes: ByteArray, namespaces: Boolean, relaxed: Boolean): XmlPullParser {
        val factory = XmlPullParserFactory.newInstance()
        factory.isNamespaceAware = namespaces
        val parser = factory.newPullParser()
        if (relaxed) {
            runCatching { parser.setFeature("http://xmlpull.org/v1/doc/features.html#relaxed", true) }
        }
        // Encoding is detected from the BOM / XML declaration (UTF-8 by default).
        parser.setInput(ByteArrayInputStream(bytes), null)
        return parser
    }

    private fun readOpenSearch(parser: XmlPullParser, baseUrl: String): OpenSearchDescription {
        parser.moveToRoot()
        val root = parser.localName()
        if (root != "OpenSearchDescription") throw NotOpdsException(root)
        var shortName: String? = null
        val urls = mutableListOf<OpenSearchUrl>()
        parser.forEachChild {
            when (parser.localName()) {
                "ShortName" -> shortName = parser.readPlainText()
                "Url" -> {
                    val template = parser.attr("template")
                    if (!template.isNullOrBlank()) {
                        urls += OpenSearchUrl(
                            template = OpenSearch.absolutizeTemplate(template, baseUrl),
                            type = parser.attr("type"),
                        )
                    }
                    parser.skip()
                }
                else -> parser.skip()
            }
        }
        return OpenSearchDescription(shortName, urls)
    }

    private class FeedReader(private val parser: XmlPullParser, private val baseUrl: String) {

        fun readDocument(): OpdsFeed {
            parser.moveToRoot()
            return when (val root = parser.localName()) {
                "feed" -> readFeed()
                // A single-entry document (e.g. a detailed "alternate" entry).
                "entry" -> {
                    val entry = readEntry(0)
                    OpdsFeed(entry.id, entry.title, null, entry.updated, null, emptyList(), listOf(entry))
                }
                else -> throw NotOpdsException(root)
            }
        }

        private fun readFeed(): OpdsFeed {
            var id: String? = null
            var title = ""
            var subtitle: String? = null
            var updated: String? = null
            var icon: String? = null
            var totalResults: Int? = null
            var itemsPerPage: Int? = null
            val links = mutableListOf<OpdsLink>()
            val entries = mutableListOf<OpdsEntry>()
            parser.forEachChild {
                when (parser.localName()) {
                    "id" -> id = parser.readPlainText()
                    "title" -> title = parser.readPlainText()
                    "subtitle" -> subtitle = parser.readPlainText()
                    "updated" -> updated = parser.readPlainText()
                    "icon", "logo" -> icon = icon ?: parser.readPlainText().let(::resolve)
                    "link" -> readLink()?.let(links::add)
                    "entry" -> entries += readEntry(entries.size)
                    "totalResults" -> totalResults = parser.readPlainText().toIntOrNull()
                    "itemsPerPage" -> itemsPerPage = parser.readPlainText().toIntOrNull()
                    else -> parser.skip()
                }
            }
            return OpdsFeed(id, title, subtitle?.ifBlank { null }, updated, icon, links, mergeEntries(emptyList(), entries), totalResults, itemsPerPage)
        }

        private fun readEntry(index: Int): OpdsEntry {
            var id: String? = null
            var title = ""
            var updated: String? = null
            var summary: OpdsText? = null
            var content: OpdsText? = null
            var language: String? = null
            var publisher: String? = null
            var issued: String? = null
            val authors = mutableListOf<OpdsAuthor>()
            val categories = mutableListOf<String>()
            val links = mutableListOf<OpdsLink>()
            parser.forEachChild {
                when (parser.localName()) {
                    "id" -> id = parser.readPlainText()
                    "title" -> title = parser.readPlainText()
                    "updated" -> updated = parser.readPlainText()
                    "summary" -> summary = parser.readAtomText()
                    "content" -> content = parser.readAtomText()
                    "author" -> readAuthor()?.let(authors::add)
                    "category" -> {
                        (parser.attr("label") ?: parser.attr("term"))?.trim()?.takeIf { it.isNotEmpty() }
                            ?.let(categories::add)
                        parser.skip()
                    }
                    "link" -> readLink()?.let(links::add)
                    "language" -> language = parser.readPlainText()
                    "publisher" -> publisher = parser.readPlainText()
                    "issued", "published" -> issued = issued ?: parser.readPlainText()
                    else -> parser.skip()
                }
            }
            val entryId = id?.takeIf { it.isNotBlank() }
                ?: links.firstOrNull()?.href
                ?: "entry-$index-$title"
            return OpdsEntry(
                id = entryId,
                title = title,
                authors = authors,
                updated = updated,
                summary = summary,
                content = content,
                categories = categories.distinct(),
                language = language?.ifBlank { null },
                publisher = publisher?.ifBlank { null },
                issued = issued?.ifBlank { null },
                links = links,
            )
        }

        private fun readAuthor(): OpdsAuthor? {
            var name: String? = null
            var uri: String? = null
            parser.forEachChild {
                when (parser.localName()) {
                    "name" -> name = parser.readPlainText()
                    "uri" -> uri = parser.readPlainText().let(::resolve)
                    else -> parser.skip()
                }
            }
            return name?.trim()?.takeIf { it.isNotEmpty() }?.let { OpdsAuthor(it, uri) }
        }

        private fun readLink(): OpdsLink? {
            val href = parser.attr("href")
            val rel = parser.attr("rel")?.trim()?.ifEmpty { null }
            val type = parser.attr("type")?.trim()?.ifEmpty { null }
            val title = parser.attr("title")?.trim()?.ifEmpty { null }
            val facetGroup = parser.attr("facetGroup")
            val activeFacet = parser.attr("activeFacet").equals("true", ignoreCase = true)
            val count = parser.attr("count")?.trim()?.toIntOrNull()
            val indirect = mutableListOf<String>()
            parser.forEachChild {
                if (parser.localName() == "indirectAcquisition") readIndirect(indirect) else parser.skip()
            }
            val raw = href?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            // Search templates contain {placeholders} that must survive URL resolution.
            val resolved = if (raw.contains('{')) OpenSearch.absolutizeTemplate(raw, baseUrl) else resolve(raw)
            return OpdsLink(resolved, rel, type, title, facetGroup, activeFacet, count, indirect)
        }

        private fun readIndirect(into: MutableList<String>) {
            parser.attr("type")?.let(into::add)
            parser.forEachChild {
                if (parser.localName() == "indirectAcquisition") readIndirect(into) else parser.skip()
            }
        }

        private fun resolve(href: String): String =
            baseUrl.toHttpUrlOrNull()?.resolve(href.trim())?.toString() ?: href.trim()
    }

    // --- XmlPullParser helpers -------------------------------------------------------------

    private fun XmlPullParser.moveToRoot() {
        while (eventType != XmlPullParser.START_TAG) {
            if (eventType == XmlPullParser.END_DOCUMENT) throw OpdsParseException("Empty document")
            next()
        }
    }

    /** Local element name, also when namespace processing is off (`dc:language` -> `language`). */
    private fun XmlPullParser.localName(): String = name.substringAfter(':')

    /** Attribute value by local name, ignoring namespace/prefix. */
    private fun XmlPullParser.attr(localName: String): String? {
        for (i in 0 until attributeCount) {
            if (getAttributeName(i).substringAfter(':') == localName) return getAttributeValue(i)
        }
        return null
    }

    /** Calls [block] for each direct child element; [block] must consume the element. */
    private inline fun XmlPullParser.forEachChild(block: () -> Unit) {
        val depth = depth
        while (true) {
            val event = next()
            if (event == XmlPullParser.END_DOCUMENT) return
            if (event == XmlPullParser.END_TAG && this.depth == depth) return
            if (event == XmlPullParser.START_TAG) block()
        }
    }

    private fun XmlPullParser.skip() {
        val depth = depth
        while (true) {
            val event = next()
            if (event == XmlPullParser.END_DOCUMENT) return
            if (event == XmlPullParser.END_TAG && this.depth == depth) return
        }
    }

    /** Concatenated text of the element and its descendants. */
    private fun XmlPullParser.readPlainText(): String {
        val sb = StringBuilder()
        val depth = depth
        while (true) {
            when (next()) {
                XmlPullParser.TEXT, XmlPullParser.CDSECT, XmlPullParser.ENTITY_REF -> text?.let(sb::append)
                XmlPullParser.END_TAG -> if (this.depth == depth) break
                XmlPullParser.END_DOCUMENT -> break
            }
        }
        return sb.toString().trim()
    }

    /** Atom text construct: `type="text"`, `"html"` (escaped markup) or `"xhtml"` (inline elements). */
    private fun XmlPullParser.readAtomText(): OpdsText {
        val type = attr("type")?.lowercase().orEmpty()
        if (!type.contains("xhtml")) {
            return OpdsText(readPlainText(), isHtml = type.contains("html"))
        }
        // Re-serialize inline XHTML as simple HTML (attributes dropped).
        val sb = StringBuilder()
        val depth = depth
        loop@ while (true) {
            when (next()) {
                XmlPullParser.START_TAG -> {
                    val tag = localName()
                    // The wrapping <div xmlns="http://www.w3.org/1999/xhtml"> is part of the construct.
                    if (this.depth > depth + 1 || tag != "div") sb.append('<').append(tag).append('>')
                }
                XmlPullParser.END_TAG -> {
                    if (this.depth == depth) break@loop
                    val tag = localName()
                    if (this.depth > depth + 1 || tag != "div") sb.append("</").append(tag).append('>')
                }
                XmlPullParser.TEXT, XmlPullParser.CDSECT, XmlPullParser.ENTITY_REF -> sb.append(escapeHtml(text.orEmpty()))
                XmlPullParser.END_DOCUMENT -> break@loop
            }
        }
        return OpdsText(sb.toString().trim(), isHtml = true)
    }

    private fun escapeHtml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}

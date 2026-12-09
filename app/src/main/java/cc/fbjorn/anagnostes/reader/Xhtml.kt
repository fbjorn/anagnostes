package cc.fbjorn.anagnostes.reader

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.parser.Parser

/**
 * Reads EPUB content documents (XHTML) with jsoup's forgiving HTML parser.
 *
 * The HTML parser doesn't know XML's self-closing tags: `<title/>`, common in converted books,
 * opens a title that swallows the whole document as text, and `<a id="n1"/>` or `<div/>` open
 * elements that wrap everything after them. Such tags are written out as start + end tags first.
 * (The XML parser would get those right but knows nothing of HTML entities and block elements.)
 */
internal object Xhtml {

    private val SELF_CLOSING = Regex("<([A-Za-z][\\w:.-]*)(\\s[^<>]*?)?\\s*/>")
    private val VOID = setOf(
        "area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr",
    )

    fun decode(bytes: ByteArray): String = when {
        bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> String(bytes, Charsets.UTF_16BE).drop(1)
        bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> String(bytes, Charsets.UTF_16LE).drop(1)
        else -> String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
    }

    /** The markup with non-void self-closing tags expanded, so the HTML parser builds the intended tree. */
    fun normalize(markup: String): String = SELF_CLOSING.replace(markup) { m ->
        val name = m.groupValues[1]
        if (name.lowercase() in VOID) m.value else "<$name${m.groupValues[2]}></$name>"
    }

    /** Parses already [normalize]d markup. */
    fun parseNormalized(markup: String, trackPosition: Boolean = false): Document =
        Jsoup.parse(markup, "", Parser.htmlParser().setTrackPosition(trackPosition))

    fun parse(bytes: ByteArray): Document = parseNormalized(normalize(decode(bytes)))
}

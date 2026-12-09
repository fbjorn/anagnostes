package cc.fbjorn.anagnostes.formats

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.InputStream

/**
 * Lenient XML helpers. Namespace processing is off and names are matched by local name
 * (`dc:title` -> `title`), because book files use all sorts of prefixes and are often sloppy.
 */
internal object Xml {
    fun parser(input: InputStream): XmlPullParser {
        val factory = XmlPullParserFactory.newInstance()
        factory.isNamespaceAware = false
        val parser = factory.newPullParser()
        runCatching { parser.setFeature("http://xmlpull.org/v1/doc/features.html#relaxed", true) }
        // Encoding is detected from the BOM / XML declaration (FB2 is often windows-1251).
        parser.setInput(input, null)
        return parser
    }
}

internal fun XmlPullParser.localName(): String = name.substringAfter(':')

internal fun XmlPullParser.attr(localName: String): String? {
    for (i in 0 until attributeCount) {
        if (getAttributeName(i).substringAfter(':') == localName) return getAttributeValue(i)
    }
    return null
}

internal fun XmlPullParser.moveToRoot(): Boolean {
    while (eventType != XmlPullParser.START_TAG) {
        if (eventType == XmlPullParser.END_DOCUMENT) return false
        next()
    }
    return true
}

/** Calls [block] for each direct child element; [block] must consume the element. */
internal inline fun XmlPullParser.forEachChild(block: () -> Unit) {
    val depth = depth
    while (true) {
        val event = next()
        if (event == XmlPullParser.END_DOCUMENT) return
        if (event == XmlPullParser.END_TAG && this.depth == depth) return
        if (event == XmlPullParser.START_TAG) block()
    }
}

internal fun XmlPullParser.skip() {
    val depth = depth
    while (true) {
        val event = next()
        if (event == XmlPullParser.END_DOCUMENT) return
        if (event == XmlPullParser.END_TAG && this.depth == depth) return
    }
}

internal fun XmlPullParser.readText(): String {
    val sb = StringBuilder()
    val depth = depth
    while (true) {
        when (next()) {
            XmlPullParser.TEXT, XmlPullParser.CDSECT, XmlPullParser.ENTITY_REF -> text?.let(sb::append)
            XmlPullParser.END_TAG -> if (this.depth == depth) break
            XmlPullParser.END_DOCUMENT -> break
        }
    }
    return sb.toString().replace(Regex("\\s+"), " ").trim()
}

internal fun escapeHtml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

internal fun String?.clean(): String? = this?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotEmpty() }

/** Text of an element without whitespace normalization (e.g. base64 `<binary>` data). */
internal fun XmlPullParser.readRawText(): String {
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

package cc.fbjorn.anagnostes.reader

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.getOrElse
import java.io.ByteArrayInputStream

/** A note to show over the text instead of jumping to it; [html] is cleaned up for display. */
class Footnote(val html: String, val link: Link)

/**
 * Decides whether a tapped link points at a note (footnote, endnote, definition…) and extracts it.
 *
 * Books that mark notes up properly (`epub:type="noteref"`) come with the note text from Readium.
 * Many books (especially converted from FB2) use plain `<a href="notes.xhtml#n12">` links, so the
 * target is read and judged by its shape: a short block that isn't a heading is a note; headings
 * and long sections (contents pages, chapter links) are followed as usual.
 */
object Footnotes {

    /** Notes longer than this are opened in the book instead. */
    private const val MAX_NOTE_LENGTH = 2500

    private val HEADINGS = setOf("h1", "h2", "h3", "h4", "h5", "h6")
    private val NOTE_TYPES = Regex("\\b(foot|end|rear)?notes?\\b")
    private val NOTE_ROLES = setOf("doc-footnote", "doc-endnote", "doc-rearnote")

    suspend fun resolve(publication: Publication, link: Link, noteContent: String?): Footnote? {
        if (noteContent != null) {
            val body = Jsoup.parseBodyFragment(noteContent).body()
            return clean(body)?.let { Footnote(it, link) }
        }
        val url = link.url()
        val id = url.fragment?.takeIf { it.isNotBlank() } ?: return null
        val resource = publication.get(url.removeFragment()) ?: return null
        val bytes = try {
            resource.read().getOrElse { return null }
        } finally {
            resource.close()
        }
        val doc = Jsoup.parse(ByteArrayInputStream(bytes), null, "")
        val target = doc.getElementById(id)
            ?: doc.getElementsByAttributeValue("name", id).firstOrNull()
            ?: return null
        val note = noteBlock(target) ?: return null
        return clean(note)?.let { Footnote(it, link) }
    }

    /** The block holding the note the link points at, or null when the target doesn't look like one. */
    private fun noteBlock(target: Element): Element? {
        // Marked-up notes: the closest <aside epub:type="footnote">, <li role="doc-endnote">…
        (listOf(target) + target.parents()).firstOrNull { it.isMarkedNote() }?.let { marked ->
            return marked.takeIf { it.text().length in 1..MAX_NOTE_LENGTH }
        }
        if (target.normalName() in HEADINGS) return null
        // An anchor (<a id="n1"/>, <span id>) marks a spot: take the paragraph or section around it.
        var block = target
        while (!block.isBlock || block.text().isBlank()) {
            block = block.parent() ?: return null
            if (block.normalName() == "body" || block.normalName() == "html") return null
        }
        if (block.normalName() in HEADINGS) return null
        return block.takeIf { it.text().length in 1..MAX_NOTE_LENGTH }
    }

    private fun Element.isMarkedNote(): Boolean {
        if (normalName() == "body") return false
        val type = attr("epub:type")
        if (type.isNotEmpty() && NOTE_TYPES.containsMatchIn(type) && !type.contains("noteref")) {
            // A whole "endnotes" section is the list, not the note.
            return !type.split(' ').all { it == "endnotes" || it == "footnotes" || it == "rearnotes" }
        }
        return attr("role") in NOTE_ROLES
    }

    /** Keeps the text and simple formatting; drops images, links and back-references. */
    private fun clean(source: Element): String? {
        val note = source.clone()
        note.select("img, svg, image, script, style, audio, video").remove()
        note.select("a[epub:type~=backlink], a[role=doc-backlink]").remove()
        note.select("a").unwrap()
        // Note titles (often just the number) shouldn't be shown as big headings.
        note.select(HEADINGS.joinToString(", ")).forEach { heading ->
            heading.tagName("p").html("<b>${heading.html()}</b>")
        }
        if (note.text().isBlank()) return null
        // Keep the block's own tag (e.g. <p>, <i>) so its formatting isn't lost.
        return if (note.normalName() == "body") note.html() else note.outerHtml()
    }
}

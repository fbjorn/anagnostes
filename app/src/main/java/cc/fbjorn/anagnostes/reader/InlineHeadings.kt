package cc.fbjorn.anagnostes.reader

import cc.fbjorn.anagnostes.data.db.BookEntity
import cc.fbjorn.anagnostes.data.db.InlineHeadingsDao
import cc.fbjorn.anagnostes.data.db.InlineHeadingsEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.jsoup.nodes.DataNode
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.select.NodeVisitor
import org.readium.r2.shared.publication.Publication
import kotlin.coroutines.coroutineContext

/**
 * A heading found inside a chapter's text that the book's own table of contents doesn't list.
 *
 * Books converted from FB2 keep FB2's `<subtitle>` as `<p class="subtitle">` (numbered parts of a
 * chapter, "1", "2"…), which no EPUB reader treats as a heading. They're shown as sub-entries of
 * the chapter, see [BookOutline].
 */
@Serializable
data class InlineHeading(
    /** Href of the reading-order resource, as Readium gives it. */
    val href: String,
    val title: String,
    /** Where it starts in the resource, 0..1 by bytes, like Readium positions. */
    val progression: Double,
    /** The element's id, when it has one. */
    val id: String? = null,
    /** True when no text comes before it in the resource (e.g. the chapter's own title). */
    val atStart: Boolean = false,
    /** Text around and of the heading, as in the page's DOM, for Readium to find it (text quote). */
    val before: String = "",
    val highlight: String = "",
    val after: String = "",
)

object InlineHeadings {

    /** Bump when the scanner finds different things, so cached results get redone. */
    const val VERSION = 1

    private const val MAX_TITLE_LENGTH = 100
    private const val CONTEXT_LENGTH = 40
    /** A resource with more than this many is using the markup for something else (verses, dialogue…). */
    const val MAX_PER_RESOURCE = 300

    private val HEADINGS = setOf("h1", "h2", "h3", "h4", "h5", "h6")
    private val SKIPPED_CONTAINERS = setOf("aside", "nav", "table", "figure")
    private val NOTE_TYPES = Regex("\\b(foot|end|rear)?notes?\\b|\\btoc\\b")
    private val HAS_WORD = Regex("[\\p{L}\\p{N}]")
    private val WHITESPACE = Regex("\\s+")

    private val json = Json { ignoreUnknownKeys = true }
    private val listSerializer = ListSerializer(InlineHeading.serializer())

    fun encode(headings: List<InlineHeading>): String = json.encodeToString(listSerializer, headings)

    fun decode(text: String): List<InlineHeading>? =
        runCatching { json.decodeFromString(listSerializer, text) }.getOrNull()

    /** Headings of every HTML resource of the reading order, in reading order. */
    suspend fun scan(publication: Publication): List<InlineHeading> = buildList {
        for (link in publication.readingOrder) {
            coroutineContext.ensureActive()
            if (link.mediaType?.isHtml != true) continue
            val url = link.url()
            val resource = publication.get(url) ?: continue
            val bytes = try {
                resource.read().getOrNull()
            } finally {
                resource.close()
            } ?: continue
            runCatching { addAll(scanResource(url.toString(), bytes)) }
        }
    }

    /** Headings of one XHTML resource, in document order. */
    fun scanResource(href: String, bytes: ByteArray): List<InlineHeading> {
        // Offsets are taken in the normalized markup, a few bytes longer than the file at most.
        val html = Xhtml.normalize(Xhtml.decode(bytes))
        val doc = Xhtml.parseNormalized(html, trackPosition = true)
        val body = doc.body()

        class Found(val element: Element, val textStart: Int) { var textEnd = textStart }

        // Walks the body like the browser's textContent, to know where each heading's text sits.
        val text = StringBuilder()
        val found = ArrayList<Found>()
        val open = HashMap<Element, Found>()
        body.traverse(object : NodeVisitor {
            override fun head(node: Node, depth: Int) {
                when (node) {
                    is TextNode -> text.append(node.wholeText)
                    is DataNode -> text.append(node.wholeData)
                    is Element -> if (isHeading(node)) {
                        Found(node, text.length).also { found += it; open[node] = it }
                    }
                }
            }

            override fun tail(node: Node, depth: Int) {
                if (node is Element) open.remove(node)?.textEnd = text.length
            }
        })
        if (found.isEmpty()) return emptyList()

        val totalBytes = Utf8Counter(html).bytesBefore(html.length).coerceAtLeast(1)
        val byteCounter = Utf8Counter(html)
        return found.mapNotNull { f ->
            val title = f.element.text().replace(WHITESPACE, " ").trim()
            if (title.length > MAX_TITLE_LENGTH || !HAS_WORD.containsMatchIn(title)) return@mapNotNull null
            val sourceStart = f.element.sourceRange().startPos().coerceAtLeast(0)
            val byteStart = byteCounter.bytesBefore(sourceStart)
            InlineHeading(
                href = href,
                title = title,
                progression = (byteStart.toDouble() / totalBytes).coerceIn(0.0, 1.0),
                id = f.element.id().ifBlank { null },
                atStart = text.substring(0, f.textStart).isBlank(),
                before = text.substring((f.textStart - CONTEXT_LENGTH).coerceAtLeast(0), f.textStart),
                highlight = text.substring(f.textStart, f.textEnd),
                after = text.substring(f.textEnd, (f.textEnd + CONTEXT_LENGTH).coerceAtMost(text.length)),
            )
        }
    }

    private fun isHeading(element: Element): Boolean {
        val candidate = element.normalName() in HEADINGS ||
            element.classNames().any { it.equals("subtitle", ignoreCase = true) }
        if (!candidate) return false
        // Only the outermost one (an <h3> inside a <div class="subtitle"> is one heading), and
        // nothing inside notes, sidebars, tables or the book's own contents page.
        return element.parents().none { parent ->
            parent.normalName() in HEADINGS ||
                parent.classNames().any { it.equals("subtitle", ignoreCase = true) } ||
                parent.normalName() in SKIPPED_CONTAINERS ||
                NOTE_TYPES.containsMatchIn(parent.attr("epub:type"))
        }
    }

    /** UTF-8 length of prefixes of a string, for offsets asked in increasing order. */
    private class Utf8Counter(private val s: String) {
        private var index = 0
        private var bytes = 0

        fun bytesBefore(end: Int): Int {
            val target = end.coerceAtMost(s.length)
            if (target < index) { index = 0; bytes = 0 }
            while (index < target) {
                val c = s[index]
                bytes += when {
                    c.code < 0x80 -> 1
                    c.code < 0x800 -> 2
                    Character.isHighSurrogate(c) -> { index++; 4 }
                    else -> 3
                }
                index++
            }
            return bytes
        }
    }
}

/** Keeps [InlineHeadings] results per book so the book is read only once. */
class InlineHeadingsStore(private val dao: InlineHeadingsDao) {

    /** Cached headings of the book's current file, or null when it hasn't been scanned yet. */
    suspend fun cached(book: BookEntity): List<InlineHeading>? {
        val row = dao.get(book.id) ?: return null
        if (row.scanVersion != InlineHeadings.VERSION || row.fileKey != fileKey(book)) return null
        return withContext(Dispatchers.Default) { InlineHeadings.decode(row.headings) }
    }

    suspend fun scanAndSave(book: BookEntity, publication: Publication): List<InlineHeading> {
        val headings = withContext(Dispatchers.IO) { InlineHeadings.scan(publication) }
        dao.upsert(
            InlineHeadingsEntity(
                bookId = book.id,
                scanVersion = InlineHeadings.VERSION,
                fileKey = fileKey(book),
                headings = InlineHeadings.encode(headings),
            ),
        )
        return headings
    }

    private fun fileKey(book: BookEntity): String = book.contentHash ?: "size:${book.fileSize}:${book.filePath}"
}

package cc.fbjorn.anagnostes.reader

import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.util.mediatype.MediaType

/** One table-of-contents entry, flattened. [position] is the 1-based page it starts on, if found. */
data class TocEntry(
    val index: Int,
    val link: Link,
    val title: String,
    val depth: Int,
    val position: Int?,
    /** Exact spot to open, for entries found in the text ([InlineHeading]) rather than in the book's TOC. */
    val locator: Locator? = null,
) {
    val isInline: Boolean get() = locator != null
}

/** Where the reader is relative to the chapters. */
data class ChapterInfo(
    /** Chapter from the book's own TOC. */
    val entry: TocEntry?,
    /** The deepest entry the page is in, counting headings found in the text: what the contents list marks. */
    val section: TocEntry?,
    /** Pages until the next chapter starts, or until the end of the book in the last chapter. */
    val pagesLeft: Int,
    val isLastChapter: Boolean,
)

/**
 * Pages and chapters of a publication.
 *
 * "Pages" are Readium positions: fixed slices of the text (about 1024 characters each) that stay
 * the same whatever the font size or screen, so page numbers, bookmarks and the X/Y counter are stable.
 */
class BookOutline(
    val positions: List<Locator>,
    tableOfContents: List<Link>,
    readingOrder: List<Link> = emptyList(),
    inlineHeadings: List<InlineHeading> = emptyList(),
) {
    val pageCount: Int get() = positions.size

    /** First page of each resource, by href. Big books have thousands of pages and hundreds of TOC entries. */
    // Declared before [toc], which uses it while being initialized.
    private val firstPageByHref: Map<String, Int> = HashMap<String, Int>().apply {
        positions.forEachIndexed { i, locator -> putIfAbsent(locator.href.removeFragment().toString(), i + 1) }
    }

    /** Pages of each resource: index of its first position and how many it has, by href. */
    private val pagesByHref: Map<String, IntRange> = HashMap<String, IntRange>().apply {
        var start = 0
        while (start < positions.size) {
            val href = positions[start].href.removeFragment().toString()
            var end = start
            while (end + 1 < positions.size && positions[end + 1].href.removeFragment().toString() == href) end++
            putIfAbsent(href, start..end)
            start = end + 1
        }
    }

    val toc: List<TocEntry> = run {
        // The book's own TOC, flattened (indexes are set at the end).
        val own = ArrayList<TocEntry>()
        fun walk(links: List<Link>, depth: Int) {
            for (link in links) {
                own += TocEntry(
                    index = 0,
                    link = link,
                    title = link.title?.trim().orEmpty().ifEmpty { "—" },
                    depth = depth,
                    position = startPosition(link),
                )
                walk(link.children, depth + 1)
            }
        }
        walk(tableOfContents, 0)

        val extra = inlineChildren(own, readingOrder, inlineHeadings)
        buildList {
            own.forEachIndexed { i, entry ->
                add(entry.copy(index = size))
                extra[i]?.forEach { add(it.copy(index = size)) }
            }
        }
    }

    /** Entries with a known start, sorted by position (stable, so TOC order breaks ties). */
    private val located: List<TocEntry> = toc.filter { it.position != null }.sortedBy { it.position }
    private val locatedChapters: List<TocEntry> = located.filterNot { it.isInline }

    /**
     * Inline headings to list under entries of the book's TOC, by index of the entry in [own].
     *
     * A resource's headings go under the one entry pointing at it, or, for a resource no entry
     * points at (long chapters split in several files), under the entry of the resource before.
     * Resources where the book's TOC already goes deeper (several entries, or an entry with
     * children) are left alone: the book knows its structure better than the guess.
     */
    private fun inlineChildren(
        own: List<TocEntry>,
        readingOrder: List<Link>,
        headings: List<InlineHeading>,
    ): Map<Int, List<TocEntry>> {
        if (headings.isEmpty() || readingOrder.isEmpty()) return emptyMap()
        val byResource = headings.groupBy { it.href }

        fun resourceIndex(link: Link): Int {
            val url = link.url().removeFragment()
            return readingOrder.indexOfFirst { it.url().removeFragment().isEquivalent(url) }
        }
        val entriesByResource = HashMap<Int, MutableList<Int>>()
        own.forEachIndexed { i, entry ->
            val r = resourceIndex(entry.link)
            if (r >= 0) entriesByResource.getOrPut(r) { ArrayList() } += i
        }

        val result = HashMap<Int, MutableList<TocEntry>>()
        var owner: Int? = null
        readingOrder.forEachIndexed { r, link ->
            val pointing = entriesByResource[r]
            owner = when {
                pointing == null -> owner
                pointing.size == 1 && own.getOrNull(pointing[0] + 1)?.let { it.depth > own[pointing[0]].depth } != true ->
                    pointing[0]
                else -> null
            }
            val ownerIndex = owner ?: return@forEachIndexed
            val parent = own[ownerIndex]
            val href = link.url().toString()
            val found = byResource[href] ?: return@forEachIndexed
            if (found.size > InlineHeadings.MAX_PER_RESOURCE) return@forEachIndexed
            val parentTitle = parent.title.normalized()
            for (h in found) {
                // The chapter's own title, written in the text as a heading.
                if (pointing != null && (h.atStart || h.title.normalized() == parentTitle)) continue
                result.getOrPut(ownerIndex) { ArrayList() } += inlineEntry(h, link, parent.depth + 1)
            }
        }
        return result
    }

    private fun inlineEntry(h: InlineHeading, resource: Link, depth: Int): TocEntry {
        val pages = pagesByHref[resource.url().removeFragment().toString()]
        val position = pages?.let {
            val count = it.last - it.first + 1
            it.first + (h.progression * count).toInt().coerceIn(0, count - 1) + 1
        }
        val locator = Locator(
            href = resource.url(),
            mediaType = resource.mediaType ?: MediaType.XHTML,
            title = h.title,
            locations = Locator.Locations(
                fragments = listOfNotNull(h.id),
                progression = h.progression,
                position = position,
                totalProgression = position?.let { positions[it - 1].locations.totalProgression },
            ),
            text = Locator.Text(
                before = h.before.ifEmpty { null },
                highlight = h.highlight.ifEmpty { null },
                after = h.after.ifEmpty { null },
            ),
        )
        return TocEntry(index = 0, link = resource.copy(title = h.title), title = h.title, depth = depth, position = position, locator = locator)
    }

    private fun startPosition(link: Link): Int? {
        val url = link.url().removeFragment()
        firstPageByHref[url.toString()]?.let { return it }
        // Hrefs written differently (escaping, ./ prefixes…): fall back to a normalized comparison.
        val index = positions.indexOfFirst { it.href.removeFragment().isEquivalent(url) }
        return if (index >= 0) index + 1 else null
    }

    /** 1-based page of a locator: its own position when the navigator provides one, else from its progression. */
    fun pageOf(locator: Locator): Int? {
        locator.locations.position?.let { return it.coerceIn(1, pageCount.coerceAtLeast(1)) }
        val progression = locator.locations.totalProgression ?: return null
        if (positions.isEmpty()) return null
        val index = positions.indexOfLast { (it.locations.totalProgression ?: 0.0) <= progression + 1e-9 }
        return (index.coerceAtLeast(0)) + 1
    }

    fun locatorForPage(page: Int): Locator? = positions.getOrNull(page - 1)

    fun chapterAt(page: Int): ChapterInfo {
        val next = locatedChapters.firstOrNull { it.position!! > page }?.position
        return ChapterInfo(
            entry = entryAt(locatedChapters, page),
            section = entryAt(located, page),
            pagesLeft = (next ?: (pageCount + 1)) - page,
            isLastChapter = next == null,
        )
    }

    /**
     * The last entry starting on or before the page. When several entries start on the same page,
     * nested ones (part → chapter) win over the parent, siblings don't.
     */
    private fun entryAt(entries: List<TocEntry>, page: Int): TocEntry? {
        val start = entries.lastOrNull { it.position!! <= page }?.position ?: return null
        var current: TocEntry? = null
        for (e in entries.filter { it.position == start }) {
            if (current == null || e.depth > current.depth) current = e else break
        }
        return current
    }
}

private val SPACES = Regex("\\s+")

private fun String.normalized(): String = replace(SPACES, " ").trim().lowercase()

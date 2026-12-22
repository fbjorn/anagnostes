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
    /** The chapter: the parent of [section] when the page is in a sub-chapter, else the entry the page is in. */
    val entry: TocEntry?,
    /** The sub-chapter the page is in (an entry nested in another one), if any. */
    val section: TocEntry?,
    /** Pages until the chapter ends (next entry at its level or above), or until the end of the book. */
    val pagesLeft: Int,
    val isLastChapter: Boolean,
    /** Pages until [section] ends; 0 without a section. */
    val sectionPagesLeft: Int = 0,
) {
    /** "Chapter › Sub-chapter", or just the chapter. */
    val label: String? get() = when {
        entry == null -> null
        section == null -> entry.title
        else -> "${entry.title} › ${section.title}"
    }
}

/**
 * Pages and chapters of a publication.
 *
 * "Pages" are one locator each in [positions]: screens as laid out now ([screenPageLocators]) once
 * they are counted, until then Readium positions (fixed slices of about 1024 characters).
 */
class BookOutline(
    val positions: List<Locator>,
    tableOfContents: List<Link>,
    readingOrder: List<Link> = emptyList(),
    scan: BookScan = BookScan(),
    /** Whether [positions] are Readium positions, which locators from the navigator carry as their position. */
    private val readiumPositions: Boolean = true,
) {
    private val inlineHeadings = scan.headings

    /** Where elements the TOC links to by fragment are, by "href#id". */
    private val anchors: Map<String, TocAnchor> = scan.anchors.associateBy { "${it.href}#${it.id}" }
    val pageCount: Int get() = positions.size

    /** First page of each resource, by href. Big books have thousands of pages and hundreds of TOC entries. */
    // Declared before [toc], which uses it while being initialized.
    private val firstPageByHref: Map<String, Int> = HashMap<String, Int>().apply {
        positions.forEachIndexed { i, locator -> putIfAbsent(locator.href.removeFragment().toString(), i + 1) }
    }

    /** Pages of each resource: index of its first position and how many it has, by href. Declared before [toc]. */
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

    /** 1-based page at a 0..1 progression in a resource. */
    private fun pageIn(href: String, progression: Double): Int? = pagesByHref[href]?.let {
        val count = it.last - it.first + 1
        it.first + pageIndexAt(progression, count) + 1
    }

    private fun inlineEntry(h: InlineHeading, resource: Link, depth: Int): TocEntry {
        val position = pageIn(resource.url().removeFragment().toString(), h.progression)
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
        // Sub-chapters in the same file as their chapter: the page of the element linked to.
        val fragment = link.url().fragment
        if (!fragment.isNullOrBlank()) {
            anchors["${link.url().removeFragment()}#$fragment"]?.let { anchor ->
                pageIn(anchor.href, anchor.progression)?.let { return it }
            }
        }
        val url = link.url().removeFragment()
        firstPageByHref[url.toString()]?.let { return it }
        // Hrefs written differently (escaping, ./ prefixes…): fall back to a normalized comparison.
        val index = positions.indexOfFirst { it.href.removeFragment().isEquivalent(url) }
        return if (index >= 0) index + 1 else null
    }

    /**
     * 1-based page of a locator: its own position when pages are Readium positions, else from where
     * it is in its resource, falling back to its progression in the book.
     */
    fun pageOf(locator: Locator): Int? {
        if (readiumPositions) locator.locations.position?.let { return it.coerceIn(1, pageCount.coerceAtLeast(1)) }
        else locator.locations.progression?.let { p -> pageIn(locator.href.removeFragment().toString(), p)?.let { return it } }
        val progression = locator.locations.totalProgression ?: return null
        if (positions.isEmpty()) return null
        val index = positions.indexOfLast { (it.locations.totalProgression ?: 0.0) <= progression + 1e-9 }
        return (index.coerceAtLeast(0)) + 1
    }

    fun locatorForPage(page: Int): Locator? = positions.getOrNull(page - 1)

    fun chapterAt(page: Int): ChapterInfo {
        val deepest = entryAt(located, page)
        val parent = deepest?.let(::parentOf)
        val chapter = parent ?: deepest
        val section = if (parent != null) deepest else null
        // Before the first entry, the "chapter" runs until the first one.
        val chapterEnd = if (chapter != null) endOf(chapter, page) else located.firstOrNull { it.position!! > page }?.position
        return ChapterInfo(
            entry = chapter,
            section = section,
            pagesLeft = (chapterEnd ?: (pageCount + 1)) - page,
            isLastChapter = chapterEnd == null,
            sectionPagesLeft = section?.let { (endOf(it, page) ?: (pageCount + 1)) - page } ?: 0,
        )
    }

    /** The entry [entry] is nested in, if any. */
    private fun parentOf(entry: TocEntry): TocEntry? {
        for (i in entry.index - 1 downTo 0) if (toc[i].depth < entry.depth) return toc[i]
        return null
    }

    /** First page after [page] where something at [entry]'s level or above starts: where it ends. Null at the end of the book. */
    private fun endOf(entry: TocEntry, page: Int): Int? =
        located.firstOrNull { it.position!! > page && it.depth <= entry.depth }?.position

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

/** Which of [count] equal pages (from 0) a 0..1 progression is on. */
internal fun pageIndexAt(progression: Double, count: Int): Int =
    // A hair over, so a page start computed as k / count in floating point still lands on page k.
    (progression * count + 1e-6).toInt().coerceIn(0, count - 1)

private val SPACES = Regex("\\s+")

private fun String.normalized(): String = replace(SPACES, " ").trim().lowercase()

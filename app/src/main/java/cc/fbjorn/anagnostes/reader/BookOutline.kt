package cc.fbjorn.anagnostes.reader

import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator

/** One table-of-contents entry, flattened. [position] is the 1-based page it starts on, if found. */
data class TocEntry(
    val index: Int,
    val link: Link,
    val title: String,
    val depth: Int,
    val position: Int?,
)

/** Where the reader is relative to the chapters. */
data class ChapterInfo(
    val entry: TocEntry?,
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
) {
    val pageCount: Int get() = positions.size

    /** First page of each resource, by href. Big books have thousands of pages and hundreds of TOC entries. */
    // Declared before [toc], which uses it while being initialized.
    private val firstPageByHref: Map<String, Int> = HashMap<String, Int>().apply {
        positions.forEachIndexed { i, locator -> putIfAbsent(locator.href.removeFragment().toString(), i + 1) }
    }

    val toc: List<TocEntry> = buildList {
        fun walk(links: List<Link>, depth: Int) {
            for (link in links) {
                add(
                    TocEntry(
                        index = size,
                        link = link,
                        title = link.title?.trim().orEmpty().ifEmpty { "—" },
                        depth = depth,
                        position = startPosition(link),
                    ),
                )
                walk(link.children, depth + 1)
            }
        }
        walk(tableOfContents, 0)
    }

    /** Entries with a known start, sorted by position (stable, so TOC order breaks ties). */
    private val located: List<TocEntry> = toc.filter { it.position != null }.sortedBy { it.position }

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
        // The chapter is the last entry starting on or before the page. When several entries start
        // on the same page, nested ones (part → chapter) win over the parent, siblings don't.
        val start = located.lastOrNull { it.position!! <= page }?.position
        var current: TocEntry? = null
        if (start != null) {
            for (e in located.filter { it.position == start }) {
                if (current == null || e.depth > current.depth) current = e else break
            }
        }
        val next = located.firstOrNull { it.position!! > page }?.position
        return ChapterInfo(
            entry = current,
            pagesLeft = (next ?: (pageCount + 1)) - page,
            isLastChapter = next == null,
        )
    }
}

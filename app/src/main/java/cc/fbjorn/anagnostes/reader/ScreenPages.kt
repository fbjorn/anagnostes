@file:OptIn(ExperimentalReadiumApi::class)

package cc.fbjorn.anagnostes.reader

import androidx.fragment.app.FragmentActivity
import cc.fbjorn.anagnostes.BuildConfig
import androidx.fragment.app.FragmentContainerView
import androidx.fragment.app.commitNow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.epub.EpubPreferencesSerializer
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.util.mediatype.MediaType
import java.io.File

/**
 * Everything the number of screen pages depends on: the text area and how the text is laid out.
 * Colours are left out, they don't move the text.
 */
data class PageLayout(
    val width: Int,
    val height: Int,
    /** The system's display size: the same pixels hold less text when it's larger. */
    val densityDpi: Int,
    /** The system's font size, which WebView can apply on top of the reader's own. */
    val fontScale: Float,
    val twoColumns: Boolean,
    val prefs: EpubPreferences,
) {
    val scroll: Boolean get() = prefs.scroll == true

    fun id(serializer: EpubPreferencesSerializer): String =
        "v$LAYOUT_VERSION|scan ${InlineHeadings.VERSION}|readium ${BuildConfig.READIUM_VERSION}|${width}x$height@$densityDpi|font $fontScale|${if (twoColumns) 2 else 1}|" +
            serializer.serialize(prefs.copy(theme = null, backgroundColor = null, textColor = null))
}

/**
 * Bump when the app changes how the text is laid out (Readium CSS properties, columns, fonts, the
 * stylesheet of converted FB2 books…), so screen pages counted before are counted again. Readium
 * updates are taken care of by its version.
 */
private const val LAYOUT_VERSION = 4

/**
 * A book as laid out on the screen: how many screens each resource of the reading order takes, and
 * on which screen of its resource (from 0) each heading and anchor of the [BookScan] is, in the
 * scan's order; null for those not found on the page.
 */
data class ScreenPages(
    val counts: List<Int>,
    val headings: List<Int?> = emptyList(),
    val anchors: List<Int?> = emptyList(),
) {
    /**
     * [scan] with the headings' and anchors' progressions at the start of the screen they're on,
     * instead of guessed from where they are in the file: text doesn't fill all screens equally.
     * [hrefs] are those of the reading order, without fragments.
     */
    fun locate(scan: BookScan, hrefs: List<String>): BookScan {
        val countByHref = hrefs.zip(counts).toMap()
        fun progression(href: String, screen: Int?): Double? {
            val count = countByHref[href.substringBefore('#')] ?: return null
            return screen?.let { it.coerceIn(0, (count - 1).coerceAtLeast(0)).toDouble() / count.coerceAtLeast(1) }
        }
        return BookScan(
            headings = scan.headings.mapIndexed { i, h ->
                progression(h.href, headings.getOrNull(i))?.let { h.copy(progression = it) } ?: h
            },
            anchors = scan.anchors.mapIndexed { i, a ->
                progression(a.href, anchors.getOrNull(i))?.let { a.copy(progression = it) } ?: a
            },
        )
    }
}

/** One locator per screen page, given how many screens each resource of the reading order takes. */
fun screenPageLocators(readingOrder: List<Link>, counts: List<Int>): List<Locator> {
    val total = counts.sum().coerceAtLeast(1)
    val result = ArrayList<Locator>(total)
    readingOrder.forEachIndexed { r, link ->
        val n = counts.getOrElse(r) { 1 }.coerceAtLeast(1)
        for (k in 0 until n) {
            result += Locator(
                href = link.url(),
                mediaType = link.mediaType ?: MediaType.XHTML,
                title = link.title,
                locations = Locator.Locations(
                    progression = k.toDouble() / n,
                    position = result.size + 1,
                    totalProgression = result.size.toDouble() / total,
                ),
            )
        }
    }
    return result
}

/** [ScreenPages] already counted, by book and [PageLayout], kept on disk. */
class ScreenPagesCache(private val dir: File) {
    private val serializer = EpubPreferencesSerializer()

    suspend fun get(bookId: Long, layout: PageLayout, resources: Int, scan: BookScan): ScreenPages? = withContext(Dispatchers.IO) {
        val json = read(bookId)?.optJSONObject(layout.id(serializer)) ?: return@withContext null
        val pages = ScreenPages(
            counts = json.optJSONArray("counts")?.toInts()?.map { it ?: 1 } ?: return@withContext null,
            headings = json.optJSONArray("headings")?.toInts().orEmpty(),
            anchors = json.optJSONArray("anchors")?.toInts().orEmpty(),
        )
        pages.takeIf {
            it.counts.size == resources && it.headings.size == scan.headings.size && it.anchors.size == scan.anchors.size
        }
    }

    suspend fun put(bookId: Long, layout: PageLayout, pages: ScreenPages) = withContext(Dispatchers.IO) {
        val json = read(bookId) ?: JSONObject()
        val id = layout.id(serializer)
        json.remove(id)
        // Keys keep their insertion order: drop the oldest layouts.
        while (json.length() >= MAX_LAYOUTS) json.remove(json.keys().next())
        json.put(
            id,
            JSONObject()
                .put("counts", JSONArray(pages.counts))
                .put("headings", JSONArray(pages.headings))
                .put("anchors", JSONArray(pages.anchors)),
        )
        dir.mkdirs()
        runCatching { File(dir, "$bookId.json").writeText(json.toString()) }
    }

    private fun read(bookId: Long): JSONObject? =
        runCatching { JSONObject(File(dir, "$bookId.json").readText()) }.getOrNull()

    private companion object {
        const val MAX_LAYOUTS = 8
    }
}

private fun JSONArray.toInts(): List<Int?> = List(length()) { if (isNull(it)) null else getInt(it) }

/**
 * Counts how many screens each resource takes and finds the ones headings are on, by opening the book in a second Readium navigator
 * laid out like the visible one but never shown ([container], under the real one, fully transparent),
 * and going through it resource by resource.
 */
class ScreenPaginator(
    private val activity: FragmentActivity,
    private val container: FragmentContainerView,
    private val cache: ScreenPagesCache,
) {
    /**
     * Screen pages of each resource in the reading order and of what [scan] found, from the cache or measured now.
     * [onMeasuring] gets true when measuring starts, which takes a while, and false when it ends or is cancelled.
     */
    suspend fun count(
        session: ReaderSession,
        scan: BookScan,
        layout: PageLayout,
        configuration: EpubNavigatorFragment.Configuration,
        onMeasuring: (Boolean) -> Unit,
    ): ScreenPages {
        val readingOrder = session.publication.readingOrder
        cache.get(session.book.id, layout, readingOrder.size, scan)?.let { return it }
        onMeasuring(true)
        val pages = try {
            measure(session, scan, layout, configuration)
        } finally {
            onMeasuring(false)
        }
        cache.put(session.book.id, layout, pages)
        return pages
    }

    private suspend fun measure(
        session: ReaderSession,
        scan: BookScan,
        layout: PageLayout,
        configuration: EpubNavigatorFragment.Configuration,
    ): ScreenPages {
        val readingOrder = session.publication.readingOrder
        val events = Channel<Pair<Locator, Int>>(Channel.UNLIMITED)
        val listener = object : EpubNavigatorFragment.PaginationListener {
            override fun onPageChanged(pageIndex: Int, totalPages: Int, locator: Locator) {
                events.trySend(locator to totalPages)
            }
        }
        val fragment = session.navigatorFactory
            .createFragmentFactory(
                initialLocator = null,
                initialPreferences = layout.prefs,
                paginationListener = listener,
                configuration = configuration,
            )
            .instantiate(activity.classLoader, EpubNavigatorFragment::class.java.name) as EpubNavigatorFragment
        val fm = activity.supportFragmentManager
        fm.commitNow(allowStateLoss = true) { add(container.id, fragment, TAG) }
        try {
            val counts = ArrayList<Int?>(readingOrder.size)
            val headings = arrayOfNulls<Int>(scan.headings.size)
            val anchors = arrayOfNulls<Int>(scan.anchors.size)
            val headingsByHref = scan.headings.indices.groupBy { scan.headings[it].href.substringBefore('#') }
            val anchorsByHref = scan.anchors.indices.groupBy { scan.anchors[it].href.substringBefore('#') }
            readingOrder.forEachIndexed { i, link ->
                if (i > 0) fragment.go(link, animated = false)
                val pages = awaitPages(events, link)
                counts += pages
                if (pages == null) return@forEachIndexed
                val href = link.url().removeFragment().toString()
                val inHeadings = headingsByHref[href].orEmpty()
                val inAnchors = anchorsByHref[href].orEmpty()
                if (inHeadings.isEmpty() && inAnchors.isEmpty()) return@forEachIndexed
                val screens = findScreens(
                    fragment, pages, inHeadings.map { scan.headings[it] }, inAnchors.map { scan.anchors[it] },
                )
                inHeadings.forEachIndexed { k, h -> headings[h] = screens.getOrNull(k) }
                inAnchors.forEachIndexed { k, a -> anchors[a] = screens.getOrNull(inHeadings.size + k) }
            }
            return ScreenPages(fillGaps(counts, session, readingOrder), headings.toList(), anchors.toList())
        } finally {
            events.close()
            if (!activity.isDestroyed && fragment.isAdded) fm.commitNow(allowStateLoss = true) { remove(fragment) }
        }
    }

    /** Screens of [link] once it is shown and its layout stopped changing; null if it never loads. */
    private suspend fun awaitPages(events: Channel<Pair<Locator, Int>>, link: Link): Int? {
        val url = link.url().removeFragment()
        fun Locator.isOf() = href.removeFragment().isEquivalent(url)
        var pages: Int? = null
        withTimeoutOrNull(LOAD_TIMEOUT_MS) {
            while (pages == null) {
                val (locator, total) = events.receive()
                if (locator.isOf() && total > 0) pages = total
            }
        } ?: return null
        // Late fonts or images can still change the layout: wait until it settles.
        while (true) {
            val (locator, total) = withTimeoutOrNull(SETTLE_MS) { events.receive() } ?: break
            if (locator.isOf() && total > 0) pages = total
        }
        return pages
    }

    /**
     * Screens (from 0) of the resource shown by [fragment], [pages] long, that [headings] then
     * [anchors] are on; null for those not found.
     */
    private suspend fun findScreens(
        fragment: EpubNavigatorFragment,
        pages: Int,
        headings: List<InlineHeading>,
        anchors: List<TocAnchor>,
    ): List<Int?> {
        val targets = JSONArray()
        headings.forEach {
            targets.put(JSONObject().put("before", it.before).put("text", it.highlight).put("after", it.after))
        }
        anchors.forEach { targets.put(JSONObject().put("id", it.id)) }
        val result = fragment.evaluateJavascript("($FIND_SCREENS_JS)($targets, $pages)") ?: return emptyList()
        return runCatching { JSONArray(result).toInts() }.getOrDefault(emptyList())
    }

    /** Resources that didn't load: estimated from their Readium positions, at the book's average. */
    private fun fillGaps(counts: List<Int?>, session: ReaderSession, readingOrder: List<Link>): List<Int> {
        if (counts.all { it != null }) return counts.map { it!! }
        val positions = session.positions.groupingBy { it.href.removeFragment().toString() }.eachCount()
        fun positionsOf(i: Int) = positions[readingOrder[i].url().removeFragment().toString()] ?: 1
        val measured = counts.indices.filter { counts[it] != null }
        val ratio = if (measured.isEmpty()) 1.0
        else measured.sumOf { counts[it]!! }.toDouble() / measured.sumOf { positionsOf(it) }
        return counts.mapIndexed { i, n -> n ?: (positionsOf(i) * ratio).toInt().coerceAtLeast(1) }
    }

    private companion object {
        const val TAG = "page_counter"
        const val LOAD_TIMEOUT_MS = 15_000L
        const val SETTLE_MS = 250L

        /**
         * Elements are found by id, headings by their text and the text around it: most have no id.
         * Spaces are left out of the comparison, parsers don't keep them all alike. Headings come in
         * the order of the text, so each is looked for after the one before.
         */
        val FIND_SCREENS_JS = """
            function (targets, pages) {
              var root = document.scrollingElement || document.documentElement;
              var width = root.scrollWidth / pages;
              function screenOf(rect) {
                var x = rect.left + window.scrollX;
                return Math.max(0, Math.min(pages - 1, Math.floor((x + 1) / width)));
              }
              function squeeze(s) { return s.replace(/\s+/g, ''); }
              var text = '', nodes = [], starts = [];
              var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
              while (walker.nextNode()) {
                var t = squeeze(walker.currentNode.data);
                if (!t) continue;
                nodes.push(walker.currentNode);
                starts.push(text.length);
                text += t;
              }
              function rectAt(offset) {
                var lo = 0, hi = starts.length - 1;
                while (lo < hi) {
                  var mid = (lo + hi + 1) >> 1;
                  if (starts[mid] <= offset) lo = mid; else hi = mid - 1;
                }
                var data = nodes[lo].data, left = offset - starts[lo];
                for (var i = 0; i < data.length; i++) {
                  if (/\s/.test(data[i])) continue;
                  if (left-- > 0) continue;
                  var range = document.createRange();
                  range.setStart(nodes[lo], i);
                  range.setEnd(nodes[lo], i + 1);
                  return range.getClientRects()[0] || null;
                }
                return null;
              }
              var from = 0;
              return targets.map(function (target) {
                try {
                  if (target.id !== undefined) {
                    var element = document.getElementById(target.id) || document.getElementsByName(target.id)[0];
                    if (!element) return null;
                    return screenOf(element.getClientRects()[0] || element.getBoundingClientRect());
                  }
                  var before = squeeze(target.before);
                  var quote = before + squeeze(target.text) + squeeze(target.after);
                  var at = text.indexOf(quote, Math.max(0, from - before.length));
                  if (at < 0) return null;
                  from = at + before.length;
                  var rect = rectAt(from);
                  return rect ? screenOf(rect) : null;
                } catch (e) {
                  return null;
                }
              });
            }
        """.trimIndent()
    }
}

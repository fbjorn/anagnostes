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
        "v$LAYOUT_VERSION|readium ${BuildConfig.READIUM_VERSION}|${width}x$height@$densityDpi|font $fontScale|${if (twoColumns) 2 else 1}|" +
            serializer.serialize(prefs.copy(theme = null, backgroundColor = null, textColor = null))
}

/**
 * Bump when the app changes how the text is laid out (Readium CSS properties, columns, fonts, the
 * stylesheet of converted FB2 books…), so screen pages counted before are counted again. Readium
 * updates are taken care of by its version.
 */
private const val LAYOUT_VERSION = 3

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

/** Screen pages per resource already counted, by book and [PageLayout], kept on disk. */
class ScreenPagesCache(private val dir: File) {
    private val serializer = EpubPreferencesSerializer()

    suspend fun get(bookId: Long, layout: PageLayout, resources: Int): List<Int>? = withContext(Dispatchers.IO) {
        val json = read(bookId) ?: return@withContext null
        val array = json.optJSONArray(layout.id(serializer)) ?: return@withContext null
        List(array.length()) { array.getInt(it) }.takeIf { it.size == resources }
    }

    suspend fun put(bookId: Long, layout: PageLayout, counts: List<Int>) = withContext(Dispatchers.IO) {
        val json = read(bookId) ?: JSONObject()
        val id = layout.id(serializer)
        json.remove(id)
        // Keys keep their insertion order: drop the oldest layouts.
        while (json.length() >= MAX_LAYOUTS) json.remove(json.keys().next())
        json.put(id, JSONArray(counts))
        dir.mkdirs()
        runCatching { File(dir, "$bookId.json").writeText(json.toString()) }
    }

    private fun read(bookId: Long): JSONObject? =
        runCatching { JSONObject(File(dir, "$bookId.json").readText()) }.getOrNull()

    private companion object {
        const val MAX_LAYOUTS = 8
    }
}

/**
 * Counts how many screens each resource takes, by opening the book in a second Readium navigator
 * laid out like the visible one but never shown ([container], under the real one, fully transparent),
 * and going through it resource by resource.
 */
class ScreenPaginator(
    private val activity: FragmentActivity,
    private val container: FragmentContainerView,
    private val cache: ScreenPagesCache,
) {
    /**
     * Screen pages of each resource in the reading order, from the cache or measured now.
     * [onMeasuring] gets true when measuring starts, which takes a while, and false when it ends or is cancelled.
     */
    suspend fun count(
        session: ReaderSession,
        layout: PageLayout,
        configuration: EpubNavigatorFragment.Configuration,
        onMeasuring: (Boolean) -> Unit,
    ): List<Int> {
        val readingOrder = session.publication.readingOrder
        cache.get(session.book.id, layout, readingOrder.size)?.let { return it }
        onMeasuring(true)
        val counts = try {
            measure(session, layout, configuration)
        } finally {
            onMeasuring(false)
        }
        cache.put(session.book.id, layout, counts)
        return counts
    }

    private suspend fun measure(
        session: ReaderSession,
        layout: PageLayout,
        configuration: EpubNavigatorFragment.Configuration,
    ): List<Int> {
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
            readingOrder.forEachIndexed { i, link ->
                if (i > 0) fragment.go(link, animated = false)
                counts += awaitPages(events, link)
            }
            return fillGaps(counts, session, readingOrder)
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
    }
}

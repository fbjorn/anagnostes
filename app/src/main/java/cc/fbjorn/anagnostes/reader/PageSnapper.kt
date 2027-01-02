@file:OptIn(ExperimentalReadiumApi::class)

package cc.fbjorn.anagnostes.reader

import android.animation.ValueAnimator
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.webkit.WebView
import androidx.core.view.descendants
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Layout
import org.readium.r2.shared.publication.Publication
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Puts the page back in place after a swipe too short for Readium to notice.
 *
 * WebView starts scrolling after half the distance Readium takes for a swipe. A finger lifted in
 * between leaves the page a little to the side, with uneven margins, as Readium only aligns pages
 * after its own swipes. So once the finger is up and the text has stopped moving (Readium's page
 * turns are left to finish), a page that is still off goes to the nearest position.
 *
 * Pass every touch of the activity to [onTouch]. [container] holds the navigator. [isPaged] tells
 * whether the text is in pages now; what scrolls freely stays where it was left.
 */
class PageSnapper(private val container: ViewGroup, private val isPaged: () -> Boolean) {

    private var animator: ValueAnimator? = null
    private var lastX = 0
    private var stillSince = 0L

    private val watch = object : Runnable {
        override fun run() {
            val page = visiblePage() ?: return
            val now = SystemClock.uptimeMillis()
            if (page.scrollX != lastX) {
                lastX = page.scrollX
                stillSince = now
            }
            if (now - stillSince < STILL_MS) container.postOnAnimation(this) else snap(page)
        }
    }

    fun onTouch(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> stop()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                stop()
                if (!isPaged()) return
                lastX = visiblePage()?.scrollX ?: return
                stillSince = SystemClock.uptimeMillis()
                container.postOnAnimation(watch)
            }
        }
    }

    /** Finishes a snap at once: a tap turning the page from halfway could end up on the same page. */
    private fun stop() {
        container.removeCallbacks(watch)
        animator?.end()
        animator = null
    }

    private fun snap(page: WebView) {
        if (page.width <= 0) return
        val from = page.scrollX
        val to = (from / page.width.toFloat()).roundToInt() * page.width
        // A pixel off is rounding, not a swipe.
        if (abs(to - from) <= 1) return
        animator = ValueAnimator.ofInt(from, to).apply {
            duration = SNAP_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener { page.scrollTo(it.animatedValue as Int, page.scrollY) }
            start()
        }
    }

    /** The chapter on screen; the navigator keeps the ones before and after it loaded too. */
    private fun visiblePage(): WebView? {
        val area = Rect()
        if (!container.getGlobalVisibleRect(area)) return null
        val bounds = Rect()
        return container.descendants.filterIsInstance<WebView>()
            .firstOrNull { it.getGlobalVisibleRect(bounds) && bounds.contains(area.centerX(), area.centerY()) }
    }

    companion object {
        /** How long the text has to stay still: WebView scrolls a few frames behind the finger. */
        private const val STILL_MS = 80L
        private const val SNAP_MS = 150L

        /**
         * Not in scroll mode, which vertical Japanese or Chinese text is always in and scrolls
         * sideways, nor in fixed-layout books, which are zoomed and moved around.
         */
        fun isPaged(navigator: EpubNavigatorFragment?, publication: Publication?): Boolean =
            navigator != null && !navigator.settings.value.scroll &&
                publication?.metadata?.layout != Layout.FIXED
    }
}

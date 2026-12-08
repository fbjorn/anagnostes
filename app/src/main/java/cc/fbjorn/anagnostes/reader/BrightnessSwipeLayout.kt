package cc.fbjorn.anagnostes.reader

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * Root of the reader: takes vertical swipes that start near the left or right edge of the screen
 * and turns them into brightness changes, before the navigator or the Compose overlay see them.
 *
 * Taps and horizontal swipes on the edges are left alone, so they still turn pages. Swiping below
 * the darkest level hands brightness back to the system.
 */
class BrightnessSwipeLayout(context: Context) : FrameLayout(context) {

    /** Whether a swipe may start now (setting on, no menu or sheet open). */
    var isGestureEnabled: () -> Boolean = { false }

    /** Brightness when a swipe starts: 0..1, or [SYSTEM] for the system's own. */
    var currentLevel: () -> Float = { SYSTEM }

    /** Called while swiping with the new level ([SYSTEM] below the darkest), then once with null when the finger lifts. */
    var onLevelChanged: (Float?) -> Unit = {}

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private var downX = 0f
    private var downY = 0f
    private var candidate = false
    private var dragging = false
    private var lastY = 0f
    /** Running level; drops below 0 into the "system" zone. */
    private var level = 0f

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                dragging = false
                candidate = isGestureEnabled() && (ev.x < width * EDGE || ev.x > width * (1 - EDGE))
            }
            MotionEvent.ACTION_POINTER_DOWN -> candidate = false
            MotionEvent.ACTION_MOVE -> if (candidate) {
                val dx = abs(ev.x - downX)
                val dy = abs(ev.y - downY)
                if (dy > touchSlop && dy > dx * 2) {
                    startDrag(ev.y)
                    return true
                }
                if (dx > touchSlop) candidate = false
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> candidate = false
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!dragging) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                // A swipe over most of the screen height goes through the whole range.
                level = (level + (lastY - event.y) / (height * TRAVEL)).coerceIn(SYSTEM_ZONE, 1f)
                lastY = event.y
                onLevelChanged(if (level < 0f) SYSTEM else level.coerceAtLeast(MIN_LEVEL))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                onLevelChanged(null)
            }
        }
        return true
    }

    private fun startDrag(y: Float) {
        dragging = true
        candidate = false
        lastY = y
        val start = currentLevel()
        level = if (start < 0f) systemLevel() else start
        parent?.requestDisallowInterceptTouchEvent(true)
    }

    /** The system brightness setting as 0..1, as a starting point when the app doesn't override it. */
    private fun systemLevel(): Float = runCatching {
        android.provider.Settings.System.getInt(context.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS) / 255f
    }.getOrDefault(0.5f).coerceIn(MIN_LEVEL, 1f)

    companion object {
        /** Brightness left to the system ([android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE]). */
        const val SYSTEM = -1f
        const val MIN_LEVEL = 0.01f

        /** Share of the width on each side where a swipe starts. */
        private const val EDGE = 0.2f
        /** Share of the height a swipe needs to cover the whole range. */
        private const val TRAVEL = 0.7f
        /** How far below the darkest level the swipe must go to switch to system brightness. */
        private const val SYSTEM_ZONE = -0.08f
    }
}

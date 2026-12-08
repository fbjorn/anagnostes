package cc.fbjorn.anagnostes.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * A faint paper-like grain drawn over the whole page (text, margins and the page counter strip
 * alike, so there is no seam), whatever the reading colours: light and dark specks that barely
 * lighten or darken what is under them. It never takes touches.
 */
class PaperTextureView(context: Context) : View(context) {

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        shader = BitmapShader(grain(), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
            // One speck about a dp wide, softened by the bitmap filtering.
            val scale = resources.displayMetrics.density.coerceAtLeast(1f)
            setLocalMatrix(Matrix().apply { setScale(scale, scale) })
        }
    }

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setWillNotDraw(false)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawPaint(paint)
    }

    private companion object {
        const val SIZE = 128
        /** Coarse blotches every this many specks, for an uneven, fibrous look rather than TV static. */
        const val BLOTCH = 8
        /** Strongest speck, out of 255: a few percent lighter or darker than the page. */
        const val MAX_ALPHA = 16

        /** A tile that repeats without seams: fine random specks plus smooth blotches. */
        fun grain(): Bitmap {
            val random = Random(42)
            val grid = SIZE / BLOTCH
            val coarse = Array(grid) { FloatArray(grid) { random.nextFloat() * 2 - 1 } }
            fun blotch(x: Int, y: Int): Float {
                val gx = x.toFloat() / BLOTCH
                val gy = y.toFloat() / BLOTCH
                val x0 = floor(gx).toInt()
                val y0 = floor(gy).toInt()
                val tx = smooth(gx - x0)
                val ty = smooth(gy - y0)
                fun at(i: Int, j: Int) = coarse[Math.floorMod(j, grid)][Math.floorMod(i, grid)]
                val top = at(x0, y0) + (at(x0 + 1, y0) - at(x0, y0)) * tx
                val bottom = at(x0, y0 + 1) + (at(x0 + 1, y0 + 1) - at(x0, y0 + 1)) * tx
                return top + (bottom - top) * ty
            }
            val pixels = IntArray(SIZE * SIZE)
            for (y in 0 until SIZE) for (x in 0 until SIZE) {
                val v = (0.65f * (random.nextFloat() * 2 - 1) + 0.35f * blotch(x, y)).coerceIn(-1f, 1f)
                val alpha = (abs(v) * MAX_ALPHA).roundToInt()
                pixels[y * SIZE + x] = if (v > 0) Color.argb(alpha, 255, 255, 255) else Color.argb(alpha, 0, 0, 0)
            }
            return Bitmap.createBitmap(pixels, SIZE, SIZE, Bitmap.Config.ARGB_8888)
        }

        fun smooth(t: Float) = t * t * (3 - 2 * t)
    }
}

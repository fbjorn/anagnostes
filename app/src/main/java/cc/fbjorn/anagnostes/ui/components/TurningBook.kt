package cc.fbjorn.anagnostes.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

private const val TURN_MS = 1100
private const val REST_MS = 350
private const val SWAY_MS = 4600

/** An open book whose pages keep turning under a wandering magnifying glass: the app's sign for "waiting for a catalog". */
@Composable
fun TurningBook(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "book")
    val turn by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            keyframes {
                durationMillis = TURN_MS + REST_MS
                0f at 0 using FastOutSlowInEasing
                1f at TURN_MS
            },
        ),
        label = "page",
    )
    val sway by transition.animateFloat(
        initialValue = 0f,
        targetValue = 2 * PI.toFloat(),
        animationSpec = infiniteRepeatable(tween(SWAY_MS, easing = LinearEasing)),
        label = "glass",
    )
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    val paper = if (dark) colors.surfaceContainerHighest else colors.surfaceContainerLowest
    val shadow = if (dark) colors.outlineVariant else colors.surfaceContainerHighest
    val cover = if (dark) colors.outline else colors.primary
    val text = colors.outline.copy(alpha = 0.55f)

    val edge = colors.outline
    val background = colors.background
    val rim = colors.primary

    fun DrawScope.book() {
        for (side in listOf(-1f, 1f)) {
            drawPath(sheet(side * 1.06f, lift = 0f, drop = 5.dp.toPx()), cover)
            // The pages beneath, seen as a thin stack.
            page(side * 1.02f, 0f, 2.5.dp.toPx(), shadow, edge, null)
            page(side, 0f, 0f, paper, edge, text)
        }
        if (turn > 0f && turn < 1f) {
            val angle = turn * PI.toFloat()
            // Darkest when it stands upright, edge to the light.
            page(cos(angle), sin(angle), 0f, lerp(paper, shadow, sin(angle)), edge, text)
        }
    }

    Canvas(modifier.size(width = 136.dp, height = 124.dp)) {
        // The glass hangs below the book, which keeps to the upper part.
        inset(left = 0f, top = 0f, right = 0f, bottom = 20.dp.toPx()) { book() }

        // A flat figure of eight along the lower half of the pages.
        val center = Offset(
            x = size.width * (0.5f + 0.2f * sin(sway)),
            y = 78.dp.toPx() + 4.dp.toPx() * sin(2 * sway),
        )
        val radius = 17.dp.toPx()
        val lens = Path().apply { addOval(Rect(center, radius)) }
        clipPath(lens) {
            drawPath(lens, background)
            scale(LENS_ZOOM, pivot = center) {
                inset(left = 0f, top = 0f, right = 0f, bottom = 20.dp.toPx()) { book() }
            }
        }
        val diagonal = Offset(0.7071f, 0.7071f)
        drawLine(
            rim,
            start = center + diagonal * (radius + 1.dp.toPx()),
            end = center + diagonal * (radius + 16.dp.toPx()),
            strokeWidth = 5.dp.toPx(),
            cap = StrokeCap.Round,
        )
        drawCircle(rim, radius, center, style = Stroke(2.5.dp.toPx()))
    }
}

/**
 * A point of a page: [u] goes from the spine (0) to the outer edge (1), [v] from top to bottom.
 * [reach] is how far the page extends sideways, -1 (flat on the left) to 1 (flat on the right);
 * [lift] is how high its outer edge is raised.
 */
private fun DrawScope.pagePoint(u: Float, v: Float, reach: Float, lift: Float, drop: Float): Offset {
    val top = size.height * 0.27f
    val height = size.height * 0.62f
    val swell = size.height * 0.07f * sin(PI.toFloat() * u.pow(0.7f))
    return Offset(
        x = size.width / 2 + size.width * 0.45f * reach * u,
        y = top + height * v - swell - size.height * 0.2f * lift * u.pow(1.5f) + drop,
    )
}

/** Appends the line across the page at height [v] from [from] to [to]. */
private fun DrawScope.addLine(path: Path, v: Float, from: Float, to: Float, reach: Float, lift: Float, drop: Float, start: Boolean) {
    for (i in 0..STEPS) {
        val p = pagePoint(from + (to - from) * i / STEPS, v, reach, lift, drop)
        if (i == 0 && start) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
    }
}

private fun DrawScope.sheet(reach: Float, lift: Float, drop: Float) = Path().apply {
    addLine(this, 0f, 0f, 1f, reach, lift, drop, start = true)
    addLine(this, 1f, 1f, 0f, reach, lift, drop, start = false)
    close()
}

private fun DrawScope.page(reach: Float, lift: Float, drop: Float, fill: Color, edge: Color, text: Color?) {
    val sheet = sheet(reach, lift, drop)
    drawPath(sheet, fill)
    drawPath(sheet, edge, style = Stroke(1.dp.toPx(), join = StrokeJoin.Round))
    if (text == null) return
    val lines = Path()
    LINE_ENDS.forEachIndexed { i, end ->
        addLine(lines, 0.17f + 0.165f * i, 0.16f, end, reach, lift, drop, start = true)
    }
    drawPath(lines, text, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
}

private const val LENS_ZOOM = 1.5f
private const val STEPS = 14
private val LINE_ENDS = listOf(0.86f, 0.86f, 0.62f, 0.86f, 0.74f)

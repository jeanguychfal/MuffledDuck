package com.muffledduck.app.ui.tracks

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.tracks.WaveformGeometry
import kotlin.math.roundToInt

private val COLUMN_WIDTH = 1.dp
private val FLAT_LINE = 2.dp

/** A mouse does not shake as a finger does. */
internal val MOUSE_SLOP = 2.dp

/**
 * The system took the touch, for its back gesture for instance: Compose then ends it with a change that is consumed
 * already. This is not a release.
 */
internal val PointerInputChange.takenAway: Boolean get() = !pressed && isConsumed

/** A finger must move further than a mouse to start a drag. */
internal fun AwaitPointerEventScope.slop(type: PointerType): Float =
    if (type == PointerType.Mouse) MOUSE_SLOP.toPx() else viewConfiguration.touchSlop

/**
 * The shape of the sound of [view], mirrored around the middle, filling the size. The columns are computed again only
 * when the peaks, the view or the size change: what is drawn over it, the cursor first, leaves them alone.
 */
@Composable
internal fun WaveShape(
    peaks: FloatArray,
    numFrames: Long,
    view: FrameRange,
    scale: Float,
    margin: Dp,
    onColumns: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val color = MaterialTheme.colorScheme.secondary
    val shape = remember(peaks, numFrames, view, scale, margin, color) {
        Modifier.drawWithCache {
            val left = margin.toPx()
            val drawn = maxOf(0f, size.width - 2 * left)
            val count = if (numFrames > 0) (drawn / COLUMN_WIDTH.toPx()).roundToInt() else 0
            val columns = WaveformGeometry(view, size.width, left).columns(peaks, numFrames, count)
            onColumns()
            val width = drawn / maxOf(1, count)
            val middle = size.height / 2
            val path = Path()
            for (column in columns.indices) {
                val half = maxOf(FLAT_LINE.toPx() / 2, minOf(1f, columns[column] * scale) * middle)
                val x = left + column * width
                path.addRect(Rect(x, middle - half, x + width, middle + half))
            }
            onDrawBehind { drawPath(path, color) }
        }
    }
    Spacer(Modifier.fillMaxSize().then(modifier).then(shape))
}

/**
 * Draws only where the sound is, for a [view] that starts before it or ends after it: nothing there, not even the flat
 * line of silence. At least [least] wide, so that a very short sound is seen.
 */
internal fun Modifier.onlySound(view: FrameRange, numFrames: Long, margin: Dp, least: Dp = 0.dp): Modifier =
    drawWithContent {
        val edge = margin.toPx()
        val geometry = WaveformGeometry(view, size.width, edge)
        val start = geometry.xOf(0)
        val left = maxOf(edge, start)
        val right = minOf(size.width - edge, maxOf(geometry.xOf(numFrames), start + least.toPx()))
        if (right > left) {
            clipRect(left = left, right = right) { this@drawWithContent.drawContent() }
        }
    }

package com.muffledduck.app.ui.tracks

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TimeLine
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.tracks.Viewport
import com.muffledduck.app.tracks.WaveformGeometry
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.phrase
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.coroutines.flow.StateFlow

private val HEIGHT = 48.dp

/** Room for the frame's line at the two ends. */
private val INSET = 2.dp
private val FRAME = 2.dp

/** The frame of a short view on a long time line is still seen. */
private val SMALLEST_FRAME = 6.dp

/** A drag this close to the frame holds it. */
private val FRAME_REACH = 8.dp

/** The bars of the tracks, one row each, in the middle: at most this high, and thinner with many tracks. */
private val ROW = 8.dp
private val BAR = 4.dp
private val ROWS_PADDING = 4.dp
private val SHORTEST_BAR = 2.dp
private const val BACKGROUND_ALPHA = 0.06f
private const val FRAME_ALPHA = 0.14f
private const val OTHER_ALPHA = 0.45f
private const val MUTED_ALPHA = 0.2f

/**
 * Always the whole time line: a bar for each track, the current one brighter, the cursor's line and a frame around the
 * visible part. A tap centers the view there, a drag moves it. [onShow] gets a view in ticks.
 */
@Composable
internal fun Navigator(
    state: TracksState,
    cursor: StateFlow<Long>,
    onShow: (FrameRange) -> Unit,
    modifier: Modifier = Modifier,
) {
    val current = rememberUpdatedState(state)
    val show = rememberUpdatedState(onShow)
    val color = MaterialTheme.colorScheme.onSurface
    val bright = MaterialTheme.colorScheme.primary
    val other = MaterialTheme.colorScheme.secondary
    val at by cursor.collectAsState()
    val label = phrase(Phrases.overviewLabel, TimeLine.text(state.view.first), TimeLine.text(state.view.end))
    Box(
        modifier
            .fillMaxWidth()
            .height(HEIGHT)
            .background(color.copy(alpha = BACKGROUND_ALPHA))
            .testTag("navigator")
            .semantics {
                contentDescription = label
                if (!state.ready) {
                    disabled()
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val start = current.value
                    val mouse = down.type == PointerType.Mouse
                    if (!start.ready || (mouse && !currentEvent.buttons.isPrimaryPressed)) {
                        return@awaitEachGesture
                    }
                    down.consume()
                    val whole = start.whole
                    val geometry = WaveformGeometry(FrameRange(0, whole), size.width.toFloat(), INSET.toPx())
                    val length = start.view.end - start.view.first
                    val centered = geometry.frameAt(down.position.x) - length / 2
                    val held = down.position.x >= geometry.xOf(start.view.first) - FRAME_REACH.toPx() &&
                        down.position.x <= geometry.xOf(start.view.end) + FRAME_REACH.toPx()
                    // A frame that is held moves with the finger; otherwise it first comes to it.
                    val from = if (held) start.view.first else Viewport.moveTo(start.view, centered, whole).first
                    val drawn = maxOf(1f, size.width - 2 * INSET.toPx())
                    var dragging = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        // Neither a tap nor the end of a drag: the frame stays where it is.
                        if (change.takenAway) {
                            break
                        }
                        val released = !change.pressed || (mouse && !event.buttons.isPrimaryPressed)
                        val now = current.value
                        if (abs(change.position.x - down.position.x) > slop(down.type)) {
                            dragging = true
                        }
                        change.consume()
                        if (now.ready && now.whole == whole) {
                            if (dragging) {
                                val by = (change.position.x - down.position.x) / drawn * whole.toDouble()
                                show.value(Viewport.moveTo(start.view, from + by.roundToLong(), whole))
                            } else if (released) {
                                show.value(Viewport.moveTo(start.view, centered, whole))
                            }
                        }
                        if (released) {
                            break
                        }
                    }
                }
            },
    ) {
        Spacer(Modifier.fillMaxSize().drawBehind { drawBars(state, bright, other) })
        Spacer(
            Modifier.fillMaxSize().drawBehind {
                val geometry = WaveformGeometry(FrameRange(0, state.whole), size.width, INSET.toPx())
                val line = FRAME.toPx()
                if (at in 0..state.whole) {
                    drawRect(color, Offset(geometry.xOf(at) - line / 2, 0f), Size(line, size.height))
                }
                val first = geometry.xOf(state.view.first)
                val end = geometry.xOf(state.view.end)
                val width = maxOf(SMALLEST_FRAME.toPx(), end - first)
                val left = ((first + end - width) / 2).coerceIn(line / 2, maxOf(line / 2, size.width - width - line / 2))
                val topLeft = Offset(left, line / 2)
                val area = Size(width, size.height - line)
                drawRect(color.copy(alpha = FRAME_ALPHA), topLeft, area)
                drawRect(color, topLeft, area, style = Stroke(line))
            },
        )
    }
}

private fun DrawScope.drawBars(state: TracksState, bright: Color, other: Color) {
    val count = state.tracks.size
    if (count == 0) {
        return
    }
    val geometry = WaveformGeometry(FrameRange(0, state.whole), size.width, INSET.toPx())
    val row = minOf(ROW.toPx(), (size.height - 2 * ROWS_PADDING.toPx()) / count)
    val bar = minOf(BAR.toPx(), maxOf(1f, row - 1.dp.toPx()))
    val top = (size.height - count * row) / 2
    for ((index, track) in state.tracks.withIndex()) {
        val left = geometry.xOf(track.start)
        val width = maxOf(SHORTEST_BAR.toPx(), geometry.xOf(track.end) - left)
        val shade = if (track.id == state.currentId) bright else other.copy(alpha = OTHER_ALPHA)
        val color = if (track.muted) shade.copy(alpha = MUTED_ALPHA) else shade
        drawRect(color, Offset(left, top + index * row + (row - bar) / 2), Size(width, bar))
    }
}

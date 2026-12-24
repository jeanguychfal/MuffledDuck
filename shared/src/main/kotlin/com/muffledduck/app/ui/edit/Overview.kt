package com.muffledduck.app.ui.edit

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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.muffledduck.app.edit.EditState
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.edit.Viewport
import com.muffledduck.app.edit.WaveformGeometry
import com.muffledduck.app.edit.editTime
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.phrase
import com.muffledduck.app.ui.tracks.WaveShape
import com.muffledduck.app.ui.tracks.slop
import com.muffledduck.app.ui.tracks.takenAway
import kotlin.math.abs
import kotlin.math.roundToLong

private val HEIGHT = 48.dp

/** Room for the frame's line at the two ends. */
private val INSET = 2.dp
private val FRAME = 2.dp

/** The frame of a short view in a long recording is still seen. */
private val SMALLEST_FRAME = 6.dp

/** A drag this close to the frame holds it. */
private val FRAME_REACH = 8.dp
private const val BACKGROUND_ALPHA = 0.06f
private const val FRAME_ALPHA = 0.14f

/**
 * The whole recording, with a frame around the visible part. A tap centers the view there, a drag moves it.
 * [onColumns] is called each time the columns of the shape are computed.
 */
@Composable
internal fun Overview(
    state: EditState,
    onShow: (FrameRange) -> Unit,
    modifier: Modifier = Modifier,
    onColumns: () -> Unit = {},
) {
    val current = rememberUpdatedState(state)
    val show = rememberUpdatedState(onShow)
    val color = MaterialTheme.colorScheme.onSurface
    val label = phrase(
        Phrases.overviewLabel,
        editTime(state.view.first, state.sampleRate),
        editTime(state.view.end, state.sampleRate),
    )
    Box(
        modifier
            .fillMaxWidth()
            .height(HEIGHT)
            .background(color.copy(alpha = BACKGROUND_ALPHA))
            .testTag("overview")
            .semantics {
                contentDescription = label
                if (!state.touchable) {
                    disabled()
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val start = current.value
                    val mouse = down.type == PointerType.Mouse
                    if (!start.touchable || (mouse && !currentEvent.buttons.isPrimaryPressed)) {
                        return@awaitEachGesture
                    }
                    down.consume()
                    val whole = FrameRange(0, start.numFrames)
                    val geometry = WaveformGeometry(whole, size.width.toFloat(), INSET.toPx())
                    val length = start.view.end - start.view.first
                    val centered = geometry.frameAt(down.position.x) - length / 2
                    val held = down.position.x >= geometry.xOf(start.view.first) - FRAME_REACH.toPx() &&
                        down.position.x <= geometry.xOf(start.view.end) + FRAME_REACH.toPx()
                    // A frame that is held moves with the finger; otherwise it first comes to it.
                    val from = if (held) start.view.first else Viewport.moveTo(start.view, centered, start.numFrames).first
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
                        if (now.touchable && now.numFrames == start.numFrames) {
                            if (dragging) {
                                val by = ((change.position.x - down.position.x) / drawn * start.numFrames)
                                show.value(Viewport.moveTo(start.view, from + by.roundToLong(), start.numFrames))
                            } else if (released) {
                                show.value(Viewport.moveTo(start.view, centered, start.numFrames))
                            }
                        }
                        if (released) {
                            break
                        }
                    }
                }
            },
    ) {
        val whole = FrameRange(0, state.numFrames)
        WaveShape(state.peaks, state.numFrames, whole, state.scale, INSET, onColumns)
        Spacer(
            Modifier.fillMaxSize().drawBehind {
                if (state.numFrames > 0) {
                    val geometry = WaveformGeometry(whole, size.width, INSET.toPx())
                    val first = geometry.xOf(state.view.first)
                    val end = geometry.xOf(state.view.end)
                    val width = maxOf(SMALLEST_FRAME.toPx(), end - first)
                    val line = FRAME.toPx()
                    val left = ((first + end - width) / 2).coerceIn(line / 2, maxOf(line / 2, size.width - width - line / 2))
                    val topLeft = Offset(left, line / 2)
                    val area = Size(width, size.height - line)
                    drawRect(color.copy(alpha = FRAME_ALPHA), topLeft, area)
                    drawRect(color, topLeft, area, style = Stroke(line))
                }
            },
        )
    }
}

package com.muffledduck.app.ui.edit

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.muffledduck.app.edit.EditPhase
import com.muffledduck.app.edit.EditState
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.edit.Selections
import com.muffledduck.app.edit.Viewport
import com.muffledduck.app.edit.WaveformGeometry
import com.muffledduck.app.edit.editTime
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.phrase
import com.muffledduck.app.ui.tuner.dimColor
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** On both sides, so that the start and the end can be reached without the phone's back gesture. */
private val MARGIN = 24.dp
private val COLUMN_WIDTH = 1.dp
private val FLAT_LINE = 2.dp
private val GRIP_RADIUS = 16.dp
private val GRIP_REACH = 24.dp
private val SNAP = 8.dp
private val BORDER = 2.dp
private val CURSOR = 2.dp

/** A mouse does not shake as a finger does. */
private val MOUSE_SLOP = 2.dp
private const val NOTCH_ZOOM = 1.25
private const val SELECTION_ALPHA = 0.25f

private enum class Edge { Start, End }

private class Actions(
    val tap: (Long) -> Unit,
    val select: (FrameRange) -> Unit,
    val removeSelection: () -> Unit,
    val show: (FrameRange) -> Unit,
)

/**
 * Whether touches do anything: not while the sound is opened or changed, as its length is about to change, nor during
 * a take.
 */
internal val EditState.touchable: Boolean get() = phase == EditPhase.Ready && !busy && !blocked && numFrames > 0

/**
 * The system took the touch, for its back gesture for instance: Compose then ends it with a change that is consumed
 * already. This is not a release.
 */
internal val PointerInputChange.takenAway: Boolean get() = !pressed && isConsumed

/** A finger must move further than a mouse to start a drag. */
internal fun AwaitPointerEventScope.slop(type: PointerType): Float =
    if (type == PointerType.Mouse) MOUSE_SLOP.toPx() else viewConfiguration.touchSlop

/**
 * The visible part of the recording, its times above its two ends, with the selection, its grips and the cursor.
 * [onColumns] is called each time the columns of the shape are computed.
 */
@Composable
internal fun Waveform(
    state: EditState,
    onTap: (Long) -> Unit,
    onSelect: (FrameRange) -> Unit,
    onRemoveSelection: () -> Unit,
    onShow: (FrameRange) -> Unit,
    modifier: Modifier = Modifier,
    onColumns: () -> Unit = {},
) {
    val current = rememberUpdatedState(state)
    val actions = rememberUpdatedState(Actions(onTap, onSelect, onRemoveSelection, onShow))
    val primary = MaterialTheme.colorScheme.primary
    val cursorColor = MaterialTheme.colorScheme.onSurface
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(horizontal = MARGIN), horizontalArrangement = Arrangement.SpaceBetween) {
            ViewTime(state.view.first, state.sampleRate, "view_start")
            ViewTime(state.view.end, state.sampleRate, "view_end")
        }
        Box(
            Modifier.fillMaxWidth().weight(1f).testTag("waveform")
                .waveformSemantics(state, onTap, onSelect, onRemoveSelection)
                .gestures(current, actions)
                .wheel(current, actions),
        ) {
            Spacer(Modifier.fillMaxSize().drawBehind { drawSelection(state, primary.copy(alpha = SELECTION_ALPHA)) })
            WaveShape(state.peaks, state.numFrames, state.view, state.scale, MARGIN, onColumns)
            Spacer(
                Modifier.fillMaxSize().drawBehind {
                    drawCursor(state, cursorColor)
                    drawGrips(state, primary)
                },
            )
        }
    }
}

@Composable
private fun ViewTime(frames: Long, sampleRate: Int, tag: String) {
    Text(
        editTime(frames, sampleRate),
        modifier = Modifier.testTag(tag),
        style = MaterialTheme.typography.bodySmall,
        color = dimColor(),
    )
}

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
    Spacer(Modifier.fillMaxSize().then(shape))
}

private fun DrawScope.geometry(view: FrameRange): WaveformGeometry = WaveformGeometry(view, size.width, MARGIN.toPx())

/** The selected part of the view. */
private fun DrawScope.drawSelection(state: EditState, color: Color) {
    val selection = state.selection ?: return
    val first = maxOf(selection.first, state.view.first)
    val end = minOf(selection.end, state.view.end)
    if (end <= first) {
        return
    }
    val geometry = geometry(state.view)
    val left = geometry.xOf(first)
    drawRect(color, Offset(left, 0f), Size(geometry.xOf(end) - left, size.height))
}

private fun DrawScope.drawCursor(state: EditState, color: Color) {
    if (state.numFrames <= 0 || state.cursor !in state.view.first..state.view.end) {
        return
    }
    val x = geometry(state.view).xOf(state.cursor)
    drawRect(color, Offset(x - CURSOR.toPx() / 2, 0f), Size(CURSOR.toPx(), size.height))
}

/** The borders of the selection and their grips, each only if it is in the view. */
private fun DrawScope.drawGrips(state: EditState, color: Color) {
    val selection = state.selection ?: return
    val geometry = geometry(state.view)
    val radius = GRIP_RADIUS.toPx()
    for (edge in Edge.entries) {
        val frame = if (edge == Edge.Start) selection.first else selection.end
        if (frame !in state.view.first..state.view.end) {
            continue
        }
        // Border and grip are outside the selection, so that the two stay apart when it is short.
        val x = geometry.xOf(frame)
        val border = BORDER.toPx()
        drawRect(color, Offset(if (edge == Edge.Start) x - border else x, 0f), Size(border, size.height))
        drawArc(
            color,
            startAngle = if (edge == Edge.Start) 90f else 270f,
            sweepAngle = 180f,
            useCenter = true,
            topLeft = Offset(x - radius, size.height - 2 * radius),
            size = Size(2 * radius, 2 * radius),
        )
    }
}

/** The grip to move from [position]: one within reach, the nearer of two. */
private fun AwaitPointerEventScope.gripAt(state: EditState, position: Offset): Edge? {
    val selection = state.selection ?: return null
    val geometry = WaveformGeometry(state.view, size.width.toFloat(), MARGIN.toPx())
    val radius = GRIP_RADIUS.toPx()
    var nearest: Edge? = null
    var best = GRIP_REACH.toPx()
    for (edge in Edge.entries) {
        val frame = if (edge == Edge.Start) selection.first else selection.end
        if (frame !in state.view.first..state.view.end) {
            continue
        }
        // The middle of the half disc.
        val side = if (edge == Edge.Start) -radius / 2 else radius / 2
        val distance = (position - Offset(geometry.xOf(frame) + side, size.height - radius)).getDistance()
        if (distance <= best) {
            best = distance
            nearest = edge
        }
    }
    return nearest
}

/** Tap, drag to select or to move a grip, and two fingers to zoom and scroll. */
private fun Modifier.gestures(state: State<EditState>, actions: State<Actions>): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val start = state.value
        val mouse = down.type == PointerType.Mouse
        if (!start.touchable || (mouse && !currentEvent.buttons.isPrimaryPressed)) {
            return@awaitEachGesture
        }
        val drag = Drag(start, down, gripAt(start, down.position))
        var pinch: Pinch? = null
        var event = currentEvent
        while (true) {
            val fingers = event.changes.filter { it.pressed }
            val now = state.value
            if (pinch != null || fingers.size >= 2) {
                if (pinch == null) {
                    drag.putBack(now, actions.value)
                }
                if (fingers.size >= 2 && now.touchable) {
                    if (pinch == null || !pinch.isOf(fingers)) {
                        pinch = Pinch(this, fingers[0], fingers[1], now)
                    } else {
                        pinch.move(this, fingers[0], fingers[1], now, actions.value)
                    }
                }
            } else {
                val change = event.changes.firstOrNull { it.id == down.id }
                val released = change == null || !change.pressed || (mouse && !event.buttons.isPrimaryPressed)
                if (change != null && change.takenAway) {
                    drag.putBack(now, actions.value)
                } else if (change != null && now.touchable && now.numFrames == start.numFrames) {
                    drag.move(this, change.position, now, actions.value)
                    if (released) {
                        drag.release(this, change.position, now, actions.value)
                    }
                }
                if (released) {
                    event.changes.forEach { it.consume() }
                    break
                }
            }
            event.changes.forEach { it.consume() }
            if (fingers.isEmpty()) {
                break
            }
            event = awaitPointerEvent()
        }
    }
}

/** What one finger, or the mouse, does from [down] on: [start] is the editor at that moment. */
private class Drag(
    private val start: EditState,
    private val down: PointerInputChange,
    private val grip: Edge?,
) {
    private var moved = false
    private var selecting = false

    /** The selection last asked for. */
    private var sent: FrameRange? = if (grip == null) null else start.selection
    private var changed = false
    private var from = 0L
    private var offset: Float? = null

    fun move(scope: AwaitPointerEventScope, position: Offset, state: EditState, actions: Actions) {
        val slop = scope.slop(down.type)
        if ((position - down.position).getDistance() > slop) {
            moved = true
        }
        if (!selecting && abs(position.x - down.position.x) > slop) {
            selecting = true
            // Where the finger went down, on the view of that moment.
            val geometry = geometry(scope, start.view)
            from = geometry.frameAt(down.position.x)
            val selection = start.selection
            if (grip != null && selection != null) {
                // A grip does not jump to the finger.
                offset = down.position.x - geometry.xOf(if (grip == Edge.Start) selection.first else selection.end)
            }
        }
        if (selecting) {
            send(range(scope, position.x, state), actions)
        }
    }

    /** A drag ends near an end of the recording: it goes there. Without a drag, this is a tap, unless on a grip. */
    fun release(scope: AwaitPointerEventScope, position: Offset, state: EditState, actions: Actions) {
        if (!selecting) {
            // A tap on a grip does nothing.
            if (!moved && grip == null) {
                actions.tap(geometry(scope, state.view).frameAt(down.position.x))
            }
            return
        }
        val range = range(scope, position.x, state)
        val drawn = maxOf(1f, scope.size.width - 2 * with(scope) { MARGIN.toPx() })
        val within = (with(scope) { SNAP.toPx() } / drawn * (state.view.end - state.view.first)).roundToLong()
        val snapped = Selections.snapped(range, within, state.numFrames, state.minFrames)
        send(
            when (grip) {
                Edge.Start -> FrameRange(snapped.first, range.end)
                Edge.End -> FrameRange(range.first, snapped.end)
                null -> snapped
            },
            actions,
        )
    }

    /** A second finger, or a touch taken away: the selection and the cursor of before the drag come back. */
    fun putBack(state: EditState, actions: Actions) {
        if (!changed || state.numFrames != start.numFrames) {
            return
        }
        changed = false
        val old = start.selection
        if (old != null) {
            actions.select(old)
        } else {
            actions.removeSelection()
        }
        if (old == null || (start.cursor >= old.first && start.cursor < old.end)) {
            actions.tap(start.cursor)
        }
    }

    private fun range(scope: AwaitPointerEventScope, x: Float, state: EditState): FrameRange {
        val geometry = geometry(scope, state.view)
        val old = start.selection
        val shift = offset
        if (grip == null || old == null || shift == null) {
            return Selections.dragged(from, geometry.frameAt(x), state.numFrames, state.minFrames)
        }
        val to = geometry.frameAt(x - shift)
        return if (grip == Edge.Start) {
            Selections.startMoved(old, to, state.minFrames)
        } else {
            Selections.endMoved(old, to, state.numFrames, state.minFrames)
        }
    }

    private fun send(range: FrameRange, actions: Actions) {
        if (range != sent) {
            sent = range
            changed = true
            actions.select(range)
        }
    }

    private fun geometry(scope: AwaitPointerEventScope, view: FrameRange) =
        WaveformGeometry(view, scope.size.width.toFloat(), with(scope) { MARGIN.toPx() })
}

/** Two fingers: the sound between them follows them, further apart is closer in. All from where they started. */
private class Pinch(
    scope: AwaitPointerEventScope,
    first: PointerInputChange,
    second: PointerInputChange,
    state: EditState,
) {
    private val ids: Pair<PointerId, PointerId> = first.id to second.id
    private val view = state.view
    private val distance = apart(scope, first, second)

    /** The frame between the two fingers. */
    private val anchor = view.first + place(scope, first, second) * (view.end - view.first)

    fun isOf(fingers: List<PointerInputChange>): Boolean = ids == fingers[0].id to fingers[1].id

    fun move(
        scope: AwaitPointerEventScope,
        first: PointerInputChange,
        second: PointerInputChange,
        state: EditState,
        actions: Actions,
    ) {
        val factor = (apart(scope, first, second) / distance).toDouble()
        val zoomed = Viewport.zoom(view, factor, anchor.roundToLong(), state.numFrames, state.sampleRate)
        val length = zoomed.end - zoomed.first
        val start = (anchor - place(scope, first, second) * length).roundToLong()
        actions.show(Viewport.moveTo(FrameRange(0, length), start, state.numFrames))
    }

    private fun apart(scope: AwaitPointerEventScope, first: PointerInputChange, second: PointerInputChange): Float =
        maxOf(with(scope) { MOUSE_SLOP.toPx() }, (first.position - second.position).getDistance())

    /** Of the middle between the fingers, in the drawn width: 0 at its left, 1 at its right. */
    private fun place(scope: AwaitPointerEventScope, first: PointerInputChange, second: PointerInputChange): Double {
        val margin = with(scope) { MARGIN.toPx() }
        val middle = (first.position.x + second.position.x) / 2
        return (middle - margin).toDouble() / maxOf(1f, scope.size.width - 2 * margin)
    }
}

/** The wheel zooms around the pointer. */
private fun Modifier.wheel(state: State<EditState>, actions: State<Actions>): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        // Two notches may come before the screen is redrawn: the second goes on from the first.
        var seen: EditState? = null
        var asked = FrameRange(0, 0)
        while (true) {
            val event = awaitPointerEvent()
            if (event.type != PointerEventType.Scroll) {
                continue
            }
            val change = event.changes.first()
            val now = state.value
            val notches = change.scrollDelta.y
            if (!now.touchable || notches == 0f) {
                continue
            }
            val view = if (now === seen) asked else now.view
            val anchor = WaveformGeometry(view, size.width.toFloat(), MARGIN.toPx()).frameAt(change.position.x)
            val factor = NOTCH_ZOOM.pow(-notches.toDouble())
            asked = Viewport.zoom(view, factor, anchor, now.numFrames, now.sampleRate)
            seen = now
            actions.value.show(asked)
            change.consume()
        }
    }
}

/**
 * Dragging is not possible with a screen reader: the waveform is also a slider that moves the cursor, with actions
 * that make the selection.
 */
@Composable
private fun Modifier.waveformSemantics(
    state: EditState,
    onTap: (Long) -> Unit,
    onSelect: (FrameRange) -> Unit,
    onRemoveSelection: () -> Unit,
): Modifier {
    val rate = maxOf(1, state.sampleRate)
    fun time(frames: Long) = editTime(frames, state.sampleRate)
    val label = phrase(Phrases.waveformLabel, time(state.numFrames))
    val selection = state.selection
    val description = if (selection == null) {
        phrase(Phrases.waveformPosition, time(state.cursor))
    } else {
        phrase(Phrases.waveformPositionSelected, time(state.cursor), time(selection.first), time(selection.end))
    }
    val startHere = phrase(Phrases.selectionStartHere)
    val endHere = phrase(Phrases.selectionEndHere)
    val remove = phrase(Phrases.selectionRemove)
    fun action(name: String, act: () -> Unit) = CustomAccessibilityAction(name) {
        if (state.touchable) {
            act()
        }
        state.touchable
    }
    return semantics {
        contentDescription = label
        if (!state.touchable) {
            disabled()
        }
        stateDescription = description
        // In seconds.
        progressBarRangeInfo =
            ProgressBarRangeInfo(state.cursor.toFloat() / rate, 0f..state.numFrames.toFloat() / rate)
        setProgress { seconds ->
            if (state.touchable) {
                onTap((seconds.toDouble() * rate).roundToLong().coerceIn(0, state.numFrames))
            }
            state.touchable
        }
        customActions = listOf(
            action(startHere) {
                onSelect(Selections.startHere(state.selection, state.cursor, state.numFrames, state.minFrames))
            },
            action(endHere) {
                onSelect(Selections.endHere(state.selection, state.cursor, state.numFrames, state.minFrames))
            },
            action(remove) { onRemoveSelection() },
        )
    }
}

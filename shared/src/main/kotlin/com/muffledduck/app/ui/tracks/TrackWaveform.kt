package com.muffledduck.app.ui.tracks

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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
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
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.model.TimeLine
import com.muffledduck.app.tracks.Selections
import com.muffledduck.app.tracks.Shapes
import com.muffledduck.app.tracks.Tool
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.tracks.Viewport
import com.muffledduck.app.tracks.WaveformGeometry
import com.muffledduck.app.tracks.frameAt
import com.muffledduck.app.tracks.frames
import com.muffledduck.app.tracks.heardMarks
import com.muffledduck.app.tracks.sectionNumber
import com.muffledduck.app.tracks.ticksAt
import com.muffledduck.app.ui.Phrase
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.TempoPhrases
import com.muffledduck.app.ui.phrase
import com.muffledduck.app.ui.tuner.dimColor
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlinx.coroutines.flow.StateFlow

/**
 * On both sides of the large view and of the lanes, so that a moment is at the same place in both, and so that the two
 * ends can be reached without the phone's back gesture.
 */
internal val TIME_MARGIN = 24.dp
internal val CURSOR_WIDTH = 2.dp
private val GRIP_RADIUS = 16.dp
private val GRIP_REACH = 24.dp
private val SNAP = 8.dp

/** How near a tap must be to a mark, or to a line, to go to it. */
internal val MARK_REACH = 16.dp
private val LINE_REACH = 8.dp
private val BORDER = 2.dp
private const val NOTCH_ZOOM = 1.25
private val DOT = 4.dp

/** How high the two ends of the mark under a sound are. */
private val MARK = 6.dp
private const val SELECTION_ALPHA = 0.25f

internal enum class Edge { Start, End }

internal class Actions(
    val tap: (Long) -> Unit,
    val select: (FrameRange) -> Unit,
    val removeSelection: () -> Unit,
    val show: (FrameRange) -> Unit,
    val moveMark: (Long, Long) -> Unit = { _, _ -> },
)

/** Whether touches do anything. */
private val TracksState.touchable: Boolean get() = ready && current != null

/**
 * The current track at its place in time, under the times of the two ends of the view, with the selection, its grips and
 * the cursor. The view and [onTap] are in ticks, the selection and [onSelect] in frames of the track. [onColumns] is
 * called each time the columns of the shape are computed. [state] is what is drawn, the preview of a drag included;
 * gestures go by [real], which is the window as it is. With the Tempo tool one finger scrolls the time, and a tap near
 * a mark or a line goes to it. A drag that starts near a mark holds it: [onMarkDrag] says where it is, [onMoveMark]
 * moves it at the end, and the dotted line is at [held].
 */
@Composable
internal fun TrackWaveform(
    state: TracksState,
    cursor: StateFlow<Long>,
    onTap: (Long) -> Unit,
    onSelect: (FrameRange) -> Unit,
    onRemoveSelection: () -> Unit,
    onShow: (FrameRange) -> Unit,
    modifier: Modifier = Modifier,
    onColumns: () -> Unit = {},
    onVolumeDrag: (Int?) -> Unit = {},
    onVolumeChange: (Int) -> Unit = {},
    real: TracksState = state,
    onHoldView: (Boolean) -> Unit = {},
    held: Long? = null,
    onMarkDrag: (MarkMove?) -> Unit = {},
    onMoveMark: (Long, Long) -> Unit = { _, _ -> },
    heldSection: Int? = null,
) {
    val current = rememberUpdatedState(real)
    val holdView = rememberUpdatedState(onHoldView)
    val previewVolume = rememberUpdatedState(onVolumeDrag)
    val changeVolume = rememberUpdatedState(onVolumeChange)
    val actions = rememberUpdatedState(Actions(onTap, onSelect, onRemoveSelection, onShow, onMoveMark))
    val dragMark = rememberUpdatedState(onMarkDrag)
    val primary = MaterialTheme.colorScheme.primary
    val cursorColor = MaterialTheme.colorScheme.onSurface
    val beatColors = beatColors()
    val at = cursor.collectAsState()
    val track = state.current
    // While − or + is held, that of the section it is held on, as the panel.
    val named = heldSection?.let { state.copy(section = it) } ?: state
    val section = named.sectionNumber?.takeIf { state.tool == Tool.Tempo }
        ?.let { phrase(TempoPhrases.sectionOf, it.number, it.of) }
    val below = LocalDensity.current.fontScale > LARGE_TEXT
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = TIME_MARGIN),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ViewTime(state.view.first, "view_start")
            if (section == null || below) {
                Text(
                    track?.recording?.name ?: "",
                    modifier = Modifier.weight(1f).testTag("current_name"),
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                // The name is shortened, never the section.
                Row(
                    Modifier.weight(1f).testTag("current_name").semantics(mergeDescendants = true) {},
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        track?.recording?.name ?: "",
                        modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        phrase(TempoPhrases.sectionAfterName, section),
                        style = MaterialTheme.typography.bodySmall,
                        softWrap = false,
                        maxLines = 1,
                    )
                }
            }
            ViewTime(state.view.end, "view_end")
        }
        if (section != null && below) {
            // With large text the line of the name has no room for it.
            Text(
                section,
                modifier = Modifier.fillMaxWidth().testTag("current_section"),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        }
        Box(
            Modifier.fillMaxWidth().weight(1f)
                .gestures(current, cursor, actions) { down, start, track, at ->
                    val hold: (Boolean) -> Unit = { holdView.value(it) }
                    if (start.tool == Tool.Tempo) {
                        val mark = markNear(start, down.position.x)
                        val drag = if (mark == null) {
                            ScrollDrag(start, down)
                        } else {
                            MarkDrag(start.view, mark, down) { dragMark.value(it) }
                        }
                        return@gestures HoldingView(drag, hold)
                    }
                    val grip = gripAt(start, down.position)
                    val drag = Drag(start, track, at, down, grip)
                    if (grip == null && start.canChangeVolume && isInSelection(start, down.position.x)) {
                        HoldingView(VolumeDrag(drag, down, { previewVolume.value(it) }, { changeVolume.value(it) }), hold)
                    } else if (start.tool == Tool.Volume) {
                        HoldingView(drag, hold)
                    } else {
                        drag
                    }
                }
                .wheel(current, actions),
        ) {
            if (track != null) {
                Spacer(
                    Modifier.fillMaxSize().drawBehind {
                        drawSelection(state, track, primary.copy(alpha = SELECTION_ALPHA))
                    },
                )
                val shown = shownSound(track, state.view.first - track.start, state.view.end - track.start)
                val peaks = state.shapes[track.id] ?: NO_PEAKS
                val scale = remember(track.scale, peaks) { Shapes.scale(track, peaks) }
                WaveShape(
                    peaks, track.numFrames, shown, scale, TIME_MARGIN, onColumns,
                    Modifier.onlySound(shown.view, shown.length, TIME_MARGIN),
                )
                val beats = remember(state.tracks, state.currentId, state.tool, state.match) { beatsOf(state) }
                if (beats != null) {
                    // Apart from what follows the cursor: the lines are worked out only when they can change.
                    val view = state.view
                    Spacer(
                        Modifier.fillMaxSize().drawWithCache {
                            val drawn = maxOf(1f, size.width - 2 * TIME_MARGIN.toPx())
                            val apart = (LINE_APART.toPx().toDouble() / drawn * (view.end - view.first)).toLong()
                            val lines = beats.inView(view, apart)
                            onDrawBehind { drawBeats(view, lines, beats.full, beatColors) }
                        },
                    )
                }
                val marks = remember(state.tracks, state.currentId, state.tool, state.match) { marksOf(state) }
                val next = remember(state.tracks, state.currentId, state.tool, state.match, state.section) {
                    nextPlace(state)
                }
                val starts = remember(state.tracks, state.currentId, state.tool) { startsOf(state) }
                val measurer = rememberTextMeasurer()
                val style = MaterialTheme.typography.labelSmall
                val density = LocalDensity.current
                val numbers = remember(starts, style, density) {
                    starts.map { it.number }.distinct().associateWith { measurer.measure("$it", style) }
                }
                Spacer(
                    Modifier.fillMaxSize().drawBehind {
                        // Over the lines, under the cursor.
                        next?.let { drawNextPlace(state.view, it, beatColors) }
                        drawStarts(state.view, starts, numbers, beatColors)
                        drawMarks(state.view, marks, beatColors)
                        held?.let { drawHeld(state.view, it, beatColors) }
                        drawVolumes(state, track, scale, cursorColor)
                        drawJoints(state, track, cursorColor)
                        drawCursor(state.view, at.value, cursorColor)
                        drawGrips(state, track, primary)
                    },
                )
            }
            Spoken(
                state, cursor, actions,
                first = soundActions(state, cursor, actions) + markActions(state, cursor, actions),
                marks = spokenMarks(state),
            )
        }
    }
}

/** [drag], during which the view is held still: [onHold] with true from the finger going down to its end. */
private class HoldingView(private val drag: FingerDrag, private val onHold: (Boolean) -> Unit) : FingerDrag by drag {
    init {
        onHold(true)
    }

    override fun end() {
        drag.end()
        onHold(false)
    }
}

internal val NO_PEAKS = FloatArray(0)

@Composable
internal fun ViewTime(ticks: Long, tag: String) {
    Text(
        TimeLine.text(ticks),
        modifier = Modifier.testTag(tag),
        style = MaterialTheme.typography.bodySmall,
        color = dimColor(),
    )
}

private fun DrawScope.geometry(view: FrameRange): WaveformGeometry =
    WaveformGeometry(view, size.width, TIME_MARGIN.toPx())

/** The selected part of the view. */
private fun DrawScope.drawSelection(state: TracksState, track: Track, color: Color) {
    val selection = state.selection ?: return
    val first = maxOf(track.ticksAt(selection.first), state.view.first)
    val end = minOf(track.ticksAt(selection.end), state.view.end)
    if (end <= first) {
        return
    }
    val geometry = geometry(state.view)
    val left = geometry.xOf(first)
    drawRect(color, Offset(left, 0f), Size(geometry.xOf(end) - left, size.height))
}

/** The cursor's line, if it is in the view. The large view and the lanes draw it at the same place. */
internal fun DrawScope.drawCursor(view: FrameRange, ticks: Long, color: Color) {
    if (ticks !in view.first..view.end) {
        return
    }
    val x = geometry(view).xOf(ticks)
    drawRect(color, Offset(x - CURSOR_WIDTH.toPx() / 2, 0f), Size(CURSOR_WIDTH.toPx(), size.height))
}

/**
 * With the Volume tool: across each sound a line at its volume, and a mark under it; across the track a dashed line at
 * the shared volume. A height is that of a steady sound of that volume.
 */
private fun DrawScope.drawVolumes(state: TracksState, track: Track, scale: Float, color: Color) {
    val volume = state.volume ?: return
    val geometry = geometry(state.view)
    val middle = size.height / 2
    fun heightOf(db: Float) = middle - minOf(1f, 10f.pow((db + 0.691f) / 20) * scale) * middle
    fun across(first: Long, end: Long, draw: (Float, Float) -> Unit) {
        val from = maxOf(first, state.view.first)
        val to = minOf(end, state.view.end)
        if (to > from) {
            draw(geometry.xOf(from), geometry.xOf(to))
        }
    }
    val line = BORDER.toPx()
    volume.sounds.zip(volume.volumes) { sound, at ->
        across(track.ticksAt(sound.first), track.ticksAt(sound.end)) { left, right ->
            if (at > NO_VOLUME) {
                val y = heightOf(at)
                drawLine(color, Offset(left, y), Offset(right, y), line)
            }
            val bottom = size.height - line / 2
            val up = bottom - MARK.toPx()
            drawLine(color, Offset(left, bottom), Offset(right, bottom), line)
            // Its ends, where they are in the view: none at the edge of a sound that goes on out of it.
            if (track.ticksAt(sound.first) >= state.view.first) {
                drawLine(color, Offset(left, bottom), Offset(left, up), line)
            }
            if (track.ticksAt(sound.end) <= state.view.end) {
                drawLine(color, Offset(right, bottom), Offset(right, up), line)
            }
        }
    }
    val shared = volume.shared ?: return
    val dashes = PathEffect.dashPathEffect(floatArrayOf(DOT.toPx(), DOT.toPx()))
    across(track.start, track.end) { left, right ->
        val y = heightOf(shared)
        drawLine(color, Offset(left, y), Offset(right, y), line / 2, pathEffect = dashes)
    }
}

/**
 * With the Volume tool, a sound can be chosen without a tap: the one after the selection, or before it; without a
 * selection, from the cursor on.
 */
@Composable
private fun soundActions(
    state: TracksState,
    cursor: StateFlow<Long>,
    actions: State<Actions>,
): List<CustomAccessibilityAction> {
    val next = phrase(Phrases.volumeNextSound)
    val before = phrase(Phrases.volumeSoundBefore)
    val volume = state.volume ?: return emptyList()
    val track = state.current ?: return emptyList()
    fun action(name: String, find: (Long) -> FrameRange?) = CustomAccessibilityAction(name) {
        if (state.ready) {
            find(state.selection?.first ?: track.frameAt(cursor.value))?.let { sound ->
                actions.value.select(sound)
                bring(state, track, sound, actions.value)
            }
        }
        state.ready
    }
    return listOf(
        action(next) { from ->
            // Without a selection, the sound that the cursor is on or before.
            volume.sounds.firstOrNull { if (state.selection == null) it.end > from else it.first > from }
        },
        action(before) { from -> volume.sounds.lastOrNull { it.first < from } },
    )
}

/** Moves the view so that [sound] is in it: in the middle, or from its start if it is longer than the view. */
internal fun bring(state: TracksState, track: Track, sound: FrameRange, actions: Actions) {
    val first = track.ticksAt(sound.first)
    val end = track.ticksAt(sound.end)
    if (first < state.view.first || end > state.view.end) {
        val middle = (first + end - (state.view.end - state.view.first)) / 2
        actions.show(Viewport.moveTo(state.view, minOf(first, middle), state.whole))
    }
}

/** A dotted line where each copy of the open Repeat tool starts. */
private fun DrawScope.drawJoints(state: TracksState, track: Track, color: Color) {
    val repeat = state.repeat ?: return
    val geometry = geometry(state.view)
    val dots = PathEffect.dashPathEffect(floatArrayOf(DOT.toPx(), DOT.toPx()))
    for (copy in 1..repeat.copies) {
        val ticks = track.ticksAt(repeat.part.first + copy * repeat.every)
        if (ticks in state.view.first..state.view.end) {
            val x = geometry.xOf(ticks)
            drawLine(color, Offset(x, 0f), Offset(x, size.height), BORDER.toPx(), pathEffect = dots)
        }
    }
}

/** The selection that the grips change: none while the Repeat tool is open, where it is the part and its copies. */
private val TracksState.gripped: FrameRange? get() = selection.takeIf { repeat == null }

/** The borders of the selection and their grips, each only if it is in the view. */
private fun DrawScope.drawGrips(state: TracksState, track: Track, color: Color) {
    val selection = state.gripped ?: return
    val geometry = geometry(state.view)
    val radius = GRIP_RADIUS.toPx()
    for (edge in Edge.entries) {
        val ticks = track.ticksAt(if (edge == Edge.Start) selection.first else selection.end)
        if (ticks !in state.view.first..state.view.end) {
            continue
        }
        // Border and grip are outside the selection, so that the two stay apart when it is short.
        val x = geometry.xOf(ticks)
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
private fun AwaitPointerEventScope.gripAt(state: TracksState, position: Offset): Edge? {
    val selection = state.gripped ?: return null
    val track = state.current ?: return null
    val geometry = WaveformGeometry(state.view, size.width.toFloat(), TIME_MARGIN.toPx())
    val radius = GRIP_RADIUS.toPx()
    var nearest: Edge? = null
    var best = GRIP_REACH.toPx()
    for (edge in Edge.entries) {
        val ticks = track.ticksAt(if (edge == Edge.Start) selection.first else selection.end)
        if (ticks !in state.view.first..state.view.end) {
            continue
        }
        // The middle of the half disc.
        val side = if (edge == Edge.Start) -radius / 2 else radius / 2
        val distance = (position - Offset(geometry.xOf(ticks) + side, size.height - radius)).getDistance()
        if (distance <= best) {
            best = distance
            nearest = edge
        }
    }
    return nearest
}

/** The sound that a gesture started on is still there, at the same place and on the same time line. */
internal fun Track.isStill(now: Track?): Boolean =
    now != null && now.id == id && now.numFrames == numFrames && now.start == start && now.tempo == tempo &&
        now.evening == evening && now.sections == sections

/** What one finger, or the mouse, does from where it went down to where it is released. */
internal interface FingerDrag {
    fun move(scope: AwaitPointerEventScope, position: Offset, state: TracksState, actions: Actions)

    fun release(scope: AwaitPointerEventScope, position: Offset, state: TracksState, actions: Actions)

    /** A second finger, or a touch taken away: what the drag did is undone. */
    fun putBack(state: TracksState, actions: Actions)

    /** The gesture is over, however it ended. */
    fun end()
}

/**
 * One finger, or the mouse, with the Tempo tool (design 010): sideways it scrolls the time, and without moving it is a
 * tap, which goes to a mark or a line that is near. [start] is the window when it went [down].
 */
private class ScrollDrag(private val start: TracksState, private val down: PointerInputChange) : FingerDrag {
    private var moved = false

    /** Where the drag was recognized: the time does not leap by the slop. Null: not sideways yet. */
    private var from: Float? = null

    override fun move(scope: AwaitPointerEventScope, position: Offset, state: TracksState, actions: Actions) {
        val slop = scope.slop(down.type)
        if ((position - down.position).getDistance() > slop) {
            moved = true
        }
        val gone = position.x - down.position.x
        if (from == null && abs(gone) > slop) {
            from = down.position.x + if (gone > 0) slop else -slop
        }
        val held = from ?: return
        val drawn = maxOf(1f, scope.size.width - 2 * with(scope) { TIME_MARGIN.toPx() })
        val by = ((position.x - held).toDouble() / drawn * (start.view.end - start.view.first)).roundToLong()
        actions.show(Viewport.moveTo(start.view, start.view.first - by, state.whole))
    }

    override fun release(scope: AwaitPointerEventScope, position: Offset, state: TracksState, actions: Actions) {
        if (!moved) {
            actions.tap(scope.tappedAt(state, down.position.x))
        }
    }

    /** A second finger: the two go on from where the time is. */
    override fun putBack(state: TracksState, actions: Actions) = Unit

    override fun end() = Unit
}

/**
 * The time that a tap at [x] means with the Tempo tool: that of a mark of the current track within 16 dp, or of one of
 * its drawn lines within 8 dp, or else where the finger is.
 */
internal fun AwaitPointerEventScope.tappedAt(state: TracksState, x: Float): Long {
    val geometry = WaveformGeometry(state.view, size.width.toFloat(), TIME_MARGIN.toPx())
    fun near(ticks: List<Long>, reach: Dp): Long? =
        ticks.minByOrNull { abs(geometry.xOf(it) - x) }?.takeIf { abs(geometry.xOf(it) - x) <= reach.toPx() }
    // Only those that are drawn: one just outside the view would take the tap unseen.
    // The start of a section too, which may have no mark: **Join** needs the cursor on it.
    val starts = startsOf(state).map { it.ticks }
    val marks = (state.current?.heardMarks().orEmpty().map { it.ticks } + starts)
        .filter { it in state.view.first..state.view.end }
    val drawn = maxOf(1f, size.width - 2 * TIME_MARGIN.toPx())
    val apart = (LINE_APART.toPx().toDouble() / drawn * (state.view.end - state.view.first)).toLong()
    val lines = beatsOf(state)?.inView(state.view, apart)?.ours?.toList().orEmpty()
    return near(marks, MARK_REACH) ?: near(lines, LINE_REACH) ?: geometry.frameAt(x)
}

/**
 * Tap, drag, and two fingers to zoom and scroll. [begin] says what one finger does, from the moment it goes down, with
 * the window, its current track and the cursor of that moment.
 */
internal fun Modifier.gestures(
    state: State<TracksState>,
    cursor: StateFlow<Long>,
    actions: State<Actions>,
    begin: AwaitPointerEventScope.(PointerInputChange, TracksState, Track, Long) -> FingerDrag,
): Modifier = pointerInput(cursor) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val start = state.value
        val track = start.current
        val mouse = down.type == PointerType.Mouse
        if (track == null || !start.touchable || (mouse && !currentEvent.buttons.isPrimaryPressed)) {
            return@awaitEachGesture
        }
        val drag = begin(down, start, track, cursor.value)
        var pinch: Pinch? = null
        var event = currentEvent
        try {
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
                    } else if (change != null && now.touchable && track.isStill(now.current)) {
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
        } finally {
            drag.end()
        }
    }
}

/**
 * What one finger, or the mouse, does from [down] on: [start] is the window at that moment, [track] its current track
 * and [cursor] the cursor.
 */
internal class Drag(
    private val start: TracksState,
    private val track: Track,
    private val cursor: Long,
    private val down: PointerInputChange,
    private val grip: Edge?,
) : FingerDrag {
    private var moved = false
    var selecting = false
        private set

    /** The selection last asked for. */
    private var sent: FrameRange? = if (grip == null) null else start.selection
    private var changed = false
    private var from = 0L
    private var offset: Float? = null

    override fun move(scope: AwaitPointerEventScope, position: Offset, state: TracksState, actions: Actions) {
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
                // A grip does not jump to the finger: it moves by what the finger does from here, past the slop.
                val recognized = down.position.x + if (position.x > down.position.x) slop else -slop
                val edge = if (grip == Edge.Start) selection.first else selection.end
                offset = recognized - geometry.xOf(track.ticksAt(edge))
            }
        }
        if (selecting) {
            val range = range(scope, position.x, state)
            if (range == null) {
                putBack(state, actions)
            } else {
                send(range, actions)
            }
        }
    }

    /** A drag ends near an end of the sound: it goes there. Without a drag, this is a tap, unless on a grip. */
    override fun release(scope: AwaitPointerEventScope, position: Offset, state: TracksState, actions: Actions) {
        if (!selecting) {
            // A tap on a grip does nothing.
            if (!moved && grip == null) {
                actions.tap(geometry(scope, state.view).frameAt(down.position.x))
            }
            return
        }
        val range = range(scope, position.x, state) ?: return
        val drawn = maxOf(1f, scope.size.width - 2 * with(scope) { TIME_MARGIN.toPx() })
        val near = with(scope) { SNAP.toPx() } / drawn * (state.view.end - state.view.first)
        val within = track.frames(near.toLong())
        val snapped = Selections.snapped(range, within, track.numFrames, track.minFrames)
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
    override fun putBack(state: TracksState, actions: Actions) {
        if (!changed || !track.isStill(state.current)) {
            return
        }
        changed = false
        // A drag ends the Repeat tool as Done does, which leaves no selection.
        val old = start.gripped
        sent = if (grip == null) null else old
        if (old != null) {
            actions.select(old)
        } else {
            actions.removeSelection()
        }
        if (old == null || (cursor >= track.ticksAt(old.first) && cursor < track.ticksAt(old.end))) {
            actions.tap(cursor)
        }
    }

    /** The selection for a finger at [x]; null: the drag covers no sound. */
    private fun range(scope: AwaitPointerEventScope, x: Float, state: TracksState): FrameRange? {
        val geometry = geometry(scope, state.view)
        val old = start.selection
        val shift = offset
        if (grip == null || old == null || shift == null) {
            val to = geometry.frameAt(x)
            if (maxOf(from, to) <= track.start || minOf(from, to) >= track.end) {
                return null
            }
            return Selections.dragged(track.frameAt(from), track.frameAt(to), track.numFrames, track.minFrames)
        }
        val to = track.frameAt(geometry.frameAt(x - shift))
        return if (grip == Edge.Start) {
            Selections.startMoved(old, to, track.minFrames)
        } else {
            Selections.endMoved(old, to, track.numFrames, track.minFrames)
        }
    }

    override fun end() = Unit

    /** Selects [range]: [putBack] undoes it. */
    fun send(range: FrameRange, actions: Actions) {
        if (range != sent) {
            sent = range
            changed = true
            actions.select(range)
        }
    }

    private fun geometry(scope: AwaitPointerEventScope, view: FrameRange) =
        WaveformGeometry(view, scope.size.width.toFloat(), with(scope) { TIME_MARGIN.toPx() })
}

/** Two fingers: the time between them follows them, further apart is closer in. All from where they started. */
internal class Pinch(
    scope: AwaitPointerEventScope,
    first: PointerInputChange,
    second: PointerInputChange,
    state: TracksState,
) {
    private val ids: Pair<PointerId, PointerId> = first.id to second.id
    private val view = state.view
    private val distance = apart(scope, first, second)

    /** The time between the two fingers. */
    private val anchor = view.first + place(scope, first, second) * (view.end - view.first)

    fun isOf(fingers: List<PointerInputChange>): Boolean = ids == fingers[0].id to fingers[1].id

    fun move(
        scope: AwaitPointerEventScope,
        first: PointerInputChange,
        second: PointerInputChange,
        state: TracksState,
        actions: Actions,
    ) {
        val factor = (apart(scope, first, second) / distance).toDouble()
        val zoomed = Viewport.zoom(view, factor, anchor.roundToLong(), state.whole, TICKS_PER_SECOND)
        val length = zoomed.end - zoomed.first
        val start = (anchor - place(scope, first, second) * length).roundToLong()
        actions.show(Viewport.moveTo(FrameRange(0, length), start, state.whole))
    }

    private fun apart(scope: AwaitPointerEventScope, first: PointerInputChange, second: PointerInputChange): Float =
        maxOf(with(scope) { MOUSE_SLOP.toPx() }, (first.position - second.position).getDistance())

    /** Of the middle between the fingers, in the drawn width: 0 at its left, 1 at its right. */
    private fun place(scope: AwaitPointerEventScope, first: PointerInputChange, second: PointerInputChange): Double {
        val margin = with(scope) { TIME_MARGIN.toPx() }
        val middle = (first.position.x + second.position.x) / 2
        return (middle - margin).toDouble() / maxOf(1f, scope.size.width - 2 * margin)
    }
}

/** The wheel zooms around the pointer. */
internal fun Modifier.wheel(state: State<TracksState>, actions: State<Actions>): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        // Two notches may come before the screen is redrawn: the second goes on from the first.
        var seen: TracksState? = null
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
            val anchor = WaveformGeometry(view, size.width.toFloat(), TIME_MARGIN.toPx()).frameAt(change.position.x)
            val factor = NOTCH_ZOOM.pow(-notches.toDouble())
            asked = Viewport.zoom(view, factor, anchor, now.whole, TICKS_PER_SECOND)
            seen = now
            actions.value.show(asked)
            change.consume()
        }
    }
}

/**
 * Dragging is not possible with a screen reader: the waveform is also a slider that moves the cursor, with actions
 * that make the selection. A node of its own over the drawing: only it follows the cursor, which moves while playing.
 */
@Composable
internal fun Spoken(
    state: TracksState,
    cursor: StateFlow<Long>,
    actions: State<Actions>,
    tag: String = "waveform",
    name: Phrase = Phrases.waveformLabel,
    first: List<CustomAccessibilityAction> = emptyList(),
    marks: String? = null,
) {
    val ticks by cursor.collectAsState()
    val track = state.current
    val touchable = state.touchable
    // With the Tempo tool there is no selection, so none is offered.
    val selects = state.tool != Tool.Tempo
    val named = phrase(name, TimeLine.text(track?.let { it.end - it.start } ?: 0))
    val label = listOfNotNull(named, marks).joinToString(", ")
    val selection = state.selection
    val description = if (track == null || selection == null) {
        phrase(Phrases.waveformPosition, TimeLine.text(ticks))
    } else {
        phrase(
            Phrases.waveformPositionSelected, TimeLine.text(ticks),
            TimeLine.text(track.ticksAt(selection.first)), TimeLine.text(track.ticksAt(selection.end)),
        )
    }
    val startHere = phrase(Phrases.selectionStartHere)
    val endHere = phrase(Phrases.selectionEndHere)
    val remove = phrase(Phrases.selectionRemove)
    fun action(name: String, act: (Track) -> Unit) = CustomAccessibilityAction(name) {
        if (touchable && track != null) {
            act(track)
        }
        touchable
    }
    Spacer(
        Modifier.fillMaxSize().testTag(tag).semantics {
            contentDescription = label
            if (!touchable) {
                disabled()
            }
            stateDescription = description
            // In seconds.
            progressBarRangeInfo = ProgressBarRangeInfo(seconds(ticks), 0f..seconds(state.whole))
            setProgress { wanted ->
                if (touchable) {
                    val to = (wanted.toDouble() * TICKS_PER_SECOND).roundToLong().coerceIn(0, state.whole)
                    actions.value.tap(to)
                }
                touchable
            }
            val selecting = listOf(
                action(startHere) {
                    actions.value.select(
                        Selections.startHere(state.selection, it.frameAt(cursor.value), it.numFrames, it.minFrames),
                    )
                },
                action(endHere) {
                    actions.value.select(
                        Selections.endHere(state.selection, it.frameAt(cursor.value), it.numFrames, it.minFrames),
                    )
                },
                action(remove) { actions.value.removeSelection() },
            )
            customActions = if (selects) first + selecting else first
        },
    )
}

private fun seconds(ticks: Long): Float = (ticks.toDouble() / TICKS_PER_SECOND).toFloat()

package com.muffledduck.app.ui.tracks

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.semantics.CustomAccessibilityAction
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.model.TimeLine
import com.muffledduck.app.tracks.HeardMark
import com.muffledduck.app.tracks.Tool
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.tracks.WaveformGeometry
import com.muffledduck.app.tracks.draggedMark
import com.muffledduck.app.tracks.frameAt
import com.muffledduck.app.tracks.frames
import com.muffledduck.app.tracks.heardMarks
import com.muffledduck.app.tracks.heldCopy
import com.muffledduck.app.tracks.markAt
import com.muffledduck.app.tracks.markSeconds
import com.muffledduck.app.tracks.movedMark
import com.muffledduck.app.tracks.recordedIn
import com.muffledduck.app.tracks.ticksAt
import com.muffledduck.app.ui.TempoPhrases
import com.muffledduck.app.ui.phrase
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.coroutines.flow.StateFlow

/** "Move the mark earlier" and "later" move it by this much as it is heard. */
private const val SPOKEN_STEP = TICKS_PER_SECOND / 100L

/**
 * A mark on its way, not yet moved: that of the track [trackId] at [frame] of its recording, shown at [to], which is
 * heard at [ticks].
 */
internal data class MarkMove(val trackId: Int, val frame: Long, val to: Long, val ticks: Long)

/** [state] with the mark of [move] where the finger has it; all else is as it is. */
internal fun withHeld(state: TracksState, move: MarkMove?): TracksState {
    if (move == null) {
        return state
    }
    val tracks = state.tracks.map {
        if (it.id != move.trackId || move.frame !in it.marks) {
            it
        } else {
            it.copy(marks = (it.marks - move.frame + move.to).sorted())
                .withStartMoved(move.frame, move.to)
        }
    }
    return state.copy(tracks = tracks)
}

/** With the section that starts at [frame] of the recording, if one does, starting at [to]. */
private fun Track.withStartMoved(frame: Long, to: Long): Track =
    copy(sections = sections.map { if (it.start == frame) it.copy(start = to) else it })

/**
 * A held start is followed by the finger only if its place in the copy that is held goes on by at least one part in this
 * many of what the recording gains: below that, a short way of the finger would take the start seconds away.
 */
private const val LEAST_GAIN = 4

/**
 * As [draggedMark]; also for the mark of the start of a section (ADR 0023). The frame looked for is the one whose place
 * in the copy that is held, with the start moved there, is [to]: the mark stays under the finger. In a later copy of a
 * repeated part, what the start gains can be lost in the copies before it, so that no frame, or only one far away, is
 * heard there. Then the start goes the way of the finger at the tempo before it, as in the first copy.
 */
internal fun Track.draggedStart(frame: Long, from: Long, to: Long): HeardMark {
    val i = sections.indexOfFirst { it.start == frame }
    if (i < 0) {
        return draggedMark(frame, from, to)
    }
    val held = heldCopy(frame, from)
    if (held == null || to == from) {
        return HeardMark(frame, from)
    }
    val run = held.run
    fun sound(mark: Long): Long {
        val piece = run.first { mark >= it.recorded && mark < it.recorded + it.length }
        return piece.first + mark - piece.recorded
    }

    // The mark as movedMark lets it get to [target], and where it is then heard in the copy that is held.
    fun landed(target: Long) = movedMark(frame, target, run)
    fun heard(mark: Long) = withStartMoved(frame, mark).ticksAt(sound(mark))
    fun at(mark: Long) = HeardMark(mark, heard(mark))

    // The track without this start: the tempo of the section before goes on.
    val before = copy(sections = sections.filterIndexed { at, _ -> at != i })
    val origin = before.ticksAt(sound(frame))
    val atTempoBefore = at(landed(recordedIn(run, before.frameAt(origin + to - from))))
    // Within two frames: no copy before it takes anything back.
    if (abs(atTempoBefore.ticks - to) * sampleRate <= 2L * TICKS_PER_SECOND) {
        return atTempoBefore
    }
    val way = if (to > from) 1 else -1
    val end = if (way > 0) run.last().let { it.recorded + it.length - 1 } else run.first().recorded
    fun short(target: Long) = way * (to - heard(landed(target))) > 0
    // A step of 0.15 s of the sound, or up to the limit, tells how far the place goes with the start.
    val probe = landed(recordedIn(run, sound(frame) + way * sampleRate * 15L / 100))
    if (probe == frame) {
        return atTempoBefore
    }
    // Of the way of the probe: a silence between two copies, which both tracks have, is nothing that was gained.
    val from1 = minOf(sound(frame), sound(probe))
    val to1 = maxOf(sound(frame), sound(probe))
    val silence = run.zipWithNext { a, b -> maxOf(0, minOf(b.first, to1) - maxOf(a.first + a.length, from1)) }.sum()
    val went = way * (before.ticksAt(sound(probe)) - origin)
    val gained = went - TimeLine.heard(TimeLine.ticks(silence, sampleRate), sections[i - 1].tempo)
    val lost = went - way * (heard(probe) - heard(frame))
    if (lost * LEAST_GAIN > gained * (LEAST_GAIN - 1)) {
        return atTempoBefore
    }
    var near = frame
    var far = end
    if (short(far)) {
        return at(landed(far))
    }
    while (abs(far - near) > 1) {
        val middle = (near + far) / 2
        if (short(middle)) {
            near = middle
        } else {
            far = middle
        }
    }
    return listOf(at(landed(near)), at(landed(far))).minBy { abs(it.ticks - to) }
}

/** Where the mark at [frame] of the recording is heard, the copy nearest to [ticks]; null: it is not heard. */
private fun Track.heardAt(frame: Long, ticks: Long): Long? =
    copy(marks = listOf(frame)).heardMarks().map { it.ticks }.minByOrNull { abs(it - ticks) }

/** The mark of the current track that is drawn within 16 dp of [x], at any height: the nearest one. */
internal fun AwaitPointerEventScope.markNear(state: TracksState, x: Float): HeardMark? {
    val geometry = WaveformGeometry(state.view, size.width.toFloat(), TIME_MARGIN.toPx())
    fun distance(mark: HeardMark) = abs(geometry.xOf(mark.ticks) - x)
    return state.current?.heardMarks().orEmpty()
        .filter { it.ticks in state.view.first..state.view.end }
        .minByOrNull { distance(it) }
        ?.takeIf { distance(it) <= MARK_REACH.toPx() }
}

/**
 * One finger, or the mouse, on a mark (design 010): sideways the mark goes with it, shown by [preview], and is moved
 * when the finger is released; without moving it is a tap. A drag that is cut off moves nothing. [view] is that of
 * when the finger went [down].
 */
internal class MarkDrag(
    private val view: FrameRange,
    private val mark: HeardMark,
    private val down: PointerInputChange,
    private val preview: (MarkMove?) -> Unit,
) : FingerDrag {
    private var moved = false

    /** Where the drag was recognized: the mark does not leap by the slop. Null: not sideways yet. */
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
        preview(moveTo(scope, position.x, state))
    }

    override fun release(scope: AwaitPointerEventScope, position: Offset, state: TracksState, actions: Actions) {
        val move = moveTo(scope, position.x, state)
        if (move != null) {
            actions.moveMark(move.frame, move.to)
        } else if (!moved) {
            actions.tap(scope.tappedAt(state, down.position.x))
        }
    }

    override fun putBack(state: TracksState, actions: Actions) = preview(null)

    override fun end() = preview(null)

    /** Where the mark is with the finger at [x]; null: the finger has not gone sideways. */
    private fun moveTo(scope: AwaitPointerEventScope, x: Float, state: TracksState): MarkMove? {
        val start = from ?: return null
        val track = state.current?.takeIf { mark.mark in it.marks } ?: return null
        val drawn = maxOf(1f, scope.size.width - 2 * with(scope) { TIME_MARGIN.toPx() })
        val by = ((x - start).toDouble() / drawn * (view.end - view.first)).roundToLong()
        val to = track.draggedStart(mark.mark, mark.ticks, mark.ticks + by)
        return MarkMove(track.id, mark.mark, to.mark, to.ticks)
    }
}

/** How many marks the current track has, as a screen reader is told; null: none, or no Tempo tool. */
@Composable
internal fun spokenMarks(state: TracksState): String? {
    val count = state.current?.takeIf { state.tool == Tool.Tempo }?.markSeconds()?.size ?: 0
    return when (count) {
        0 -> null
        1 -> phrase(TempoPhrases.oneMark)
        else -> phrase(TempoPhrases.marks, count)
    }
}

/**
 * With the Tempo tool and a mark, everything works without a drag: the cursor goes to the next mark or the one before,
 * and the mark under it moves by 0.01 s, the cursor with it. A mark under the cursor is removed with the button.
 */
@Composable
internal fun markActions(
    state: TracksState,
    cursor: StateFlow<Long>,
    actions: State<Actions>,
): List<CustomAccessibilityAction> {
    val next = phrase(TempoPhrases.nextMark)
    val before = phrase(TempoPhrases.markBefore)
    val earlier = phrase(TempoPhrases.markEarlier)
    val later = phrase(TempoPhrases.markLater)
    val track = state.current?.takeIf { state.tool == Tool.Tempo } ?: return emptyList()
    // The starts of sections too, which may have no mark: **Join** needs the cursor on one.
    val starts = track.sectionStarts().map { it.ticks }
    val marks = (track.heardMarks().map { it.ticks } + starts).sorted()
    if (marks.isEmpty()) {
        return emptyList()
    }

    // The cursor goes to these ticks, and the view with it where they are out of it.
    fun goTo(ticks: Long) {
        actions.value.tap(ticks)
        val frame = track.frames(ticks - track.start)
        bring(state, track, FrameRange(frame, frame), actions.value)
    }

    fun to(name: String, find: (Long) -> Long?) = CustomAccessibilityAction(name) {
        val mark = find(cursor.value)?.takeIf { state.ready }
        if (mark != null) {
            goTo(mark)
        }
        mark != null
    }

    fun move(name: String, by: Long) = CustomAccessibilityAction(name) {
        val at = cursor.value
        val frame = state.markAt(at)?.takeIf { state.ready }
        val heard = frame?.let { track.heardAt(it, at) }
        if (frame == null || heard == null) {
            false
        } else {
            val to = track.draggedStart(frame, heard, heard + by)
            actions.value.moveMark(frame, to.mark)
            goTo(to.ticks)
            to.mark != frame
        }
    }

    // A mark that the cursor is on is neither the next one nor the one before.
    val on = SPOKEN_STEP / 2
    return listOf(
        to(next) { at -> marks.firstOrNull { it > at + on } },
        to(before) { at -> marks.lastOrNull { it < at - on } },
        move(earlier, -SPOKEN_STEP),
        move(later, SPOKEN_STEP),
    )
}

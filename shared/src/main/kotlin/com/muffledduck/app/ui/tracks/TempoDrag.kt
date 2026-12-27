package com.muffledduck.app.ui.tracks

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.muffledduck.app.tracks.Tempos
import com.muffledduck.app.tracks.TimeLine
import com.muffledduck.app.tracks.Tool
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksState
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * The end of [track], as it was when the finger went down, under that finger: it went down [at] ticks, and the release
 * would set [tempo].
 */
internal data class TempoHold(val track: Track, val at: Long, val tempo: Int) {
    /** Where what was held is at [tempo], in ticks: under the finger, unless a limit is met. */
    val ticks: Long get() = track.start + TimeLine.heard(TimeLine.recorded(at - track.start, track.tempo), tempo)

    /** Whether it is still the drag of the current track of [state], which nothing has changed meanwhile. */
    fun applies(state: TracksState): Boolean = state.tool == Tool.Tempo && state.ready && state.current == track
}

/** [state] as it looks while [hold] is under the finger: the track at its tempo, the view where it was. */
internal fun previewed(state: TracksState, hold: TempoHold?): TracksState {
    if (hold == null || !hold.applies(state)) {
        return state
    }
    return state.copy(tracks = state.tracks.map { if (it.id == hold.track.id) it.copy(tempo = hold.tempo) else it })
}

/**
 * A drag while the Tempo tool is open (design 008): what was under the finger when it went [down] follows it, and the
 * start of [track] stays. If one of the lines [holds] is within 16 dp of the finger, that line is what is held, see
 * [heldLine]: it
 * moves by what the finger does, and sticks within 8 dp to one of [sticks]. Both are in ticks, in order. Shown with [onPreview], and made with [onChange] at the release. Without a drag sideways,
 * this is a tap. [start] is the window at that moment.
 */
internal class TempoDrag(
    private val start: TracksState,
    private val track: Track,
    private val down: PointerInputChange,
    private val onPreview: (TempoHold?) -> Unit,
    private val onChange: (Int) -> Unit,
    private val holds: LongArray = LongArray(0),
    private val sticks: LongArray = LongArray(0),
) : FingerDrag {
    private var moved = false
    private var dragging = false
    private var hold: TempoHold? = null

    override fun move(scope: AwaitPointerEventScope, position: Offset, state: TracksState, actions: Actions) {
        val slop = scope.slop(down.type)
        if ((position - down.position).getDistance() > slop) {
            moved = true
        }
        if (abs(position.x - down.position.x) > slop) {
            dragging = true
        }
        if (!dragging) {
            return
        }
        val from = scope.ticksAt(start, down.position.x)
        val line = heldLine(holds, from, track.start, scope.ticksOf(start, HOLD_REACH))
        val at = line ?: from
        // At or before the start, nothing is held.
        val next = if (at <= track.start || state.tool != Tool.Tempo || !state.stretches(track)) {
            null
        } else {
            var under = scope.ticksAt(state, position.x) + (at - from)
            // Back where it started, the finger has done nothing: a line must not stick from there.
            val gone = abs(position.x - down.position.x) >= with(scope) { BACK.toPx() }
            if (line != null && gone) {
                under = sticks.nearest(under, scope.ticksOf(state, STICK_WITHIN)) ?: under
            }
            TempoHold(track, at, if (gone) Tempos.dragged(track, at, under) else track.tempo)
        }
        if (next != hold) {
            hold = next
            onPreview(next)
        }
    }

    override fun release(scope: AwaitPointerEventScope, position: Offset, state: TracksState, actions: Actions) {
        if (!moved) {
            actions.tap(scope.ticksAt(state, down.position.x).coerceIn(state.view.first, state.view.end))
        } else {
            hold?.let { onChange(it.tempo) }
        }
    }

    override fun putBack(state: TracksState, actions: Actions) {
        hold = null
        onPreview(null)
    }

    override fun end() {
        onPreview(null)
    }
}

/**
 * The line of [holds] that a finger down at [from] holds: the nearest one within [reach]. None for a finger at the
 * [start] of the track or before it, and none nearer to the start than [reach]: no drag of it gives a useful tempo.
 */
internal fun heldLine(holds: LongArray, from: Long, start: Long, reach: Long): Long? =
    if (from <= start) null else holds.nearest(from, reach)?.takeIf { it - start >= reach }

/** A finger this near to where it went down is back there. */
private val BACK = 1.dp

/** The one of these, in order, that is nearest to [ticks], if it is within [within]. */
private fun LongArray.nearest(ticks: Long, within: Long): Long? {
    val found = binarySearch(ticks)
    val after = if (found >= 0) found else -found - 1
    val near = listOfNotNull(getOrNull(after - 1), getOrNull(after)).minByOrNull { abs(it - ticks) }
    return near?.takeIf { abs(it - ticks) <= within }
}

/** How long [length] of the large view of [state] is in time. */
internal fun AwaitPointerEventScope.ticksOf(state: TracksState, length: Dp): Long {
    val drawn = maxOf(1f, size.width - 2 * TIME_MARGIN.toPx())
    return (length.toPx().toDouble() / drawn * (state.view.end - state.view.first)).toLong()
}

/**
 * The time at [x] on the large view of [state]. Beyond the view's ends too, in the margins: what is under the finger
 * there is not the end of the view.
 */
private fun AwaitPointerEventScope.ticksAt(state: TracksState, x: Float): Long {
    val margin = TIME_MARGIN.toPx()
    val drawn = maxOf(1f, size.width - 2 * margin)
    val view = state.view
    return view.first + ((x - margin).toDouble() / drawn * (view.end - view.first)).roundToLong()
}

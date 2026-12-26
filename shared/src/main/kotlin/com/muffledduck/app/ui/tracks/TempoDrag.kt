package com.muffledduck.app.ui.tracks

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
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
 * start of [track] stays. Shown with [onPreview], and made with [onChange] at the release. Without a drag sideways,
 * this is a tap. [start] is the window at that moment.
 */
internal class TempoDrag(
    private val start: TracksState,
    private val track: Track,
    private val down: PointerInputChange,
    private val onPreview: (TempoHold?) -> Unit,
    private val onChange: (Int) -> Unit,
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
        // At or before the start, nothing is held.
        val next = if (from <= track.start || state.tool != Tool.Tempo || !state.stretches(track)) {
            null
        } else {
            TempoHold(track, from, Tempos.dragged(track, from, scope.ticksAt(state, position.x)))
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
 * The time at [x] on the large view of [state]. Beyond the view's ends too, in the margins: what is under the finger
 * there is not the end of the view.
 */
private fun AwaitPointerEventScope.ticksAt(state: TracksState, x: Float): Long {
    val margin = TIME_MARGIN.toPx()
    val drawn = maxOf(1f, size.width - 2 * margin)
    val view = state.view
    return view.first + ((x - margin).toDouble() / drawn * (view.end - view.first)).roundToLong()
}

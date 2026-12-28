package com.muffledduck.app.ui.tracks

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.unit.dp
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.tracks.VolumePreview
import com.muffledduck.app.tracks.WaveformGeometry
import com.muffledduck.app.tracks.ticksAt
import kotlin.math.abs
import kotlin.math.roundToInt

/** In dB, in [com.muffledduck.app.tracks.VolumeState.volumes]: a sound with no volume. It is never shown. */
internal const val NO_VOLUME = -200f

/** A drag of so much up or down is one dB (design 008). */
private val DB_STEP = 6.dp

/** [state] as it looks while a finger moves the volume, with what [preview] says the release will give. */
internal fun previewed(state: TracksState, preview: VolumePreview?): TracksState {
    val track = state.current
    if (preview == null || track == null || state.volume == null) {
        return state
    }
    return state.copy(shapes = state.shapes + (track.id to preview.shape), volume = preview.volume)
}

/** Whether a finger that goes down at [x] on the large view of [width] px is inside the selection. */
internal fun AwaitPointerEventScope.isInSelection(state: TracksState, x: Float): Boolean {
    val selection = state.selection ?: return false
    val track = state.current ?: return false
    val geometry = WaveformGeometry(state.view, size.width.toFloat(), TIME_MARGIN.toPx())
    return x >= geometry.xOf(track.ticksAt(selection.first)) && x <= geometry.xOf(track.ticksAt(selection.end))
}

/**
 * A drag that starts inside the selection while the Volume tool is open: up or down it changes the volume, shown with
 * [onPreview] and made with [onChange] at the release; sideways it is [other], as without the tool. Which of the two
 * is settled once, when the finger has gone further than a tap may.
 */
internal class VolumeDrag(
    private val other: FingerDrag,
    private val down: PointerInputChange,
    private val onPreview: (Int?) -> Unit,
    private val onChange: (Int) -> Unit,
) : FingerDrag {
    /** Null: not yet settled. */
    private var vertical: Boolean? = null
    private var by = 0

    override fun move(scope: AwaitPointerEventScope, position: Offset, state: TracksState, actions: Actions) {
        val gone = position - down.position
        if (vertical == null && gone.getDistance() > scope.slop(down.type)) {
            vertical = abs(gone.y) > abs(gone.x)
        }
        if (vertical != true) {
            other.move(scope, position, state, actions)
            return
        }
        val db = (-gone.y / with(scope) { DB_STEP.toPx() }).roundToInt()
        if (db != by) {
            by = db
            onPreview(db)
        }
    }

    override fun release(scope: AwaitPointerEventScope, position: Offset, state: TracksState, actions: Actions) {
        if (vertical != true) {
            other.release(scope, position, state, actions)
        } else if (by != 0) {
            onChange(by)
        }
    }

    override fun putBack(state: TracksState, actions: Actions) {
        if (vertical == true) {
            by = 0
            onPreview(null)
        } else {
            other.putBack(state, actions)
        }
    }

    override fun end() {
        onPreview(null)
        other.end()
    }
}

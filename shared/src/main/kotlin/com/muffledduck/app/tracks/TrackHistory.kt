package com.muffledduck.app.tracks

import com.muffledduck.app.edit.FrameRange
import java.io.File

/**
 * What Undo brings back: the [tracks] as they were before a step, the track it concerned and its selection.
 * [held]: made by a button that can be held. [switched]: made by the switch of an autotune that was there already.
 */
internal class Step(
    val tracks: List<Track>,
    val trackId: Int,
    val selection: FrameRange?,
    val held: Boolean = false,
    val switched: Boolean = false,
)

/** The steps of the window, the last one first out. Holds no peaks. */
internal class TrackHistory {
    private val steps = mutableListOf<Step>()

    val isEmpty: Boolean get() = steps.isEmpty()

    /** The files of every step, those of removed tracks included. */
    val files: Set<File>
        get() = steps.flatMapTo(mutableSetOf()) { step -> step.tracks.map { it.recording.file } }

    /** [goesOn]: nothing is added if the last step is held and of the same track. */
    fun push(step: Step, goesOn: Boolean = false) {
        val last = steps.lastOrNull()
        if (goesOn && last != null && last.held && last.trackId == step.trackId) {
            return
        }
        steps.add(step)
    }

    /**
     * The [step] of a switch that leaves the tracks as [after]. Switches of a track in a row are one step, or none if
     * the tracks end as they were before the first one.
     */
    fun pushSwitch(step: Step, after: List<Track>) {
        val last = steps.lastOrNull()
        if (last == null || !last.switched || last.trackId != step.trackId) {
            steps.add(step)
        } else if (last.tracks == after) {
            // Not removeLast(): on a recent JDK that is a method of java.util.List, which older phones lack.
            steps.removeLastOrNull()
        }
    }

    fun pop(): Step? = steps.removeLastOrNull()

    fun clear() {
        steps.clear()
    }
}

package com.muffledduck.app.tracks

import com.muffledduck.app.edit.FrameRange
import java.io.File

/**
 * What Undo brings back: the [tracks] as they were before a step, the track it concerned and its selection.
 * [held]: made by a button that can be held.
 */
internal class Step(val tracks: List<Track>, val trackId: Int, val selection: FrameRange?, val held: Boolean = false)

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

    fun pop(): Step? = steps.removeLastOrNull()

    fun clear() {
        steps.clear()
    }
}

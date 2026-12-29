package com.muffledduck.app.tracks

import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.record.Recording
import java.io.File

/**
 * What Undo brings back: the [tracks] as they were before a step, the track it concerned and its selection. [use]:
 * what made it; changes of one use in a row are one step. Null: a step of its own. [sounds]: the project's, as they
 * were. [byHand] and [sectionsByHand]: the tracks and the sections set by hand, as they were.
 */
internal class Step(
    var tracks: List<Track>,
    val trackId: Int,
    val selection: FrameRange?,
    val use: Any? = null,
    var sounds: List<Recording>,
    val byHand: Set<Int> = emptySet(),
    val sectionsByHand: Set<PartId> = emptySet(),
)

/** One press of a button that can be held, on a track. */
internal data class HeldUse(val trackId: Int, val press: Int)

/** The switch of the autotune of a track that had one. */
internal data class SwitchUse(val trackId: Int)

/** The steps of the window, the last one first out. Holds no peaks. */
internal class TrackHistory {
    private val steps = mutableListOf<Step>()

    val isEmpty: Boolean get() = steps.isEmpty()

    /** The files of every step, those of removed tracks included. */
    val files: Set<File>
        get() = steps.flatMapTo(mutableSetOf()) { step -> step.tracks.map { it.recording.file } }

    /**
     * The [step] of a change that leaves the tracks as [after]. With the use of the last step, nothing is added, and
     * that step goes if the tracks are as they were before it: it is then given.
     */
    fun push(step: Step, after: List<Track>? = null): Step? {
        val last = steps.lastOrNull()
        if (step.use == null || last == null || last.use != step.use) {
            steps.add(step)
        } else if (last.tracks == after) {
            // Not removeLast(): on a recent JDK that is a method of java.util.List, which older phones lack.
            return steps.removeLastOrNull()
        }
        return null
    }

    fun pop(): Step? = steps.removeLastOrNull()

    /**
     * After a save: the tracks and the sounds of every step use [files], the copies of theirs, and every step also has
     * [added], the sounds that the project got. So Undo leads to no file that may go away.
     */
    fun moved(files: Map<File, Recording>, added: List<Recording>) {
        for (step in steps) {
            step.tracks = step.tracks.map { track ->
                files[track.recording.file]?.let { track.copy(recording = it) } ?: track
            }
            step.sounds = (step.sounds.map { files[it.file] ?: it } + added).distinctBy { it.file }
        }
    }

    fun clear() {
        steps.clear()
    }
}

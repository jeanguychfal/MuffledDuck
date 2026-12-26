package com.muffledduck.app.ui.tracks

import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksState

/** The beat lines of [track] on the time line, in ticks and in order. [frames] are of its recording. */
internal class TrackBeats(private val track: Track, private val frames: LongArray) {
    val size: Int = 0

    /** How far apart two lines are at this tempo, in ticks; the most there is with a single one. */
    val spacing: Long = 0

    fun at(index: Int): Long = 0

    /** The first line at [ticks] or after it; [size]: none. */
    fun lowerBound(ticks: Long): Int = 0

    /** The line nearest to [ticks]; -1: there is none. */
    fun nearest(ticks: Long): Int = -1
}

/**
 * The lines of the reference and those of the current track (ADR 0019). [full]: the current track is the reference,
 * its lines are [ours] and have the full height.
 */
internal class Beats(val theirs: TrackBeats?, val ours: TrackBeats?, val full: Boolean)

/** The lines that are drawn, in ticks. */
internal class DrawnBeats(val theirs: LongArray, val ours: LongArray)

/** The lines of [state]; null: none. */
internal fun beatsOf(state: TracksState): Beats? = null

/** Those of [view], one in 2, 4, 8… where they would be less than [apart] ticks from one another. */
internal fun Beats.inView(view: FrameRange, apart: Long): DrawnBeats = DrawnBeats(LongArray(0), LongArray(0))

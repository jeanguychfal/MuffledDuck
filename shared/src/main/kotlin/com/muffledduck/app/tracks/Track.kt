package com.muffledduck.app.tracks

import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TimeLine
import com.muffledduck.app.record.Recording

/** The limits of the edits of a track. */
const val MAX_EDITS = 1000
/** For one track, all its edits together. */
const val MAX_GAINS = 8000
const val MAX_COPIES = 99

/** The tempo of a track, in hundredths of a percent (ADR 0018): that of the recording, and the limits. */
const val SAME_TEMPO = 10_000
const val SLOWEST_TEMPO = 7_000
const val FASTEST_TEMPO = 15_000

/** A change of volume of [range], in hundredths of dB. */
data class Gain(val range: FrameRange, val centibels: Int)

/**
 * An edit of a track. [range] is in frames of the sound that the edits before it leave. A Repeat puts [copies] of it
 * after it, [every] frames from the start of one to that of the next: at least the length of [range], and what is
 * more is silence. A Volume changes the ranges of [gains], which are in order; its [range] is from the first of them
 * to the end of the last.
 */
data class Edit(
    val kind: EditKind,
    val range: FrameRange,
    val copies: Int = 0,
    val every: Long = 0,
    val gains: List<Gain> = emptyList(),
)

/**
 * A recording placed in the window: what project files will save, but the [id] and the [scale]. [recordedFrames] are
 * the file's, [numFrames] the edited sound's; [minFrames] is the shortest selection. [scale] is what the peaks are
 * drawn times. [start] is in ticks. [tempo] is applied after the edits: it changes how long the sound is heard, and
 * nothing that is counted in frames.
 */
data class Track(
    val id: Int,
    val recording: Recording,
    val sampleRate: Int,
    val recordedFrames: Long,
    val minFrames: Long,
    val scale: Float,
    val edits: List<Edit> = emptyList(),
    val numFrames: Long = recordedFrames,
    val start: Long = 0,
    val levelDb: Int = 0,
    val muted: Boolean = false,
    /** Null: never had one. */
    val autotune: Autotune? = null,
    val tempo: Int = SAME_TEMPO,
) {
    /** In ticks. */
    val end: Long get() = ticksAt(numFrames)
}

/*
 * The only places that turn frames of the edited sound of a track into ticks of the time line and back: what changes
 * how long a sound is heard changes these.
 */

/** The ticks that [frames] of the sound of this track last, at its tempo. */
fun Track.ticks(frames: Long): Long = TimeLine.heard(TimeLine.ticks(frames, sampleRate), tempo)

/** The frames of the sound of this track that are heard in [ticks]; negative too. */
fun Track.frames(ticks: Long): Long = TimeLine.frames(TimeLine.recorded(ticks, tempo), sampleRate)

/** Where [frame] of the sound of this track is on the time line. */
fun Track.ticksAt(frame: Long): Long = start + ticks(frame)

/** The frame of the sound of this track at [ticks] of the time line: below 0 or past the end where it has no sound. */
fun Track.frameAt(ticks: Long): Long = frames(ticks - start)

/** The frames of a sound of [recordedFrames] after its [edits]. Null: an edit is out of the sound. */
internal fun lengthAfter(recordedFrames: Long, edits: List<Edit>): Long? {
    var length = recordedFrames
    for (edit in edits) {
        val (first, end) = edit.range
        if (first < 0 || end > length || first >= end) {
            return null
        }
        length = when (edit.kind) {
            EditKind.Trim -> end - first
            EditKind.Cut -> length - (end - first)
            EditKind.FadeIn, EditKind.FadeOut, EditKind.Volume -> length
            EditKind.Repeat -> length + edit.copies * edit.every
        }
    }
    return length
}

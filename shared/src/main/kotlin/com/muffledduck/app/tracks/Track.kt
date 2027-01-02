package com.muffledduck.app.tracks

import com.muffledduck.app.model.Autotune
import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.model.TimeLine
import com.muffledduck.app.record.Recording

/** The most marks of one track. */
const val MAX_MARKS = 1000

/**
 * A mark as **Even out** left it (ADR 0022): [frame] of the recording is at [evened], both at 100%. From one point to
 * the next the recording gets the frames between their [evened], evenly, and outside them it is as recorded. Only
 * these differences are heard: what all points have moved by is how far **As played** moves the start back.
 */
data class EvenPoint(val frame: Long, val evened: Long)

/**
 * A part of a track with its own tempo (ADR 0023): it goes from [start], a frame of the recording, to the next one.
 * [tempo] is in hundredths of a percent.
 */
data class Section(val start: Long, val tempo: Int)

/** The most sections that a track can have after its first one. */
const val MAX_SECTIONS = 1000

/**
 * A recording placed in the window: what project files will save, but the [id] and the [scale]. [recordedFrames] are
 * the file's, [numFrames] the edited sound's; [minFrames] is the shortest selection. [scale] is what the peaks are
 * drawn times. [start] is in ticks. [tempo], [sections] and [evening] are applied after the edits: they change how long
 * the sound is heard, and nothing that is counted in frames.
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
    /**
     * The beats marked by hand (ADR 0022): frames of the recording, in order, at most [MAX_MARKS]. They follow their
     * sound through the edits; one in a part that is repeated is heard in each copy. See [heardMarks].
     */
    val marks: List<Long> = emptyList(),
    /** Empty: not evened. One point for each mark that there was, in order of the recording. */
    val evening: List<EvenPoint> = emptyList(),
    /**
     * As the user counts its beats: 2 to this as many as its marks or its found beat give, from -3 to 3. Null: not
     * chosen. It changes the lines and the BPM that are shown, never the sound; see `linesOf`.
     */
    val count: Int? = null,
    /**
     * The sections after the first one, whose tempo is [tempo], in order of their starts. A frame of the recording has
     * the tempo of the last one that starts at or before it, through cuts and copies. See `Sections.kt`.
     */
    val sections: List<Section> = emptyList(),
) {
    /** Where its frames are heard. */
    internal val speedMap: SpeedMap by lazy { SpeedMap(this) }

    /** In ticks. */
    val end: Long get() = ticksAt(numFrames)
}

/*
 * The only places that turn frames of the edited sound of a track into ticks of the time line and back. They ask
 * [SpeedMap]: what changes how long a sound is heard changes it.
 */

/** The ticks that the first [frames] of the sound of this track last, as they are heard. */
fun Track.ticks(frames: Long): Long = speedMap.heard(frames)

/** The frames of the sound of this track that are heard in its first [ticks]; negative too. */
fun Track.frames(ticks: Long): Long = speedMap.frame(ticks)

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

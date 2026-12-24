package com.muffledduck.app.tracks

import com.muffledduck.app.edit.EditKind
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.record.Recording

/** An edit of a track. [range] is in frames of the sound that the edits before it leave. */
data class Edit(val kind: EditKind, val range: FrameRange)

/**
 * A recording placed in the window: what project files will save, but the [id] and the [scale]. [recordedFrames] are
 * the file's, [numFrames] the edited sound's; [minFrames] is the shortest selection. [scale] is what the peaks are
 * drawn times. [start] is in ticks.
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
) {
    /** In ticks. */
    val end: Long get() = start + TimeLine.ticks(numFrames, sampleRate)
}

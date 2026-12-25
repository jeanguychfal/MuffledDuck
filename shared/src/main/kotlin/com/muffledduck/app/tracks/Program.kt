package com.muffledduck.app.tracks

import com.muffledduck.app.edit.FrameRange

/**
 * What is heard or exported. [first] and [end] are frames at [sampleRate], without [end]; an [end] of
 * Long.MAX_VALUE is the end of the last part.
 */
data class Program(val parts: List<MixPart>, val sampleRate: Int, val first: Long, val end: Long)

/**
 * Everything that is not muted, or with [only] and two tracks or more the [current] one, muted or not. A [selection]
 * of [current], in its frames, keeps that stretch of time. Null: nothing to hear.
 */
internal fun programOf(tracks: List<Track>, current: Track, only: Boolean, selection: FrameRange?): Program? {
    val alone = only && tracks.size > 1
    val heard = if (alone) listOf(current) else tracks.filterNot { it.muted }
    if (heard.isEmpty()) {
        return null
    }
    val sampleRate = if (alone) current.sampleRate else tracks.maxOf { it.sampleRate }
    fun frame(ticks: Long): Long = TimeLine.frames(ticks, sampleRate)

    var first = frame(heard.minOf { it.start })
    var end = Long.MAX_VALUE
    if (selection != null) {
        first = frame(current.start + TimeLine.ticks(selection.first, current.sampleRate))
        end = frame(current.start + TimeLine.ticks(selection.end, current.sampleRate))
        // The mixer refuses an empty range: nothing is heard after the last sound.
        if (first >= minOf(end, frame(heard.maxOf { it.end }))) {
            return null
        }
    }
    val parts = heard.map {
        MixPart(
            it.recording.file, it.sampleRate, it.recordedFrames, it.edits, frame(it.start), it.levelDb,
            name = it.recording.name,
        )
    }
    return Program(parts, sampleRate, first, end)
}

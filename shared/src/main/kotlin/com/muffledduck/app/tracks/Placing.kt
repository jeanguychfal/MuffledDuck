package com.muffledduck.app.tracks

import com.muffledduck.app.edit.EditKind
import kotlin.math.abs

/** Where tracks are on the time line. Pure functions, in ticks. */
internal object Placing {
    /** [start], kept so that [track] starts at 0 or later and ends at [TimeLine.LONGEST] or earlier. */
    fun placed(track: Track, start: Long): Long = start.coerceIn(0, latestStart(track))

    /**
     * [placed], then on the nearest of 0, the [cursor] and the starts and ends of [others], if one is within
     * [within].
     */
    fun snapped(track: Track, start: Long, others: List<Track>, cursor: Long, within: Long): Long {
        val at = placed(track, start)
        val latest = latestStart(track)
        val points = others.filter { it.id != track.id }.flatMap { listOf(it.start, it.end) } + 0L + cursor
        val nearest = points.filter { it in 0..latest }.minByOrNull { abs(it - at) }
        return if (nearest != null && abs(nearest - at) <= within) nearest else at
    }

    /**
     * [track] with one edit more, which leaves [numFrames]. What is kept does not move: the start moves by the frames
     * removed before it.
     */
    fun edited(track: Track, edit: Edit, numFrames: Long): Track {
        val removedBefore = when {
            edit.kind == EditKind.Trim -> edit.range.first
            edit.kind == EditKind.Cut && edit.range.first == 0L -> edit.range.end
            else -> 0L
        }
        return track.copy(
            edits = track.edits + edit,
            numFrames = numFrames,
            start = track.start + TimeLine.ticks(removedBefore, track.sampleRate),
        )
    }

    /** The whole time line: the end of the last track, 5/4 of it with several, at least 1 s. */
    fun whole(tracks: List<Track>): Long {
        val last = tracks.maxOfOrNull { it.end } ?: 0
        val room = if (tracks.size > 1) minOf(last * 5 / 4, TimeLine.LONGEST) else last
        return maxOf(TICKS_PER_SECOND.toLong(), room)
    }

    private fun latestStart(track: Track): Long =
        maxOf(0, TimeLine.LONGEST - TimeLine.ticks(track.numFrames, track.sampleRate))
}

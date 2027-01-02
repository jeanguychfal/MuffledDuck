package com.muffledduck.app.tracks

import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.model.TimeLine
import kotlin.math.abs

/** Where tracks are on the time line. Pure functions, in ticks. */
internal object Placing {
    /** [start], kept so that [track] starts at 0 or later and ends at [TimeLine.LONGEST] or earlier. */
    fun placed(track: Track, start: Long): Long = start.coerceIn(0, latestStart(track))

    /**
     * [placed], then on the nearest of 0, the [cursor] and the starts and ends of [others], if one is within [within].
     * If none is, on the nearest start at which a line of the track is on one of [onto], if that is. [lines] are those
     * of [track], from its start; [onto] those of the reference of Match, in order (ADR 0019).
     */
    fun snapped(
        track: Track,
        start: Long,
        others: List<Track>,
        cursor: Long,
        within: Long,
        lines: LongArray = LongArray(0),
        onto: LongArray = LongArray(0),
    ): Long {
        val at = placed(track, start)
        val latest = latestStart(track)
        val points = others.filter { it.id != track.id }.flatMap { listOf(it.start, it.end) } + 0L + cursor
        val beats = lines.asList().mapNotNull { line -> onto.nearest(at + line)?.let { it - line } }
        fun near(of: List<Long>) = of.filter { it in 0..latest }.minByOrNull { abs(it - at) }
            ?.takeIf { abs(it - at) <= within }
        return near(points) ?: near(beats) ?: at
    }

    /** The one of these, in order, that is nearest to [ticks]; null: there is none. */
    private fun LongArray.nearest(ticks: Long): Long? {
        val found = binarySearch(ticks)
        val after = if (found >= 0) found else -found - 1
        return listOfNotNull(getOrNull(after - 1), getOrNull(after)).minByOrNull { abs(it - ticks) }
    }

    /**
     * [wanted] as a tempo of [track]: within the limits, which keep every part of an evened track, and no slower than
     * that at which it ends at [TimeLine.LONGEST], with the start that it has.
     */
    fun tempo(track: Track, wanted: Int): Int {
        // With sections, the tempo of a track is that of its first one.
        if (track.sections.isNotEmpty()) {
            return track.withTempo(0, wanted).tempo
        }
        val room = TimeLine.LONGEST - track.start
        val recorded = TimeLine.ticks(track.speedMap.evened(track.numFrames), track.sampleRate)
        // TimeLine.heard(recorded, tempo) <= room exactly from here on; [recorded] is the sound once evened.
        val slowest = recorded * 2 * SAME_TEMPO / (2 * room + 1) + 1
        val tempos = track.speedMap.tempos
        return wanted.coerceIn(slowest.coerceIn(tempos.first.toLong(), tempos.last.toLong()).toInt(), tempos.last)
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
            start = track.ticksAt(removedBefore),
        )
    }

    /** The whole time line: the end of the last track, 5/4 of it with several, at least 1 s. */
    fun whole(tracks: List<Track>): Long {
        val last = tracks.maxOfOrNull { it.end } ?: 0
        val room = if (tracks.size > 1) minOf(last * 5 / 4, TimeLine.LONGEST) else last
        return maxOf(TICKS_PER_SECOND.toLong(), room)
    }

    private fun latestStart(track: Track): Long =
        maxOf(0, TimeLine.LONGEST - track.ticks(track.numFrames))
}

package com.muffledduck.app.tracks

import com.muffledduck.app.model.FASTEST_TEMPO
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.model.SLOWEST_TEMPO
import com.muffledduck.app.model.TimeLine
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sign

/** A part stretched by more than this is told. */
private const val LARGE_PERCENT = 10

/** A mark that counts: [recorded] is its frame of the recording, [frame] that of the edited sound. */
private class Placed(val recorded: Long, val frame: Long)

/** Between two marks: [frames] of the edited sound are to last [evened], both at 100%. */
private class Part(val from: Placed, val to: Placed, val frames: Long, val evened: Long) {
    /**
     * Within 70 to 150% of the recording, evened alone and at [tempo] too: the speed is [frames] over how long they
     * then last.
     */
    fun fits(tempo: Int): Boolean = evened > 0 && listOf(SAME_TEMPO, tempo).all {
        frames * it >= evened * SLOWEST_TEMPO && frames * it <= evened * FASTEST_TEMPO
    }

    val percent: Double get() = 100.0 * abs(evened - frames) / frames
}

/** The line of marked beats: a beat every [period] seconds from [first] on, and the count of each mark. */
private class MarkedGrid(val first: Double, val period: Double, val counts: DoubleArray) {
    /** Where the line has the first mark. */
    val start: Double get() = first + period * counts.first()

    companion object {
        /** Before the beats of the one grid, in [FoundBeats.grids] as BeatJni.cpp lays them out. */
        private const val BEFORE_BEATS = 8

        fun of(lines: MarkedLines?): MarkedGrid? {
            val numbers = lines?.beats?.grids ?: return null
            if (numbers.size < BEFORE_BEATS || numbers[0] != 1.0) {
                return null
            }
            val beats = numbers[BEFORE_BEATS - 1].toInt()
            if (beats < 1 || numbers.size < BEFORE_BEATS + 2 * beats) {
                return null
            }
            return MarkedGrid(numbers[1], numbers[2], DoubleArray(beats) { numbers[BEFORE_BEATS + 2 * it + 1] })
        }
    }
}

/**
 * **Even out** and **As played** (ADR 0022), for the current track, with the Tempo tool: each is one step. The start
 * moves so that the line of the first mark stays, to 0:00 at the least. Marks changed afterwards change no sample.
 * Main thread.
 */
internal class EvenTool(private val window: ToolWindow, private val search: BeatSearch) {
    /**
     * From one mark to the next, the sound gets the length that their line gives the beats between. Over the joint of a
     * repeated part, it stays as it is. Nothing is changed if a part would leave 70 to 150%: that is said.
     */
    fun even() {
        val s = window.state
        if (!s.canEvenBeats) {
            return
        }
        val track = checkNotNull(s.current)
        val grid = MarkedGrid.of(s.match?.marked?.get(track.id)) ?: return
        val pieces = EditedTime.pieces(track.recordedFrames, track.edits)
        val marks = placed(track, pieces)
        if (marks.size != grid.counts.size) {
            return
        }
        val lengths = grid.counts.map { (grid.period * track.sampleRate * (it - grid.counts.first())).roundToLong() }
        val parts = (1 until marks.size)
            .filter { runsOn(pieces, marks[it - 1], marks[it]) }
            .map {
                Part(marks[it - 1], marks[it], marks[it].frame - marks[it - 1].frame, lengths[it] - lengths[it - 1])
            }
        val out = parts.firstOrNull { !it.fits(track.tempo) }
        if (out != null) {
            val at = track.ticksAt((out.from.frame + out.to.frame) / 2)
            window.show(window.state.copy(evenSaid = EvenSaid.OutOfRange(track.id, at)))
            return
        }
        val next = track.copy(evening = points(track.marks, marks.map { it.recorded }, parts))
        val first = next.speedMap.evened(marks.first().frame)
        val moved = moved(next, (grid.start * track.sampleRate).roundToLong() - first)
        change(moved)
        val most = parts.maxByOrNull { it.percent }?.takeIf { it.percent > LARGE_PERCENT } ?: return
        val at = moved.ticksAt((most.from.frame + most.to.frame) / 2)
        val said = EvenSaid.LargeChange(track.id, at, most.percent.roundToInt())
        window.show(window.state.copy(evenSaid = said))
    }

    /** The sound as recorded again; the line of the first mark stays where it is. */
    fun asPlayed() {
        val s = window.state
        if (!s.canPlayAsPlayed) {
            return
        }
        val track = checkNotNull(s.current)
        val next = track.copy(evening = emptyList())
        val now = MarkedGrid.of(s.match?.marked?.get(track.id))
        val then = now?.let { MarkedGrid.of(marked(next, it.period)) }
        val shift = if (then == null) 0 else ((now.start - then.start) * track.sampleRate).roundToLong()
        change(moved(next, shift))
    }

    /** What the marks of [track] give, as **Match** asks it; [likely] is the period that they had. */
    private fun marked(track: Track, likely: Double): MarkedLines? {
        val seconds = track.markSeconds()
        if (seconds.isEmpty()) {
            return null
        }
        return search.marked(
            seconds,
            search.foundOf(track.recording.file, track.edits)?.takeIf { it.strongest.bpm > 0 },
            likely,
            track.numFrames.toDouble() / track.sampleRate,
            track.sampleRate,
            EditedTime.pieces(track.recordedFrames, track.edits),
        )
    }

    /** The marks that the grid has counts for, in order: each where it is heard first, none too near the one before. */
    private fun placed(track: Track, pieces: List<Piece>): List<Placed> {
        val heard = track.marks.mapNotNull { mark ->
            pieces.firstOrNull { mark >= it.recorded && mark < it.recorded + it.length }
                ?.let { Placed(mark, it.first + mark - it.recorded) }
        }.sortedBy { it.frame }
        fun seconds(mark: Placed) = track.speedMap.evened(mark.frame).toDouble() / track.sampleRate
        val kept = mutableListOf<Placed>()
        for (mark in heard) {
            if (kept.isEmpty() || keptMarks(doubleArrayOf(seconds(kept.last()), seconds(mark))) == 2) {
                kept.add(mark)
            }
        }
        return kept
    }

    /** Whether the recording runs on from [from] to [to]: cuts between them or none, but no part heard again. */
    private fun runsOn(pieces: List<Piece>, from: Placed, to: Placed): Boolean {
        val between = pieces.filter { it.first + it.length > from.frame && it.first <= to.frame }
        return to.recorded > from.recorded && between.zipWithNext().all { (before, after) ->
            after.first == before.first + before.length && after.recorded >= before.recorded + before.length
        }
    }

    /**
     * A point for each of [marks]. Between two of those [counted] that are the ends of a part, the recording is
     * stretched as it says; between others and outside them, it is as recorded.
     */
    private fun points(marks: List<Long>, counted: List<Long>, parts: List<Part>): List<EvenPoint> {
        val byEnds = parts.associateBy { it.from.recorded to it.to.recorded }
        val at = counted.sorted()
        val goesTo = at.toLongArray()
        for (i in 1 until at.size) {
            val length = at[i] - at[i - 1]
            val part = byEnds[at[i - 1] to at[i]]
            goesTo[i] = goesTo[i - 1] +
                if (part == null) length else (length.toDouble() * part.evened / part.frames).roundToLong()
        }
        return marks.map { mark ->
            val after = at.indexOfFirst { it >= mark }
            val evened = when {
                after == 0 -> goesTo.first() + mark - at.first()
                after < 0 -> goesTo.last() + mark - at.last()
                else -> {
                    val share = (mark - at[after - 1]).toDouble() / (at[after] - at[after - 1])
                    goesTo[after - 1] + (share * (goesTo[after] - goesTo[after - 1])).roundToLong()
                }
            }
            EvenPoint(mark, evened)
        }
    }

    /** [track] with what was at [frames] of its sound, at 100%, at its start now, as far as the time line goes. */
    private fun moved(track: Track, frames: Long): Track {
        val ticks = TimeLine.heard(TimeLine.ticks(abs(frames), track.sampleRate), track.tempo) * frames.sign
        return track.copy(start = Placing.placed(track, track.start + ticks))
    }

    /** One step. A whole view stays whole. */
    private fun change(next: Track) {
        val s = window.state
        val view = if (s.view == FrameRange(0, s.whole)) {
            FrameRange(0, Placing.whole(s.tracks.map { if (it.id == next.id) next else it }))
        } else {
            s.view
        }
        // In frames, the shape is the same.
        window.change(listOf(Changed(next, null)), null, view, null)
    }
}

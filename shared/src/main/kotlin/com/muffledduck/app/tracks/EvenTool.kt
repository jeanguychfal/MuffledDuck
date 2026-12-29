package com.muffledduck.app.tracks

import com.muffledduck.app.model.FASTEST_TEMPO
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.model.SLOWEST_TEMPO
import com.muffledduck.app.model.TimeLine
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sign

/** A part stretched by more than this is told. */
private const val LARGE_PERCENT = 10

/**
 * How far the points have moved as a whole, which no speed depends on: the frames at 100% that the starts given by
 * **Even out** have added up to, for **As played** to take back.
 */
private val List<EvenPoint>.shift: Long get() = firstOrNull()?.let { it.evened - it.frame } ?: 0

/**
 * What [marked] gives for the marks at [seconds] of this evened track, whose sound has other lengths: it is asked
 * about the sound once evened, and its lines, which it takes for frames of a recording, are brought back into the
 * sound, and through its edits into the recording.
 */
internal fun Track.askEvened(
    marked: (DoubleArray, FoundBeats?, Double, Double, Int, List<Piece>, Boolean) -> MarkedLines?,
    seconds: DoubleArray,
    found: FoundBeats?,
    likely: Double,
    neighbor: Boolean,
): MarkedLines? {
    val length = speedMap.evened(numFrames)
    val result = marked(
        seconds, found?.evened(this), likely, length.toDouble() / sampleRate, sampleRate,
        listOf(Piece(0, 0, length + 1)), neighbor,
    ) ?: return null
    val pieces = EditedTime.pieces(recordedFrames, edits)
    fun recorded(lines: LongArray): LongArray = BeatTime.recordingFrames(
        DoubleArray(lines.size) { speedMap.unevened(lines[it]).toDouble() / sampleRate }, sampleRate, pieces,
    )
    val strongest = result.beats.strongest
    val grids = Grid.read(result.beats.grids)?.map { it.copy(lines = recorded(it.lines)) }
    val beats = FoundBeats(
        grids?.let(Grid::write) ?: result.beats.grids,
        BeatLines(recorded(strongest.frames), strongest.bpm),
    )
    return MarkedLines(beats, result.unsure, result.next, result.apart, result.slowest, result.fastest)
}

/**
 * The beats found of the sound of [track], at the times that they have once it is evened. A steady line is not one
 * any more: it gets a beat at each count.
 */
internal fun FoundBeats.evened(track: Track): FoundBeats {
    if (track.evening.isEmpty()) {
        return this
    }
    val rate = track.sampleRate
    fun evened(seconds: Double): Double = track.speedMap.evened((seconds * rate).roundToLong()).toDouble() / rate
    val moved = Grid.read(grids)?.map { grid ->
        val beats = if (grid.steady && grid.period > 0) {
            val from = ceil(-grid.first / grid.period).toInt()
            val to = floor((track.numFrames.toDouble() / rate - grid.first) / grid.period).toInt()
            (from..to).map { Beat(evened(grid.first + it * grid.period), it.toDouble()) }
        } else {
            grid.beats.map { Beat(evened(it.time), it.count) }
        }
        grid.copy(first = evened(grid.first), steady = false, beats = beats)
    } ?: return this
    return FoundBeats(Grid.write(moved), strongest)
}

private data class Beat(val time: Double, val count: Double)

/** One grid of [FoundBeats.grids], as BeatJni.cpp lays them out; [between] and [strength] are only carried. */
private data class Grid(
    val first: Double,
    val period: Double,
    val strength: Double,
    val between: Double,
    val steady: Boolean,
    val linesPerMinute: Double,
    val beats: List<Beat>,
    val lines: LongArray,
) {
    companion object {
        /** Null: not laid out so, as the numbers of a test's engine. */
        fun read(numbers: DoubleArray): List<Grid>? {
            var at = 0
            fun next(): Double = numbers[at++]
            fun count(): Int = next().toInt().also { require(it in 0..numbers.size) }
            return try {
                List(count()) {
                    val first = next()
                    val period = next()
                    val strength = next()
                    val between = next()
                    val steady = next() != 0.0
                    val linesPerMinute = next()
                    val beats = List(count()) { Beat(next(), next()) }
                    val lines = LongArray(count()) { next().toLong() }
                    Grid(first, period, strength, between, steady, linesPerMinute, beats, lines)
                }.takeIf { it.isNotEmpty() && at == numbers.size }
            } catch (_: IndexOutOfBoundsException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }

        fun write(grids: List<Grid>): DoubleArray = buildList {
            add(grids.size.toDouble())
            for (grid in grids) {
                addAll(listOf(grid.first, grid.period, grid.strength, grid.between, if (grid.steady) 1.0 else 0.0))
                add(grid.linesPerMinute)
                add(grid.beats.size.toDouble())
                grid.beats.forEach { addAll(listOf(it.time, it.count)) }
                add(grid.lines.size.toDouble())
                grid.lines.forEach { add(it.toDouble()) }
            }
        }.toDoubleArray()
    }
}

/** A mark that counts: [recorded] is its frame of the recording, [frame] that of the edited sound. */
private class Placed(val recorded: Long, val frame: Long)

/** Between two marks: [frames] of the edited sound are to last [evened], both at 100%. */
private class Part(val from: Placed, val to: Placed, val frames: Long, val evened: Long) {
    /**
     * Within 70 to 150% of the recording, evened alone and at [tempo] too: the speed is [frames] over how long they
     * then last. A frame is left for what the nodes round off.
     */
    fun fits(tempo: Int): Boolean = evened > 1 && listOf(SAME_TEMPO, tempo).all {
        frames * it >= (evened + 1) * SLOWEST_TEMPO && frames * it <= (evened - 1) * FASTEST_TEMPO
    }

    val percent: Double get() = 100.0 * abs(evened - frames) / frames
}

/**
 * **Even out** and **As played** (ADR 0022), for the current track, with the Tempo tool: each is one step. The start
 * moves so that the line of the first mark stays, to 0:00 at the least. **As played** moves it back as far. Neither
 * changes anything where the track would end after 31 minutes. Marks changed afterwards change no sample. Main thread.
 */
internal class EvenTool(private val window: ToolWindow) {
    /**
     * From one mark to the next, the sound gets the length that their line gives the beats between. Over the joint of a
     * repeated part, it stays as it is. Nothing is changed if a part would leave 70 to 150%, or if the track would end
     * after 31 minutes: that is said.
     */
    fun even() {
        val s = window.state
        if (!s.canEvenBeats) {
            return
        }
        val track = checkNotNull(s.current)
        // The line of the marks: a beat every period from first on, and the count of each.
        val grid = s.match?.marked?.get(PartId(track.id))?.let { Grid.read(it.beats.grids) }?.first() ?: return
        val counts = grid.beats.map { it.count }
        val pieces = EditedTime.pieces(track.recordedFrames, track.edits)
        val marks = placed(track, pieces)
        if (counts.isEmpty() || marks.size != counts.size) {
            return
        }
        val lengths = counts.map { (grid.period * track.sampleRate * (it - counts.first())).roundToLong() }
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
        val points = points(track.marks, marks.map { it.recorded }, parts)
        val even = track.copy(evening = points)
        // From where its line has the first mark to where the evened sound has it.
        val line = ((grid.first + grid.period * counts.first()) * track.sampleRate).roundToLong()
        val former = track.evening.shift
        val all = former + line - even.speedMap.evened(marks.first().frame)
        val next = even.copy(evening = points.map { EvenPoint(it.frame, it.evened + all) })
        // As far as the whole shift is heard more than the former one: not the step alone, whose rounding would
        // add up, and **As played** takes back the whole.
        val moved = moved(track, next, heard(all, track) - heard(former, track)) ?: return
        change(moved)
        val most = parts.maxByOrNull { it.percent }?.takeIf { it.percent > LARGE_PERCENT } ?: return
        val at = moved.ticksAt((most.from.frame + most.to.frame) / 2)
        val said = EvenSaid.LargeChange(track.id, at, most.percent.roundToInt())
        window.show(window.state.copy(evenSaid = said))
    }

    /**
     * The sound as recorded again, and the start as far back as **Even out** moved it. Nothing is changed if the track
     * would then end after 31 minutes: that is said.
     */
    fun asPlayed() {
        val s = window.state
        if (!s.canPlayAsPlayed) {
            return
        }
        val track = checkNotNull(s.current)
        change(moved(track, track.copy(evening = emptyList()), -heard(track.evening.shift, track)) ?: return)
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

    /** The ticks that [frames] at 100% of [track] last at its tempo; negative too. */
    private fun heard(frames: Long, track: Track): Long =
        TimeLine.heard(TimeLine.ticks(abs(frames), track.sampleRate), track.tempo) * frames.sign

    /**
     * [next], made of [track], with its start [ticks] later, at 0:00 at the least. Null, and said: it would end after
     * 31 minutes. It is not moved earlier to fit, as for a tempo: that would move its line.
     */
    private fun moved(track: Track, next: Track, ticks: Long): Track? {
        val start = maxOf(0, track.start + ticks)
        if (start + next.ticks(next.numFrames) > TimeLine.LONGEST) {
            window.show(window.state.copy(evenSaid = EvenSaid.NoRoom(track.id)))
            return null
        }
        return next.copy(start = start)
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

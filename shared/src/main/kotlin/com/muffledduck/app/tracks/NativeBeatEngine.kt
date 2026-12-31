package com.muffledduck.app.tracks

import com.muffledduck.app.loadNativeLibrary
import java.io.File
import kotlin.math.roundToInt

/** What a step gives once the search is done, as BeatJni.cpp; below 0, it failed. */
private const val DONE = 1000

/** The numbers before the grid of marked beats, as BeatJni.cpp. */
private const val BEFORE_GRID = 7

/**
 * BeatEngine backed by the C++ RisesFinder, findBeats, match, matchSections, matchLines, apartFrom, beatsOfMarks and
 * whereToSplit, through JNI. The native side logs why it failed.
 */
class NativeBeatEngine : BeatEngine {
    override fun open(file: File, sampleRate: Int, recordedFrames: Long): RisesSearch? {
        // As UTF-8 bytes: JNI strings would break names with an emoji.
        val handle = nativeOpen(file.absolutePath.toByteArray(Charsets.UTF_8), sampleRate, recordedFrames)
        return if (handle != 0L) Search(handle) else null
    }

    override fun beats(rises: FloatArray, sampleRate: Int, pieces: List<Piece>): FoundBeats? {
        val numbers = nativeBeats(BeatTime.through(rises, sampleRate, pieces)) ?: return null
        return found(numbers, sampleRate, pieces)
    }

    override fun marked(
        marks: DoubleArray,
        found: FoundBeats?,
        likely: Double,
        soundSeconds: Double,
        sampleRate: Int,
        pieces: List<Piece>,
        neighbor: Boolean,
    ): MarkedLines? {
        val numbers = nativeMarked(marks, found?.grids, likely, soundSeconds, neighbor) ?: return null
        val end = BEFORE_GRID + numbers[BEFORE_GRID - 1].toInt()
        val beats = found(numbers.copyOfRange(BEFORE_GRID, end), sampleRate, pieces)
        val known = found(numbers.copyOfRange(end, numbers.size), sampleRate, pieces)
        val (unsure, next, apart, slowest, fastest) = numbers
        val split = numbers[BEFORE_GRID - 2]
        return MarkedLines(
            beats,
            unsure.takeUnless { it.isNaN() },
            next.takeUnless { it.isNaN() },
            apart,
            slowest,
            fastest,
            split.takeUnless { it.isNaN() },
            known,
        )
    }

    /** The beats of the grids that the native side wrote, their lines turned into frames of the recording. */
    private fun found(numbers: DoubleArray, sampleRate: Int, pieces: List<Piece>): FoundBeats {
        val grids = Grids.read(numbers) { BeatTime.recordingFrames(it, sampleRate, pieces) }
        val strongest = grids.grids.firstOrNull()?.let { BeatLines(it.frames, it.linesPerMinute.toFloat()) }
        return FoundBeats(grids.numbers, strongest ?: BeatLines(LongArray(0), 0f))
    }

    override fun match(reference: PlacedBeats, track: PlacedBeats, trackFromMarks: Boolean): BeatMatch? {
        val found = nativeMatch(
            reference.beats.grids,
            reference.tempo,
            reference.startSeconds,
            track.beats.grids,
            track.tempo,
            track.startSeconds,
            trackFromMarks,
        )
        // Null: failed. Empty: not sure.
        if (found == null || found.isEmpty()) {
            return null
        }
        val (tempo, start, apart) = found
        val theirs = Grids.read(reference.beats.grids).grids[found[3].toInt()]
        val ours = Grids.read(track.beats.grids).grids[found[4].toInt()]
        // In the count of the reference: its beats for one of the track, and two lines for a beat if it has halves.
        val halves = (theirs.linesPerMinute * theirs.period / 60).roundToInt()
        return BeatMatch(
            tempo.toInt(),
            start,
            apart.toFloat(),
            BeatLines(theirs.frames, theirs.linesPerMinute.toFloat()),
            BeatLines(ours.frames, (60 / ours.period * found[5] * halves).toFloat()),
        )
    }

    override fun matchSections(
        reference: List<PlacedSection>,
        referenceStart: Double,
        track: List<PlacedSection>,
        startSeconds: Double,
    ): SectionsMatch? {
        val found = nativeMatchSections(numbersOf(reference), referenceStart, numbersOf(track), startSeconds)
        // Null: failed. Empty: not sure.
        if (found == null || found.isEmpty()) {
            return null
        }
        return SectionsMatch(
            List(track.size) { found[1 + it].toInt() },
            found[0],
            List(track.size) { found[1 + track.size + it].toFloat() },
        )
    }

    override fun matchLines(
        leader: List<PlacedSection>,
        leaderStart: Double,
        track: PlacedBeats,
        marks: DoubleArray,
        bend: Boolean,
    ): LineMatch? {
        val found = nativeMatchLines(
            numbersOf(leader), leaderStart, track.beats.grids, track.tempo, track.startSeconds, marks, bend,
            marksOf(leader),
        )
        // Null: failed. Empty: not sure.
        if (found == null || found.isEmpty()) {
            return null
        }
        var at = 0
        fun next() = found[at++]
        val tempo = next().toInt()
        val start = next()
        val most = next()
        // Of the leader as one grid: two lines for a beat if it has halves.
        val halves = next().toInt()
        val ours = Grids.read(track.beats.grids).grids[next().toInt()]
        val count = next()
        val bends = List(next().toInt()) { Bend(next(), next()) }
        val leftOut = DoubleArray(next().toInt()) { next() }
        // As match gives the lines of the track.
        val lines = BeatLines(ours.frames, (60 / ours.period * count * halves).toFloat())
        return LineMatch(tempo, start, bends, leftOut, most, lines)
    }

    override fun apartFrom(leader: List<PlacedSection>, leaderStart: Double, track: PlacedBeats): Apart? {
        val found = nativeApartFrom(
            numbersOf(leader), leaderStart, track.beats.grids, track.tempo, track.startSeconds, marksOf(leader),
        )
        // Null: failed. Empty: no beats.
        if (found == null || found.isEmpty()) {
            return null
        }
        val (most, known, few) = found
        return Apart(most, found.copyOfRange(3, found.size), known.toInt(), few != 0.0)
    }

    /** The marks of the leader, in seconds as heard from its start. */
    private fun marksOf(leader: List<PlacedSection>): DoubleArray {
        val times = ArrayList<Double>()
        var from = 0.0
        for (section in leader) {
            val slope = 10_000.0 / section.tempo
            section.marks.forEach { times.add(from + it * slope) }
            from += section.seconds * slope
        }
        return times.toDoubleArray()
    }

    /** As BeatJni.cpp reads sections. */
    private fun numbersOf(sections: List<PlacedSection>): DoubleArray {
        val numbers = ArrayList<Double>()
        numbers.add(sections.size.toDouble())
        for (section in sections) {
            numbers.add(section.seconds)
            numbers.add(section.tempo.toDouble())
            numbers.add(if (section.kept) 1.0 else 0.0)
            // No beats may be no number at all: C++ reads a count of grids.
            if (section.beats.grids.isEmpty()) {
                numbers.add(0.0)
            }
            section.beats.grids.forEach { numbers.add(it) }
        }
        return numbers.toDoubleArray()
    }

    /** Once closed, it does nothing. */
    private class Search(private var handle: Long) : RisesSearch {
        override fun step(): Int? {
            if (handle == 0L) {
                return null
            }
            return nativeStep(handle).takeIf { it in 0..DONE }
        }

        override fun result(): FloatArray {
            check(handle != 0L) { "the search is closed" }
            // Null: no memory, and the JVM throws its own error.
            return checkNotNull(nativeRises(handle))
        }

        override fun close() {
            if (handle != 0L) {
                nativeClose(handle)
                handle = 0L
            }
        }
    }

    private class Grid(val period: Double, val linesPerMinute: Double, val frames: LongArray)

    /**
     * The grids of the beats of a track, as BeatJni.cpp lays them out: their number, then for each: first, period,
     * strength, between, steady, lines per minute, the number of beats, time and count of each, the number of lines, and
     * each line. A line is a time from the native side, and a frame of the recording in [FoundBeats.grids].
     */
    private class Grids(val grids: List<Grid>, val numbers: DoubleArray) {
        companion object {
            private const val BEFORE_BEATS = 6
            private const val PERIOD = 1
            private const val LINES_PER_MINUTE = 5

            /** [frames] turns the lines into frames of the recording. */
            fun read(
                numbers: DoubleArray,
                frames: (DoubleArray) -> LongArray = { lines -> LongArray(lines.size) { lines[it].toLong() } },
            ): Grids {
                val written = ArrayList<Double>(numbers.size)
                written.add(numbers[0])
                var at = 1
                val grids = List(numbers[0].toInt()) {
                    val beats = numbers[at + BEFORE_BEATS].toInt()
                    val linesAt = at + BEFORE_BEATS + 1 + 2 * beats
                    val lines = numbers[linesAt].toInt()
                    val found = frames(numbers.copyOfRange(linesAt + 1, linesAt + 1 + lines))
                    for (i in at until linesAt) {
                        written.add(numbers[i])
                    }
                    written.add(found.size.toDouble())
                    found.forEach { written.add(it.toDouble()) }
                    val grid = Grid(numbers[at + PERIOD], numbers[at + LINES_PER_MINUTE], found)
                    at = linesAt + 1 + lines
                    grid
                }
                return Grids(grids, written.toDoubleArray())
            }
        }
    }

    private companion object {
        init {
            loadNativeLibrary()
        }

        @JvmStatic external fun nativeOpen(path: ByteArray, sampleRate: Int, recordedFrames: Long): Long
        @JvmStatic external fun nativeStep(handle: Long): Int
        @JvmStatic external fun nativeRises(handle: Long): FloatArray?
        @JvmStatic external fun nativeClose(handle: Long)
        @JvmStatic external fun nativeBeats(rises: FloatArray): DoubleArray?
        @JvmStatic external fun nativeMarked(
            marks: DoubleArray,
            found: DoubleArray?,
            likely: Double,
            soundSeconds: Double,
            neighbor: Boolean,
        ): DoubleArray?
        @JvmStatic external fun nativeMatch(
            reference: DoubleArray,
            referenceTempo: Int,
            referenceStart: Double,
            track: DoubleArray,
            trackTempo: Int,
            trackStart: Double,
            trackFromMarks: Boolean,
        ): DoubleArray?
        @JvmStatic external fun nativeMatchLines(
            leader: DoubleArray,
            leaderStart: Double,
            track: DoubleArray,
            trackTempo: Int,
            trackStart: Double,
            marks: DoubleArray,
            bend: Boolean,
            leaderMarks: DoubleArray,
        ): DoubleArray?
        @JvmStatic external fun nativeApartFrom(
            leader: DoubleArray,
            leaderStart: Double,
            track: DoubleArray,
            trackTempo: Int,
            trackStart: Double,
            leaderMarks: DoubleArray,
        ): DoubleArray?
        @JvmStatic external fun nativeMatchSections(
            reference: DoubleArray,
            referenceStart: Double,
            track: DoubleArray,
            trackStart: Double,
        ): DoubleArray?
    }
}

package com.muffledduck.app.fakes

import com.muffledduck.app.tracks.Apart
import com.muffledduck.app.tracks.BeatEngine
import com.muffledduck.app.tracks.BeatLines
import com.muffledduck.app.tracks.BeatMatch
import com.muffledduck.app.tracks.BeatTime
import com.muffledduck.app.tracks.FoundBeats
import com.muffledduck.app.tracks.LineMatch
import com.muffledduck.app.tracks.MarkedLines
import com.muffledduck.app.tracks.Piece
import com.muffledduck.app.tracks.PlacedBeats
import com.muffledduck.app.tracks.PlacedSection
import com.muffledduck.app.tracks.RisesSearch
import com.muffledduck.app.tracks.SectionsMatch
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.IEEErem
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Lines of [bpm] over a recording of [sampleRate] and [recordedFrames], the first at its start. */
fun beatLines(bpm: Float = 120f, sampleRate: Int = 48_000, recordedFrames: Long = 480_000): BeatLines {
    val period = sampleRate * 60.0 / bpm
    val count = (recordedFrames / period).toInt()
    return BeatLines(LongArray(count) { (it * period).roundToLong() }, bpm)
}

/**
 * A BeatEngine without native code. A search for rises takes [steps] steps, the last one done. It refuses a file that
 * is gone, and fails when the file goes during the search, or is in [failing]; its beats fail if it is in
 * [beatsFailing]. A recording has the lines that [lines] has for it, or those of 120 BPM; one in [noBeat] has no clear
 * beat. A match brings the track to the BPM of the reference, halved or doubled to be near 100%, and leaves its start;
 * [answer] can change that, or give null: not sure.
 *
 * Marks count from the first: each gap is the whole number of beats (at least 1) of the found BPM, or else of the
 * likely period, nearest to it. The lines are even, from the first mark to both ends. A single mark has the found BPM,
 * or no line and 0. Never unsure; the next place is as the real one. [markedAnswer] can change that, or give null:
 * failed. Its grid has these counts, as BeatJni.cpp lays one out, for **Even out**.
 *
 * [matchSections] does to each section what a match does, but leaves one without beats; [sectionsAnswer]
 * can change that, or give null: not sure, as it is without a section to match.
 *
 * [matchLines] is a match of the leader, without a bend: it counts in [matches] and [answer] applies; [linesAnswer] can
 * change what it gives, or give null: not sure. [apartFrom] takes each
 * line of the track to the nearest line of a leader whose lines go on evenly, at the BPM of its first section; a line
 * over 0.03 s off is far. Null: no line in one of them.
 */
class FakeBeatEngine : BeatEngine {
    val lines = mutableMapOf<File, BeatLines>()
    val noBeat = mutableSetOf<File>()
    val failing = mutableSetOf<File>()

    /** The recordings whose [beats] fail, though their rises are made. */
    val beatsFailing = mutableSetOf<File>()
    var steps = 4

    /** Before each step, with the number of those taken in this search. */
    var onStep: (Int) -> Unit = {}

    var answer: (reference: File, track: File, match: BeatMatch) -> BeatMatch? = { _, _, match -> match }

    var markedAnswer: (MarkedLines) -> MarkedLines? = { it }

    /** The marks of each call of [marked], with its likely period. */
    val markedCalls = mutableListOf<Pair<List<Double>, Double>>()

    /** Of each call of [marked]: the likely period was that of the section beside. */
    val neighbors = mutableListOf<Boolean>()

    /** The files asked for, also those refused. */
    val opens = mutableListOf<File>()
    var stepsTaken = 0
        private set
    var closes = 0
        private set

    /** The recordings whose beats were asked for, with the pieces of the edits. */
    val beatsCalls = mutableListOf<Pair<File, List<Piece>>>()

    /** The matches asked for: the reference, then the track. */
    val matches = mutableListOf<Pair<File, File>>()

    /** Of each of [matches]: the beats of the track came from its marks. */
    val matchedFromMarks = mutableListOf<Boolean>()

    private class Recorded(val file: File, val sampleRate: Int, val frames: Long)

    /** The rises of a search, and the grids of its beats, are only the place of the recording in this list. */
    private val recorded = mutableListOf<Recorded>()

    /** For marked beats without found ones, which belong to no file: File(""). */
    fun fileOf(beats: FoundBeats): File = recorded.getOrNull(placeOf(beats))?.file ?: File("")

    /** The found beats of a sound are its place in [recorded] alone; a marked grid has it as its strength. */
    private fun placeOf(beats: FoundBeats): Int =
        if (beats.grids.isEmpty()) -1 else beats.grids[if (beats.grids.size == 1) 0 else 3].toInt()

    /** One grid: the first beat, the period, the file, then each mark with its count, and no lines. */
    private fun grid(marks: DoubleArray, counts: IntArray, period: Double, bpm: Float, file: Int): DoubleArray {
        val head = listOf(1.0, marks[0], period, file.toDouble(), 0.0, 1.0, bpm.toDouble(), marks.size.toDouble())
        val beats = marks.indices.flatMap { listOf(marks[it], counts[it].toDouble()) }
        return (head + beats + 0.0).toDoubleArray()
    }

    override fun open(file: File, sampleRate: Int, recordedFrames: Long): RisesSearch? {
        opens.add(file)
        if (!file.isFile) {
            return null
        }
        recorded.add(Recorded(file, sampleRate, recordedFrames))
        return Search(file, recorded.lastIndex)
    }

    override fun beats(rises: FloatArray, sampleRate: Int, pieces: List<Piece>): FoundBeats? {
        val it = recorded[rises[0].toInt()]
        beatsCalls.add(it.file to pieces)
        if (it.file in beatsFailing) {
            return null
        }
        val found = if (it.file in noBeat) {
            BeatLines(LongArray(0), 0f)
        } else {
            lines[it.file] ?: beatLines(sampleRate = it.sampleRate, recordedFrames = it.frames)
        }
        return FoundBeats(doubleArrayOf(rises[0].toDouble()), found)
    }

    override fun match(reference: PlacedBeats, track: PlacedBeats, trackFromMarks: Boolean): BeatMatch? {
        val theirs = fileOf(reference.beats)
        val ours = fileOf(track.beats)
        matches.add(theirs to ours)
        matchedFromMarks.add(trackFromMarks)
        // No clear beat and no marks that give one.
        if (reference.beats.strongest.bpm == 0f || track.beats.strongest.bpm == 0f) {
            return null
        }
        val own = track.beats.strongest
        val heard = reference.beats.strongest.bpm * reference.tempo / 10_000f
        val octaves = log2(heard / own.bpm)
        val count = 2f.pow(-octaves.roundToInt())
        val tempo = (10_000 * heard / own.bpm * count).roundToInt()
        val match = BeatMatch(
            tempo,
            track.startSeconds,
            0f,
            reference.beats.strongest,
            BeatLines(own.frames, own.bpm / count),
        )
        return answer(theirs, ours, match)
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
        markedCalls.add(marks.toList() to likely)
        neighbors.add(neighbor)
        val foundBpm = found?.strongest?.bpm ?: 0f
        val unit = if (foundBpm > 0f) 60.0 / foundBpm else likely
        val counts = IntArray(marks.size)
        for (i in 1 until marks.size) {
            counts[i] = counts[i - 1] + maxOf(1, ((marks[i] - marks[i - 1]) / unit).roundToInt())
        }
        val span = counts.last()
        val period = when {
            span > 0 -> (marks.last() - marks.first()) / span
            foundBpm > 0f -> unit
            else -> 0.0
        }
        val lines = if (period > 0) {
            val from = ceil(-marks[0] / period).toInt()
            val to = floor((soundSeconds - marks[0]) / period).toInt()
            DoubleArray(to - from + 1) { marks[0] + (from + it) * period }
        } else {
            DoubleArray(0)
        }
        val bpm = if (period > 0) (60 / period).toFloat() else 0f
        val ahead = if (marks.size > 1) minOf(2 * maxOf(span, 1), 16) * period else 0.0
        val next = when {
            ahead <= 0 -> null
            marks.last() + ahead <= soundSeconds -> marks.last() + ahead
            marks.first() - ahead >= 0 -> marks.first() - ahead
            else -> null
        }
        val between = (1 until marks.size).map { 60 * (counts[it] - counts[it - 1]) / (marks[it] - marks[it - 1]) }
        val beats = FoundBeats(
            grid(marks, counts, period, bpm, found?.let(::placeOf) ?: -1),
            BeatLines(BeatTime.recordingFrames(lines, sampleRate, pieces), bpm),
        )
        val apart = marks.indices.maxOf { abs(marks[it] - marks[0] - counts[it] * period) }
        return markedAnswer(
            MarkedLines(beats, null, next, apart, between.minOrNull() ?: 0.0, between.maxOrNull() ?: 0.0),
        )
    }

    /** The calls of [matchSections]: the reference, then the track. */
    val sectionMatches = mutableListOf<Pair<List<PlacedSection>, List<PlacedSection>>>()

    var sectionsAnswer: (SectionsMatch) -> SectionsMatch? = { it }

    override fun matchSections(
        reference: List<PlacedSection>,
        referenceStart: Double,
        track: List<PlacedSection>,
        startSeconds: Double,
    ): SectionsMatch? {
        sectionMatches.add(reference to track)
        val heard = reference.first().beats.strongest.bpm * reference.first().tempo / 10_000f
        fun free(section: PlacedSection) = section.beats.strongest.bpm > 0f
        if (heard == 0f || track.none(::free)) {
            return null
        }
        val tempos = track.map {
            if (free(it)) {
                val own = it.beats.strongest.bpm
                (10_000 * heard / own * 2f.pow(-log2(heard / own).roundToInt())).roundToInt()
            } else {
                it.tempo
            }
        }
        return sectionsAnswer(SectionsMatch(tempos, startSeconds, List(track.size) { 0f }))
    }

    /** The calls of [matchLines]: the leader, the track, its marks and whether to bend. */
    val lineMatches = mutableListOf<LineMatchCall>()

    var linesAnswer: (track: File, match: LineMatch) -> LineMatch? = { _, match -> match }

    /** [sections]: those of the leader. */
    class LineMatchCall(
        val leader: File,
        val track: File,
        val marks: List<Double>,
        val bend: Boolean,
        val sections: Int,
    )

    override fun matchLines(
        leader: List<PlacedSection>,
        leaderStart: Double,
        track: PlacedBeats,
        marks: DoubleArray,
        bend: Boolean,
    ): LineMatch? {
        val ours = fileOf(track.beats)
        val first = firstWithBeats(leader)
        lineMatches.add(LineMatchCall(fileOf(first.beats), ours, marks.toList(), bend, leader.size))
        val found = match(PlacedBeats(first.beats, first.tempo, leaderStart), track, marks.isNotEmpty()) ?: return null
        val match =
            LineMatch(found.tempo, found.startSeconds, emptyList(), DoubleArray(0), 0.0, found.track)
        return linesAnswer(ours, match)
    }

    /** How often [apartFrom] was asked. */
    var apartCalls = 0
        private set

    override fun apartFrom(leader: List<PlacedSection>, leaderStart: Double, track: PlacedBeats): Apart? {
        apartCalls++
        val first = firstWithBeats(leader)
        val theirs = heardLines(first.beats, first.tempo, leaderStart)
        val ours = heardLines(track.beats, track.tempo, track.startSeconds)
        val bpm = first.beats.strongest.bpm * first.tempo / 10_000.0
        if (theirs.isEmpty() || ours.isEmpty() || bpm <= 0) {
            return null
        }
        val period = 60 / bpm
        val offs = ours.map { abs((it - theirs.first()).IEEErem(period)) }
        val far = ours.indices.filter { offs[it] > 0.03 }
        val few = far.isNotEmpty() && far.size * 10 <= ours.size
        val seconds = DoubleArray(far.size) { (ours[far[it]] - track.startSeconds) * track.tempo / 10_000 }
        return Apart(offs.max(), seconds, ours.size, few)
    }

    private fun firstWithBeats(leader: List<PlacedSection>): PlacedSection =
        leader.firstOrNull { it.beats.strongest.bpm > 0f } ?: leader.first()

    private fun heardLines(beats: FoundBeats, tempo: Int, startSeconds: Double): List<Double> {
        val rate = recorded.getOrNull(placeOf(beats))?.sampleRate ?: 48_000
        return beats.strongest.frames.map { startSeconds + it.toDouble() / rate * 10_000 / tempo }
    }

    private inner class Search(private val file: File, private val place: Int) : RisesSearch {
        private var taken = 0

        override fun step(): Int? {
            onStep(taken)
            stepsTaken++
            taken++
            return if (file in failing || !file.isFile) null else minOf(taken, steps) * 1000 / steps
        }

        override fun result(): FloatArray {
            check(taken >= steps) { "the search is not done" }
            return floatArrayOf(place.toFloat())
        }

        override fun close() {
            closes++
        }
    }
}

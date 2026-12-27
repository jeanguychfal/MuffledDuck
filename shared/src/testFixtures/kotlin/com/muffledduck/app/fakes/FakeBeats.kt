package com.muffledduck.app.fakes

import com.muffledduck.app.tracks.BeatEngine
import com.muffledduck.app.tracks.BeatLines
import com.muffledduck.app.tracks.BeatMatch
import com.muffledduck.app.tracks.FoundBeats
import com.muffledduck.app.tracks.Piece
import com.muffledduck.app.tracks.PlacedBeats
import com.muffledduck.app.tracks.RisesSearch
import java.io.File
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
 * A BeatEngine without native code. A search for rises takes [steps] steps, the last one done. It refuses a file that is
 * gone, and fails when the file goes during the search, or is in [failing]; its beats fail if it is in [beatsFailing]. A recording has the lines that [lines] has
 * for it, or those of 120 BPM; one in [noBeat] has no clear beat. A match brings the track to the BPM of the reference,
 * halved or doubled to be near 100%, and leaves its start; [answer] can change that, or give null: not sure.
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

    private class Recorded(val file: File, val sampleRate: Int, val frames: Long)

    /** The rises of a search, and the grids of its beats, are only the place of the recording in this list. */
    private val recorded = mutableListOf<Recorded>()

    fun fileOf(beats: FoundBeats): File = recorded[beats.grids[0].toInt()].file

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

    override fun match(reference: PlacedBeats, track: PlacedBeats): BeatMatch? {
        val theirs = fileOf(reference.beats)
        val ours = fileOf(track.beats)
        matches.add(theirs to ours)
        if (theirs in noBeat || ours in noBeat) {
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

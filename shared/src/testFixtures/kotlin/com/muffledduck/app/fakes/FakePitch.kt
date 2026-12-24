package com.muffledduck.app.fakes

import com.muffledduck.app.tracks.FoundNote
import com.muffledduck.app.tracks.PitchEngine
import com.muffledduck.app.tracks.PitchMap
import com.muffledduck.app.tracks.PitchSearch
import java.io.File

/**
 * A map of a recording of [sampleRate] and [recordedFrames], with a note of 2 marks for each of [midis], in equal parts
 * of the recording. Without [midis], no clear note.
 */
fun pitchMap(
    sampleRate: Int = 48_000,
    recordedFrames: Long = 480_000,
    midis: List<Double> = listOf(60.3),
    soundSeconds: Double = recordedFrames.toDouble() / sampleRate,
    clearSeconds: Double = if (midis.isEmpty()) 0.0 else soundSeconds,
): PitchMap {
    val part = recordedFrames.toDouble() / maxOf(1, midis.size)
    val marks = DoubleArray(2 * midis.size) { (it / 2 + 0.25 + 0.5 * (it % 2)) * part }
    val notes = midis.mapIndexed { i, midi -> FoundNote(2 * i, 2 * i + 2, midi, joined = false) }
    return PitchMap(sampleRate, recordedFrames, marks, FloatArray(marks.size) { 200f }, notes, clearSeconds, soundSeconds)
}

/**
 * A PitchEngine without native code. A search takes [steps] steps, the last one done. It gives the map that [maps] has
 * for the file, or one with one clear note. As the real one, it refuses a file that is gone or has another rate or
 * length, which is that of its map in [maps], and fails when the file goes during the search, or is in [failing].
 */
class FakePitchEngine : PitchEngine {
    val maps = mutableMapOf<File, PitchMap>()
    val failing = mutableSetOf<File>()
    var steps = 4

    /** Before each step, with the number of those taken in this search. */
    var onStep: (Int) -> Unit = {}

    /** The files asked for, also those refused. */
    val opens = mutableListOf<File>()
    var stepsTaken = 0
        private set
    var closes = 0
        private set

    override fun open(file: File, sampleRate: Int, recordedFrames: Long): PitchSearch? {
        opens.add(file)
        val map = maps[file] ?: pitchMap(sampleRate, recordedFrames)
        if (!file.isFile || map.sampleRate != sampleRate || map.recordedFrames != recordedFrames) {
            return null
        }
        return Search(file, map)
    }

    private inner class Search(private val file: File, private val map: PitchMap) : PitchSearch {
        private var taken = 0

        override fun step(): Int? {
            onStep(taken)
            stepsTaken++
            taken++
            return if (file in failing || !file.isFile) null else minOf(taken, steps) * 1000 / steps
        }

        override fun result(): PitchMap {
            check(taken >= steps) { "the search is not done" }
            return map
        }

        override fun close() {
            closes++
        }
    }
}

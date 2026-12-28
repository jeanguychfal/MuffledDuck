package com.muffledduck.app.tracks

import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.Gain
import kotlin.math.log10
import kotlin.math.pow

// Counted in blocks of 10 ms.
private const val SMOOTH_EACH_SIDE = 1
private const val LOUD_RANK = 20
private const val NOISE_WINDOW = 20
private const val SHORTEST_PAUSE = 20
private const val SHORTEST_RUN = 5
private const val MARGIN = 2
private const val VOLUME_WINDOW = 40

// In dB.
private const val UNDER_THE_LOUDEST = 10.0
private const val SILENCE = -75.0
private const val QUIETEST_SOUND = -55.0

// The three constants of the threshold.
private const val OVER_THE_NOISE = 10.0
private const val UNDER_THE_LEVEL = 35.0
private const val NEAREST_THE_LEVEL = 10.0

// A stretch of 0.2 s can be noise if its two halves are this near, and its piece is this much louder on one side.
private const val STEADY = 1.5
private const val SOUND_OVER_NOISE = 20.0

// What is this much above it on the other side too is a sound: the stretch is a pause between two.
private const val OTHER_SIDE_OVER_NOISE = 10.0

// Quiet with a sound on one side only is noise if quiet with a sound on the other side only is this near its level.
private const val ONE_LEVEL = 3.0

/**
 * Where the sounds of a track are and how loud each is (ADR 0017), from the energies of [Loudness]. Pure functions. A
 * block belongs to a range of frames that has its middle.
 */
internal object SoundFinder {
    /** The sounds of a sound of [numFrames] frames, in order. */
    fun sounds(loudness: Loudness, numFrames: Long): List<FrameRange> {
        val powers = loudness.powers
        if (powers.isEmpty()) {
            return emptyList()
        }
        val smoothed = DoubleArray(powers.size) { block ->
            val from = maxOf(0, block - SMOOTH_EACH_SIDE)
            val end = minOf(powers.size, block + SMOOTH_EACH_SIDE + 1)
            var sum = 0.0
            for (beside in from until end) {
                sum += powers[beside]
            }
            sum / (end - from)
        }
        val threshold = threshold(powers, smoothed) ?: return emptyList()
        val blockFrames = loudness.blockFrames.toLong()
        return runs(smoothed, power(threshold)).mapNotNull {
            val first = maxOf(0L, (it.first - MARGIN) * blockFrames)
            val end = minOf(numFrames, (it.last + 1 + MARGIN) * blockFrames)
            if (first < end) FrameRange(first, end) else null
        }
    }

    /** In dB: what [range] sounds like to the ear. Null: under -75 dB, not a finite number, or no block. */
    fun volume(loudness: Loudness, range: FrameRange): Float? {
        val first = block(loudness, range.first)
        val end = block(loudness, range.end)
        if (first >= end) {
            return null
        }
        val sums = sums(DoubleArray(end - first) { loudness.powers[first + it].toDouble() })
        // A range shorter than a window is one window: the ear adds up a short sound.
        val length = minOf(VOLUME_WINDOW, end - first)
        val windows = DoubleArray(end - first - length + 1) { (sums[it + length] - sums[it]) / VOLUME_WINDOW }
        val largest = windows.max()
        if (largest <= 0) {
            return null
        }
        val gate = largest / 10.0.pow(UNDER_THE_LOUDEST / 10)
        // Under exact silence, as the tail of the filters is, or beyond any number: no volume.
        return db(windows.filter { it >= gate }.average()).toFloat().takeIf { it.isFinite() && it >= SILENCE }
    }

    /** The median; null without any. */
    fun shared(volumes: List<Float>): Float? {
        if (volumes.isEmpty()) {
            return null
        }
        val sorted = volumes.sorted()
        return (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2
    }

    /** [loudness] after [gains], without reading the sound. The ramps of 10 ms are not told apart. */
    fun changed(loudness: Loudness, gains: List<Gain>): Loudness {
        val powers = loudness.powers.copyOf()
        for (gain in gains) {
            val factor = 10f.pow(gain.centibels / 1000f)
            for (block in block(loudness, gain.range.first) until block(loudness, gain.range.end)) {
                powers[block] *= factor
            }
        }
        return Loudness(loudness.sampleRate, powers)
    }

    /** The first block whose middle is at [frame] or after it. */
    private fun block(loudness: Loudness, frame: Long): Int {
        val size = loudness.blockFrames.toLong()
        return Math.floorDiv(2 * frame + size - 1, 2 * size).coerceIn(0L, loudness.powers.size.toLong()).toInt()
    }

    /** In dB, what a block of a sound is above. Null: there is no sound. */
    private fun threshold(powers: FloatArray, smoothed: DoubleArray): Double? {
        val sorted = smoothed.sortedArray()
        val loudest = db(sorted.last())
        // The 20th loudest rather than the loudest, but one short sound in a long silence is not lost.
        val loud = maxOf(db(sorted[maxOf(0, sorted.size - LOUD_RANK)]), loudest - UNDER_THE_LOUDEST)
        // This covers "nothing above -75" too.
        if (loud < QUIETEST_SOUND) {
            return null
        }
        val lowest = maxOf(loud - UNDER_THE_LEVEL, QUIETEST_SOUND)
        val noise = noise(powers, smoothed) ?: return lowest
        val threshold = maxOf(noise + OVER_THE_NOISE, lowest)
        // As loud as the sounds: there is no pause but silence.
        return if (threshold > loud - NEAREST_THE_LEVEL) lowest else threshold
    }

    /**
     * In dB. Null: nothing can be told to be the noise. A piece is a longest stretch without exact silence, or near
     * it, and the noise is in one: a steady 0.2 s with a sound of the piece far above it on one side, and either a
     * sound on the other side too, or quiet of one level before and after its sounds. The end of a fade has a sound on
     * one side only, and no quiet of its level.
     */
    private fun noise(powers: FloatArray, smoothed: DoubleArray): Double? {
        val silence = power(SILENCE)
        val sums = sums(DoubleArray(powers.size) { powers[it].toDouble() })
        var quietest = Double.POSITIVE_INFINITY
        var first = 0
        for (end in 0..powers.size) {
            if (end < powers.size && powers[end] >= silence) {
                continue
            }
            // A piece under 0.2 s has no stretch to look at.
            if (end - first >= NOISE_WINDOW) {
                quietest = minOf(quietest, noiseOfPiece(sums, smoothed, first, end))
            }
            first = end + 1
        }
        return if (quietest == Double.POSITIVE_INFINITY) null else db(quietest)
    }

    /**
     * The noise that the piece from [first] to [end] tells, as a mean energy; infinite: none. [sums] are those of the
     * powers. Energies are compared by their ratios: a logarithm for each block would double the time of a search.
     */
    private fun noiseOfPiece(sums: DoubleArray, smoothed: DoubleArray, first: Int, end: Int): Double {
        // At n, the loudest block from n to the end of the piece.
        val loudestFrom = DoubleArray(end - first + 1)
        for (block in end - 1 downTo first) {
            loudestFrom[block - first] = maxOf(loudestFrom[block - first + 1], smoothed[block])
        }
        var loudestBefore = 0.0
        var between = Double.POSITIVE_INFINITY
        var soundAfterOnly = Double.POSITIVE_INFINITY
        var soundBeforeOnly = Double.POSITIVE_INFINITY
        val half = NOISE_WINDOW / 2
        val steady = ratio(STEADY)
        val over = ratio(SOUND_OVER_NOISE)
        val otherOver = ratio(OTHER_SIDE_OVER_NOISE)
        for (from in first..end - NOISE_WINDOW) {
            if (from > first) {
                loudestBefore = maxOf(loudestBefore, smoothed[from - 1])
            }
            val start = sums[from + half] - sums[from]
            val rest = sums[from + NOISE_WINDOW] - sums[from + half]
            if (start > rest * steady || rest > start * steady) {
                continue
            }
            val level = (start + rest) / NOISE_WINDOW
            // None at the edge of the piece: 0.
            val after = loudestFrom[from + NOISE_WINDOW - first]
            if (maxOf(loudestBefore, after) < level * over) {
                continue
            }
            if (minOf(loudestBefore, after) >= level * otherOver) {
                between = minOf(between, level)
            } else if (after > loudestBefore) {
                soundAfterOnly = minOf(soundAfterOnly, level)
            } else {
                soundBeforeOnly = minOf(soundBeforeOnly, level)
            }
        }
        // False while one side has nothing: infinity is near nothing.
        val oneLevel = ratio(ONE_LEVEL)
        val bothSides = soundAfterOnly < Double.POSITIVE_INFINITY && soundBeforeOnly < Double.POSITIVE_INFINITY &&
            soundAfterOnly <= soundBeforeOnly * oneLevel && soundBeforeOnly <= soundAfterOnly * oneLevel
        return if (bothSides) minOf(between, soundAfterOnly, soundBeforeOnly) else between
    }

    /** How many times the energy [db] are. */
    private fun ratio(db: Double): Double = 10.0.pow(db / 10)

    /** The blocks above [threshold]: close runs are one, and then the short ones are dropped. */
    private fun runs(smoothed: DoubleArray, threshold: Double): List<IntRange> {
        val runs = mutableListOf<IntRange>()
        for (block in smoothed.indices) {
            if (smoothed[block] <= threshold) {
                continue
            }
            val last = runs.lastOrNull()
            if (last != null && block - last.last - 1 < SHORTEST_PAUSE) {
                runs[runs.lastIndex] = last.first..block
            } else {
                runs.add(block..block)
            }
        }
        return runs.filter { it.last - it.first + 1 >= SHORTEST_RUN }
    }

    /** At n, the sum of the first n [values]. */
    private fun sums(values: DoubleArray): DoubleArray {
        val sums = DoubleArray(values.size + 1)
        for (i in values.indices) {
            sums[i + 1] = sums[i] + values[i]
        }
        return sums
    }

    /** The level of a mean energy, as ITU-R BS.1770 tells it. */
    private fun db(power: Double): Double = -0.691 + 10 * log10(power)

    private fun power(db: Double): Double = 10.0.pow((db + 0.691) / 10)
}

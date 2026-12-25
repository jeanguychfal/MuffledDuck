package com.muffledduck.app.tracks

import com.muffledduck.app.edit.FrameRange
import kotlin.math.log10
import kotlin.math.pow

// Counted in blocks of 10 ms.
private const val SMOOTH_EACH_SIDE = 1
private const val LOUD_RANK = 20
private const val NOISE_WINDOW = 20
private const val SHORTEST_PAUSE = 20
private const val SHORTEST_RUN = 3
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

    /** In dB: what [range] sounds like to the ear. Null: silence, or no block. */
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
        return db(windows.filter { it >= gate }.average()).toFloat()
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
        val threshold = maxOf(noise(powers) + OVER_THE_NOISE, lowest)
        // As loud as the sounds: there is no pause but silence.
        return if (threshold > loud - NEAREST_THE_LEVEL) lowest else threshold
    }

    /**
     * The quietest 0.2 s, in dB. What has exact silence in it, or near it, says nothing about the noise: it is left
     * out. Without any other stretch there is no noise.
     */
    private fun noise(powers: FloatArray): Double {
        val silence = power(SILENCE)
        val heard = sums(DoubleArray(powers.size) { powers[it].toDouble() })
        val silent = sums(DoubleArray(powers.size) { if (powers[it] < silence) 1.0 else 0.0 })
        val length = minOf(NOISE_WINDOW, powers.size)
        var quietest = Double.POSITIVE_INFINITY
        for (first in 0..powers.size - length) {
            if (silent[first + length] == silent[first]) {
                quietest = minOf(quietest, (heard[first + length] - heard[first]) / length)
            }
        }
        return if (quietest == Double.POSITIVE_INFINITY) Double.NEGATIVE_INFINITY else db(quietest)
    }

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

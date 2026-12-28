package com.muffledduck.app.tracks

import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.Gain
import kotlin.math.pow

/** A peak of a shape is that of this many frames, but for the last one, of what is left. */
private const val GROUP = 64L

/** No peak is raised higher: volume after volume would end at infinity. */
private const val LARGEST_PEAK = 1e6f

/**
 * The shape of a sound after a change, worked out from the peaks in memory, without reading the file (ADR 0016). Pure
 * functions. A peak may be drawn a group early or late, and never disappears. The blends at the joints are not known
 * here: the next reading of the file gives the exact shape.
 */
internal object Shapes {
    /** [peaks] of a sound of [numFrames] frames, after [edit], a Repeat within it. */
    fun repeated(peaks: FloatArray, numFrames: Long, edit: Edit): FloatArray {
        val (first, end) = edit.range
        val added = edit.copies * edit.every
        val shape = FloatArray(((numFrames + added + GROUP - 1) / GROUP).toInt())
        take(peaks, 0, end, shape, at = 0)
        for (copy in 1..edit.copies) {
            take(peaks, first, end, shape, at = first + copy * edit.every)
        }
        take(peaks, end, numFrames, shape, at = end + added)
        return shape
    }

    /**
     * [peaks] of a sound after [gains], which are in order. A group that a gain covers in part shows the louder of its
     * two volumes. The ramps of 10 ms are not known here, nor is where the sound ends in its last group.
     */
    fun louder(peaks: FloatArray, gains: List<Gain>): FloatArray {
        val shape = peaks.copyOf()
        // The group that the gains are in, the frames of it that they cover, and the largest of their factors.
        var group = -1L
        var covered = 0L
        var largest = 0f

        fun apply() {
            if (group >= 0 && group < shape.size) {
                // Frames without a gain keep their height.
                val factor = if (covered < GROUP) maxOf(largest, 1f) else largest
                val at = group.toInt()
                shape[at] = minOf(shape[at] * factor, LARGEST_PEAK)
            }
        }

        for (gain in gains) {
            val (first, end) = gain.range
            val factor = 10f.pow(gain.centibels / 2000f)
            for (reached in first / GROUP..(end - 1) / GROUP) {
                if (reached != group) {
                    apply()
                    group = reached
                    covered = 0
                    largest = 0f
                }
                covered += minOf(end, (reached + 1) * GROUP) - maxOf(first, reached * GROUP)
                largest = maxOf(largest, factor)
            }
        }
        apply()
        return shape
    }

    /** What [peaks] of the sound of [track] are drawn times: its own scale, smaller if the loudest would not fit. */
    fun scale(track: Track, peaks: FloatArray): Float {
        var loudest = 0f
        for (peak in peaks) {
            loudest = maxOf(loudest, peak)
        }
        // Silence gives an infinite 1 / loudest: the scale of the track.
        return minOf(track.scale, 1 / loudest)
    }

    /**
     * The frames from [from] up to [end] of the sound of [peaks] are at [at] in the sound of [shape]: each group that
     * they reach there is at least the loudest of the peaks its frames come from.
     */
    private fun take(peaks: FloatArray, from: Long, end: Long, shape: FloatArray, at: Long) {
        if (end <= from) {
            return
        }
        val shift = at - from
        val last = end - 1 + shift
        for (group in at / GROUP..last / GROUP) {
            val start = maxOf(at, group * GROUP) - shift
            val stop = minOf(last, group * GROUP + GROUP - 1) - shift
            for (source in start / GROUP..stop / GROUP) {
                shape[group.toInt()] = maxOf(shape[group.toInt()], peaks[source.toInt()])
            }
        }
    }
}

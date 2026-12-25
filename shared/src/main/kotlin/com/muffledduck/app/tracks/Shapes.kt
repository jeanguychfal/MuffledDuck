package com.muffledduck.app.tracks

/** A peak of a shape is that of this many frames, but for the last one, of what is left. */
private const val GROUP = 64L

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

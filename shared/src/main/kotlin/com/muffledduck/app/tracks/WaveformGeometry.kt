package com.muffledduck.app.tracks

import com.muffledduck.app.model.FrameRange
import kotlin.math.roundToLong

private const val FRAMES_PER_PEAK = 64L

/** Pixels and frames of a waveform of [width] with [margin] on both sides. */
internal class WaveformGeometry(val view: FrameRange, val width: Float, val margin: Float) {
    private val length = view.end - view.first
    private val drawn = maxOf(1f, width - 2 * margin)

    /** Within the view: a point in a margin gives the view's end on that side. */
    fun frameAt(x: Float): Long =
        view.first + ((x - margin).toDouble() / drawn * length).roundToLong().coerceIn(0, length)

    /** Outside the margins for a frame outside the view. */
    fun xOf(frame: Long): Float =
        (margin + (frame - view.first).toDouble() / maxOf(1L, length) * drawn).toFloat()

    /**
     * The view cut into [count] columns, each with the largest of the [peaks] it covers. Every peak of the view is in a
     * column, so a single click shows at every zoom. [peaks] holds one value for 64 of the [numFrames] frames.
     * The view may start before the sound or end after it: a column there is 0.
     *
     * [frameOf] gives the frame at a place of the view, where the view is not one of frames: it is asked for both ends of
     * each column, and must not go back. So an evened track, whose view is of the time that it is heard, has each column
     * from its own frames (ADR 0022).
     */
    fun columns(peaks: FloatArray, numFrames: Long, count: Int, frameOf: (Long) -> Long = { it }): FloatArray {
        val columns = FloatArray(maxOf(0, count))
        for (column in columns.indices) {
            val from = frameOf(view.first + length * column / columns.size)
            if (from >= numFrames) {
                break
            }
            val end = minOf(numFrames, maxOf(from + 1, frameOf(view.first + length * (column + 1) / columns.size)))
            if (end <= 0) {
                continue
            }
            val first = maxOf(0, from)
            val last = minOf((end - 1) / FRAMES_PER_PEAK, peaks.size - 1L).toInt()
            var loudest = 0f
            for (peak in (first / FRAMES_PER_PEAK).toInt()..last) {
                loudest = maxOf(loudest, peaks[peak])
            }
            columns[column] = loudest
        }
        return columns
    }
}

package com.muffledduck.app.tracks

import com.muffledduck.app.model.FrameRange
import kotlin.math.roundToLong

/** The visible part of the waveform, never shorter than 1 s nor longer than the recording. Pure functions, in frames. */
internal object Viewport {
    /** [factor] above 1 zooms in: the view gets that many times shorter. The [anchor] stays in place. */
    fun zoom(view: FrameRange, factor: Double, anchor: Long, numFrames: Long, sampleRate: Int): FrameRange {
        val length = view.end - view.first
        val shortest = minOf(sampleRate.toLong(), numFrames)
        val newLength = (length / factor).roundToLong().coerceIn(shortest, numFrames)
        val before = if (length > 0) (anchor - view.first).toDouble() / length else 0.0
        val first = (anchor - before * newLength).roundToLong().coerceIn(0, numFrames - newLength)
        return FrameRange(first, first + newLength)
    }

    /** The same length, from [first] on, as far as the recording allows. */
    fun moveTo(view: FrameRange, first: Long, numFrames: Long): FrameRange {
        val length = minOf(view.end - view.first, numFrames)
        val start = first.coerceIn(0, numFrames - length)
        return FrameRange(start, start + length)
    }

    /** [view] if [frame] is in it, otherwise centered on [frame]. */
    fun showing(view: FrameRange, frame: Long, numFrames: Long): FrameRange =
        if (frame in view.first..view.end) view else moveTo(view, frame - (view.end - view.first) / 2, numFrames)

    /** [view] if the [cursor] is in it, otherwise one screen on; a cursor further away starts the view. */
    fun following(view: FrameRange, cursor: Long, numFrames: Long): FrameRange {
        if (cursor in view.first..view.end) {
            return view
        }
        val length = view.end - view.first
        val first = if (cursor > view.end && cursor <= view.end + length) view.end else cursor
        return moveTo(view, first, numFrames)
    }
}

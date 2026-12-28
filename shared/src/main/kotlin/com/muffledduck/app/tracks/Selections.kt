package com.muffledduck.app.tracks

import com.muffledduck.app.model.FrameRange

/**
 * The rules of a selection: within the recording and at least minFrames long. A recording shorter than that
 * gives the whole of it, which the controller refuses. Pure functions, in frames.
 */
internal object Selections {
    /** A drag shorter than the minimum is made that long, on the side it went to. */
    fun dragged(from: Long, to: Long, numFrames: Long, minFrames: Long): FrameRange {
        val start = from.coerceIn(0, numFrames)
        val stop = to.coerceIn(0, numFrames)
        val first = minOf(start, stop)
        val end = maxOf(start, stop)
        if (end - first >= minFrames) {
            return FrameRange(first, end)
        }
        val length = minOf(minFrames, numFrames)
        val wanted = if (stop >= start) start else start - length
        val moved = wanted.coerceIn(0, numFrames - length)
        return FrameRange(moved, moved + length)
    }

    /** The start grip stops at the other one. */
    fun startMoved(old: FrameRange, to: Long, minFrames: Long): FrameRange =
        FrameRange(to.coerceIn(0, maxOf(0L, old.end - minFrames)), old.end)

    /** The end grip stops at the other one. */
    fun endMoved(old: FrameRange, to: Long, numFrames: Long, minFrames: Long): FrameRange =
        FrameRange(old.first, to.coerceIn(minOf(old.first + minFrames, numFrames), numFrames))

    /** On release: an end at most [within] frames from an end of the recording goes there exactly. */
    fun snapped(range: FrameRange, within: Long, numFrames: Long, minFrames: Long): FrameRange {
        val first = if (range.first <= within) 0 else range.first
        val end = if (numFrames - range.end <= within) numFrames else range.end
        return dragged(first, end, numFrames, minFrames)
    }

    /** "Start the selection here": without a selection, up to the recording's end. */
    fun startHere(old: FrameRange?, cursor: Long, numFrames: Long, minFrames: Long): FrameRange =
        // A drag from the start on: an end too close, or before it, is moved.
        dragged(cursor, maxOf(cursor, old?.end ?: numFrames), numFrames, minFrames)

    /** "End the selection here": without a selection, from the recording's start. */
    fun endHere(old: FrameRange?, cursor: Long, numFrames: Long, minFrames: Long): FrameRange {
        val end = cursor.coerceIn(0, numFrames)
        val first = minOf(old?.first ?: 0, end)
        if (end - first >= minFrames) {
            return FrameRange(first, end)
        }
        val length = minOf(minFrames, numFrames)
        val start = (end - length).coerceIn(0, numFrames - length)
        return FrameRange(start, start + length)
    }
}

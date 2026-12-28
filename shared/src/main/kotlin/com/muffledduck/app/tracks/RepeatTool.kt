package com.muffledduck.app.tracks

import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.MAX_COPIES
import com.muffledduck.app.model.TimeLine

/**
 * The Repeat tool while it is open. [part] and [every] are frames of the sound as it was when the tool opened; [most]:
 * the copies that fit, [every] frames apart, before the end of the time line.
 */
data class RepeatState(val part: FrameRange, val copies: Int, val every: Long, val most: Int)

/**
 * Repeats the selected part of the current track, or without a selection its whole sound (ADR 0016). The sound and its
 * peaks are kept as they were when it opened, and every change starts from them: one edit, replaced, never stacked.
 * While it is open the part and its copies are the selection. One opening is one step. Main thread, no file.
 */
internal class RepeatTool(private val window: ToolWindow) {
    /** The sound when the tool opened. It is also what the step of this opening is known by. */
    private class Opening(val edits: List<Edit>, val numFrames: Long, val peaks: FloatArray, val selection: FrameRange?)

    private var opening: Opening? = null

    /** Adds one copy, or none if there is no room for it. Nothing if [TracksState.canRepeat] is false. */
    fun open() {
        val s = window.state
        if (!s.canRepeat) {
            return
        }
        val track = checkNotNull(s.current)
        window.pause()
        val new = Opening(track.edits, track.numFrames, s.shapes.getValue(track.id), s.selection)
        opening = new
        val part = s.selection ?: FrameRange(0, track.numFrames)
        val every = part.end - part.first
        put(new, track, part, minOf(1, most(new, track, every)), every)
    }

    /** 0 to 99, or what fits. */
    fun setCopies(copies: Int) {
        val (open, track, repeat) = opened() ?: return
        put(open, track, repeat.part, copies.coerceIn(0, most(open, track, repeat.every)), repeat.every)
    }

    /** From the start of one copy to that of the next: the length of the part or more, as far as the copies fit. */
    fun setEvery(frames: Long) {
        val (open, track, repeat) = opened() ?: return
        val length = repeat.part.end - repeat.part.first
        val longest = room(open, track) / maxOf(1, repeat.copies)
        put(open, track, repeat.part, repeat.copies, frames.coerceIn(length, maxOf(length, longest)))
    }

    /** Removes the selection, or with [giveBack] gives back that of the opening. The copies stay. */
    fun close(giveBack: Boolean = false) {
        val selection = opening?.selection.takeIf { giveBack }
        opening = null
        window.show(window.state.copy(tool = null, repeat = null, selection = selection))
    }

    private fun opened(): Triple<Opening, Track, RepeatState>? {
        val s = window.state
        return Triple(opening ?: return null, s.current ?: return null, s.repeat ?: return null)
    }

    private fun put(open: Opening, track: Track, part: FrameRange, copies: Int, every: Long) {
        val edit = Edit(EditKind.Repeat, part, copies, every)
        val next = track.copy(
            edits = if (copies > 0) open.edits + edit else open.edits,
            numFrames = open.numFrames + copies * every,
        )
        val repeat = RepeatState(part, copies, every, most(open, track, every))
        val selection = FrameRange(part.first, part.end + copies * every)
        val before = window.state
        val view = view(before, next, selection)
        if (next == track) {
            window.show(before.copy(tool = Tool.Repeat, repeat = repeat, selection = selection, view = view))
            return
        }
        window.pause()
        // A step keeps the selection that is shown: that of the opening.
        window.show(window.state.copy(tool = Tool.Repeat, repeat = repeat, selection = open.selection))
        val peaks = if (copies > 0) Shapes.repeated(open.peaks, open.numFrames, edit) else open.peaks
        window.change(listOf(Changed(next, peaks)), selection, view, open)
    }

    /**
     * The view in which all of the [selection] of [next] is: a whole view stays whole; another moves no further than
     * it must, and widens only if the selection does not fit in it.
     */
    private fun view(before: TracksState, next: Track, selection: FrameRange): FrameRange {
        val whole = Placing.whole(before.tracks.map { if (it.id == next.id) next else it })
        if (before.view == FrameRange(0, before.whole)) {
            return FrameRange(0, whole)
        }
        val first = next.ticksAt(selection.first)
        val end = next.ticksAt(selection.end)
        val length = before.view.end - before.view.first
        if (end - first >= length) {
            return FrameRange(first, end)
        }
        val start = before.view.first.coerceIn(end - length, first)
        return FrameRange(start, start + length)
    }

    private fun most(open: Opening, track: Track, every: Long): Int =
        (room(open, track) / every).coerceIn(0, MAX_COPIES.toLong()).toInt()

    /** The frames that can be added before the end of the time line. */
    private fun room(open: Opening, track: Track): Long {
        var longest = minOf(track.frameAt(TimeLine.LONGEST), TimeLine.frames(TimeLine.LONGEST, track.sampleRate))
        while (track.ticksAt(longest) > TimeLine.LONGEST) {
            longest--
        }
        return maxOf(0, longest - open.numFrames)
    }
}

package com.muffledduck.app.tracks

import com.muffledduck.app.model.TICKS_PER_SECOND
import kotlin.math.abs

/** A new mark nearer than this to another replaces it (ADR 0022). In hundredths of a second of the sound. */
private const val TOO_NEAR = 15L

/** The cursor is on a mark that is this near: 5 ms, well over what a frame and a tick round off. */
private const val ON_MARK = TICKS_PER_SECOND / 200L

/** A mark as it is heard: [mark] is the frame of the recording, which [ticks] of the time line has. */
data class HeardMark(val mark: Long, val ticks: Long)

private operator fun Piece.contains(recordedFrame: Long): Boolean =
    recordedFrame >= recorded && recordedFrame < recorded + length

/**
 * The marks as they are heard, in order of the time line: one in a part that is repeated, once in each copy; one whose
 * sound is cut away, not at all.
 */
internal fun Track.heardMarks(): List<HeardMark> = EditedTime.pieces(recordedFrames, edits).flatMap { piece ->
    marks.filter { it in piece }.map { HeardMark(it, ticksAt(piece.first + it - piece.recorded)) }
}

/**
 * The marks that the edits leave, in order, as seconds of the edited sound once evened, at 100%: what
 * [BeatEngine.marked] takes. Each once, where it is heard first.
 */
internal fun Track.markSeconds(): DoubleArray {
    val pieces = EditedTime.pieces(recordedFrames, edits)
    return marks.mapNotNull { mark -> pieces.firstOrNull { mark in it }?.let { it.first + mark - it.recorded } }
        .map(speedMap::evened)
        .sorted()
        .map { it.toDouble() / sampleRate }
        .toDoubleArray()
}

/**
 * How many of the marks at [seconds], in order, `beat::beatsOfMarks` keeps: one less than 0.15 s after the last one
 * kept is left out, as a cut can leave them.
 */
internal fun keptMarks(seconds: DoubleArray): Int {
    var last = Double.NEGATIVE_INFINITY
    return seconds.count { second -> (second - last >= TOO_NEAR / 100.0).also { if (it) last = second } }
}

/**
 * The mark of the current track that [cursor] is on, as [Track.marks] has it; null: none, or something plays, as
 * the button then always adds.
 */
internal fun TracksState.markAt(cursor: Long): Long? {
    val track = current?.takeIf { tool == Tool.Tempo && !playing } ?: return null
    return track.heardMarks()
        .filter { abs(it.ticks - cursor) <= ON_MARK }
        .minByOrNull { abs(it.ticks - cursor) }
        ?.mark
}

/**
 * The marks of the current track, with the Tempo tool (ADR 0022): each one added or removed is one step, and changes
 * no sample. Main thread.
 */
internal class MarkTool(private val window: ToolWindow) {
    /**
     * A mark where [ticks] of the time line is, in the current track. It takes the place of a mark less than 0.15 s
     * away. Nothing where the track has no sound, or if it has [MAX_MARKS] already.
     */
    fun add(ticks: Long) {
        val track = usable() ?: return
        val frame = track.frameAt(ticks)
        val pieces = EditedTime.pieces(track.recordedFrames, track.edits)
        val piece = pieces.firstOrNull { frame >= it.first && frame < it.first + it.length } ?: return
        val mark = piece.recorded + frame - piece.first
        fun near(distance: Long) = abs(distance) * 100 < TOO_NEAR * track.sampleRate
        fun heard(recorded: Long) = pieces.filter { recorded in it }.map { it.first + recorded - it.recorded }
        val places = heard(mark)
        // Near in the recording, or in the sound, where a cut can bring two together: every copy of one against every
        // copy of the other.
        val kept = track.marks.filterNot { other ->
            near(other - mark) || heard(other).any { theirs -> places.any { near(it - theirs) } }
        }
        if (kept.size < MAX_MARKS) {
            set(track, (kept + mark).sorted())
        }
    }

    /** Takes the mark at [frame] of the recording away, if there is one. */
    fun remove(frame: Long) {
        val track = usable() ?: return
        set(track, track.marks - frame)
    }

    private fun usable(): Track? {
        val s = window.state
        return s.current?.takeIf { s.tool == Tool.Tempo && s.ready && it.recording.file !in s.unopened }
    }

    private fun set(track: Track, marks: List<Long>) {
        if (marks != track.marks) {
            window.change(listOf(Changed(track.copy(marks = marks), null)), null, window.state.view, null)
        }
    }
}

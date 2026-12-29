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

    /** Moves the mark at [frame] of the recording towards [to], as far as [movedMark] lets it: one step. */
    fun move(frame: Long, to: Long) {
        val track = usable()?.takeIf { frame in it.marks } ?: return
        set(track, (track.marks - frame + track.movedMark(frame, to)).sorted())
    }
}

/**
 * The frame of the recording where the mark at [frame] gets to on its way to [to]. It stops 0.15 s before the next mark
 * that is heard, in the recording and in every copy where the two are heard, so it passes none. It stays on the sound
 * of [stay].
 */
internal fun Track.movedMark(
    frame: Long,
    to: Long,
    stay: List<Piece> = EditedTime.pieces(recordedFrames, edits),
): Long {
    val pieces = EditedTime.pieces(recordedFrames, edits)
    val gap = (TOO_NEAR * sampleRate + 99) / 100
    val on = to >= frame
    var end = to.coerceIn(0, recordedFrames - 1)
    // The frames of the recording nearer than the gap to [center], but only those of [first] until [last].
    fun block(center: Long, first: Long, last: Long) {
        val low = maxOf(first, center - gap + 1)
        val high = minOf(last - 1, center + gap - 1)
        // Nothing of it is ahead of the mark; or the mark is in it already and goes away from its middle. One whose
        // middle is behind can still be wholly ahead, where the piece starts after it.
        val behind = if (on) high <= frame || (center <= frame && low <= frame) else {
            low >= frame || (center >= frame && high >= frame)
        }
        if (low > high || behind) {
            return
        }
        end = if (on) minOf(end, maxOf(frame, low - 1)) else maxOf(end, minOf(frame, high + 1))
    }
    for (other in marks - frame) {
        val heard = pieces.filter { other in it }.map { it.first + other - it.recorded }
        if (heard.isEmpty()) {
            continue
        }
        block(other, 0, recordedFrames)
        for (piece in pieces) {
            for (at in heard) {
                block(piece.recorded + at - piece.first, piece.recorded, piece.recorded + piece.length)
            }
        }
    }
    val sound = if (on) {
        stay.filter { it.recorded <= end }.maxOfOrNull { minOf(end, it.recorded + it.length - 1) }
    } else {
        stay.filter { it.recorded + it.length > end }.minOfOrNull { maxOf(end, it.recorded) }
    }
    return sound?.takeIf { if (on) it >= frame else it <= frame } ?: frame
}

/**
 * Where a drag, or a spoken step, takes the mark at [frame] of the recording: the copy of it that is heard nearest to
 * [from] is held, and goes towards [to], both in ticks. It stays in the run of pieces of that copy, where the recording
 * goes on forwards: across a cut, not into another copy of a repeated part. In it, [movedMark] stops it. The result is
 * where it lands, in that run.
 */
internal fun Track.draggedMark(frame: Long, from: Long, to: Long): HeardMark {
    val pieces = EditedTime.pieces(recordedFrames, edits)
    fun ticksIn(piece: Piece, mark: Long) = ticksAt(piece.first + mark - piece.recorded)
    fun runsOn(at: Int) = pieces[at].recorded >= pieces[at - 1].recorded + pieces[at - 1].length
    val held = pieces.indices.filter { frame in pieces[it] }.minByOrNull { abs(ticksIn(pieces[it], frame) - from) }
    if (held == null || to == from) {
        return HeardMark(frame, from)
    }
    var first: Int = held
    while (first > 0 && runsOn(first)) {
        first--
    }
    var last: Int = held
    while (last < pieces.lastIndex && runsOn(last + 1)) {
        last++
    }
    val run = pieces.subList(first, last + 1)
    val sound = frameAt(to)
    // Where the run has no sound at [to], the nearest that it has.
    val (piece, at) = run.map { it to sound.coerceIn(it.first, it.first + it.length - 1) }
        .minBy { (_, at) -> abs(at - sound) }
    val mark = movedMark(frame, piece.recorded + at - piece.first, run)
    return HeardMark(mark, ticksIn(run.first { mark in it }, mark))
}

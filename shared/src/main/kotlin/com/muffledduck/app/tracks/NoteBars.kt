package com.muffledduck.app.tracks

import com.muffledduck.app.model.Autotune
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.NoteFix
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** A note moved by hand stays this many semitones from what was played. */
private const val FARTHEST_BY_HAND = 5
private const val FEWEST_ROWS = 8

/** Of rows without a bar: every note was cut away. Around C4. */
private val NO_BAR_ROWS = 57..64

/** In semitones. A move is a Float: a note in tune may be that far off its row. */
private const val ROUNDING = 1e-4

internal enum class BarKind { Automatic, ByHand, Original }

/**
 * A note, or what is left of it: [range] is in frames of the edited sound. [played] and [heard] are MIDI numbers in the
 * tuning of the track. [note] is its index in the map.
 */
internal data class NoteBar(
    val note: Int,
    val range: FrameRange,
    val played: Double,
    val heard: Double,
    val kind: BarKind,
)

/**
 * What a move by hand can do. [from]: note to the MIDI number it is moved from. [by]: the semitones they can all go,
 * always with 0; 0..0 without a note or an autotune.
 */
internal data class Reach(val from: Map<Int, Int>, val by: IntRange)

/** The notes drawn as bars, and what the corrections by hand do to the autotune (ADR 0014). Pure functions. */
internal object NoteBars {
    /** In order of time. With the switch off, what is heard is what was played. */
    fun of(track: Track, map: PitchMap): List<NoteBar> {
        val autotune = track.autotune ?: Autotune(on = false)
        // In frames of the recording.
        val notes = map.notes.mapIndexed { index, note ->
            val fix = NoteRules.fixOf(note, map, autotune.fixes)
            val played = NoteRules.played(note, autotune.a4Hz)
            NoteBar(
                index,
                // The frames that a fix of the note can have.
                FrameRange(map.marks[note.firstMark].roundToLong(), map.marks[note.endMark - 1].roundToLong() + 1),
                played,
                if (autotune.on) played + NoteRules.move(note, map, autotune).semitones else played,
                when {
                    fix == null -> BarKind.Automatic
                    fix.midi == null -> BarKind.Original
                    else -> BarKind.ByHand
                },
            )
        }
        return EditedTime.pieces(track.recordedFrames, track.edits).flatMap { barsIn(it, notes) }
    }

    /**
     * What [piece] has of [notes], at its place in the edited sound. With copies there are thousands of pieces: the
     * first note of each is found by bisection. Notes are in order, and so are their ends.
     */
    private fun barsIn(piece: Piece, notes: List<NoteBar>): List<NoteBar> {
        // Never found: what comes back is where the first note that ends after the start of the piece is.
        var index = -(notes.binarySearch { if (it.range.end <= piece.recorded) -1 else 1 } + 1)
        val shift = piece.first - piece.recorded
        val bars = mutableListOf<NoteBar>()
        while (index < notes.size && notes[index].range.first < piece.recorded + piece.length) {
            val note = notes[index++]
            val first = maxOf(note.range.first, piece.recorded)
            val end = minOf(note.range.end, piece.recorded + piece.length)
            if (end > first) {
                bars.add(note.copy(range = FrameRange(first + shift, end + shift)))
            }
        }
        return bars
    }

    /** The notes with a bar whose middle is in [selection]. */
    fun chosen(bars: List<NoteBar>, selection: FrameRange?): Set<Int> {
        if (selection == null) {
            return emptySet()
        }
        return bars.filter { (it.range.first + it.range.end) / 2 in selection.first until selection.end }
            .mapTo(mutableSetOf()) { it.note }
    }

    /** The MIDI numbers of the rows that show the [bars] in [view], in frames of the edited sound. */
    fun rows(bars: List<NoteBar>, view: FrameRange): IntRange {
        val shown = bars.filter { it.range.first < view.end && it.range.end > view.first }.ifEmpty { bars }
        if (shown.isEmpty()) {
            return NO_BAR_ROWS
        }
        var lowest = floor(shown.minOf { minOf(it.heard, it.played) } + ROUNDING).toInt() - 2
        var highest = ceil(shown.maxOf { maxOf(it.heard, it.played) } - ROUNDING).toInt() + 2
        var above = true
        while (highest - lowest + 1 < FEWEST_ROWS) {
            if (above) {
                highest++
            } else {
                lowest--
            }
            above = !above
        }
        return lowest..highest
    }

    /** In one pass over [notes]: the drag asks once, when it is recognized. */
    fun reach(notes: Set<Int>, track: Track, map: PitchMap): Reach {
        val autotune = track.autotune
        if (autotune == null || notes.isEmpty()) {
            return Reach(emptyMap(), 0..0)
        }
        var down = Int.MIN_VALUE
        var up = Int.MAX_VALUE
        val from = notes.sorted().associateWith { index ->
            val note = map.notes[index]
            val played = NoteRules.played(note, autotune.a4Hz)
            val fix = NoteRules.fixOf(note, map, autotune.fixes)
            val midi = if (fix == null) NoteRules.target(played, autotune.key) else fix.midi ?: played.roundToInt()
            val nearest = played.roundToInt()
            // A note already past its limit, since another A4, goes no further.
            down = maxOf(down, minOf(0, nearest - FARTHEST_BY_HAND - midi))
            up = minOf(up, maxOf(0, nearest + FARTHEST_BY_HAND - midi))
            midi
        }
        return Reach(from, down..up)
    }

    /**
     * The autotune of [track] with [notes] placed by hand [by] semitones from where each is, or less: the first one to
     * reach its limit stops them all. Null: nothing changes.
     */
    fun moved(notes: Set<Int>, by: Int, track: Track, map: PitchMap): Autotune? {
        val autotune = track.autotune ?: return null
        val reach = reach(notes, track, map)
        val semitones = by.coerceIn(reach.by)
        if (semitones == 0) {
            return null
        }
        val others = without(reach.from.keys, autotune.fixes, map)
        val placed = reach.from.map { (index, midi) -> NoteFix(frameOf(map.notes[index], map), midi + semitones) }
        return autotune.copy(fixes = others + placed)
    }

    /** The autotune of [track] with [notes] left as they were played. Null: they all are already. */
    fun original(notes: Set<Int>, track: Track, map: PitchMap): Autotune? {
        val autotune = track.autotune ?: return null
        val already = notes.all {
            val fix = NoteRules.fixOf(map.notes[it], map, autotune.fixes)
            fix != null && fix.midi == null
        }
        if (already) {
            return null
        }
        val placed = notes.sorted().map { NoteFix(frameOf(map.notes[it], map), null) }
        return autotune.copy(fixes = without(notes, autotune.fixes, map) + placed)
    }

    /** The autotune of [track] with [notes] given back to the key and the strength. Null: none has a fix. */
    fun automatic(notes: Set<Int>, track: Track, map: PitchMap): Autotune? {
        val autotune = track.autotune ?: return null
        val others = without(notes, autotune.fixes, map)
        return if (others.size == autotune.fixes.size) null else autotune.copy(fixes = others)
    }

    /** The frame of the fix of a note: its middle, also if a part of it was cut. */
    private fun frameOf(note: FoundNote, map: PitchMap): Long =
        ((map.marks[note.firstMark] + map.marks[note.endMark - 1]) / 2).roundToLong()

    /** [fixes] without those of [notes]; those of other notes, and in no note, stay. */
    private fun without(notes: Set<Int>, fixes: List<NoteFix>, map: PitchMap): List<NoteFix> =
        fixes.filterNot { fix -> notes.any { NoteRules.fixOf(map.notes[it], map, listOf(fix)) != null } }
}

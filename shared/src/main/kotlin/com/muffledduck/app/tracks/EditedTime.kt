package com.muffledduck.app.tracks

import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind

/** A part of the recording that is left: [length] frames from [recorded] on, at [first] in the edited sound. */
data class Piece(val recorded: Long, val first: Long, val length: Long)

/** Where the recording goes in the edited sound (ADR 0014). Pure functions. */
internal object EditedTime {
    /** The parts of a recording of [recordedFrames] that [edits] leave, in order of the edited sound. */
    fun pieces(recordedFrames: Long, edits: List<Edit>): List<Piece> =
        edits.fold(listOf(Piece(0, 0, recordedFrames))) { pieces, edit ->
            val (first, end) = edit.range
            when (edit.kind) {
                EditKind.Trim -> kept(pieces, first, end, at = 0)
                EditKind.Cut -> kept(pieces, 0, first, at = 0) + kept(pieces, end, Long.MAX_VALUE, at = first)
                EditKind.FadeIn, EditKind.FadeOut, EditKind.Volume -> pieces
                EditKind.Repeat -> repeated(pieces, edit)
            }
        }

    /**
     * [pieces] up to the end of the part that [edit] repeats, those of the part once for each copy, then the rest. The
     * silence between copies is no piece. The blends at the joints are not told apart.
     */
    private fun repeated(pieces: List<Piece>, edit: Edit): List<Piece> {
        val (first, end) = edit.range
        val part = kept(pieces, first, end, at = first)
        return buildList {
            addAll(kept(pieces, 0, end, at = 0))
            for (copy in 1..edit.copies) {
                part.mapTo(this) { it.copy(first = it.first + copy * edit.every) }
            }
            addAll(kept(pieces, end, Long.MAX_VALUE, at = end + edit.copies * edit.every))
        }
    }

    /** What [pieces] have from [from] up to [end] of the sound, moved so that [from] comes at [at]. */
    private fun kept(pieces: List<Piece>, from: Long, end: Long, at: Long): List<Piece> = pieces.mapNotNull {
        val first = maxOf(it.first, from)
        val length = minOf(it.first + it.length, end) - first
        if (length > 0) Piece(it.recorded + first - it.first, first - from + at, length) else null
    }
}

package com.muffledduck.app.tracks

import com.muffledduck.app.edit.EditKind

/** A part of the recording that is left: [length] frames from [recorded] on, at [first] in the edited sound. */
internal data class Piece(val recorded: Long, val first: Long, val length: Long)

/** Where the recording goes in the edited sound (ADR 0014). Pure functions. */
internal object EditedTime {
    /** The parts of a recording of [recordedFrames] that [edits] leave, in order. */
    fun pieces(recordedFrames: Long, edits: List<Edit>): List<Piece> =
        edits.fold(listOf(Piece(0, 0, recordedFrames))) { pieces, edit ->
            val (first, end) = edit.range
            when (edit.kind) {
                EditKind.Trim -> kept(pieces, first, end, at = 0)
                EditKind.Cut -> kept(pieces, 0, first, at = 0) + kept(pieces, end, Long.MAX_VALUE, at = first)
                EditKind.FadeIn, EditKind.FadeOut -> pieces
            }
        }

    /** What [pieces] have from [from] up to [end] of the sound, moved so that [from] comes at [at]. */
    private fun kept(pieces: List<Piece>, from: Long, end: Long, at: Long): List<Piece> = pieces.mapNotNull {
        val first = maxOf(it.first, from)
        val length = minOf(it.first + it.length, end) - first
        if (length > 0) Piece(it.recorded + first - it.first, first - from + at, length) else null
    }
}

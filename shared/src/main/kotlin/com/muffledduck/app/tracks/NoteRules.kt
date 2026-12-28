package com.muffledduck.app.tracks

import com.muffledduck.app.model.Autotune
import com.muffledduck.app.model.MusicalKey
import com.muffledduck.app.model.NoteFix
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/** Semitones above the tonic. */
private val MAJOR = setOf(0, 2, 4, 5, 7, 9, 11)
private val NATURAL_MINOR = setOf(0, 2, 3, 5, 7, 8, 10)

/** Where each note goes: the rules of key, strength, A4 and corrections by hand (ADR 0014). Pure functions. */
internal object NoteRules {
    fun allowed(midi: Int, key: MusicalKey?): Boolean =
        key == null || (midi - key.tonic).mod(12) in if (key.minor) NATURAL_MINOR else MAJOR

    /** The allowed note nearest to [played]; the lower one if two are as near. */
    fun target(played: Double, key: MusicalKey?): Int {
        // No two notes of a scale are more than a tone apart. minBy keeps the first of two as near: the lower one.
        val below = floor(played).toInt()
        return (below - 2..below + 3).filter { allowed(it, key) }.minBy { abs(it - played) }
    }

    /** What was played, as a MIDI number in the tuning of [a4Hz]. */
    fun played(note: FoundNote, a4Hz: Float): Double = note.midi - 12 * log2(a4Hz / 440.0)

    /** The last of [fixes] whose frame is in [note]. */
    fun fixOf(note: FoundNote, map: PitchMap, fixes: List<NoteFix>): NoteFix? {
        // Rounded as the frame of a fix is: the middle of a note stays in it.
        val frames = map.marks[note.firstMark].roundToLong()..map.marks[note.endMark - 1].roundToLong()
        return fixes.lastOrNull { it.frame in frames }
    }

    fun move(note: FoundNote, map: PitchMap, autotune: Autotune): NoteMove {
        val fix = fixOf(note, map, autotune.fixes)
        if (fix != null && fix.midi == null) {
            return NoteMove(0f, 0f)
        }
        val played = played(note, autotune.a4Hz)
        val semitones = if (fix?.midi != null) {
            fix.midi - played
        } else {
            min(1.0, autotune.strength / 50.0) * (target(played, autotune.key) - played)
        }
        val flatten = max(0.0, (autotune.strength - 50) / 50.0)
        // Adding 0 turns -0 into 0, which the equality of data classes tells apart.
        return NoteMove(semitones.toFloat() + 0f, flatten.toFloat())
    }

    /**
     * What a track keeps of its autotune once its sound is written (*Save this sound*, 006): null where the
     * correction is in that sound. One that is not, switched off or without effect, stays switched off, without the
     * notes corrected by hand, as the edits move their frames; null if only the defaults are left.
     */
    fun kept(autotune: Autotune?, map: PitchMap?): Autotune? =
        autotune?.takeIf { tuning(it, map) == null }
            ?.copy(on = false, fixes = emptyList())
            ?.takeIf { it != Autotune(on = false) }

    /** Null: the sound is the recorded one. */
    fun tuning(autotune: Autotune?, map: PitchMap?): Tuning? {
        if (autotune == null || !autotune.on || map == null) {
            return null
        }
        val moves = map.notes.map { move(it, map, autotune) }
        if (moves.all { it.semitones == 0f && it.flatten == 0f }) {
            return null
        }
        return Tuning(map, moves)
    }
}

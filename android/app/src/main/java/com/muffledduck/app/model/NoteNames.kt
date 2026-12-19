package com.muffledduck.app.model

/** Display names for MIDI note numbers (A4 = 69, middle C = C4 = 60). Formatting only: no DSP. */
object NoteNames {
    private val SHARPS = listOf("C", "C\u266F", "D", "D\u266F", "E", "F", "F\u266F", "G", "G\u266F", "A", "A\u266F", "B")

    fun pitchClass(midi: Int): String = SHARPS[Math.floorMod(midi, 12)]

    fun octave(midi: Int): Int = Math.floorDiv(midi, 12) - 1

    /** "A4", "C♯3". */
    fun name(midi: Int): String = pitchClass(midi) + octave(midi)

    /** Guitar strings, numbered as guitarists do (6 = low E). */
    private val GUITAR_STRINGS = mapOf(6 to 40, 5 to 45, 4 to 50, 3 to 55, 2 to 59, 1 to 64)

    fun guitarStringName(stringNumber: Int): String = GUITAR_STRINGS[stringNumber]?.let { name(it) } ?: ""
}

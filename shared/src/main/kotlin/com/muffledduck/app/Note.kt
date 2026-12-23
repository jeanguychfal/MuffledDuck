package com.muffledduck.app

import kotlin.math.pow

/**
 * The twelve notes of octave 4, tuned in equal temperament with A4 = 440 Hz.
 * [midiNumber] follows the MIDI convention (A4 = 69, middle C = C4 = 60).
 * Black keys have both names: the sharp ([sharpName], dièse) and the flat ([flatName], bémol).
 */
enum class Note(val midiNumber: Int, val sharpName: String, val flatName: String? = null) {
    C(60, "C"),
    C_SHARP(61, "C\u266F", "D\u266D"),
    D(62, "D"),
    D_SHARP(63, "D\u266F", "E\u266D"),
    E(64, "E"),
    F(65, "F"),
    F_SHARP(66, "F\u266F", "G\u266D"),
    G(67, "G"),
    G_SHARP(68, "G\u266F", "A\u266D"),
    A(69, "A"),
    A_SHARP(70, "A\u266F", "B\u266D"),
    B(71, "B");

    val isBlack: Boolean
        get() = flatName != null

    val frequencyHz: Float
        get() = (CONCERT_A_HZ * 2.0.pow((midiNumber - CONCERT_A_MIDI) / 12.0)).toFloat()

    /** "C4", or "C♯4 / D♭4" for a black key. */
    val label: String
        get() = if (flatName == null) "${sharpName}$OCTAVE" else "${sharpName}$OCTAVE / ${flatName}$OCTAVE"

    companion object {
        const val CONCERT_A_HZ = 440.0
        const val CONCERT_A_MIDI = 69
        const val OCTAVE = 4

        val whiteKeys: List<Note> = entries.filter { !it.isBlack }
        val blackKeys: List<Note> = entries.filter { it.isBlack }
    }
}

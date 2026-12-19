package com.muffledduck.app

import kotlin.math.pow

/**
 * The seven natural notes of octave 4, tuned in equal temperament with A4 = 440 Hz.
 * [midiNumber] follows the MIDI convention (A4 = 69, middle C = C4 = 60).
 */
enum class Note(val midiNumber: Int) {
    C(60), D(62), E(64), F(65), G(67), A(69), B(71);

    val frequencyHz: Float
        get() = (CONCERT_A_HZ * 2.0.pow((midiNumber - CONCERT_A_MIDI) / 12.0)).toFloat()

    val label: String
        get() = "${name}4"

    companion object {
        const val CONCERT_A_HZ = 440.0
        const val CONCERT_A_MIDI = 69
    }
}

package com.muffledduck.app.model

/**
 * The instruments the tuner knows. [nativeId] must match profiles::InstrumentId in C++
 * (profiles/include/muffledduck/profiles/InstrumentProfile.hpp); [key] matches its settings key.
 */
enum class Instrument(
    val nativeId: Int,
    val key: String,
    val displayName: String,
    /** Written pitch = concert pitch + this many semitones (tenor sax in B♭: a major ninth). */
    val transpositionSemitones: Int,
) {
    Guitar(0, "guitar", "Guitar", 0),
    TenorSax(1, "tenor-sax", "Tenor sax (B\u266D)", 14),
    Piano(2, "piano", "Piano", 0);

    val transposes: Boolean
        get() = transpositionSemitones != 0

    companion object {
        fun fromKey(key: String?): Instrument = entries.firstOrNull { it.key == key } ?: Guitar
        fun fromNativeId(id: Int): Instrument = entries.firstOrNull { it.nativeId == id } ?: Guitar
    }
}

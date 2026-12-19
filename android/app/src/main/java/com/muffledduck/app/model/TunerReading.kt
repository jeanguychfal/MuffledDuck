package com.muffledduck.app.model

/** One tuner reading from the engine (concert pitch unless stated). */
data class TunerReading(
    val hasPitch: Boolean = false,
    val frequencyHz: Float = 0f,
    val midi: Int = 0,
    val writtenMidi: Int = 0,
    val cents: Float = 0f,
    val confidence: Float = 0f,
    val levelDb: Float = -120f,
    /** Nearest open guitar string (6 = low E .. 1 = high E), 0 = none. */
    val guitarString: Int = 0,
    val guitarStringCents: Float = 0f,
    /** False for piano: show the note, not "in tune / out of tune" (pianos are stretch-tuned). */
    val tuningAdvice: Boolean = true,
    val instrument: Instrument = Instrument.Guitar,
    val sequence: Long = 0,
) {
    /** The note to show: written pitch for a transposing instrument when [preferWritten]. */
    fun displayMidi(preferWritten: Boolean): Int =
        if (preferWritten && instrument.transposes) writtenMidi else midi

    companion object {
        /** Size of the float array the native engine fills (TunerHost::kTunerFields in C++). */
        const val FIELD_COUNT = 12

        fun fromFields(f: FloatArray): TunerReading = TunerReading(
            hasPitch = f[0] != 0f,
            frequencyHz = f[1],
            midi = f[2].toInt(),
            writtenMidi = f[3].toInt(),
            cents = f[4],
            confidence = f[5],
            levelDb = f[6],
            guitarString = f[7].toInt(),
            guitarStringCents = f[8],
            tuningAdvice = f[9] != 0f,
            instrument = Instrument.fromNativeId(f[10].toInt()),
            sequence = f[11].toLong(),
        )
    }
}

package com.muffledduck.app.model

/**
 * The live spectrum, already reduced by the C++ engine to [bandsDb]: levels in dBFS of bands
 * spaced evenly on a log-frequency axis from [bandMinHz] to [bandMaxHz].
 */
class SpectrumFrame(
    val bandsDb: FloatArray,
    val bandMinHz: Float,
    val bandMaxHz: Float,
    /** 0 = no pitch. */
    val fundamentalHz: Float,
    /** Level at k × fundamental, k = 1..8. */
    val harmonicLevelsDb: FloatArray,
    val sequence: Long,
) {
    companion object {
        const val BAND_MIN_HZ = 20f
        const val HEADER = 4
        const val HARMONICS = 8

        /** Decodes the native array: [bandMaxHz, fundamentalHz, sequence, bandCount, bands..., harmonics...]. */
        fun fromFields(f: FloatArray): SpectrumFrame {
            val bands = f[3].toInt()
            return SpectrumFrame(
                bandsDb = f.copyOfRange(HEADER, HEADER + bands),
                bandMinHz = BAND_MIN_HZ,
                bandMaxHz = f[0],
                fundamentalHz = f[1],
                harmonicLevelsDb = f.copyOfRange(HEADER + bands, HEADER + bands + HARMONICS),
                sequence = f[2].toLong(),
            )
        }
    }
}

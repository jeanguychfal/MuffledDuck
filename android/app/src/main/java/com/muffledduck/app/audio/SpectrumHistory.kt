package com.muffledduck.app.audio

/**
 * The last [capacity] spectra (band levels), for the spectrogram. [total] counts every spectrum ever
 * added, so a view can tell how many are new since it last drew. UI-side storage only.
 */
class SpectrumHistory(val capacity: Int) {
    private val frames = arrayOfNulls<FloatArray>(capacity)
    @Volatile
    var total: Long = 0
        private set

    @Synchronized
    fun add(bandsDb: FloatArray) {
        frames[(total % capacity).toInt()] = bandsDb
        total++
    }

    @Synchronized
    fun clear() {
        frames.fill(null)
        total = 0
    }

    /** The spectrum number [index] (0 = first ever added), or null if it is no longer kept. */
    @Synchronized
    fun get(index: Long): FloatArray? =
        if (index < 0 || index >= total || index < total - capacity) null else frames[(index % capacity).toInt()]
}

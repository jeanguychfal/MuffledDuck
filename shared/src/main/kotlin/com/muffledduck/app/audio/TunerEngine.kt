package com.muffledduck.app.audio

import com.muffledduck.app.model.Instrument
import com.muffledduck.app.model.SpectrumFrame
import com.muffledduck.app.model.TunerReading

/**
 * What the app needs from the analysis engine. The app depends on this interface, not on the
 * JNI class, so the controller and the UI are tested with a fake on the JVM.
 */
interface TunerEngine : AutoCloseable {
    /** Opens the microphone (needs RECORD_AUDIO). Returns false if it could not be opened. */
    fun startMicrophone(): Boolean

    /** Feeds the engine a built-in test tone instead of the microphone (demos, tests, emulator). */
    fun startTestTone(frequencyHz: Float): Boolean
    fun setTestTone(frequencyHz: Float)
    fun stop()
    val isRunning: Boolean

    fun setInstrument(instrument: Instrument)
    fun setA4(hz: Float)

    /** Readings combined by the median smoothing (see [com.muffledduck.app.settings.Settings.smoothingFrames]). */
    fun setSmoothing(frames: Int)

    /** How often the engine analyzes (see [com.muffledduck.app.settings.Settings.readingsPerSecond]). */
    fun setReadingsPerSecond(rate: Int)
    fun setSpectrumEnabled(enabled: Boolean)

    /** The newest reading, or null if nothing new since the last call. */
    fun readTuner(): TunerReading?
    fun readSpectrum(): SpectrumFrame?

    val sampleRate: Double
    val receivedSamples: Long
    val droppedSamples: Long

    /** How many times an input was started (tests use it to check rotation does not restart it). */
    val startCount: Int
    val lastError: String
}

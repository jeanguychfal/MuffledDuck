package com.muffledduck.app.audio

import com.muffledduck.app.model.Instrument
import com.muffledduck.app.model.SpectrumFrame
import com.muffledduck.app.model.TunerReading

/** TunerEngine backed by the C++ engine (Oboe input + YIN + FFT), through JNI. */
class NativeTunerEngine : TunerEngine {
    private var handle: Long = nativeCreate()
    private val tunerFields = FloatArray(nativeTunerSize())
    private val spectrumFields = FloatArray(nativeSpectrumSize())

    init {
        check(tunerFields.size == TunerReading.FIELD_COUNT) { "native tuner layout changed" }
    }

    override fun startMicrophone(): Boolean = handle != 0L && nativeStartMicrophone(handle)

    override fun startTestTone(frequencyHz: Float): Boolean = handle != 0L && nativeStartTestTone(handle, frequencyHz)

    override fun setTestTone(frequencyHz: Float) {
        if (handle != 0L) nativeSetTestTone(handle, frequencyHz)
    }

    override fun stop() {
        if (handle != 0L) nativeStop(handle)
    }

    override val isRunning: Boolean
        get() = handle != 0L && nativeIsRunning(handle)

    override fun setInstrument(instrument: Instrument) {
        if (handle != 0L) nativeSetInstrument(handle, instrument.nativeId)
    }

    override fun setA4(hz: Float) {
        if (handle != 0L) nativeSetA4(handle, hz)
    }

    override fun setSmoothing(frames: Int) {
        if (handle != 0L) nativeSetSmoothing(handle, frames)
    }

    override fun setReadingsPerSecond(rate: Int) {
        if (handle != 0L) nativeSetReadingsPerSecond(handle, rate)
    }

    override fun setSpectrumEnabled(enabled: Boolean) {
        if (handle != 0L) nativeSetSpectrumEnabled(handle, enabled)
    }

    override fun readTuner(): TunerReading? =
        if (handle != 0L && nativeReadTuner(handle, tunerFields)) TunerReading.fromFields(tunerFields) else null

    override fun readSpectrum(): SpectrumFrame? =
        if (handle != 0L && nativeReadSpectrum(handle, spectrumFields)) SpectrumFrame.fromFields(spectrumFields) else null

    override val sampleRate: Double
        get() = if (handle != 0L) nativeSampleRate(handle) else 0.0
    override val receivedSamples: Long
        get() = if (handle != 0L) nativeReceivedSamples(handle) else 0
    override val droppedSamples: Long
        get() = if (handle != 0L) nativeDroppedSamples(handle) else 0
    override val startCount: Int
        get() = if (handle != 0L) nativeStartCount(handle) else 0
    override val lastError: String
        get() = if (handle != 0L) nativeLastError(handle) else ""

    override fun close() {
        if (handle != 0L) {
            nativeDestroy(handle)
            handle = 0L
        }
    }

    private companion object {
        init {
            System.loadLibrary("muffledduck_jni")
        }

        @JvmStatic external fun nativeCreate(): Long
        @JvmStatic external fun nativeDestroy(handle: Long)
        @JvmStatic external fun nativeStartMicrophone(handle: Long): Boolean
        @JvmStatic external fun nativeStartTestTone(handle: Long, hz: Float): Boolean
        @JvmStatic external fun nativeSetTestTone(handle: Long, hz: Float)
        @JvmStatic external fun nativeStop(handle: Long)
        @JvmStatic external fun nativeIsRunning(handle: Long): Boolean
        @JvmStatic external fun nativeSetInstrument(handle: Long, id: Int)
        @JvmStatic external fun nativeSetA4(handle: Long, hz: Float)
        @JvmStatic external fun nativeSetSmoothing(handle: Long, frames: Int)
        @JvmStatic external fun nativeSetReadingsPerSecond(handle: Long, rate: Int)
        @JvmStatic external fun nativeSetSpectrumEnabled(handle: Long, enabled: Boolean)
        @JvmStatic external fun nativeReadTuner(handle: Long, out: FloatArray): Boolean
        @JvmStatic external fun nativeReadSpectrum(handle: Long, out: FloatArray): Boolean
        @JvmStatic external fun nativeTunerSize(): Int
        @JvmStatic external fun nativeSpectrumSize(): Int
        @JvmStatic external fun nativeSampleRate(handle: Long): Double
        @JvmStatic external fun nativeReceivedSamples(handle: Long): Long
        @JvmStatic external fun nativeDroppedSamples(handle: Long): Long
        @JvmStatic external fun nativeStartCount(handle: Long): Int
        @JvmStatic external fun nativeLastError(handle: Long): String
    }
}

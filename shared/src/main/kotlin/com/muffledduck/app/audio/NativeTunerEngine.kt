package com.muffledduck.app.audio

import com.muffledduck.app.loadNativeLibrary
import com.muffledduck.app.model.Instrument
import com.muffledduck.app.model.SpectrumFrame
import com.muffledduck.app.model.TunerReading
import com.muffledduck.app.record.RecorderEngine
import com.muffledduck.app.record.TakeResult
import java.io.File

/**
 * TunerEngine backed by the C++ engine (Oboe input + YIN + FFT), through JNI. It is also the
 * [RecorderEngine]: the same native object writes takes from the same stream.
 */
class NativeTunerEngine : TunerEngine, RecorderEngine {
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

    override fun startTake(file: File, maxSeconds: Double): Boolean =
        handle != 0L && nativeStartTake(handle, file.utf8Path(), maxSeconds)

    override fun finishTake(): TakeResult =
        if (handle != 0L) TakeResult.entries[nativeFinishTake(handle)] else TakeResult.NoSound

    override fun takeElapsedMs(): Long? =
        if (handle != 0L) nativeTakeElapsedMs(handle).takeIf { it >= 0 } else null

    override fun takePeak(): Float = if (handle != 0L) nativeTakePeak(handle) else 0f

    override fun wavDurationMs(file: File): Long? = nativeWavDurationMs(file.utf8Path()).takeIf { it >= 0 }

    /** The native side takes paths as UTF-8 bytes (JNI strings would break names with an emoji). */
    private fun File.utf8Path(): ByteArray = absolutePath.toByteArray(Charsets.UTF_8)

    override fun close() {
        if (handle != 0L) {
            nativeDestroy(handle)
            handle = 0L
        }
    }

    private companion object {
        init {
            loadNativeLibrary()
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
        @JvmStatic external fun nativeStartTake(handle: Long, path: ByteArray, maxSeconds: Double): Boolean
        @JvmStatic external fun nativeFinishTake(handle: Long): Int
        @JvmStatic external fun nativeTakeElapsedMs(handle: Long): Long
        @JvmStatic external fun nativeTakePeak(handle: Long): Float
        @JvmStatic external fun nativeWavDurationMs(path: ByteArray): Long
    }
}

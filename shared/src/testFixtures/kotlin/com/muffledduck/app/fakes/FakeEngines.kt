package com.muffledduck.app.fakes

import com.muffledduck.app.AudioEngine
import com.muffledduck.app.audio.TunerEngine
import com.muffledduck.app.model.Instrument
import com.muffledduck.app.model.SpectrumFrame
import com.muffledduck.app.model.TunerReading
import kotlin.math.abs
import kotlin.math.ln

/** A TunerEngine without native code: records commands, returns readings the test sets. */
class FakeTunerEngine(var micAvailable: Boolean = true) : TunerEngine {
    var running = false
    var usingTestTone: Float? = null
    var currentInstrument = Instrument.Guitar
    var currentA4 = 440f
    var currentSmoothing = 20
    var currentReadingsPerSecond = 50
    var spectrumOn = false
    var nextReading: TunerReading? = null
    var nextSpectrum: SpectrumFrame? = null
    var stops = 0
    private var starts = 0

    /** The stream dies, as when Android disconnects it and it cannot be reopened. */
    fun die() {
        running = false
    }

    override fun startMicrophone(): Boolean {
        if (!micAvailable) return false
        running = true
        usingTestTone = null
        starts++
        return true
    }

    override fun startTestTone(frequencyHz: Float): Boolean {
        running = true
        usingTestTone = frequencyHz
        starts++
        return true
    }

    override fun setTestTone(frequencyHz: Float) {
        usingTestTone = frequencyHz
    }

    override fun stop() {
        if (running) stops++
        running = false
    }

    override val isRunning: Boolean get() = running

    override fun setInstrument(instrument: Instrument) {
        currentInstrument = instrument
    }

    override fun setA4(hz: Float) {
        currentA4 = hz
    }

    override fun setSmoothing(frames: Int) {
        currentSmoothing = frames
    }

    override fun setReadingsPerSecond(rate: Int) {
        currentReadingsPerSecond = rate
    }

    override fun setSpectrumEnabled(enabled: Boolean) {
        spectrumOn = enabled
    }

    override fun readTuner(): TunerReading? = nextReading.also { nextReading = null }
    override fun readSpectrum(): SpectrumFrame? = if (spectrumOn) nextSpectrum.also { nextSpectrum = null } else null

    override val sampleRate: Double get() = if (running) 48000.0 else 0.0
    override val receivedSamples: Long get() = 0
    override val droppedSamples: Long get() = 0
    override val startCount: Int get() = starts
    override val lastError: String get() = if (micAvailable) "" else "could not open the microphone"
    override fun close() = Unit

    companion object {
        /** A plausible spectrum of a harmonic tone, for screenshots. */
        fun harmonicSpectrum(fundamentalHz: Float, bands: Int = 256, minHz: Float = 20f, maxHz: Float = 16000f): SpectrumFrame {
            val levels = FloatArray(bands) { band ->
                val hz = minHz * Math.pow((maxHz / minHz).toDouble(), band / (bands - 1.0)).toFloat()
                var level = -92f + 4f * kotlin.math.sin(band * 0.7f)
                for (k in 1..8) {
                    val distance = abs(ln(hz / (fundamentalHz * k)))
                    level = maxOf(level, -12f - 5f * k - distance * 900f)
                }
                level
            }
            val harmonics = FloatArray(8) { k -> -12f - 5f * (k + 1) }
            return SpectrumFrame(levels, minHz, maxHz, fundamentalHz, harmonics, 1)
        }
    }
}

class FakeToneEngine : AudioEngine {
    var started = false
    var sounding: Float? = null
    override fun start(): Boolean {
        started = true
        return true
    }
    override fun stop() {
        started = false
    }
    override fun noteOn() {
        sounding = sounding ?: 0f
    }
    override fun noteOff() {
        sounding = null
    }
    override fun setGainDb(db: Float) = Unit
    override fun setToneHz(hz: Float) {
        sounding = hz
    }
    override fun close() = Unit
}

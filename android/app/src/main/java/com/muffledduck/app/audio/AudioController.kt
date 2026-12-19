package com.muffledduck.app.audio

import com.muffledduck.app.AudioEngine
import com.muffledduck.app.Note
import com.muffledduck.app.model.SpectrumFrame
import com.muffledduck.app.model.TunerReading
import com.muffledduck.app.settings.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** What a tool needs from the audio side while it is on screen. */
enum class AudioNeed { TunerReadings, Spectrum, ToneOutput }

/** Where the analysis gets its audio. */
sealed interface InputSource {
    data object Microphone : InputSource
    data class TestTone(val frequencyHz: Float) : InputSource
}

data class AudioStatus(
    val inputRunning: Boolean = false,
    val needsPermission: Boolean = false,
    val error: String = "",
    val sampleRate: Double = 0.0,
    val droppedSamples: Long = 0,
    val startCount: Int = 0,
)

/**
 * Owns the audio for the whole app (created once, in the Application). Screens never own
 * resources: they only say what they need ([setNeeds]), read results and send commands.
 *
 * The microphone runs while: the app is in the foreground, and at least one visible tool needs
 * readings, and (for the microphone) the permission is granted. Because none of this depends on
 * Activities, rotating the phone or switching between Tuner and Spectrum does not touch the stream.
 * The FFT spectrum is only computed while a tool that shows it is visible.
 */
class AudioController(
    private val tuner: TunerEngine,
    private val tone: AudioEngine,
    private val scope: CoroutineScope,
    /** Tests turn this off and call [pollOnce] themselves. */
    private val autoPoll: Boolean = true,
    private val pollIntervalMs: Long = 33,
) {
    private var foreground = false
    private var micPermission = false
    private var needs: Set<AudioNeed> = emptySet()
    private var input: InputSource = InputSource.Microphone
    private var toneRunning = false
    private var pollJob: Job? = null
    private val history = PitchHistory()

    private val _reading = MutableStateFlow(TunerReading())
    val reading: StateFlow<TunerReading> = _reading.asStateFlow()

    private val _spectrum = MutableStateFlow<SpectrumFrame?>(null)
    val spectrum: StateFlow<SpectrumFrame?> = _spectrum.asStateFlow()

    private val _history = MutableStateFlow(history.snapshot())
    /** Cents of the last few seconds of readings, oldest first, NaN = no pitch. */
    val pitchHistory: StateFlow<FloatArray> = _history.asStateFlow()

    private val _status = MutableStateFlow(AudioStatus())
    val status: StateFlow<AudioStatus> = _status.asStateFlow()

    private val _input = MutableStateFlow<InputSource>(InputSource.Microphone)
    val inputSource: StateFlow<InputSource> = _input.asStateFlow()

    fun setForeground(value: Boolean) {
        foreground = value
        reconcile()
    }

    fun setMicPermission(granted: Boolean) {
        micPermission = granted
        reconcile()
    }

    /** The needs of the tool(s) currently on screen. */
    fun setNeeds(value: Set<AudioNeed>) {
        needs = value
        reconcile()
    }

    fun setInput(source: InputSource) {
        val previous = input
        input = source
        _input.value = source
        if (previous is InputSource.TestTone && source is InputSource.TestTone && tuner.isRunning) {
            tuner.setTestTone(source.frequencyHz)  // just retune: no restart
            return
        }
        if (previous != source && tuner.isRunning) {
            stopAnalysis()
        }
        reconcile()
    }

    fun applySettings(settings: Settings) {
        tuner.setInstrument(settings.instrument)
        tuner.setA4(settings.a4Hz)
    }

    /** Piano tool: the note to sound, or null for silence. */
    fun playNote(note: Note?) {
        if (note == null) {
            tone.noteOff()
        } else {
            tone.setToneHz(note.frequencyHz)
            tone.noteOn()
        }
    }

    /** Reads whatever is new from the engine into the state flows. */
    fun pollOnce() {
        tuner.readTuner()?.let { reading ->
            _reading.value = reading
            history.add(if (reading.hasPitch) reading.cents else null)
            _history.value = history.snapshot()
        }
        if (AudioNeed.Spectrum in needs) {
            tuner.readSpectrum()?.let { _spectrum.value = it }
        }
        updateStatus()
    }

    private fun wantsAnalysis(): Boolean =
        foreground && (AudioNeed.TunerReadings in needs || AudioNeed.Spectrum in needs) &&
            (input is InputSource.TestTone || micPermission)

    private fun reconcile() {
        tuner.setSpectrumEnabled(AudioNeed.Spectrum in needs)
        val analysis = wantsAnalysis()
        if (analysis && !tuner.isRunning) {
            startAnalysis()
        } else if (!analysis && tuner.isRunning) {
            stopAnalysis()
        }

        val wantsTone = foreground && AudioNeed.ToneOutput in needs
        if (wantsTone && !toneRunning) {
            toneRunning = tone.start()
        } else if (!wantsTone && toneRunning) {
            tone.noteOff()
            tone.stop()
            toneRunning = false
        }
        updateStatus()
    }

    private fun startAnalysis() {
        val started = when (val source = input) {
            InputSource.Microphone -> tuner.startMicrophone()
            is InputSource.TestTone -> tuner.startTestTone(source.frequencyHz)
        }
        if (started) {
            history.clear()
            _history.value = history.snapshot()
            if (autoPoll) {
                pollJob = scope.launch {
                    while (isActive) {
                        pollOnce()
                        delay(pollIntervalMs)
                    }
                }
            }
        }
    }

    private fun stopAnalysis() {
        pollJob?.cancel()
        pollJob = null
        tuner.stop()
        _reading.value = TunerReading()
        _spectrum.value = null
    }

    private fun updateStatus() {
        val needsMic = (AudioNeed.TunerReadings in needs || AudioNeed.Spectrum in needs) && input == InputSource.Microphone
        _status.value = AudioStatus(
            inputRunning = tuner.isRunning,
            needsPermission = needsMic && !micPermission,
            error = if (wantsAnalysis() && !tuner.isRunning) tuner.lastError else "",
            sampleRate = tuner.sampleRate,
            droppedSamples = tuner.droppedSamples,
            startCount = tuner.startCount,
        )
    }
}

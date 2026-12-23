package com.muffledduck.app.audio

import com.muffledduck.app.AudioEngine
import com.muffledduck.app.Note
import com.muffledduck.app.model.SpectrumFrame
import com.muffledduck.app.model.TunerReading
import com.muffledduck.app.settings.Settings
import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** What a tool needs from the audio side while it is on screen. */
enum class AudioNeed {
    TunerReadings,
    Spectrum,
    ToneOutput,

    /** The level meter: the microphone stays open, and the tuner analysis runs too. */
    InputLevel,
}

/** What recording and playback ask of the microphone, whatever the tool on screen needs. */
enum class InputHold {
    /** The tools on screen decide. */
    None,

    /** A take: the microphone stays open on every tab, and the input cannot be changed. */
    KeepOpen,

    /** Playing: the microphone is closed. */
    Closed,
}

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
 * readings or the input level, and (for the microphone) the permission is granted. A take keeps it
 * open on every tab, and playback keeps it closed ([setInputHold]). Because none of this depends on
 * Activities, rotating the phone or switching between Tuner and Spectrum does not touch the stream.
 * The FFT spectrum is only computed while a tool that shows it is visible.
 *
 * Decisions are made on the main thread; opening and closing audio streams (which can take a while)
 * runs on [engineDispatcher], one request after the other, and the outcome is posted back with
 * [postToMain]. Tests pass immediate versions of both, which makes everything synchronous.
 */
class AudioController(
    private val tuner: TunerEngine,
    private val tone: AudioEngine,
    private val scope: CoroutineScope,
    /** Tests turn this off and call [pollOnce] themselves. */
    private val autoPoll: Boolean = true,
    /**
     * Paces the poll loop: one poll per tick. The app passes a [VsyncFrameClock] so each new
     * reading is taken at the next display frame; tests use an [IntervalFrameClock].
     */
    private val pollClock: MonotonicFrameClock = IntervalFrameClock(16),
    /** Lifecycle decisions are logged here (the app sends them to logcat, tag MuffledDuck). */
    private val log: (String) -> Unit = {},
    private val engineDispatcher: CoroutineDispatcher = Dispatchers.Unconfined,
    private val postToMain: (() -> Unit) -> Unit = { it() },
    /** Where the poll loop runs: off the UI thread, so a busy screen never slows the readings. */
    private val pollDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    /** What the analysis input should be doing, as last requested (main thread). */
    private sealed interface Target {
        data object Stopped : Target
        data class Running(val source: InputSource) : Target
    }

    private var foreground = false
    private var hold = InputHold.None
    @Volatile private var micPermission = false
    @Volatile private var needs: Set<AudioNeed> = emptySet()
    @Volatile private var input: InputSource = InputSource.Microphone
    @Volatile private var target: Target = Target.Stopped
    private var toneWanted = false
    private var pollJob: Job? = null
    private val history = PitchHistory(capacity = HISTORY_SECONDS * Settings.MAX_READINGS_PER_SECOND)
    /** Readings in [HISTORY_SECONDS] at the current rate: the strip always spans the same time. */
    @Volatile private var historyLength = HISTORY_SECONDS * Settings.DEFAULT_READINGS_PER_SECOND

    // Written by the engine thread, read anywhere.
    @Volatile private var engineRunning = false
    @Volatile private var engineError = ""

    /** The last spectra, oldest first, for the spectrogram: kept here so no frame is lost when the UI is slow. */
    val spectrumHistory = SpectrumHistory(capacity = 240)

    private val _reading = MutableStateFlow(TunerReading())
    val reading: StateFlow<TunerReading> = _reading.asStateFlow()

    private val _spectrum = MutableStateFlow<SpectrumFrame?>(null)
    val spectrum: StateFlow<SpectrumFrame?> = _spectrum.asStateFlow()

    private val _history = MutableStateFlow(history.snapshot(historyLength))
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

    /** Ignored during a take ([InputHold.KeepOpen]). */
    fun setInput(source: InputSource) {
        if (hold == InputHold.KeepOpen) {
            return
        }
        input = source
        _input.value = source
        reconcile()
    }

    /**
     * [InputHold.KeepOpen] also reopens a stream that has died or could not be opened, so that a take can be tried
     * again. The app in the background closes the microphone whatever the hold.
     */
    fun setInputHold(value: InputHold) {
        hold = value
        val before = target
        reconcile()
        // A target that just changed is being opened anyway.
        if (value == InputHold.KeepOpen && before is Target.Running && target == before) {
            onEngineThread { reopenIfDead(before) }
        }
    }

    /**
     * Once a second: compares the engine with the status, so that a lost or returned microphone shows. The phone never
     * calls it.
     */
    fun checkInput() {
        if (target is Target.Running) {
            onEngineThread { noticeInputChange() }
        }
    }

    /** "Try again": reopens an input that is not running. The phone never calls it. */
    fun retryInput() {
        val wanted = target as? Target.Running ?: return
        onEngineThread { reopenIfDead(wanted) }
    }

    fun applySettings(settings: Settings) {
        tuner.setInstrument(settings.instrument)
        tuner.setA4(settings.a4Hz)
        tuner.setSmoothing(settings.smoothingFrames)
        tuner.setReadingsPerSecond(settings.readingsPerSecond)
        historyLength = HISTORY_SECONDS * settings.readingsPerSecond
        _history.value = history.snapshot(historyLength)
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

    /** Reads whatever is new from the engine into the state flows (one caller at a time). */
    fun pollOnce() {
        tuner.readTuner()?.let { reading ->
            _reading.value = reading
            history.add(if (reading.hasPitch) reading.cents else null)
            _history.value = history.snapshot(historyLength)
        }
        if (AudioNeed.Spectrum in needs) {
            tuner.readSpectrum()?.let {
                spectrumHistory.add(it.bandsDb)
                _spectrum.value = it
            }
        }
        updateStatus()
    }

    private fun toolNeedsInput(): Boolean =
        AudioNeed.TunerReadings in needs || AudioNeed.Spectrum in needs || AudioNeed.InputLevel in needs

    private fun wantsAnalysis(): Boolean {
        val wanted = when (hold) {
            InputHold.None -> toolNeedsInput()
            InputHold.KeepOpen -> true
            InputHold.Closed -> false
        }
        return foreground && wanted && (input is InputSource.TestTone || micPermission)
    }

    private fun reconcile() {
        tuner.setSpectrumEnabled(AudioNeed.Spectrum in needs)  // an atomic flag: cheap, any thread
        val desired = if (wantsAnalysis()) Target.Running(input) else Target.Stopped
        if (desired != target) {
            val previous = target
            target = desired
            log("foreground=$foreground permission=$micPermission needs=$needs hold=$hold input=$input: $previous -> $desired")
            onEngineThread { applyTarget(previous, desired) }
        }

        val wantsTone = foreground && AudioNeed.ToneOutput in needs
        if (wantsTone != toneWanted) {
            toneWanted = wantsTone
            onEngineThread {
                if (wantsTone) {
                    tone.start()
                } else {
                    tone.noteOff()
                    tone.stop()
                }
            }
        }
        updateStatus()
    }

    private fun onEngineThread(work: () -> Unit) {
        scope.launch(engineDispatcher) { work() }
    }

    /** Engine thread. */
    private fun reopenIfDead(wanted: Target.Running) {
        if (tuner.isRunning) {
            return
        }
        engineRunning = false // nothing left to retune or to stop: starting replaces the dead stream
        applyTarget(wanted, wanted)
    }

    /** Engine thread. An input that died, or came back by itself, since it was opened. */
    private fun noticeInputChange() {
        // It may have been closed meanwhile: then it is meant not to run.
        if (target !is Target.Running) {
            return
        }
        val running = tuner.isRunning
        if (running == engineRunning) {
            return
        }
        engineRunning = running
        engineError = if (running) "" else tuner.lastError.ifEmpty { INPUT_LOST }
        log(if (running) "input is back" else "input lost ($engineError)")
        postToMain { afterEngineChange(restarted = running) }
    }

    /** Engine thread: opens, retunes or closes the input. */
    private fun applyTarget(previous: Target, desired: Target) {
        val begin = System.nanoTime()
        val retune = previous is Target.Running && desired is Target.Running &&
            previous.source is InputSource.TestTone && desired.source is InputSource.TestTone && engineRunning
        when {
            retune -> tuner.setTestTone((desired as Target.Running).source.let { (it as InputSource.TestTone).frequencyHz })
            desired is Target.Running -> {
                if (engineRunning) tuner.stop()
                val started = when (val source = desired.source) {
                    InputSource.Microphone -> tuner.startMicrophone()
                    is InputSource.TestTone -> tuner.startTestTone(source.frequencyHz)
                }
                engineRunning = started
                engineError = if (started) "" else tuner.lastError
            }
            else -> {
                tuner.stop()
                engineRunning = false
                engineError = ""
            }
        }
        val running = engineRunning
        log("$desired: ${if (desired is Target.Running && !running) "failed ($engineError)" else "done"} in ${(System.nanoTime() - begin) / 1_000_000} ms")
        postToMain { afterEngineChange(restarted = !retune) }
    }

    /** Main thread, after the engine thread changed the input. */
    private fun afterEngineChange(restarted: Boolean) {
        if (engineRunning) {
            if (restarted) {
                history.clear()
                _history.value = history.snapshot(historyLength)
                spectrumHistory.clear()
            }
            if (autoPoll && pollJob == null) {
                pollJob = scope.launch(pollDispatcher) {
                    while (isActive) {
                        pollClock.withFrameNanos { pollOnce() }
                    }
                }
            }
        } else {
            pollJob?.cancel()
            pollJob = null
            _reading.value = TunerReading()
            _spectrum.value = null
        }
        updateStatus()
    }

    private companion object {
        /** Time span of the pitch-over-time strip. */
        const val HISTORY_SECONDS = 6

        /** The error of an input that stopped without giving one. */
        const val INPUT_LOST = "the input stopped"
    }

    private fun updateStatus() {
        val needsMic = toolNeedsInput() && input == InputSource.Microphone
        _status.value = AudioStatus(
            inputRunning = engineRunning,
            needsPermission = needsMic && !micPermission,
            error = if (target is Target.Running) engineError else "",
            sampleRate = tuner.sampleRate,
            droppedSamples = tuner.droppedSamples,
            startCount = tuner.startCount,
        )
    }
}

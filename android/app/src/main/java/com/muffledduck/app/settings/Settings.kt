package com.muffledduck.app.settings

import com.muffledduck.app.model.Instrument
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class ThemeMode { System, Light, Dark }

/** Settings shared by every tool. Changing the instrument in Settings updates the Tuner too. */
data class Settings(
    val instrument: Instrument = Instrument.Guitar,
    val a4Hz: Float = DEFAULT_A4_HZ,
    /** Tenor sax: show the written note (as on the sheet music) rather than concert pitch. */
    val showWritten: Boolean = true,
    val theme: ThemeMode = ThemeMode.System,
    /**
     * Readings combined by the tuner's median smoothing, 50 per second (5 = 100 ms). Larger: a
     * steadier needle and pitch line that follow slow changes later. A new note shows at once.
     */
    val smoothingFrames: Int = DEFAULT_SMOOTHING_FRAMES,
) {
    /** The same settings with every value in its allowed range. */
    fun clamped(): Settings = copy(a4Hz = clampA4(a4Hz), smoothingFrames = clampSmoothing(smoothingFrames))

    companion object {
        const val DEFAULT_SMOOTHING_FRAMES = 5
        const val MIN_SMOOTHING_FRAMES = 1
        /** dsp::MedianFilter::kMaxLength in C++. */
        const val MAX_SMOOTHING_FRAMES = 31
        /** Analysis readings per second (AnalysisEngine::kFramesPerSecond in C++). */
        const val READINGS_PER_SECOND = 50

        fun clampSmoothing(frames: Int): Int = frames.coerceIn(MIN_SMOOTHING_FRAMES, MAX_SMOOTHING_FRAMES)

        const val DEFAULT_A4_HZ = 440f
        const val MIN_A4_HZ = 430f
        const val MAX_A4_HZ = 450f

        fun clampA4(hz: Float): Float = if (hz.isNaN()) DEFAULT_A4_HZ else hz.coerceIn(MIN_A4_HZ, MAX_A4_HZ)
    }
}

/** Where settings live. The app uses DataStore; tests use [InMemorySettingsStore]. */
interface SettingsStore {
    val settings: StateFlow<Settings>
    fun update(transform: (Settings) -> Settings)
}

class InMemorySettingsStore(initial: Settings = Settings()) : SettingsStore {
    private val state = MutableStateFlow(initial)
    override val settings: StateFlow<Settings> = state.asStateFlow()
    override fun update(transform: (Settings) -> Settings) {
        state.update { current -> transform(current).clamped() }
    }
}

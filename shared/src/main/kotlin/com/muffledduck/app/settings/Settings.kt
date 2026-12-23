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
     * Readings combined by the tuner's median smoothing (20 = 400 ms at 50 per second). Larger: a
     * steadier needle and pitch line that follow slow changes later. A new note shows at once.
     */
    val smoothingFrames: Int = DEFAULT_SMOOTHING_FRAMES,
    /**
     * How often the engine analyzes. More: a reading sooner after the sound and a smoother line,
     * for more CPU. Can't usefully exceed the audio callbacks per second (often 100 to 250).
     */
    val readingsPerSecond: Int = DEFAULT_READINGS_PER_SECOND,
) {
    /** Milliseconds covered by the smoothing at the current reading rate. */
    val smoothingMs: Int
        get() = smoothingFrames * 1000 / readingsPerSecond

    /** The same settings with every value in its allowed range. */
    fun clamped(): Settings = copy(
        a4Hz = clampA4(a4Hz),
        smoothingFrames = clampSmoothing(smoothingFrames),
        readingsPerSecond = clampReadingsPerSecond(readingsPerSecond),
    )

    companion object {
        /** AnalysisEngine::kDefault/kMin/kMaxSmoothingFrames in C++. */
        const val DEFAULT_SMOOTHING_FRAMES = 20
        const val MIN_SMOOTHING_FRAMES = 5
        const val MAX_SMOOTHING_FRAMES = 50
        /** AnalysisEngine::kDefault/kMin/kMaxReadingsPerSecond in C++. */
        const val DEFAULT_READINGS_PER_SECOND = 50
        const val MIN_READINGS_PER_SECOND = 10
        const val MAX_READINGS_PER_SECOND = 200

        fun clampSmoothing(frames: Int): Int = frames.coerceIn(MIN_SMOOTHING_FRAMES, MAX_SMOOTHING_FRAMES)
        fun clampReadingsPerSecond(rate: Int): Int = rate.coerceIn(MIN_READINGS_PER_SECOND, MAX_READINGS_PER_SECOND)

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

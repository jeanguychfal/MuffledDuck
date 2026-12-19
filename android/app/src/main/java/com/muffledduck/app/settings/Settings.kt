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
) {
    companion object {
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
        state.update { current -> transform(current).let { it.copy(a4Hz = Settings.clampA4(it.a4Hz)) } }
    }
}

package com.muffledduck.app.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.muffledduck.app.model.Instrument
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/**
 * Settings persisted with Jetpack DataStore. Reads are served from memory ([settings] updates at
 * once); writes go to disk in the background.
 */
class DataStoreSettingsStore(context: Context, private val scope: CoroutineScope) : SettingsStore {
    private val store = context.applicationContext.dataStore
    private val state = MutableStateFlow(Settings())
    override val settings: StateFlow<Settings> = state.asStateFlow()

    init {
        scope.launch {
            store.data.collect { preferences -> state.value = preferences.toSettings() }
        }
    }

    override fun update(transform: (Settings) -> Settings) {
        state.update { current -> transform(current).clamped() }
        val snapshot = state.value
        scope.launch {
            store.edit { preferences ->
                preferences[INSTRUMENT] = snapshot.instrument.key
                preferences[A4_HZ] = snapshot.a4Hz
                preferences[SHOW_WRITTEN] = snapshot.showWritten
                preferences[THEME] = snapshot.theme.name
                preferences[SMOOTHING_FRAMES] = snapshot.smoothingFrames
                preferences[READINGS_PER_SECOND] = snapshot.readingsPerSecond
            }
        }
    }

    private fun Preferences.toSettings() = Settings(
        instrument = Instrument.fromKey(this[INSTRUMENT]),
        a4Hz = Settings.clampA4(this[A4_HZ] ?: Settings.DEFAULT_A4_HZ),
        showWritten = this[SHOW_WRITTEN] ?: true,
        theme = ThemeMode.entries.firstOrNull { it.name == this[THEME] } ?: ThemeMode.System,
        smoothingFrames = Settings.clampSmoothing(this[SMOOTHING_FRAMES] ?: Settings.DEFAULT_SMOOTHING_FRAMES),
        readingsPerSecond = Settings.clampReadingsPerSecond(this[READINGS_PER_SECOND] ?: Settings.DEFAULT_READINGS_PER_SECOND),
    )

    private companion object {
        val INSTRUMENT = stringPreferencesKey("instrument")
        val A4_HZ = floatPreferencesKey("a4_hz")
        val SHOW_WRITTEN = booleanPreferencesKey("show_written")
        val THEME = stringPreferencesKey("theme")
        val SMOOTHING_FRAMES = intPreferencesKey("smoothing_frames")
        val READINGS_PER_SECOND = intPreferencesKey("readings_per_second")
    }
}

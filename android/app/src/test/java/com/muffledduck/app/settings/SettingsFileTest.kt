package com.muffledduck.app.settings

import android.app.Application
import com.muffledduck.app.model.Instrument
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The settings on the phone must survive updates: resources/v1/settings.preferences_pb was written by the app
 * before its code was shared with the PC (ADR 0006). Do not write that file again.
 *
 * One test only: the DataStore behind DataStoreSettingsStore is created once per process.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class SettingsFileTest {
    @Test
    fun theSettingsOfAnEarlierVersionAreRead() {
        val context = RuntimeEnvironment.getApplication()
        // Where the app of that version left it.
        val file = File(context.filesDir, "datastore/settings.preferences_pb")
        file.parentFile!!.mkdirs()
        file.writeBytes(checkNotNull(javaClass.getResource("/v1/settings.preferences_pb")).readBytes())
        // None of these is a default, so each one must come from the file.
        val expected = Settings(
            instrument = Instrument.TenorSax,
            a4Hz = 442.5f,
            showWritten = false,
            theme = ThemeMode.Light,
            smoothingFrames = 35,
            readingsPerSecond = 120,
        )

        val scope = CoroutineScope(Dispatchers.Unconfined)
        val store = DataStoreSettingsStore(context, scope)
        runBlocking { withTimeoutOrNull(10_000) { store.settings.first { it == expected } } }
        assertEquals(expected, store.settings.value)
        scope.cancel()
    }
}

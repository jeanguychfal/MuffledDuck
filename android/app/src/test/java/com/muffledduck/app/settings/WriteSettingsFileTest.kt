package com.muffledduck.app.settings

import android.app.Application
import com.muffledduck.app.model.Instrument
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** TEMPORARY (task 002-02): writes the old settings file with the current code, for CI to print. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class WriteSettingsFileTest {
    @Test
    fun write() {
        val context = RuntimeEnvironment.getApplication()
        DataStoreSettingsStore(context, CoroutineScope(Dispatchers.Unconfined)).update {
            Settings(
                instrument = Instrument.TenorSax,
                a4Hz = 442.5f,
                showWritten = false,
                theme = ThemeMode.Light,
                smoothingFrames = 35,
                readingsPerSecond = 120,
            )
        }
        val written = File(context.filesDir, "datastore/settings.preferences_pb")
        val deadline = System.currentTimeMillis() + 10_000
        while (!written.exists() && System.currentTimeMillis() < deadline) {
            Thread.sleep(20)
        }
        written.copyTo(File("build/outputs/v1/settings.preferences_pb"), overwrite = true)
    }
}

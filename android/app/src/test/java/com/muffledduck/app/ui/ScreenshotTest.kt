package com.muffledduck.app.ui

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.muffledduck.app.model.Instrument
import com.muffledduck.app.settings.Settings
import com.muffledduck.app.settings.ThemeMode
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Every tool in portrait and landscape, rendered on the JVM. Images go to
 * app/build/outputs/roborazzi (CI uploads them as the "android-screenshots" artifact).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class ScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun capture(tool: String, landscape: Boolean, settings: Settings, reading: com.muffledduck.app.model.TunerReading) {
        val app = TestApp(settings.copy(theme = ThemeMode.Dark))
        compose.setContent { MuffledDuckApp(app.context, onRequestMicPermission = {}, initialToolId = tool) }
        compose.waitForIdle()
        app.feed(reading)
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/${tool}_${if (landscape) "landscape" else "portrait"}.png")
    }

    private val sax = Settings(instrument = Instrument.TenorSax)
    private val guitar = Settings(instrument = Instrument.Guitar)

    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun tunerPortrait() = capture("tuner", false, sax, TestApp.SaxReading)
    @Test @Config(qualifiers = AppShellTest.LANDSCAPE)
    fun tunerLandscape() = capture("tuner", true, guitar, TestApp.GuitarReading)
    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun spectrumPortrait() = capture("spectrum", false, guitar, TestApp.GuitarReading)
    @Test @Config(qualifiers = AppShellTest.LANDSCAPE)
    fun spectrumLandscape() = capture("spectrum", true, sax, TestApp.SaxReading)
    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun pianoPortrait() = capture("piano", false, guitar, TestApp.GuitarReading)
    @Test @Config(qualifiers = AppShellTest.LANDSCAPE)
    fun pianoLandscape() = capture("piano", true, guitar, TestApp.GuitarReading)
    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun settingsPortrait() = capture("settings", false, sax, TestApp.SaxReading)
    @Test @Config(qualifiers = AppShellTest.LANDSCAPE)
    fun settingsLandscape() = capture("settings", true, guitar, TestApp.GuitarReading)

    // The Record tab in its states.

    private enum class Record { Empty, Ready, Playing, Starting, Recording, Failed, NoPermission }

    private fun captureRecord(
        state: Record,
        size: String,
        theme: ThemeMode = ThemeMode.Dark,
        newest: String = "2026-12-22 14.30.05",
        largeText: Boolean = false,
    ) {
        val app = TestApp(Settings(theme = theme))
        if (state != Record.Empty) {
            val takes = listOf("sax solo" to 31_000L, "guitar_E2" to 3000L, newest to 42_000L)
            takes.forEachIndexed { age, (name, durationMs) ->
                val file = File(app.folder, "$name.wav")
                // Padded to the size of a real take of this length: 24-bit, 48 kHz, mono.
                file.writeText(durationMs.toString().padStart((durationMs * 144).toInt(), '0'))
                file.setLastModified(1_700_000_000_000 + age * 1000L)
            }
        }
        app.record.start()
        if (state == Record.NoPermission) {
            app.audio.setMicPermission(false)
        }
        compose.setContent {
            val screen = @Composable { MuffledDuckApp(app.context, onRequestMicPermission = {}, initialToolId = "record") }
            if (largeText) {
                LargeText(screen)
            } else {
                screen()
            }
        }
        compose.waitForIdle()
        app.recorder.peak = if (state == Record.Recording) 1f else 0.126f
        app.record.pollOnce(0)
        when (state) {
            Record.Playing, Record.Failed -> {
                app.player.canOpen = state != Record.Failed
                app.record.playback.play(app.record.recordings.value!![1])
                app.record.playback.seekTo(1000)
                app.record.pollOnce(1)
            }
            Record.Starting -> app.record.record()
            Record.Recording -> {
                app.record.record()
                app.recorder.hear(42_000)
                app.recorder.peak = 1f
                app.record.pollOnce(2)
            }
            else -> Unit
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/record_${state.name.lowercase()}_$size.png")
        app.record.playback.pause()
    }

    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun recordReadyPortrait() = captureRecord(Record.Ready, "portrait")
    @Test @Config(qualifiers = AppShellTest.LANDSCAPE)
    fun recordReadyLandscape() = captureRecord(Record.Ready, "landscape")
    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun recordRecordingPortrait() = captureRecord(Record.Recording, "portrait")
    @Test @Config(qualifiers = AppShellTest.LANDSCAPE)
    fun recordRecordingLandscape() = captureRecord(Record.Recording, "landscape")
    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun recordPlayingLightPortrait() = captureRecord(Record.Playing, "light_portrait", ThemeMode.Light)
    @Test @Config(qualifiers = AppShellTest.LANDSCAPE)
    fun recordRecordingLightLandscape() = captureRecord(Record.Recording, "light_landscape", ThemeMode.Light)

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun recordEmptySmallPortrait() = captureRecord(Record.Empty, "small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun recordPlayingSmallPortrait() = captureRecord(Record.Playing, "small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun recordStartingSmallPortrait() = captureRecord(Record.Starting, "small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun recordRecordingSmallPortrait() = captureRecord(Record.Recording, "small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun recordNoPermissionSmallPortrait() = captureRecord(Record.NoPermission, "small_portrait", ThemeMode.Light)
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun recordPlayingSmallLandscape() = captureRecord(Record.Playing, "small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun recordRecordingSmallLandscape() = captureRecord(Record.Recording, "small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun recordFailedSmallLandscape() = captureRecord(Record.Failed, "small_landscape", ThemeMode.Light)
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun recordNoPermissionSmallLandscape() = captureRecord(Record.NoPermission, "small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun recordLongNameSmallPortrait() =
        captureRecord(Record.Ready, "long_name_portrait", newest = RecordToolTest.LONG_NAME)
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun recordLongNameSmallLandscape() =
        captureRecord(Record.Ready, "long_name_landscape", newest = RecordToolTest.LONG_NAME)
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun recordLargeTextSmallPortrait() = captureRecord(Record.Recording, "large_text_portrait", largeText = true)
}

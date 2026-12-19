package com.muffledduck.app.ui

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.muffledduck.app.model.Instrument
import com.muffledduck.app.settings.Settings
import com.muffledduck.app.settings.ThemeMode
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
}

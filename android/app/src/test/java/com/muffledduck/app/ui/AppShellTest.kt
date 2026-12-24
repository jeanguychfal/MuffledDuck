package com.muffledduck.app.ui

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.muffledduck.app.audio.AudioNeed
import com.muffledduck.app.model.Instrument
import com.muffledduck.app.settings.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Navigation and the portrait/landscape layout rules, on the JVM (Robolectric). */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class AppShellTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(app: TestApp) {
        compose.setContent { MuffledDuckApp(app.context, onRequestMicPermission = {}) }
    }

    @Test
    @Config(qualifiers = PORTRAIT)
    fun eachTabOpensItsTool() {
        val app = TestApp()
        show(app)
        compose.onNodeWithTag("tool_tuner").assertIsDisplayed()
        for (id in listOf("spectrum", "record", "piano", "settings", "tuner")) {
            compose.onNodeWithTag("nav_$id").performClick()
            compose.onNodeWithTag("tool_$id").assertIsDisplayed()
        }
    }

    @Test
    @Config(qualifiers = PORTRAIT)
    fun theVisibleToolDecidesWhatTheEngineComputes() {
        val app = TestApp()
        show(app)
        compose.waitForIdle()
        assertTrue(app.tuner.running)
        assertFalse(app.tuner.spectrumOn)
        compose.onNodeWithTag("nav_spectrum").performClick()
        compose.waitForIdle()
        assertTrue(app.tuner.spectrumOn)
        compose.onNodeWithTag("nav_record").performClick()
        compose.waitForIdle()
        assertTrue("the level meter needs the microphone", app.tuner.running)
        assertFalse(app.tuner.spectrumOn)
        compose.onNodeWithTag("nav_settings").performClick()
        compose.waitForIdle()
        assertFalse("settings needs no audio", app.tuner.running)
        compose.onNodeWithTag("nav_piano").performClick()
        compose.waitForIdle()
        assertTrue(app.tone.started)
    }

    @Test
    @Config(qualifiers = PORTRAIT)
    fun portraitShowsSettingsInline() {
        val app = TestApp()
        show(app)
        compose.onNodeWithTag("layout_portrait").assertExists()
        compose.onNodeWithTag("instrument_controls").assertIsDisplayed()
        compose.onNodeWithTag("open_settings_sheet").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun landscapeHidesSettingsBehindTheGearSheet() {
        val app = TestApp()
        show(app)
        compose.onNodeWithTag("layout_landscape").assertExists()
        compose.onNodeWithTag("instrument_controls").assertDoesNotExist()
        compose.onNodeWithTag("open_settings_sheet").performClick()
        compose.onNodeWithTag("settings_sheet").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = PORTRAIT)
    fun changingTheInstrumentUpdatesTheTuner() {
        val app = TestApp()
        app.store.settings.value.let { assertEquals(Instrument.Guitar, it.instrument) }
        show(app)
        compose.onNodeWithTag("instrument_tenor-sax").performClick()
        assertEquals(Instrument.TenorSax, app.store.settings.value.instrument)
        compose.onNodeWithTag("show_written").assertIsDisplayed()
        compose.onNodeWithTag("a4_up").performClick()
        assertEquals(440.5f, app.store.settings.value.a4Hz)
    }

    @Test
    @Config(qualifiers = PORTRAIT)
    fun saxShowsWrittenPitchByDefaultAndConcertWhenAsked() {
        val app = TestApp(Settings(instrument = Instrument.TenorSax))
        show(app)
        app.feed(TestApp.SaxReading)
        compose.onNodeWithText("C5").assertIsDisplayed()  // written; concert is A♯3
        app.store.update { it.copy(showWritten = false) }
        compose.onNodeWithText("A\u266F3").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = PORTRAIT)
    fun guitarShowsTheNearestString() {
        val app = TestApp()
        show(app)
        app.feed(TestApp.GuitarReading)
        compose.onNodeWithText("A2").assertIsDisplayed()
        compose.onNodeWithText("String 5 (A2) +3 cents").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = PORTRAIT)
    fun permissionBannerWhenTheMicIsNotAllowed() {
        val app = TestApp()
        app.audio.setMicPermission(false)
        var asked = false
        compose.setContent { MuffledDuckApp(app.context, onRequestMicPermission = { asked = true }) }
        compose.onNodeWithTag("mic_banner").assertIsDisplayed()
        compose.onNodeWithTag("mic_allow").performClick()
        assertTrue(asked)
        app.audio.setMicPermission(true)
        compose.onNodeWithTag("mic_banner").assertDoesNotExist()
    }

    @Test
    fun registryToolsDeclareTheirNeeds() {
        assertEquals(listOf("tuner", "spectrum", "record", "edit", "piano", "settings"), ToolRegistry.tools.map { it.id })
        assertTrue(AudioNeed.Spectrum in ToolRegistry.byId("spectrum")!!.needs)
        assertEquals(setOf(AudioNeed.InputLevel), ToolRegistry.byId("record")!!.needs)
        assertTrue(ToolRegistry.byId("edit")!!.needs.isEmpty())
        assertTrue(ToolRegistry.byId("settings")!!.needs.isEmpty())
    }

    companion object {
        const val PORTRAIT = "w411dp-h891dp-port-xxhdpi"
        const val LANDSCAPE = "w891dp-h411dp-land-xxhdpi"
    }
}

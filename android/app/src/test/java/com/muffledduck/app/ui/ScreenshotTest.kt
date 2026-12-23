package com.muffledduck.app.ui

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.muffledduck.app.Note
import com.muffledduck.app.PianoLayout
import com.muffledduck.app.audio.InputSource
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.model.Instrument
import com.muffledduck.app.settings.Settings
import com.muffledduck.app.settings.ThemeMode
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    private fun capture(
        tool: String,
        landscape: Boolean,
        settings: Settings,
        reading: com.muffledduck.app.model.TunerReading,
        theme: ThemeMode = ThemeMode.Dark,
    ) {
        val app = TestApp(settings.copy(theme = theme))
        compose.setContent { MuffledDuckApp(app.context, onRequestMicPermission = {}, initialToolId = tool) }
        compose.waitForIdle()
        app.feed(reading)
        compose.waitForIdle()
        val variant = if (theme == ThemeMode.Light) "light_" else ""
        val orientation = if (landscape) "landscape" else "portrait"
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/${tool}_$variant$orientation.png")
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

    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun tunerLightPortrait() = capture("tuner", false, sax, TestApp.SaxReading, ThemeMode.Light)
    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun spectrumLightPortrait() = capture("spectrum", false, guitar, TestApp.GuitarReading, ThemeMode.Light)
    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun pianoLightPortrait() = capture("piano", false, guitar, TestApp.GuitarReading, ThemeMode.Light)

    /** Two fingers stay on the keyboard: one white key and one black key. */
    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun pianoPressedPortrait() {
        val app = TestApp(guitar.copy(theme = ThemeMode.Dark))
        show(app, "piano")
        compose.onNodeWithTag("piano_keyboard").performTouchInput {
            val keys = PianoLayout(width.toFloat(), height.toFloat())
            // Near the lower end, where no other key is on top.
            for ((finger, note) in listOf(Note.G4, Note.CSharp4).withIndex()) {
                val key = keys.bounds(note)
                down(finger, Offset((key.left + key.right) / 2, key.bottom * 0.9f))
            }
        }
        compose.waitForIdle()
        assertEquals(Note.CSharp4.frequencyHz, app.tone.sounding)
        captureRoot("piano_pressed_portrait")
    }

    // The settings sheet, the lower part of Settings, the notices above the tool and a decimal comma.

    private fun show(app: TestApp, tool: String) {
        compose.setContent { MuffledDuckApp(app.context, onRequestMicPermission = {}, initialToolId = tool) }
        compose.waitForIdle()
    }

    private fun captureRoot(file: String) {
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$file.png")
    }

    @OptIn(ExperimentalRoborazziApi::class)
    @Test @Config(qualifiers = AppShellTest.LANDSCAPE)
    fun tunerSettingsSheetLandscape() {
        val app = TestApp(sax.copy(theme = ThemeMode.Dark))
        show(app, "tuner")
        app.feed(TestApp.SaxReading)
        compose.onNodeWithTag("open_settings_sheet").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("settings_sheet").assertIsDisplayed()
        // A window of its own.
        captureScreenRoboImage("build/outputs/roborazzi/tuner_settings_sheet_landscape.png")
    }

    // The version differs from one build to the next, so it stays out of the pictures. The help texts of the
    // tuner response are in settings_portrait.

    private fun showSettingsWithTestTone(): TestApp {
        val app = TestApp(sax.copy(theme = ThemeMode.Dark))
        app.audio.setInput(InputSource.TestTone(440f))
        show(app, "settings")
        return app
    }

    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun settingsTestTonePortrait() {
        showSettingsWithTestTone()
        compose.onNodeWithText("A built-in sax-like tone", substring = true).performScrollTo()
        compose.waitForIdle()
        compose.onNodeWithText("Version", substring = true).assertIsNotDisplayed()
        captureRoot("settings_test_tone_portrait")
    }

    /** Below the version line, so the two texts are captured alone. */
    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun settingsAboutTexts() {
        showSettingsWithTestTone()
        for ((file, text) in listOf("status" to "Input: stopped", "help" to "Settings are saved")) {
            val node = compose.onNodeWithText(text, substring = true)
            node.performScrollTo()
            compose.waitForIdle()
            node.captureRoboImage("build/outputs/roborazzi/settings_about_$file.png")
        }
    }

    /** A take keeps the input running on the Settings tab. */
    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun settingsAboutRunningInput() {
        val app = TestApp(sax.copy(theme = ThemeMode.Dark))
        show(app, "settings")
        app.record.record()
        compose.waitForIdle()
        val node = compose.onNodeWithTag("status_line")
        node.performScrollTo()
        compose.waitForIdle()
        node.assertTextEquals("Input: 48000 Hz · dropped samples 0 · input starts 1")
        node.captureRoboImage("build/outputs/roborazzi/settings_about_status_running.png")
    }

    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun recordStripPortrait() {
        val app = TestApp(sax.copy(theme = ThemeMode.Dark))
        show(app, "tuner")
        app.feed(TestApp.SaxReading)
        app.record.record()
        app.recorder.hear(42_000)
        app.record.pollOnce(0)
        compose.waitForIdle()
        compose.onNodeWithTag("record_strip").assertIsDisplayed()
        captureRoot("record_strip_portrait")
    }

    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun noticeStoppedEarlyPortrait() {
        val app = TestApp(sax.copy(theme = ThemeMode.Dark))
        // A recovered take keeps its name. A take made now would be named after the time of the run.
        FakeRecorderEngine.writeWav(File(app.folder, "sax solo.wav.part"), 3000)
        app.record.start()
        show(app, "tuner")
        compose.onNodeWithText("Recording stopped early. Saved as sax solo.").assertIsDisplayed()
        captureRoot("notice_stopped_early_portrait")
    }

    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun noticeCouldNotStartPortrait() {
        val app = TestApp(sax.copy(theme = ThemeMode.Dark))
        show(app, "tuner")
        app.calls.active = true
        app.record.record()
        compose.waitForIdle()
        compose.onNodeWithText("Recording could not start.", substring = true).assertIsDisplayed()
        captureRoot("notice_could_not_start_portrait")
    }

    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun micBannerPortrait() {
        val app = TestApp(sax.copy(theme = ThemeMode.Dark))
        app.audio.setMicPermission(false)
        show(app, "tuner")
        compose.onNodeWithTag("mic_banner").assertIsDisplayed()
        captureRoot("mic_banner_portrait")
    }

    @Test @Config(qualifiers = "fr-rFR-" + AppShellTest.PORTRAIT)
    fun tunerFrenchPortrait() {
        val app = TestApp(sax.copy(theme = ThemeMode.Dark))
        show(app, "tuner")
        app.feed(TestApp.SaxReading)
        compose.waitForIdle()
        compose.onNodeWithText("234,10 Hz", substring = true).assertIsDisplayed()
        captureRoot("tuner_french_portrait")
    }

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

    // The menu of a recording and its dialogs: windows of their own, so the whole screen is captured. Rename only
    // on a narrow screen (see RecordingDialogsTest); the emulator screenshots show it wider and in landscape.

    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureDialog(file: String, item: String?, typed: String? = null) {
        val app = TestApp(Settings(theme = ThemeMode.Dark))
        for (name in listOf("guitar_E2", "sax solo")) {
            File(app.folder, "$name.wav").writeText("3000")
        }
        app.record.start()
        compose.setContent { MuffledDuckApp(app.context, onRequestMicPermission = {}, initialToolId = "record") }
        compose.onNodeWithTag("menu_guitar_E2").performClick()
        if (item != null) {
            compose.onNodeWithTag("menu_$item").performClick()
        }
        if (typed != null) {
            compose.onNodeWithTag("rename_field").performTextReplacement(typed)
        }
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/$file.png")
    }

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun recordMenuSmallPortrait() = captureDialog("record_menu_portrait", null)
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun recordMenuSmallLandscape() = captureDialog("record_menu_landscape", null)
    @Test @Config(qualifiers = RecordingDialogsTest.NARROW)
    fun recordRenameNarrowPortrait() = captureDialog("record_rename_portrait", "rename")
    @Test @Config(qualifiers = RecordingDialogsTest.NARROW)
    fun recordRenameRefusedNarrowPortrait() = captureDialog("record_rename_refused_portrait", "rename", "what?")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun recordDeleteSmallPortrait() = captureDialog("record_delete_portrait", "delete")

    // The names of the tabs: one line each, and not cut.

    private fun assertTabLabels(fontScale: Float) {
        for ((id, title) in listOf("tuner" to "Tuner", "spectrum" to "Spectrum", "record" to "Record", "piano" to "Piano", "settings" to "Settings")) {
            val results = mutableListOf<TextLayoutResult>()
            compose.onNode(hasText(title) and hasAnyAncestor(hasTestTag("nav_$id")), useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
            val layout = results.single()
            assertEquals("$title is on several lines", 1, layout.lineCount)
            assertFalse("$title is cut", layout.hasVisualOverflow)
            val size = layout.layoutInput.style.fontSize.value * fontScale
            assertTrue("$title is too small to read: $size sp", size >= 11f)
        }
    }

    private fun showTabs(largeText: Boolean) {
        val app = TestApp()
        compose.setContent {
            val screen = @Composable { MuffledDuckApp(app.context, onRequestMicPermission = {}, initialToolId = "record") }
            if (largeText) {
                LargeText(screen)
            } else {
                screen()
            }
        }
        compose.waitForIdle()
    }

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tabLabelsStayOnOneLineWithLargeText() {
        showTabs(largeText = true)
        assertTabLabels(1.5f)
    }

    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tabLabelsStayOnOneLineWithLargeTextInLandscape() {
        showTabs(largeText = true)
        assertTabLabels(1.5f)
    }

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tabLabelsStopShrinkingAtHalfTheirSize() {
        val app = TestApp()
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 4f)) {
                MuffledDuckApp(app.context, onRequestMicPermission = {}, initialToolId = "record")
            }
        }
        compose.waitForIdle()
        val results = mutableListOf<TextLayoutResult>()
        compose.onNode(hasText("Spectrum") and hasAnyAncestor(hasTestTag("nav_spectrum")), useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        // Half of the 12 sp of a label: the name does not fit even there.
        assertEquals(6f, results.single().layoutInput.style.fontSize.value, 0.01f)
    }

    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun tabLabelsKeepTheirSizeWhereThereIsRoom() {
        showTabs(largeText = false)
        assertTabLabels(1f)
        val results = mutableListOf<TextLayoutResult>()
        compose.onNode(hasText("Tuner") and hasAnyAncestor(hasTestTag("nav_tuner")), useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        assertEquals(12f, results.single().layoutInput.style.fontSize.value, 0.01f)
    }
}

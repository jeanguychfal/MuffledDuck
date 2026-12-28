package com.muffledduck.app.ui

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.model.Instrument
import com.muffledduck.app.settings.Settings
import com.muffledduck.app.settings.ThemeMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The shared screens drawn by the PC's build, at the three sizes of AC6. Each picture is printed as a line
 * "SCREENSHOT name base64-of-the-PNG", to be read in the log.
 */
@OptIn(ExperimentalTestApi::class)
class ScreensTest {
    private val app = TestApp(Settings(instrument = Instrument.TenorSax, theme = ThemeMode.Dark))

    private fun context(texts: PlatformTexts = PlatformTexts()) =
        ToolContext(app.audio, app.store, app.controllers, AppPlatform(version = "1.2.3", texts = texts))

    private fun DesktopComposeUiTest.show(context: ToolContext, width: Int, height: Int, onRetry: (() -> Unit)? = null) {
        setContent {
            AppShell(context, width, height, onRequestMicPermission = {}, onRetryMicrophone = onRetry)
        }
        waitForIdle()
    }

    private fun DesktopComposeUiTest.open(id: String) {
        onNodeWithTag("nav_$id").performClick()
        waitForIdle()
        onNodeWithTag("tool_$id").assertIsDisplayed()
    }

    private fun DesktopComposeUiTest.displayed(vararg tags: String) {
        for (tag in tags) {
            onNodeWithTag(tag).assertIsDisplayed()
        }
    }

    /** For a page that scrolls. */
    private fun DesktopComposeUiTest.reachable(vararg tags: String) {
        for (tag in tags) {
            onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
        }
    }

    private fun DesktopComposeUiTest.print(name: String) {
        val bytes = ByteArrayOutputStream()
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", bytes)
        println("SCREENSHOT $name ${Base64.getEncoder().encodeToString(bytes.toByteArray())}")
    }

    private fun eachTabAt(width: Int, height: Int, layout: ToolLayout) = runDesktopComposeUiTest(width, height) {
        val landscape = layout == ToolLayout.Landscape
        FakeRecorderEngine.writeWav(File(app.folder, "guitar_E2.wav"), 3000)
        app.controllers.start()
        show(context(), width, height)
        displayed(if (landscape) "layout_landscape" else "layout_portrait")
        val size = "${width}x$height"
        for (id in listOf("tuner", "spectrum", "record", "edit", "piano", "settings")) {
            open(id)
            app.feed(TestApp.SaxReading)
            waitForIdle()
            // Before anything scrolls: what the tab shows when it opens.
            print("${id}_$size")
            when (id) {
                "tuner" -> if (landscape) {
                    displayed("note_name", "tuner_needle", "pitch_strip", "open_settings_sheet")
                } else {
                    reachable("note_name", "tuner_needle", "pitch_strip", "instrument_controls")
                }
                "spectrum" -> displayed(
                    "spectrum_plot",
                    "spectrogram",
                    if (landscape) "open_settings_sheet" else "instrument_controls",
                )
                "record" -> displayed(
                    "record_time",
                    "level_track",
                    "record_button",
                    "recording_list",
                    "play_guitar_E2",
                    "uninstall_warning",
                )
                "edit" -> displayed("import_button", "import_hint", "edit_list", "edit_row_guitar_E2", "edit_footer")
                "piano" -> displayed("piano_keyboard")
                "settings" -> reachable("instrument_controls", "input_microphone", "input_test_tone", "status_line")
            }
        }
    }

    @Test
    fun eachTabOpensInTheWindowAsItStarts() = eachTabAt(1000, 640, ToolLayout.Landscape)

    @Test
    fun eachTabOpensInTheSmallestWindow() = eachTabAt(360, 480, ToolLayout.Portrait)

    @Test
    fun eachTabOpensInALargeWindow() = eachTabAt(1920, 1000, ToolLayout.Landscape)

    @Test
    fun theTextsOfThePlatformAreShown() = runDesktopComposeUiTest(1000, 640) {
        val texts = PlatformTexts(
            share = Phrase("its own share"),
            recordingsKept = Phrase("Kept in C:\\Users\\100%\\Music"),
            tooLoud = Phrase("its own too loud"),
            couldNotStart = Phrase("its own could not start"),
            readingsHelp = Phrase("its own readings help"),
        )
        FakeRecorderEngine.writeWav(File(app.folder, "take.wav"), 3000)
        app.controllers.start()
        show(context(texts), 1000, 640)
        open("record")
        app.recorder.peak = 1f
        app.record.pollOnce(1)
        waitForIdle()
        onNodeWithText("its own too loud").assertIsDisplayed()
        onNodeWithText("Kept in C:\\Users\\100%\\Music").assertIsDisplayed()
        onNodeWithTag("menu_take").performClick()
        waitForIdle()
        onNodeWithText("its own share").assertIsDisplayed()
        onNodeWithTag("menu_share").performClick()
        app.calls.active = true
        app.record.record()
        waitForIdle()
        onNodeWithText("its own could not start").assertIsDisplayed()
        open("settings")
        onNodeWithText("its own readings help").performScrollTo().assertIsDisplayed()
        onNodeWithText("Version 1.2.3").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun withoutAWayToTryAgainThereIsNoButton() = runDesktopComposeUiTest(1000, 640) {
        app.tuner.micAvailable = false
        show(context(), 1000, 640)
        onNodeWithTag("mic_banner").assertIsDisplayed()
        onNodeWithTag("mic_retry").assertDoesNotExist()
    }

    @Test
    fun aLostMicrophoneHasItsOwnTextAndTryAgain() = runDesktopComposeUiTest(1000, 640) {
        var retries = 0
        app.tuner.micAvailable = false
        show(context(PlatformTexts(microphoneError = Phrase("its own microphone error"))), 1000, 640) { retries++ }
        onNodeWithText("its own microphone error").assertIsDisplayed()
        onNodeWithTag("mic_retry").performClick()
        waitForIdle()
        assertEquals(1, retries)
    }
}

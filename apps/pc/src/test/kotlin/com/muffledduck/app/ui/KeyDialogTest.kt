package com.muffledduck.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.muffledduck.app.model.Instrument
import com.muffledduck.app.settings.ThemeMode
import com.muffledduck.app.tracks.MusicalKey
import com.muffledduck.app.ui.tracks.KeyDialog
import com.muffledduck.app.ui.tracks.keyName
import org.junit.Assert.assertEquals
import org.junit.Test

/** The dialog that chooses the key of an autotune, alone on the screen. */
@OptIn(ExperimentalTestApi::class)
class KeyDialogTest {
    private class Shown {
        /** What OK gave, one for each time. */
        val chosen = mutableListOf<MusicalKey?>()
        var dismissals = 0
        var registry by mutableStateOf<SaveableStateRegistry?>(SaveableStateRegistry(null) { true })
    }

    private fun onTheDialog(
        key: MusicalKey? = null,
        instrument: Instrument = Instrument.Guitar,
        a4Hz: Float = 440f,
        width: Int = 360,
        height: Int = 640,
        block: DesktopComposeUiTest.(Shown) -> Unit,
    ) = runDesktopComposeUiTest(width, height) {
        val shown = Shown()
        setContent {
            MuffledDuckTheme(ThemeMode.Dark) {
                val registry = shown.registry
                if (registry != null) {
                    CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                        KeyDialog(key, a4Hz, instrument, { shown.chosen += it }, { shown.dismissals++ }, "key_dialog")
                    }
                }
            }
        }
        block(shown)
    }

    private fun DesktopComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performScrollTo().performClick()
        waitForIdle()
    }

    private fun DesktopComposeUiTest.ok() {
        onNodeWithTag("key_ok").performClick()
        waitForIdle()
    }

    private fun DesktopComposeUiTest.written(text: String) {
        onNodeWithTag("key_written").assertTextEquals(text)
    }

    @Test
    fun aKeyIsNamedWithBothNamesOfABlackKey() {
        assertEquals("All 12 notes", keyName(null))
        assertEquals("C major", keyName(MusicalKey(0, minor = false)))
        assertEquals("C\u266F/D\u266D major", keyName(MusicalKey(1, minor = false)))
        assertEquals("A\u266F/B\u266D minor", keyName(MusicalKey(10, minor = true)))
        assertEquals("B minor", keyName(MusicalKey(11, minor = true)))
    }

    @Test
    fun withAll12NotesTheKeysAreDisabled() = onTheDialog { shown ->
        onNodeWithTag("key_dialog").assertIsDisplayed()
        onNodeWithText("Key").assertIsDisplayed()
        onNodeWithTag("key_all").assertIsSelected()
        onNodeWithTag("key_major").assertIsNotSelected().assertIsEnabled()
        onNodeWithTag("key_minor").assertIsNotSelected().assertIsEnabled()
        for (tonic in 0..11) {
            onNodeWithTag("key_note_$tonic").assertIsNotEnabled()
        }
        onNodeWithTag("key_note_0").assertIsSelected()
        ok()
        assertEquals(listOf<MusicalKey?>(null), shown.chosen)
        assertEquals(1, shown.dismissals)
    }

    @Test
    fun aNoteAndAModeAreChosen() = onTheDialog { shown ->
        click("key_major")
        onNodeWithTag("key_all").assertIsNotSelected()
        onNodeWithTag("key_note_0").assertIsEnabled().assertIsSelected()
        click("key_note_9")
        onNodeWithTag("key_note_9").assertIsSelected()
        onNodeWithTag("key_note_0").assertIsNotSelected()
        click("key_minor")
        onNodeWithTag("key_minor").assertIsSelected()
        onNodeWithTag("key_major").assertIsNotSelected()
        assertEquals("nothing before OK", emptyList<MusicalKey?>(), shown.chosen)
        ok()
        assertEquals(listOf<MusicalKey?>(MusicalKey(9, minor = true)), shown.chosen)
        assertEquals(1, shown.dismissals)
    }

    @Test
    fun theKeyOfTheTrackIsShown() = onTheDialog(MusicalKey(6, minor = true)) { shown ->
        onNodeWithTag("key_all").assertIsNotSelected()
        onNodeWithTag("key_minor").assertIsSelected()
        onNodeWithTag("key_note_6").assertIsSelected()
        ok()
        assertEquals(listOf<MusicalKey?>(MusicalKey(6, minor = true)), shown.chosen)
    }

    @Test
    fun all12NotesKeepsTheNoteAndTheModeDisabled() = onTheDialog(MusicalKey(3, minor = true), Instrument.TenorSax) { shown ->
        click("key_all")
        onNodeWithTag("key_note_3").assertIsSelected().assertIsNotEnabled()
        onNodeWithTag("key_written").assertIsNotEnabled()
        written("Concert pitch · written F minor")
        click("key_minor")
        onNodeWithTag("key_note_3").assertIsSelected().assertIsEnabled()
        click("key_all")
        ok()
        assertEquals(listOf<MusicalKey?>(null), shown.chosen)
    }

    @Test
    fun cancelChoosesNothing() = onTheDialog { shown ->
        click("key_major")
        click("key_note_2")
        onNodeWithTag("key_cancel").performClick()
        waitForIdle()
        assertEquals(emptyList<MusicalKey?>(), shown.chosen)
        assertEquals(1, shown.dismissals)
    }

    /** AC10. */
    @Test
    fun theTenorSaxReadsItsWrittenKey() = onTheDialog(MusicalKey(0, minor = false), Instrument.TenorSax) {
        onNodeWithTag("key_written").assertIsEnabled()
        written("Concert pitch · written D major")
        click("key_note_11")
        written("Concert pitch · written C\u266F/D\u266D major")
        click("key_minor")
        written("Concert pitch · written C\u266F/D\u266D minor")
    }

    /** AC10. */
    @Test
    fun theGuitarHasNoWrittenKey() = onTheDialog(MusicalKey(0, minor = false)) {
        onNodeWithTag("key_written").assertDoesNotExist()
    }

    @Test
    fun itShowsTheA4OfTheSettings() = onTheDialog(a4Hz = 442f) {
        onNodeWithTag("key_a4").assertTextEquals("A4 = 442.0 Hz")
    }

    /** AC21: what a screen reader reads of each control is its words. */
    @Test
    fun everyControlSaysWhatItIs() = onTheDialog {
        onNodeWithTag("key_all").assertTextEquals("All 12 notes")
        onNodeWithTag("key_major").assertTextEquals("Major")
        onNodeWithTag("key_minor").assertTextEquals("Minor")
        onNodeWithTag("key_note_0").assertTextEquals("C")
        onNodeWithTag("key_note_6").assertTextEquals("F\u266F/G\u266D")
        onNodeWithTag("key_cancel").assertTextEquals("Cancel")
        onNodeWithTag("key_ok").assertTextEquals("OK")
    }

    @Test
    fun aRotationKeepsWhatIsChosen() = onTheDialog { shown ->
        click("key_minor")
        click("key_note_4")
        // The dialog goes and comes back, with only what was saved.
        val saved = shown.registry!!.performSave()
        shown.registry = null
        waitForIdle()
        onNodeWithTag("key_dialog").assertDoesNotExist()
        shown.registry = SaveableStateRegistry(saved) { true }
        waitForIdle()
        ok()
        assertEquals(listOf<MusicalKey?>(MusicalKey(4, minor = true)), shown.chosen)
    }

    @Test
    fun whereItIsLowTheContentScrollsAndTheButtonsStay() =
        onTheDialog(MusicalKey(11, minor = false), Instrument.TenorSax, width = 640, height = 300) { shown ->
            onNodeWithTag("key_a4").performScrollTo().assertIsDisplayed()
            onNodeWithTag("key_cancel").assertIsDisplayed()
            onNodeWithTag("key_ok").assertIsDisplayed()
            ok()
            assertEquals(listOf<MusicalKey?>(MusicalKey(11, minor = false)), shown.chosen)
        }
}

package com.muffledduck.app.ui

import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.muffledduck.app.edit.ImportPhase
import com.muffledduck.app.edit.PartlyRead
import com.muffledduck.app.fakes.FakePickedSound
import com.muffledduck.app.tracks.MAX_TRACKS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The picker of Add a track, over the window. */
@OptIn(ExperimentalTestApi::class)
class TrackPickerTest {
    private val names = listOf("guitar_E2", "sax solo", "drums", "voice")

    private fun onThePicker(
        windowWidth: Int = 1000,
        windowHeight: Int = 640,
        names: List<String> = this.names,
        block: TracksApp.(DesktopComposeUiTest) -> Unit,
    ) {
        val window = TracksApp()
        window.run(windowWidth, windowHeight, names = names) {
            with(window) { click("tracks_add") }
            window.block(this)
        }
    }

    @Test
    fun theRecordingsAreTickedAndAddSaysHowMany() = onThePicker { ui ->
        with(ui) {
            onNodeWithTag("picker").assertIsDisplayed()
            onNodeWithText("Add tracks").assertIsDisplayed()
            text("picker_add", "Add 0")
            disabled("picker_add")
            onNodeWithTag("pick_sax solo").assertContentDescriptionEquals("Select sax solo, 0:10 long")
            onNodeWithTag("pick_sax solo").assertIsOff()
            click("pick_sax solo")
            click("pick_drums")
            onNodeWithTag("pick_sax solo").assertIsOn()
            text("picker_add", "Add 2")
            click("pick_drums")
            text("picker_add", "Add 1")
            click("pick_drums")
            click("picker_add")
            gone("picker")
            assertEquals(listOf("guitar_E2", "sax solo", "drums"), state.tracks.map { it.recording.name })
            click("tracks_undo")
            assertEquals("one step", 1, state.tracks.size)
        }
    }

    @Test
    fun atEightTracksInAllTheOtherBoxesAreDisabled() {
        val many = List(10) { "take $it" }
        onThePicker(names = many + "guitar_E2") { ui ->
            with(ui) {
                for (name in many.take(MAX_TRACKS - 1)) {
                    tracks.toggle(recording(name))
                }
                waitForIdle()
                text("picker_add", "Add ${MAX_TRACKS - 1}")
                onNodeWithTag("pick_take 0").assertIsEnabled()
                onNodeWithTag("picker_list").assertIsDisplayed()
                onNodeWithTag("pick_take 7").performScrollTo().assertIsNotEnabled()
            }
        }
    }

    @Test
    fun cancelAddsNothing() = onThePicker { ui ->
        with(ui) {
            click("pick_sax solo")
            click("picker_cancel")
            gone("picker")
            assertEquals(1, state.tracks.size)
            disabled("tracks_undo")
        }
    }

    @Test
    fun browseOpensTheSystemPicker() = onThePicker { ui ->
        with(ui) {
            click("picker_browse")
            assertEquals(1, picks)
        }
    }

    @Test
    fun anImportShowsItsProgressAndCancelStopsIt() = onThePicker { ui ->
        with(ui) {
            importThread.held = true
            record.importer.start(FakePickedSound("song.mp3"))
            waitForIdle()
            gone("picker_browse")
            onNodeWithTag("import_progress").assertIsDisplayed()
            click("import_cancel")
            importThread.release()
            waitForIdle()
            enabled("picker_browse")
            gone("import_progress")
            assertEquals(names.size, record.recordings.value!!.size)
        }
    }

    /** Added now, the import would go on unseen, and the next opening of the picker would clear what it says. */
    @Test
    fun nothingIsAddedWhileAFileIsImported() = onThePicker { ui ->
        with(ui) {
            click("pick_drums")
            enabled("picker_add")
            importThread.held = true
            record.importer.start(FakePickedSound("song.mp3"))
            waitForIdle()
            onNodeWithTag("picker_add").assertIsNotEnabled()
            click("import_cancel")
            importThread.release()
            waitForIdle()
            enabled("picker_add")
        }
    }

    @Test
    fun cancelOfThePickerStopsTheImportToo() = onThePicker { ui ->
        with(ui) {
            importThread.held = true
            record.importer.start(FakePickedSound("song.mp3"))
            waitForIdle()
            click("picker_cancel")
            assertEquals(ImportPhase.Idle, record.importer.state.value.phase)
            importThread.release()
            waitForIdle()
            assertEquals(names.size, record.recordings.value!!.size)
        }
    }

    @Test
    fun whatIsImportedIsFirstAndTicked() = onThePicker { ui ->
        with(ui) {
            record.importer.start(FakePickedSound("song.mp3"))
            waitForIdle()
            // What the app will do at the end of an import (task 14).
            tracks.imported(recording("song"))
            waitForIdle()
            onNodeWithTag("pick_song").assertIsDisplayed()
            onNodeWithTag("pick_song").assertIsOn()
            val song = onNodeWithTag("pick_song").getBoundsInRoot().top
            val guitar = onNodeWithTag("pick_guitar_E2").getBoundsInRoot().top
            assert(song < guitar)
            text("picker_add", "Add 1")
        }
    }

    @Test
    fun aMissingPartShowsItsMessageAndIsNotTicked() = onThePicker { ui ->
        with(ui) {
            app.importing.durationMs = 41_000
            app.importing.partlyRead = PartlyRead(1_968_000, 2_040_000, 48_000)
            record.importer.start(FakePickedSound("song.mp3"))
            waitForIdle()
            onNodeWithTag("import_error").assertIsDisplayed()
            text("picker_add", "Add 0")
            click("picker_cancel")
            click("tracks_add")
            gone("import_error")
        }
    }

    @Test
    fun aLayoutChangeLosesNothing() = onThePicker { ui ->
        with(ui) {
            click("pick_sax solo")
            width = 360
            height = 640
            waitForIdle()
            onNodeWithTag("pick_sax solo").assertIsOn()
            text("picker_add", "Add 1")
            width = 640
            height = 360
            waitForIdle()
            text("picker_add", "Add 1")
        }
    }

    @Test
    fun itFillsANarrowTabAndIs480DpInTheMiddleOfAWideOne() {
        onThePicker(360, 640) { ui ->
            with(ui) {
                val picker = onNodeWithTag("picker").getBoundsInRoot()
                val window = onNodeWithTag("tracks").getBoundsInRoot()
                assertEquals(window.right - window.left, picker.right - picker.left)
                assertEquals(window.bottom - window.top, picker.bottom - picker.top)
            }
        }
        onThePicker(1000, 640) { ui ->
            with(ui) {
                val picker = onNodeWithTag("picker").getBoundsInRoot()
                val window = onNodeWithTag("tracks").getBoundsInRoot()
                assertEquals(480.dp, picker.right - picker.left)
                assertEquals(picker.left - window.left, window.right - picker.right)
                onNodeWithTag("nav_tuner").assertIsDisplayed()
            }
        }
    }

    @Test
    fun duringATakeOnlyCancelWorks() = onThePicker { ui ->
        with(ui) {
            click("pick_sax solo")
            takeStarts()
            disabled("picker_add", "picker_browse")
            onNodeWithTag("pick_drums").assertIsNotEnabled()
            text("picker_blocked", "Stop recording to edit.")
            click("picker_cancel")
            gone("picker")
            assertNull(state.picked)
        }
    }

    @Test
    fun withoutRecordingsItSaysSo() = onThePicker(names = listOf("guitar_E2")) { ui ->
        with(ui) {
            record.recordings.value!!.single().file.delete()
            record.start()
            waitForIdle()
            onNodeWithText("No recordings yet.").assertIsDisplayed()
        }
    }
}

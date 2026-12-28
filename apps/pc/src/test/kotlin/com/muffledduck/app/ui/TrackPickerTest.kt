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
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
            controllers.importer.start(FakePickedSound("song.mp3"))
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
            controllers.importer.start(FakePickedSound("song.mp3"))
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
            controllers.importer.start(FakePickedSound("song.mp3"))
            waitForIdle()
            click("picker_cancel")
            assertEquals(ImportPhase.Idle, controllers.importer.state.value.phase)
            importThread.release()
            waitForIdle()
            assertEquals(names.size, record.recordings.value!!.size)
        }
    }

    @Test
    fun whatIsImportedIsFirstAndTicked() = onThePicker { ui ->
        with(ui) {
            controllers.importer.start(FakePickedSound("song.mp3"))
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
            controllers.importer.start(FakePickedSound("song.mp3"))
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
            controllers.start()
            waitForIdle()
            onNodeWithText("No recordings yet.").assertIsDisplayed()
        }
    }
}

/** The picker where there are projects (AC21). */
@OptIn(ExperimentalTestApi::class)
class TrackPickerProjectTest {
    private val names = listOf("guitar_E2", "sax solo", "drums", "voice")

    /** A window saved as the project Jam, with guitar_E2 and sax solo, sax solo then removed from the tracks. */
    private fun onAProject(
        windowWidth: Int = 360,
        windowHeight: Int = 640,
        fontScale: Float = 1f,
        block: TracksApp.(DesktopComposeUiTest) -> Unit,
    ) {
        val window = TracksApp(withProjects = true)
        window.fontScale = fontScale
        window.run(windowWidth, windowHeight, names = names, open = listOf("guitar_E2", "sax solo")) {
            with(window) {
                tracks.save()
                waitForIdle()
                tracks.saveNamed("Jam")
                waitForIdle()
                assertEquals("Jam", state.project)
                tracks.remove(state.tracks[1].id)
                waitForIdle()
            }
            window.block(this)
        }
    }

    private fun DesktopComposeUiTest.top(tag: String) = onNodeWithTag(tag).getBoundsInRoot().top

    @Test
    fun theSoundsOfTheProjectAreAboveTheRecordingsAndBothAreAdded() = onAProject { ui ->
        with(ui) {
            click("tracks_add")
            text("picker_in_project", "In this project")
            text("picker_recordings", "Recordings")
            assertTrue(top("picker_in_project") < top("pick_project_guitar_E2"))
            assertTrue(top("pick_project_guitar_E2") < top("pick_project_sax solo"))
            assertTrue(top("pick_project_sax solo") < top("picker_recordings"))
            assertTrue(top("picker_recordings") < top("pick_guitar_E2"))
            onNodeWithTag("pick_project_sax solo").assertContentDescriptionEquals("Select sax solo, 0:10 long. In this project")
            onNodeWithTag("pick_sax solo").assertContentDescriptionEquals("Select sax solo, 0:10 long")
            click("pick_project_sax solo")
            onNodeWithTag("pick_project_sax solo").assertIsOn()
            onNodeWithTag("pick_sax solo").assertIsOff()
            click("pick_drums")
            text("picker_add", "Add 2")
            picture("picker_project_360x640")
            click("picker_add")
            assertEquals(listOf("guitar_E2", "sax solo", "drums"), state.tracks.map { it.recording.name })
            // The project's sound, not the recording: it is not copied again.
            assertEquals(File(app.projects, "Jam"), state.tracks[1].recording.file.parentFile)
        }
    }

    @Test
    fun aSoundOfTheProjectThatCannotBeReadSaysSoAndCannotBeAdded() = onAProject { ui ->
        with(ui) {
            tracks.leave()
            waitForIdle()
            click("question_dont_save")
            File(File(app.projects, "Jam"), "sax solo.wav").delete()
            tracks.openProject("Jam")
            waitForIdle()
            click("tracks_add")
            onNodeWithTag("pick_project_sax solo").assertIsNotEnabled()
            onNodeWithTag("pick_project_sax solo").assertContentDescriptionEquals("sax solo. In this project")
            text("pick_note_sax solo", "sax solo cannot be opened.")
            picture("picker_missing_360x640")
        }
    }

    @Test
    fun theSoundsOfADamagedProjectAreUnderItsName() {
        val window = TracksApp(withProjects = true)
        window.run(360, 640, names = names, open = listOf("guitar_E2")) {
            with(window) {
                tracks.save()
                waitForIdle()
                tracks.saveNamed("Jam")
                tracks.leave()
                File(File(app.projects, "Jam"), "project.muffledduck").writeText("broken")
                tracks.openProject("Jam")
                waitForIdle()
                click("question_sounds")
                click("tracks_add")
                text("picker_in_project", "In Jam")
                text("picker_recordings", "Recordings")
                onNodeWithTag("pick_project_guitar_E2")
                    .assertContentDescriptionEquals("Select guitar_E2, 0:10 long. In Jam")
                picture("picker_damaged_360x640")
            }
        }
    }

    @Test
    fun beforeTheFirstSaveThereAreNoHeadings() {
        val window = TracksApp(withProjects = true)
        window.run(360, 640, names = names) {
            with(window) {
                click("tracks_add")
                gone("picker_in_project", "picker_recordings", "pick_project_guitar_E2")
                onNodeWithTag("pick_guitar_E2").assertIsDisplayed()
            }
        }
    }

    @Test
    fun whatIsImportedIsSeenUnderTheRecordings() = onAProject { ui ->
        with(ui) {
            click("tracks_add")
            controllers.importer.start(FakePickedSound("song.mp3"))
            waitForIdle()
            tracks.imported(recording("song"))
            waitForIdle()
            onNodeWithTag("pick_song").assertIsDisplayed()
            onNodeWithTag("pick_song").assertIsOn()
        }
    }

    @Test
    fun itIsReachedWithLargeTextInBothDirections() {
        for ((width, height) in listOf(360 to 640, 640 to 360)) {
            onAProject(width, height, fontScale = 2f) { ui ->
                with(ui) {
                    click("tracks_add")
                    picture("large_picker_${width}x$height")
                    onNodeWithTag("picker_cancel").assertIsDisplayed()
                    onNodeWithTag("picker_add").assertIsDisplayed()
                }
            }
        }
    }

    @Test
    fun picturesInLandscapeAndInAWideWindow() {
        for ((width, height) in listOf(640 to 360, 1200 to 700)) {
            onAProject(width, height) { ui ->
                with(ui) {
                    click("tracks_add")
                    click("pick_project_sax solo")
                    picture("picker_project_${width}x$height")
                }
            }
        }
    }
}

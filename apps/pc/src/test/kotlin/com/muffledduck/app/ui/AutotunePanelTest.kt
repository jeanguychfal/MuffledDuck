package com.muffledduck.app.ui

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import com.muffledduck.app.fakes.pitchMap
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.tracks.Autotune
import com.muffledduck.app.tracks.MusicalKey
import com.muffledduck.app.tracks.NoteFix
import com.muffledduck.app.ui.tracks.strengthWord
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val RATE = 48_000L

/** With the notes shown. */
private const val NOTES_HINT = "Tap a note. \u25b6 to hear, switch off to compare."

/** The controls of the chosen notes. */
private val NOTE_CONTROLS =
    listOf(
        "notes_lower", "notes_name", "notes_higher", "notes_automatic", "notes_original", "tracks_unselect",
        "autotune_done",
    )

/**
 * Three notes of 1.67 s: C4 played 38 cents high from 0.83 s, D4 from 4.17 s and E4 from 7.5 s. Their frames go from
 * 40 000, 200 000 and 360 000 over 80 000 each.
 */
private val THREE_NOTES = listOf(60.38, 62.0, 64.0)
private val FIRST_NOTE = FrameRange(40_000, 120_001)

/** The controls of the autotune in the panel of the window, with the real controller and a fake search (ADR 0014). */
@OptIn(ExperimentalTestApi::class)
class AutotunePanelTest {
    private fun onTheWindow(
        windowWidth: Int = 1000,
        windowHeight: Int = 640,
        open: List<String> = listOf("guitar_E2"),
        fontScale: Float = 1f,
        block: TracksApp.(DesktopComposeUiTest) -> Unit,
    ) {
        val window = TracksApp()
        window.fontScale = fontScale
        window.run(windowWidth, windowHeight, open = open) { window.block(this) }
    }

    private fun DesktopComposeUiTest.toggled(tag: String): ToggleableState =
        onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.ToggleableState]

    private fun TracksApp.strengthShows(ui: DesktopComposeUiTest, percent: Int, word: String) = with(ui) {
        text("autotune_strength_value", "Strength $percent%")
        text("autotune_strength_word", word)
        onNodeWithTag("autotune_strength").assertContentDescriptionEquals("Strength $percent%, $word")
    }

    // Opening and leaving

    /** AC1, AC2, AC18. */
    @Test
    fun theFirstOpeningTurnsItOnWithItsDefaultsInOneStep() {
        for ((width, height) in listOf(1000 to 640, 360 to 640)) {
            onTheWindow(width, height) { ui ->
                with(ui) {
                    assertEquals(ToggleableState.Off, toggled("tracks_tools"))
                    click("tracks_tools")
                    onNodeWithTag("tools_autotune").assertContentDescriptionEquals("Autotune of guitar_E2")
                    click("tools_autotune")
                    text("tracks_info", NOTES_HINT)
                    onNodeWithTag("autotune_switch").assertIsOn()
                        .assertContentDescriptionEquals("Autotune of guitar_E2")
                    onNodeWithTag("autotune_key").assertIsEnabled()
                        .assertContentDescriptionEquals("Key, All 12 notes, change")
                    strengthShows(this, 50, "Natural")
                    enabled("autotune_done", "autotune_strength", "tracks_undo")
                    gone(
                        "tracks_tools", "tracks_start", "tracks_start_here", "tracks_level", "tracks_mute",
                        "tracks_remove",
                    )
                    assertEquals(Autotune(), current.autotune)
                    click("autotune_done")
                    gone("autotune_switch", "autotune_done")
                    assertEquals(ToggleableState.On, toggled("tracks_tools"))
                    openAutotune()
                    assertEquals(Autotune(), current.autotune)
                    click("tracks_undo")
                    assertNull(current.autotune)
                    disabled("tracks_undo")
                    onNodeWithTag("autotune_switch").assertIsOff()
                    disabled("autotune_key", "autotune_strength")
                }
            }
        }
    }

    /** AC1 of 008: it covers the whole track, so it is not offered with a selection. */
    @Test
    fun itIsNotOfferedWithASelectionAndOpeningRemovesOne() = onTheWindow(360, 640) { ui ->
        with(ui) {
            tracks.select(FrameRange(RATE, 5 * RATE))
            waitForIdle()
            enabled("tracks_unselect")
            gone("tracks_tools", "tools_autotune")
            // Opened by the command all the same, it removes the selection.
            tracks.openAutotune(440f)
            waitForIdle()
            assertNull(state.selection)
            text("tracks_info", NOTES_HINT)
            // A selection made meanwhile leaves the controls where they are.
            tracks.select(FrameRange(RATE, 5 * RATE))
            waitForIdle()
            gone("tracks_trim", "tracks_unselect")
            enabled("autotune_switch", "autotune_done")
        }
    }

    @Test
    fun theStrengthChangesAtTheReleaseInOneStep() = onTheWindow { ui ->
        with(ui) {
            openAutotune()
            onNodeWithTag("autotune_strength").performMouseInput {
                moveTo(center)
                press()
                moveTo(centerRight)
            }
            waitForIdle()
            strengthShows(this, 100, "Robotic")
            assertEquals(50, current.autotune!!.strength)
            onNodeWithTag("autotune_strength").performMouseInput { release() }
            waitForIdle()
            assertEquals(100, current.autotune!!.strength)
            click("tracks_undo")
            strengthShows(this, 50, "Natural")
            onNodeWithTag("autotune_strength").performSemanticsAction(SemanticsActions.SetProgress) { it(25f) }
            waitForIdle()
            assertEquals(25, current.autotune!!.strength)
        }
    }

    @Test
    fun eachStrengthHasItsWord() {
        val words = mapOf(
            0 to "No change", 5 to "Light", 45 to "Light", 50 to "Natural", 55 to "Tight", 95 to "Tight",
            100 to "Robotic",
        )
        for ((percent, word) in words) {
            assertEquals("$percent%", word, phrase(strengthWord(percent)))
        }
        onTheWindow { ui ->
            with(ui) {
                openAutotune()
                for ((percent, word) in words) {
                    tracks.setStrength(percent)
                    waitForIdle()
                    strengthShows(this, percent, word)
                }
            }
        }
    }

    /** AC10, AC13: the button shows the key, which its dialog changes in one step. */
    @Test
    fun theKeyIsChosenInItsDialog() = onTheWindow(360, 640) { ui ->
        with(ui) {
            openAutotune()
            click("autotune_key")
            click("key_major")
            click("key_note_1")
            click("key_cancel")
            gone("key_dialog")
            assertNull(current.autotune!!.key)
            click("autotune_key")
            click("key_minor")
            click("key_note_1")
            click("key_ok")
            gone("key_dialog")
            assertEquals(MusicalKey(1, minor = true), current.autotune!!.key)
            onNodeWithTag("autotune_key")
                .assertContentDescriptionEquals("Key, C\u266f/D\u266d minor, change")
            click("tracks_undo")
            assertNull(current.autotune!!.key)
            click("tracks_undo")
            assertNull(current.autotune)
        }
    }

    @Test
    fun theDialogOfTheKeyKeepsItsChoiceWhenTheLayoutChangesAndTheNextOneDoesNot() = onTheWindow { ui ->
        with(ui) {
            openAutotune()
            click("autotune_key")
            click("key_minor")
            click("key_note_4")
            width = 360
            waitForIdle()
            click("key_ok")
            assertEquals(MusicalKey(4, minor = true), current.autotune!!.key)
            // Cancelled: the next dialog shows the key of the track, not what was chosen in this one.
            click("autotune_key")
            click("key_note_7")
            click("key_cancel")
            click("autotune_key")
            onNodeWithTag("key_note_4").assertIsSelected()
        }
    }

    /** AC9: the dialog shows the A4 of the settings, which OK applies. */
    @Test
    fun theA4OfTheSettingsIsAppliedWhenItIsTurnedOnAndByOk() = onTheWindow { ui ->
        with(ui) {
            app.store.update { it.copy(a4Hz = 442f) }
            waitForIdle()
            openAutotune()
            assertEquals(442f, current.autotune!!.a4Hz)
            app.store.update { it.copy(a4Hz = 438f) }
            waitForIdle()
            assertEquals(442f, current.autotune!!.a4Hz)
            click("autotune_key")
            text("key_a4", "A4 = 438.0 Hz")
            click("key_ok")
            assertEquals(438f, current.autotune!!.a4Hz)
        }
    }

    /** AC12, AC18: off, the key and the slider are disabled and keep their values. */
    @Test
    fun theSwitchDisablesTheKeyAndTheSliderAndKeepsThem() = onTheWindow { ui ->
        with(ui) {
            openAutotune()
            tracks.setKey(MusicalKey(0, minor = false), 440f)
            tracks.setStrength(75)
            waitForIdle()
            click("autotune_switch")
            onNodeWithTag("autotune_switch").assertIsOff()
            disabled("autotune_key", "autotune_strength")
            strengthShows(this, 75, "Tight")
            onNodeWithTag("autotune_key").assertContentDescriptionEquals("Key, C major, change")
            click("autotune_done")
            assertEquals(ToggleableState.Off, toggled("tracks_tools"))
            openAutotune()
            onNodeWithTag("autotune_switch").assertIsOff()
            click("autotune_switch")
            assertEquals(Autotune(key = MusicalKey(0, minor = false), strength = 75), current.autotune)
        }
    }

    /** AC15. */
    @Test
    fun anotherTrackThatNeverHadOneHasItsSwitchOff() = onTheWindow(open = listOf("guitar_E2", "sax solo")) { ui ->
        with(ui) {
            openAutotune()
            click("lane_${state.tracks.first().id}")
            onNodeWithTag("autotune_switch").assertIsOff()
                .assertContentDescriptionEquals("Autotune of guitar_E2")
            disabled("autotune_key", "autotune_strength")
            assertNull(current.autotune)
            strengthShows(this, 50, "Natural")
            text("tracks_info", "Switched off: the original is heard.")
        }
    }

    // The search

    /** AC17. */
    @Test
    fun whileTheNotesAreFoundOnlyDoneWorks() = onTheWindow(open = listOf("guitar_E2", "sax solo")) { ui ->
        with(ui) {
            importThread.held = true
            openAutotune()
            text("tracks_info", "Finding the notes\u2026 0%")
            disabled(
                "tracks_back", "tracks_add", "tracks_undo", "tracks_export", "play_Mix", "tracks_only", "zoom_in",
                "autotune_switch", "autotune_key", "autotune_strength",
            )
            enabled("autotune_done")
            assertTrue(keptOn)
            click("autotune_done")
            importThread.release()
            waitForIdle()
            assertNull(current.autotune)
            gone("autotune_done")
            enabled("tracks_back", "tracks_tools")
            assertEquals(false, keptOn)
        }
    }

    @Test
    fun howFarTheSearchIsIsShown() = onTheWindow { ui ->
        with(ui) {
            val goesOn = CountDownLatch(1)
            app.pitch.steps = 10
            app.pitch.onStep = { step ->
                if (step == 4) {
                    goesOn.await(30, TimeUnit.SECONDS)
                }
            }
            importThread.held = true
            openAutotune()
            val search = Thread { importThread.release() }.apply { start() }
            waitFor("the search is not at 40%") { state.finding == 40 }
            waitForIdle()
            text("tracks_info", "Finding the notes\u2026 40%")
            goesOn.countDown()
            search.join()
            waitForIdle()
            text("tracks_info", NOTES_HINT)
            onNodeWithTag("autotune_switch").assertIsOn()
        }
    }

    /** AC16. */
    @Test
    fun withoutAClearNoteTheSwitchStaysOffAndDisabled() = onTheWindow { ui ->
        with(ui) {
            app.pitch.maps[current.recording.file] = pitchMap(midis = emptyList())
            openAutotune()
            text("tracks_info", "No clear note found: one note at a time only.")
            onNodeWithTag("autotune_switch").assertIsOff().assertIsNotEnabled()
            disabled("autotune_key", "autotune_strength", "tracks_undo")
            enabled("autotune_done")
        }
    }

    @Test
    fun aSearchThatFailsSaysSoAndLeavesTheSwitchOff() = onTheWindow { ui ->
        with(ui) {
            app.pitch.failing.add(current.recording.file)
            openAutotune()
            text("tracks_info", "guitar_E2 can no longer be read. Remove it.")
            onNodeWithTag("autotune_switch").assertIsOff().assertIsEnabled()
            disabled("tracks_undo")
        }
    }

    /** The menu of a recording, in the Record tab, follows the search. */
    @Test
    fun aRecordingCannotBeEditedUntilTheSearchIsOver() = onTheWindow { ui ->
        with(ui) {
            importThread.held = true
            openAutotune()
            click("nav_record")
            click("menu_sax solo")
            onNodeWithTag("menu_edit").assertIsNotEnabled()
            importThread.release()
            waitForIdle()
            onNodeWithTag("menu_edit").assertIsEnabled()
        }
    }

    // Layout

    @Test
    fun thePanelHasTheSameHeightWithTheControlsOpen() {
        for (width in listOf(360, 480)) {
            onTheWindow(width, 800) { ui ->
                with(ui) {
                    fun height() = onNodeWithTag("tracks_panel").fetchSemanticsNode().size.height
                    val closed = height()
                    openAutotune()
                    assertEquals("$width dp", closed, height())
                }
            }
        }
    }

    private fun allReachedAt(width: Int, height: Int, fontScale: Float = 1f) =
        onTheWindow(width, height, open = listOf("guitar_E2", "sax solo", "drums"), fontScale = fontScale) { ui ->
            with(ui) {
                onNodeWithTag("tracks_tools").performScrollTo().assertIsDisplayed()
                openAutotune()
                val controls = listOf(
                    "autotune_switch", "autotune_key", "autotune_strength_value", "autotune_strength_word",
                    "autotune_strength", "autotune_done",
                )
                for (tag in controls) {
                    onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
                }
            }
        }

    @Test
    fun everyControlIsReachedAt1000x640() = allReachedAt(1000, 640)

    @Test
    fun everyControlIsReachedAt360x480() = allReachedAt(360, 480)

    @Test
    fun everyControlIsReachedWithLargeText() = allReachedAt(360, 640, 1.5f)

    @Test
    fun everyControlIsReachedWithLargeTextInLandscape() = allReachedAt(640, 360, 1.5f)

    // The chosen notes

    /** The autotune of the current track, on, with [THREE_NOTES]. */
    private fun TracksApp.withThreeNotes(ui: DesktopComposeUiTest, clearSeconds: Double = 10.0) = with(ui) {
        app.pitch.maps[current.recording.file] = pitchMap(midis = THREE_NOTES, clearSeconds = clearSeconds)
        openAutotune()
    }

    private fun TracksApp.choose(ui: DesktopComposeUiTest, range: FrameRange) = with(ui) {
        tracks.select(range)
        waitForIdle()
    }

    private val TracksApp.fixes: List<NoteFix> get() = current.autotune!!.fixes

    /** The name between the buttons and the second line. */
    private fun TracksApp.noteShows(ui: DesktopComposeUiTest, name: String, told: String) = with(ui) {
        text("notes_name", name)
        text("tracks_info", told)
    }

    /** AC25, AC26. */
    @Test
    fun aChosenNoteIsNamedAndThePanelTakesThePlaceOfTheSwitch() {
        for ((width, height) in listOf(1000 to 640, 360 to 640)) {
            onTheWindow(width, height) { ui ->
                with(ui) {
                    withThreeNotes(this)
                    choose(this, FIRST_NOTE)
                    noteShows(this, "C4", "C4, played C4 +38 cents")
                    gone("autotune_switch", "autotune_key", "autotune_strength", "tracks_trim", "tracks_start")
                    enabled(*NOTE_CONTROLS.filter { it != "notes_name" }.toTypedArray())
                    onNodeWithTag("notes_lower").assertContentDescriptionEquals("One semitone lower")
                    onNodeWithTag("notes_higher").assertContentDescriptionEquals("One semitone higher")
                    val name = onNodeWithTag("notes_name").fetchSemanticsNode().config
                    assertEquals("read aloud", LiveRegionMode.Polite, name[SemanticsProperties.LiveRegion])
                    click("tracks_unselect")
                    assertNull(state.selection)
                    text("tracks_info", NOTES_HINT)
                    gone("notes_lower", "notes_name")
                    enabled("autotune_switch")
                }
            }
        }
    }

    /** AC26, AC28, AC30. */
    @Test
    fun eachButtonIsOneStepThatUndoTakesBackWithTheNotesChosen() = onTheWindow { ui ->
        with(ui) {
            withThreeNotes(this)
            choose(this, FIRST_NOTE)
            click("notes_higher")
            assertEquals(listOf(NoteFix(80_000, 61)), fixes)
            noteShows(this, "C\u266f4", "C\u266f4, played C4 +38 cents")
            click("notes_lower")
            click("notes_lower")
            assertEquals(listOf(NoteFix(80_000, 59)), fixes)
            noteShows(this, "B3", "B3, played C4 +38 cents")
            click("notes_original")
            assertEquals(listOf(NoteFix(80_000, null)), fixes)
            noteShows(this, "C4", "C4, played C4 +38 cents")
            click("notes_automatic")
            assertEquals(emptyList<NoteFix>(), fixes)
            // Back through the five steps.
            for (midi in listOf(listOf<Int?>(null), listOf(59), listOf(60), listOf(61), emptyList())) {
                val expected = midi.map { NoteFix(80_000, it) }
                click("tracks_undo")
                assertEquals(expected, fixes)
                assertEquals(FIRST_NOTE, state.selection)
                text("tracks_info", "${noteOf(expected)}, played C4 +38 cents")
            }
        }
    }

    /** The name of the first note with [fixes]. */
    private fun noteOf(fixes: List<NoteFix>): String = when (fixes.firstOrNull()?.midi) {
        59 -> "B3"
        61 -> "C\u266f4"
        else -> "C4"
    }

    @Test
    fun severalChosenNotesAreCountedAndMoveTogether() = onTheWindow { ui ->
        with(ui) {
            withThreeNotes(this)
            choose(this, FrameRange(0, 480_000))
            noteShows(this, "3 notes", "3 notes")
            click("notes_higher")
            assertEquals(listOf(61, 63, 65), fixes.map { it.midi })
            noteShows(this, "3 notes", "3 notes")
            click("notes_original")
            assertEquals(listOf(null, null, null), fixes.map { it.midi })
            click("notes_automatic")
            assertEquals(emptyList<NoteFix>(), fixes)
        }
    }

    /** The name of the chosen note comes before what an export says, and before "Few clear notes". */
    @Test
    fun theNoteIsNamedWithFewClearNotesAndAfterAnExport() = onTheWindow { ui ->
        with(ui) {
            withThreeNotes(this, clearSeconds = 1.0)
            text("tracks_info", "Few clear notes: chords cannot be tuned.")
            choose(this, FIRST_NOTE)
            text("tracks_info", "C4, played C4 +38 cents")
            app.tracking.turnedDownDb = 3.2f
            click("tracks_export")
            click("export_confirm")
            assertEquals("guitar_E2 edited", state.exportedAs)
            assertEquals(4, state.turnedDownDb)
            noteShows(this, "C4", "C4, played C4 +38 cents")
            click("tracks_unselect")
            text("tracks_info", "Few clear notes: chords cannot be tuned.")
        }
    }

    /** AC31. */
    @Test
    fun aNoteIsChosenAndCorrectedWithTheSpokenLabelsAlone() = onTheWindow { ui ->
        with(ui) {
            app.pitch.maps[current.recording.file] = pitchMap(midis = THREE_NOTES)
            onNodeWithContentDescription("Tools for guitar_E2").performClick()
            waitForIdle()
            onNodeWithContentDescription("Autotune of guitar_E2").performClick()
            waitForIdle()
            onNodeWithContentDescription("Notes, 0:10.00 long").performSemanticsAction(SemanticsActions.SetProgress) {
                it(1.5f)
            }
            waitForIdle()
            val actions = onNodeWithTag("notes").fetchSemanticsNode().config[SemanticsActions.CustomActions]
            runOnIdle { actions.single { it.label == "Choose the note here" }.action() }
            waitForIdle()
            onNodeWithContentDescription("One semitone higher").performClick()
            waitForIdle()
            assertEquals(listOf(NoteFix(80_000, 61)), fixes)
            onNodeWithContentDescription("One semitone lower").performClick()
            waitForIdle()
            assertEquals(listOf(NoteFix(80_000, 60)), fixes)
        }
    }

    @Test
    fun duringATakeOnlyDoneWorksForTheChosenNotes() = onTheWindow { ui ->
        with(ui) {
            withThreeNotes(this)
            choose(this, FIRST_NOTE)
            takeStarts()
            text("tracks_info", "Stop recording to edit.")
            disabled("notes_lower", "notes_higher", "notes_automatic", "notes_original", "tracks_unselect")
            enabled("autotune_done")
            click("autotune_done")
            gone("notes_lower")
        }
    }

    @Test
    fun thePanelHasTheSameHeightWithChosenNotes() {
        for (width in listOf(360, 480)) {
            onTheWindow(width, 800) { ui ->
                with(ui) {
                    fun height() = onNodeWithTag("tracks_panel").fetchSemanticsNode().size.height
                    val closed = height()
                    withThreeNotes(this)
                    choose(this, FIRST_NOTE)
                    assertEquals("$width dp", closed, height())
                }
            }
        }
    }

    private fun chosenReachedAt(width: Int, height: Int, fontScale: Float = 1f) =
        onTheWindow(width, height, fontScale = fontScale) { ui ->
            with(ui) {
                app.pitch.maps[current.recording.file] = pitchMap(midis = THREE_NOTES)
                onNodeWithTag("tracks_tools").performScrollTo()
                openAutotune()
                choose(this, FIRST_NOTE)
                for (tag in NOTE_CONTROLS) {
                    onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
                }
            }
        }

    @Test
    fun theControlsOfTheNotesAreReachedAt1000x640() = chosenReachedAt(1000, 640)

    @Test
    fun theControlsOfTheNotesAreReachedAt360x480() = chosenReachedAt(360, 480)

    @Test
    fun theControlsOfTheNotesAreReachedWithLargeText() = chosenReachedAt(360, 640, 1.5f)

    @Test
    fun theControlsOfTheNotesAreReachedWithLargeTextInLandscape() = chosenReachedAt(640, 360, 1.5f)
}

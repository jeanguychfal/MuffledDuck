package com.muffledduck.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.muffledduck.app.createRecordController
import com.muffledduck.app.fakes.FakePickedSound
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.mix.MixSound
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.settings.Settings
import com.muffledduck.app.settings.ThemeMode
import com.muffledduck.app.ui.edit.LocalPickSound
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val RATE = 48_000
private const val HINT = "Drag a sound to move it."
private const val STOP_FIRST = "Stop recording to edit."

/** The screens of the mix in the whole app, on the PC. The lanes are in [MixLanesTest]. */
@OptIn(ExperimentalTestApi::class)
class MixScreenTest {
    private val app = TestApp(Settings(theme = ThemeMode.Dark))

    /** The work of the engine waits while true. */
    private var held = false
    private val waiting = mutableListOf<Runnable>()

    private val engineThread = object : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            if (held) {
                waiting.add(block)
            } else {
                block.run()
            }
        }
    }

    private val record: RecordController = createRecordController(
        app.audio, app.recorder, app.folder, app.calls, app.player, FakeRecordingSharer(),
        CoroutineScope(Dispatchers.Unconfined), engineThread, postToMain = { it() },
        editEngine = app.editing, previewFile = app.preview,
        importEngine = app.importing, importCopies = app.importCopies, importDispatcher = Dispatchers.Unconfined,
        mixEngine = app.mixing,
    )
    private val mixer = record.mixer
    private val context = ToolContext(app.audio, app.store, record)

    private val keptOn = mutableListOf<Boolean>()

    private var width by mutableStateOf(1000)
    private var height by mutableStateOf(640)

    private val sounds: List<MixSound> get() = mixer.state.value.sounds

    private fun write(name: String, age: Int, durationMs: Long) {
        val file = File(app.folder, "$name.wav")
        FakeRecorderEngine.writeWav(file, durationMs)
        file.setLastModified(1_700_000_000_000 + age * 1000L)
    }

    private fun onTheApp(
        windowWidth: Int = 1000,
        windowHeight: Int = 640,
        tool: String = "edit",
        recordings: List<String> = listOf("voice", "drums", "sax solo", "guitar_E2"),
        block: DesktopComposeUiTest.() -> Unit,
    ) = runDesktopComposeUiTest(windowWidth, windowHeight) {
        width = windowWidth
        height = windowHeight
        recordings.forEachIndexed { age, name -> write(name, age, 8000) }
        record.start()
        app.player.durationMs = 60_000
        setContent {
            CompositionLocalProvider(LocalPickSound provides {}) {
                AppShell(
                    context, width, height, onRequestMicPermission = {}, initialToolId = tool,
                    onKeepScreenOn = { keptOn.add(it) },
                )
            }
        }
        waitForIdle()
        block()
    }

    private fun releaseTheEngine() {
        held = false
        while (waiting.isNotEmpty()) {
            waiting.removeAt(0).run()
        }
    }

    private fun DesktopComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    private fun DesktopComposeUiTest.gone(vararg tags: String) {
        for (tag in tags) {
            onNodeWithTag(tag).assertDoesNotExist()
        }
    }

    private fun DesktopComposeUiTest.enabled(vararg tags: String) {
        for (tag in tags) {
            onNodeWithTag(tag).assertIsEnabled()
        }
    }

    private fun DesktopComposeUiTest.disabled(vararg tags: String) {
        for (tag in tags) {
            onNodeWithTag(tag).assertIsNotEnabled()
        }
    }

    private fun DesktopComposeUiTest.text(tag: String, text: String) {
        onNodeWithTag(tag).assertTextEquals(text)
    }

    /** Opens the mix, from the first screen, with these sounds of [seconds] each. */
    private fun DesktopComposeUiTest.mixOf(vararg names: String, seconds: Int = 8) {
        click("mix_sounds")
        names.forEachIndexed { index, name ->
            if (index > 0) {
                onNodeWithTag("mix_add").performScrollTo()
                click("mix_add")
            }
            app.editing.numFrames = seconds.toLong() * RATE
            click("mix_add_$name")
        }
    }

    private fun lane(index: Int): String = "mix_lane_${sounds[index].id}"

    private fun DesktopComposeUiTest.takeStarts() {
        record.record()
        // After a playback, the recorder starts a moment later.
        waitUntil(timeoutMillis = 5000) { app.recorder.taking }
        app.recorder.hear(1000)
        record.pollOnce(0)
        waitForIdle()
    }

    /** With the clock stopped: [ms] go by, with the screen redrawn meanwhile, as a single advance would not. */
    private fun DesktopComposeUiTest.passes(ms: Int) {
        repeat(ms / 100) {
            mainClock.advanceTimeBy(100)
            waitForIdle()
        }
    }

    private val mixControls = arrayOf(
        "mix_back", "mix_save", "play_Mix", "mix_position", "mix_mute", "mix_remove", "mix_earlier", "mix_later", "mix_level",
        "mix_add",
    )

    // AC2, AC3

    @Test
    fun mixSoundsOpensTheListAndATapAddsASoundToTheLastLane() = onTheApp {
        click("mix_sounds")
        onNodeWithTag("mix_choose").assertIsDisplayed()
        onNodeWithTag("mix_back").assertIsDisplayed()
        onNodeWithTag("mix_add_sax solo").assertContentDescriptionEquals("Add sax solo, 0:08")
        text("mix_import_first", "To add another file, import it first.")
        gone("mix_save", "edit_home", "mix_info")
        app.editing.numFrames = 8L * RATE
        click("mix_add_guitar_E2")
        click("mix_add")
        click("mix_add_guitar_E2")
        assertEquals(listOf("guitar_E2", "guitar_E2"), sounds.map { it.recording.name })
        assertEquals(listOf(0L, 0L), sounds.map { it.startCs })
        assertEquals(listOf(0, 0), sounds.map { it.levelDb })
        onNodeWithTag(lane(1)).assertIsSelected()
        click("mix_add")
        click("mix_add_drums")
        click("mix_add")
        click("mix_add_voice")
        gone("mix_add")
        assertEquals(4, sounds.size)
    }

    @Test
    fun withAMixMixSoundsShowsItAndBackFromTheListReturnsToIt() = onTheApp {
        mixOf("guitar_E2")
        click("mix_add")
        onNodeWithTag("mix_back").assertIsDisplayed()
        onNodeWithTag("mix_choose").assertIsDisplayed()
        click("mix_back")
        onNodeWithTag("mix").assertIsDisplayed()
        click("mix_back")
        onNodeWithTag("edit_home").assertIsDisplayed()
        click("mix_sounds")
        onNodeWithTag("mix").assertIsDisplayed()
    }

    @Test
    fun backFromAnEmptyListGoesToTheFirstScreen() = onTheApp {
        mixOf("guitar_E2")
        click("mix_remove")
        onNodeWithTag("mix_choose").assertIsDisplayed()
        click("mix_back")
        onNodeWithTag("edit_home").assertIsDisplayed()
    }

    @Test
    fun withoutRecordingsTheListSaysSo() = onTheApp(recordings = emptyList()) {
        click("mix_sounds")
        onNodeWithTag("mix_list").assertIsDisplayed()
        onNodeWithTag("mix_list").performScrollToNode(hasText("No recordings yet."))
        click("mix_back")
        onNodeWithTag("edit_home").assertIsDisplayed()
    }

    // AC4

    @Test
    fun aRecordingThatCannotBeAddedSaysSo() = onTheApp {
        app.editing.canOpen = false
        click("mix_sounds")
        click("mix_add_drums")
        text("mix_info", "This recording cannot be added.")
        assertEquals(emptyList<MixSound>(), sounds)
        onNodeWithTag("mix_choose").assertIsDisplayed()
    }

    @Test
    fun theListIsDisabledWhileASoundIsAdded() = onTheApp {
        click("mix_sounds")
        held = true
        click("mix_add_drums")
        disabled("mix_add_drums", "mix_add_voice", "mix_back")
        releaseTheEngine()
        waitForIdle()
        onNodeWithTag("mix").assertIsDisplayed()
    }

    // AC5

    @Test
    fun theMixSurvivesBackAnotherTabAResizeAnImportAnEditAndATake() = onTheApp {
        mixOf("guitar_E2", "sax solo")
        mixer.moveTo(sounds[1].id, 150)
        mixer.setLevel(sounds[0].id, -6)
        mixer.setMuted(sounds[0].id, true)
        mixer.seekTo(2000)
        waitForIdle()
        val before = mixer.state.value
        fun check() {
            assertEquals(before.sounds, sounds)
            assertEquals(2000L, mixer.positionMs.value)
        }
        click("mix_back")
        click("nav_tuner")
        width = 360
        height = 480
        waitForIdle()
        click("nav_edit")
        click("mix_sounds")
        onNodeWithTag("mix_start").assertTextEquals("0:01.50")
        check()
        takeStarts()
        record.interrupt()
        waitForIdle()
        check()
        click("mix_back")
        click("edit_row_drums")
        click("editor_back")
        onNodeWithTag("edit_home").assertIsDisplayed()
        click("mix_sounds")
        check()
        click("mix_back")
        record.importer.start(FakePickedSound())
        waitForIdle()
        onNodeWithTag("editor").assertIsDisplayed()
        check()
    }

    // AC6

    @Test
    fun minusAndPlusMoveByOneHundredthOfTheChosenSound() = onTheApp {
        mixOf("guitar_E2", "sax solo")
        text("mix_name", "sax solo")
        click("mix_later")
        click("mix_later")
        click("mix_later")
        click("mix_earlier")
        assertEquals(listOf(0L, 2L), sounds.map { it.startCs })
        text("mix_start", "0:00.02")
        onNodeWithTag(lane(0)).performTouchInput {
            down(center)
            up()
        }
        waitForIdle()
        text("mix_name", "guitar_E2")
        text("mix_start", "0:00.00")
        click("mix_earlier")
        assertEquals("not before 0", listOf(0L, 2L), sounds.map { it.startCs })
    }

    @Test
    fun aButtonHeldDownRepeatsTenTimesASecondAndItsReleaseAddsNothing() = onTheApp {
        mixOf("guitar_E2")
        mainClock.autoAdvance = false
        onNodeWithTag("mix_later").performMouseInput {
            moveTo(center)
            press()
        }
        mainClock.advanceTimeBy(300)
        assertEquals("a short press moves nothing before the release", 0L, sounds[0].startCs)
        mainClock.advanceTimeBy(1100)
        val after = sounds[0].startCs
        assertTrue("$after steps", after in 8L..12L)
        mainClock.advanceTimeBy(1000)
        val more = sounds[0].startCs - after
        assertTrue("$more steps in a second", more in 9L..11L)
        onNodeWithTag("mix_later").performMouseInput { release() }
        mainClock.advanceTimeByFrame()
        val released = sounds[0].startCs
        mainClock.advanceTimeBy(1000)
        assertEquals(released, sounds[0].startCs)
        assertTrue(released - after - more <= 1)
        mainClock.autoAdvance = true
        click("mix_later")
        assertEquals(released + 1, sounds[0].startCs)
    }

    @Test
    fun aTakeThatStartsWhilePlusIsHeldStopsTheStepsAndTheReleaseAddsNone() = onTheApp {
        mixOf("guitar_E2")
        mainClock.autoAdvance = false
        onNodeWithTag("mix_later").performMouseInput {
            moveTo(center)
            press()
        }
        passes(1000)
        val before = sounds[0].startCs
        assertTrue("$before steps", before > 0)
        record.record()
        passes(1000)
        assertTrue(app.recorder.taking)
        assertEquals(before, sounds[0].startCs)
        onNodeWithTag("mix_later").performMouseInput { release() }
        passes(500)
        assertEquals(before, sounds[0].startCs)
        mainClock.autoAdvance = true
        app.recorder.hear(1000)
        record.pollOnce(0)
        record.stop()
        waitForIdle()
        assertEquals("nor after the take", before, sounds[0].startCs)
        click("mix_later")
        assertEquals(before + 1, sounds[0].startCs)
    }

    @Test
    fun aTakeThatStartsWhileTheLevelSliderIsHeldSetsNothing() = onTheApp {
        mixOf("guitar_E2")
        onNodeWithTag("mix_level").performMouseInput {
            moveTo(center)
            press()
            moveTo(centerRight)
        }
        waitForIdle()
        text("mix_level_value", "12 dB")
        takeStarts()
        text("mix_level_value", "0 dB")
        onNodeWithTag("mix_level").performMouseInput { release() }
        waitForIdle()
        assertEquals(0, sounds[0].levelDb)
        click("record_strip_stop")
        assertEquals(0, sounds[0].levelDb)
        text("mix_level_value", "0 dB")
    }

    @Test
    fun theLevelAndThePositionWorkAgainAfterASave() = onTheApp {
        mixOf("guitar_E2")
        click("mix_later")
        click("mix_save")
        text("mix_info", "Saved as Mix.")
        onNodeWithTag("mix_level").performMouseInput {
            moveTo(center)
            press()
            moveTo(centerRight)
            release()
        }
        waitForIdle()
        assertEquals(12, sounds[0].levelDb)
        enabled("mix_save")
        onNodeWithTag("mix_position").performSemanticsAction(SemanticsActions.SetProgress) { it(2000f) }
        waitForIdle()
        text("mix_time", "0:02.00 / 0:08.01")
    }

    @Test
    fun theStartRowFollowsTheDrag() = onTheApp {
        mixOf("guitar_E2")
        onNodeWithTag(lane(0)).performTouchInput {
            down(Offset(100f, 30f))
            moveTo(Offset(300f, 30f))
        }
        waitForIdle()
        assertEquals(0L, sounds[0].startCs)
        val shown = onNodeWithTag("mix_start").fetchSemanticsNode().config[SemanticsProperties.Text].single().text
        assertFalse(shown, shown == "0:00.00")
        onNodeWithTag(lane(0)).performTouchInput { up() }
        waitForIdle()
        text("mix_start", shown)
        assertTrue(sounds[0].startCs > 0)
    }

    // The level and Mute

    @Test
    fun theLevelChangesWhenTheMouseIsReleased() = onTheApp {
        mixOf("guitar_E2")
        text("mix_level_value", "0 dB")
        onNodeWithTag("mix_level").performMouseInput {
            moveTo(center)
            press()
            moveTo(centerRight)
        }
        waitForIdle()
        text("mix_level_value", "12 dB")
        assertEquals(0, sounds[0].levelDb)
        onNodeWithTag("mix_level").performMouseInput { release() }
        waitForIdle()
        assertEquals(12, sounds[0].levelDb)
        onNodeWithTag("mix_level").performSemanticsAction(SemanticsActions.SetProgress) { it(-3f) }
        waitForIdle()
        assertEquals(-3, sounds[0].levelDb)
        text("mix_level_value", "-3 dB")
        onNodeWithTag("mix_level").assertContentDescriptionEquals("Level of guitar_E2, -3 dB")
    }

    @Test
    fun muteSilencesASoundAndWithAllMutedNothingCanBePlayedOrSaved() = onTheApp {
        mixOf("guitar_E2")
        fun muted() = onNodeWithTag("mix_mute").fetchSemanticsNode().config[SemanticsProperties.ToggleableState]
        assertEquals(ToggleableState.Off, muted())
        click("mix_mute")
        assertTrue(sounds[0].muted)
        assertEquals(ToggleableState.On, muted())
        disabled("play_Mix", "mix_save", "mix_position")
        enabled("mix_later")
        click("mix_mute")
        assertFalse(sounds[0].muted)
        enabled("play_Mix", "mix_save", "mix_position")
    }

    // AC29

    @Test
    fun everyControlOfTheMixHasItsLabel() = onTheApp {
        mixOf("guitar_E2")
        onNodeWithTag("mix_remove", useUnmergedTree = false).assertContentDescriptionEquals("Remove guitar_E2 from the mix")
        onNodeWithTag("mix_earlier").assertContentDescriptionEquals("Start earlier")
        onNodeWithTag("mix_later").assertContentDescriptionEquals("Start later")
        onNodeWithTag("play_Mix").assertContentDescriptionEquals("Play Mix")
        onNodeWithTag("mix_position").assertContentDescriptionEquals("Position")
        click("play_Mix")
        onNodeWithTag("play_Mix").assertContentDescriptionEquals("Pause Mix")
        click("play_Mix")
        onNodeWithTag("mix_back").assertContentDescriptionEquals("Back to the recordings")
        click("mix_add")
        onNodeWithTag("mix_back").assertContentDescriptionEquals("Back to the mix")
    }

    // Playback

    @Test
    fun playAndTheSliderOfThePosition() = onTheApp {
        mixOf("guitar_E2")
        text("mix_time", "0:00.00 / 0:08.00")
        onNodeWithTag("mix_position").performSemanticsAction(SemanticsActions.SetProgress) { it(2000f) }
        waitForIdle()
        text("mix_time", "0:02.00 / 0:08.00")
        click("play_Mix")
        assertTrue(app.player.playing)
        assertEquals(2000L, app.player.positionMs)
        click("play_Mix")
        assertFalse(app.player.playing)
    }

    // AC16

    @Test
    fun leavingTheTabPausesTheMix() = onTheApp {
        mixOf("guitar_E2")
        click("play_Mix")
        assertTrue(app.player.playing)
        click("nav_tuner")
        assertFalse(app.player.playing)
        assertFalse(mixer.state.value.playing)
        click("nav_edit")
        onNodeWithTag("mix").assertIsDisplayed()
        assertFalse("it never restarts by itself", app.player.playing)
    }

    @Test
    fun leavingTheTabGivesUpAPreparation() = onTheApp {
        mixOf("guitar_E2")
        held = true
        click("play_Mix")
        assertTrue(mixer.state.value.playing)
        click("nav_tuner")
        assertFalse(mixer.state.value.playing)
        releaseTheEngine()
        waitForIdle()
        assertFalse(app.player.playing)
        assertEquals(0, app.player.opens)
    }

    // The screen stays on from the tap on play, while the mix is written too.

    @Test
    fun theScreenStaysOnFromPlayThroughThePreparationUntilAPause() = onTheApp {
        mixOf("guitar_E2")
        assertEquals(listOf(false), keptOn)
        held = true
        click("play_Mix")
        assertFalse("still being written", app.player.playing)
        assertEquals(listOf(false, true), keptOn)
        releaseTheEngine()
        waitForIdle()
        assertTrue(app.player.playing)
        assertEquals("on all along", listOf(false, true), keptOn)
        click("play_Mix")
        assertEquals(listOf(false, true, false), keptOn)
    }

    @Test
    fun theScreenIsNoLongerKeptOnWhenTheMixEnds() = onTheApp {
        mixOf("guitar_E2")
        click("play_Mix")
        assertEquals(listOf(false, true), keptOn)
        runOnIdle { app.player.callbacks.last().invoke(false) }
        waitForIdle()
        assertFalse(mixer.state.value.playing)
        assertEquals(listOf(false, true, false), keptOn)
    }

    // The second line, AC18

    @Test
    fun theSecondLineShowsOneThingTheFirstThatApplies() = onTheApp {
        app.mixing.turnedDownDb = 3.2f
        mixOf("guitar_E2")
        text("mix_info", HINT)
        click("play_Mix")
        text("mix_info", "Too loud together: the whole mix is turned down by 4 dB.")
        click("mix_save")
        text("mix_info", "Saved as Mix. Too loud together: the whole mix is turned down by 4 dB.")
        disabled("mix_save")
        onNodeWithTag(lane(0)).performTouchInput {
            down(center)
            up()
        }
        click("play_Mix")
        click("play_Mix")
        disabled("mix_save")
        click("mix_later")
        enabled("mix_save")
        text("mix_info", HINT)
        app.mixing.turnedDownDb = 0f
        app.mixing.writeSucceeds = false
        click("mix_save")
        text("mix_info", "Could not be saved. Check the free space.")
        enabled("mix_save")
        click("play_Mix")
        text("mix_info", "Cannot be played now.")
        takeStarts()
        text("mix_info", STOP_FIRST)
        record.interrupt()
        waitForIdle()
        app.mixing.writeSucceeds = true
        File(app.folder, "guitar_E2.wav").delete()
        click("mix_save")
        text("mix_info", "guitar_E2 can no longer be read. Remove it from the mix.")
    }

    @Test
    fun duringASaveEverythingIsDisabled() = onTheApp {
        mixOf("guitar_E2")
        held = true
        click("mix_save")
        onNodeWithTag("mix_save").assertTextEquals("Saving…")
        disabled(*mixControls)
        onNodeWithTag(lane(0)).assertIsNotEnabled()
        releaseTheEngine()
        waitForIdle()
        onNodeWithTag("mix_save").assertTextEquals("Save")
        text("mix_info", "Saved as Mix.")
        assertEquals("Mix", record.recordings.value!!.first().name)
        enabled("mix_back", "play_Mix", "mix_mute", "mix_add")
    }

    // AC21

    @Test
    fun duringATakeNothingWorksInTheMix() = onTheApp {
        mixOf("guitar_E2")
        takeStarts()
        text("mix_info", STOP_FIRST)
        disabled(*mixControls)
        onNodeWithTag(lane(0)).assertIsNotEnabled()
        onNodeWithTag("record_strip").assertIsDisplayed()
        click("record_strip_stop")
        enabled(*mixControls)
    }

    @Test
    fun duringATakeTheListIsDisabled() = onTheApp {
        click("mix_sounds")
        takeStarts()
        text("mix_info", STOP_FIRST)
        disabled("mix_add_drums", "mix_back")
    }

    @Test
    fun recordDuringASaveGivesTheMixAndTheTake() = onTheApp {
        mixOf("guitar_E2")
        held = true
        click("mix_save")
        record.record()
        releaseTheEngine()
        waitForIdle()
        app.recorder.hear(1000)
        record.pollOnce(0)
        record.stop()
        waitForIdle()
        assertEquals(6, record.recordings.value!!.size)
        assertTrue(record.recordings.value!!.any { it.name == "Mix" })
    }

    // AC22

    @Test
    fun theMenuOfARecordingInTheMixCannotRenameOrDeleteItAndSaysWhy() = onTheApp(tool = "record") {
        click("menu_guitar_E2")
        enabled("menu_rename", "menu_delete")
        gone("menu_open_note")
        // The menu follows, while it is open.
        app.editing.numFrames = 8L * RATE
        mixer.show()
        mixer.add(record.recordings.value!!.first { it.name == "guitar_E2" })
        waitForIdle()
        text("menu_open_note", "Used in the mix")
        disabled("menu_rename", "menu_delete")
        enabled("menu_edit", "menu_share")
        mixer.remove(sounds[0].id)
        waitForIdle()
        gone("menu_open_note")
        enabled("menu_rename", "menu_delete")
    }

    @Test
    fun aRecordingInTheMixAndOpenInTheEditorSaysThatItIsOpen() = onTheApp {
        mixOf("guitar_E2")
        click("nav_record")
        click("menu_guitar_E2")
        click("menu_edit")
        click("nav_record")
        click("menu_guitar_E2")
        text("menu_open_note", "Open in the Edit tab")
        disabled("menu_rename", "menu_delete")
    }

    @Test
    fun editIsDisabledInTheMenuWhileTheMixIsSaved() = onTheApp {
        mixOf("guitar_E2")
        held = true
        click("mix_save")
        click("nav_record")
        click("menu_drums")
        disabled("menu_edit")
        releaseTheEngine()
        waitForIdle()
        enabled("menu_edit")
    }

    // AC23

    @Test
    fun editFromTheMenuOpensTheEditorAndAfterItTheFirstScreenWithTheMixIntact() = onTheApp {
        mixOf("guitar_E2")
        mixer.moveTo(sounds[0].id, 100)
        click("nav_record")
        click("menu_drums")
        click("menu_edit")
        onNodeWithTag("editor").assertIsDisplayed()
        click("play_drums")
        click("editor_back")
        onNodeWithTag("edit_home").assertIsDisplayed()
        click("mix_sounds")
        text("mix_start", "0:01.00")
        click("play_Mix")
        assertEquals("mix.wav", app.player.file?.name)
        assertTrue(app.player.playing)
    }

    // AC28

    private fun allReachedAt(windowWidth: Int, windowHeight: Int) = onTheApp(windowWidth, windowHeight) {
        mixOf("guitar_E2", "sax solo", "drums")
        for (tag in listOf("mix_back", "mix_save", "play_Mix", "mix_position")) {
            onNodeWithTag(tag).assertIsDisplayed()
        }
        val scrolled = listOf(
            "mix_info", lane(0), lane(2), "mix_add", "mix_name", "mix_mute", "mix_remove", "mix_earlier", "mix_later",
            "mix_level",
        )
        for (tag in scrolled) {
            onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
        }
        onNodeWithTag("mix_add").performScrollTo()
        click("mix_add")
        onNodeWithTag("mix_add_voice").assertIsDisplayed()
        onNodeWithTag("mix_import_first").assertIsDisplayed()
    }

    @Test
    fun allControlsAreReachedInTheWindowAsItStarts() = allReachedAt(1000, 640)

    @Test
    fun allControlsAreReachedInTheSmallestWindow() = allReachedAt(360, 480)

    @Test
    fun inALowLandscapeWindowSaveStaysWhileTheRowsScroll() = onTheApp(640, 250) {
        mixOf("guitar_E2")
        fun assertStays() {
            for (tag in listOf("mix_save", "mix_back", "play_Mix")) {
                onNodeWithTag(tag).assertIsDisplayed()
                val node = onNodeWithTag(tag).fetchSemanticsNode()
                assertEquals("$tag is cut off", node.size.height.toFloat(), node.boundsInRoot.height, 1f)
            }
        }
        onNodeWithTag("layout_landscape").assertExists()
        assertStays()
        val top = onNodeWithTag("mix_save").getBoundsInRoot().top
        onNodeWithTag("mix_level").performScrollTo().assertIsDisplayed()
        waitForIdle()
        assertStays()
        assertEquals(top, onNodeWithTag("mix_save").getBoundsInRoot().top)
    }

    // Pictures

    /** Printed as in ScreensTest, to be looked at in the log. */
    private fun DesktopComposeUiTest.print(name: String) {
        waitForIdle()
        val bytes = ByteArrayOutputStream()
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", bytes)
        println("SCREENSHOT mix_$name ${Base64.getEncoder().encodeToString(bytes.toByteArray())}")
    }

    private fun picturesAt(windowWidth: Int, windowHeight: Int) = onTheApp(windowWidth, windowHeight) {
        val size = "${windowWidth}x$windowHeight"
        print("first_screen_$size")
        click("mix_sounds")
        print("list_$size")
        click("mix_back")
        mixOf("guitar_E2")
        print("one_$size")
        for (name in listOf("sax solo", "drums", "voice")) {
            onNodeWithTag("mix_add").performScrollTo()
            click("mix_add")
            app.editing.numFrames = 4L * RATE
            click("mix_add_$name")
        }
        mixer.moveTo(sounds[1].id, 400)
        mixer.moveTo(sounds[2].id, 250)
        mixer.moveTo(sounds[3].id, 900)
        mixer.setMuted(sounds[2].id, true)
        mixer.setLevel(sounds[1].id, -3)
        mixer.select(sounds[1].id)
        app.mixing.turnedDownDb = 4f
        mixer.seekTo(3000)
        click("play_Mix")
        print("four_playing_too_loud_$size")
        click("play_Mix")
        takeStarts()
        print("take_$size")
    }

    @Test
    fun picturesInTheWindowAsItStarts() = picturesAt(1000, 640)

    @Test
    fun picturesInTheSmallestWindow() = picturesAt(360, 480)
}

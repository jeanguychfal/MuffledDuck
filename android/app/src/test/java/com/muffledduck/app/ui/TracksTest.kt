package com.muffledduck.app.ui

import android.app.Application
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.muffledduck.app.createRecordController
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.fakes.FakeBeatEngine
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.fakes.beatLines
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.tracks.TICKS_PER_SECOND
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.ui.edit.EditTool
import com.muffledduck.app.ui.tracks.TracksScreen
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

private const val RATE = 48_000L

/** 10 s. */
private const val FRAMES = 480_000L

/** The Edit tab as the window of the tracks: what task 14 will make of it, without the first screen. */
internal val TRACKS_TOOLS: List<Tool> = ToolRegistry.tools.map { tool ->
    if (tool.id == EditTool.id) {
        Tool(
            tool.id, tool.title, tool.icon, tool.needs, tool.hasSettingsSheet,
            portrait = { TracksScreen(it, landscape = false) },
            landscape = { TracksScreen(it, landscape = true) },
        )
    } else {
        tool
    }
}

/** What of the window needs Android: the back button, a rotation, and a touch that the system takes away. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = RecordToolTest.SMALL_PORTRAIT)
class TracksTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app = TestApp()
    private val beats = FakeBeatEngine()

    private fun recordOn(engineThread: TestCoroutineScheduler?): RecordController = createRecordController(
        app.audio, app.recorder, app.folder, app.calls, app.player, FakeRecordingSharer(),
        CoroutineScope(Dispatchers.Unconfined),
        if (engineThread == null) Dispatchers.Unconfined else StandardTestDispatcher(engineThread),
        postToMain = { it() }, previewFile = app.preview, trackEngine = app.tracking, beatEngine = beats,
        // Where the beats are searched.
        importDispatcher = beatThread?.let { StandardTestDispatcher(it) } ?: Dispatchers.Unconfined,
    )

    private var held: TestCoroutineScheduler? = null
    private var beatThread: TestCoroutineScheduler? = null
    private val record by lazy { recordOn(held) }
    private val tracks get() = record.tracks
    private val state get() = tracks.state.value

    private fun recording(name: String) = record.recordings.value!!.single { it.name == name }

    private fun add() {
        listOf("guitar_E2", "sax solo", "drums").forEachIndexed { age, name ->
            val file = File(app.folder, "$name.wav")
            FakeRecorderEngine.writeWav(file, 10_000)
            file.setLastModified(1_700_000_000_000L - age * 100_000L)
        }
        record.start()
        held?.runCurrent()
    }

    private fun content() {
        compose.setContent {
            MuffledDuckApp(
                ToolContext(app.audio, app.store, record), onRequestMicPermission = {}, initialToolId = "edit",
                tools = TRACKS_TOOLS,
            )
        }
        compose.waitForIdle()
    }

    private fun ui(work: () -> Unit) {
        compose.runOnUiThread(work)
        compose.waitForIdle()
    }

    private fun show(vararg others: String) {
        add()
        content()
        ui { tracks.open(recording("guitar_E2")) }
        held?.runCurrent()
        compose.waitForIdle()
        if (others.isNotEmpty()) {
            addTracks(*others)
        }
    }

    private fun addTracks(vararg names: String) {
        ui {
            tracks.openPicker()
            names.forEach { tracks.toggle(recording(it)) }
            tracks.addPicked()
        }
        held?.runCurrent()
        compose.waitForIdle()
    }

    private fun click(tag: String) {
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
    }

    private fun back() = ui { compose.activity.onBackPressedDispatcher.onBackPressed() }

    /** A question is a window of its own, which gets the button. */
    private fun backInTheDialog() =
        ui { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }

    private fun backIsTaken(): Boolean =
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.hasEnabledCallbacks() }

    // The back button (AC15).

    @Test
    fun backClosesATrackWithNothingToLose() {
        show()
        assertTrue(backIsTaken())
        back()
        compose.onNodeWithTag("question_leave").assertDoesNotExist()
        assertEquals(TracksState(), state)
        assertFalse(backIsTaken())
    }

    @Test
    fun backAsksWhenSomethingWouldBeLost() {
        show("sax solo")
        back()
        compose.onNodeWithTag("question_leave").assertIsDisplayed()
        click("question_cancel")
        assertEquals(2, state.tracks.size)
        back()
        click("question_close")
        assertEquals(TracksState(), state)
    }

    /** 008: the back button does what Done does. */
    @Test
    fun backClosesTheRepeatToolAndKeepsTheCopies() {
        show()
        click("tracks_tools")
        click("tools_repeat")
        compose.onNodeWithTag("repeat_done").assertIsDisplayed()
        back()
        compose.onNodeWithTag("repeat_done").assertDoesNotExist()
        compose.onNodeWithTag("question_leave").assertDoesNotExist()
        assertEquals(1, state.tracks.single().edits.size)
        assertNull(state.selection)
        back()
        compose.onNodeWithTag("question_leave").assertIsDisplayed()
    }

    @Test
    fun backWithTheQuestionOpenClosesTheQuestionOnly() {
        show("sax solo")
        back()
        backInTheDialog()
        compose.onNodeWithTag("question_leave").assertDoesNotExist()
        assertEquals(2, state.tracks.size)
    }

    @Test
    fun backOnAnotherTabIsNotTakenByTheWindow() {
        show()
        click("nav_tuner")
        assertFalse(backIsTaken())
        assertEquals(1, state.tracks.size)
    }

    @Test
    fun backWhileExportingDoesNothing() {
        held = TestCoroutineScheduler()
        show()
        ui { tracks.export("Evening", false) }
        assertTrue(state.exporting)
        back()
        assertEquals(1, state.tracks.size)
        compose.onNodeWithTag("tracks_back").assertIsNotEnabled()
        compose.onNodeWithTag("tracks_export").assertTextEquals("Exporting…")
    }

    @Test
    fun backWhileTheRecordingIsOpenedClosesTheWindow() {
        held = TestCoroutineScheduler()
        add()
        content()
        ui { tracks.open(recording("guitar_E2")) }
        compose.onNodeWithTag("tracks_info").assertTextEquals("Opening…")
        back()
        held!!.runCurrent()
        compose.waitForIdle()
        assertEquals(TracksState(), state)
    }

    @Test
    fun backFromThePickerClosesThePickerOnly() {
        show()
        click("tracks_add")
        click("pick_sax solo")
        back()
        compose.onNodeWithTag("picker").assertDoesNotExist()
        assertEquals(1, state.tracks.size)
    }

    @Test
    fun duringATakeBackClosesThePickerAndNothingElse() {
        show("sax solo")
        click("tracks_add")
        ui { record.record() }
        back()
        compose.onNodeWithTag("picker").assertDoesNotExist()
        back()
        compose.onNodeWithTag("question_leave").assertDoesNotExist()
        compose.onNodeWithTag("tracks_info").assertTextEquals("Stop recording to edit.")
        assertEquals(2, state.tracks.size)
        assertFalse(compose.activity.isFinishing)
    }

    // Recreation, as at a rotation. The second time, into the other layout.

    private fun rotations(prepare: () -> Unit, check: () -> Unit) {
        add()
        var landscape = false
        var turn = false
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            DisposableEffect(Unit) {
                onDispose {
                    if (turn) {
                        landscape = true
                    }
                }
            }
            val configuration = Configuration(LocalConfiguration.current)
            if (landscape) {
                configuration.screenWidthDp = 891
                configuration.screenHeightDp = 411
            }
            CompositionLocalProvider(LocalConfiguration provides configuration) {
                MuffledDuckApp(
                    ToolContext(app.audio, app.store, record), onRequestMicPermission = {}, initialToolId = "edit",
                    tools = TRACKS_TOOLS,
                )
            }
        }
        compose.waitForIdle()
        ui { tracks.open(recording("guitar_E2")) }
        addTracks("sax solo")
        prepare()
        val before = state
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        compose.onNodeWithTag("layout_portrait").assertExists()
        check()
        turn = true
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        compose.onNodeWithTag("layout_landscape").assertExists()
        check()
        assertEquals(before, state)
    }

    @Test
    fun aRotationKeepsTheWindowAndItsQuestion() = rotations(
        prepare = { click("tracks_back") },
        check = { compose.onNodeWithTag("question_leave").assertIsDisplayed() },
    )

    @Test
    fun aRotationKeepsTheQuestionOfAnotherSound() = rotations(
        prepare = { ui { tracks.open(recording("drums")) } },
        check = { compose.onNodeWithTag("question_add").assertIsDisplayed() },
    )

    @Test
    fun aRotationKeepsThePickerAndItsTicks() = rotations(
        prepare = {
            click("tracks_add")
            click("pick_drums")
        },
        check = { compose.onNodeWithTag("pick_drums").assertIsOn() },
    )

    // Under Robolectric, a dialog with a text field never becomes idle on a wider screen (RecordingDialogsTest).
    @Test
    @Config(qualifiers = RecordingDialogsTest.NARROW)
    fun aRotationKeepsTheNameBeingTypedForAnExport() = rotations(
        prepare = {
            click("tracks_export")
            compose.onNodeWithTag("export_name").performTextReplacement("Evening")
            compose.waitForIdle()
        },
        check = { compose.onNodeWithTag("export_name").assertTextContains("Evening") },
    )

    // Under Robolectric, a dialog with a text field never becomes idle on a wider screen (RecordingDialogsTest).
    @Test
    @Config(qualifiers = RecordingDialogsTest.NARROW)
    fun aRotationKeepsTheTimeBeingTyped() = rotations(
        prepare = {
            click("tracks_start")
            compose.onNodeWithTag("time_field").performTextReplacement("12.5")
            compose.waitForIdle()
        },
        check = { compose.onNodeWithTag("time_field").assertTextContains("12.5") },
    )

    // Android ends the app with a dialog open: what was asked for is saved with the screen, the tracks are not.

    private fun leftOver(button: String, dialog: String) {
        add()
        var ends = false
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            DisposableEffect(Unit) {
                onDispose {
                    if (ends) {
                        ends = false
                        tracks.leave()
                    }
                }
            }
            MuffledDuckApp(ToolContext(app.audio, app.store, record), onRequestMicPermission = {}, initialToolId = "edit")
        }
        compose.waitForIdle()
        ui { record.edit(recording("guitar_E2")) }
        click(button)
        ends = true
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        compose.onNodeWithTag("edit_list").assertIsDisplayed()
        ui { record.edit(recording("guitar_E2")) }
        compose.onNodeWithTag("tracks_export").assertIsDisplayed()
        compose.onNodeWithTag(dialog).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = RecordingDialogsTest.NARROW)
    fun theExportDialogOfAnAppThatWasEndedDoesNotComeBack() = leftOver("tracks_export", "export_dialog")

    @Test
    @Config(qualifiers = RecordingDialogsTest.NARROW)
    fun theTimeDialogOfAnAppThatWasEndedDoesNotComeBack() = leftOver("tracks_start", "time_dialog")

    /**
     * Android ends the app with [dialog] open and [typed] in its field: the tracks are gone, what the screen saved is
     * not. The app that starts again has a controller of its own. Then another sound is opened, and the dialog asked for.
     */
    private fun typedBeforeTheEnd(button: String, dialog: String, field: String, typed: String) {
        add()
        var running = record
        var ends = false
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            DisposableEffect(Unit) {
                onDispose {
                    if (ends) {
                        ends = false
                        running.tracks.leave()
                        running = recordOn(null)
                        running.start()
                    }
                }
            }
            MuffledDuckApp(ToolContext(app.audio, app.store, running), onRequestMicPermission = {}, initialToolId = "edit")
        }
        compose.waitForIdle()
        ui { running.edit(running.recordings.value!!.single { it.name == "guitar_E2" }) }
        click(button)
        compose.onNodeWithTag(field).performTextReplacement(typed)
        compose.waitForIdle()
        ends = true
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        ui { running.edit(running.recordings.value!!.single { it.name == "sax solo" }) }
        compose.onNodeWithTag(dialog).assertDoesNotExist()
        click(button)
        compose.onNodeWithTag(dialog).assertExists()
    }

    @Test
    @Config(qualifiers = RecordingDialogsTest.NARROW)
    fun theNameTypedForAnExportDoesNotComeBackForAnotherSound() {
        typedBeforeTheEnd("tracks_export", "export_dialog", "export_name", "Evening")
        compose.onNodeWithTag("export_name").assertTextContains("sax solo edited")
    }

    @Test
    @Config(qualifiers = RecordingDialogsTest.NARROW)
    fun theTimeTypedForATrackDoesNotComeBackForAnotherSound() {
        typedBeforeTheEnd("tracks_start", "time_dialog", "time_field", "12.5")
        compose.onNodeWithTag("time_field").assertTextContains("0:00.00")
    }

    // A touch that the system takes away, as its back gesture does.

    private fun TouchInjectionScope.at(frame: Long): Offset {
        val margin = 24.dp.toPx()
        return Offset(margin + frame * (width - 2 * margin) / FRAMES, height / 2f)
    }

    private fun touch(tag: String = "waveform", gesture: TouchInjectionScope.() -> Unit) {
        compose.onNodeWithTag(tag).performTouchInput(gesture)
        compose.waitForIdle()
    }

    @Test
    fun aCancelledDragPutsBackTheSelectionAndTheCursor() {
        show()
        ui { tracks.tap(TICKS_PER_SECOND.toLong()) }
        touch {
            down(at(2 * RATE))
            moveTo(at(5 * RATE))
        }
        assertNotNull(state.selection)
        touch { cancel() }
        assertNull(state.selection)
        assertEquals(TICKS_PER_SECOND.toLong(), tracks.cursor.value)

        ui { tracks.select(FrameRange(2 * RATE, 5 * RATE)) }
        touch {
            down(at(6 * RATE))
            moveTo(at(9 * RATE))
        }
        assertTrue(state.selection!!.first > 5 * RATE)
        touch { cancel() }
        assertEquals(FrameRange(2 * RATE, 5 * RATE), state.selection)
    }

    @Test
    fun aCancelledTouchIsNotATap() {
        show()
        ui { tracks.select(FrameRange(2 * RATE, 5 * RATE)) }
        touch {
            down(at(7 * RATE))
            cancel()
        }
        assertEquals(FrameRange(2 * RATE, 5 * RATE), state.selection)
        assertEquals(2L * TICKS_PER_SECOND, tracks.cursor.value)
    }

    /** 008, AC37. The screen tests of the PC cannot take a touch away. */
    @Test
    fun aCancelledDragOfTheTempoSetsNothingAndAFinishedOneDoes() {
        show()
        ui { tracks.openTempo() }
        touch {
            down(at(5 * RATE))
            moveTo(at(8 * RATE))
        }
        compose.onNodeWithTag("tempo_value").assertTextEquals("70%")
        touch { cancel() }
        compose.onNodeWithTag("tempo_value").assertTextEquals("100%")
        assertEquals(10_000, state.current!!.tempo)
        assertFalse(state.undoable)
        touch {
            down(at(5 * RATE))
            moveTo(at(4 * RATE))
            up()
        }
        assertEquals(12_500.0, state.current!!.tempo.toDouble(), 100.0)
        assertNull(state.selection)
    }

    /** 008, AC49: the same with a beat line under the finger. */
    @Test
    fun aCancelledDragOfABeatLineSetsNothing() {
        show("sax solo")
        for (name in listOf("guitar_E2", "sax solo")) {
            beats.lines[recording(name).file] = beatLines(60f)
        }
        ui {
            val (guitar, sax) = state.tracks.map { it.id }
            tracks.moveTo(guitar, 0)
            tracks.moveTo(sax, 0)
            tracks.choose(sax)
            // A line each second, 39 dp apart.
            tracks.show(FrameRange(0, 8L * TICKS_PER_SECOND))
            tracks.openTempo()
            tracks.match()
        }
        val before = state.tracks
        val steps = state.undoable
        fun TouchInjectionScope.second(at: Float): Offset {
            val margin = 24.dp.toPx()
            return Offset(margin + at / 8 * (width - 2 * margin), height / 2f)
        }
        // 0.2 s from the line of 5 s, which goes to 6.5 s.
        touch {
            down(second(5.2f))
            moveTo(second(6.7f))
        }
        compose.onNodeWithTag("tempo_value").assertTextEquals("76.92%")
        touch { cancel() }
        compose.onNodeWithTag("tempo_value").assertTextEquals("100%")
        assertEquals(before, state.tracks)
        assertEquals(steps, state.undoable)
    }

    /** 008, AC51: the phone's back gives the search for the beats up, as Done does. */
    @Test
    fun backDuringTheSearchForBeatsChangesNothing() {
        val thread = TestCoroutineScheduler()
        beatThread = thread
        show("sax solo")
        // A match of these two would change a tempo.
        beats.lines[recording("guitar_E2").file] = beatLines(100f)
        beats.lines[recording("sax solo").file] = beatLines(96f)
        ui { tracks.openTempo() }
        ui { tracks.match() }
        assertNotNull(state.match?.percent)
        val before = state.tracks
        back()
        assertNull(state.tool)
        thread.runCurrent()
        compose.waitForIdle()
        assertNull(state.match?.percent)
        assertNull(state.match?.said)
        assertEquals(before, state.tracks)
    }

    @Test
    fun aCancelledTouchOnTheNavigatorLeavesTheView() {
        show()
        ui { tracks.show(FrameRange(0, 2L * TICKS_PER_SECOND)) }
        val view = state.view
        touch("navigator") {
            down(centerRight)
            cancel()
        }
        assertEquals(view, state.view)
    }

    // Without dragging, and what a finger needs (AC32).

    @Test
    fun aLaneIsAlsoASliderAndEveryControlIsAtLeast48DpToTouch() {
        show()
        val lane = "lane_${state.tracks[0].id}"
        compose.onNodeWithTag(lane).assertContentDescriptionEquals("guitar_E2, starts at 0:00.00, 0:10.00 long")
        compose.onNodeWithTag(lane).assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag(lane).performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        compose.waitForIdle()
        assertEquals(TICKS_PER_SECOND.toLong(), state.tracks[0].start)
        val range = compose.onNodeWithTag(lane).fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        assertTrue(range.current > 0f)
        val controls = listOf(
            "tracks_back", "tracks_add", "tracks_undo", "tracks_export", "zoom_in", "zoom_out", "play_guitar_E2",
            "tracks_start_minus", "tracks_start", "tracks_start_plus", "tracks_start_here", "tracks_mute",
            "tracks_remove", "tracks_tools",
        )
        for (tag in controls) {
            compose.onNodeWithTag(tag).assertTouchHeightIsEqualTo(48.dp)
        }
    }
}

package com.muffledduck.app.ui

import android.app.Application
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.muffledduck.app.createRecordController
import com.muffledduck.app.edit.EditKind
import com.muffledduck.app.edit.EditPhase
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.record.RecordController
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

/** 10 s at 48 kHz. */
private const val FRAMES = 480_000L

/** What of the editor needs Android: the back button, a rotation, and a touch that the system takes away. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = AppShellTest.PORTRAIT)
class EditorTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app = TestApp()
    private val editor = app.record.editor
    private val state get() = editor.state.value!!

    private fun add() {
        FakeRecorderEngine.writeWav(File(app.folder, "take.wav"), 10_000)
        app.record.start()
    }

    private fun click(tag: String) {
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
    }

    private fun edit() {
        click("menu_take")
        click("menu_edit")
    }

    private fun show(record: RecordController = app.record) {
        add()
        record.start()
        compose.setContent {
            MuffledDuckApp(ToolContext(app.audio, app.store, record), onRequestMicPermission = {}, initialToolId = "record")
        }
        compose.waitForIdle()
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun backIsTaken(): Boolean = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.hasEnabledCallbacks() }

    /** A controller whose engine works only when [engineThread] is run. */
    private fun heldRecord(engineThread: TestCoroutineScheduler): RecordController = createRecordController(
        app.audio, app.recorder, app.folder, app.calls, app.player, FakeRecordingSharer(),
        CoroutineScope(Dispatchers.Unconfined), StandardTestDispatcher(engineThread), postToMain = { it() },
        editEngine = app.editing, previewFile = app.preview,
    )

    private fun makeAnEdit() {
        compose.runOnUiThread { editor.select(FrameRange(96_000, 240_000)) }
        compose.waitForIdle()
        click("edit_fade_in")
    }

    @Test
    fun editInTheMenuOpensTheEditor() {
        show()
        edit()
        compose.onNodeWithTag("editor").assertIsDisplayed()
        compose.onNodeWithTag("tool_edit").assertIsDisplayed()
        compose.onNodeWithTag("waveform").assertIsDisplayed()
        compose.onNodeWithTag("recording_list").assertDoesNotExist()
    }

    // The back button.

    @Test
    fun backWithoutEditsReturnsToTheList() {
        show()
        assertFalse(backIsTaken())
        edit()
        back()
        compose.onNodeWithTag("edit_list").assertIsDisplayed()
        assertNull(editor.state.value)
        assertFalse(backIsTaken())
    }

    @Test
    fun backWithEditsAsks() {
        show()
        edit()
        makeAnEdit()
        back()
        compose.onNodeWithText("Discard the changes to take?").assertIsDisplayed()
        click("discard_cancel")
        compose.onNodeWithTag("discard_dialog").assertDoesNotExist()
        assertEquals(1, state.edits)
        back()
        click("discard_confirm")
        compose.onNodeWithTag("edit_list").assertIsDisplayed()
        assertNull(editor.state.value)
    }

    @Test
    fun backOnAnotherTabIsNotTakenByTheEditor() {
        show()
        edit()
        assertTrue(backIsTaken())
        click("nav_tuner")
        assertFalse(backIsTaken())
        assertNotNull(editor.state.value)
    }

    @Test
    fun backWhileSavingDoesNothing() {
        val engineThread = TestCoroutineScheduler()
        val record = heldRecord(engineThread)
        show(record)
        engineThread.runCurrent()
        compose.waitForIdle()
        edit()
        engineThread.runCurrent()
        compose.runOnUiThread { record.editor.select(FrameRange(96_000, 240_000)) }
        compose.runOnUiThread { record.editor.apply(EditKind.Cut) }
        engineThread.runCurrent()
        compose.runOnUiThread { record.editor.save() }
        compose.waitForIdle()
        back()
        compose.onNodeWithTag("discard_dialog").assertDoesNotExist()
        compose.onNodeWithTag("editor").assertIsDisplayed()
        assertEquals(EditPhase.Saving, record.editor.state.value!!.phase)
    }

    @Test
    fun backWhileTheRecordingIsOpenedReturnsToTheList() {
        val engineThread = TestCoroutineScheduler()
        val record = heldRecord(engineThread)
        show(record)
        engineThread.runCurrent()
        compose.waitForIdle()
        edit()
        assertEquals(EditPhase.Opening, record.editor.state.value!!.phase)
        back()
        compose.onNodeWithTag("edit_list").assertIsDisplayed()
        assertNull(record.editor.state.value)
    }

    @Test
    fun backFromARecordingThatCannotBeEditedReturnsToTheList() {
        app.editing.canOpen = false
        show()
        edit()
        compose.onNodeWithTag("editor_unavailable").assertIsDisplayed()
        back()
        compose.onNodeWithTag("edit_list").assertIsDisplayed()
        assertNull(editor.state.value)
    }

    @Test
    fun backWhileAnEditIsWorkedOutAsks() {
        val engineThread = TestCoroutineScheduler()
        val record = heldRecord(engineThread)
        show(record)
        engineThread.runCurrent()
        compose.waitForIdle()
        edit()
        engineThread.runCurrent()
        compose.runOnUiThread {
            record.editor.select(FrameRange(96_000, 240_000))
            record.editor.apply(EditKind.Cut)
        }
        compose.waitForIdle()
        assertTrue(record.editor.state.value!!.busy)
        back()
        compose.onNodeWithTag("discard_dialog").assertIsDisplayed()
    }

    @Test
    fun backWithTheQuestionOpenClosesTheQuestionOnly() {
        show()
        edit()
        makeAnEdit()
        back()
        compose.onNodeWithTag("discard_dialog").assertIsDisplayed()
        // The question is a window of its own, which gets the button.
        compose.runOnUiThread { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithTag("discard_dialog").assertDoesNotExist()
        compose.onNodeWithTag("editor").assertIsDisplayed()
        assertEquals(1, state.edits)
    }

    // Recreation, as at a rotation. The second time, into the other layout.

    @Test
    fun rotatingKeepsTheEditorAndItsQuestion() {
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
                MuffledDuckApp(app.context, onRequestMicPermission = {}, initialToolId = "record")
            }
        }
        compose.waitForIdle()
        edit()
        makeAnEdit()
        click("zoom_in")
        click("editor_back")
        val before = state
        fun check(layout: String) {
            compose.onNodeWithTag(layout).assertExists()
            compose.onNodeWithTag("discard_dialog").assertIsDisplayed()
            compose.onNodeWithTag("editor").assertExists()
            assertEquals(before, state)
        }
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        check("layout_portrait")
        turn = true
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        check("layout_landscape")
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

    private fun open() {
        show()
        edit()
    }

    @Test
    fun aCancelledDragPutsBackTheSelectionAndTheCursor() {
        open()
        compose.runOnUiThread { editor.tap(48_000) }
        compose.waitForIdle()
        touch {
            down(at(96_000))
            moveTo(at(240_000))
        }
        assertNotNull(state.selection)
        touch { cancel() }
        assertNull(state.selection)
        assertEquals(48_000L, state.cursor)

        compose.runOnUiThread {
            editor.select(FrameRange(96_000, 240_000))
            editor.tap(144_000)
        }
        compose.waitForIdle()
        touch {
            down(at(288_000))
            moveTo(at(432_000))
        }
        assertTrue(state.selection!!.first > 240_000)
        touch { cancel() }
        assertEquals(FrameRange(96_000, 240_000), state.selection)
        assertEquals(144_000L, state.cursor)
    }

    @Test
    fun aCancelledTouchIsNotATap() {
        open()
        compose.runOnUiThread { editor.select(FrameRange(96_000, 240_000)) }
        compose.waitForIdle()
        touch {
            down(at(336_000))
            cancel()
        }
        assertEquals(FrameRange(96_000, 240_000), state.selection)
        assertEquals(96_000L, state.cursor)
    }

    @Test
    fun aCancelledTouchLeavesTheSmallWaveformWhereItIs() {
        open()
        compose.runOnUiThread { editor.show(FrameRange(0, 96_000)) }
        compose.waitForIdle()
        touch("overview") {
            down(center)
            cancel()
        }
        assertEquals(FrameRange(0, 96_000), state.view)
    }
}

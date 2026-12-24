package com.muffledduck.app.ui

import android.app.Application
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.muffledduck.app.createRecordController
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.fakes.FakePickedSound
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.fakes.HandDispatcher
import com.muffledduck.app.record.TakePhase
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What of the Edit tab needs Android: the six tabs with the phone's fonts, the back button and a rotation. The rest
 * is in the PC's EditTabTest.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = AppShellTest.PORTRAIT)
class EditTabTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app = TestApp()
    private val editor = app.record.editor

    private fun click(tag: String) {
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
    }

    private fun add(name: String) {
        FakeRecorderEngine.writeWav(File(app.folder, "$name.wav"), 3000)
    }

    private fun show(tool: String, fontScale: Float = 1f) {
        add("take")
        add("sax solo")
        app.record.start()
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                MuffledDuckApp(app.context, onRequestMicPermission = {}, initialToolId = tool)
            }
        }
        compose.waitForIdle()
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun backIsTaken(): Boolean = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.hasEnabledCallbacks() }

    private fun startATake() {
        compose.runOnUiThread { app.record.record() }
        compose.waitForIdle()
        assertTrue(app.record.state.value.phase != TakePhase.Idle)
    }

    private fun makeAnEdit() {
        compose.runOnUiThread { editor.select(FrameRange(96_000, 240_000)) }
        compose.waitForIdle()
        click("edit_fade_in")
    }

    // AC2 and AC3: the six tools of the app, with the phone's fonts.

    private val tabs = listOf("Tuner", "Spectrum", "Record", "Edit", "Piano", "Settings")

    /** Every tab: in the window, its name whole on one line, inside its tab and at least 10 dp high. */
    private fun assertSixTabs(leastTabHeight: Int) {
        val window = compose.onRoot().getBoundsInRoot()
        for (title in tabs) {
            val tag = "nav_${title.lowercase()}"
            compose.onNodeWithTag(tag).assertIsDisplayed()
            val tab = compose.onNodeWithTag(tag).getBoundsInRoot()
            assertTrue("$title leaves the window: $tab in $window", tab.left >= 0.dp && tab.top >= 0.dp)
            assertTrue("$title leaves the window: $tab in $window", tab.right <= window.right && tab.bottom <= window.bottom)
            assertTrue("$title is only ${tab.height} high", tab.height >= leastTabHeight.dp)
            val name = compose.onNode(hasText(title) and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true)
            val bounds = name.getBoundsInRoot()
            assertTrue("The name $title leaves its tab: $bounds in $tab", bounds.top >= tab.top && bounds.bottom <= tab.bottom)
            val results = mutableListOf<TextLayoutResult>()
            name.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
            val layout = results.single()
            assertEquals("$title is on several lines", 1, layout.lineCount)
            assertFalse("$title is cut", layout.hasVisualOverflow)
            val size = with(layout.layoutInput.density) { layout.layoutInput.style.fontSize.toDp().value }
            assertTrue("$title is too small to read: $size dp", size >= 9.99f)
        }
    }

    private fun sixTabs(fontScale: Float, leastTabHeight: Int) {
        show("edit", fontScale)
        assertSixTabs(leastTabHeight)
    }

    @Test
    @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun sixTabsFitASmallPhone() = sixTabs(1f, 48)

    @Test
    @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun sixTabsFitASmallPhoneWithTextAt150Percent() = sixTabs(1.5f, 48)

    @Test
    @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun sixTabsFitASmallPhoneWithTextAt200Percent() = sixTabs(2f, 48)

    /** 336 dp is the room of a window of 360 with a status bar of 24. */
    @Test
    @Config(qualifiers = LOW_LANDSCAPE)
    fun sixTabsFitALowRail() = sixTabs(1f, 48)

    @Test
    @Config(qualifiers = LOW_LANDSCAPE)
    fun sixTabsFitALowRailWithTextAt150Percent() = sixTabs(1.5f, 48)

    // The menu of the Record tab.

    @Test
    fun editInTheMenuSwitchesToTheEditTab() {
        show("record")
        click("menu_take")
        click("menu_edit")
        compose.onNodeWithTag("tool_edit").assertIsDisplayed()
        compose.onNodeWithTag("waveform").assertIsDisplayed()
        assertEquals("take", editor.recording.value?.name)
    }

    @Test
    fun editIsDisabledInTheMenuWhileASoundIsImported() {
        // An import that never ends: its thread is not run.
        val record = createRecordController(
            app.audio, app.recorder, app.folder, app.calls, app.player, FakeRecordingSharer(),
            CoroutineScope(Dispatchers.Unconfined), engineDispatcher = Dispatchers.Unconfined, postToMain = { it() },
            importDispatcher = HandDispatcher(),
        )
        add("take")
        record.start()
        compose.setContent {
            MuffledDuckApp(ToolContext(app.audio, app.store, record), onRequestMicPermission = {}, initialToolId = "record")
        }
        compose.runOnUiThread { record.importer.start(FakePickedSound()) }
        click("menu_take")
        compose.onNodeWithTag("menu_edit").assertIsNotEnabled()
    }

    // AC11: during a take, back does nothing.

    @Test
    fun backDoesNothingOnTheFirstScreenDuringATake() {
        show("edit")
        assertFalse(backIsTaken())
        startATake()
        assertTrue(backIsTaken())
        back()
        compose.onNodeWithTag("edit_list").assertIsDisplayed()
        assertFalse(compose.activity.isFinishing)
    }

    @Test
    fun backDoesNothingInTheEditorDuringATake() {
        show("edit")
        click("edit_row_take")
        makeAnEdit()
        startATake()
        assertTrue(backIsTaken())
        back()
        compose.onNodeWithTag("discard_dialog").assertDoesNotExist()
        compose.onNodeWithTag("editor_back").assertIsNotEnabled()
        assertEquals(1, editor.state.value!!.edits)
        assertFalse(compose.activity.isFinishing)
    }

    // The mix: Mix sounds is a button of the first screen.

    @Test
    @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun mixSoundsIsBesideImportOnASmallPhone() {
        show("edit")
        val import = compose.onNodeWithTag("import_button").getBoundsInRoot()
        val mix = compose.onNodeWithTag("mix_sounds").getBoundsInRoot()
        assertEquals(import.top, mix.top)
        assertTrue("$mix after $import", mix.left >= import.right)
    }

    // AC31

    @Test
    fun theQuestionOfEditAndWhatWasAskedForSurviveARotation() {
        add("take")
        add("sax solo")
        app.record.start()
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
        click("menu_take")
        click("menu_edit")
        makeAnEdit()
        click("nav_record")
        click("menu_sax solo")
        click("menu_edit")
        compose.onNodeWithText("Discard the changes to take?").assertIsDisplayed()
        turn = true
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        compose.onNodeWithTag("layout_landscape").assertExists()
        compose.onNodeWithTag("tool_edit").assertExists()
        compose.onNodeWithText("Discard the changes to take?").assertIsDisplayed()
        click("discard_confirm")
        assertEquals("sax solo", editor.recording.value?.name)
        click("editor_back")
        compose.onNodeWithTag("edit_list").assertIsDisplayed()
        assertNull(editor.state.value)
    }

    companion object {
        const val LOW_LANDSCAPE = "w640dp-h336dp-land-xhdpi"
    }
}

package com.muffledduck.app.ui

import android.app.Application
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.muffledduck.app.createRecordController
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.tracks.MusicalKey
import com.muffledduck.app.tracks.TracksState
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** What of the autotune in the window needs Android: the back button, a rotation, and the sizes of a phone (ADR 0014). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = RecordToolTest.SMALL_PORTRAIT)
class AutotuneTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app = TestApp()

    /** The thread of the search: held until it is run. */
    private val searching = TestCoroutineScheduler()

    private val record = createRecordController(
        app.audio, app.recorder, app.folder, app.calls, app.player, FakeRecordingSharer(),
        CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, postToMain = { it() },
        previewFile = app.preview, importDispatcher = StandardTestDispatcher(searching),
        trackEngine = app.tracking, pitchEngine = app.pitch,
    )
    private val tracks get() = record.tracks
    private val state get() = tracks.state.value
    private val autotune get() = state.current!!.autotune

    private fun add() {
        listOf("guitar_E2", "sax solo").forEachIndexed { age, name ->
            val file = File(app.folder, "$name.wav")
            FakeRecorderEngine.writeWav(file, 10_000)
            file.setLastModified(1_700_000_000_000L - age * 100_000L)
        }
        record.start()
    }

    private fun show() {
        add()
        compose.setContent {
            MuffledDuckApp(
                ToolContext(app.audio, app.store, record), onRequestMicPermission = {}, initialToolId = "edit",
                tools = TRACKS_TOOLS,
            )
        }
        compose.waitForIdle()
        open()
    }

    private fun open() = ui { tracks.open(record.recordings.value!!.single { it.name == "guitar_E2" }) }

    private fun ui(work: () -> Unit) {
        compose.runOnUiThread(work)
        compose.waitForIdle()
    }

    private fun click(tag: String) {
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
    }

    /** Tools, then Autotune. */
    private fun openFromTools() {
        click("tracks_tools")
        click("tools_autotune")
    }

    private fun search() = ui { searching.runCurrent() }

    /** The button, and the notes are found. */
    private fun openAutotune() {
        openFromTools()
        search()
    }

    private fun back() = ui { compose.activity.onBackPressedDispatcher.onBackPressed() }

    private fun backInTheDialog() =
        ui { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }

    @Test
    fun backClosesTheControlsAndThenTheTracks() {
        show()
        openAutotune()
        compose.onNodeWithTag("autotune_switch").assertIsOn()
        back()
        compose.onNodeWithTag("autotune_switch").assertDoesNotExist()
        compose.onNodeWithTag("question_leave").assertDoesNotExist()
        assertNotNull(autotune)
        back()
        // A step would be lost: it asks.
        compose.onNodeWithTag("question_leave").assertIsDisplayed()
    }

    /** AC17. */
    @Test
    fun backWhileTheNotesAreFoundGivesUpAndChangesNothing() {
        show()
        openFromTools()
        compose.onNodeWithTag("tracks_info").assertTextEquals("Finding the notes\u2026 0%")
        back()
        search()
        compose.onNodeWithTag("autotune_switch").assertDoesNotExist()
        assertNull(autotune)
        assertNull(state.finding)
        back()
        assertEquals(TracksState(), state)
    }

    /** AC17. */
    @Test
    fun aTakeGivesUpTheSearchAndKeepsTheControls() {
        show()
        openFromTools()
        ui { record.record() }
        search()
        assertNull(autotune)
        compose.onNodeWithTag("autotune_switch").assertIsOff()
        compose.onNodeWithTag("tracks_info").assertTextEquals("Stop recording to edit.")
    }

    /** AC17. */
    @Test
    fun anotherTabDoesNotStopTheSearch() {
        show()
        openFromTools()
        click("nav_tuner")
        search()
        click("nav_edit")
        compose.onNodeWithTag("autotune_switch").assertIsOn()
        assertNotNull(autotune)
    }

    @Test
    fun backInTheDialogOfTheKeyClosesItWithoutAChoice() {
        show()
        openAutotune()
        click("autotune_key")
        click("key_major")
        backInTheDialog()
        compose.onNodeWithTag("key_dialog").assertDoesNotExist()
        compose.onNodeWithTag("autotune_switch").assertIsDisplayed()
        assertNull(autotune!!.key)
    }

    /** AC17: the controls, the search and the dialog of the key, through a rotation into the other layout. */
    @Test
    fun aRotationKeepsTheControlsTheSearchAndTheDialogOfTheKey() {
        add()
        var landscape = false
        var turn = false
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            DisposableEffect(Unit) {
                onDispose {
                    if (turn) {
                        landscape = !landscape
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
        open()
        openFromTools()
        turn = true
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        compose.onNodeWithTag("layout_landscape").assertExists()
        compose.onNodeWithTag("autotune_done").assertExists()
        search()
        compose.onNodeWithTag("autotune_switch").assertIsOn()
        click("autotune_key")
        click("key_minor")
        click("key_note_2")
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        compose.onNodeWithTag("layout_portrait").assertExists()
        click("key_ok")
        assertEquals(MusicalKey(2, minor = true), autotune!!.key)
    }

    // AC19: the sizes of a small phone.

    private fun levelAndControls() {
        show()
        compose.onNodeWithTag("tracks_level").assertWidthIsAtLeast(110.dp)
        for (tag in listOf("tracks_tools", "tracks_mute", "tracks_remove")) {
            compose.onNodeWithTag(tag).assertIsDisplayed().assertTouchHeightIsEqualTo(48.dp)
        }
        openAutotune()
        for (tag in listOf("autotune_key", "autotune_done")) {
            compose.onNodeWithTag(tag).assertTouchHeightIsEqualTo(48.dp)
        }
    }

    @Test
    fun theSliderOfTheLevelIsWideEnoughInPortrait() = levelAndControls()

    @Test
    @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun theSliderOfTheLevelIsWideEnoughInLandscape() = levelAndControls()
}

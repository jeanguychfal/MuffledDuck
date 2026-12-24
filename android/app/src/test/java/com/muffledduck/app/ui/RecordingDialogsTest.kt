package com.muffledduck.app.ui

import android.app.Application
import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import com.muffledduck.app.createRecordController
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.record.TakePhase
import com.muffledduck.app.tracks.Answer
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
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
 * The menu of a row of the list (Edit is tried in EditorTest), its rename and delete dialogs, and the scroll that
 * follows a tap on play.
 *
 * The screen is 320 dp wide: under Robolectric, a dialog with a text field never becomes idle on a wider one
 * (Android then measures the window of a dialog more than once).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = RecordingDialogsTest.NARROW)
class RecordingDialogsTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = TestApp()
    private val forbidden = "A name cannot contain / \\ : * ? \" < > | or start or end with a dot."
    private val used = "Another recording has this name."

    private fun add(name: String, durationMs: Long? = 3000, age: Int = 0) {
        val file = File(app.folder, "$name.wav")
        FakeRecorderEngine.writeWav(file, durationMs)
        file.setLastModified(1_700_000_000_000 + age * 1000L)
    }

    private fun showWith(vararg names: String) {
        names.forEachIndexed { index, name -> add(name, age = names.size - index) }
        app.record.start()
        compose.setContent { MuffledDuckApp(app.context, onRequestMicPermission = {}, initialToolId = "record") }
        compose.waitForIdle()
    }

    private fun click(tag: String) {
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
    }

    private fun choose(name: String, item: String) {
        click("menu_$name")
        click("menu_$item")
    }

    private fun type(text: String) {
        compose.onNodeWithTag("rename_field").performTextReplacement(text)
        compose.waitForIdle()
    }

    private fun typed(): String =
        compose.onNodeWithTag("rename_field").fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun files(): List<String> = app.folder.list().orEmpty().sorted()

    private fun listed(): List<String> = app.record.recordings.value!!.map { it.name }

    private val sharer get() = app.record.sharer as FakeRecordingSharer

    // The menu.

    @Test
    fun theMenuOfARowHasASpokenLabelAndFourItems() {
        showWith("old")
        compose.onNodeWithTag("menu_old").assertIsEnabled()
        compose.onNodeWithTag("menu_old").assertContentDescriptionEquals("More actions for old")
        compose.onNodeWithTag("menu_rename").assertDoesNotExist()
        click("menu_old")
        // "Edit" is also the name of a tab.
        compose.onNodeWithTag("menu_edit").assertIsDisplayed().assertTextEquals("Edit")
        compose.onNodeWithText("Rename").assertIsDisplayed()
        compose.onNodeWithText("Share").assertIsDisplayed()
        compose.onNodeWithText("Delete").assertIsDisplayed()
        fun top(item: String): Float = compose.onNodeWithTag("menu_$item").fetchSemanticsNode().positionInRoot.y
        assertTrue("Edit is first", top("edit") < top("rename"))
    }

    @Test
    fun shareGivesTheRecordingOfTheRowAndKeepsIt() {
        showWith("one", "two")
        choose("two", "share")
        assertEquals(listOf("two"), sharer.shared.map { it.name })
        assertEquals("two.wav", sharer.shared.single().file.name)
        assertEquals(listOf("one", "two"), listed())
        compose.onNodeWithTag("menu_share").assertDoesNotExist()
    }

    @Test
    fun withoutThePermissionARecordingCanStillBeManaged() {
        app.audio.setMicPermission(false)
        showWith("old")
        choose("old", "share")
        assertEquals(1, sharer.shared.size)
        choose("old", "rename")
        type("new")
        click("rename_save")
        choose("new", "delete")
        click("delete_confirm")
        assertEquals(emptyList<String>(), files())
    }

    // AC8

    @Test
    fun theRecordingOfATrackIsNeitherRenamedNorDeleted() {
        showWith("old", "other")
        compose.runOnUiThread { app.record.edit(app.record.recordings.value!!.first { it.name == "old" }) }
        click("menu_old")
        compose.onNodeWithText("Open in the Edit tab").assertIsDisplayed()
        compose.onNodeWithTag("menu_edit").assertIsEnabled()
        compose.onNodeWithTag("menu_share").assertIsEnabled()
        compose.onNodeWithTag("menu_rename").assertIsNotEnabled()
        compose.onNodeWithTag("menu_delete").assertIsNotEnabled()
    }

    // AC29 of the window of the tracks

    @Test
    fun aRemovedTrackThatUndoCanBringBackKeepsItsFileUntilTheWindowCloses() {
        showWith("old", "other")
        val tracks = app.record.tracks
        compose.runOnUiThread {
            val recordings = app.record.recordings.value!!
            app.record.edit(recordings.first { it.name == "other" })
            tracks.openPicker()
            tracks.toggle(recordings.first { it.name == "old" })
            tracks.addPicked()
        }
        compose.runOnUiThread { tracks.remove(tracks.state.value.tracks.last().id) }
        click("menu_old")
        compose.onNodeWithText("Open in the Edit tab").assertIsDisplayed()
        compose.onNodeWithTag("menu_rename").assertIsNotEnabled()
        compose.onNodeWithTag("menu_delete").assertIsNotEnabled()
        compose.runOnUiThread {
            tracks.leave()
            tracks.answer(Answer.Close)
        }
        compose.waitForIdle()
        compose.onNodeWithText("Open in the Edit tab").assertDoesNotExist()
        compose.onNodeWithTag("menu_rename").assertIsEnabled()
        compose.onNodeWithTag("menu_delete").assertIsEnabled()
    }

    private fun assertMenuDisabled() {
        compose.onNodeWithTag("menu_old").assertIsNotEnabled()
        click("menu_old")
        compose.onNodeWithTag("menu_edit").assertDoesNotExist()
        compose.onNodeWithTag("menu_rename").assertDoesNotExist()
        compose.onNodeWithTag("menu_share").assertDoesNotExist()
        compose.onNodeWithTag("menu_delete").assertDoesNotExist()
    }

    @Test
    fun nothingCanBeManagedWhileATakeStartsRunsOrIsSaved() {
        add("old")
        val engineThread = TestCoroutineScheduler()
        val record = createRecordController(
            app.audio, app.recorder, app.folder, app.calls, app.player, FakeRecordingSharer(),
            CoroutineScope(Dispatchers.Unconfined), StandardTestDispatcher(engineThread), postToMain = { it() },
        )
        record.start()
        engineThread.runCurrent()
        compose.setContent {
            MuffledDuckApp(ToolContext(app.audio, app.store, record), onRequestMicPermission = {}, initialToolId = "record")
        }
        record.record()
        compose.waitForIdle()
        assertEquals(TakePhase.Starting, record.state.value.phase)
        assertMenuDisabled()

        engineThread.runCurrent()
        app.recorder.hear(1000)
        record.pollOnce(0)
        compose.waitForIdle()
        assertEquals(TakePhase.Recording, record.state.value.phase)
        assertMenuDisabled()

        record.stop()
        compose.waitForIdle()
        assertEquals(TakePhase.Saving, record.state.value.phase)
        assertMenuDisabled()

        engineThread.runCurrent()
        compose.waitForIdle()
        compose.onNodeWithTag("menu_old").assertIsEnabled()
    }

    // Rename.

    @Test
    fun renameStartsWithTheNameSelectedAndSaveRenamesTheFile() {
        showWith("old")
        choose("old", "rename")
        compose.onNodeWithTag("rename_dialog").assertIsDisplayed()
        val config = compose.onNodeWithTag("rename_field").fetchSemanticsNode().config
        assertEquals("old", config[SemanticsProperties.EditableText].text)
        assertEquals(TextRange(0, 3), config[SemanticsProperties.TextSelectionRange])
        // What is typed replaces the selected name.
        compose.onNodeWithTag("rename_field").performTextInput("guitar_F#2")
        compose.waitForIdle()
        assertEquals("guitar_F#2", typed())
        click("rename_save")
        compose.onNodeWithTag("rename_dialog").assertDoesNotExist()
        assertEquals(listOf("guitar_F#2.wav"), files())
        compose.onNodeWithTag("recording_guitar_F#2").assertIsDisplayed()
    }

    @Test
    fun spacesAndATypedWavAreRemoved() {
        showWith("old")
        choose("old", "rename")
        type("  sax solo.wav ")
        click("rename_save")
        assertEquals(listOf("sax solo.wav"), files())
    }

    @Test
    fun cancelRenamesNothingAndTheNextDialogStartsAfresh() {
        showWith("old")
        choose("old", "rename")
        type("new")
        click("rename_cancel")
        compose.onNodeWithTag("rename_dialog").assertDoesNotExist()
        assertEquals(listOf("old.wav"), files())
        choose("old", "rename")
        assertEquals("old", typed())
    }

    private fun assertRefused(message: String?) {
        compose.onNodeWithTag("rename_save").assertIsNotEnabled()
        if (message == null) {
            compose.onNodeWithTag("rename_problem").assertDoesNotExist()
        } else {
            compose.onNodeWithText(message).assertIsDisplayed()
        }
        click("rename_save")
        compose.onNodeWithTag("rename_dialog").assertExists()
    }

    @Test
    fun anEmptyNameCannotBeSaved() {
        showWith("old")
        choose("old", "rename")
        for (name in listOf("", "   ", ".wav")) {
            type(name)
            assertRefused(null)
        }
        assertEquals(listOf("old.wav"), files())
    }

    @Test
    fun aForbiddenNameSaysWhyAndCannotBeSaved() {
        showWith("old")
        choose("old", "rename")
        for (name in "/\\:*?\"<>|".map { "a${it}b" } + listOf(".hidden", "dot.")) {
            type("fine")
            compose.onNodeWithTag("rename_problem").assertDoesNotExist()
            compose.onNodeWithTag("rename_save").assertIsEnabled()
            type(name)
            assertRefused(forbidden)
        }
        assertEquals(listOf("old.wav"), files())
    }

    @Test
    fun theNameOfAnotherRecordingCannotBeTakenIgnoringCase() {
        showWith("old", "Sax Solo")
        choose("old", "rename")
        type("sax solo")
        assertRefused(used)
        // Its own name in other letters is not another recording's.
        type("OLD")
        compose.onNodeWithTag("rename_problem").assertDoesNotExist()
        click("rename_save")
        assertEquals(listOf("OLD.wav", "Sax Solo.wav"), files())
    }

    @Test
    fun theFieldStopsAtSixtyCharacters() {
        showWith("old")
        choose("old", "rename")
        type("a".repeat(70))
        assertEquals("a".repeat(60), typed())
        compose.onNodeWithTag("rename_field").performTextInput("b")
        compose.waitForIdle()
        assertEquals("a".repeat(60), typed())
        // Not half of a character that takes two places.
        type("short")
        type("a".repeat(59) + "\uD83E\uDD86")
        assertEquals("a".repeat(59), typed())
    }

    @Test
    fun longerTextPastedOverASelectedFullNameIsCut() {
        val full = "a".repeat(60)
        showWith(full)
        choose(full, "rename")
        // The dialog opens with the name selected: this replaces it.
        compose.onNodeWithTag("rename_field").performTextInput("b".repeat(70))
        compose.waitForIdle()
        assertEquals("b".repeat(60), typed())
    }

    @Test
    fun aNameThatIsTooLongAlreadyCanBeShortened() {
        val long = "a".repeat(64)
        showWith(long)
        choose(long, "rename")
        type("a".repeat(62))
        assertEquals("a".repeat(62), typed())
    }

    // Delete.

    @Test
    fun deleteRemovesTheFileOnlyAfterConfirmation() {
        showWith("one", "two")
        choose("one", "delete")
        compose.onNodeWithText("Delete one? This cannot be undone.").assertIsDisplayed()
        assertEquals(listOf("one.wav", "two.wav"), files())
        click("delete_cancel")
        compose.onNodeWithTag("delete_dialog").assertDoesNotExist()
        assertEquals(listOf("one.wav", "two.wav"), files())
        choose("one", "delete")
        click("delete_confirm")
        compose.onNodeWithTag("delete_dialog").assertDoesNotExist()
        assertEquals(listOf("two.wav"), files())
        compose.onNodeWithTag("recording_one").assertDoesNotExist()
    }

    @Test
    fun aRecordingThatCannotBeReadCanBeDeleted() {
        add("damaged", durationMs = null)
        showWith()
        choose("damaged", "delete")
        click("delete_confirm")
        assertEquals(emptyList<String>(), files())
    }

    @Test
    fun renameAndDeleteStopThePlaybackOfThatRecording() {
        showWith("old")
        click("play_old")
        choose("old", "rename")
        type("new")
        click("rename_save")
        assertNull(app.player.file)
        compose.onNodeWithTag("playback_slider").assertDoesNotExist()

        click("play_new")
        assertTrue(app.player.playing)
        choose("new", "delete")
        click("delete_confirm")
        assertNull(app.player.file)
        assertFalse(app.player.playing)
    }

    // Recreation, as at a rotation. The second time, into the other layout, which calls the list from another place.

    private fun rotatingKeeps(item: String, open: () -> Unit, check: () -> Unit) {
        add("old")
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
                configuration.screenWidthDp = 640
                configuration.screenHeightDp = 360
            }
            CompositionLocalProvider(LocalConfiguration provides configuration) {
                MuffledDuckApp(app.context, onRequestMicPermission = {}, initialToolId = "record")
            }
        }
        compose.waitForIdle()
        choose("old", item)
        open()
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        compose.onNodeWithTag("layout_portrait").assertExists()
        check()
        turn = true
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        compose.onNodeWithTag("layout_landscape").assertExists()
        check()
    }

    @Test
    fun rotatingKeepsTheRenameDialogAndTheTypedText() = rotatingKeeps(
        "rename",
        open = { type("half typ") },
        check = {
            compose.onNodeWithTag("rename_dialog").assertIsDisplayed()
            assertEquals("half typ", typed())
        },
    )

    @Test
    fun rotatingKeepsTheDeleteDialog() = rotatingKeeps(
        "delete",
        open = {},
        check = { compose.onNodeWithText("Delete old? This cannot be undone.").assertIsDisplayed() },
    )

    // The row.

    @Test
    @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun aLongNameLeavesItsMenuInPortrait() = assertMenuWhole()

    @Test
    @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun aLongNameLeavesItsMenuInLandscape() = assertMenuWhole()

    private fun assertMenuWhole() {
        showWith(RecordToolTest.LONG_NAME)
        val tag = "menu_${RecordToolTest.LONG_NAME}"
        compose.onNodeWithTag(tag).assertIsDisplayed()
        val node = compose.onNodeWithTag(tag).fetchSemanticsNode()
        assertEquals("cut off", node.size.width.toFloat(), node.boundsInRoot.width, 1f)
    }

    private fun isWhole(tag: String): Boolean {
        val node = compose.onNodeWithTag(tag).fetchSemanticsNode()
        return node.boundsInRoot.height >= node.size.height - 1
    }

    private fun tapPlay(name: String) {
        compose.onNodeWithTag("play_$name").performSemanticsAction(SemanticsActions.OnClick)
    }

    /**
     * The behaviour only: in this version of Compose a scroll that a finger stops returns normally to the caller,
     * so this passes without the `finally` around it as well.
     */
    @Test
    fun aScrollStoppedByAFingerDoesNotStopTheNextOne() {
        val names = Array(30) { "take $it" }
        showWith(*names)
        compose.onNodeWithTag("recording_list").performScrollToNode(hasTestTag("recording_take 0"))
        // The lowest row that can be seen: its slider opens below the edge.
        val lowest = names.last { name ->
            compose.onAllNodes(hasTestTag("recording_$name")).fetchSemanticsNodes().any { it.boundsInRoot.height > 0f }
        }
        fun top(): Float = compose.onNodeWithTag("recording_$lowest").fetchSemanticsNode().positionInRoot.y
        val before = top()

        compose.mainClock.autoAdvance = false
        tapPlay(lowest)
        repeat(5) { compose.mainClock.advanceTimeByFrame() }
        assertTrue("the list has not begun to scroll", top() < before)
        assertFalse("the list has finished scrolling", isWhole("playback_slider"))
        compose.onNodeWithTag("recording_list").performTouchInput { swipeDown() }
        compose.mainClock.advanceTimeBy(2000)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertFalse("the finger did not stop the scroll", isWhole("playback_slider"))

        tapPlay(lowest) // pause
        compose.waitForIdle()
        tapPlay(lowest) // and play again
        compose.waitForIdle()
        assertTrue("not brought into view again", isWhole("playback_slider"))
        app.record.playback.pause()
    }

    companion object {
        const val NARROW = "w320dp-h640dp-port-xhdpi"
    }
}

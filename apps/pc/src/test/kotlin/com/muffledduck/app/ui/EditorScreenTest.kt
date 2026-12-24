package com.muffledduck.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.muffledduck.app.createRecordController
import com.muffledduck.app.edit.EditEngine
import com.muffledduck.app.edit.EditKind
import com.muffledduck.app.edit.EditSession
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.settings.Settings
import com.muffledduck.app.settings.ThemeMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val RATE = 48_000

/** 10 s. */
private const val FRAMES = 480_000L

/** The least height of the waveform at the normal text size; the tests draw 1 pixel for 1 dp. */
private const val SMALLEST_WAVEFORM = 120

private val CONTROLS = arrayOf(
    "editor_back", "editor_name", "editor_save", "editor_time", "editor_info", "view_start", "view_end", "waveform",
    "overview", "zoom_out", "zoom_in", "edit_undo", "edit_trim", "edit_cut", "edit_fade_in", "edit_fade_out",
)

/** The editor in the whole app, with the real controllers. The gestures on its waveforms are in WaveformTest. */
@OptIn(ExperimentalTestApi::class)
class EditorScreenTest {
    private val app = TestApp(Settings(theme = ThemeMode.Dark))

    /** The work of the editor waits while true, so that the states in between can be seen. */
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

    /** The microphone when the sound was last loaded: whether it ran, and how often it had been started. */
    private var micAtLoad: Pair<Boolean, Int>? = null

    /** Like the fake, but with a shape that looks like a take. */
    private val engine = EditEngine { file ->
        micAtLoad = app.tuner.isRunning to app.tuner.startCount
        app.editing.open(file)?.let { session ->
            object : EditSession by session {
                private fun shaped(peaks: FloatArray?): FloatArray? = peaks?.let { take(it.size) }
                override fun peaks(): FloatArray? = shaped(session.peaks())
                override fun apply(kind: EditKind, range: FrameRange): FloatArray? = shaped(session.apply(kind, range))
                override fun undo(): FloatArray? = shaped(session.undo())
            }
        }
    }

    private val record: RecordController = createRecordController(
        app.audio, app.recorder, app.folder, app.calls, app.player, FakeRecordingSharer(),
        CoroutineScope(Dispatchers.Unconfined), engineThread, postToMain = { it() },
        editEngine = engine, previewFile = app.preview,
    )
    private val editor = record.editor
    private val context = ToolContext(app.audio, app.store, record)

    private var width by mutableStateOf(1000)
    private var height by mutableStateOf(640)

    private fun take(size: Int): FloatArray = FloatArray(size) { i ->
        val t = i * 64f / RATE
        val start = listOf(1.0f, 2.2f, 3.1f, 4.6f, 6.4f).lastOrNull { t >= it && t < it + 1.5f }
        val level = if (start == null) 0f else 0.6f * exp(-(t - start) * 2.2f)
        maxOf(0.008f, level * (0.75f + 0.25f * abs(sin(i / 6f))))
    }

    private fun releaseEngine() {
        held = false
        while (waiting.isNotEmpty()) {
            waiting.removeAt(0).run()
        }
    }

    private fun add(name: String) {
        FakeRecorderEngine.writeWav(File(app.folder, "$name.wav"), 3000)
    }

    private fun onTheApp(
        windowWidth: Int = 1000,
        windowHeight: Int = 640,
        name: String = "take",
        block: DesktopComposeUiTest.() -> Unit,
    ) = runDesktopComposeUiTest(windowWidth, windowHeight) {
        width = windowWidth
        height = windowHeight
        add(name)
        record.start()
        setContent {
            AppShell(context, width, height, onRequestMicPermission = {}, initialToolId = "record")
        }
        waitForIdle()
        block()
    }

    private fun DesktopComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    private fun DesktopComposeUiTest.edit(name: String = "take") {
        click("menu_$name")
        click("menu_edit")
    }

    private fun DesktopComposeUiTest.select(first: Long, end: Long) {
        editor.select(FrameRange(first, end))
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

    /** The first screen of the Edit tab. */
    private fun DesktopComposeUiTest.listIsShown() {
        onNodeWithTag("edit_list").assertIsDisplayed()
        gone("editor")
        assertNull(editor.state.value)
    }

    // AC7 of 004, AC20

    @Test
    fun editInTheMenuOpensTheEditorInTheEditTab() = onTheApp {
        edit()
        onNodeWithTag("tool_edit").assertIsDisplayed()
        gone("recording_list", "record_button")
        text("editor_name", "take")
        text("editor_time", "0:00.00 / 0:10.00")
        text("editor_info", "Drag on the waveform to select a part.")
        text("view_start", "0:00.00")
        text("view_end", "0:10.00")
        disabled("editor_save", "edit_undo", "edit_trim", "edit_cut", "edit_fade_in", "edit_fade_out", "zoom_out")
        enabled("editor_back", "play_take", "zoom_in")
    }

    @Test
    fun theButtonsFollowTheSelectionAndTheEdits() = onTheApp {
        edit()
        select(0, FRAMES)
        enabled("edit_fade_in", "edit_fade_out")
        disabled("edit_trim", "edit_cut")
        select(96_000, 240_000)
        text("editor_info", "Selected 0:02.00 to 0:05.00")
        enabled("edit_trim", "edit_cut", "edit_fade_in", "edit_fade_out")
        disabled("edit_undo", "editor_save")
        for (tag in listOf("edit_fade_in", "edit_fade_out", "edit_cut")) {
            select(96_000, 240_000)
            click(tag)
        }
        select(96_000, 240_000)
        click("edit_trim")
        assertEquals(
            listOf(EditKind.FadeIn, EditKind.FadeOut, EditKind.Cut, EditKind.Trim),
            app.editing.applied.map { it.first },
        )
        enabled("edit_undo", "editor_save")
        disabled("edit_trim")
        repeat(4) { click("edit_undo") }
        disabled("edit_undo", "editor_save")
    }

    @Test
    fun theZoomButtonsStopAtTheWholeRecordingAndAtOneSecond() = onTheApp {
        edit()
        editor.tap(96_000)
        waitForIdle()
        click("zoom_in")
        // Twice closer, around the cursor, which stays in its place: a fifth of the way.
        assertEquals(FrameRange(48_000, 288_000), editor.state.value!!.view)
        repeat(3) { click("zoom_in") }
        assertEquals(RATE.toLong(), editor.state.value!!.view.let { it.end - it.first })
        disabled("zoom_in")
        editor.show(FrameRange(384_000, FRAMES))
        waitForIdle()
        // The cursor is out of sight: around the middle.
        click("zoom_out")
        assertEquals(FrameRange(288_000, FRAMES), editor.state.value!!.view)
        repeat(3) { click("zoom_out") }
        disabled("zoom_out")
    }

    // AC5

    @Test
    fun backWithoutEditsReturnsAtOnce() = onTheApp {
        edit()
        click("editor_back")
        gone("discard_dialog")
        listIsShown()
    }

    @Test
    fun backWithEditsAsksAndOnlyDiscardLeaves() = onTheApp {
        edit()
        select(96_000, 240_000)
        click("edit_trim")
        click("editor_back")
        onNodeWithText("Discard the changes to take?").assertIsDisplayed()
        click("discard_cancel")
        gone("discard_dialog")
        text("editor_time", "0:00.00 / 0:03.00")
        enabled("edit_undo", "editor_save")
        click("editor_back")
        click("discard_confirm")
        listIsShown()
    }

    @Test
    fun afterAllEditsAreUndoneBackReturnsAtOnce() = onTheApp {
        edit()
        select(96_000, 240_000)
        click("edit_cut")
        click("edit_undo")
        click("editor_back")
        listIsShown()
    }

    // AC6

    @Test
    fun anotherTabKeepsTheEditorAsItWasAndAsksNothing() = onTheApp {
        edit()
        select(96_000, 384_000)
        click("edit_trim")
        select(48_000, 96_000)
        click("zoom_in")
        val before = editor.state.value
        click("nav_tuner")
        gone("editor", "discard_dialog")
        click("nav_record")
        // The Record tab never shows the editor.
        gone("editor", "discard_dialog")
        onNodeWithTag("recording_list").assertIsDisplayed()
        click("nav_edit")
        onNodeWithTag("editor").assertIsDisplayed()
        gone("discard_dialog")
        assertEquals(before, editor.state.value)
        enabled("edit_undo")
    }

    // AC7

    @Test
    fun resizingTheWindowKeepsTheEditorAndItsQuestion() = onTheApp {
        edit()
        select(96_000, 240_000)
        click("edit_fade_in")
        click("editor_back")
        val before = editor.state.value
        width = 360
        height = 480
        waitForIdle()
        onNodeWithTag("layout_portrait").assertExists()
        onNodeWithTag("discard_dialog").assertIsDisplayed()
        assertEquals(before, editor.state.value)
        width = 1000
        height = 640
        waitForIdle()
        onNodeWithTag("layout_landscape").assertExists()
        onNodeWithTag("discard_dialog").assertIsDisplayed()
        assertEquals(before, editor.state.value)
    }

    // AC5 of 004

    @Test
    fun theMicrophoneIsOffInTheEditTabAndOnElsewhere() = onTheApp {
        assertTrue(app.tuner.isRunning)
        edit()
        assertFalse(app.tuner.isRunning)
        click("nav_tuner")
        assertTrue(app.tuner.isRunning)
        // The list has its meter, with the sound still open.
        click("nav_record")
        assertTrue(app.tuner.isRunning)
        click("nav_edit")
        assertFalse(app.tuner.isRunning)
        click("editor_back")
        assertFalse(app.tuner.isRunning)
    }

    @Test
    fun theMicrophoneIsOffWhileTheSoundIsLoaded() = onTheApp {
        val starts = app.tuner.startCount
        edit()
        assertEquals(false to starts, micAtLoad)
    }

    @Test
    fun editDuringAPlaybackOfTheListDoesNotStartTheMicrophone() = onTheApp {
        click("play_take")
        assertTrue(app.player.playing)
        val starts = app.tuner.startCount
        edit()
        assertEquals(false to starts, micAtLoad)
        assertFalse(app.tuner.isRunning)
        assertEquals(starts, app.tuner.startCount)
    }

    @Test
    fun anEditRefusedDuringATakeLeavesTheMicrophoneToTheList() = onTheApp {
        click("menu_take")
        // The take starts with the menu already open.
        record.record()
        waitForIdle()
        disabled("menu_edit")
        click("menu_edit")
        onNodeWithTag("tool_record").assertIsDisplayed()
        assertNull(editor.state.value)
        // Ended before any sound, so that the list does not change. The take no longer holds the microphone.
        record.interrupt()
        waitForIdle()
        assertTrue(app.tuner.isRunning)
    }

    @Test
    fun theEditorShowsNoMicrophoneBanner() = onTheApp {
        app.audio.setMicPermission(false)
        waitForIdle()
        onNodeWithTag("mic_banner").assertIsDisplayed()
        edit()
        gone("mic_banner")
        click("nav_tuner")
        onNodeWithTag("mic_banner").assertIsDisplayed()
        click("nav_record")
        onNodeWithTag("mic_banner").assertIsDisplayed()
        click("nav_edit")
        gone("mic_banner")
        click("editor_back")
        gone("mic_banner")
    }

    // Playing, saving, and what cannot be done

    @Test
    fun playTurnsIntoPause() = onTheApp {
        edit()
        onNodeWithTag("play_take", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithTag("play_take").assertContentDescriptionEquals("Play take")
        click("play_take")
        assertTrue(app.player.playing)
        onNodeWithTag("play_take").assertContentDescriptionEquals("Pause take")
        click("play_take")
        assertFalse(app.player.playing)
    }

    @Test
    fun aPlaybackThatCannotStartSaysSo() = onTheApp {
        app.player.canOpen = false
        edit()
        click("play_take")
        text("editor_info", "Cannot be played now.")
    }

    @Test
    fun saveGoesBackToTheListWithTheNewRecordingFirst() = onTheApp {
        edit()
        select(96_000, 240_000)
        click("edit_trim")
        click("editor_save")
        listIsShown()
        assertEquals("take edited", record.recordings.value!!.first().name)
        onNodeWithTag("edit_row_take edited").assertIsDisplayed()
        click("nav_record")
        onNodeWithTag("recording_take edited").assertIsDisplayed()
    }

    @Test
    fun whileSavingEverythingIsDisabled() = onTheApp {
        edit()
        select(96_000, 240_000)
        click("edit_fade_out")
        held = true
        click("editor_save")
        onNodeWithText("Saving…").assertIsDisplayed()
        disabled(
            "editor_save", "editor_back", "play_take", "zoom_in", "zoom_out", "edit_undo", "edit_trim", "edit_cut",
            "edit_fade_in", "edit_fade_out",
        )
        releaseEngine()
        waitForIdle()
        listIsShown()
    }

    @Test
    fun aSaveThatFailsSaysSoAndCanBeTriedAgain() = onTheApp {
        edit()
        select(96_000, 240_000)
        click("edit_trim")
        app.editing.writeSucceeds = false
        click("editor_save")
        text("editor_info", "Could not be saved. Check the free space.")
        enabled("editor_save", "edit_undo")
        app.editing.writeSucceeds = true
        click("editor_save")
        listIsShown()
    }

    @Test
    fun whileOpeningThereIsOnlyBack() = onTheApp {
        held = true
        edit()
        onNodeWithText("Opening…").assertIsDisplayed()
        text("editor_name", "take")
        gone("editor_save", "waveform", "overview", "play_take", "zoom_in", "edit_undo", "edit_trim")
        click("editor_back")
        listIsShown()
    }

    @Test
    fun aRecordingThatCannotBeEditedHasOnlyBack() = onTheApp {
        app.editing.canOpen = false
        edit()
        onNodeWithText("This recording cannot be edited.").assertIsDisplayed()
        gone("editor_save", "waveform", "overview", "play_take", "zoom_in", "edit_undo", "edit_trim")
        click("editor_back")
        listIsShown()
    }

    // AC35, AC36

    /** The least width and height of a control that is not squeezed. */
    private fun smallest(tag: String): Pair<Int, Int> = when (tag) {
        "waveform" -> 300 to SMALLEST_WAVEFORM
        "overview" -> 200 to 48
        "editor_name", "editor_info" -> 100 to 14
        "editor_time", "view_start", "view_end" -> 30 to 14
        else -> 40 to 40
    }

    private fun allControlsAt(windowWidth: Int, windowHeight: Int) = onTheApp(windowWidth, windowHeight) {
        edit()
        select(96_000, 240_000)
        for (tag in CONTROLS + "play_take") {
            onNodeWithTag(tag).assertIsDisplayed()
            val node = onNodeWithTag(tag).fetchSemanticsNode()
            assertEquals("$tag is cut off", node.size.width.toFloat(), node.boundsInRoot.width, 1f)
            assertEquals("$tag is cut off", node.size.height.toFloat(), node.boundsInRoot.height, 1f)
            val (width, height) = smallest(tag)
            assertTrue("$tag is squeezed: ${node.size}", node.size.width >= width && node.size.height >= height)
        }
        val waveform = onNodeWithTag("waveform").fetchSemanticsNode().size.height
        assertTrue("waveform only $waveform high", waveform >= SMALLEST_WAVEFORM)
        onNodeWithTag("editor_back").assertContentDescriptionEquals("Back to the recordings")
        onNodeWithTag("zoom_out").assertContentDescriptionEquals("Zoom out")
        onNodeWithTag("zoom_in").assertContentDescriptionEquals("Zoom in")
    }

    @Test
    fun allControlsAreShownInTheWindowAsItStarts() = allControlsAt(1000, 640)

    @Test
    fun allControlsAreShownInTheSmallestWindow() = allControlsAt(360, 480)

    // Pictures

    /** Printed as in ScreensTest, to be looked at in the log. */
    private fun DesktopComposeUiTest.print(name: String) {
        waitForIdle()
        val bytes = ByteArrayOutputStream()
        // The question is a layer of the same window: the first root holds it too.
        ImageIO.write(onAllNodes(isRoot()).onLast().captureToImage().toAwtImage(), "png", bytes)
        println("SCREENSHOT editor_$name ${Base64.getEncoder().encodeToString(bytes.toByteArray())}")
    }

    private fun picturesAt(windowWidth: Int, windowHeight: Int) = onTheApp(windowWidth, windowHeight, "guitar_E2") {
        val size = "${windowWidth}x$windowHeight"
        edit("guitar_E2")
        print("opened_$size")
        select(105_600, 201_600)
        click("zoom_in")
        print("selection_$size")
        click("edit_fade_out")
        click("editor_back")
        print("discard_$size")
        click("discard_cancel")
        app.editing.writeSucceeds = false
        click("editor_save")
        print("not_saved_$size")
        app.editing.writeSucceeds = true
        held = true
        click("editor_save")
        print("saving_$size")
    }

    @Test
    fun picturesInTheWindowAsItStarts() = picturesAt(1000, 640)

    @Test
    fun picturesInTheSmallestWindow() = picturesAt(360, 480)

    @Test
    fun pictureOfALongName() {
        val name = "sax and guitar, second movement, slower, with the new reed 2"
        onTheApp(360, 480, name) {
            edit(name)
            select(105_600, 201_600)
            print("long_name_360x480")
            val waveform = onNodeWithTag("waveform").fetchSemanticsNode().size.height
            assertTrue("waveform only $waveform high", waveform >= SMALLEST_WAVEFORM)
        }
    }
}

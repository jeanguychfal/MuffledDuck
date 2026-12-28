package com.muffledduck.app.pc

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.ui.waitFor
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.record.TakePhase
import com.muffledduck.app.ui.TestApp
import java.awt.Insets
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class PcWindowTest {
    private val app = TestApp()
    private var size by mutableStateOf(DpSize(1000.dp, 640.dp))

    private fun DesktopComposeUiTest.show(tool: String? = null) {
        setContent {
            Box(Modifier.requiredSize(size)) {
                PcContent(app.context, tool, onRetryMicrophone = {})
            }
        }
        waitForIdle()
    }

    private fun DesktopComposeUiTest.resize(width: Int, height: Int) {
        size = DpSize(width.dp, height.dp)
        waitForIdle()
    }

    @Test
    fun theWindowHasItsIconInTheSizesOfWindows() {
        assertEquals(listOf(16, 24, 32, 48, 256), windowIcons().map { it.getWidth(null) })
    }

    @Test
    fun theWindowOpensAt1000By640OrSmallerToFitTheScreen() {
        assertEquals(DpSize(1000.dp, 640.dp), openingSize(1920, 1040))
        assertEquals(DpSize(800.dp, 560.dp), openingSize(800, 560))
    }

    @Test
    fun whatTheSmallestWindowHoldsIs360By480() {
        val minimum = minimumWindowSize(Insets(31, 8, 8, 8))
        assertEquals(376, minimum.width)
        assertEquals(519, minimum.height)
    }

    @Test
    fun theLayoutFollowsTheSizeAndTheTabStays() = runDesktopComposeUiTest(1920, 1000) {
        show()
        onNodeWithTag("nav_piano").performClick()
        for ((width, height, layout) in listOf(
            Triple(1000, 640, "layout_landscape"),
            Triple(839, 640, "layout_portrait"),
            Triple(840, 640, "layout_landscape"),
            Triple(1000, 900, "layout_portrait"),
            Triple(360, 480, "layout_portrait"),
            Triple(1920, 1000, "layout_landscape"),
        )) {
            resize(width, height)
            onNodeWithTag(layout).assertIsDisplayed()
            onNodeWithTag("tool_piano").assertIsDisplayed()
        }
    }

    @Test
    fun aResizeDoesNotTouchATake() = runDesktopComposeUiTest(1920, 1000) {
        show(tool = "record")
        onNodeWithTag("record_button").performClick()
        app.recorder.hear(2000)
        app.record.pollOnce(0)
        waitForIdle()
        for ((width, height) in listOf(360 to 480, 1920 to 1000, 839 to 640, 1000 to 640)) {
            resize(width, height)
            onNodeWithTag("record_time").assertTextContains("0:02")
            assertEquals(TakePhase.Recording, app.record.state.value.phase)
        }
        assertEquals(1, app.recorder.starts)
        assertEquals(0, app.recorder.finishes)
        assertTrue(app.tuner.running)
    }

    @Test
    fun aDialogAndItsTypedTextStayAcrossAResize() = runDesktopComposeUiTest(1920, 1000) {
        FakeRecorderEngine.writeWav(File(app.folder, "take.wav"), 3000)
        app.controllers.start()
        show(tool = "record")
        onNodeWithTag("menu_take").performClick()
        onNodeWithTag("menu_rename").performClick()
        waitForIdle()
        onNodeWithTag("rename_field").performTextReplacement("guitar in E")
        resize(360, 480)
        onNodeWithTag("layout_portrait").assertIsDisplayed()
        onNodeWithTag("rename_field").assertTextContains("guitar in E")
        resize(1000, 640)
        onNodeWithTag("rename_field").assertTextContains("guitar in E")
    }

    // AC24

    @Test
    fun theImportButtonImportsTheChosenFileWhereItIs() = runDesktopComposeUiTest(1920, 1000) {
        val file = File(app.importCopies.parentFile, "sax solo ${System.nanoTime()}.mp3").apply { writeText("a sound") }
        var chosen: File? = null
        var asked = 0
        setContent {
            Box(Modifier.requiredSize(size)) {
                PcContent(app.context, "edit", onRetryMicrophone = {}, chooseSound = { asked++; chosen })
            }
        }
        app.controllers.start()
        waitForIdle()

        onNodeWithTag("import_button").performClick()
        waitFor("no file is asked for") { asked == 1 }
        waitForIdle()
        assertTrue(app.importing.sourceFiles.isEmpty())
        onNodeWithTag("edit_home").assertIsDisplayed()

        // The same button in the other layout.
        chosen = file
        resize(360, 480)
        onNodeWithTag("import_button").performClick()
        waitFor("no track is opened") { app.controllers.tracks.state.value.tracks.isNotEmpty() }

        assertEquals(listOf(file), app.importing.sourceFiles)
        assertEquals(2, asked)
        file.delete()
    }

    // AC7

    @Test
    fun aResizeKeepsTheTracksTheirPlaybackAndAnOpenQuestion() = runDesktopComposeUiTest(1920, 1000) {
        FakeRecorderEngine.writeWav(File(app.folder, "take.wav"), 3000)
        app.controllers.start()
        show(tool = "record")
        onNodeWithTag("menu_take").performClick()
        onNodeWithTag("menu_edit").performClick()
        waitForIdle()
        val tracks = app.controllers.tracks
        // 10 s, cut to 5 s, then zoomed in around a selection.
        tracks.select(FrameRange(0, 240_000))
        waitForIdle()
        onNodeWithTag("tracks_trim").performClick()
        tracks.select(FrameRange(48_000, 96_000))
        waitForIdle()
        onNodeWithTag("zoom_in").performClick()
        onNodeWithTag("play_take").performClick()
        waitForIdle()
        val before = tracks.state.value
        assertTrue(before.playing)
        assertTrue(before.view.end - before.view.first < before.whole)

        val sizes = listOf(360 to 480, 1920 to 1000, 839 to 640, 1000 to 640)
        for ((width, height) in sizes) {
            resize(width, height)
            onNodeWithTag("tracks").assertIsDisplayed()
            onNodeWithTag("waveform").assertIsDisplayed()
            assertEquals(before, tracks.state.value)
            assertTrue(app.player.playing)
        }

        onNodeWithTag("tracks_back").performClick()
        waitForIdle()
        for ((width, height) in sizes) {
            resize(width, height)
            onNodeWithTag("question_close").assertExists()
        }
        onNodeWithTag("question_cancel").performClick()
        waitForIdle()
        assertEquals(before.copy(playing = tracks.state.value.playing), tracks.state.value)
        onNodeWithTag("tracks_undo").assertIsEnabled()
    }
}

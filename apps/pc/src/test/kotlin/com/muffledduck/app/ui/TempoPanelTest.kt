package com.muffledduck.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.record.Recording
import com.muffledduck.app.tracks.Tool
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksProblem
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.ui.tracks.SecondLine
import com.muffledduck.app.ui.tracks.TempoRows
import com.muffledduck.app.ui.tracks.ToolsButton
import com.muffledduck.app.ui.tracks.TrackWaveform
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SECOND = TICKS_PER_SECOND.toLong()
/** The guitar has 120 BPM. */
private const val UNREADABLE = "Type a tempo from 84 to 180 BPM."

/** The window with the panel of the Tempo tool, and the drag of a track's end (design 008, part 3). */
@OptIn(ExperimentalTestApi::class)
class TempoPanelTest {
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

    /**
     * Two tracks of 10 s: the guitar, which is the current one, from 2 s, and the sax from 10 s. The view is the first
     * [seconds] of the 20 s, so that a release leaves it where it is. The Tempo tool is open.
     */
    private fun onTwoTracks(seconds: Long = 16, block: TracksApp.(DesktopComposeUiTest) -> Unit) =
        onTheWindow(open = listOf("guitar_E2", "sax solo")) { ui ->
            with(ui) {
                val (guitar, sax) = state.tracks.map { it.id }
                tracks.moveTo(guitar, 2 * SECOND)
                tracks.moveTo(sax, 10 * SECOND)
                tracks.choose(guitar)
                tracks.show(FrameRange(0, seconds * SECOND))
                tracks.openTempo()
                waitForIdle()
                block(this)
            }
        }

    private fun TracksApp.tapOn(ui: DesktopComposeUiTest, tag: String) = with(ui) {
        onNodeWithTag(tag).performScrollTo().performClick()
        waitForIdle()
    }

    private fun DesktopComposeUiTest.toggled(tag: String): ToggleableState =
        onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.ToggleableState]

    // The menu and the panel

    @Test
    fun tempoIsInToolsAndItsLineSaysATempoThatIsSet() = onTheWindow { ui ->
        with(ui) {
            click("tracks_tools")
            onNodeWithTag("tools_tempo").assertTextEquals("Tempo")
            val tops = listOf("tools_repeat", "tools_volume", "tools_tempo", "tools_autotune")
                .map { onNodeWithTag(it).fetchSemanticsNode().boundsInWindow.top }
            assertEquals(tops.sorted(), tops)
            assertEquals(ToggleableState.Off, toggled("tracks_tools"))
            click("tools_tempo")
            assertEquals(Tool.Tempo, state.tool)
            gone("tracks_tools", "tracks_start")
            tracks.setTempo(9_600)
            waitForIdle()
            tapOn(this, "tempo_done")
            assertNull(state.tool)
            assertEquals("Done keeps the tempo", 9_600, current.tempo)
            assertEquals(ToggleableState.On, toggled("tracks_tools"))
            click("tracks_tools")
            onNodeWithTag("tools_tempo").assertTextEquals("Tempo · 96%")
            // Not offered with a selection.
            tracks.select(FrameRange(48_000, 96_000))
            waitForIdle()
            gone("tracks_tools", "tools_tempo")
        }
    }

    @Test
    fun thePanelSaysTheTempoAndHasItsSpokenLabels() = onTheWindow { ui ->
        with(ui) {
            tracks.openTempo()
            waitForIdle()
            onNodeWithTag("tempo_value").assertTextEquals("120 BPM", "100%")
                .assertContentDescriptionEquals("Tempo of guitar_E2, 120 BPM, 100%, change")
            onNodeWithTag("tempo_more").assertIsDisplayed()
            text("tracks_info", "120.0 BPM")
            onNodeWithTag("tempo_minus").assertContentDescriptionEquals("Slower")
            onNodeWithTag("tempo_plus").assertContentDescriptionEquals("Faster")
            onNodeWithTag("tempo_mark").assertTextEquals("Mark a beat")
            onNodeWithTag("tempo_done").assertTextEquals("Done")
            // The slider and its words went with the drag (design 010).
            gone("tempo_slider")
            onNodeWithText("Slower").assertDoesNotExist()
            val value = onNodeWithTag("tempo_value").fetchSemanticsNode().config
            assertEquals(LiveRegionMode.Polite, value[SemanticsProperties.LiveRegion])
            val line = onNodeWithTag("tracks_info").fetchSemanticsNode().config
            assertEquals("the second line is read aloud", LiveRegionMode.Polite, line[SemanticsProperties.LiveRegion])
            // No selection is made in this tool, so none is offered.
            val actions = onNodeWithTag("waveform").fetchSemanticsNode().config[SemanticsActions.CustomActions]
            assertEquals(emptyList<String>(), actions.map { it.label })
        }
    }

    @Test
    fun minusAndPlusGoToTheNextWholeBpmAndAHeldButtonIsOneStepOfUndo() = onTheWindow { ui ->
        with(ui) {
            tracks.openTempo()
            waitForIdle()
            tapOn(this, "tempo_plus")
            assertEquals(10_083, current.tempo)
            onNodeWithTag("tempo_value").assertTextEquals("121 BPM", "100.83%")
            tapOn(this, "tempo_minus")
            tapOn(this, "tempo_minus")
            assertEquals(9_917, current.tempo)
            mainClock.autoAdvance = false
            onNodeWithTag("tempo_plus").performMouseInput {
                moveTo(center)
                press()
            }
            passes(300)
            passes(1100)
            onNodeWithTag("tempo_plus").performMouseInput { release() }
            mainClock.advanceTimeByFrame()
            passes(500)
            mainClock.autoAdvance = true
            waitForIdle()
            val first = current.tempo
            assertTrue("$first", first >= 10_030)
            mainClock.autoAdvance = false
            onNodeWithTag("tempo_plus").performMouseInput {
                moveTo(center)
                press()
            }
            passes(1400)
            onNodeWithTag("tempo_plus").performMouseInput { release() }
            mainClock.advanceTimeByFrame()
            passes(500)
            mainClock.autoAdvance = true
            waitForIdle()
            assertTrue("${current.tempo}", current.tempo > first)
            click("tracks_undo")
            assertEquals("one press is one step", first, current.tempo)
            click("tracks_undo")
            assertEquals(9_917, current.tempo)
        }
    }

    // The release can come at any moment of the 100 ms between two steps: nothing more may step after it.
    @Test
    fun nothingStepsAfterTheReleaseOfAHeldButton() = onTheWindow { ui ->
        with(ui) {
            tracks.openTempo()
            waitForIdle()
            val late = mutableListOf<String>()
            for (offset in 0L until 104L step 8) {
                val before = current.tempo
                mainClock.autoAdvance = false
                onNodeWithTag("tempo_plus").performMouseInput {
                    moveTo(center)
                    press()
                }
                passes(800)
                mainClock.advanceTimeBy(offset, ignoreFrameDuration = true)
                val atTheRelease = current.tempo
                onNodeWithTag("tempo_plus").performMouseInput { release() }
                passes(300)
                mainClock.autoAdvance = true
                waitForIdle()
                assertTrue("the button repeated", atTheRelease > before + 10)
                val after = current.tempo
                click("tracks_undo")
                if (after != atTheRelease || current.tempo != before) {
                    late.add("at $offset ms: $atTheRelease became $after, undo gave ${current.tempo} for $before")
                    tracks.setTempo(before)
                    waitForIdle()
                }
            }
            println(late.joinToString("\n"))
            assertEquals(emptyList<String>(), late)
        }
    }

    @Test
    fun minusAndPlusStopAtTheLimits() = onTheWindow { ui ->
        with(ui) {
            tracks.openTempo()
            tracks.setTempo(7_000)
            waitForIdle()
            disabled("tempo_minus")
            enabled("tempo_plus")
            tracks.setTempo(15_000)
            waitForIdle()
            disabled("tempo_plus")
            enabled("tempo_minus")
        }
    }

    /** A track that ends at 31 minutes cannot be slower, at whatever tempo it is. */
    @Test
    fun minusStopsWhereTheTrackWouldEndTooLate() = onTheWindow { ui ->
        with(ui) {
            tracks.moveTo(current.id, 40 * 60 * SECOND)
            tracks.openTempo()
            waitForIdle()
            disabled("tempo_minus")
            enabled("tempo_plus")
        }
    }

    /** As Repeat and Volume: nothing is done to a sound of a project that is missing. */
    @Test
    fun aTrackWithoutItsSoundHasNoTempoToSet() {
        val track = Track(1, Recording("s", File("s.wav"), 1, 4_000), 48_000, 192_000, 2_400, 1f)
        val state = TracksState(
            tracks = listOf(track), currentId = 1, tool = Tool.Tempo,
            view = FrameRange(0, 4 * SECOND), unopened = setOf(track.recording.file),
            // It has a shape: only that it did not open keeps the tempo from it.
            shapes = mapOf(1 to FloatArray(0)),
        )
        val window = TracksApp()
        runDesktopComposeUiTest {
            setContent {
                MaterialTheme {
                    Column {
                        TempoRows(window.tracks, state, track) {}
                        ToolsButton(window.tracks, state.copy(tool = null), track, 440f)
                    }
                }
            }
            for (tag in listOf("tempo_mark", "tempo_minus", "tempo_value", "tempo_plus", "tempo_more")) {
                onNodeWithTag(tag).assertIsNotEnabled()
            }
            onNodeWithTag("tracks_tools").performClick()
            waitForIdle()
            onNodeWithTag("tools_tempo").assertIsNotEnabled()
        }
    }

    @Test
    fun aTypedTempoIsSetAndAnUnreadableOneIsSaidAndChangesNothing() = onTheWindow { ui ->
        with(ui) {
            tracks.openTempo()
            waitForIdle()
            fun type(text: String) {
                tapOn(this, "tempo_value")
                onNodeWithTag("tempo_field").performTextReplacement(text)
                click("tempo_ok")
            }
            type("103,5")
            assertEquals(8_625, current.tempo)
            gone("tempo_dialog")
            onNodeWithTag("tempo_value").assertTextEquals("103.5 BPM", "86.25%")
            type("200")
            text("tempo_problem", UNREADABLE)
            assertEquals(8_625, current.tempo)
            onNodeWithTag("tempo_field").performTextReplacement("104")
            gone("tempo_problem")
            click("tempo_ok")
            assertEquals(8_667, current.tempo)
            // Confirmed as shown, it only closes.
            tapOn(this, "tempo_value")
            click("tempo_ok")
            gone("tempo_dialog")
            click("tracks_undo")
            assertEquals(8_625, current.tempo)
            tapOn(this, "tempo_value")
            tracks.closeTool()
            waitForIdle()
            gone("tempo_dialog")
        }
    }

    // The BPM (design 010, slice 4)

    @Test
    fun withoutATempoTheBpmReadsADashAndIsDisabled() = onTheWindow { ui ->
        with(ui) {
            beats.noBeat.add(recording("guitar_E2").file)
            tracks.openTempo()
            tracks.setTempo(10_400)
            waitForIdle()
            onNodeWithTag("tempo_value").assertTextEquals("\u2013 BPM", "104%")
                .assertContentDescriptionEquals("Tempo of guitar_E2, \u2013 BPM, 104%, change")
            disabled("tempo_value", "tempo_minus", "tempo_plus")
            // A track stretched before, as of an older project, can still go back.
            tapOn(this, "tempo_more")
            onNodeWithTag("tempo_double").assertTextEquals("Count double").assertIsNotEnabled()
            click("tempo_original")
            assertEquals(10_000, current.tempo)
        }
    }

    @Test
    fun originalTempoIsInTheMenuAndIsATempoSetByHand() = onTheWindow { ui ->
        with(ui) {
            tracks.openTempo()
            waitForIdle()
            tapOn(this, "tempo_more")
            onNodeWithTag("tempo_original").assertTextEquals("Original tempo").assertIsNotEnabled()
            // The menu goes with the tool.
            tracks.closeTool()
            waitForIdle()
            gone("tempo_original")
            tracks.openTempo()
            tracks.setTempo(9_000)
            waitForIdle()
            tapOn(this, "tempo_more")
            click("tempo_original")
            gone("tempo_original")
            assertEquals(10_000, current.tempo)
            assertEquals(setOf(current.id), state.byHand)
            click("tracks_undo")
            assertEquals(9_000, current.tempo)
        }
    }

    @Test
    fun countDoubleAndCountHalfSayTheBpmThatTheyGive() = onTheWindow { ui ->
        with(ui) {
            tracks.openTempo()
            waitForIdle()
            tapOn(this, "tempo_more")
            onNodeWithTag("tempo_half").assertTextEquals("Count half \u00B7 60 BPM")
            onNodeWithTag("tempo_double").assertTextEquals("Count double \u00B7 240 BPM")
            click("tempo_double")
            gone("tempo_double")
            onNodeWithTag("tempo_value").assertTextEquals("240 BPM", "100%")
            tapOn(this, "tempo_more")
            click("tempo_half")
            onNodeWithTag("tempo_value").assertTextEquals("120 BPM", "100%")
        }
    }

    // The second line

    @Test
    fun theSecondLineSaysWhatToMarkWhileThereIsNoTempo() = onTheWindow { ui ->
        with(ui) {
            val mark = "No clear beat in guitar_E2. Mark two beats."
            beats.noBeat.add(recording("guitar_E2").file)
            tracks.openTempo()
            waitForIdle()
            text("tracks_info", mark)
            // A track stretched before, as of an older project.
            tracks.setTempo(10_400)
            waitForIdle()
            text("tracks_info", mark)
            tapOn(this, "tempo_more")
            click("tempo_original")
            text("tracks_info", mark)
        }
    }

    @Test
    fun thePreparationIsSaidAfterAnErrorAndBeforeTheOtherTexts() = runDesktopComposeUiTest {
        val track = Track(1, Recording("s", File("s.wav"), 1, 1000), 48_000, 192_000, 2_400, 1f)
        val preparing = TracksState(tracks = listOf(track), currentId = 1, tool = Tool.Tempo, preparing = 40)
        var shown by mutableStateOf(preparing)
        setContent { MaterialTheme { SecondLine(shown) } }
        fun says(state: TracksState, expected: String) {
            shown = state
            waitForIdle()
            onNodeWithTag("tracks_info").assertTextEquals(expected)
        }
        says(preparing, "Preparing the sound… 40%")
        says(preparing.copy(finding = 10), "Preparing the sound… 40%")
        says(preparing.copy(savedAs = "a"), "Preparing the sound… 40%")
        says(preparing.copy(problem = TracksProblem.CannotPlay), "Cannot be played now.")
        says(preparing.copy(blocked = true), "Stop recording to edit.")
        says(preparing.copy(preparing = null), " ")
    }

    // The lane

    @Test
    fun theLaneSaysATempoThatIsNotHundredPercent() = onTheWindow { ui ->
        with(ui) {
            val lane = "lane_${current.id}"
            fun spoken() = onNodeWithTag(lane).fetchSemanticsNode().config[SemanticsProperties.ContentDescription]
                .joinToString()
            fun nameRow() = image(lane).let { picture -> (0 until 16).flatMap { y -> (0 until 400).map { picture[it, y] } } }
            assertTrue(spoken(), "tempo" !in spoken())
            val plain = nameRow()
            tracks.openTempo()
            tracks.setTempo(10_420)
            waitForIdle()
            assertEquals("guitar_E2, starts at 0:00.00, 0:09.60 long, tempo 104.2%", spoken())
            assertNotEquals("and it is written after the name", plain, nameRow())
        }
    }

    // One finger (design 010)

    @Test
    fun oneFingerScrollsTheTimeAndStretchesNothing() = onTwoTracks(seconds = 8) { ui ->
        with(ui) {
            val cursor = tracks.cursor.value
            // 4 s of the view to the left: the time goes on by 4 s.
            drag(this, 6, 2)
            // Less the slop, by which the time does not leap.
            assertEquals(3.6, state.view.first.toDouble() / SECOND, 0.4)
            assertEquals(8 * SECOND, state.view.end - state.view.first)
            assertEquals(10_000, current.tempo)
            assertEquals("a scroll is no tap", cursor, tracks.cursor.value)
            assertNull(state.selection)
            // Back, and not past the start.
            drag(this, 5, 11)
            assertEquals(FrameRange(0, 8 * SECOND), state.view)
        }
    }

    // Playing, the view turns its pages; not under a finger that scrolls it.
    @Test
    fun theViewTurnsNoPageUnderAFingerThatScrolls() = onTwoTracks(seconds = 8) { ui ->
        with(ui) {
            playFromThreeSeconds(this)
            drag(this, 6, 5, then = {})
            val held = state.view
            playOnBySixSeconds(this)
            assertEquals(held, state.view)
            onNodeWithTag("waveform").performTouchInput { up() }
            waitForIdle()
        }
    }

    @Test
    fun theViewTurnsNoPageUnderAFingerThatDragsWithTheVolumeTool() = onTwoTracks(seconds = 8) { ui ->
        with(ui) {
            tracks.closeTool()
            tracks.openVolume()
            // From 3 s to 11.5 s of the time line: all of it plays.
            tracks.select(FrameRange(48_000, 456_000))
            waitForIdle()
            assertEquals(Tool.Volume, state.tool)
            playFromThreeSeconds(this)
            onNodeWithTag("waveform").performTouchInput {
                down(Offset(positionIn(this, 5), centerY))
                moveBy(Offset(0f, -50f))
                moveBy(Offset(0f, -50f))
            }
            playOnBySixSeconds(this)
            assertEquals(FrameRange(0, 8 * SECOND), state.view)
            onNodeWithTag("waveform").performTouchInput { up() }
            waitForIdle()
            assertEquals("it follows again", 8 * SECOND, state.view.first)
        }
    }

    private fun TracksApp.playFromThreeSeconds(ui: DesktopComposeUiTest) = with(ui) {
        // With the Volume tool the selection has put the cursor there.
        if (state.tool != Tool.Volume) {
            tracks.tap(3 * SECOND)
        }
        tracks.play()
        waitFor("the sound plays") { state.playing && app.player.playing }
    }

    /** The cursor goes on to 9 s, beyond a view of 8 s. The player reports its place in real time. */
    private fun TracksApp.playOnBySixSeconds(ui: DesktopComposeUiTest) = with(ui) {
        app.player.positionMs += 6_000
        waitFor("the cursor follows the sound") { tracks.cursor.value >= 9 * SECOND }
        waitForIdle()
    }

    /** From the review of task 15: a gesture on a sound whose tempo changed is on another time line. */
    @Test
    fun aSelectionBeingDraggedIsGivenUpWhenTheTempoChanges() = onTwoTracks { ui ->
        with(ui) {
            tracks.setTempo(8_000)
            tracks.closeTool()
            waitForIdle()
            drag(this, 6, 7, then = {})
            assertTrue(state.selection != null)
            tracks.undo()
            waitForIdle()
            assertEquals(10_000, current.tempo)
            val left = state.selection
            onNodeWithTag("waveform").performTouchInput {
                moveTo(Offset(positionIn(this, 9), height / 2f))
                up()
            }
            waitForIdle()
            assertEquals(left, state.selection)
        }
    }

    @Test
    fun aTapMovesTheCursorAndADragUpOrDownDoesNothing() = onTwoTracks { ui ->
        with(ui) {
            onNodeWithTag("waveform").performTouchInput {
                down(Offset(positionIn(this, 5), height / 2f))
                up()
            }
            waitForIdle()
            val cursor = tracks.cursor.value
            assertEquals(5.0, cursor.toDouble() / SECOND, 0.05)
            val plain = image("waveform")
            onNodeWithTag("waveform").performTouchInput {
                down(Offset(positionIn(this, 6), height * 0.2f))
                moveTo(Offset(positionIn(this, 6), height * 0.8f))
            }
            waitForIdle()
            assertEquals("no line", emptyList<Int>(), image("waveform").columnsThatDiffer(plain, 0 until plain.height))
            onNodeWithTag("waveform").performTouchInput { up() }
            waitForIdle()
            assertEquals(cursor, tracks.cursor.value)
            assertEquals(10_000, current.tempo)
            assertNull(state.selection)
        }
    }

    @Test
    fun theWheelZoomsAndTheMouseScrolls() = onTwoTracks { ui ->
        with(ui) {
            onNodeWithTag("waveform").performMouseInput {
                moveTo(center)
                scroll(1f)
            }
            waitForIdle()
            assertNotEquals(FrameRange(0, 16 * SECOND), state.view)
            tracks.show(FrameRange(0, 8 * SECOND))
            waitForIdle()
            val node = onNodeWithTag("waveform").fetchSemanticsNode().size
            onNodeWithTag("waveform").performMouseInput {
                moveTo(Offset(across(node.width, 6 * SECOND, state.view), node.height / 2f))
                press()
                moveTo(Offset(across(node.width, 5 * SECOND, state.view), node.height / 2f))
                release()
            }
            waitForIdle()
            assertEquals(1.0, state.view.first.toDouble() / SECOND, 0.1)
            assertEquals(10_000, current.tempo)
        }
    }

    @Test
    fun aDragInTheListStillMovesTheTrackAndTheToolStaysOpen() = onTwoTracks { ui ->
        with(ui) {
            onNodeWithTag("lane_${current.id}").performTouchInput {
                down(Offset(width * 0.3f, centerY))
                moveTo(Offset(width * 0.4f, centerY))
                moveTo(Offset(width * 0.5f, centerY))
                up()
            }
            waitForIdle()
            assertTrue(current.start > 2 * SECOND)
            assertEquals(10_000, current.tempo)
            assertEquals(Tool.Tempo, state.tool)
            click("tracks_undo")
            assertEquals(2 * SECOND, current.start)
            assertEquals(Tool.Tempo, state.tool)
        }
    }

    // Every control, in both layouts (AC35)

    private fun allReachedAt(width: Int, height: Int, fontScale: Float = 1f) =
        onTheWindow(width, height, fontScale = fontScale, open = listOf("guitar_E2", "sax solo", "drums")) { ui ->
            with(ui) {
                val before = onNodeWithTag("tracks_panel").fetchSemanticsNode().size.height
                tracks.openTempo()
                tracks.setTempo(10_375)
                waitForIdle()
                for (tag in listOf("tempo_mark", "tempo_minus", "tempo_value", "tempo_plus", "tempo_match", "tempo_done", "tracks_reference")) {
                    onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
                }
                // In portrait the panel keeps its height (design 008).
                if (width < height) {
                    assertEquals(before, onNodeWithTag("tracks_panel").fetchSemanticsNode().size.height)
                }
                picture("tempo_${width}x${height}_$fontScale")
            }
        }

    @Test
    fun everyControlIsReachedAt360x640() = allReachedAt(360, 640)

    @Test
    fun everyControlIsReachedInLandscape() = allReachedAt(640, 360)

    @Test
    fun everyControlIsReachedWithLargeText() = allReachedAt(360, 640, 1.5f)

    // Helpers

    private fun DesktopComposeUiTest.image(tag: String): PixelMap = onNodeWithTag(tag).captureToImage().toPixelMap()

    private fun PixelMap.columnsThatDiffer(other: PixelMap, rows: IntRange): List<Int> =
        (0 until width).filter { x -> rows.any { this[x, it] != other[x, it] } }

    /** One finger on the large view from [from] to [to] seconds of the view, in two moves, then [then]. */
    private fun TracksApp.drag(
        ui: DesktopComposeUiTest,
        from: Long,
        to: Long,
        then: TouchInjectionScope.() -> Unit = { up() },
    ) = with(ui) {
        onNodeWithTag("waveform").performTouchInput {
            down(Offset(positionIn(this, from), height / 2f))
            moveTo(Offset((positionIn(this, from) + positionIn(this, to)) / 2, height / 2f))
            moveTo(Offset(positionIn(this, to), height / 2f))
            then()
        }
        waitForIdle()
    }

    /** Where [seconds] of the view is across the large view that [touch] is on. */
    private fun TracksApp.positionIn(touch: TouchInjectionScope, seconds: Long): Float =
        across(touch.width, seconds * SECOND, state.view)
}

/** Where [ticks] of [view] is across a node that is [width] px wide, with the margins of 24 dp. */
private fun across(width: Int, ticks: Long, view: FrameRange): Float =
    24 + (ticks - view.first).toFloat() / (view.end - view.first) * (width - 48)

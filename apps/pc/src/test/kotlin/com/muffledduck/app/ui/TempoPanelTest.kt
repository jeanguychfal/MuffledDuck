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
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.tracks.FASTEST_TEMPO
import com.muffledduck.app.record.Recording
import com.muffledduck.app.tracks.TICKS_PER_SECOND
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
private const val HINT = "Drag a beat under the same beat of another track."
private const val UNREADABLE = "Type a percentage from 70 to 150."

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
            onNodeWithTag("tempo_value").assertTextEquals("100%")
                .assertContentDescriptionEquals("Tempo of guitar_E2, 100%, change")
            onNodeWithTag("tempo_minus").assertContentDescriptionEquals("Slower")
            onNodeWithTag("tempo_plus").assertContentDescriptionEquals("Faster")
            onNodeWithTag("tempo_slider").assertContentDescriptionEquals("Tempo of guitar_E2, 100%")
            onNodeWithTag("tempo_done").assertTextEquals("Done")
            onNodeWithText("Slower").assertIsDisplayed()
            onNodeWithText("Faster").assertIsDisplayed()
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
    fun minusAndPlusStepByATenthAndAHeldButtonIsOneStepOfUndo() = onTheWindow { ui ->
        with(ui) {
            tracks.openTempo()
            waitForIdle()
            tapOn(this, "tempo_plus")
            assertEquals(10_010, current.tempo)
            onNodeWithTag("tempo_value").assertTextEquals("100.1%")
            tapOn(this, "tempo_minus")
            tapOn(this, "tempo_minus")
            assertEquals(9_990, current.tempo)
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
            assertEquals(9_990, current.tempo)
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
        var held = false
        val window = TracksApp()
        runDesktopComposeUiTest {
            setContent {
                MaterialTheme {
                    Column {
                        TrackWaveform(
                            state, window.tracks.cursor, {}, {}, {}, {}, Modifier.height(200.dp),
                            onTempoDrag = { held = held || it != null },
                        )
                        TempoRows(window.tracks, state, track) {}
                        ToolsButton(window.tracks, state.copy(tool = null), track, 440f)
                    }
                }
            }
            onNodeWithTag("waveform").performTouchInput {
                down(center)
                moveTo(Offset(width * 0.75f, centerY))
                up()
            }
            waitForIdle()
            assertTrue("no drag", !held)
            for (tag in listOf("tempo_minus", "tempo_value", "tempo_plus", "tempo_slider")) {
                onNodeWithTag(tag).assertIsNotEnabled()
            }
            onNodeWithTag("tracks_tools").performClick()
            waitForIdle()
            onNodeWithTag("tools_tempo").assertIsNotEnabled()
        }
    }

    @Test
    fun theSliderGoesByWholePercentAndOneUseIsOneStep() = onTheWindow { ui ->
        with(ui) {
            tracks.openTempo()
            tracks.setTempo(10_420)
            waitForIdle()
            onNodeWithTag("tempo_slider").performSemanticsAction(SemanticsActions.SetProgress) { it(93.4f) }
            waitForIdle()
            assertEquals(9_300, current.tempo)
            onNodeWithTag("tempo_slider").performTouchInput {
                down(center)
                moveTo(Offset(width * 0.6f, centerY))
                moveTo(Offset(width * 0.75f, centerY))
                up()
            }
            waitForIdle()
            assertTrue("${current.tempo}", current.tempo in 11_000..14_000 && current.tempo % 100 == 0)
            click("tracks_undo")
            assertEquals("the whole use of the slider is one step", 9_300, current.tempo)
            click("tracks_undo")
            assertEquals("and the use before it another", 10_420, current.tempo)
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
            type("103,75")
            assertEquals(10_375, current.tempo)
            gone("tempo_dialog")
            onNodeWithTag("tempo_value").assertTextEquals("103.75%")
            type("200")
            text("tempo_problem", UNREADABLE)
            assertEquals(10_375, current.tempo)
            onNodeWithTag("tempo_field").performTextReplacement("104")
            gone("tempo_problem")
            click("tempo_ok")
            assertEquals(10_400, current.tempo)
            // Confirmed as shown, it only closes.
            tapOn(this, "tempo_value")
            click("tempo_ok")
            gone("tempo_dialog")
            click("tracks_undo")
            assertEquals(10_375, current.tempo)
            tapOn(this, "tempo_value")
            tracks.closeTool()
            waitForIdle()
            gone("tempo_dialog")
        }
    }

    // The second line

    @Test
    fun theSecondLineSaysHowLongTheTrackHasBecome() = onTheWindow { ui ->
        with(ui) {
            tracks.openTempo()
            waitForIdle()
            text("tracks_info", HINT)
            tracks.setTempo(12_500)
            waitForIdle()
            text("tracks_info", "0:08.00 long instead of 0:10.00")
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
        says(preparing.copy(preparing = null), HINT)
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

    // The drag (AC29, AC37)

    @Test
    fun whatWasUnderTheFingerIsUnderItAtTheReleaseAndNothingIsSelected() = onTwoTracks { ui ->
        with(ui) {
            var to = 0f
            var width = 0
            drag(this, 6, 7, then = {
                to = positionIn(this, 7)
                width = this.width
                up()
            })
            // The moment 4 s into the track is now heard 5 s after its start.
            assertEquals(8_000.0, current.tempo.toDouble(), 30.0)
            val heard = 2 * SECOND + 4 * SECOND * 10_000 / current.tempo
            assertEquals(to, across(width, heard, state.view), 1f)
            assertNull(state.selection)
            assertEquals(2 * SECOND, current.start)
            assertEquals(Tool.Tempo, state.tool)
            click("tracks_undo")
            assertEquals("one drag is one step", 10_000, current.tempo)
        }
    }

    @Test
    fun theWaveformAndTheLaneFollowTheFinger() = onTwoTracks { ui ->
        with(ui) {
            val lane = "lane_${current.id}"
            // At 13.5 s: past the end of the track at 100 %, inside it at 80 %.
            fun drawn(tag: String) = image(tag).let { picture ->
                val x = across(picture.width, 27 * SECOND / 2, state.view).toInt()
                (picture.height / 3 until picture.height).map { picture[x, it] }
            }
            val plain = drawn("waveform")
            val plainLane = drawn(lane)
            drag(this, 6, 7, then = {})
            val during = drawn("waveform")
            val duringLane = drawn(lane)
            assertNotEquals("the large view", plain, during)
            assertNotEquals("the lane", plainLane, duringLane)
            assertEquals("nothing is set yet", 10_000, current.tempo)
            assertEquals("the view does not move", FrameRange(0, 16 * SECOND), state.view)
            onNodeWithTag("tempo_value").assertTextEquals("80%")
            onNodeWithTag("waveform").performTouchInput { up() }
            waitForIdle()
            assertEquals("and as shown at the release", during, drawn("waveform"))
            assertEquals(duringLane, drawn(lane))
        }
    }

    /**
     * The drag from [from] to [to] seconds: the dotted line is at [held] ticks in the large view and across every lane,
     * and at the release it is all that goes.
     */
    private fun lineAt(from: Long, to: Long, held: Long, tempo: Int) = onTwoTracks { ui ->
        with(ui) {
            drag(this, from, to, then = {})
            val during = image("waveform")
            val duringLanes = image("lanes_line")
            onNodeWithTag("waveform").performTouchInput { up() }
            waitForIdle()
            assertEquals(tempo.toDouble(), current.tempo.toDouble(), 30.0)
            val after = image("waveform")
            val x = across(after.width, held, state.view)
            val columns = during.columnsThatDiffer(after, 0 until after.height)
            assertTrue("no line in the large view", columns.isNotEmpty())
            assertTrue("$columns, not at $x", columns.all { abs(it + 0.5f - x) <= 2f })
            val lanes = image("lanes_line")
            val top = onNodeWithTag("lanes_line").fetchSemanticsNode().boundsInRoot.top
            for (track in state.tracks) {
                val bounds = onNodeWithTag("lane_${track.id}").fetchSemanticsNode().boundsInRoot
                val rows = (bounds.top - top).toInt() until (bounds.bottom - top).toInt()
                val inLane = duringLanes.columnsThatDiffer(lanes, rows)
                val at = across(lanes.width, held, state.view)
                assertTrue("no line in the lane of ${track.recording.name}", inLane.isNotEmpty())
                assertTrue("$inLane, not at $at", inLane.all { abs(it + 0.5f - at) <= 2f })
            }
        }
    }

    @Test
    fun aDottedLineCrossesAllAtTheFinger() = lineAt(6, 7, held = 7 * SECOND, tempo = 8_000)

    /** 150 % is the most: what is held stays at 2 s + 4 s / 1.5, not under the finger at 2.5 s. */
    @Test
    fun atALimitTheLineIsAtWhatIsHeld() =
        lineAt(6, 3, held = 2 * SECOND + 4 * SECOND * 10_000 / 15_000, tempo = 15_000)

    @Test
    fun aDragThatBeginsBeforeTheTrackHoldsNothing() = onTwoTracks { ui ->
        with(ui) {
            val plain = image("waveform")
            drag(this, 1, 7, then = {})
            assertEquals("no line", emptyList<Int>(), image("waveform").columnsThatDiffer(plain, 0 until plain.height))
            onNodeWithTag("waveform").performTouchInput { up() }
            waitForIdle()
            assertEquals(10_000, current.tempo)
            assertEquals(0L, tracks.cursor.value)
        }
    }

    /** A zoomed view stays where it is; one that showed the whole time line shows it whole again, as after an edit. */
    @Test
    fun atTheReleaseAWholeViewIsWholeAgainAndAZoomedOneStays() = onTwoTracks { ui ->
        with(ui) {
            drag(this, 6, 7)
            assertEquals(FrameRange(0, 16 * SECOND), state.view)
            // The sax, which ends last.
            tracks.choose(state.tracks[1].id)
            val before = state.whole
            tracks.show(FrameRange(0, before))
            waitForIdle()
            drag(this, 14, 16, then = {})
            assertEquals("not under the finger", FrameRange(0, before), state.view)
            onNodeWithTag("waveform").performTouchInput { up() }
            waitForIdle()
            assertTrue(state.whole > before)
            assertEquals(FrameRange(0, state.whole), state.view)
        }
    }

    // A view never goes past the time line: after the release a zoomed one moves only by the least that keeps it in.
    @Test
    fun atTheReleaseAZoomedViewNearTheEndStaysInsideTheTimeLine() = onTheWindow { ui ->
        with(ui) {
            tracks.openTempo()
            tracks.show(FrameRange(5 * SECOND, 10 * SECOND))
            waitForIdle()
            drag(this, 8, 7)
            // 8 s in 7: the track of 10 s now lasts 8.75 s.
            assertEquals(11_429, current.tempo)
            assertEquals(8.75, state.whole.toDouble() / SECOND, 0.01)
            assertEquals(FrameRange(state.whole - 5 * SECOND, state.whole), state.view)
        }
    }

    @Test
    fun atTheReleaseAZoomedViewWithRoomDoesNotMove() = onTheWindow { ui ->
        with(ui) {
            tracks.openTempo()
            tracks.show(FrameRange(SECOND, 5 * SECOND))
            waitForIdle()
            drag(this, 4, 2)
            assertEquals(FASTEST_TEMPO, current.tempo)
            assertEquals(FrameRange(SECOND, 5 * SECOND), state.view)
        }
    }

    @Test
    fun aDragOutAndBackToItsStartIsNoStepOfUndo() = onTwoTracks { ui ->
        with(ui) {
            val sax = state.tracks[1]
            drag(this, 6, 7, then = {
                moveTo(Offset(positionIn(this, 6), height / 2f))
                up()
            })
            assertEquals(10_000, current.tempo)
            // The last step is still the one before the drag: the sax was moved.
            click("tracks_undo")
            assertNotEquals(sax.start, state.tracks[1].start)
        }
    }

    @Test
    fun inAZoomedAndScrolledViewWhatWasHeldIsUnderTheFinger() = onTwoTracks { ui ->
        with(ui) {
            tracks.show(FrameRange(4 * SECOND, 12 * SECOND))
            waitForIdle()
            // 4 s of the track in 5 s.
            drag(this, 6, 7)
            assertEquals(8_000, current.tempo)
            assertEquals(FrameRange(4 * SECOND, 12 * SECOND), state.view)
        }
    }

    // Playing, the view turns its pages; not under a finger that drags, or the release would give another tempo.
    @Test
    fun theViewTurnsNoPageUnderAFingerThatDragsTheTempo() = onTwoTracks(seconds = 8) { ui ->
        with(ui) {
            playFromThreeSeconds(this)
            drag(this, 6, 7, then = {})
            onNodeWithTag("tempo_value").assertTextEquals("80%")
            playOnBySixSeconds(this)
            assertEquals(FrameRange(0, 8 * SECOND), state.view)
            onNodeWithTag("waveform").performTouchInput { up() }
            waitForIdle()
            assertEquals("what was previewed", 8_000, current.tempo)
            assertEquals("it follows again", 8 * SECOND, state.view.first)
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

    @Test
    fun aDragToTheStartOfTheTrackGivesTheFastest() = onTwoTracks { ui ->
        with(ui) {
            drag(this, 6, 1) { up() }
            assertEquals(15_000, current.tempo)
        }
    }

    @Test
    fun aDragGivenUpChangesNothingAndLeavesNoLine() = onTwoTracks { ui ->
        with(ui) {
            val plain = image("waveform")
            val lanes = image("lanes_line")
            fun unchanged(how: String) {
                assertEquals(how, 10_000, current.tempo)
                onNodeWithTag("tempo_value").assertTextEquals("100%")
                val all = 0 until plain.height
                assertEquals(how, emptyList<Int>(), image("waveform").columnsThatDiffer(plain, all))
                assertEquals(how, emptyList<Int>(), image("lanes_line").columnsThatDiffer(lanes, 0 until lanes.height))
            }
            drag(this, 6, 7, then = { down(1, Offset(width * 0.8f, height / 2f)) })
            // Already, with both fingers still down.
            onNodeWithTag("tempo_value").assertTextEquals("100%")
            onNodeWithTag("waveform").performTouchInput {
                up(1)
                up(0)
            }
            waitForIdle()
            assertEquals(FrameRange(0, 16 * SECOND), state.view)
            unchanged("a second finger")
        }
    }

    @Test
    fun aDragDuringWhichSomethingElseHappensChangesNothing() {
        for ((what, happens) in listOf<Pair<String, TracksApp.(DesktopComposeUiTest) -> Unit>>(
            "a take" to { ui -> with(ui) { takeStarts() } },
            "the tool closed" to { _ -> tracks.closeTool() },
            "a rotation" to { _ -> width = 360 },
        )) {
            onTwoTracks { ui ->
                with(ui) {
                    drag(this, 6, 7, then = {})
                    happens(ui)
                    waitForIdle()
                    onNodeWithTag("waveform").performTouchInput { up() }
                    waitForIdle()
                    assertEquals(what, 10_000, current.tempo)
                    if (state.tool == Tool.Tempo) {
                        onNodeWithTag("tempo_value").assertTextEquals("100%")
                    }
                }
            }
        }
    }

    @Test
    fun aTempoSetDuringADragGivesTheDragUp() = onTwoTracks { ui ->
        with(ui) {
            drag(this, 6, 7, then = {})
            tracks.changeTempo(10, goesOn = false)
            waitForIdle()
            onNodeWithTag("tempo_value").assertTextEquals("100.1%")
            onNodeWithTag("waveform").performTouchInput {
                moveTo(Offset(positionIn(this, 8), height / 2f))
                up()
            }
            waitForIdle()
            assertEquals(10_010, current.tempo)
        }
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

    // What the drag leaves as it is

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
    fun theWheelZoomsAndTheMouseDrags() = onTwoTracks { ui ->
        with(ui) {
            onNodeWithTag("waveform").performMouseInput {
                moveTo(center)
                scroll(1f)
            }
            waitForIdle()
            assertNotEquals(FrameRange(0, 16 * SECOND), state.view)
            tracks.show(FrameRange(0, 16 * SECOND))
            waitForIdle()
            val node = onNodeWithTag("waveform").fetchSemanticsNode().size
            onNodeWithTag("waveform").performMouseInput {
                moveTo(Offset(across(node.width, 6 * SECOND, state.view), node.height / 2f))
                press()
                moveTo(Offset(across(node.width, 7 * SECOND, state.view), node.height / 2f))
                release()
            }
            waitForIdle()
            assertEquals(8_000.0, current.tempo.toDouble(), 30.0)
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

    @Test
    fun theListDoesNotScrollUnderTheLineDuringADrag() =
        onTheWindow(360, 640, open = listOf("guitar_E2", "sax solo", "drums", "voice")) { ui ->
            with(ui) {
                val (first, last) = state.tracks.first().id to state.tracks.last().id
                tracks.choose(first)
                tracks.openTempo()
                waitForIdle()
                // The list is at its end: the current track, the first, is out of sight.
                onNodeWithTag("lane_$last").performScrollTo()
                waitForIdle()
                // Among the lanes: the second line may take a line less, which moves them all.
                fun top() = onNodeWithTag("lane_$first").fetchSemanticsNode().positionInRoot.y -
                    onNodeWithTag("lanes_line").fetchSemanticsNode().positionInRoot.y
                val scrolled = top()
                assertTrue("$scrolled", scrolled < -40f)
                drag(this, 4, 5, then = {})
                onNodeWithTag("tempo_value").assertTextEquals("80%")
                assertEquals(scrolled, top(), 0f)
                onNodeWithTag("waveform").performTouchInput { up() }
                waitForIdle()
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
                for (tag in listOf("tempo_minus", "tempo_value", "tempo_plus", "tempo_match", "tempo_done", "tempo_slider", "tracks_reference")) {
                    onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
                }
                assertTrue(onNodeWithTag("tempo_slider").fetchSemanticsNode().size.width >= 100)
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

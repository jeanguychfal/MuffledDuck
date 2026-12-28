package com.muffledduck.app.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import com.muffledduck.app.fakes.beatLines
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.tracks.MarkedLines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SECOND = TICKS_PER_SECOND.toLong()

/** The margin of the large view and of the lanes, in px. */
private const val SIDE = 24f

/** The button, the marks and the next place with the Tempo tool (design 010). */
@OptIn(ExperimentalTestApi::class)
class MarkScreenTest {
    /**
     * A guitar at 240 BPM, which is the reference, and a sax without a clear beat, which is current, both from 0 s and
     * 10 s long. The view is all of it, and the Tempo tool is open.
     */
    private fun onTheSax(block: TracksApp.(DesktopComposeUiTest) -> Unit) {
        val window = TracksApp()
        window.run(open = listOf("guitar_E2", "sax solo")) {
            with(window) {
                beats.lines[recording("guitar_E2").file] = beatLines(240f)
                beats.noBeat.add(recording("sax solo").file)
                val (guitar, sax) = state.tracks.map { it.id }
                tracks.moveTo(guitar, 0)
                tracks.moveTo(sax, 0)
                tracks.choose(sax)
                tracks.show(FrameRange(0, 10 * SECOND))
                tracks.openTempo()
                waitFor("searched") { state.match?.finding == null }
                waitForIdle()
                block(this@run)
            }
        }
    }

    private val TracksApp.marks: List<Long> get() = current.marks

    private fun TracksApp.markAt(ui: DesktopComposeUiTest, vararg seconds: Long) = with(ui) {
        for (second in seconds) {
            tracks.tap(second * SECOND)
            tracks.markBeat(0)
            waitForIdle()
        }
    }

    private fun DesktopComposeUiTest.image(tag: String): PixelMap = onNodeWithTag(tag).captureToImage().toPixelMap()

    /** Where [seconds] of the view of 10 s is across a node that is [width] px wide. */
    private fun across(width: Int, seconds: Double): Float = SIDE + seconds.toFloat() / 10 * (width - 2 * SIDE)

    @Test
    fun theMarkIsMadeAsTheFingerGoesDownAndOnAMarkTheButtonRemovesIt() = onTheSax { ui ->
        with(ui) {
            tracks.tap(3 * SECOND)
            waitForIdle()
            onNodeWithTag("tempo_mark").assertTextEquals("Mark a beat")
            onNodeWithTag("tempo_mark").performTouchInput { down(center) }
            waitForIdle()
            assertEquals("before the release", listOf(3L * 48_000), marks)
            onNodeWithTag("tempo_mark").performTouchInput { up() }
            waitForIdle()
            assertEquals("and only once", listOf(3L * 48_000), marks)
            onNodeWithTag("tempo_mark").assertTextEquals("Remove mark")
            onNodeWithTag("tempo_mark").performTouchInput {
                down(center)
                up()
            }
            waitForIdle()
            assertEquals(emptyList<Long>(), marks)
            onNodeWithTag("tempo_mark").assertTextEquals("Mark a beat")
        }
    }

    @Test
    fun aScreenReaderAndTheKeyboardMarkToo() = onTheSax { ui ->
        with(ui) {
            tracks.tap(3 * SECOND)
            waitForIdle()
            onNodeWithTag("tempo_mark").performSemanticsAction(SemanticsActions.OnClick)
            waitForIdle()
            assertEquals(1, marks.size)
            tracks.tap(5 * SECOND)
            waitForIdle()
            onNodeWithTag("tempo_mark").performSemanticsAction(SemanticsActions.RequestFocus)
            onNodeWithTag("tempo_mark").performKeyInput { pressKey(Key.Enter) }
            waitForIdle()
            assertEquals(2, marks.size)
        }
    }

    @Test
    fun aTapWithin16DpOfAMarkPutsTheCursorOnIt() = onTheSax { ui ->
        with(ui) {
            markAt(this, 6)
            tracks.tap(SECOND)
            waitForIdle()
            fun tapBeside(px: Float): Long {
                onNodeWithTag("waveform").performTouchInput {
                    down(Offset(across(width, 6.0) + px, height / 4f))
                    up()
                }
                waitForIdle()
                return tracks.cursor.value
            }
            assertTrue(tapBeside(22f) != 6 * SECOND)
            onNodeWithTag("tempo_mark").assertTextEquals("Mark a beat")
            assertEquals(6 * SECOND, tapBeside(14f))
            onNodeWithTag("tempo_mark").assertTextEquals("Remove mark")
            // A mark 8 px left of the margin, out of the view and not drawn, takes no tap 4 px right of it.
            val drawn = onNodeWithTag("waveform").fetchSemanticsNode().size.width - 2 * SIDE
            val first = 6 * SECOND + (8 / drawn * 4 * SECOND).toInt()
            tracks.show(FrameRange(first, first + 4 * SECOND))
            waitForIdle()
            onNodeWithTag("waveform").performTouchInput {
                down(Offset(SIDE + 4, height / 4f))
                up()
            }
            waitForIdle()
            assertTrue("${tracks.cursor.value}", tracks.cursor.value > first)
            onNodeWithTag("tempo_mark").assertTextEquals("Mark a beat")
        }
    }

    // AC13: without colour, by the width and the handle.
    @Test
    fun aMarkIsThickerThanALineAndHasAHandleAndTheNextPlaceIsABand() = onTheSax { ui ->
        with(ui) {
            val lane = "lane_${current.id}"
            tracks.tap(SECOND)
            waitForIdle()
            val plain = image("waveform")
            val plainLane = image(lane)
            markAt(this, 6)
            tracks.tap(SECOND)
            waitForIdle()
            fun widths(now: PixelMap, before: PixelMap, rows: IntRange) =
                rows.map { y -> (0 until now.width).count { x -> now[x, y] != before[x, y] } }.filter { it > 0 }
            val large = image("waveform")
            // The sax is the lower half.
            val drawn = widths(large, plain, large.height / 2 + 2 until large.height)
            assertTrue("a mark: $drawn", drawn.min() in 4..6)
            assertTrue("its handle: $drawn", drawn.max() >= 12)
            val small = image(lane)
            val inLane = widths(small, plainLane, 0 until small.height)
            assertTrue("in the lane: $inLane", inLane.min() in 4..6 && inLane.max() >= 8)
            // Two marks: the next place is named, two beats of 0.25 s around 6 s, at the bottom only.
            tracks.undo()
            markAt(this, 3, 4)
            tracks.tap(SECOND)
            waitForIdle()
            val two = image("waveform")
            val x = across(two.width, 6.0).toInt() + 8
            assertTrue("the band", two[x, two.height - 2] != plain[x, two.height - 2])
            assertEquals("not higher up", plain[x, two.height * 3 / 4], two[x, two.height * 3 / 4])
            // A mark of the reference, the guitar, is in the upper half, with its handle.
            val (guitar, sax) = state.tracks.map { it.id }
            tracks.choose(guitar)
            markAt(this, 8)
            tracks.choose(sax)
            tracks.tap(SECOND)
            waitForIdle()
            val theirs = widths(image("waveform"), two, 2 until two.height / 2 - 2)
            assertTrue("a mark of the reference: $theirs", theirs.min() in 4..6 && theirs.max() >= 12)
        }
    }

    @Test
    fun theSecondLineSaysWhatToMarkAndWhereTheNextMarkHelpsMost() = onTheSax { ui ->
        with(ui) {
            text("tracks_info", "No clear beat in sax solo. Mark two beats.")
            markAt(this, 3)
            text("tracks_info", "Mark one more beat.")
            markAt(this, 4)
            text("tracks_info", "Now mark a beat near 0:06.")
            // Eight beats: the BPM, then the place.
            markAt(this, 5)
            text("tracks_info", "240.0 BPM, as guitar_E2. Next near 0:09.")
        }
    }

    @Test
    fun theSecondLineSaysACountThatIsNotSureAndAPlayingThatIsUneven() = onTheSax { ui ->
        with(ui) {
            var unsure: Double? = 3.2
            beats.markedAnswer = { MarkedLines(it.beats, unsure, it.next, 0.1, 230.0, 250.0) }
            markAt(this, 3, 4)
            text("tracks_info", "Not sure of the beats near 0:03. Mark one there.")
            unsure = null
            markAt(this, 5)
            text("tracks_info", "230 to 250 BPM, guitar_E2 240.0. Next near 0:09.")
        }
    }
}

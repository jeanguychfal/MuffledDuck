package com.muffledduck.app.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import com.muffledduck.app.fakes.beatLines
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TICKS_PER_SECOND
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SECOND = TICKS_PER_SECOND.toLong()
private const val RATE = 48_000L

/** The margin of the large view and of the lanes, in px. */
private const val SIDE = 24f

/** A mark held by the finger, and what is done without a drag (design 010, slice 6). */
@OptIn(ExperimentalTestApi::class)
class MarkDragScreenTest {
    /**
     * A guitar at 240 BPM and a sax without a clear beat, which is current and marked at 3 and 6 s, both from 0 s and
     * 10 s long. The view is all of it, and the Tempo tool is open.
     */
    private fun onTheMarkedSax(block: TracksApp.(DesktopComposeUiTest, sax: Int, guitar: Int) -> Unit) {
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
                for (second in listOf(3L, 6L)) {
                    tracks.tap(second * SECOND)
                    tracks.markBeat(0)
                }
                tracks.tap(SECOND)
                waitForIdle()
                block(this@run, sax, guitar)
            }
        }
    }

    /** Where [seconds] of the view of 10 s is across a node that is [width] px wide. */
    private fun across(width: Int, seconds: Double): Float = SIDE + seconds.toFloat() / 10 * (width - 2 * SIDE)

    @Test
    fun aMarkIsHeldAtAnyHeightShownWithADottedLineAndPutBackByASecondFinger() = onTheMarkedSax { ui, _, guitar ->
        with(ui) {
            fun lane() = onNodeWithTag("lane_$guitar").captureToImage().toPixelMap()
            val before = lane()
            onNodeWithTag("waveform").performTouchInput {
                down(0, Offset(across(width, 6.0) + 12, height / 4f))
                moveBy(0, Offset(80f, 0f))
            }
            waitForIdle()
            assertEquals("not moved before the release", listOf(3 * RATE, 6 * RATE), current.marks)
            val during = lane()
            val drawn = (0 until before.height).filter { y ->
                (0 until before.width).any { before[it, y] != during[it, y] }
            }
            val columns = (0 until before.width).filter { x -> drawn.any { before[x, it] != during[x, it] } }
            assertTrue("one line: $columns", columns.isNotEmpty() && columns.last() - columns.first() < 8)
            assertTrue("right of the mark: $columns", columns.first() > across(before.width, 6.0))
            assertTrue("dotted: $drawn", drawn.size in before.height / 4..before.height * 3 / 4)

            onNodeWithTag("waveform").performTouchInput {
                down(1, Offset(width / 4f, height / 4f))
                up(1)
                up(0)
            }
            waitForIdle()
            assertEquals(listOf(3 * RATE, 6 * RATE), current.marks)
            val after = lane()
            assertTrue("the line is gone", columns.all { x -> drawn.all { after[x, it] == before[x, it] } })
        }
    }

    // AC12.
    @Test
    fun aDragWithin16DpOfAMarkMovesItAloneInOneStepAndElsewhereItScrolls() = onTheMarkedSax { ui, _, _ ->
        with(ui) {
            val view = FrameRange(SECOND, 9 * SECOND)
            tracks.show(view)
            waitForIdle()
            fun drag(beside: Float) {
                onNodeWithTag("waveform").performTouchInput {
                    // 6 s is at 5 of the 8 s of the view.
                    val x = SIDE + 5f / 8 * (width - 2 * SIDE) + beside
                    down(Offset(x, height * 3 / 4f))
                    moveBy(Offset(-60f, 0f))
                    up()
                }
                waitForIdle()
            }
            drag(beside = -14f)
            assertEquals(view, state.view)
            assertEquals(3 * RATE, current.marks[0])
            assertTrue("${current.marks}", current.marks[1] in 5 * RATE until 6 * RATE)
            tracks.undo()
            waitForIdle()
            assertEquals(listOf(3 * RATE, 6 * RATE), current.marks)

            drag(beside = 22f)
            assertEquals(listOf(3 * RATE, 6 * RATE), current.marks)
            assertNotEquals(view, state.view)
        }
    }

    // AC19.
    @Test
    fun theSpokenActionsGoFromMarkToMarkAndMoveTheOneUnderTheCursor() = onTheMarkedSax { ui, _, _ ->
        with(ui) {
            fun node() = onNodeWithTag("waveform").fetchSemanticsNode().config
            fun act(name: String): Boolean {
                val done = runOnIdle { node()[SemanticsActions.CustomActions].first { it.label == name }.action() }
                waitForIdle()
                return done
            }
            val label = node()[SemanticsProperties.ContentDescription].single()
            assertTrue(label, label.endsWith(", 2 marks"))
            assertEquals(false, act("Move the mark later"))
            assertTrue(act("Next mark"))
            assertEquals(3 * SECOND, tracks.cursor.value)
            assertTrue(act("Next mark"))
            assertEquals(6 * SECOND, tracks.cursor.value)
            assertEquals("there is no third", false, act("Next mark"))
            assertTrue(act("Mark before"))
            assertEquals(3 * SECOND, tracks.cursor.value)
            assertTrue(act("Move the mark later"))
            assertTrue(act("Move the mark later"))
            assertTrue(act("Move the mark earlier"))
            assertEquals(listOf(3 * RATE + RATE / 100, 6 * RATE), current.marks)
            assertEquals("the cursor goes with it", 3 * SECOND + SECOND / 100, tracks.cursor.value)
            onNodeWithTag("tempo_mark").assertTextEquals("Remove mark")
        }
    }
}

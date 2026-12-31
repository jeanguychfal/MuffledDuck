package com.muffledduck.app.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import com.muffledduck.app.fakes.beatLines
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.tracks.BeatMatch
import com.muffledduck.app.tracks.SectionsMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SECOND = TICKS_PER_SECOND.toLong()

/** **Even out** and **As played** on the screen (design 010, slice 7). */
@OptIn(ExperimentalTestApi::class)
class EvenScreenTest {
    /** A guitar at 120 BPM, the reference, and a sax without a clear beat, current, with the Tempo tool. */
    private fun onTheSax(block: TracksApp.(DesktopComposeUiTest) -> Unit) {
        val window = TracksApp()
        window.run(open = listOf("guitar_E2", "sax solo")) {
            with(window) {
                beats.lines[recording("guitar_E2").file] = beatLines(120f)
                beats.noBeat.add(recording("sax solo").file)
                state.tracks.forEach { tracks.moveTo(it.id, 0) }
                tracks.choose(state.tracks[1].id)
                tracks.show(FrameRange(0, 10 * SECOND))
                tracks.openTempo()
                waitFor("searched") { state.match?.finding == null }
                waitForIdle()
                block(this@run)
            }
        }
    }

    private fun TracksApp.mark(ui: DesktopComposeUiTest, vararg seconds: Double) = with(ui) {
        for (second in seconds) {
            tracks.tap((second * SECOND).toLong())
            tracks.markBeat(0)
            waitForIdle()
        }
    }

    private fun DesktopComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    private fun DesktopComposeUiTest.more() {
        onNodeWithTag("tempo_more").performScrollTo()
        click("tempo_more")
    }

    private fun DesktopComposeUiTest.match() {
        onNodeWithTag("tempo_match").performScrollTo()
        click("tempo_match")
    }

    private fun DesktopComposeUiTest.says(text: String) {
        onNodeWithTag("tracks_info").assertTextEquals(text)
    }

    private fun TracksApp.lane(ui: DesktopComposeUiTest): String = with(ui) {
        onNodeWithTag("lane_${current.id}").fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription].single()
    }

    private fun DesktopComposeUiTest.has(tag: String): Boolean =
        onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun theMenuEvensATrackWithThreeMarksAndTakesItBack() = onTheSax { ui ->
        with(ui) {
            mark(ui, 1.0, 2.06)
            more()
            onNodeWithTag("tempo_even").assertTextEquals("Even out \u00B7 needs 3 marks").assertIsNotEnabled()
            assertFalse("not evened", has("tempo_as_played"))
            onNodeWithTag("tempo_even").performKeyInput { pressKey(Key.Escape) }
            waitForIdle()
            mark(ui, 3.0, 4.0)
            more()
            onNodeWithTag("tempo_even").assertTextEquals("Even out").assertIsEnabled()
            click("tempo_even")
            assertTrue(state.evened)
            assertTrue(lane(ui), ", even" in lane(ui))
            more()
            assertFalse("the marks are those that were evened", has("tempo_even"))
            click("tempo_as_played")
            assertFalse(state.evened)
            assertFalse(lane(ui), ", even" in lane(ui))
        }
    }

    @Test
    fun unevenMarksAreSaidAfterMatchThenALargeChangeAndChangedMarks() = onTheSax { ui ->
        with(ui) {
            mark(ui, 1.0, 2.1, 3.0, 4.0)
            match()
            says("Up to 0.10 s apart. Try \u22EE Even out.")
            more()
            click("tempo_even")
            says("Large change near 0:03: 11%. Check that mark, or Undo.")
            mark(ui, 5.0)
            says("Marks changed. Even out again?")
            more()
            assertTrue("both ways are offered", has("tempo_even") && has("tempo_as_played"))
        }
    }

    @Test
    fun aPartOutOfRangeIsSaidByEvenOut() = onTheSax { ui ->
        with(ui) {
            mark(ui, 1.0, 2.0, 2.3)
            more()
            click("tempo_even")
            says("Marks too close or too far near 0:02. Move one.")
            assertFalse(state.evened)
        }
    }

    @Test
    fun aMatchThatTheLimitsOfAnEvenedTrackStopIsNotSaidAsMatched() = onTheSax { ui ->
        with(ui) {
            mark(ui, 1.0, 2.1, 3.0, 4.0)
            more()
            click("tempo_even")
            // With sections a track keeps its speeds; one without is matched from its recording (ADR 0024).
            tracks.tap(4 * SECOND)
            tracks.splitHere()
            tracks.tap(3 * SECOND / 2)
            waitForIdle()
            beats.sectionsAnswer = { SectionsMatch(listOf(7_500, 7_500), it.startSeconds, it.apart) }
            val tempo = current.tempo
            match()
            says("Marks too close or too far near 0:03. Move one, then Even out again.")
            assertEquals(tempo, current.tempo)
            // With the guitar current, the track that stops the match is another one: it is named.
            tracks.choose(state.tracks[0].id)
            waitForIdle()
            match()
            says("sax solo: Marks too close or too far near 0:03. Move one, then Even out again.")
        }
    }
}

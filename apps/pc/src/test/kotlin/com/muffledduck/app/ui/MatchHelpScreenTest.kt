package com.muffledduck.app.ui

import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.muffledduck.app.fakes.beatLines
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.tracks.BeatMatch
import com.muffledduck.app.tracks.MarkedLines
import org.junit.Test

/** What **Match** says of a single mark, of a large change and of where to split (design 010). */
@OptIn(ExperimentalTestApi::class)
class MatchHelpScreenTest {
    /** A guitar, a sax and drums, all from 0:00, the sax current, with the Tempo tool. [before] says what is found. */
    private fun onTheSax(before: TracksApp.() -> Unit, block: TracksApp.(DesktopComposeUiTest) -> Unit) {
        val window = TracksApp()
        window.run(open = listOf("guitar_E2", "sax solo", "drums")) {
            with(window) {
                listOf("guitar_E2", "drums").forEach { beats.lines[recording(it).file] = beatLines(100f) }
                before()
                state.tracks.forEach { tracks.moveTo(it.id, 0) }
                tracks.choose(state.tracks[1].id)
                tracks.openTempo()
                waitFor("searched") { state.match?.finding == null }
                waitForIdle()
                block(this@run)
            }
        }
    }

    private fun DesktopComposeUiTest.match() {
        onNodeWithTag("tempo_match").performScrollTo().performClick()
        waitForIdle()
    }

    private fun DesktopComposeUiTest.says(text: String) {
        onNodeWithTag("tracks_info").assertTextEquals(text)
    }

    @Test
    fun aTrackWithOneMarkAndNoFoundBeatIsSaidToBeOnTheBeat() = onTheSax(
        before = { beats.noBeat.add(recording("sax solo").file) },
    ) { ui ->
        with(ui) {
            tracks.tap(TICKS_PER_SECOND.toLong())
            tracks.markBeat(0)
            waitForIdle()
            says("Mark one more beat.")
            match()
            says("On the beat. Mark one more to set the tempo. drums matched.")
        }
    }

    @Test
    fun aLargeChangeOfTheCurrentTrackOrAnotherOneIsSaid() = onTheSax(
        before = {
            val sax = recording("sax solo").file
            beats.answer = { _, track, match ->
                val tempo = if (track == sax) 7_530 else match.tempo
                BeatMatch(tempo, match.startSeconds, match.apart, match.reference, match.track)
            }
        },
    ) { ui ->
        with(ui) {
            match()
            says("Large change: 75.3%. Check the marks, or Undo.")
            tracks.choose(state.tracks[2].id)
            waitForIdle()
            match()
            says("Large change: sax solo 75%. Check it, or Undo.")
        }
    }

    @Test
    fun thePlaceWhereTheTempoChangesIsNamedInPlaceOfEvenOut() = onTheSax(
        before = {
            beats.noBeat.add(recording("sax solo").file)
            // The mark at 4 s is named.
            beats.markedAnswer = { MarkedLines(it.beats, null, it.next, 0.16, it.slowest, it.fastest, 4.0) }
        },
    ) { ui ->
        with(ui) {
            for (second in listOf(1, 4, 7)) {
                tracks.tap(second.toLong() * TICKS_PER_SECOND)
                tracks.markBeat(0)
            }
            waitForIdle()
            match()
            // After the names of the tracks matched, however many there is room for.
            onNodeWithTag("tracks_info").assertTextContains("Up to 0.16 s apart. Split near 0:04.", substring = true)
        }
    }
}

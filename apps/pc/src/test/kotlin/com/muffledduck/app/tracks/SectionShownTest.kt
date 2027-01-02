package com.muffledduck.app.tracks

import com.muffledduck.app.fakes.beatLines
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.record.Recording
import com.muffledduck.app.ui.tracks.beatsToStickTo
import com.muffledduck.app.ui.tracks.tempoText
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val RATE = 48_000

/** What the screens say of a track with sections at several tempos (ADR 0023). */
class SectionShownTest {
    /** 10 s; with two [tempos], split at 5 s. */
    private fun track(id: Int, vararg tempos: Int): Track {
        var track = Track(id, Recording("s", File("s.wav"), 1, 10_000), RATE, 10L * RATE, 2_400, 1f)
        tempos.forEachIndexed { i, tempo ->
            track = (if (i == 0) track else track.split(5L * i * RATE)).withTempo(i, tempo)
        }
        return track
    }

    @Test
    fun aTrackWithSectionsAtSeveralTemposSticksToNoLineInTheList() {
        fun sticks(track: Track): Boolean {
            val lines = mapOf(PartId(1) to beatLines(120f)) +
                (0..2).associate { PartId(2, it) to beatLines(120f) }
            val state = TracksState(
                listOf(track(1), track), currentId = 2, tool = Tool.Tempo,
                match = MatchState(reference = 1, lines = lines),
            )
            return beatsToStickTo(state, 2, TICKS_PER_SECOND / 100L).first.isNotEmpty()
        }
        assertTrue("without sections", sticks(track(2)))
        assertTrue("split only", sticks(track(2, 10_000, 10_000)))
        assertTrue("several tempos", !sticks(track(2, 10_000, 9_000)))
    }

    @Test
    fun howLongATrackHasBecomeIsSaidAlsoWhereOnlyALaterSectionIsNotAtItsTempo() {
        assertEquals("", tempoText(track(1, 10_000, 10_000)))
        assertTrue(tempoText(track(1, 10_000, 8_000)), "0:11" in tempoText(track(1, 10_000, 8_000)))
    }

    @Test
    fun theTemposOfATrackAreThoseOfTheSectionsThatAreHeard() {
        assertEquals(listOf(9_000), track(1, 9_000).heardTempos())
        assertEquals(listOf(10_000, 9_000), track(1, 10_000, 9_000).heardTempos())
    }
}

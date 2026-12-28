package com.muffledduck.app.tracks

import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FASTEST_TEMPO
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.model.SLOWEST_TEMPO
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.model.TimeLine
import com.muffledduck.app.record.Recording
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val RATE = 48_000
private const val SECOND = TICKS_PER_SECOND.toLong()

private val RATES = listOf(
    8_000, 11_025, 12_000, 16_000, 22_050, 24_000, 32_000, 44_100, 48_000, 64_000, 88_200, 96_000, 176_400, 192_000,
)

/** The tempo of a track and the time that follows from it (ADR 0018). */
class TempoTimeTest {
    private fun track(tempo: Int = SAME_TEMPO, start: Long = 0, seconds: Long = 10, rate: Int = RATE, id: Int = 1) =
        Track(
            id, Recording("s$id", File("s$id.wav"), 1, seconds * 1000), rate, seconds * rate, rate / 20L, 1f,
            start = start, tempo = tempo,
        )

    @Test
    fun aTrackHasATempoOf1UnlessItIsGivenAnother() {
        assertEquals(10_000, SAME_TEMPO)
        assertEquals(7_000, SLOWEST_TEMPO)
        assertEquals(15_000, FASTEST_TEMPO)
        assertEquals(SAME_TEMPO, Track(1, track().recording, RATE, 1, 1, 1f).tempo)
        assertEquals(SAME_TEMPO, MixPart(File("a.wav"), RATE, 1, emptyList(), 0, 0).tempo)
    }

    @Test
    fun heardAndRecordedRoundAHalfUp() {
        assertEquals(14, TimeLine.heard(21, 15_000))
        assertEquals(1, TimeLine.heard(1, 7_000))
        assertEquals(2, TimeLine.heard(3, 20_000))
        assertEquals(2, TimeLine.recorded(1, 15_000))
        assertEquals(-1, TimeLine.recorded(-1, 15_000))
        assertEquals(105, TimeLine.recorded(100, 10_500))
    }

    @Test
    fun atATempoOf1NothingChanges() {
        for (ticks in listOf(-TimeLine.LONGEST, -147L, -1L, 0L, 1L, 147L, SECOND + 1, TimeLine.LONGEST)) {
            assertEquals(ticks, TimeLine.heard(ticks, SAME_TEMPO))
            assertEquals(ticks, TimeLine.recorded(ticks, SAME_TEMPO))
        }
        for (rate in RATES + 44_101) {
            val track = track(rate = rate, start = 3 * SECOND)
            for (frames in listOf(0L, 1, 999, rate + 1L, 10L * rate)) {
                assertEquals(TimeLine.ticks(frames, rate), track.ticks(frames))
                assertEquals(3 * SECOND + TimeLine.ticks(frames, rate), track.ticksAt(frames))
            }
            for (ticks in listOf(-SECOND, 0L, 74L, SECOND + 1)) {
                assertEquals(TimeLine.frames(ticks, rate), track.frames(ticks))
                assertEquals(TimeLine.frames(ticks - 3 * SECOND, rate), track.frameAt(ticks))
            }
        }
    }

    @Test
    fun aFrameTurnedIntoTicksAndBackIsTheSameFrameAtEveryTempo() {
        for (rate in RATES + 44_101 + 192_000) {
            val track = track(rate = rate)
            val frames = longArrayOf(0, 1, 2, 3, 999, rate - 1L, rate + 1L, 930L * rate + 7, 1860L * rate - 1)
            for (tempo in SLOWEST_TEMPO..FASTEST_TEMPO) {
                val at = track.copy(tempo = tempo)
                for (frame in frames) {
                    val back = at.frameAt(at.ticksAt(frame))
                    if (back != frame) {
                        assertEquals("$rate $tempo", frame, back)
                    }
                }
            }
        }
    }

    @Test
    fun aTrackLastsItsLengthTimes100OverItsTempoAndStartsWhereItDid() {
        for (tempo in listOf(7_000, 9_000, 9_700, 10_001, 10_420, 11_000, 15_000)) {
            val track = track(tempo, start = 2 * SECOND)
            val exact = 10.0 * SECOND * 10_000 / tempo
            assertTrue("$tempo", abs(track.end - 2 * SECOND - exact) <= TICKS_PER_SECOND / RATE)
            assertEquals(2 * SECOND, track.ticksAt(0))
            // The number of frames is that of the library: round(frames * 10000 / tempo).
            assertEquals((480_000L * 10_000 + tempo / 2) / tempo, TimeLine.heard(480_000, tempo))
        }
        assertEquals(SECOND * 2 + SECOND * 40 / 3, track(7_500, start = 2 * SECOND).end)
    }

    @Test
    fun whatIsDrawnIsWhereItIsHeard() {
        // Waveform, selection and notes are drawn at ticksAt; the frame under a time is frameAt.
        val track = track(12_500, start = SECOND)
        assertEquals(SECOND + SECOND * 4 / 5, track.ticksAt(RATE.toLong()))
        assertEquals(RATE.toLong(), track.frameAt(SECOND + SECOND * 4 / 5))
        assertEquals(-60_000, track.frameAt(0))
        assertEquals(TimeLine.text(8 * SECOND), TimeLine.text(track.end - track.start))
    }

    @Test
    fun aTempoStaysWithin70And150Percent() {
        val track = track()
        assertEquals(7_000, Placing.tempo(track, 1))
        assertEquals(7_000, Placing.tempo(track, 7_000))
        assertEquals(10_420, Placing.tempo(track, 10_420))
        assertEquals(15_000, Placing.tempo(track, 15_000))
        assertEquals(15_000, Placing.tempo(track, 99_999))
    }

    @Test
    fun aTrackEndsAt31MinutesAtTheLatestAlsoAtItsTempo() {
        // 10 s from 30:50: no slower than 1. From 30:48 it may take 12 s.
        val last = track(start = TimeLine.LONGEST - 10 * SECOND)
        assertEquals(10_000, Placing.tempo(last, 7_000))
        assertEquals(10_100, Placing.tempo(last, 10_100))
        val early = track(start = TimeLine.LONGEST - 12 * SECOND)
        val slowest = Placing.tempo(early, 7_000)
        assertEquals(8_334, slowest)
        assertTrue(early.copy(tempo = slowest).end <= TimeLine.LONGEST)
        assertTrue(early.copy(tempo = slowest - 1).end > TimeLine.LONGEST)
        // Every start: the slowest ends in time, and one slower would not.
        for (rate in listOf(11_025, 44_100, 44_101, 192_000)) {
            for (back in 0..400) {
                val track = track(rate = rate, start = TimeLine.LONGEST - 10 * SECOND - back * 30_011_111L / 10)
                val least = Placing.tempo(track, 0)
                assertTrue("$rate $back", track.copy(tempo = least).end <= TimeLine.LONGEST)
                if (least > SLOWEST_TEMPO) {
                    assertTrue("$rate $back", track.copy(tempo = least - 1).end > TimeLine.LONGEST)
                }
            }
        }
        // A sound that fits at no tempo gets the fastest.
        assertEquals(15_000, Placing.tempo(track(seconds = 4_000), 10_000))
    }

    @Test
    fun aTrackAtATempoStartsNoLaterThanItCanEndAndSticksToTheEndsAsHeard() {
        val slow = track(8_000)
        assertEquals(TimeLine.LONGEST - SECOND * 25 / 2, Placing.placed(slow, TimeLine.LONGEST))
        val other = track(8_000, id = 2, start = SECOND)
        val end = SECOND + SECOND * 25 / 2
        assertEquals(end, Placing.snapped(slow, end + 100, listOf(slow, other), 0, 1_000))
        assertEquals(end, Placing.whole(listOf(other)))
    }

    @Test
    fun aCutAtTheStartMovesTheStartByWhatWasHeardOfIt() {
        val track = track(8_000, start = SECOND)
        val edit = Edit(EditKind.Trim, FrameRange(RATE.toLong(), 3L * RATE))
        val trimmed = Placing.edited(track, edit, 2L * RATE)
        assertEquals(SECOND + SECOND * 5 / 4, trimmed.start)
        assertEquals("what is kept does not move", track.ticksAt(3L * RATE), trimmed.end)
        assertEquals(8_000, trimmed.tempo)
        // The same edit of the same frames, before or after the tempo.
        val before = Placing.edited(track.copy(tempo = SAME_TEMPO), edit, 2L * RATE).copy(tempo = 8_000)
        assertEquals(before.edits, trimmed.edits)
        assertEquals(before.numFrames, trimmed.numFrames)
    }

    @Test
    fun aPartOfAProgramHasTheTempoOfItsTrackAndTheSelectionIsHeardAtIt() {
        val slow = track(8_000, start = SECOND)
        val fast = track(12_500, id = 2, start = 2 * SECOND)
        val selection = FrameRange(RATE.toLong(), 2L * RATE)
        val program = checkNotNull(programOf(listOf(slow, fast), slow, only = false, selection = selection))
        assertEquals(listOf(8_000, 12_500), program.parts.map { it.tempo })
        assertEquals(listOf(RATE.toLong(), 2L * RATE), program.parts.map { it.startFrame })
        assertEquals(RATE + 60_000L, program.first)
        assertEquals(RATE + 120_000L, program.end)
        assertEquals(TimeLine.ticks(program.first, RATE), program.startTicks())
    }

    @Test
    fun theProgramEndsWithTheLastPartAtItsTempoAtTheRateOfTheProgram() {
        val slow = track(8_000, start = SECOND)
        assertEquals(slow.end, checkNotNull(programOf(listOf(slow), slow, false, null)).endTicks())
        // The sound at the tempo first, then at the rate: as the library reads it.
        val odd = MixPart(File("a.wav"), 44_100, 441_001, emptyList(), 7, 0, tempo = 10_420)
        val frames = (441_001L * 10_000 + 5_210) / 10_420
        val converted = (frames * 48_000 + 22_050) / 44_100
        val program = Program(listOf(odd), 48_000, 0, Long.MAX_VALUE)
        assertEquals(TimeLine.ticks(7 + converted, 48_000), program.endTicks())
        assertEquals(TimeLine.ticks(100, 48_000), program.copy(end = 100).endTicks())
    }

    @Test
    fun aSelectionPastTheLastSoundAtItsTempoIsNotHeard() {
        val muted = track(start = 0, id = 2).copy(muted = true)
        val fast = track(15_000)
        val selection = FrameRange(8L * RATE, 9L * RATE)
        // The muted track is current: its 8th second is after the end of the other, heard for 6.7 s.
        assertNull(programOf(listOf(fast, muted), muted, only = false, selection = selection))
        assertTrue(programOf(listOf(fast.copy(tempo = SAME_TEMPO), muted), muted, false, selection) != null)
    }

    @Test
    fun aTempoAloneIsEnoughForSaveThisSound() {
        val state = TracksState(tracks = listOf(track()), currentId = 1, hasProjects = true, project = "Jam")
        assertFalse(state.canSaveSound)
        assertTrue(state.copy(tracks = listOf(track(9_999))).canSaveSound)
    }

    @Test
    fun theSoundThatSaveThisSoundWritesIsAnnouncedAtItsTempo() {
        assertEquals(44 + 480_000L * 3, writtenBytes(track()))
        assertEquals(44 + 600_000L * 3, writtenBytes(track(8_000)))
    }

    @Test
    fun theShapeOfASoundAtItsTempoShowsEveryPeakWhereItIsHeard() {
        val peaks = FloatArray(100) { if (it == 50) 1f else 0f }
        for (tempo in listOf(7_000, 9_999, 10_000, 12_500, 15_000)) {
            val frames = TimeLine.heard(6_400, tempo)
            val shape = stretched(peaks, frames, tempo)
            assertEquals("$tempo", ((frames + 63) / 64).toInt(), shape.size)
            // The frames 3200 to 3263 of the edited sound are heard 100 / tempo times as late.
            val loud = shape.indices.filter { shape[it] == 1f }
            assertTrue("$tempo $loud", loud.isNotEmpty())
            assertTrue("$tempo $loud", loud.first() * 64 >= TimeLine.heard(3_200, tempo) - 128)
            assertTrue("$tempo $loud", loud.last() * 64 <= TimeLine.heard(3_264, tempo) + 64)
        }
        assertEquals(peaks.toList(), stretched(peaks, 6_400, SAME_TEMPO).toList())
        assertEquals(0, stretched(FloatArray(0), 0, 8_000).size)
    }
}

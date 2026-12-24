package com.muffledduck.app.tracks

import com.muffledduck.app.edit.EditKind
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.record.Recording
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

private const val RATE = 48_000
private const val SECOND = TICKS_PER_SECOND.toLong()

class PlacingTest {
    private fun track(
        id: Int,
        seconds: Long,
        start: Long = 0,
        muted: Boolean = false,
        rate: Int = RATE,
        frames: Long = seconds * rate,
    ) = Track(
        id, Recording("s$id", File("s$id.wav"), 1, seconds * 1000), rate, frames, rate / 20L, 1f,
        start = start, muted = muted,
    )

    private fun ms(value: Long): Long = TimeLine.ofMs(value)

    @Test
    fun aTrackEndsAfterItsStartByItsLength() {
        assertEquals(12 * SECOND, track(1, 10, start = 2 * SECOND).end)
        assertEquals(SECOND, track(1, 1, rate = 44_100).end)
    }

    @Test
    fun aTrackStartsAtZeroAtTheEarliestAndEndsAt31MinutesAtTheLatest() {
        val track = track(1, 10)
        assertEquals(0, Placing.placed(track, -5))
        assertEquals(ms(1234), Placing.placed(track, ms(1234)))
        assertEquals(TimeLine.LONGEST - 10 * SECOND, Placing.placed(track, ms(2_000_000)))
        assertEquals(0, Placing.placed(track(2, 1861), SECOND))
    }

    @Test
    fun aStartSticksToZeroTheCursorAndTheStartsAndEndsOfTheOthers() {
        val track = track(1, 10, start = ms(70_000))
        val others = listOf(track, track(2, 20, start = ms(5_000)), track(3, 1, start = ms(50_000), muted = true))
        fun snapped(at: Long, cursor: Long = ms(40_000), within: Long = ms(500)) =
            Placing.snapped(track, ms(at), others, cursor, within)
        assertEquals(0, snapped(500))
        assertEquals(ms(501), snapped(501))
        assertEquals(ms(5_000), snapped(4_600))
        assertEquals(ms(25_000), snapped(25_490))
        assertEquals("the cursor", ms(40_000), snapped(39_700))
        assertEquals("a muted one too", ms(51_000), snapped(50_800))
        assertEquals("the nearest of two", ms(50_000), snapped(50_400, within = ms(700)))
        assertEquals("the nearest of two", ms(51_000), snapped(50_600, within = ms(700)))
        assertEquals("the cursor or an end", ms(25_000), snapped(25_100, cursor = ms(25_300)))
        assertEquals("the cursor or an end", ms(25_300), snapped(25_200, cursor = ms(25_300)))
        assertEquals("not its own place", ms(69_900), snapped(69_900))
        assertEquals(0, snapped(-3_000))
    }

    @Test
    fun aStartNeverSticksWhereTheTrackWouldEndTooLate() {
        val track = track(1, 10)
        val late = listOf(track(2, 1, start = TimeLine.LONGEST - 9 * SECOND))
        val latest = TimeLine.LONGEST - 10 * SECOND
        assertEquals(latest, Placing.snapped(track, TimeLine.LONGEST, late, TimeLine.LONGEST, SECOND))
    }

    private fun edit(kind: EditKind, first: Long, end: Long) = Edit(kind, FrameRange(first, end))

    /** The frame of the mix at [rate] where [frame] of the sound of [track] is heard. */
    private fun mixFrame(track: Track, frame: Long, rate: Int): Long =
        TimeLine.frames(track.start + TimeLine.ticks(frame, track.sampleRate), rate)

    @Test
    fun anEditIsAddedWithTheNewLengthAndTheStartOfWhatIsKept() {
        val track = track(1, 10, start = 3 * SECOND)
        val trim = edit(EditKind.Trim, 48_000, 96_000)
        val trimmed = Placing.edited(track, trim, 48_000)
        assertEquals(listOf(trim), trimmed.edits)
        assertEquals(48_000, trimmed.numFrames)
        assertEquals(480_000, trimmed.recordedFrames)
        assertEquals(4 * SECOND, trimmed.start)

        val cutAtTheStart = Placing.edited(trimmed, edit(EditKind.Cut, 0, 24_000), 24_000)
        assertEquals(2, cutAtTheStart.edits.size)
        assertEquals(4 * SECOND + SECOND / 2, cutAtTheStart.start)

        assertEquals(track.start, Placing.edited(track, edit(EditKind.Cut, 48_000, 96_000), 432_000).start)
        assertEquals(track.start, Placing.edited(track, edit(EditKind.FadeIn, 0, 48_000), 480_000).start)
        assertEquals(track.start, Placing.edited(track, edit(EditKind.FadeOut, 48_000, 96_000), 480_000).start)
    }

    @Test
    fun whatIsKeptStaysWhereItWasInTheMix() {
        for (rate in listOf(8_000, 44_100, 48_000, 96_000)) {
            for (start in listOf(0L, 12_345_678L, ms(1_000_010))) {
                for (first in listOf(1L, 4_411L, 77_777L)) {
                    val track = track(1, 10, start = start, rate = rate)
                    val length = track.numFrames
                    val trimmed = Placing.edited(track, edit(EditKind.Trim, first, length), length - first)
                    val cut = Placing.edited(track, edit(EditKind.Cut, 0, first), length - first)
                    assertEquals(trimmed.start, cut.start)
                    // A sample of the sound, after the edit and before it.
                    assertEquals(mixFrame(track, first + 100, rate), mixFrame(trimmed, 100, rate))
                    for (mix in listOf(8_000, 44_100, 48_000, 192_000)) {
                        val moved = mixFrame(trimmed, 100, mix) - mixFrame(track, first + 100, mix)
                        assertTrue("$rate in $mix: $moved", abs(moved) <= 1)
                    }
                }
            }
        }
    }

    @Test
    fun tracksEndToEndLeaveNoGapAtOneRateAndAtMostOneFrameWhenConverted() {
        for (mix in listOf(44_100, 48_000)) {
            var previous = track(0, 1, start = 1_234_567, rate = mix, frames = 44_101)
            for (id in 1..7) {
                val frames = 40_000L + id * 7_919
                val next = track(id, 1, rate = mix, frames = frames).let {
                    it.copy(start = Placing.snapped(it, previous.end + 5, listOf(previous), 0, 10))
                }
                assertEquals(previous.end, next.start)
                assertEquals(mixFrame(previous, previous.numFrames, mix), mixFrame(next, 0, mix))
                previous = next
            }
        }
        var previous = track(0, 1, rate = 48_000)
        for (id in 1..7) {
            val rate = if (id % 2 == 0) 48_000 else 44_100
            val next = track(id, 1, start = previous.end, rate = rate, frames = 40_000L + id * 7_919)
            // The mixer's length of a converted sound: rounded to the nearest frame.
            val end = TimeLine.frames(previous.start, 48_000) +
                (previous.numFrames * 48_000 + previous.sampleRate / 2) / previous.sampleRate
            val gap = TimeLine.frames(next.start, 48_000) - end
            assertTrue("$id: $gap", abs(gap) <= 1)
            previous = next
        }
    }

    @Test
    fun theWholeIsTheLastEndWithAQuarterMoreForSeveralTracks() {
        assertEquals(SECOND, Placing.whole(emptyList()))
        assertEquals(12 * SECOND, Placing.whole(listOf(track(1, 10, start = 2 * SECOND))))
        assertEquals(SECOND, Placing.whole(listOf(track(1, 0))))
        assertEquals(25 * SECOND, Placing.whole(listOf(track(1, 10), track(2, 5, start = 15 * SECOND, muted = true))))
        assertEquals(TimeLine.LONGEST, Placing.whole(listOf(track(1, 1800), track(2, 60))))
    }
}

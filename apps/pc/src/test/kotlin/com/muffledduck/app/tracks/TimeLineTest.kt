package com.muffledduck.app.tracks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val SECOND = TICKS_PER_SECOND.toLong()

private val USUAL_RATES = listOf(
    8_000, 11_025, 12_000, 16_000, 22_050, 24_000, 32_000, 44_100, 48_000, 64_000, 88_200, 96_000, 176_400, 192_000,
)

class TimeLineTest {
    @Test
    fun aFrameOfEveryUsualRateIsAWholeNumberOfTicksUpTo31Minutes() {
        assertEquals(1860 * SECOND, TimeLine.LONGEST)
        for (rate in USUAL_RATES) {
            assertEquals("$rate", 0, TICKS_PER_SECOND % rate)
            val step = TICKS_PER_SECOND / rate
            val last = 1860L * rate
            for (frames in listOf(0L, 1, 2, 3, 999, rate - 1L, rate + 1L, last / 2 + 1, last - 1, last)) {
                val ticks = TimeLine.ticks(frames, rate)
                assertEquals("$rate $frames", frames * step, ticks)
                assertEquals("$rate $frames", frames, TimeLine.frames(ticks, rate))
            }
        }
    }

    @Test
    fun framesAreRoundedAlsoBeforeZero() {
        val step = TICKS_PER_SECOND / 48_000
        assertEquals(1, TimeLine.frames(step / 2L, 48_000))
        assertEquals(0, TimeLine.frames(step / 2L - 1, 48_000))
        assertEquals(-48_000, TimeLine.frames(-SECOND, 48_000))
        assertEquals(-1, TimeLine.frames(-step.toLong(), 48_000))
        assertEquals("an unusual rate is within a tick", 640, TimeLine.ticks(1, 44_101))
    }

    @Test
    fun millisecondsAndHundredthsAreExact() {
        assertEquals(28_224, TimeLine.ofMs(1))
        assertEquals(282_240, TimeLine.ofMs(10))
        assertEquals(1, TimeLine.ms(28_224))
        assertEquals(1, TimeLine.ms(14_112))
        assertEquals(0, TimeLine.ms(14_111))
        assertEquals(1_860_000, TimeLine.ms(TimeLine.LONGEST))
    }

    @Test
    fun theTextIsRoundedToAHundredth() {
        assertEquals("0:00.00", TimeLine.text(0))
        assertEquals("0:00.01", TimeLine.text(TimeLine.ofMs(5)))
        assertEquals("0:00.00", TimeLine.text(TimeLine.ofMs(4)))
        assertEquals("1:00.00", TimeLine.text(TimeLine.ofMs(59_996)))
        assertEquals("1:02.35", TimeLine.text(TimeLine.ofMs(62_350)))
        assertEquals("31:00.00", TimeLine.text(TimeLine.LONGEST))
    }

    @Test
    fun aTypedTimeIsRead() {
        assertEquals(TimeLine.ofMs(12_500), TimeLine.parsed("12.5"))
        assertEquals(TimeLine.ofMs(62_350), TimeLine.parsed("1:02.35"))
        assertEquals(TimeLine.ofMs(62_350), TimeLine.parsed("1:02,35"))
        assertEquals(TimeLine.ofMs(90_000), TimeLine.parsed("90"))
        assertEquals(TimeLine.ofMs(62_000), TimeLine.parsed("  1:02 "))
        assertEquals(0L, TimeLine.parsed("0"))
    }

    @Test
    fun anythingElseIsNotATime() {
        val refused = listOf(
            "", "   ", "1:75", "1:60", "-1", "1:2:3", "a", "12s", "1:", ":5", "1.", ".", "1.2.3", "1 2",
            "99999999999999999999",
        )
        for (typed in refused) {
            assertNull(typed, TimeLine.parsed(typed))
        }
    }
}

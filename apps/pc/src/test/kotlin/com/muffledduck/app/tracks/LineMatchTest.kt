package com.muffledduck.app.tracks

import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.record.Recording
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val RATE = 48_000L
private const val SECOND = TICKS_PER_SECOND.toLong()

/** `Track.bent` (ADR 0024): the points of a match line by line, heard where the match says. */
class LineMatchTest {
    private val track =
        Track(1, Recording("sax", File("sax.wav"), 0, null), RATE.toInt(), 20 * RATE, 2_400, 1f)

    /** 2 s cut out from 7 s on. */
    private val cut =
        track.copy(edits = listOf(Edit(EditKind.Cut, FrameRange(7 * RATE, 9 * RATE))), numFrames = 18 * RATE)

    private fun match(start: Double, bends: List<Bend>, tempo: Int = 10_500) =
        LineMatch(tempo, start, bends, DoubleArray(0), 0.0, BeatLines(LongArray(0), 0f))

    /** Where the match says that the sound at [u] seconds is heard. */
    private fun LineMatch.heard(u: Double): Double {
        val by = when {
            u <= bends.first().time -> bends.first().by
            u >= bends.last().time -> bends.last().by
            else -> {
                val (a, b) = bends.zipWithNext().first { u <= it.second.time }
                a.by + (u - a.time) / (b.time - a.time) * (b.by - a.by)
            }
        }
        return startSeconds + (u + by - bends.first().by) * 10_000 / tempo
    }

    private fun Track.heardAt(u: Double): Double = ticksAt((u * RATE).toLong()).toDouble() / SECOND

    /** Bends on both sides of the cut and at the joint of it, the last one not where the first one is. */
    private val bends =
        listOf(Bend(1.0, 0.3), Bend(3.0, 0.45), Bend(6.0, 0.35), Bend(8.0, 0.5), Bend(12.0, 0.5), Bend(16.0, 0.2))

    @Test
    fun everyPlaceIsHeardWhereTheMatchHasItAlsoAcrossACut() {
        for (sound in listOf(track, cut)) {
            val match = match(2.5, bends)

            val bent = checkNotNull(sound.bent(match))

            for (u in listOf(0.0, 0.5, 1.0, 2.0, 3.0, 4.7, 6.0, 7.0, 8.0, 10.0, 12.0, 14.1, 16.0, 17.9)) {
                assertEquals("$u", match.heard(u), bent.heardAt(u), 0.001)
            }
            assertEquals(10_500, bent.tempo)
            assertTrue(bent.evening.map { it.frame }.zipWithNext().all { (a, b) -> a < b })
        }
    }

    @Test
    fun asPlayedAndTheNextMatchFindThePlaceAtOneSpeed() {
        val match = match(2.5, bends)
        val bent = checkNotNull(cut.bent(match))

        val recorded = bent.asRecorded()

        assertTrue(recorded.evening.isEmpty())
        // One speed, at the place of the string: the first bend is 0.3 s of sound.
        assertEquals((2.5 - 0.3 / 1.05) * SECOND, recorded.start.toDouble(), 2.0 * SECOND / RATE)
    }

    @Test
    fun oneSpeedHasNoPointsAndAStretchBeyondTheLimitsIsNotWritten() {
        val plain = checkNotNull(track.bent(match(1.5, emptyList())))
        assertTrue(plain.evening.isEmpty())
        assertEquals(3 * SECOND / 2, plain.start)

        assertNull("a part at under 70%", track.bent(match(0.0, listOf(Bend(1.0, 0.0), Bend(2.0, 0.5)), 10_000)))
    }

    @Test
    fun aSoundThatIsHeardTwiceOrOutOfOrderCannotBeBent() {
        assertTrue(track.playsInOrder)
        assertTrue(cut.playsInOrder)
        val repeated = track.copy(
            edits = listOf(Edit(EditKind.Repeat, FrameRange(RATE, 2 * RATE), copies = 1, every = RATE)),
            numFrames = 21 * RATE,
        )
        assertTrue(!repeated.playsInOrder)
    }
}

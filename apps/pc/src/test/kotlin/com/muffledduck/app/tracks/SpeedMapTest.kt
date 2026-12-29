package com.muffledduck.app.tracks

import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TimeLine
import com.muffledduck.app.record.Recording
import java.io.File
import kotlin.math.roundToLong
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

private const val RATE = 48_000
private const val SECOND = RATE.toLong()

/** Where a frame of a track is heard, evened or not (ADR 0022). Every sound is 10 s. */
class SpeedMapTest {
    /** From 1 s to 3 s the recording gets 2.2 s, from 3 s to 5 s it gets 1.8 s. */
    private val evening = listOf(point(1.0, 1.0), point(3.0, 3.2), point(5.0, 5.0))

    private fun point(frame: Double, evened: Double) =
        EvenPoint((frame * RATE).roundToLong(), (evened * RATE).roundToLong())

    private fun track(
        tempo: Int = 10_000,
        points: List<EvenPoint> = evening,
        edits: List<Edit> = emptyList(),
    ): Track {
        val length = checkNotNull(lengthAfter(10 * SECOND, edits))
        val recording = Recording("a", File("a.wav"), 0, 10_000)
        return Track(
            1, recording, RATE, 10 * SECOND, RATE / 20L, 1f, edits, length, tempo = tempo, evening = points,
        )
    }

    private fun nodes(vararg seconds: Double) = LongArray(seconds.size) { (seconds[it] * RATE).roundToLong() }

    @Test
    fun withoutEveningItIsTheTempoAlone() {
        val track = track(tempo = 8_000, points = emptyList())
        assertArrayEquals(LongArray(0), track.speedMap.nodes)
        assertEquals(TimeLine.heard(TimeLine.ticks(12_345, RATE), 8_000), track.ticks(12_345))
        assertEquals(12_345L, track.frames(track.ticks(12_345)))
        // All stretches as recorded: the same.
        assertArrayEquals(LongArray(0), track(points = listOf(point(1.0, 1.0), point(3.0, 3.0))).speedMap.nodes)
    }

    @Test
    fun theNodesAreOnlyWhereTheSpeedChangesAtTheTempoOfTheTrack() {
        assertArrayEquals(nodes(0.0, 0.0, 1.0, 1.0, 3.0, 3.2, 5.0, 5.0, 10.0, 10.0), track().speedMap.nodes)
        assertArrayEquals(nodes(0.0, 0.0, 1.0, 0.8, 3.0, 2.56, 5.0, 4.0, 10.0, 8.0), track(12_500).speedMap.nodes)
        // Two stretches at one speed have no node between them.
        val halves = listOf(point(1.0, 1.0), point(3.0, 3.2), point(4.0, 4.3), point(5.0, 5.4))
        assertArrayEquals(nodes(0.0, 0.0, 1.0, 1.0, 5.0, 5.4, 10.0, 10.4), track(points = halves).speedMap.nodes)
    }

    @Test
    fun aCutOrACopyChangesNoSpeed() {
        // 2 s to 3 s are gone: half of the first stretch, which lasts half as long.
        val cut = track(edits = listOf(Edit(EditKind.Cut, FrameRange(2 * SECOND, 3 * SECOND))))
        assertArrayEquals(nodes(0.0, 0.0, 1.0, 1.0, 2.0, 2.1, 4.0, 3.9, 9.0, 8.9), cut.speedMap.nodes)
        // 2 s to 4 s once more after themselves, at the same speeds.
        val copy = track(edits = listOf(Edit(EditKind.Repeat, FrameRange(2 * SECOND, 4 * SECOND), 1, 2 * SECOND)))
        assertArrayEquals(
            nodes(0.0, 0.0, 1.0, 1.0, 3.0, 3.2, 4.0, 4.1, 5.0, 5.2, 7.0, 7.0, 12.0, 12.0),
            copy.speedMap.nodes,
        )
    }

    @Test
    fun noPairOfNodesIsOfAFewFrames() {
        // The cut leaves 5 frames of the second stretch.
        val cut = Edit(EditKind.Cut, FrameRange(3 * SECOND + 5, 5 * SECOND))
        val nodes = track(edits = listOf(cut)).speedMap.nodes
        assertArrayEquals(nodes(0.0, 0.0, 1.0, 1.0), nodes.copyOf(4))
        val sounds = nodes.filterIndexed { i, _ -> i % 2 == 0 }
        assertEquals(sounds.toString(), true, sounds.zipWithNext().all { (from, to) -> to - from >= RATE / 20 })
        assertEquals(8 * SECOND + 5, sounds.last())
    }

    @Test
    fun theTemposAreThoseThatKeepEveryPartWithinTheLimits() {
        // 3 s to 5 s are at 111% when evened, and 1 s to 3 s at 91%.
        val map = track().speedMap
        assertEquals(7_700..13_500, map.tempos)
        assertEquals(null, map.beyond(13_500))
        assertEquals(4 * SECOND, map.beyond(13_501))
        assertEquals(2 * SECOND, map.beyond(7_699))
        assertEquals(7_000..15_000, track(points = emptyList()).speedMap.tempos)
    }

    @Test
    fun aFrameIsFoundAgainFromWhereItIsHeard() {
        for (rate in listOf(RATE, 44_100, 192_000)) {
            val track = track(9_123).copy(sampleRate = rate)
            for (frame in -2_000L..track.numFrames + 2_000 step 997) {
                assertEquals(frame, track.frames(track.ticks(frame)))
                assertEquals(frame, track.speedMap.unevened(track.speedMap.evened(frame)), 1.0)
            }
        }
        // Halfway through the first stretch.
        assertEquals(TimeLine.ticks(SECOND * 21 / 10, RATE), track().ticks(2 * SECOND))
        assertEquals(SECOND * 21 / 10, track().speedMap.evened(2 * SECOND))
    }

    private fun assertEquals(expected: Long, actual: Long, within: Double) =
        assertEquals(expected.toDouble(), actual.toDouble(), within)
}

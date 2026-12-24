package com.muffledduck.app.tracks

import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.record.Recording
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackHistoryTest {
    private fun track(id: Int) =
        Track(id, Recording("s$id", File("s$id.wav"), 1, 1000), 48_000, 48_000, 2_400, 1f)

    private val history = TrackHistory()

    @Test
    fun itStartsEmpty() {
        assertTrue(history.isEmpty)
        assertNull(history.pop())
        assertEquals(emptySet<File>(), history.files)
    }

    @Test
    fun aMixedSeriesOnThreeTracksComesBackOneByOne() {
        val (a, b, c) = listOf(track(1), track(2), track(3))
        val steps = listOf(
            Step(listOf(a), 2, null),
            Step(listOf(a, b), 3, null),
            Step(listOf(a, b, c), 1, FrameRange(0, 100)),
            Step(listOf(a.copy(numFrames = 100), b, c), 2, null),
            Step(listOf(a.copy(numFrames = 100), b.copy(start = 5), c), 3, null),
            Step(listOf(a.copy(numFrames = 100), b.copy(start = 5), c.copy(muted = true)), 3, null),
        )
        steps.forEach { history.push(it) }
        for (step in steps.reversed()) {
            assertFalse(history.isEmpty)
            assertSame(step, history.pop())
        }
        assertTrue(history.isEmpty)
    }

    @Test
    fun aHeldButtonJoinsTheLastStepOfTheSameTrack() {
        val first = Step(listOf(track(1)), 1, null, held = true)
        history.push(first)
        history.push(Step(listOf(track(1).copy(start = 1)), 1, null, held = true), goesOn = true)
        history.push(Step(listOf(track(1).copy(start = 2)), 1, null, held = true), goesOn = true)
        assertSame(first, history.pop())
        assertTrue(history.isEmpty)
    }

    @Test
    fun aHeldButtonJoinsNoStepOfAnotherTrackNorOneThatWasNotHeld() {
        history.push(Step(emptyList(), 1, null, held = true), goesOn = true)
        history.push(Step(emptyList(), 2, null, held = true), goesOn = true)
        history.push(Step(emptyList(), 2, null))
        history.push(Step(emptyList(), 2, null, held = true), goesOn = true)
        history.push(Step(emptyList(), 2, null, held = true))
        var steps = 0
        while (history.pop() != null) {
            steps++
        }
        assertEquals(5, steps)
    }

    @Test
    fun theFilesOfEveryStepAreUsedTheRemovedOnesToo() {
        history.push(Step(listOf(track(1), track(2)), 2, null))
        history.push(Step(listOf(track(1), track(3)), 3, null))
        assertEquals(setOf(File("s1.wav"), File("s2.wav"), File("s3.wav")), history.files)
        history.pop()
        assertEquals(setOf(File("s1.wav"), File("s2.wav")), history.files)
        history.clear()
        assertTrue(history.isEmpty)
        assertEquals(emptySet<File>(), history.files)
    }
}

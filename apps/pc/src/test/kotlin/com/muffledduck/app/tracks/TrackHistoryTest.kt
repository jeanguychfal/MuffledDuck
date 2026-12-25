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

    private val off = listOf(track(1).copy(autotune = Autotune(on = false)), track(2))
    private val on = listOf(track(1).copy(autotune = Autotune()), track(2))

    private fun switchOf(before: List<Track>, id: Int = 1) = Step(before, id, null, switched = true)

    private fun steps(): List<Step> = generateSequence { history.pop() }.toList()

    @Test
    fun severalSwitchesInARowAreOneStep() {
        for (switches in listOf(1, 3, 5)) {
            repeat(switches) {
                val (before, after) = if (it % 2 == 0) on to off else off to on
                history.pushSwitch(switchOf(before), after)
            }
            assertEquals("$switches switches", listOf(on), steps().map { it.tracks })
        }
    }

    @Test
    fun aSwitchThatDoesNotEndAsTheFirstBeganKeepsTheFirstStep() {
        val first = switchOf(on)
        history.pushSwitch(first, off)
        history.pushSwitch(switchOf(off), listOf(on[0], track(2).copy(muted = true)))
        assertEquals(listOf(first), steps())
    }

    @Test
    fun switchesThatEndAsTheyBeganAreNoStep() {
        val before = Step(emptyList(), 1, null)
        history.push(before)
        history.pushSwitch(switchOf(on), off)
        history.pushSwitch(switchOf(off), on)
        assertEquals(listOf(before), steps())
        // And the next switch is a step again.
        history.pushSwitch(switchOf(on), off)
        history.pushSwitch(switchOf(off), on)
        val next = switchOf(on)
        history.pushSwitch(next, off)
        assertEquals(listOf(next), steps())
    }

    @Test
    fun aSwitchAfterAnotherStepOrOfAnotherTrackIsAStepOfItsOwn() {
        // The first turning on is an ordinary step.
        val turnedOn = Step(listOf(track(1), track(2)), 1, null)
        val switchedOff = switchOf(on)
        history.push(turnedOn)
        history.pushSwitch(switchedOff, off)
        val other = switchOf(off, id = 2)
        history.pushSwitch(other, on)
        val strength = Step(on, 2, null)
        history.push(strength)
        val last = switchOf(off, id = 2)
        history.pushSwitch(last, on)
        assertEquals(listOf(last, strength, other, switchedOff, turnedOn), steps())
    }

    @Test
    fun aHeldButtonJoinsNoStepOfASwitch() {
        history.pushSwitch(switchOf(on), off)
        history.push(Step(off, 1, null, held = true), goesOn = true)
        assertEquals(2, steps().size)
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

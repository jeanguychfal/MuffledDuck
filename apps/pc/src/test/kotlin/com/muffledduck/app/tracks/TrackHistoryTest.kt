package com.muffledduck.app.tracks

import com.muffledduck.app.model.Autotune
import com.muffledduck.app.model.FrameRange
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
            Step(listOf(a), 2, null, sounds = emptyList()),
            Step(listOf(a, b), 3, null, sounds = emptyList()),
            Step(listOf(a, b, c), 1, FrameRange(0, 100), sounds = emptyList()),
            Step(listOf(a.copy(numFrames = 100), b, c), 2, null, sounds = emptyList()),
            Step(listOf(a.copy(numFrames = 100), b.copy(start = 5), c), 3, null, sounds = emptyList()),
            Step(
                listOf(a.copy(numFrames = 100), b.copy(start = 5), c.copy(muted = true)), 3, null,
                sounds = emptyList(),
            ),
        )
        steps.forEach { history.push(it) }
        for (step in steps.reversed()) {
            assertFalse(history.isEmpty)
            assertSame(step, history.pop())
        }
        assertTrue(history.isEmpty)
    }

    private fun held(tracks: List<Track>, id: Int = 1, press: Int = 1) =
        Step(tracks, id, null, HeldUse(id, press), emptyList())

    @Test
    fun aHeldButtonJoinsTheLastStepOfTheSamePress() {
        val first = held(listOf(track(1)))
        history.push(first, listOf(track(1).copy(start = 1)))
        history.push(held(listOf(track(1).copy(start = 1))), listOf(track(1).copy(start = 2)))
        history.push(held(listOf(track(1).copy(start = 2))), listOf(track(1).copy(start = 3)))
        assertSame(first, history.pop())
        assertTrue(history.isEmpty)
    }

    @Test
    fun aHeldButtonJoinsNoStepOfAnotherTrackOrPressNorOneThatWasNotHeld() {
        history.push(held(emptyList()), listOf(track(1)))
        history.push(held(emptyList(), id = 2), listOf(track(1)))
        history.push(Step(emptyList(), 2, null, sounds = emptyList()), listOf(track(1)))
        history.push(held(emptyList(), id = 2), listOf(track(1)))
        history.push(held(emptyList(), id = 2, press = 2), listOf(track(1)))
        assertEquals(5, steps().size)
    }

    @Test
    fun stepsWithoutAUseNeverJoin() {
        val step = Step(listOf(track(1)), 1, null, sounds = emptyList())
        history.push(step, listOf(track(1)))
        history.push(step, listOf(track(1)))
        assertEquals(2, steps().size)
    }

    @Test
    fun aUseThatEndsAsItBeganIsNoStep() {
        val use = Any()
        val before = listOf(track(1))
        history.push(Step(before, 1, null, use, emptyList()), listOf(track(1).copy(start = 1)))
        history.push(Step(listOf(track(1).copy(start = 1)), 1, null, use, emptyList()), before)
        assertTrue(history.isEmpty)
    }

    private val off = listOf(track(1).copy(autotune = Autotune(on = false)), track(2))
    private val on = listOf(track(1).copy(autotune = Autotune()), track(2))

    private fun switchOf(before: List<Track>, id: Int = 1) =
        Step(before, id, null, SwitchUse(id), emptyList())

    private fun steps(): List<Step> = generateSequence { history.pop() }.toList()

    @Test
    fun severalSwitchesInARowAreOneStep() {
        for (switches in listOf(1, 3, 5)) {
            repeat(switches) {
                val (before, after) = if (it % 2 == 0) on to off else off to on
                history.push(switchOf(before), after)
            }
            assertEquals("$switches switches", listOf(on), steps().map { it.tracks })
        }
    }

    @Test
    fun aSwitchThatDoesNotEndAsTheFirstBeganKeepsTheFirstStep() {
        val first = switchOf(on)
        history.push(first, off)
        history.push(switchOf(off), listOf(on[0], track(2).copy(muted = true)))
        assertEquals(listOf(first), steps())
    }

    @Test
    fun switchesThatEndAsTheyBeganAreNoStep() {
        val before = Step(emptyList(), 1, null, sounds = emptyList())
        history.push(before)
        history.push(switchOf(on), off)
        history.push(switchOf(off), on)
        assertEquals(listOf(before), steps())
        // And the next switch is a step again.
        history.push(switchOf(on), off)
        history.push(switchOf(off), on)
        val next = switchOf(on)
        history.push(next, off)
        assertEquals(listOf(next), steps())
    }

    @Test
    fun aSwitchAfterAnotherStepOrOfAnotherTrackIsAStepOfItsOwn() {
        // The first turning on is an ordinary step.
        val turnedOn = Step(listOf(track(1), track(2)), 1, null, sounds = emptyList())
        val switchedOff = switchOf(on)
        history.push(turnedOn)
        history.push(switchedOff, off)
        val other = switchOf(off, id = 2)
        history.push(other, on)
        val strength = Step(on, 2, null, sounds = emptyList())
        history.push(strength)
        val last = switchOf(off, id = 2)
        history.push(last, on)
        assertEquals(listOf(last, strength, other, switchedOff, turnedOn), steps())
    }

    @Test
    fun aHeldButtonJoinsNoStepOfASwitch() {
        history.push(switchOf(on), off)
        history.push(held(off), on)
        assertEquals(2, steps().size)
    }

    @Test
    fun theFilesOfEveryStepAreUsedTheRemovedOnesToo() {
        history.push(Step(listOf(track(1), track(2)), 2, null, sounds = emptyList()))
        history.push(Step(listOf(track(1), track(3)), 3, null, sounds = emptyList()))
        assertEquals(setOf(File("s1.wav"), File("s2.wav"), File("s3.wav")), history.files)
        history.pop()
        assertEquals(setOf(File("s1.wav"), File("s2.wav")), history.files)
        history.clear()
        assertTrue(history.isEmpty)
        assertEquals(emptySet<File>(), history.files)
    }

    private fun recording(path: String) = Recording(path, File(path), 1, 1000)

    @Test
    fun movedChangesTheFilesOfTheTracksAndTheSoundsOfEveryStep() {
        val old = track(1)
        val other = track(2)
        history.push(Step(listOf(old), 1, null, sounds = emptyList()))
        history.push(Step(listOf(old, other), 2, FrameRange(0, 9), HeldUse(2, 1), listOf(old.recording)))
        val copy = recording("p/s1.wav")
        history.moved(mapOf(old.recording.file to copy), listOf(copy))
        val last = checkNotNull(history.pop())
        assertEquals(listOf(old.copy(recording = copy), other), last.tracks)
        assertEquals("added once", listOf(copy), last.sounds)
        assertEquals(2, last.trackId)
        assertEquals(FrameRange(0, 9), last.selection)
        assertEquals(HeldUse(2, 1), last.use)
        val first = checkNotNull(history.pop())
        assertEquals(listOf(old.copy(recording = copy)), first.tracks)
        assertEquals("also before the sound was there", listOf(copy), first.sounds)
    }

    @Test
    fun movedToTheFirstStepAcrossTwoSavesAndAReplace() {
        val a = track(1)
        val b = track(2)
        history.push(Step(emptyList(), 1, null, sounds = emptyList()))
        history.push(Step(listOf(a), 2, null, sounds = emptyList()))
        // The first save: both recordings are copied.
        val a1 = recording("p/a.wav")
        val b1 = recording("p/b.wav")
        history.moved(mapOf(a.recording.file to a1, b.recording.file to b1), listOf(a1, b1))
        history.push(Step(listOf(a.copy(recording = a1), b.copy(recording = b1)), 1, null, sounds = listOf(a1, b1)))
        // A Replace of a moves no file.
        history.moved(emptyMap(), emptyList())
        val replaced = recording("p/a (2).wav")
        val d = track(3)
        history.push(Step(listOf(a.copy(recording = replaced)), 3, null, sounds = listOf(replaced, b1)))
        // The second save copies d.
        val d1 = recording("p/d.wav")
        history.moved(mapOf(d.recording.file to d1), listOf(d1))
        val steps = generateSequence { history.pop() }.toList()
        assertEquals(
            listOf(listOf(replaced), listOf(a1, b1), listOf(a1), emptyList()),
            steps.map { step -> step.tracks.map { it.recording } },
        )
        assertEquals(
            listOf(listOf(replaced, b1, d1), listOf(a1, b1, d1), listOf(a1, b1, d1), listOf(a1, b1, d1)),
            steps.map { it.sounds },
        )
    }

    @Test
    fun afterAMoveTheFormerFilesAreNoLongerUsed() {
        history.push(Step(listOf(track(1)), 1, null, sounds = emptyList()))
        history.moved(mapOf(File("s1.wav") to recording("p/s1.wav")), emptyList())
        assertEquals(setOf(File("p/s1.wav")), history.files)
    }
}

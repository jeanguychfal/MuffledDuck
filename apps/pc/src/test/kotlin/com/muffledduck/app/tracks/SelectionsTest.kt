package com.muffledduck.app.tracks

import com.muffledduck.app.model.FrameRange
import org.junit.Assert.assertEquals
import org.junit.Test

class SelectionsTest {
    private val n = 100_000L
    private val min = 2_400L

    @Test
    fun aDragSelectsBothWaysWithinTheRecording() {
        assertEquals(FrameRange(10_000, 30_000), Selections.dragged(10_000, 30_000, n, min))
        assertEquals(FrameRange(10_000, 30_000), Selections.dragged(30_000, 10_000, n, min))
        assertEquals(FrameRange(0, n), Selections.dragged(-5, n + 5, n, min))
    }

    @Test
    fun aShortDragIsMadeTheShortestSelectionOnItsSide() {
        assertEquals(FrameRange(10_000, 12_400), Selections.dragged(10_000, 10_001, n, min))
        assertEquals(FrameRange(7_600, 10_000), Selections.dragged(10_000, 9_999, n, min))
        assertEquals(FrameRange(n - min, n), Selections.dragged(n - 1, n, n, min))
        assertEquals(FrameRange(0, min), Selections.dragged(1, 0, n, min))
    }

    @Test
    fun aRecordingShorterThanTheMinimumGivesAllOfIt() {
        assertEquals(FrameRange(0, 100), Selections.dragged(10, 20, 100, min))
        assertEquals(FrameRange(0, 100), Selections.startHere(null, 50, 100, min))
        assertEquals(FrameRange(0, 100), Selections.endHere(null, 50, 100, min))
    }

    @Test
    fun aGripStopsAtTheOtherOne() {
        val old = FrameRange(10_000, 30_000)
        assertEquals(FrameRange(5_000, 30_000), Selections.startMoved(old, 5_000, min))
        assertEquals(FrameRange(27_600, 30_000), Selections.startMoved(old, 50_000, min))
        assertEquals(FrameRange(0, 30_000), Selections.startMoved(old, -1, min))
        assertEquals(FrameRange(10_000, 50_000), Selections.endMoved(old, 50_000, n, min))
        assertEquals(FrameRange(10_000, 12_400), Selections.endMoved(old, 0, n, min))
        assertEquals(FrameRange(10_000, n), Selections.endMoved(old, n + 1, n, min))
    }

    @Test
    fun anEndNearAnEndOfTheRecordingGoesThereExactly() {
        assertEquals(FrameRange(0, n), Selections.snapped(FrameRange(300, n - 300), 300, n, min))
        assertEquals(FrameRange(301, n - 301), Selections.snapped(FrameRange(301, n - 301), 300, n, min))
        assertEquals(FrameRange(0, 40_000), Selections.snapped(FrameRange(1, 40_000), 300, n, min))
    }

    @Test
    fun startHereSelectsUpToTheEndOfTheSelectionOrOfTheRecording() {
        assertEquals(FrameRange(40_000, n), Selections.startHere(null, 40_000, n, min))
        assertEquals(FrameRange(5_000, 30_000), Selections.startHere(FrameRange(10_000, 30_000), 5_000, n, min))
        // Too short: the end moves.
        assertEquals(FrameRange(29_000, 31_400), Selections.startHere(FrameRange(10_000, 30_000), 29_000, n, min))
        assertEquals(FrameRange(50_000, 52_400), Selections.startHere(FrameRange(10_000, 30_000), 50_000, n, min))
        assertEquals(FrameRange(n - min, n), Selections.startHere(null, n, n, min))
    }

    @Test
    fun endHereSelectsFromTheStartOfTheSelectionOrOfTheRecording() {
        assertEquals(FrameRange(0, 40_000), Selections.endHere(null, 40_000, n, min))
        assertEquals(FrameRange(10_000, 50_000), Selections.endHere(FrameRange(10_000, 30_000), 50_000, n, min))
        // Too short: the start moves.
        assertEquals(FrameRange(8_600, 11_000), Selections.endHere(FrameRange(10_000, 30_000), 11_000, n, min))
        assertEquals(FrameRange(2_600, 5_000), Selections.endHere(FrameRange(10_000, 30_000), 5_000, n, min))
        assertEquals(FrameRange(0, min), Selections.endHere(null, 0, n, min))
    }
}

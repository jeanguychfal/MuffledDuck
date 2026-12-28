package com.muffledduck.app.tracks

import com.muffledduck.app.model.FrameRange
import org.junit.Assert.assertEquals
import org.junit.Test

class ViewportTest {
    private val rate = 48_000
    private val second = 48_000L
    private val whole = FrameRange(0, 60 * second)

    private fun zoom(view: FrameRange, factor: Double, anchor: Long, numFrames: Long = whole.end) =
        Viewport.zoom(view, factor, anchor, numFrames, rate)

    @Test
    fun zoomingKeepsTheAnchorInPlace() {
        val view = zoom(whole, 2.0, 15 * second)
        assertEquals(FrameRange((7.5 * rate).toLong(), (37.5 * rate).toLong()), view)
        assertEquals(whole, zoom(view, 0.5, 15 * second))
    }

    @Test
    fun theViewIsNeverShorterThanOneSecondNorLongerThanTheRecording() {
        val closest = zoom(whole, 1000.0, 30 * second)
        assertEquals(second, closest.end - closest.first)
        assertEquals(closest, zoom(closest, 2.0, 30 * second))
        assertEquals(whole, zoom(closest, 0.001, 30 * second))
    }

    @Test
    fun aRecordingShorterThanOneSecondCannotBeZoomed() {
        val short = FrameRange(0, 1000)
        assertEquals(short, zoom(short, 2.0, 500, numFrames = 1000))
        assertEquals(short, zoom(short, 0.5, 500, numFrames = 1000))
    }

    @Test
    fun atTheEndsTheViewStaysInTheRecording() {
        val view = FrameRange(0, 10 * second)
        assertEquals(FrameRange(0, 20 * second), zoom(view, 0.5, 5 * second))
        val last = FrameRange(50 * second, 60 * second)
        assertEquals(FrameRange(40 * second, 60 * second), zoom(last, 0.5, 55 * second))
    }

    @Test
    fun movingKeepsTheLength() {
        val view = FrameRange(10 * second, 20 * second)
        assertEquals(FrameRange(30 * second, 40 * second), Viewport.moveTo(view, 30 * second, whole.end))
        assertEquals(FrameRange(0, 10 * second), Viewport.moveTo(view, -second, whole.end))
        assertEquals(FrameRange(50 * second, 60 * second), Viewport.moveTo(view, 55 * second, whole.end))
    }

    @Test
    fun showingCentersOnlyAFrameOutsideTheView() {
        val view = FrameRange(10 * second, 20 * second)
        assertEquals(view, Viewport.showing(view, 10 * second, whole.end))
        assertEquals(view, Viewport.showing(view, 20 * second, whole.end))
        assertEquals(FrameRange(25 * second, 35 * second), Viewport.showing(view, 30 * second, whole.end))
        assertEquals(FrameRange(0, 10 * second), Viewport.showing(view, second, whole.end))
    }

    @Test
    fun followingMovesOneScreenOn() {
        val view = FrameRange(10 * second, 20 * second)
        assertEquals(view, Viewport.following(view, 20 * second, whole.end))
        assertEquals(FrameRange(20 * second, 30 * second), Viewport.following(view, 20 * second + 1, whole.end))
        assertEquals(FrameRange(45 * second, 55 * second), Viewport.following(view, 45 * second, whole.end))
        assertEquals(FrameRange(2 * second, 12 * second), Viewport.following(view, 2 * second, whole.end))
        val nearTheEnd = FrameRange(45 * second, 55 * second)
        assertEquals(FrameRange(50 * second, 60 * second), Viewport.following(nearTheEnd, 56 * second, whole.end))
    }
}

package com.muffledduck.app.tracks

import com.muffledduck.app.model.FrameRange
import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WaveformGeometryTest {
    private val rate = 48_000
    private val numFrames = 120L * rate
    private val peakCount = ((numFrames + 63) / 64).toInt()

    @Test
    fun pixelsAndFramesWithAMargin() {
        val geometry = WaveformGeometry(FrameRange(1000, 2000), width = 148f, margin = 24f)
        assertEquals(1000, geometry.frameAt(24f))
        assertEquals(1500, geometry.frameAt(74f))
        assertEquals(2000, geometry.frameAt(124f))
        assertEquals(24f, geometry.xOf(1000))
        assertEquals(124f, geometry.xOf(2000))
        // A point in a margin gives the end of the view; a frame outside the view is drawn outside the margins.
        assertEquals(1000, geometry.frameAt(0f))
        assertEquals(2000, geometry.frameAt(148f))
        assertEquals(14f, geometry.xOf(900))
    }

    @Test
    fun oneLoudPeakIsInAColumnAtEveryZoom() {
        for (position in listOf(0, 1, peakCount / 3, peakCount - 1)) {
            val peaks = FloatArray(peakCount)
            peaks[position] = 0.8f
            var view = FrameRange(0, numFrames)
            while (true) {
                val centered = Viewport.showing(view, position * 64L, numFrames)
                for (count in listOf(1, 333, 1000)) {
                    val columns = WaveformGeometry(centered, 1000f, 24f).columns(peaks, numFrames, count)
                    assertEquals("$position $centered $count", 0.8f, columns.max())
                }
                val closer = Viewport.zoom(view, 2.0, position * 64L, numFrames, rate)
                if (closer == view) {
                    break
                }
                view = closer
            }
        }
    }

    /** As for an evened track, whose view is of the time that it is heard: here twice as fast from 200 on. */
    @Test
    fun eachColumnAsksForTheFramesOfItsPlace() {
        val peaks = FloatArray(10) { it / 10f }
        val geometry = WaveformGeometry(FrameRange(0, 400), width = 100f, margin = 0f)
        val columns = geometry.columns(peaks, 600, 4) { if (it <= 200) it else 200 + 2 * (it - 200) }
        assertArrayEquals(floatArrayOf(0.1f, 0.3f, 0.6f, 0.9f), columns, 0f)
    }

    @Test
    fun eachColumnTakesTheLargestOfThePeaksItCovers() {
        val peaks = floatArrayOf(0.1f, 0.5f, 0.2f, 0.3f)
        val geometry = WaveformGeometry(FrameRange(0, 256), width = 100f, margin = 0f)
        assertArrayEquals(floatArrayOf(0.5f, 0.3f), geometry.columns(peaks, 256, 2), 0f)
        assertArrayEquals(
            floatArrayOf(0.1f, 0.1f, 0.5f, 0.5f, 0.2f, 0.2f, 0.3f, 0.3f), geometry.columns(peaks, 256, 8), 0f,
        )
        assertEquals(0, geometry.columns(peaks, 256, 0).size)
        // A view longer than the sound that is left has nothing there.
        assertArrayEquals(floatArrayOf(0.5f, 0f), geometry.columns(peaks, 128, 2), 0f)
    }

    @Test
    fun aViewThatStartsBeforeTheSoundOrEndsAfterItIsEmptyThere() {
        val peaks = floatArrayOf(0.1f, 0.5f, 0.2f, 0.3f)
        fun columns(first: Long, end: Long, count: Int) =
            WaveformGeometry(FrameRange(first, end), width = 100f, margin = 0f).columns(peaks, 256, count)
        val inside = columns(0, 256, 4)
        assertArrayEquals(floatArrayOf(0.1f, 0.5f, 0.2f, 0.3f), inside, 0f)
        assertArrayEquals(floatArrayOf(0f, 0f) + inside + floatArrayOf(0f, 0f), columns(-128, 384, 8), 0f)
        // A column that is half before the sound holds the half that is in it.
        assertArrayEquals(floatArrayOf(0.1f, 0.5f, 0.3f), columns(-64, 320, 3), 0f)
        // All of it before, and all of it after.
        assertArrayEquals(FloatArray(4), columns(-512, -256, 4), 0f)
        assertArrayEquals(FloatArray(4), columns(-256, 0, 4), 0f)
        assertArrayEquals(FloatArray(4), columns(256, 512, 4), 0f)
        // Before the sound, with columns narrower than a frame.
        assertArrayEquals(floatArrayOf(0f, 0f, 0.1f, 0.1f), columns(-1, 1, 4), 0f)
    }

    @Test
    fun theFrameUnderThePointerStaysWithinOnePixelWhenZooming() {
        val width = 1000f
        var view = FrameRange(0, numFrames)
        val x = 317f
        repeat(20) {
            val anchor = WaveformGeometry(view, width, 24f).frameAt(x)
            view = Viewport.zoom(view, 1.25, anchor, numFrames, rate)
            val moved = abs(WaveformGeometry(view, width, 24f).xOf(anchor) - x)
            assertTrue("$moved at $view", moved <= 1f)
        }
    }
}

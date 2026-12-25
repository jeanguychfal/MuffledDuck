package com.muffledduck.app.tracks

import com.muffledduck.app.edit.EditKind
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.record.Recording
import java.io.File
import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShapesTest {
    private fun repeated(first: Long, end: Long, copies: Int, every: Long = end - first) =
        Edit(EditKind.Repeat, FrameRange(first, end), copies, every)

    /** As the library: the loudest sample of each 64, and of what is left. */
    private fun peaksOf(samples: FloatArray) = FloatArray((samples.size + 63) / 64) { group ->
        (group * 64 until minOf(samples.size, group * 64 + 64)).maxOf { abs(samples[it]) }
    }

    /** The samples of a Repeat, without the blends at its joints. */
    private fun samplesAfter(samples: FloatArray, edit: Edit): FloatArray {
        val first = edit.range.first.toInt()
        val end = edit.range.end.toInt()
        val part = samples.copyOfRange(first, end)
        val gap = FloatArray(edit.every.toInt() - part.size)
        var result = samples.copyOfRange(0, end)
        repeat(edit.copies) { result = result + gap + part }
        return result + samples.copyOfRange(end, samples.size)
    }

    /** For each frame of the sound after [edit], the frame it comes from; -1: silence. */
    private fun sourcesOf(numFrames: Int, edit: Edit): IntArray =
        samplesAfter(FloatArray(numFrames) { it + 1f }, edit).map { it.toInt() - 1 }.toIntArray()

    @Test
    fun copiesAtWholeGroupsHaveThePeaksOfThePart() {
        val peaks = floatArrayOf(0.1f, 0.2f, 0.3f, 0.4f, 0.5f)
        val shape = Shapes.repeated(peaks, 320, repeated(64, 192, copies = 2))
        assertArrayEquals(floatArrayOf(0.1f, 0.2f, 0.3f, 0.2f, 0.3f, 0.2f, 0.3f, 0.4f, 0.5f), shape, 0f)
    }

    @Test
    fun theGapBetweenCopiesIsFlat() {
        val peaks = floatArrayOf(0.1f, 0.2f, 0.3f)
        val shape = Shapes.repeated(peaks, 192, repeated(0, 64, copies = 1, every = 192))
        assertArrayEquals(floatArrayOf(0.1f, 0f, 0f, 0.1f, 0.2f, 0.3f), shape, 0f)
    }

    @Test
    fun aClickNeverDisappearsAndIsAtMostAGroupAway() {
        val random = Random(64)
        repeat(300) { run ->
            val samples = FloatArray(1_000 + random.nextInt(4_000))
            repeat(5) { samples[random.nextInt(samples.size)] = 0.1f + random.nextFloat() }
            val first = random.nextInt(samples.size - 500)
            val end = first + 400 + random.nextInt(samples.size - first - 399)
            val every = (end - first).toLong() + random.nextInt(3) * random.nextInt(200)
            val edit = repeated(first.toLong(), end.toLong(), 1 + random.nextInt(4), every)
            val shape = Shapes.repeated(peaksOf(samples), samples.size.toLong(), edit)
            val real = peaksOf(samplesAfter(samples, edit))
            val sources = sourcesOf(samples.size, edit)
            assertEquals("run $run", real.size, shape.size)
            for (group in real.indices) {
                assertTrue("run $run lower at $group of $edit", shape[group] >= real[group])
                // What is higher than the sound comes from less than a group beside the frames drawn there.
                var near = 0f
                for (frame in group * 64 until minOf(sources.size, group * 64 + 64)) {
                    val source = sources[frame]
                    if (source >= 0) {
                        for (beside in maxOf(0, source - 63)..minOf(samples.size - 1, source + 63)) {
                            near = maxOf(near, abs(samples[beside]))
                        }
                    }
                }
                assertTrue("run $run higher at $group of $edit", shape[group] <= near)
            }
        }
    }

    @Test
    fun aShapeIsDrawnSmallerOnlyWhenItsLoudestPeakWouldNotFit() {
        val track = Track(1, Recording("s", File("s.wav"), 1, 1000), 48_000, 480_000, 2_400, 4f)
        assertEquals(4f, Shapes.scale(track, floatArrayOf(0.1f, 0.25f)), 0f)
        assertEquals(2f, Shapes.scale(track, floatArrayOf(0.1f, 0.5f)), 0f)
        assertEquals(0.5f, Shapes.scale(track, floatArrayOf(2f, 0.5f)), 0f)
        assertEquals("silence", 4f, Shapes.scale(track, floatArrayOf(0f, 0f)), 0f)
    }
}

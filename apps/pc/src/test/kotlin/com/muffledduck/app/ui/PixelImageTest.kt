package com.muffledduck.app.ui

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.toArgb
import com.muffledduck.app.ui.spectrum.PixelImage
import org.junit.Assert.assertEquals
import org.junit.Test

private const val COLUMNS = 3
private const val ROWS = 2

class PixelImageTest {
    private fun read(image: PixelImage): List<String> {
        val pixels = image.image.toPixelMap()
        return List(COLUMNS * ROWS) { "%08X".format(pixels[it % COLUMNS, it / COLUMNS].toArgb()) }
    }

    @Test
    fun keepsColorsAndPartialAlphaRowByRow() {
        val image = PixelImage(COLUMNS, ROWS)
        // Three channels that differ, so that swapped bytes show, and alpha that is not premultiplied into them.
        val argb = intArrayOf(
            0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt(),
            0x80FF8000.toInt(), 0xFF123456.toInt(), 0x00000000,
        )
        image.set(argb)
        assertEquals(argb.map { "%08X".format(it) }, read(image))
        image.set(IntArray(COLUMNS * ROWS) { 0xFF654321.toInt() })
        assertEquals(List(COLUMNS * ROWS) { "FF654321" }, read(image))
    }
}

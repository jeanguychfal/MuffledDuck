package com.muffledduck.app.ui.spectrum

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo

/** ARGB pixels as an image, for the spectrogram. Main thread. */
internal class PixelImage(columns: Int, rows: Int) {
    private val bytes = ByteBuffer.allocate(columns * rows * 4).order(ByteOrder.LITTLE_ENDIAN)
    private val bitmap = Bitmap().apply {
        allocPixels(ImageInfo(columns, rows, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL))
    }

    val image: ImageBitmap = bitmap.asComposeImageBitmap()

    /** [argb] is row-major, `columns * rows` values. */
    fun set(argb: IntArray) {
        bytes.asIntBuffer().put(argb) // little-endian ARGB ints are BGRA bytes
        bitmap.installPixels(bytes.array())
    }
}

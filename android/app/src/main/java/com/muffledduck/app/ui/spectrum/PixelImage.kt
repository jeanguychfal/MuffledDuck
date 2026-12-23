package com.muffledduck.app.ui.spectrum

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

/** ARGB pixels as an image, for the spectrogram. Main thread. */
internal class PixelImage(private val columns: Int, private val rows: Int) {
    private val bitmap = Bitmap.createBitmap(columns, rows, Bitmap.Config.ARGB_8888)

    val image: ImageBitmap
        get() = bitmap.asImageBitmap()

    /** [argb] is row-major, `columns * rows` values. */
    fun set(argb: IntArray) {
        bitmap.setPixels(argb, 0, columns, 0, 0, columns, rows)
    }
}

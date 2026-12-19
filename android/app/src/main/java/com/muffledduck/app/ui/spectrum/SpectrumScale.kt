package com.muffledduck.app.ui.spectrum

import kotlin.math.ln

/** Axis mapping for the spectrum display (pure functions, unit tested). */
object SpectrumScale {
    const val FLOOR_DB = -100f
    const val CEILING_DB = 0f

    /** Position of a frequency on a log axis from [minHz] (0) to [maxHz] (1). */
    fun xFraction(frequencyHz: Float, minHz: Float, maxHz: Float): Float =
        if (frequencyHz <= 0f) 0f else (ln(frequencyHz / minHz) / ln(maxHz / minHz)).coerceIn(0f, 1f)

    /** 0 at FLOOR_DB (bottom), 1 at CEILING_DB (top). */
    fun yFraction(levelDb: Float): Float = ((levelDb - FLOOR_DB) / (CEILING_DB - FLOOR_DB)).coerceIn(0f, 1f)

    /** Grid lines: 50, 100, 200, 500, 1k, 2k, 5k, 10k Hz within the range. */
    fun gridFrequencies(minHz: Float, maxHz: Float): List<Float> =
        listOf(50f, 100f, 200f, 500f, 1000f, 2000f, 5000f, 10000f).filter { it > minHz && it < maxHz }

    fun label(frequencyHz: Float): String =
        if (frequencyHz >= 1000f) "${(frequencyHz / 1000f).toInt()}k" else frequencyHz.toInt().toString()

    /** Spectrogram colour for a level: dark blue (quiet) → teal → yellow (loud), as ARGB. */
    fun heatColor(levelDb: Float): Int {
        val t = yFraction(levelDb)
        val stops = arrayOf(
            floatArrayOf(0.07f, 0.03f, 0.18f),
            floatArrayOf(0.15f, 0.30f, 0.55f),
            floatArrayOf(0.12f, 0.62f, 0.55f),
            floatArrayOf(0.98f, 0.90f, 0.15f),
        )
        val position = t * (stops.size - 1)
        val index = position.toInt().coerceAtMost(stops.size - 2)
        val f = position - index
        val a = stops[index]
        val b = stops[index + 1]
        fun channel(i: Int) = ((a[i] + (b[i] - a[i]) * f) * 255f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (channel(0) shl 16) or (channel(1) shl 8) or channel(2)
    }
}

/** Scrolling spectrogram pixels: one column per spectrum frame, newest on the right. */
class SpectrogramBuffer(val columns: Int, val rows: Int) {
    /** ARGB, row-major, row 0 = top = highest frequency. */
    val pixels = IntArray(columns * rows) { SpectrumScale.heatColor(SpectrumScale.FLOOR_DB) }

    fun push(bandsDb: FloatArray) {
        for (row in 0 until rows) {
            val start = row * columns
            System.arraycopy(pixels, start + 1, pixels, start, columns - 1)
            val band = (rows - 1 - row) * bandsDb.size / rows
            pixels[start + columns - 1] = SpectrumScale.heatColor(bandsDb[band.coerceIn(0, bandsDb.size - 1)])
        }
    }
}

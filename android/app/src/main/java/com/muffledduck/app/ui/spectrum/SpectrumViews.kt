package com.muffledduck.app.ui.spectrum

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.muffledduck.app.audio.SpectrumHistory
import com.muffledduck.app.model.SpectrumFrame
import com.muffledduck.app.ui.TunerColors

/** Live spectrum: log frequency (x), dBFS (y), the fundamental's harmonics marked 1..8. */
@Composable
fun SpectrumPlot(frame: SpectrumFrame?, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val onSurface = MaterialTheme.colorScheme.onSurface
    val fill = MaterialTheme.colorScheme.secondary
    val labelStyle = TextStyle(color = onSurface.copy(alpha = 0.6f), fontSize = 11.sp)
    val harmonicStyle = TextStyle(color = TunerColors.Close, fontSize = 12.sp)
    Canvas(modifier.testTag("spectrum_plot")) {
        val bottomMargin = 18.dp.toPx()
        val plotHeight = size.height - bottomMargin
        val minHz = frame?.bandMinHz ?: SpectrumFrame.BAND_MIN_HZ
        val maxHz = frame?.bandMaxHz ?: 16000f
        fun x(hz: Float) = SpectrumScale.xFraction(hz, minHz, maxHz) * size.width
        fun y(db: Float) = plotHeight * (1f - SpectrumScale.yFraction(db))

        val grid = onSurface.copy(alpha = 0.12f)
        for (db in -80..-20 step 20) {
            drawLine(grid, Offset(0f, y(db.toFloat())), Offset(size.width, y(db.toFloat())), strokeWidth = 1.dp.toPx())
        }
        for (hz in SpectrumScale.gridFrequencies(minHz, maxHz)) {
            drawLine(grid, Offset(x(hz), 0f), Offset(x(hz), plotHeight), strokeWidth = 1.dp.toPx())
            val layout = measurer.measure(SpectrumScale.label(hz), labelStyle)
            drawText(layout, topLeft = Offset(x(hz) - layout.size.width / 2f, plotHeight + 2.dp.toPx()))
        }
        if (frame == null || frame.bandsDb.isEmpty()) {
            return@Canvas
        }

        val bands = frame.bandsDb
        val step = size.width / (bands.size - 1)
        val outline = Path().apply {
            moveTo(0f, y(bands[0]))
            for (i in 1 until bands.size) lineTo(i * step, y(bands[i]))
        }
        val area = Path().apply {
            addPath(outline)
            lineTo(size.width, plotHeight)
            lineTo(0f, plotHeight)
            close()
        }
        drawPath(area, fill.copy(alpha = 0.25f))
        drawPath(outline, fill, style = Stroke(width = 1.5.dp.toPx()))

        if (frame.fundamentalHz > 0f) {
            val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
            frame.harmonicLevelsDb.forEachIndexed { k, levelDb ->
                val hz = frame.fundamentalHz * (k + 1)
                if (hz < maxHz) {
                    drawLine(TunerColors.Close.copy(alpha = 0.6f), Offset(x(hz), 0f), Offset(x(hz), plotHeight), strokeWidth = 1.5.dp.toPx(), pathEffect = dash)
                    val layout = measurer.measure("${k + 1}", harmonicStyle)
                    val top = (y(levelDb) - layout.size.height - 2.dp.toPx()).coerceAtLeast(0f)
                    drawText(layout, topLeft = Offset(x(hz) + 2.dp.toPx(), top))
                }
            }
        }
    }
}

/**
 * Scrolling spectrogram (time → right, frequency ↑): one column per spectrum the engine produced,
 * taken from [history], so the time axis stays right even if the screen skips frames.
 */
@Composable
fun Spectrogram(frame: SpectrumFrame?, history: SpectrumHistory, modifier: Modifier = Modifier, columns: Int = 160) {
    val rows = 128
    val buffer = remember(columns) { SpectrogramBuffer(columns, rows) }
    val bitmap = remember(columns) { Bitmap.createBitmap(columns, rows, Bitmap.Config.ARGB_8888) }
    var version by remember { mutableIntStateOf(0) }
    var drawn by remember(history) { mutableLongStateOf(maxOf(0L, history.total - columns)) }
    LaunchedEffect(frame?.sequence) {
        val total = history.total
        if (total < drawn) {
            drawn = maxOf(0L, total - columns)  // the history was cleared (input restarted)
        }
        var added = false
        while (drawn < total) {
            history.get(drawn)?.let {
                buffer.push(it)
                added = true
            }
            drawn++
        }
        if (added) {
            bitmap.setPixels(buffer.pixels, 0, columns, 0, 0, columns, rows)
            version++
        }
    }
    Canvas(modifier.testTag("spectrogram")) {
        @Suppress("UNUSED_EXPRESSION") version  // redraw when a column is added
        drawImage(
            bitmap.asImageBitmap(),
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(columns, rows),
            dstSize = IntSize(size.width.toInt(), size.height.toInt()),
            filterQuality = FilterQuality.Low,
        )
    }
}

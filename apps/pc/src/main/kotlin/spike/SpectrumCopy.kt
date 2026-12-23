/*
 * Temporary copy of the phone's spectrum and spectrogram, for the measurement of docs/adr/0006.
 * Deleted by task 002-07, when the PC app uses the shared screens. Sources in android/app:
 * model/SpectrumFrame.kt, audio/SpectrumHistory.kt, ui/spectrum/SpectrumScale.kt, ui/spectrum/SpectrumViews.kt, ui/Theme.kt.
 */
package spike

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ln
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo

internal val CloseColor = Color(0xFFF2B33D)

internal class SpectrumFrame(
    val bandsDb: FloatArray,
    val bandMinHz: Float,
    val bandMaxHz: Float,
    val fundamentalHz: Float,
    val harmonicLevelsDb: FloatArray,
    val sequence: Long,
)

internal class SpectrumHistory(val capacity: Int) {
    private val frames = arrayOfNulls<FloatArray>(capacity)

    @Volatile
    var total: Long = 0
        private set

    @Synchronized
    fun add(bandsDb: FloatArray) {
        frames[(total % capacity).toInt()] = bandsDb
        total++
    }

    @Synchronized
    fun get(index: Long): FloatArray? =
        if (index < 0 || index >= total || index < total - capacity) null else frames[(index % capacity).toInt()]
}

private object SpectrumScale {
    const val FLOOR_DB = -100f
    const val CEILING_DB = 0f

    fun xFraction(frequencyHz: Float, minHz: Float, maxHz: Float): Float =
        if (frequencyHz <= 0f) 0f else (ln(frequencyHz / minHz) / ln(maxHz / minHz)).coerceIn(0f, 1f)

    fun yFraction(levelDb: Float): Float = ((levelDb - FLOOR_DB) / (CEILING_DB - FLOOR_DB)).coerceIn(0f, 1f)

    fun gridFrequencies(minHz: Float, maxHz: Float): List<Float> =
        listOf(50f, 100f, 200f, 500f, 1000f, 2000f, 5000f, 10000f).filter { it > minHz && it < maxHz }

    fun label(frequencyHz: Float): String =
        if (frequencyHz >= 1000f) "${(frequencyHz / 1000f).toInt()}k" else frequencyHz.toInt().toString()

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

private class SpectrogramBuffer(val columns: Int, val rows: Int) {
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

/** The Skia bitmap that replaces android.graphics.Bitmap. */
private class PixelImage(columns: Int, rows: Int) {
    private val bytes = ByteBuffer.allocate(columns * rows * 4).order(ByteOrder.LITTLE_ENDIAN)
    private val bitmap = Bitmap().apply {
        allocPixels(ImageInfo(columns, rows, ColorType.BGRA_8888, ColorAlphaType.PREMUL))
    }
    val image = bitmap.asComposeImageBitmap()

    fun set(argb: IntArray) {
        bytes.asIntBuffer().put(argb)  // little-endian ARGB ints are BGRA bytes
        bitmap.installPixels(bytes.array())
    }
}

@Composable
internal fun SpectrumPlot(frame: SpectrumFrame?, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val onSurface = MaterialTheme.colorScheme.onSurface
    val fill = MaterialTheme.colorScheme.secondary
    val labelStyle = TextStyle(color = onSurface.copy(alpha = 0.6f), fontSize = 11.sp)
    val harmonicStyle = TextStyle(color = CloseColor, fontSize = 12.sp)
    Canvas(modifier) {
        val bottomMargin = 18.dp.toPx()
        val plotHeight = size.height - bottomMargin
        val minHz = frame?.bandMinHz ?: 20f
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
            for (i in 1 until bands.size) {
                lineTo(i * step, y(bands[i]))
            }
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
                    drawLine(CloseColor.copy(alpha = 0.6f), Offset(x(hz), 0f), Offset(x(hz), plotHeight), strokeWidth = 1.5.dp.toPx(), pathEffect = dash)
                    val layout = measurer.measure("${k + 1}", harmonicStyle)
                    val top = (y(levelDb) - layout.size.height - 2.dp.toPx()).coerceAtLeast(0f)
                    drawText(layout, topLeft = Offset(x(hz) + 2.dp.toPx(), top))
                }
            }
        }
    }
}

@Composable
internal fun Spectrogram(frame: SpectrumFrame?, history: SpectrumHistory, modifier: Modifier = Modifier, columns: Int = 160) {
    val rows = 128
    val buffer = remember(columns) { SpectrogramBuffer(columns, rows) }
    val bitmap = remember(columns) { PixelImage(columns, rows) }
    var version by remember { mutableIntStateOf(0) }
    var drawn by remember(history) { mutableLongStateOf(maxOf(0L, history.total - columns)) }
    LaunchedEffect(frame?.sequence) {
        val total = history.total
        var added = false
        while (drawn < total) {
            history.get(drawn)?.let {
                buffer.push(it)
                added = true
            }
            drawn++
        }
        if (added) {
            bitmap.set(buffer.pixels)
            version++
        }
    }
    Canvas(modifier) {
        @Suppress("UNUSED_EXPRESSION") version  // redraw when a column is added
        drawImage(
            bitmap.image,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(columns, rows),
            dstSize = IntSize(size.width.toInt(), size.height.toInt()),
            filterQuality = FilterQuality.Low,
        )
    }
}

/*
 * The measurement of docs/adr/0006, "The two unknowns": the phone's spectrum and spectrogram, fed with a made-up
 * signal, 50 spectra a second. It records the time between frames, writes spike.txt and window.png into the folder
 * given as the first argument, and closes by itself. Deleted by task 002-07.
 */
package spike

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import java.awt.Robot
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

private const val SPECTRA_PER_SECOND = 50
private const val BANDS = 256  // engine::SpectrumSnapshot::kBands
private const val MIN_HZ = 20f
private const val MAX_HZ = 16000f
private const val WARM_UP_MS = 2000L
private const val MEASURE_NS = 10_000_000_000L

/** A string whose harmonics sway around 110 Hz, over a noisy floor. */
private fun madeUpSpectrum(sequence: Long, random: Random): SpectrumFrame {
    val fundamental = 110f * 2f.pow(sin(sequence / 40f) / 4f)
    val harmonics = FloatArray(8) { k -> -15f - 6f * k + 4f * sin(sequence / 7f + k) }
    val bands = FloatArray(BANDS) { i ->
        val hz = MIN_HZ * (MAX_HZ / MIN_HZ).pow(i / (BANDS - 1f))
        var level = -85f + 8f * random.nextFloat()
        for (k in harmonics.indices) {
            val distance = abs(ln(hz / (fundamental * (k + 1))))
            level = maxOf(level, -90f + (harmonics[k] + 90f) * exp(-(distance * distance) / 0.001f))
        }
        level
    }
    return SpectrumFrame(bands, MIN_HZ, MAX_HZ, fundamental, harmonics, sequence)
}

/** The layout of the phone's Spectrum tab in landscape. */
@Composable
private fun SpectrumScreen(frame: SpectrumFrame?, history: SpectrumHistory) {
    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().weight(1f)) {
            SpectrumPlot(frame, Modifier.fillMaxSize())
            val text = frame?.let { String.format(Locale.US, "A2  %.1f Hz", it.fundamentalHz) } ?: "Play a note"
            Text(
                text,
                modifier = Modifier.align(Alignment.TopStart)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.75f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                color = CloseColor,
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Spectrogram(frame, history, Modifier.fillMaxWidth().weight(0.45f), columns = 240)
    }
}

/** Value under which [percent] of the sorted [values] are (nearest rank). */
private fun percentile(values: List<Double>, percent: Int): Double =
    values[ceil(values.size * percent / 100.0).toInt() - 1]

fun main(args: Array<String>) {
    val output = File(args.firstOrNull() ?: ".").apply { mkdirs() }
    val frames = MutableStateFlow<SpectrumFrame?>(null)
    val history = SpectrumHistory(capacity = 240)
    thread(isDaemon = true, name = "made-up-signal") {
        val random = Random(1)
        val period = 1_000_000_000L / SPECTRA_PER_SECOND
        var next = System.nanoTime()
        var sequence = 0L
        while (true) {
            val frame = madeUpSpectrum(sequence++, random)
            history.add(frame.bandsDb)
            frames.value = frame
            next += period
            val wait = next - System.nanoTime()
            if (wait > 0) {
                Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
            }
        }
    }

    application {
        val state = rememberWindowState(position = WindowPosition(Alignment.Center), size = DpSize(1000.dp, 640.dp))
        Window(onCloseRequest = ::exitApplication, state = state, title = "MuffledDuck") {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFF2C14E), secondary = Color(0xFF8DB8FF))) {
                Surface(Modifier.fillMaxSize()) {
                    val frame by frames.collectAsState()
                    SpectrumScreen(frame, history)
                }
            }
            LaunchedEffect(Unit) {
                delay(WARM_UP_MS)
                val gapsMs = ArrayList<Double>()
                val start = withFrameNanos { System.nanoTime() }
                val spectraAtStart = history.total
                var previous = start
                while (previous - start < MEASURE_NS) {
                    val now = withFrameNanos { System.nanoTime() }
                    gapsMs.add((now - previous) / 1e6)
                    previous = now
                }
                val spectraPerSecond = (history.total - spectraAtStart) * 1e9 / (previous - start)
                gapsMs.sort()
                val mode = window.graphicsConfiguration.device.displayMode
                val report = String.format(
                    Locale.US,
                    "frames=%d median_ms=%.2f p95_ms=%.2f max_ms=%.2f renderApi=%s cores=%d spectra_per_s=%.1f " +
                        "window=%dx%d content=%dx%d screen=%dx%d refresh_hz=%d",
                    gapsMs.size, percentile(gapsMs, 50), percentile(gapsMs, 95), gapsMs.last(), window.renderApi,
                    Runtime.getRuntime().availableProcessors(), spectraPerSecond, window.width, window.height,
                    window.contentPane.width, window.contentPane.height, mode.width, mode.height, mode.refreshRate,
                )
                println(report)
                File(output, "spike.txt").writeText(report + "\n")
                window.toFront()
                delay(500)
                ImageIO.write(Robot().createScreenCapture(window.bounds), "png", File(output, "window.png"))
                exitApplication()
            }
        }
    }
}

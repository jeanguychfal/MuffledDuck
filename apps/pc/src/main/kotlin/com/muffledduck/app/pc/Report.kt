package com.muffledduck.app.pc

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.awt.ComposeWindow
import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.model.NoteNames
import java.awt.AWTException
import java.awt.Robot
import java.io.File
import java.io.IOException
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.math.ceil
import kotlinx.coroutines.delay

private const val WARM_UP_SECONDS = 2
private const val SECOND_NANOS = 1_000_000_000L

/**
 * `--report` (ADR 0007): after [seconds], writes report.txt (the reading, the time between frames, the renderer) and
 * window.png into [folder], then calls [onDone]. The first 2 s are not measured, unless there is no more than that.
 */
@Composable
internal fun Report(
    window: ComposeWindow,
    audio: AudioController,
    folder: File,
    seconds: Int,
    log: (String) -> Unit,
    onDone: () -> Unit,
) {
    LaunchedEffect(Unit) {
        val warmUp = if (seconds > WARM_UP_SECONDS) WARM_UP_SECONDS else 0
        delay(warmUp * 1000L)
        val gapsMs = ArrayList<Double>()
        val start = withFrameNanos { System.nanoTime() }
        var previous = start
        while (previous - start < (seconds - warmUp) * SECOND_NANOS) {
            val now = withFrameNanos { System.nanoTime() }
            gapsMs.add((now - previous) / 1e6)
            previous = now
        }
        gapsMs.sort()
        val lines = listOf(readingLine(audio), frameLine(window, gapsMs))
        lines.forEach { println(it) }
        try {
            folder.mkdirs()
            File(folder, "report.txt").writeText(lines.joinToString("") { "$it\n" })
            window.toFront()
            delay(500)
            ImageIO.write(Robot().createScreenCapture(window.bounds), "png", File(folder, "window.png"))
        } catch (e: IOException) {
            // The class only: a message may hold a path.
            log("report not written: ${e.javaClass.simpleName}")
        } catch (e: AWTException) {
            log("no picture of the window: ${e.javaClass.simpleName}")
        }
        onDone()
    }
}

private fun readingLine(audio: AudioController): String {
    val reading = audio.reading.value
    val status = audio.status.value
    val note = if (reading.hasPitch) NoteNames.name(reading.midi) else "-"
    return String.format(
        Locale.US,
        "reading has_pitch=%b note=%s midi=%d cents=%.3f hz=%.3f spectrum=%b input_running=%b dropped=%d",
        reading.hasPitch, note, reading.midi, reading.cents, reading.frequencyHz, audio.spectrum.value != null,
        status.inputRunning, status.droppedSamples,
    )
}

/** [gapsMs], the milliseconds between two frames, sorted. */
private fun frameLine(window: ComposeWindow, gapsMs: List<Double>): String {
    /** The value under which [percent] of them are (nearest rank). */
    fun percentile(percent: Int): Double =
        if (gapsMs.isEmpty()) 0.0 else gapsMs[ceil(gapsMs.size * percent / 100.0).toInt() - 1]

    val mode = window.graphicsConfiguration.device.displayMode
    return String.format(
        Locale.US,
        "frames=%d median_ms=%.2f p95_ms=%.2f max_ms=%.2f renderApi=%s cores=%d window=%dx%d content=%dx%d " +
            "screen=%dx%d refresh_hz=%d",
        gapsMs.size, percentile(50), percentile(95), percentile(100), window.renderApi,
        Runtime.getRuntime().availableProcessors(), window.width, window.height, window.contentPane.width,
        window.contentPane.height, mode.width, mode.height, mode.refreshRate,
    )
}

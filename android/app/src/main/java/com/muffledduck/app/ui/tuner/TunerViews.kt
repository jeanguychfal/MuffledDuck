package com.muffledduck.app.ui.tuner

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.muffledduck.app.R
import com.muffledduck.app.model.NoteNames
import com.muffledduck.app.model.TunerReading
import com.muffledduck.app.ui.TunerColors
import kotlin.math.abs

/** The note in big letters, cents and frequency, and the instrument hint below. */
@Composable
fun TunerReadout(reading: TunerReading, preferWritten: Boolean, noteSize: TextUnit, modifier: Modifier = Modifier) {
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        if (!reading.hasPitch) {
            Text("\u2013", fontSize = noteSize, color = dim, modifier = Modifier.testTag("note_name"))
            Text(stringResource(R.string.play_a_note), style = MaterialTheme.typography.titleMedium, color = dim)
            return@Column
        }
        val shown = reading.displayMidi(preferWritten)
        Text(
            NoteNames.name(shown),
            fontSize = noteSize,
            fontWeight = FontWeight.Bold,
            color = TunerColors.forCents(reading.cents, reading.tuningAdvice),
            modifier = Modifier.testTag("note_name"),
        )
        Text(
            stringResource(R.string.cents_and_hz, reading.cents, reading.frequencyHz),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.testTag("cents_text"),
        )
        val hint = when {
            reading.guitarString != 0 -> stringResource(
                R.string.guitar_string_hint, reading.guitarString,
                NoteNames.guitarStringName(reading.guitarString), reading.guitarStringCents,
            )
            reading.instrument.transposes && preferWritten -> stringResource(R.string.written_hint, NoteNames.name(reading.midi))
            reading.instrument.transposes -> stringResource(R.string.concert_hint, NoteNames.name(reading.writtenMidi))
            !reading.tuningAdvice -> stringResource(R.string.piano_hint)
            else -> null
        }
        if (hint != null) {
            Text(hint, style = MaterialTheme.typography.bodyLarge, color = dim, modifier = Modifier.testTag("tuner_hint"))
        }
    }
}

/** A scale from −50 to +50 cents with a needle at the reading; green zone ±5 cents. */
@Composable
fun TunerNeedle(reading: TunerReading, modifier: Modifier = Modifier, height: Dp = 96.dp) {
    val measurer = rememberTextMeasurer()
    val scaleColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
    val labelStyle = TextStyle(color = scaleColor, fontSize = 12.sp)
    Canvas(modifier.fillMaxWidth().height(height).testTag("tuner_needle")) {
        val left = 16.dp.toPx()
        val right = size.width - 16.dp.toPx()
        val baseline = size.height - 22.dp.toPx()
        fun xFor(cents: Float) = left + (cents.coerceIn(-50f, 50f) + 50f) / 100f * (right - left)

        drawRect(
            TunerColors.InTune.copy(alpha = 0.18f),
            topLeft = Offset(xFor(-5f), 4.dp.toPx()),
            size = androidx.compose.ui.geometry.Size(xFor(5f) - xFor(-5f), baseline - 4.dp.toPx()),
        )
        drawLine(scaleColor, Offset(left, baseline), Offset(right, baseline), strokeWidth = 2.dp.toPx())
        for (tick in -50..50 step 10) {
            val x = xFor(tick.toFloat())
            val tickHeight = if (tick == 0) baseline * 0.6f else baseline * 0.25f
            drawLine(scaleColor, Offset(x, baseline), Offset(x, baseline - tickHeight), strokeWidth = if (tick == 0) 3.dp.toPx() else 1.5.dp.toPx())
            val label = if (tick > 0) "+$tick" else "$tick"
            val layout = measurer.measure(label, labelStyle)
            drawText(layout, topLeft = Offset(x - layout.size.width / 2f, baseline + 4.dp.toPx()))
        }
        if (reading.hasPitch) {
            val color = TunerColors.forCents(reading.cents, reading.tuningAdvice)
            val x = xFor(reading.cents)
            drawLine(color, Offset(x, baseline), Offset(x, 2.dp.toPx()), strokeWidth = 5.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(color, radius = 7.dp.toPx(), center = Offset(x, baseline))
        }
    }
}

/** Pitch over time: cents of the last readings (oldest left), with the in-tune line. */
@Composable
fun PitchStrip(history: FloatArray, modifier: Modifier = Modifier) {
    val gridColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f)
    val lineColor = MaterialTheme.colorScheme.secondary
    Canvas(modifier.testTag("pitch_strip")) {
        fun yFor(cents: Float) = size.height / 2f - cents.coerceIn(-50f, 50f) / 50f * (size.height / 2f - 4.dp.toPx())
        for (level in listOf(-25f, 25f)) {
            drawLine(gridColor, Offset(0f, yFor(level)), Offset(size.width, yFor(level)), strokeWidth = 1.dp.toPx())
        }
        drawLine(TunerColors.InTune.copy(alpha = 0.7f), Offset(0f, yFor(0f)), Offset(size.width, yFor(0f)), strokeWidth = 2.dp.toPx())
        if (history.isEmpty()) {
            return@Canvas
        }
        val step = size.width / (history.size - 1).coerceAtLeast(1)
        val path = Path()
        var drawing = false
        history.forEachIndexed { i, cents ->
            if (cents.isNaN()) {
                drawing = false
            } else {
                val point = Offset(i * step, yFor(cents))
                if (drawing && abs(cents - history[i - 1]) < 60f) path.lineTo(point.x, point.y) else path.moveTo(point.x, point.y)
                drawing = true
            }
        }
        drawPath(path, lineColor, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Composable
fun dimColor(): Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)

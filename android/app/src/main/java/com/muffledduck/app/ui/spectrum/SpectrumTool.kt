package com.muffledduck.app.ui.spectrum

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.muffledduck.app.R
import com.muffledduck.app.audio.AudioNeed
import com.muffledduck.app.model.NoteNames
import com.muffledduck.app.model.TunerReading
import com.muffledduck.app.ui.SettingsSheetHost
import com.muffledduck.app.ui.Tool
import com.muffledduck.app.ui.ToolContext
import com.muffledduck.app.ui.TunerColors
import com.muffledduck.app.ui.settings.InstrumentControls

val SpectrumTool = Tool(
    id = "spectrum",
    title = R.string.tool_spectrum,
    icon = R.drawable.ic_tool_spectrum,
    needs = setOf(AudioNeed.TunerReadings, AudioNeed.Spectrum),
    hasSettingsSheet = true,
    portrait = { SpectrumPortrait(it) },
    landscape = { SpectrumLandscape(it) },
)

/** Small tuner reading drawn over the spectrum. */
@Composable
private fun ReadingOverlay(reading: TunerReading, preferWritten: Boolean, modifier: Modifier = Modifier) {
    val text = if (reading.hasPitch) {
        stringResource(R.string.overlay_reading, NoteNames.name(reading.displayMidi(preferWritten)), reading.cents, reading.frequencyHz)
    } else {
        stringResource(R.string.play_a_note)
    }
    Text(
        text,
        modifier = modifier
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.75f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .testTag("spectrum_overlay"),
        color = if (reading.hasPitch) TunerColors.forCents(reading.cents, reading.tuningAdvice) else MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.titleMedium,
    )
}

@Composable
private fun SpectrumPortrait(context: ToolContext) {
    val frame by context.audio.spectrum.collectAsState()
    val reading by context.audio.reading.collectAsState()
    val settings by context.settings.settings.collectAsState()
    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().weight(1f)) {
            SpectrumPlot(frame, Modifier.fillMaxSize())
            ReadingOverlay(reading, settings.showWritten, Modifier.align(Alignment.TopStart))
        }
        Spectrogram(frame, context.audio.spectrumHistory, Modifier.fillMaxWidth().weight(0.5f))
        InstrumentControls(context.settings)
    }
}

@Composable
private fun SpectrumLandscape(context: ToolContext) {
    val frame by context.audio.spectrum.collectAsState()
    val reading by context.audio.reading.collectAsState()
    val settings by context.settings.settings.collectAsState()
    SettingsSheetHost(context) {
        Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.fillMaxWidth().weight(1f)) {
                SpectrumPlot(frame, Modifier.fillMaxSize())
                ReadingOverlay(reading, settings.showWritten, Modifier.align(Alignment.TopStart))
            }
            Spectrogram(frame, context.audio.spectrumHistory, Modifier.fillMaxWidth().weight(0.45f), columns = 240)
        }
    }
}

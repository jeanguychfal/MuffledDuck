package com.muffledduck.app.ui.tuner

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.muffledduck.app.audio.AudioNeed
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.SettingsSheetHost
import com.muffledduck.app.ui.Tool
import com.muffledduck.app.ui.ToolContext
import com.muffledduck.app.ui.ToolIcons
import com.muffledduck.app.ui.phrase
import com.muffledduck.app.ui.settings.InstrumentControls

val TunerTool = Tool(
    id = "tuner",
    title = Phrases.toolTuner,
    icon = ToolIcons.tuner,
    needs = setOf(AudioNeed.TunerReadings),
    hasSettingsSheet = true,
    portrait = { TunerPortrait(it) },
    landscape = { TunerLandscape(it) },
)

@Composable
private fun TunerPortrait(context: ToolContext) {
    val reading by context.audio.reading.collectAsState()
    val history by context.audio.pitchHistory.collectAsState()
    val settings by context.settings.settings.collectAsState()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TunerReadout(reading, settings.showWritten, noteSize = 96.sp, modifier = Modifier.fillMaxWidth())
        TunerNeedle(reading)
        Text(phrase(Phrases.pitchHistory), style = MaterialTheme.typography.labelMedium, color = dimColor())
        PitchStrip(history, Modifier.fillMaxWidth().height(72.dp))
        Spacer(Modifier.height(4.dp))
        InstrumentControls(context.settings)
    }
}

@Composable
private fun TunerLandscape(context: ToolContext) {
    val reading by context.audio.reading.collectAsState()
    val history by context.audio.pitchHistory.collectAsState()
    val settings by context.settings.settings.collectAsState()
    SettingsSheetHost(context) {
        Row(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                TunerReadout(reading, settings.showWritten, noteSize = 88.sp)
                TunerNeedle(reading, height = 80.dp)
            }
            Column(Modifier.weight(1.2f).fillMaxHeight().padding(start = 16.dp, top = 40.dp, bottom = 8.dp)) {
                Text(phrase(Phrases.pitchHistory), style = MaterialTheme.typography.labelMedium, color = dimColor())
                PitchStrip(history, Modifier.fillMaxSize())
            }
        }
    }
}

package com.muffledduck.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.muffledduck.app.R
import com.muffledduck.app.model.Instrument
import com.muffledduck.app.settings.Settings
import com.muffledduck.app.settings.SettingsStore

/**
 * The settings a player changes while playing: instrument, A4 and (tenor sax) written/concert.
 * Shown inline in portrait, behind the ⚙ sheet in landscape, and in the Settings tool.
 */
@Composable
fun InstrumentControls(store: SettingsStore, modifier: Modifier = Modifier) {
    val settings by store.settings.collectAsState()
    Column(modifier.testTag("instrument_controls"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            for (instrument in Instrument.entries) {
                FilterChip(
                    selected = settings.instrument == instrument,
                    onClick = { store.update { it.copy(instrument = instrument) } },
                    label = { Text(instrument.displayName) },
                    modifier = Modifier.testTag("instrument_${instrument.key}"),
                )
            }
        }
        A4Stepper(settings.a4Hz) { hz -> store.update { it.copy(a4Hz = hz) } }
        if (settings.instrument.transposes) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                Text(stringResource(R.string.show_written), style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked = settings.showWritten,
                    onCheckedChange = { checked -> store.update { it.copy(showWritten = checked) } },
                    modifier = Modifier.padding(start = 12.dp).testTag("show_written"),
                )
            }
        }
    }
}

/** A4 = 440.0 Hz with − and + buttons (0.5 Hz steps, 430–450 Hz). */
@Composable
fun A4Stepper(a4Hz: Float, onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        FilledTonalIconButton(onClick = { onChange(Settings.clampA4(a4Hz - 0.5f)) }, modifier = Modifier.testTag("a4_down")) {
            Text("\u2212", style = MaterialTheme.typography.titleLarge)
        }
        Text(
            stringResource(R.string.a4_value, a4Hz),
            modifier = Modifier.width(150.dp).testTag("a4_value"),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleMedium,
        )
        FilledTonalIconButton(onClick = { onChange(Settings.clampA4(a4Hz + 0.5f)) }, modifier = Modifier.testTag("a4_up")) {
            Text("+", style = MaterialTheme.typography.titleLarge)
        }
    }
}

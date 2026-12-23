package com.muffledduck.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.muffledduck.app.audio.InputSource
import com.muffledduck.app.record.TakePhase
import com.muffledduck.app.settings.Settings
import com.muffledduck.app.settings.ThemeMode
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.PlatformTexts
import com.muffledduck.app.ui.Tool
import com.muffledduck.app.ui.ToolContext
import com.muffledduck.app.ui.ToolIcons
import com.muffledduck.app.ui.phrase
import kotlin.math.ln
import kotlin.math.exp
import kotlin.math.roundToInt

val SettingsTool = Tool(
    id = "settings",
    title = Phrases.toolSettings,
    icon = ToolIcons.settings,
    needs = emptySet(),
    hasSettingsSheet = false,
    portrait = { SettingsScreen(it) },
    landscape = { SettingsScreen(it) },
)

private const val TONE_MIN_HZ = 55f
private const val TONE_MAX_HZ = 1760f

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

/** A whole-number setting: label, Default button, slider, help text. */
@Composable
private fun IntSetting(
    label: String,
    value: Int,
    range: IntRange,
    default: Int,
    help: String,
    tag: String,
    onChange: (Int) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f).testTag("${tag}_value"))
        TextButton(onClick = { onChange(default) }, enabled = value != default) {
            Text(phrase(Phrases.settingDefault))
        }
    }
    Slider(
        value = value.toFloat(),
        onValueChange = { onChange(it.roundToInt()) },
        valueRange = range.first.toFloat()..range.last.toFloat(),
        modifier = Modifier.testTag("${tag}_slider"),
    )
    Text(help, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun TunerResponseControls(
    settings: Settings,
    texts: PlatformTexts,
    update: ((Settings) -> Settings) -> Unit,
) {
    IntSetting(
        label = phrase(Phrases.smoothingValue, settings.smoothingFrames, settings.smoothingMs),
        value = settings.smoothingFrames,
        range = Settings.MIN_SMOOTHING_FRAMES..Settings.MAX_SMOOTHING_FRAMES,
        default = Settings.DEFAULT_SMOOTHING_FRAMES,
        help = phrase(Phrases.smoothingHelp),
        tag = "smoothing",
    ) { frames -> update { it.copy(smoothingFrames = frames) } }
    IntSetting(
        label = phrase(Phrases.readingsValue, settings.readingsPerSecond),
        value = settings.readingsPerSecond,
        range = Settings.MIN_READINGS_PER_SECOND..Settings.MAX_READINGS_PER_SECOND,
        default = Settings.DEFAULT_READINGS_PER_SECOND,
        help = phrase(texts.readingsHelp),
        tag = "readings",
    ) { rate -> update { it.copy(readingsPerSecond = rate) } }
}

@Composable
private fun SettingsScreen(context: ToolContext) {
    val settings by context.settings.settings.collectAsState()
    val input by context.audio.inputSource.collectAsState()
    val status by context.audio.status.collectAsState()
    val record by context.record.state.collectAsState()
    // A take stays on the input it started with.
    val inputEnabled = record.phase == TakePhase.Idle
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("settings_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionTitle(phrase(Phrases.sectionInstrument))
        InstrumentControls(context.settings)
        HorizontalDivider()

        SectionTitle(phrase(Phrases.sectionTunerResponse))
        TunerResponseControls(settings, context.platform.texts) { change -> context.settings.update(change) }
        HorizontalDivider()

        SectionTitle(phrase(Phrases.sectionTheme))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (mode in ThemeMode.entries) {
                FilterChip(
                    selected = settings.theme == mode,
                    onClick = { context.settings.update { it.copy(theme = mode) } },
                    label = { Text(mode.name) },
                )
            }
        }
        HorizontalDivider()

        SectionTitle(phrase(Phrases.sectionInput))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = input == InputSource.Microphone,
                enabled = inputEnabled,
                onClick = { context.audio.setInput(InputSource.Microphone) },
                label = { Text(phrase(Phrases.inputMicrophone)) },
                modifier = Modifier.testTag("input_microphone"),
            )
            FilterChip(
                selected = input is InputSource.TestTone,
                enabled = inputEnabled,
                onClick = { context.audio.setInput(InputSource.TestTone((input as? InputSource.TestTone)?.frequencyHz ?: 440f)) },
                label = { Text(phrase(Phrases.inputTestTone)) },
                modifier = Modifier.testTag("input_test_tone"),
            )
        }
        (input as? InputSource.TestTone)?.let { tone ->
            Text(phrase(Phrases.testToneValue, tone.frequencyHz))
            // Logarithmic slider: equal distances = equal musical intervals.
            Slider(
                enabled = inputEnabled,
                modifier = Modifier.testTag("test_tone_slider"),
                value = ln(tone.frequencyHz / TONE_MIN_HZ) / ln(TONE_MAX_HZ / TONE_MIN_HZ),
                onValueChange = { position ->
                    val hz = TONE_MIN_HZ * exp(position * ln(TONE_MAX_HZ / TONE_MIN_HZ))
                    context.audio.setInput(InputSource.TestTone((hz * 10f).roundToInt() / 10f))
                },
            )
            Text(phrase(Phrases.testToneHelp), style = MaterialTheme.typography.bodySmall)
        }
        HorizontalDivider()

        SectionTitle(phrase(Phrases.sectionAbout))
        Text(phrase(Phrases.versionLabel, context.platform.version))
        Text(
            if (status.sampleRate > 0) phrase(Phrases.statusLine, status.sampleRate, status.droppedSamples, status.startCount)
            else phrase(Phrases.statusIdle),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.fillMaxWidth().testTag("status_line"),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(phrase(Phrases.settingsHelp), style = MaterialTheme.typography.bodySmall)
        }
    }
}

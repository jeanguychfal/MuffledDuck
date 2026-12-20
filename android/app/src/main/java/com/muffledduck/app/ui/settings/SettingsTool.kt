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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.muffledduck.app.BuildConfig
import com.muffledduck.app.R
import com.muffledduck.app.audio.InputSource
import com.muffledduck.app.settings.Settings
import com.muffledduck.app.settings.ThemeMode
import com.muffledduck.app.ui.Tool
import com.muffledduck.app.ui.ToolContext
import kotlin.math.ln
import kotlin.math.exp
import kotlin.math.roundToInt

val SettingsTool = Tool(
    id = "settings",
    title = R.string.tool_settings,
    icon = R.drawable.ic_tool_settings,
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

@Composable
private fun SmoothingControl(frames: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.smoothing_value, frames, frames * 1000 / Settings.READINGS_PER_SECOND),
            modifier = Modifier.weight(1f).testTag("smoothing_value"),
        )
        TextButton(onClick = { onChange(Settings.DEFAULT_SMOOTHING_FRAMES) }) {
            Text(stringResource(R.string.smoothing_reset))
        }
    }
    Slider(
        value = frames.toFloat(),
        onValueChange = { onChange(it.roundToInt()) },
        valueRange = Settings.MIN_SMOOTHING_FRAMES.toFloat()..Settings.MAX_SMOOTHING_FRAMES.toFloat(),
        steps = Settings.MAX_SMOOTHING_FRAMES - Settings.MIN_SMOOTHING_FRAMES - 1,
        modifier = Modifier.testTag("smoothing_slider"),
    )
    Text(stringResource(R.string.smoothing_help), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun SettingsScreen(context: ToolContext) {
    val settings by context.settings.settings.collectAsState()
    val input by context.audio.inputSource.collectAsState()
    val status by context.audio.status.collectAsState()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("settings_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionTitle(stringResource(R.string.section_instrument))
        InstrumentControls(context.settings)
        HorizontalDivider()

        SectionTitle(stringResource(R.string.section_tuner_response))
        SmoothingControl(settings.smoothingFrames) { frames -> context.settings.update { it.copy(smoothingFrames = frames) } }
        HorizontalDivider()

        SectionTitle(stringResource(R.string.section_theme))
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

        SectionTitle(stringResource(R.string.section_input))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = input == InputSource.Microphone,
                onClick = { context.audio.setInput(InputSource.Microphone) },
                label = { Text(stringResource(R.string.input_microphone)) },
                modifier = Modifier.testTag("input_microphone"),
            )
            FilterChip(
                selected = input is InputSource.TestTone,
                onClick = { context.audio.setInput(InputSource.TestTone((input as? InputSource.TestTone)?.frequencyHz ?: 440f)) },
                label = { Text(stringResource(R.string.input_test_tone)) },
                modifier = Modifier.testTag("input_test_tone"),
            )
        }
        (input as? InputSource.TestTone)?.let { tone ->
            Text(stringResource(R.string.test_tone_value, tone.frequencyHz))
            // Logarithmic slider: equal distances = equal musical intervals.
            Slider(
                value = ln(tone.frequencyHz / TONE_MIN_HZ) / ln(TONE_MAX_HZ / TONE_MIN_HZ),
                onValueChange = { position ->
                    val hz = TONE_MIN_HZ * exp(position * ln(TONE_MAX_HZ / TONE_MIN_HZ))
                    context.audio.setInput(InputSource.TestTone((hz * 10f).roundToInt() / 10f))
                },
            )
            Text(stringResource(R.string.test_tone_help), style = MaterialTheme.typography.bodySmall)
        }
        HorizontalDivider()

        SectionTitle(stringResource(R.string.section_about))
        Text(stringResource(R.string.version_label, BuildConfig.VERSION_NAME))
        Text(
            if (status.sampleRate > 0) stringResource(R.string.status_line, status.sampleRate, status.droppedSamples, status.startCount)
            else stringResource(R.string.status_idle),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.fillMaxWidth().testTag("status_line"),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.settings_help), style = MaterialTheme.typography.bodySmall)
        }
    }
}

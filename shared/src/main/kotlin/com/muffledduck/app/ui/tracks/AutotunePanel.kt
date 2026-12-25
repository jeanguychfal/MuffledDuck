package com.muffledduck.app.ui.tracks

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import com.muffledduck.app.tracks.Autotune
import com.muffledduck.app.tracks.Clarity
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksController
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.ui.Phrase
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.phrase
import kotlin.math.roundToInt

private val ROW = 48.dp

/** As wide as "Strength 100%", so that the slider beside it does not change its width with the figure. */
private val STRENGTH_WIDTH = 100.dp

private const val MOST_STRENGTH = 100
private const val STRENGTH_STEP = 5

/** The strength that is heard as each note in tune on average, with its vibrato. */
private const val NATURAL_STRENGTH = 50

/** The word for a strength of 0 to 100, by 5. */
internal fun strengthWord(percent: Int): Phrase = when {
    percent <= 0 -> Phrases.autotuneNoChange
    percent < NATURAL_STRENGTH -> Phrases.autotuneLight
    percent == NATURAL_STRENGTH -> Phrases.autotuneNatural
    percent < MOST_STRENGTH -> Phrases.autotuneTight
    else -> Phrases.autotuneRobotic
}

/** Opens the autotune of [track]; filled while it is on. */
@Composable
internal fun AutotuneButton(tracks: TracksController, state: TracksState, track: Track, a4Hz: Float) {
    val on = track.autotune?.on == true
    val label = phrase(Phrases.autotuneOf, track.recording.name)
    val modifier = Modifier.testTag("tracks_autotune").semantics {
        contentDescription = label
        toggleableState = ToggleableState(on)
    }
    val onClick = { tracks.openAutotune(a4Hz) }
    if (on) {
        Button(onClick = onClick, enabled = state.ready, contentPadding = NARROW_PADDING, modifier = modifier) {
            Text(phrase(Phrases.autotune))
        }
    } else {
        OutlinedButton(onClick = onClick, enabled = state.ready, contentPadding = NARROW_PADDING, modifier = modifier) {
            Text(phrase(Phrases.autotune))
        }
    }
}

/** The controls of the autotune of [track] in portrait: two rows. [onKey] asks for the key. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AutotuneRows(tracks: TracksController, state: TracksState, track: Track, a4Hz: Float, onKey: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        // With large text, on two lines.
        FlowRow(
            Modifier.fillMaxWidth().padding(end = 8.dp).heightIn(min = ROW),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val middle = Modifier.align(Alignment.CenterVertically)
            Box(middle) { AutotuneSwitch(tracks, state, track, a4Hz) }
            Box(middle) { KeyButton(state, track, onKey) }
            Box(middle) { DoneButton(tracks) }
        }
        val strength = rememberStrength(state, track)
        if (LocalDensity.current.fontScale > LARGE_TEXT) {
            StrengthTexts(strength.shown, Modifier)
            StrengthSlider(tracks, state, track, strength, Modifier.fillMaxWidth().padding(horizontal = 2.dp))
        } else {
            Row(Modifier.fillMaxWidth().heightIn(min = ROW), verticalAlignment = Alignment.CenterVertically) {
                StrengthTexts(strength.shown, Modifier.widthIn(min = STRENGTH_WIDTH))
                StrengthSlider(tracks, state, track, strength, Modifier.weight(1f).padding(horizontal = 8.dp))
            }
        }
    }
}

/** The controls of the autotune of [track] in the column of the landscape layout. */
@Composable
internal fun AutotuneColumn(tracks: TracksController, state: TracksState, track: Track, a4Hz: Float, onKey: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        AutotuneSwitch(tracks, state, track, a4Hz)
        KeyButton(state, track, onKey)
        val strength = rememberStrength(state, track)
        StrengthTexts(strength.shown, Modifier)
        StrengthSlider(tracks, state, track, strength, Modifier.fillMaxWidth().padding(horizontal = 2.dp))
        DoneButton(tracks)
    }
}

/** Off and disabled where the recording has no clear note. */
@Composable
private fun AutotuneSwitch(tracks: TracksController, state: TracksState, track: Track, a4Hz: Float) {
    val on = track.autotune?.on == true
    val enabled = state.ready && state.clarity != Clarity.None
    val label = phrase(Phrases.autotuneOf, track.recording.name)
    Row(
        Modifier.heightIn(min = ROW)
            .toggleable(value = on, enabled = enabled, role = Role.Switch) { tracks.setAutotune(it, a4Hz) }
            .semantics { contentDescription = label }
            .testTag("autotune_switch"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(phrase(Phrases.autotune), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = on, onCheckedChange = null, enabled = enabled)
    }
}

/** The key, as the button that changes it. */
@Composable
private fun KeyButton(state: TracksState, track: Track, onKey: () -> Unit) {
    val name = keyName(track.autotune?.key)
    val label = phrase(Phrases.autotuneKeyChange, name)
    OutlinedButton(
        onClick = onKey,
        enabled = state.ready && track.autotune?.on == true,
        contentPadding = NARROW_PADDING,
        modifier = Modifier.testTag("autotune_key").semantics { contentDescription = label },
    ) {
        Text(name)
        // Drawn: not every font has the sign.
        val color = LocalContentColor.current
        Canvas(Modifier.padding(start = 6.dp).size(8.dp, 5.dp)) {
            val sign = Path().apply {
                moveTo(0f, 0f)
                lineTo(size.width, 0f)
                lineTo(size.width / 2, size.height)
                close()
            }
            drawPath(sign, color)
        }
    }
}

/** Always enabled: it also gives up a search. */
@Composable
private fun DoneButton(tracks: TracksController) {
    OutlinedButton(
        onClick = tracks::closeAutotune,
        contentPadding = NARROW_PADDING,
        modifier = Modifier.testTag("autotune_done"),
    ) {
        Text(phrase(Phrases.autotuneDone))
    }
}

/** What the slider shows: the strength of the track, or where the finger is until it is released. */
private class Strength(private val track: Track) {
    var held by mutableStateOf<Float?>(null)
    val value: Float get() = held ?: (track.autotune ?: Autotune()).strength.toFloat()
    val shown: Int get() = (value / STRENGTH_STEP).roundToInt() * STRENGTH_STEP
}

@Composable
private fun rememberStrength(state: TracksState, track: Track): Strength = remember(state.ready, track) { Strength(track) }

/** "Strength 50%" over its word. */
@Composable
private fun StrengthTexts(percent: Int, modifier: Modifier) {
    Column(modifier) {
        Text(
            phrase(Phrases.autotuneStrength, percent),
            modifier = Modifier.testTag("autotune_strength_value"),
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            phrase(strengthWord(percent)),
            modifier = Modifier.testTag("autotune_strength_word"),
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

/** The strength changes when the finger or the mouse is released: one use is one step. */
@Composable
private fun StrengthSlider(
    tracks: TracksController,
    state: TracksState,
    track: Track,
    strength: Strength,
    modifier: Modifier,
) {
    val label = phrase(Phrases.autotuneStrengthSpoken, strength.shown, phrase(strengthWord(strength.shown)))
    val noTicks = SliderDefaults.colors(
        activeTickColor = Color.Transparent,
        inactiveTickColor = Color.Transparent,
        disabledActiveTickColor = Color.Transparent,
        disabledInactiveTickColor = Color.Transparent,
    )
    Slider(
        value = strength.value,
        onValueChange = { strength.held = it },
        onValueChangeFinished = {
            if (strength.held != null) {
                tracks.setStrength(strength.shown)
            }
            strength.held = null
        },
        enabled = state.ready && track.autotune?.on == true,
        valueRange = 0f..MOST_STRENGTH.toFloat(),
        steps = MOST_STRENGTH / STRENGTH_STEP - 1,
        colors = noTicks,
        modifier = modifier.semantics { contentDescription = label }.testTag("autotune_strength"),
    )
}

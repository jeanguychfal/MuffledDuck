package com.muffledduck.app.ui.tracks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.muffledduck.app.tracks.FASTEST_TEMPO
import com.muffledduck.app.tracks.Placing
import com.muffledduck.app.tracks.SLOWEST_TEMPO
import com.muffledduck.app.tracks.Tempos
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksController
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.phrase
import kotlin.math.roundToInt

private val ROW = 48.dp

/** As wide as "103.75%", so that the two buttons beside the number stay where they are. */
private val VALUE_WIDTH = 76.dp

/** In portrait, what the choice of the reference takes of the line of the slider, at most. */
private val REFERENCE_WIDTH = 168.dp

/** 0.1 %, the step of minus and plus. */
private const val STEP = 10

/** One percent, the step of the slider, and its ends in percent. */
private const val PERCENT = 100
private val PERCENTS = (SLOWEST_TEMPO / PERCENT).toFloat()..(FASTEST_TEMPO / PERCENT).toFloat()

/**
 * Whether the tempo of [track] can be set: not without its sound, as Repeat and Volume (design 008: a sound of the
 * project is missing).
 */
internal fun TracksState.stretches(track: Track): Boolean = track.id in shapes && track.recording.file !in unopened

/**
 * The controls of the Tempo tool in portrait: the number between minus and plus, Match and Done, then the slider and
 * the choice of the reference. With large text, Match goes under Done, and the choice has a line of its own. [onType] asks for the tempo.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TempoRows(tracks: TracksController, state: TracksState, track: Track, onType: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        FlowRow(
            Modifier.fillMaxWidth().padding(end = 8.dp).heightIn(min = ROW),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val middle = Modifier.align(Alignment.CenterVertically)
            Box(middle) { Value(tracks, state, track, onType) }
            if (LocalDensity.current.fontScale > LARGE_TEXT) {
                // Each on its own, Done first: it stays whole on the first line, and Match goes under.
                Box(middle) { TempoDone(tracks) }
                Box(middle) { MatchButton(tracks, state) }
            } else {
                Row(middle, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MatchButton(tracks, state)
                    TempoDone(tracks)
                }
            }
        }
        if (LocalDensity.current.fontScale > LARGE_TEXT) {
            TempoSlider(tracks, state, track, Modifier.fillMaxWidth().padding(end = 8.dp))
            ReferenceChoice(tracks, state, Modifier.align(Alignment.End).padding(end = 8.dp))
        } else {
            Row(Modifier.fillMaxWidth().heightIn(min = ROW), verticalAlignment = Alignment.CenterVertically) {
                TempoSlider(tracks, state, track, Modifier.weight(1f).padding(horizontal = 8.dp))
                ReferenceChoice(tracks, state, Modifier.widthIn(max = REFERENCE_WIDTH).padding(end = 8.dp))
            }
        }
    }
}

/** The controls of the Tempo tool in the column of the landscape layout. */
@Composable
internal fun TempoColumn(tracks: TracksController, state: TracksState, track: Track, onType: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Value(tracks, state, track, onType)
        Words()
        TempoSlider(tracks, state, track, Modifier.fillMaxWidth().padding(horizontal = 2.dp))
        if (LocalDensity.current.fontScale > LARGE_TEXT) {
            MatchButton(tracks, state)
            ReferenceChoice(tracks, state)
        } else {
            // On one line, so that Done stays in sight in a low window.
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MatchButton(tracks, state)
                ReferenceChoice(tracks, state, Modifier.weight(1f, fill = false))
            }
        }
        TempoDone(tracks)
    }
}

/** − the tempo +. A tap on the number types it. */
@Composable
private fun Value(tracks: TracksController, state: TracksState, track: Track, onType: () -> Unit) {
    val value = Tempos.text(track.tempo)
    val label = phrase(Phrases.tempoChange, track.recording.name, value)
    val usable = state.ready && state.stretches(track)
    Row(verticalAlignment = Alignment.CenterVertically) {
        // Not at 70 %, nor where the track would end after 31 minutes.
        val slower = usable && Placing.tempo(track, track.tempo - STEP) != track.tempo
        StepButton(Phrases.tempoSlower, "tempo_minus", plus = false, slower) { tracks.changeTempo(-STEP, it) }
        TextButton(
            onClick = onType,
            enabled = usable,
            contentPadding = PaddingValues(horizontal = 4.dp),
            modifier = Modifier.widthIn(min = VALUE_WIDTH).testTag("tempo_value").semantics {
                contentDescription = label
                liveRegion = LiveRegionMode.Polite
            },
        ) {
            Text(phrase(Phrases.tempoValue, value))
        }
        val faster = usable && Placing.tempo(track, track.tempo + STEP) != track.tempo
        StepButton(Phrases.tempoFaster, "tempo_plus", plus = true, faster) { tracks.changeTempo(STEP, it) }
    }
}

/** Slower at one end, faster at the other. */
@Composable
private fun Words() {
    Row(Modifier.fillMaxWidth().padding(end = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Word(phrase(Phrases.tempoSlower))
        Word(phrase(Phrases.tempoFaster))
    }
}

@Composable
private fun Word(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium)
}

/** What one use of the slider has set, from the first value to the release. */
private class SliderUse {
    var goesOn = false
}

/** 1 % at a time, set as it moves: one use is one step. */
@Composable
private fun TempoSlider(tracks: TracksController, state: TracksState, track: Track, modifier: Modifier) {
    val use = remember(state.ready) { SliderUse() }
    val label = phrase(Phrases.tempoOf, track.recording.name, Tempos.text(track.tempo))
    val noTicks = SliderDefaults.colors(
        activeTickColor = Color.Transparent,
        inactiveTickColor = Color.Transparent,
        disabledActiveTickColor = Color.Transparent,
        disabledInactiveTickColor = Color.Transparent,
    )
    Slider(
        value = track.tempo.toFloat() / PERCENT,
        onValueChange = {
            tracks.setTempo(it.roundToInt() * PERCENT, use.goesOn)
            use.goesOn = true
        },
        onValueChangeFinished = { use.goesOn = false },
        enabled = state.ready && state.stretches(track),
        valueRange = PERCENTS,
        steps = (PERCENTS.endInclusive - PERCENTS.start).toInt() - 1,
        colors = noTicks,
        modifier = modifier.semantics { contentDescription = label }.testTag("tempo_slider"),
    )
}

/** Always enabled, as that of the other tools. */
@Composable
private fun TempoDone(tracks: TracksController) {
    OutlinedButton(
        onClick = tracks::closeTool,
        contentPadding = NARROW_PADDING,
        modifier = Modifier.testTag("tempo_done"),
    ) {
        Text(phrase(Phrases.autotuneDone))
    }
}

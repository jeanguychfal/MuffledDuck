package com.muffledduck.app.ui.tracks

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.tracks.Tempos
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksController
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.tracks.heardTempos
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.TempoPhrases
import com.muffledduck.app.ui.phrase

/**
 * Tools, and its menu of what can be done to the whole of [track] (design 008). Filled while the track has a tempo or
 * an autotune that is on. [a4Hz] is the tuning of the settings, for an autotune that is opened for the first time.
 */
@Composable
internal fun ToolsButton(tracks: TracksController, state: TracksState, track: Track, a4Hz: Float) {
    var open by remember { mutableStateOf(false) }
    if (!state.ready) {
        LaunchedEffect(Unit) { open = false }
    }
    val tuned = track.autotune?.on == true
    // Of each section that is heard: with several, as the lane, their number and no percentage.
    val tempos = remember(track.sections, track.edits, track.tempo) { track.heardTempos() }
    val stretched = tempos.any { it != SAME_TEMPO }
    val on = tuned || stretched
    val label = phrase(Phrases.toolsOf, track.recording.name)
    val modifier = Modifier.testTag("tracks_tools").semantics {
        contentDescription = label
        toggleableState = ToggleableState(on)
    }
    Box {
        if (on) {
            Button(onClick = { open = true }, enabled = state.ready, contentPadding = NARROW_PADDING, modifier = modifier) {
                Text(phrase(Phrases.tools))
            }
        } else {
            OutlinedButton(
                onClick = { open = true },
                enabled = state.ready,
                contentPadding = NARROW_PADDING,
                modifier = modifier,
            ) {
                Text(phrase(Phrases.tools))
            }
        }
        DropdownMenu(expanded = open && state.ready, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(phrase(Phrases.toolsRepeat)) },
                onClick = {
                    open = false
                    tracks.openRepeat()
                },
                modifier = Modifier.testTag("tools_repeat"),
                enabled = state.canRepeat,
            )
            DropdownMenuItem(
                text = { Text(phrase(Phrases.toolsVolume)) },
                onClick = {
                    open = false
                    tracks.openVolume()
                },
                modifier = Modifier.testTag("tools_volume"),
                enabled = state.canVolume,
            )
            DropdownMenuItem(
                text = {
                    val text = if (!stretched) {
                        phrase(Phrases.toolsTempo)
                    } else if (tempos.size > 1) {
                        phrase(TempoPhrases.toolsTempoSections, tempos.size)
                    } else {
                        phrase(Phrases.toolsTempoAt, Tempos.text(tempos[0]))
                    }
                    Text(text)
                },
                onClick = {
                    open = false
                    tracks.openTempo()
                },
                modifier = Modifier.testTag("tools_tempo"),
                enabled = state.canTempo && state.stretches(track),
            )
            val autotune = phrase(Phrases.autotuneOf, track.recording.name)
            DropdownMenuItem(
                text = { Text(phrase(if (tuned) Phrases.toolsAutotuneOn else Phrases.autotune)) },
                onClick = {
                    open = false
                    tracks.openAutotune(a4Hz)
                },
                modifier = Modifier.testTag("tools_autotune").semantics {
                    contentDescription = autotune
                    toggleableState = ToggleableState(tuned)
                },
            )
        }
    }
}

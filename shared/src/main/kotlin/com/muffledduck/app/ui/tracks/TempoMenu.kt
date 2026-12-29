package com.muffledduck.app.ui.tracks

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.tracks.Tempos
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksController
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.tracks.countAfter
import com.muffledduck.app.tracks.joinsWith
import com.muffledduck.app.tracks.limitedTempo
import com.muffledduck.app.tracks.sectionTempo
import com.muffledduck.app.tracks.splitPlace
import com.muffledduck.app.tracks.tempoBpm
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.TempoPhrases
import com.muffledduck.app.ui.phrase

/**
 * ⋮ of the Tempo tool (design 010), for what is used once: **Even out**, or **As played** once evened, both once marks
 * changed since; **Original tempo**, back to 100%, as a tempo set by hand; and **Count double** and **Count half**,
 * each with the BPM that it would give, which change no sound.
 */
@Composable
internal fun TempoMenu(tracks: TracksController, state: TracksState, track: Track) {
    var open by remember { mutableStateOf(false) }
    val usable = state.ready && state.stretches(track)
    if (!usable) {
        LaunchedEffect(Unit) { open = false }
    }
    Box {
        IconAction(phrase(Phrases.recordingMenu, track.recording.name), "tempo_more", usable, { open = true }) { color ->
            for (dot in 0..2) {
                val at = Offset(size.width / 2f, size.height * (1 + 3 * dot) / 8f)
                drawCircle(color, radius = size.width / 9f, center = at)
            }
        }
        DropdownMenu(expanded = open && usable, onDismissRequest = { open = false }) {
            if (!state.evened || state.marksChanged) {
                val can = state.canEvenBeats
                // With sections it is disabled for another reason than marks (ADR 0023, until 9b): no text for it.
                val named = can || track.sections.isNotEmpty()
                DropdownMenuItem(
                    text = { Text(phrase(if (named) TempoPhrases.evenOut else TempoPhrases.evenNeedsMarks)) },
                    onClick = {
                        open = false
                        tracks.evenBeats()
                    },
                    enabled = can,
                    modifier = Modifier.testTag("tempo_even"),
                )
            }
            if (state.evened) {
                DropdownMenuItem(
                    text = { Text(phrase(TempoPhrases.asPlayed)) },
                    onClick = {
                        open = false
                        tracks.playAsPlayed()
                    },
                    enabled = state.canPlayAsPlayed,
                    modifier = Modifier.testTag("tempo_as_played"),
                )
            }
            SectionItem(tracks, state) { open = false }
            DropdownMenuItem(
                text = { Text(phrase(Phrases.originalTempo)) },
                onClick = {
                    open = false
                    tracks.setTempo(SAME_TEMPO)
                },
                // Not at it already, nor where the track would end after 31 minutes at any tempo nearer to it.
                enabled = state.limitedTempo(SAME_TEMPO) != state.sectionTempo,
                modifier = Modifier.testTag("tempo_original"),
            )
            for (double in listOf(true, false)) {
                val bpm = state.tempoBpm?.takeIf { state.countAfter(if (double) 1 else -1) != null }
                val name = phrase(if (double) TempoPhrases.countDouble else TempoPhrases.countHalf)
                val gives = bpm?.let { Tempos.shown(if (double) it * 2 else it / 2) }
                DropdownMenuItem(
                    text = { Text(if (gives == null) name else phrase(TempoPhrases.countGives, name, gives)) },
                    onClick = {
                        open = false
                        tracks.countBeats(double)
                    },
                    enabled = gives != null,
                    modifier = Modifier.testTag(if (double) "tempo_double" else "tempo_half"),
                )
            }
        }
    }
}

/**
 * **Join with section n** with the cursor on the start of a section, **Split here** elsewhere. The menu alone reads the
 * cursor, while it is open: something that plays moves it.
 */
@Composable
private fun SectionItem(tracks: TracksController, state: TracksState, onDone: () -> Unit) {
    val cursor by tracks.cursor.collectAsState()
    val joins = state.joinsWith(cursor)
    DropdownMenuItem(
        text = {
            Text(if (joins == null) phrase(TempoPhrases.splitHere) else phrase(TempoPhrases.joinSection, joins))
        },
        onClick = {
            onDone()
            if (joins == null) {
                tracks.splitHere()
            } else {
                tracks.joinHere()
            }
        },
        enabled = joins != null || state.splitPlace(cursor) != null,
        modifier = Modifier.testTag(if (joins == null) "tempo_split" else "tempo_join"),
    )
}

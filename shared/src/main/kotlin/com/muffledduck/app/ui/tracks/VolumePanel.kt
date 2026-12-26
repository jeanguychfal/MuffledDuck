package com.muffledduck.app.ui.tracks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.muffledduck.app.tracks.HIGHEST_CHANGE_DB
import com.muffledduck.app.tracks.LOWEST_CHANGE_DB
import com.muffledduck.app.tracks.TracksController
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.tracks.VolumeState
import com.muffledduck.app.ui.Phrase
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.phrase
import kotlin.math.roundToInt

private val ROW = 48.dp

/** As wide as "-30 dB", so that the two buttons beside the number stay where they are. */
private val VALUE_WIDTH = 52.dp

/** Changes the volume of the selection, or of the sounds; also in the menu of the tools while there is none. */
@Composable
internal fun VolumeButton(tracks: TracksController, state: TracksState) {
    VolumeControl(Phrases.toolsVolume, "tracks_volume", state.canVolume, tracks::openVolume)
}

/**
 * The controls of the Volume tool in portrait: two rows, or more with large text. [chosen]: a part is selected, and
 * the controls are those of it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VolumeRows(tracks: TracksController, state: TracksState, volume: VolumeState, chosen: Boolean) {
    Column(Modifier.fillMaxWidth()) {
        FlowRow(
            Modifier.fillMaxWidth().padding(end = 8.dp).heightIn(min = ROW),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val middle = Modifier.align(Alignment.CenterVertically)
            if (chosen) {
                Box(middle) { Change(tracks, state, volume) }
                Box(middle) { EvenOut(tracks, state) }
            } else {
                Box(middle) { EvenOutAll(tracks, state) }
            }
            Box(middle) { VolumeDone(tracks) }
        }
        Box(Modifier.heightIn(min = ROW), contentAlignment = Alignment.CenterStart) {
            if (chosen) {
                Unselect(tracks, state, enabled = state.ready && !volume.unreadable)
            } else {
                Pauses()
            }
        }
    }
}

/** The controls of the Volume tool in the column of the landscape layout. */
@Composable
internal fun VolumeColumn(tracks: TracksController, state: TracksState, volume: VolumeState) {
    Column(Modifier.fillMaxWidth()) {
        if (state.selection != null) {
            Change(tracks, state, volume)
            EvenOut(tracks, state)
            Unselect(tracks, state, enabled = state.ready && !volume.unreadable)
            VolumeDone(tracks)
        } else {
            EvenOutAll(tracks, state)
            VolumeDone(tracks)
            Pauses()
        }
    }
}

/** − the change since the part was selected +. */
@Composable
private fun Change(tracks: TracksController, state: TracksState, volume: VolumeState) {
    val value = volumeValue(volume.changedBy)
    val label = phrase(Phrases.volumeOfPart, value)
    Row(verticalAlignment = Alignment.CenterVertically) {
        val softer = state.canChangeVolume && !volume.silent && volume.changedBy > LOWEST_CHANGE_DB
        StepButton(Phrases.volumeSofterButton, "volume_minus", plus = false, softer) {
            tracks.changeVolume(-1)
        }
        Text(
            value,
            modifier = Modifier.widthIn(min = VALUE_WIDTH).testTag("volume_value").semantics {
                contentDescription = label
                liveRegion = LiveRegionMode.Polite
            },
            textAlign = TextAlign.Center,
        )
        val louder = state.canChangeVolume && !volume.silent && volume.changedBy < HIGHEST_CHANGE_DB
        StepButton(Phrases.volumeLouderButton, "volume_plus", plus = true, louder) {
            tracks.changeVolume(1)
        }
    }
}

private fun volumeValue(db: Int): String =
    if (db > 0) phrase(Phrases.volumeRaised, db) else phrase(Phrases.recordLevelDb, db)

@Composable
private fun EvenOut(tracks: TracksController, state: TracksState) {
    val label = phrase(Phrases.volumeEvenOutPart)
    VolumeControl(
        Phrases.volumeEvenOut, "volume_even_out", state.canEvenOut && state.volume?.silent != true, tracks::evenOut,
        Modifier.semantics { contentDescription = label },
    )
}

@Composable
private fun EvenOutAll(tracks: TracksController, state: TracksState) {
    VolumeControl(Phrases.volumeEvenOutAll, "volume_even_out_all", state.canEvenOutAll, tracks::evenOutAll)
}

/** Always enabled, as that of the other tools. */
@Composable
private fun VolumeDone(tracks: TracksController) {
    VolumeControl(Phrases.autotuneDone, "volume_done", enabled = true, tracks::closeTool)
}

@Composable
private fun VolumeControl(
    text: Phrase,
    tag: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = NARROW_PADDING,
        modifier = modifier.testTag(tag),
    ) {
        Text(phrase(text))
    }
}

@Composable
private fun Pauses() {
    Text(phrase(Phrases.volumePauses), Modifier.testTag("volume_pauses"), style = MaterialTheme.typography.bodyMedium)
}

/**
 * What the second line says with the tool open: that the sound cannot be read, else the sounds that could not be
 * brought all the way, else how far the selection is from the shared volume, else how many sounds there are.
 */
internal fun volumeText(state: TracksState, volume: VolumeState): String {
    // Without its sounds, nothing is said of them: not that there is none.
    if (volume.unreadable) {
        return phrase(Phrases.tracksSoundGone, state.current?.recording?.name.orEmpty())
    }
    // A search that a take gave up is made after it.
    if (volume.givenUp) {
        return phrase(Phrases.stopToEdit)
    }
    if (volume.notAllTheWay > 0) {
        return if (volume.notAllTheWay == 1) {
            phrase(Phrases.volumeOneNotAll)
        } else {
            phrase(Phrases.volumeNotAll, volume.notAllTheWay)
        }
    }
    val selected = volume.selected
    val shared = volume.shared
    if (state.selection != null && selected != null && shared != null) {
        val by = (selected - shared).roundToInt()
        return when {
            by < 0 -> phrase(Phrases.volumeSofter, -by)
            by > 0 -> phrase(Phrases.volumeLouder, by)
            else -> phrase(Phrases.volumeAtShared)
        }
    }
    return when (volume.sounds.size) {
        0 -> phrase(Phrases.volumeNoSound)
        1 -> phrase(Phrases.volumeOneSound)
        else -> phrase(Phrases.volumeSounds, volume.sounds.size)
    }
}

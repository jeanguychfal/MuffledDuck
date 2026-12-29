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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.model.TimeLine
import com.muffledduck.app.tracks.RepeatState
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksController
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.tracks.heardEvery
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.phrase

private val ROW = 48.dp

/** As wide as "99", so that the two buttons beside the number stay where they are. */
private val COUNT_WIDTH = 32.dp

/** 0.01 s, the step of One every. */
private const val EVERY_STEP = TICKS_PER_SECOND / 100L

/** Repeats the selection; absent from the menu of the tools while there is one. */
@Composable
internal fun RepeatButton(tracks: TracksController, state: TracksState) {
    OutlinedButton(
        onClick = tracks::openRepeat,
        enabled = state.canRepeat,
        contentPadding = NARROW_PADDING,
        modifier = Modifier.testTag("tracks_repeat"),
    ) {
        Text(phrase(Phrases.toolsRepeat))
    }
}

/** The controls of the Repeat tool in portrait: two rows, or more with large text. [onTypeEvery] asks for One every. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RepeatRows(
    tracks: TracksController,
    state: TracksState,
    track: Track,
    repeat: RepeatState,
    onTypeEvery: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        FlowRow(
            Modifier.fillMaxWidth().padding(end = 8.dp).heightIn(min = ROW),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val middle = Modifier.align(Alignment.CenterVertically)
            Row(middle, verticalAlignment = Alignment.CenterVertically) {
                Label(phrase(Phrases.repeatCopies), Modifier.padding(end = 8.dp))
                Copies(tracks, state, repeat)
            }
            Box(middle) { RepeatDone(tracks) }
        }
        FlowRow(Modifier.fillMaxWidth().heightIn(min = ROW)) {
            val middle = Modifier.align(Alignment.CenterVertically)
            Label(phrase(Phrases.repeatEvery), middle.padding(end = 8.dp))
            Box(middle) { Every(tracks, state, track, repeat, onTypeEvery) }
        }
    }
}

/** The controls of the Repeat tool in the column of the landscape layout. */
@Composable
internal fun RepeatColumn(
    tracks: TracksController,
    state: TracksState,
    track: Track,
    repeat: RepeatState,
    onTypeEvery: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Label(phrase(Phrases.repeatCopies), Modifier)
        Copies(tracks, state, repeat)
        Label(phrase(Phrases.repeatEvery), Modifier)
        Every(tracks, state, track, repeat, onTypeEvery)
        RepeatDone(tracks)
    }
}

@Composable
private fun Label(text: String, modifier: Modifier) {
    Text(text, modifier = modifier, style = MaterialTheme.typography.bodyMedium)
}

/** − the number of copies +. */
@Composable
private fun Copies(tracks: TracksController, state: TracksState, repeat: RepeatState) {
    // From the latest state: a held button may step before the screen is redrawn.
    fun add(copies: Int) {
        val now = tracks.state.value.repeat ?: return
        tracks.setCopies(now.copies + copies)
    }
    val label = phrase(Phrases.repeatCopiesSpoken, repeat.copies)
    Row(verticalAlignment = Alignment.CenterVertically) {
        StepButton(Phrases.repeatCopyLess, "repeat_copies_minus", plus = false, state.ready) { add(-1) }
        Text(
            repeat.copies.toString(),
            modifier = Modifier.widthIn(min = COUNT_WIDTH).testTag("repeat_copies").semantics {
                contentDescription = label
                liveRegion = LiveRegionMode.Polite
            },
            textAlign = TextAlign.Center,
        )
        StepButton(Phrases.repeatCopyMore, "repeat_copies_plus", plus = true, state.ready) { add(1) }
    }
}

/** − from one copy to the next +. A tap on the time types it. */
@Composable
private fun Every(
    tracks: TracksController,
    state: TracksState,
    track: Track,
    repeat: RepeatState,
    onTypeEvery: () -> Unit,
) {
    fun add(ticks: Long) {
        val now = tracks.state.value
        val current = now.current ?: return
        val shown = now.repeat ?: return
        tracks.setEvery(current.heardEvery(shown, shown.every) + ticks)
    }
    val time = TimeLine.text(track.heardEvery(repeat, repeat.every))
    val label = phrase(Phrases.repeatEveryChange, time)
    Row(verticalAlignment = Alignment.CenterVertically) {
        StepButton(Phrases.repeatEveryShorter, "repeat_every_minus", plus = false, state.ready) { add(-EVERY_STEP) }
        TextButton(
            onClick = onTypeEvery,
            enabled = state.ready,
            contentPadding = PaddingValues(horizontal = 4.dp),
            modifier = Modifier.testTag("repeat_every").semantics {
                contentDescription = label
                liveRegion = LiveRegionMode.Polite
            },
        ) {
            Text(time)
        }
        StepButton(Phrases.repeatEveryLonger, "repeat_every_plus", plus = true, state.ready) { add(EVERY_STEP) }
    }
}

/** Always enabled, as that of the autotune. */
@Composable
private fun RepeatDone(tracks: TracksController) {
    OutlinedButton(
        onClick = tracks::closeTool,
        contentPadding = NARROW_PADDING,
        modifier = Modifier.testTag("repeat_done"),
    ) {
        Text(phrase(Phrases.autotuneDone))
    }
}

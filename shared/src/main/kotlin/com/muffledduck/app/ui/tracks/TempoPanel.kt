package com.muffledduck.app.ui.tracks

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.muffledduck.app.tracks.Tempos
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksController
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.tracks.markAt
import com.muffledduck.app.tracks.sectionTempo
import com.muffledduck.app.tracks.steppedTempo
import com.muffledduck.app.tracks.mostStretched
import com.muffledduck.app.tracks.tempoBpm
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.TempoPhrases
import com.muffledduck.app.ui.phrase

private val ROW = 48.dp

/** As wide as "103.5 BPM", so that the two buttons beside the number stay where they are. */
private val VALUE_WIDTH = 84.dp

/** Of minus and plus in the column, where the BPM needs the room that their usual width takes. */
private val NARROW_STEP = 48.dp

/**
 * Whether the tempo of [track] can be set: not without its sound, as Repeat and Volume (design 008: a sound of the
 * project is missing).
 */
internal fun TracksState.stretches(track: Track): Boolean = track.id in shapes && track.recording.file !in unopened

/**
 * The controls of the Tempo tool in portrait (design 010): **Mark a beat**, Match, ⋮ and Done, then the BPM between
 * minus and plus and the choice of the reference. With large text, Match and ⋮ go under, and the choice has a line of
 * its own. [onType] asks for the BPM.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TempoRows(
    tracks: TracksController,
    state: TracksState,
    track: Track,
    hold: Hold = remember(track.id) { Hold() },
    onType: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        if (LocalDensity.current.fontScale > LARGE_TEXT) {
            FlowRow(
                Modifier.fillMaxWidth().padding(end = 8.dp).heightIn(min = ROW),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                // Done before Match: it stays whole on the first line.
                val middle = Modifier.align(Alignment.CenterVertically)
                Box(middle) { MarkButton(tracks, state, track) }
                Box(middle) { TempoDone(tracks) }
                Box(middle) { MatchButton(tracks, state) }
                Box(middle) { TempoMenu(tracks, state, track) }
            }
            Value(tracks, state, track, hold, onType)
            ReferenceChoice(tracks, state, Modifier.align(Alignment.End).padding(end = 8.dp))
        } else {
            Row(
                Modifier.fillMaxWidth().padding(end = 8.dp).heightIn(min = ROW),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MarkButton(tracks, state, track)
                MatchButton(tracks, state)
                TempoMenu(tracks, state, track)
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { TempoDone(tracks) }
            }
            Row(Modifier.fillMaxWidth().heightIn(min = ROW), verticalAlignment = Alignment.CenterVertically) {
                Value(tracks, state, track, hold, onType)
                Box(Modifier.weight(1f).padding(end = 8.dp), contentAlignment = Alignment.CenterEnd) {
                    ReferenceChoice(tracks, state)
                }
            }
        }
    }
}

/** The controls of the Tempo tool in the column of the landscape layout. */
@Composable
internal fun TempoColumn(
    tracks: TracksController,
    state: TracksState,
    track: Track,
    hold: Hold = remember(track.id) { Hold() },
    onType: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f, fill = false)) { MarkButton(tracks, state, track) }
            TempoMenu(tracks, state, track)
        }
        Value(tracks, state, track, hold, onType, Modifier.widthIn(max = NARROW_STEP))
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

/** A touch older than this is not of the clock that is read here: it counts as now. */
private const val LONGEST_TOUCH_MS = 500L

/**
 * **Mark a beat**, or **Remove mark** while the cursor is on a mark. It acts when the finger goes down, not at its
 * release: the beat is what was heard then. A screen reader and the keyboard click it as any button.
 */
@Composable
private fun MarkButton(tracks: TracksController, state: TracksState, track: Track) {
    val cursor = tracks.cursor.collectAsState()
    // The cursor moves 30 times a second: only the change of the text counts.
    val onMark by remember(state) { derivedStateOf { state.markAt(cursor.value) != null } }
    val enabled = state.ready && state.stretches(track)
    val latest = rememberUpdatedState(enabled)
    val act = rememberUpdatedState { touchedMsAgo: Long ->
        val mark = tracks.state.value.markAt(tracks.cursor.value)
        if (mark != null) {
            tracks.removeMark(mark)
        } else {
            tracks.markBeat(touchedMsAgo)
        }
    }
    val interactions = remember { MutableInteractionSource() }
    OutlinedButton(
        onClick = { act.value(0) },
        enabled = enabled,
        interactionSource = interactions,
        contentPadding = NARROW_PADDING,
        modifier = Modifier.testTag("tempo_mark").pointerInput(interactions) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val other = down.type == PointerType.Mouse && !currentEvent.buttons.isPrimaryPressed
                if (!latest.value || other) {
                    return@awaitEachGesture
                }
                // Taken: the button does not click again at the release.
                down.consume()
                val ago = System.nanoTime() / 1_000_000 - down.uptimeMillis
                act.value(if (ago in 0..LONGEST_TOUCH_MS) ago else 0)
                val press = PressInteraction.Press(down.position)
                interactions.tryEmit(press)
                val up = waitForUpOrCancellation(PointerEventPass.Initial)
                up?.consume()
                interactions.tryEmit(
                    if (up != null) PressInteraction.Release(press) else PressInteraction.Cancel(press),
                )
            }
        },
    ) {
        // As wide as the longer of the two, so that nothing moves beside it.
        Box(contentAlignment = Alignment.Center) {
            val hidden = Modifier.alpha(0f).clearAndSetSemantics {}
            Text(phrase(TempoPhrases.markBeat), if (onMark) hidden else Modifier)
            Text(phrase(TempoPhrases.removeMark), if (onMark) Modifier else hidden)
        }
    }
}

/** − the BPM +, and under the BPM the percentage, to read only. A tap on the number types it. */
@Composable
private fun Value(
    tracks: TracksController,
    state: TracksState,
    track: Track,
    hold: Hold,
    onType: () -> Unit,
    step: Modifier = Modifier,
) {
    // While − or + is held, all of this is of the section where it began, wherever the playback has taken the cursor.
    val shown = hold.section?.let { state.copy(section = it) } ?: state
    val bpm = shown.tempoBpm
    val number = bpm?.let(Tempos::shown)
    val percent = Tempos.text(shown.sectionTempo)
    val most = shown.tracks.firstOrNull { it.id == track.id }?.mostStretched(shown.section) ?: 0
    val alone = phrase(Phrases.tempoValue, percent)
    val under = if (most == 0) alone else phrase(TempoPhrases.stretchedBy, alone, most)
    val label = phrase(Phrases.tempoChange, track.recording.name, number ?: "\u2013", percent)
    val usable = shown.ready && shown.stretches(track) && bpm != null
    fun stepBy(faster: Boolean): (Boolean) -> Unit = { goesOn ->
        if (!goesOn && hold.section != null) {
            // The one that the controller takes for this press.
            hold.section = tracks.state.value.section
        }
        tracks.stepTempo(faster, goesOn)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        // Not at 70 %, nor where the track would end after 31 minutes.
        val slower = usable && shown.steppedTempo(false) != shown.sectionTempo
        Box(step.holds(tracks, hold)) {
            StepButton(Phrases.tempoSlower, "tempo_minus", plus = false, slower, stepBy(false))
        }
        TextButton(
            onClick = onType,
            enabled = usable,
            contentPadding = PaddingValues(horizontal = 4.dp),
            // Measured after the two buttons: with large text in the narrow column, "BPM" goes under the number.
            modifier = Modifier.weight(1f, fill = false).widthIn(min = VALUE_WIDTH).testTag("tempo_value").semantics {
                contentDescription = label
                liveRegion = LiveRegionMode.Polite
            },
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (number == null) phrase(Phrases.bpmUnknown) else phrase(Phrases.bpmValue, number),
                    textAlign = TextAlign.Center,
                )
                Text(under, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
            }
        }
        val faster = usable && shown.steppedTempo(true) != shown.sectionTempo
        Box(step.holds(tracks, hold)) {
            StepButton(Phrases.tempoFaster, "tempo_plus", plus = true, faster, stepBy(true))
        }
    }
}

/** The section where the finger went down on − or +, while it is there; null: neither is held. */
internal class Hold {
    var section by mutableStateOf<Int?>(null)
}

/** Keeps [hold] while a finger or the mouse is on this; it takes no touch from the button inside. */
private fun Modifier.holds(tracks: TracksController, hold: Hold): Modifier = pointerInput(hold) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        hold.section = tracks.state.value.section
        try {
            waitForUpOrCancellation(PointerEventPass.Initial)
        } finally {
            hold.section = null
        }
    }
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

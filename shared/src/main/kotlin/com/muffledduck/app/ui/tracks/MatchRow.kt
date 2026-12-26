package com.muffledduck.app.ui.tracks

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.muffledduck.app.tracks.MatchSaid
import com.muffledduck.app.tracks.Tool
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksController
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.tracks.beatsPerMinute
import com.muffledduck.app.tracks.canMatch
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.phrase

/** A name in a sentence of the second line has so many letters at most. */
private const val NAME_MOST = 20

/** Above this number, the tracks matched are counted, not named. */
private const val NAMED_MOST = 3

/** Of the tracks left as they were, at most so many are named. */
private const val MOST_LEFT_OUT = 2

/** **Match**: one tap, and no question. */
@Composable
internal fun MatchButton(tracks: TracksController, state: TracksState) {
    val reference = state.tracks.firstOrNull { it.id == state.match?.reference }
    val label = reference?.let { phrase(Phrases.matchTracks, it.recording.name) }
    OutlinedButton(
        onClick = tracks::match,
        enabled = state.canMatch,
        contentPadding = NARROW_PADDING,
        modifier = Modifier.testTag("tempo_match").semantics { label?.let { contentDescription = it } },
    ) {
        Text(phrase(Phrases.match))
    }
}

/**
 * **to *name* ▾**: the reference, and a menu of the tracks with that one marked. Nothing where there is none, as with
 * one track. Choosing changes no sound.
 */
@Composable
internal fun ReferenceChoice(tracks: TracksController, state: TracksState, modifier: Modifier = Modifier) {
    val reference = state.tracks.firstOrNull { it.id == state.match?.reference } ?: return
    var open by remember { mutableStateOf(false) }
    if (!state.ready) {
        LaunchedEffect(Unit) { open = false }
    }
    val label = phrase(Phrases.matchReferenceChange, reference.recording.name)
    Box(modifier) {
        TextButton(
            onClick = { open = true },
            enabled = state.ready,
            contentPadding = NARROW_PADDING,
            modifier = Modifier.testTag("tracks_reference").semantics { contentDescription = label },
        ) {
            // A long name is shortened, and the triangle stays.
            Text(
                phrase(Phrases.matchReference, reference.recording.name),
                modifier = Modifier.weight(1f, fill = false),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Triangle()
        }
        DropdownMenu(expanded = open && state.ready, onDismissRequest = { open = false }) {
            for (track in state.tracks) {
                val present = track.id == reference.id
                DropdownMenuItem(
                    text = { Text(track.recording.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = {
                        open = false
                        tracks.setReference(track.id)
                    },
                    modifier = Modifier.testTag("reference_${track.id}").semantics { selected = present },
                    enabled = track.recording.file !in state.unopened,
                    trailingIcon = if (present) {
                        { Check() }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

/** Points down: a menu opens. */
@Composable
private fun Triangle() {
    val color = LocalContentColor.current
    Canvas(Modifier.padding(start = 4.dp).size(8.dp, 5.dp)) {
        val path = Path().apply {
            moveTo(0f, 0f)
            lineTo(size.width, 0f)
            lineTo(size.width / 2, size.height)
            close()
        }
        drawPath(path, color)
    }
}

/** Marks the present reference. */
@Composable
private fun Check() {
    val color = LocalContentColor.current
    Canvas(Modifier.size(16.dp)) {
        val line = 2.dp.toPx()
        val low = Offset(size.width * 0.4f, size.height * 0.75f)
        drawLine(color, Offset(size.width * 0.1f, size.height * 0.45f), low, line)
        drawLine(color, low, Offset(size.width * 0.9f, size.height * 0.25f), line)
    }
}

private fun shortened(name: String): String {
    if (name.length <= NAME_MOST) {
        return name
    }
    var end = NAME_MOST - 1
    // Not between the two halves of one letter.
    if (name[end - 1].isHighSurrogate()) {
        end--
    }
    return name.substring(0, end).trimEnd() + "…"
}

private fun TracksState.named(id: Int): String? = tracks.firstOrNull { it.id == id }?.let { shortened(it.recording.name) }

private fun TracksState.named(ids: List<Int>): String = ids.mapNotNull { named(it) }.joinToString(", ")

/** Of the tracks left as they were, so that the second line stays short: "a, b and 3 more". */
private fun TracksState.someNamed(ids: List<Int>): String {
    if (ids.size <= MOST_LEFT_OUT) {
        return named(ids)
    }
    return phrase(Phrases.matchAndMore, named(ids.take(MOST_LEFT_OUT)), ids.size - MOST_LEFT_OUT)
}

/**
 * What the second line says of **Match** with the Tempo tool (design 008): what the last tap did, otherwise the beats of
 * the current track [track]. Null: nothing, as before the first tap.
 */
internal fun matchText(state: TracksState, track: Track): String? {
    val match = state.match?.takeIf { state.tool == Tool.Tempo } ?: return null
    val said = when (val last = match.said) {
        null -> null
        MatchSaid.NoBeat -> phrase(Phrases.matchNoBeat)
        is MatchSaid.NoBeatInReference -> state.named(last.id)?.let { phrase(Phrases.matchNoBeatInReference, it) }
        is MatchSaid.Done -> doneText(state, last)
    }
    if (said != null) {
        return said
    }
    val beats = state.beatsPerMinute
    if (beats == null) {
        // Set by hand, as was asked: the line of any track at its tempo.
        val none = track.id !in state.byHand &&
            (track.id in match.unsure || match.found[track.id]?.strongest?.frames?.isEmpty() == true)
        return if (none) phrase(Phrases.matchNoBeatIn, shortened(track.recording.name)) else null
    }
    val reference = beats.reference?.let { state.named(it) }
    val theirs = beats.referenceBpm
    return if (reference == null || theirs == null) {
        phrase(Phrases.matchBpm, beats.bpm)
    } else if (beats.asReference) {
        phrase(Phrases.matchBpmAs, beats.bpm, reference)
    } else {
        phrase(Phrases.matchBpmBeside, beats.bpm, reference, theirs)
    }
}

/**
 * The tracks matched and those left as they were. Null: nothing to add to the beats of the current track, as when it
 * alone was matched.
 */
private fun doneText(state: TracksState, done: MatchSaid.Done): String? {
    val others = done.noBeat.isNotEmpty() || done.byHand.isNotEmpty() || done.noRoom.isNotEmpty()
    val sentences = mutableListOf<String>()
    if (done.matched.isNotEmpty() && (others || done.matched != listOf(state.currentId))) {
        sentences.add(
            if (done.matched.size > NAMED_MOST) {
                phrase(Phrases.matchDoneCount, done.matched.size)
            } else {
                phrase(Phrases.matchDone, state.named(done.matched))
            },
        )
    }
    done.apart?.let { sentences.add(phrase(Phrases.matchOnAverage, it)) }
    if (done.noBeat.isNotEmpty()) {
        val alone = sentences.isEmpty() && done.byHand.isEmpty() && done.noRoom.isEmpty() &&
            done.noBeat.none { it in state.byHand }
        val text = if (alone) Phrases.matchNoBeatIn else Phrases.matchNoBeatAmong
        sentences.add(phrase(text, state.someNamed(done.noBeat)))
    }
    if (done.byHand.size > MOST_LEFT_OUT) {
        sentences.add(phrase(Phrases.matchByHandSeveral, state.someNamed(done.byHand)))
    } else {
        for (id in done.byHand) {
            state.named(id)?.let { sentences.add(phrase(Phrases.matchByHand, it)) }
        }
    }
    if (done.noRoom.isNotEmpty()) {
        sentences.add(phrase(Phrases.repeatNoRoom))
    }
    return sentences.joinToString(" ").takeIf { it.isNotEmpty() }
}

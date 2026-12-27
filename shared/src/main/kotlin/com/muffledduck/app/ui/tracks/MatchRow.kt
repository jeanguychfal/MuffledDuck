package com.muffledduck.app.ui.tracks

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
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

/** Where a sentence with one name does not fit, the name is shorter still. */
private val NAME_LENGTHS = listOf(NAME_MOST, 12, 8)

/** Above this number, the tracks matched are counted, not named. */
private const val NAMED_MOST = 3

/** Of the tracks left as they were, at most so many are named. */
private const val MOST_LEFT_OUT = 2

/**
 * The forms of what a tap did, longest first: how many names of each kind at most, and how long the name of a kind of one
 * track is. Counts alone last.
 */
private val DONE_FORMS = listOf(MOST_LEFT_OUT to NAME_MOST) + NAME_LENGTHS.map { 1 to it } + (0 to NAME_MOST)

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

private fun shortened(name: String, most: Int = NAME_MOST): String {
    if (name.length <= most) {
        return name
    }
    var end = most - 1
    // Not between the two halves of one letter.
    if (name[end - 1].isHighSurrogate()) {
        end--
    }
    return name.substring(0, end).trimEnd() + "…"
}

private fun TracksState.named(id: Int, most: Int = NAME_MOST): String? =
    tracks.firstOrNull { it.id == id }?.let { shortened(it.recording.name, most) }

/**
 * The name of one track in [most] letters; null where another track of the window would read the same, as two takes of a
 * day do once their times are cut off.
 */
private fun TracksState.told(id: Int, most: Int): String? {
    val name = tracks.firstOrNull { it.id == id }?.recording?.name ?: return null
    val short = shortened(name, most)
    return short.takeIf {
        short == name || tracks.none { it.id != id && shortened(it.recording.name, most) == short }
    }
}

/** As [told] below [NAME_MOST]; at it, the name as every line has it: for a sentence that has no count to give way to. */
private fun TracksState.shorter(id: Int, most: Int): String? = if (most < NAME_MOST) told(id, most) else named(id)

/** "a, b, c"; or, where more than [names] of them are left out of it, "a, b and 3 more". */
private fun TracksState.named(ids: List<Int>, names: Int): String {
    val all = ids.mapNotNull { named(it) }
    return if (all.size <= names) {
        all.joinToString(", ")
    } else {
        phrase(Phrases.matchAndMore, all.take(names).joinToString(", "), all.size - names)
    }
}

/**
 * What the second line says of **Match** with the Tempo tool (design 008): what the last tap did, otherwise the beats of
 * the current track [track]. In the longest form first, then the shorter ones for a line that cannot hold it: fewer
 * names, then counts. Empty: nothing, as before the first tap.
 */
internal fun matchForms(state: TracksState, track: Track): List<String> {
    val match = state.match?.takeIf { state.tool == Tool.Tempo } ?: return emptyList()
    val forms = when (val last = match.said) {
        null -> emptyList()
        MatchSaid.NoBeat -> listOf(phrase(Phrases.matchNoBeat))
        is MatchSaid.NoBeatInReference -> NAME_LENGTHS.mapNotNull { most ->
            state.shorter(last.id, most)?.let { phrase(Phrases.matchNoBeatInReference, it) }
        }
        is MatchSaid.Done -> DONE_FORMS.mapNotNull { (names, most) -> doneText(state, last, names, most) }
    }
    return forms.ifEmpty { (NAME_LENGTHS + 0).mapNotNull { beatsText(state, track, it) } }.distinct()
}

/** The beats of [track], with names of [most] letters at most; 0: with the count in place of its own name. */
private fun beatsText(state: TracksState, track: Track, most: Int): String? {
    val match = state.match ?: return null
    val beats = state.beatsPerMinute
    if (beats == null) {
        // Set by hand, as was asked: the line of any track at its tempo.
        val none = track.id !in state.byHand &&
            (track.id in match.unsure || match.found[track.id]?.strongest?.frames?.isEmpty() == true)
        if (!none) {
            return null
        }
        return if (most == 0) {
            "${phrase(Phrases.matchNoBeatInOne)} ${phrase(Phrases.matchSetByHand)}"
        } else {
            state.shorter(track.id, most)?.let { phrase(Phrases.matchNoBeatIn, it) }
        }
    }
    if (most == 0) {
        return null
    }
    val reference = beats.reference?.let { state.shorter(it, most) ?: return null }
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
 * The tracks matched and those left as they were, with [names] of each kind at most; 0: counts alone. Null: nothing to
 * add to the beats of the current track, as when it alone was matched.
 */
private fun doneText(state: TracksState, done: MatchSaid.Done, names: Int, most: Int): String? {
    // The names of a kind; that of a kind of one track is [most] letters long at most. Null: the name tells nothing.
    fun named(ids: List<Int>, atMost: Int): String? {
        val one = ids.singleOrNull() ?: return state.named(ids, atMost)
        return state.told(one, most)
    }
    val others = done.noBeat.isNotEmpty() || done.byHand.isNotEmpty() || done.noRoom.isNotEmpty()
    val sentences = mutableListOf<String>()
    val matched = done.matched.size
    if (matched > 0 && (others || done.matched != listOf(state.currentId))) {
        sentences.add(
            if (names == 0 && matched == 1) {
                phrase(Phrases.matchDoneOne)
            } else if (names == 0 || matched > NAMED_MOST) {
                phrase(Phrases.matchDoneCount, matched)
            } else {
                // Up to three are named where there is room, then one and the number of the others.
                phrase(Phrases.matchDone, named(done.matched, if (names == MOST_LEFT_OUT) NAMED_MOST else names) ?: return null)
            },
        )
    }
    done.apart?.let { sentences.add(phrase(Phrases.matchOnAverage, it)) }
    if (done.noBeat.isNotEmpty()) {
        val alone = sentences.isEmpty() && done.byHand.isEmpty() && done.noRoom.isEmpty() &&
            done.noBeat.none { it in state.byHand }
        sentences.add(
            if (names > 0) {
                val text = if (alone) Phrases.matchNoBeatIn else Phrases.matchNoBeatAmong
                phrase(text, named(done.noBeat, names) ?: return null)
            } else {
                val count = if (done.noBeat.size == 1) {
                    phrase(Phrases.matchNoBeatInOne)
                } else {
                    phrase(Phrases.matchNoBeatInCount, done.noBeat.size)
                }
                if (alone) "$count ${phrase(Phrases.matchSetByHand)}" else count
            },
        )
    }
    val byHand = done.byHand.size
    if (byHand > 0) {
        if (names == 0) {
            sentences.add(
                if (byHand == 1) phrase(Phrases.matchByHandOne) else phrase(Phrases.matchByHandCount, byHand),
            )
        } else if (byHand > names && byHand > 1) {
            sentences.add(phrase(Phrases.matchByHandSeveral, state.named(done.byHand, names)))
        } else {
            // One sentence each.
            for (id in done.byHand) {
                val name = if (byHand == 1) state.told(id, most) else state.named(id)
                sentences.add(phrase(Phrases.matchByHand, name ?: return null))
            }
        }
    }
    if (done.noRoom.isNotEmpty()) {
        sentences.add(phrase(Phrases.repeatNoRoom))
    }
    return sentences.joinToString(" ").takeIf { it.isNotEmpty() }
}

/**
 * The second line with the Tempo tool. It is as high as the hint that the tool opens with, at this width and text size,
 * so that what **Match** says takes nothing from the drawings. It shows [text], or the first of [forms] that fits in
 * that height, the last one cut with an ellipsis; a screen reader says the first. [modifier] places it, [textModifier]
 * is that of the text itself.
 */
@Composable
internal fun TempoLine(
    text: String,
    forms: List<String>,
    color: Color,
    style: TextStyle,
    modifier: Modifier,
    textModifier: Modifier,
) {
    BoxWithConstraints(modifier) {
        val measurer = rememberTextMeasurer()
        val width = Constraints(maxWidth = constraints.maxWidth)
        val density = LocalDensity.current
        val hint = phrase(Phrases.tempoDragHint)
        val lines = remember(measurer, hint, style, width, density) {
            measurer.measure(hint, style, constraints = width).lineCount
        }
        // Measured when the sentence or the room changes, not at each frame.
        val shown = remember(measurer, forms, lines, style, width, density) {
            forms.firstOrNull { measurer.measure(it, style, constraints = width).lineCount <= lines }
                ?: forms.lastOrNull()
        }
        val full = forms.firstOrNull()
        val spoken = if (full != null && full != shown) {
            Modifier.semantics { contentDescription = full }
        } else {
            Modifier
        }
        Text(
            shown ?: text,
            modifier = textModifier.then(spoken),
            style = style,
            color = color,
            minLines = lines,
            // What is not of Match is never cut: an error stays whole.
            maxLines = if (forms.isEmpty()) Int.MAX_VALUE else lines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

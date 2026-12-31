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
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.tracks.BeatsPerMinute
import com.muffledduck.app.tracks.EditedTime
import com.muffledduck.app.tracks.EvenSaid
import com.muffledduck.app.tracks.LaneState
import com.muffledduck.app.tracks.MatchSaid
import com.muffledduck.app.tracks.PartId
import com.muffledduck.app.tracks.Tool
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksController
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.tracks.apartOf
import com.muffledduck.app.tracks.beatsPerMinute
import com.muffledduck.app.tracks.canMatch
import com.muffledduck.app.tracks.canSplitAt
import com.muffledduck.app.tracks.largeChange
import com.muffledduck.app.tracks.marking
import com.muffledduck.app.tracks.partAtCursor
import com.muffledduck.app.tracks.ticksAt
import com.muffledduck.app.tracks.sectionTempo
import com.muffledduck.app.ui.Phrase
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.TempoPhrases
import com.muffledduck.app.ui.phrase
import kotlin.math.abs
import kotlin.math.roundToLong

/** A name in a sentence of the second line has so many letters at most. */
private const val NAME_MOST = 20

/** Where a sentence with one name does not fit, the name is shorter still. */
private val NAME_LENGTHS = listOf(NAME_MOST, 12, 8)

/** **Match all**: one tap, and no question. */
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

/**
 * What the second line says of the beats with the Tempo tool (designs 008 and 010): what the last tap on **Match** did,
 * otherwise what the current track [track] has and what to mark next. In the longest form first, then the shorter ones
 * for a line that cannot hold it: fewer names, then counts. Empty: nothing, as before the search.
 */
internal fun matchForms(state: TracksState, track: Track): List<String> {
    val match = state.match?.takeIf { state.tool == Tool.Tempo } ?: return emptyList()
    val forms = when (val last = match.said) {
        null -> if (guides(state)) emptyList() else togetherForms(state)
        MatchSaid.NoBeat -> listOf(phrase(TempoPhrases.noBeatAnywhere))
        is MatchSaid.NoBeatInReference -> NAME_LENGTHS.mapNotNull { most ->
            state.shorter(last.id, most)?.let { phrase(TempoPhrases.noBeatInReference, it) }
        }
        // A large change is said in place of all that is calm.
        is MatchSaid.Done -> largeChangeForms(state, track, last).let { large ->
            withRest(state, last, large, warns = true).takeIf { large.isNotEmpty() }
        } ?: run {
            // Where Match refused the track for its change of tempo: where to split it.
            val refused = refusedAdvice(state, track, last)
            val noRoom = phrase(Phrases.repeatNoRoom).takeIf { last.noRoom.isNotEmpty() }
            val warnings = listOfNotNull(
                phrase(TempoPhrases.onBeat).takeIf { state.currentId in last.onBeat },
                state.apartOf(last)?.let { phrase(Phrases.matchOnAverage, it) },
                refused,
                noRoom,
            ).joinToString(" ")
            val calm = if (guides(state)) emptyList() else togetherForms(state)
            val forms = if (warnings.isEmpty()) calm else listOf(warnings)
            withRest(state, last, forms, warns = refused != null || noRoom != null)
        }
    }
    return forms.ifEmpty { beatsForms(state, track) }.distinct()
}

/**
 * [forms], what was done, and where **Match** left a section of a track out, that it did and what to try: of the current
 * track, else of another one, which is then named. A warning, in [forms] if [warns] or of the beats at the cursor, goes
 * first.
 */
private fun withRest(state: TracksState, done: MatchSaid.Done, forms: List<String>, warns: Boolean): List<String> {
    val id = done.partly.firstOrNull { it == state.currentId } ?: done.partly.firstOrNull() ?: return forms
    val asks = state.marking?.unsure != null || state.beatsPerMinute == null
    if (forms.isEmpty() && asks) {
        return forms
    }
    fun about(sentence: Phrase): List<String> {
        val text = phrase(sentence)
        return if (id == state.currentId) {
            listOf(text)
        } else {
            NAME_LENGTHS.mapNotNull { most ->
                state.shorter(id, most)?.let { phrase(TempoPhrases.aboutTrack, it, text) }
            }
        }
    }
    val short = about(TempoPhrases.notAllMatched)
    // Where the line has no room for both: the warning alone, else this before all that is calm.
    return if (warns) {
        forms.map { "$it ${short.first()}" } + forms
    } else {
        val long = about(TempoPhrases.saveThenMatch)
        forms.map { "$it ${long.first()}" } + long + short
    }
}

/** The warning of a tempo far from that of the recording; empty: there is none to give. */
private fun largeChangeForms(state: TracksState, current: Track, done: MatchSaid.Done): List<String> {
    val large = state.largeChange(done) ?: return emptyList()
    // Rounded away from 100%, so that the number shown is one that is told: 89.99% is not "90.0%".
    fun shown(steps: Int): Int =
        if (large.tempo < SAME_TEMPO) large.tempo / steps else (large.tempo + steps - 1) / steps
    if (large.id == current.id) {
        return listOf(phrase(TempoPhrases.largeChange, shown(10) / 10.0))
    }
    val percent = shown(100).toDouble()
    return NAME_LENGTHS.mapNotNull { most ->
        state.shorter(large.id, most)?.let { phrase(TempoPhrases.largeChangeIn, it, percent) }
    }
}

/**
 * What **Even out** or **As played** says, in the place of anything about **Match**; longest first. It is about the
 * current track, or about another one, which is then named: a match that the limits of an evened track stop says it
 * this way. Empty: nothing.
 */
internal fun evenForms(state: TracksState): List<String> {
    val said = state.evenSaid ?: return emptyList()
    val text = when (said) {
        is EvenSaid.LargeChange -> phrase(TempoPhrases.evenedLarge, minutes(said.at), said.percent)
        is EvenSaid.OutOfRange -> {
            // An evened part keeps its speeds until it is evened again.
            val outOfRange = if (state.keepsSpeeds(said.id)) TempoPhrases.evenedOutOfRange else TempoPhrases.evenOutOfRange
            phrase(outOfRange, minutes(said.at))
        }
        is EvenSaid.NoRoom -> phrase(Phrases.repeatNoRoom)
    }
    if (said.id == state.currentId) {
        return listOf(text)
    }
    return NAME_LENGTHS.mapNotNull { most ->
        state.shorter(said.id, most)?.let { phrase(TempoPhrases.aboutTrack, it, text) }
    }.distinct()
}

/**
 * Whether the track [id] has speeds of an evening: of the current track, those of its section at the cursor, which the
 * message is then about.
 */
private fun TracksState.keepsSpeeds(id: Int): Boolean =
    if (id == currentId) evened else tracks.firstOrNull { it.id == id }?.evening?.isNotEmpty() == true

/** A mark that stays further than this from its line, in a track that was refused, is said. In seconds, as heard. */
private const val MARK_AWAY = 0.05

/**
 * The largest distance, in seconds as heard, of a mark of the current track [track] from its line, in the section at the
 * cursor. Null: that section has no mark.
 */
internal fun marksApart(state: TracksState, track: Track): Double? {
    val apart = state.match?.marked?.get(PartId(track.id, state.section))?.apart ?: return null
    return apart * SAME_TEMPO / state.sectionTempo
}

/**
 * Where the current track [track] can be split, as heard in ticks: at the mark of the section at the cursor where its
 * tempo changes, in its first place in the section. Null: no mark is named, or **Split here** does not work there.
 */
private fun splitNear(state: TracksState, track: Track): Long? {
    val part = state.partAtCursor() ?: return null
    val seconds = state.match?.marked?.get(part.id)?.split ?: return null
    val sound = part.track
    val named = part.frameOf(sound.speedMap.unevened((seconds * sound.sampleRate).roundToLong()))
    // An evened sound can round a frame off the mark: the one heard nearest.
    val (mark, frame) = EditedTime.pieces(track.recordedFrames, track.edits)
        .flatMap { piece ->
            track.marks.filter { it >= piece.recorded && it < piece.recorded + piece.length }
                .map { it to piece.first + it - piece.recorded }
        }
        .minByOrNull { (_, at) -> abs(at - named) } ?: return null
    return track.ticksAt(frame).takeIf { track.canSplitAt(mark, frame) }
}

/**
 * Where to split the current track [track], which the **Match** [done] left as it was, with how far its marks stay from
 * their line. Null: it was not left so, it is the reference, its marks are near their line, or no place is named.
 */
private fun refusedAdvice(state: TracksState, track: Track, done: MatchSaid.Done): String? {
    if (track.id !in done.noBeat || track.id == state.match?.reference) {
        return null
    }
    val apart = marksApart(state, track)?.takeIf { it > MARK_AWAY } ?: return null
    return splitNear(state, track)?.let { phrase(TempoPhrases.splitNear, apart, minutes(it)) }
}

/** Under so many beats between the first and the last mark, the next place is all that the line says. */
private const val FEW_BEATS = 8

/** The beats of [track], the current one, and what to mark: said where no tap on **Match all** has a word. */
private fun beatsForms(state: TracksState, track: Track): List<String> {
    val match = state.match ?: return emptyList()
    val marking = state.marking
    val unsure = marking?.unsure
    if (unsure != null) {
        return listOf(phrase(TempoPhrases.notSure, minutes(unsure)))
    }
    val beats = state.beatsPerMinute
    if (beats == null) {
        val part = PartId(track.id, state.section)
        val none = part in match.unsure ||
            (match.lines[part] ?: match.found[part]?.strongest)?.frames?.isEmpty() == true
        return when {
            marking != null -> listOf(phrase(TempoPhrases.markOneMore))
            !none -> emptyList()
            else -> NAME_LENGTHS.mapNotNull { most ->
                state.shorter(track.id, most)?.let { phrase(TempoPhrases.noBeatIn, it) }
            } + "${phrase(Phrases.matchNoBeatInOne)} ${phrase(TempoPhrases.markTwo)}"
        }
    }
    val next = marking?.next
    val said = NAME_LENGTHS.mapNotNull { bpmText(state, beats, it) }
    return when {
        next == null -> said
        marking.beats < FEW_BEATS -> listOf(phrase(TempoPhrases.markNext, minutes(next)))
        // Where the reference does not fit, it goes before the place does.
        else -> (said + bpmAlone(beats)).map { phrase(TempoPhrases.nextNear, it, minutes(next)) }
    }
}

/** The BPM, with the reference named in [most] letters at most; null: its name tells nothing in so many. */
private fun bpmText(state: TracksState, beats: BeatsPerMinute, most: Int): String? {
    val id = beats.reference
    val theirs = beats.referenceBpm
    if (id == null || theirs == null) {
        return bpmAlone(beats)
    }
    val reference = state.shorter(id, most) ?: return null
    val slowest = beats.slowest
    val fastest = beats.fastest
    return if (slowest != null && fastest != null) {
        phrase(TempoPhrases.unevenBpmBeside, slowest, fastest, reference, theirs)
    } else if (beats.asReference) {
        phrase(Phrases.matchBpmAs, beats.bpm, reference)
    } else {
        phrase(Phrases.matchBpmBeside, beats.bpm, reference, theirs)
    }
}

private fun bpmAlone(beats: BeatsPerMinute): String {
    val slowest = beats.slowest
    val fastest = beats.fastest
    return if (slowest != null && fastest != null) {
        phrase(TempoPhrases.unevenBpm, slowest, fastest)
    } else {
        phrase(Phrases.matchBpm, beats.bpm)
    }
}

/** "0:09": a place is about there, so without the hundredths. */
internal fun minutes(ticks: Long): String {
    val seconds = (ticks + TICKS_PER_SECOND / 2) / TICKS_PER_SECOND
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

/** While the user marks the current track, the second line guides the marking (design 010). */
private fun guides(state: TracksState): Boolean {
    val marking = state.marking ?: return false
    return marking.unsure != null || marking.next != null || state.beatsPerMinute == null
}

/**
 * Of all the tracks next to the leader (design 011): what a tap would move, or how many are together. Empty: the lanes
 * say nothing yet, as with one track or while the beats are searched.
 */
private fun togetherForms(state: TracksState): List<String> {
    val match = state.match ?: return emptyList()
    val reference = match.reference ?: return emptyList()
    val leader = match.lanes[reference] ?: return emptyList()
    // Every track that has its sound counts, also one that nothing can be told of: it is not "together".
    val others = state.tracks.filter { it.id != reference && it.recording.file !in state.unopened }
        .map { match.lanes[it.id] }
    if (others.isEmpty()) {
        return emptyList()
    }
    if (leader == LaneState.MarkTwoBeats && others.all { it == LaneState.MarkTwoBeats }) {
        return listOf(phrase(TempoPhrases.noBeatAnywhere))
    }
    val together = others.count { it == LaneState.Together }
    val movable = others.count { it != LaneState.Together && it != LaneState.MarkTwoBeats }
    // Before a tap, with nothing to move and nothing together: the current track says what it needs.
    if (leader != LaneState.MarkTwoBeats && together == 0 && movable == 0 && match.said == null) {
        return emptyList()
    }
    return NAME_LENGTHS.mapNotNull { most ->
        val name = state.shorter(reference, most) ?: return@mapNotNull null
        when {
            leader == LaneState.MarkTwoBeats -> phrase(TempoPhrases.noBeatInReference, name)
            together == others.size -> phrase(TempoPhrases.allTogether, name)
            together > 0 || match.said != null || movable == 0 ->
                phrase(TempoPhrases.someTogether, together, others.size, name)
            movable == 1 -> phrase(TempoPhrases.matchOntoOne, name)
            else -> phrase(TempoPhrases.matchOnto, movable, name)
        }
    }
}

/**
 * The second line with the Tempo tool. It is as high as the longest of its usual sentences, at this width and text
 * size, so that what it says takes nothing from the drawings. It shows [text], or the first of [forms] that fits in
 * that height, the last one cut with an ellipsis; with [whole], none is cut, and the line grows as far as the last one
 * needs. A screen reader says the first. [modifier] places it, [textModifier]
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
    whole: Boolean = false,
) {
    BoxWithConstraints(modifier) {
        val measurer = rememberTextMeasurer()
        val width = Constraints(maxWidth = constraints.maxWidth)
        val density = LocalDensity.current
        // The longest of the usual sentences.
        val usual = phrase(TempoPhrases.notSure, "0:00")
        val lines = remember(measurer, usual, style, width, density) {
            measurer.measure(usual, style, constraints = width).lineCount
        }
        // Measured when the sentence or the room changes, not at each frame.
        val shown = remember(measurer, forms, lines, whole, style, width, density) {
            fun height(form: String) = measurer.measure(form, style, constraints = width).lineCount
            val room = if (whole) maxOf(lines, forms.lastOrNull()?.let(::height) ?: 0) else lines
            forms.firstOrNull { height(it) <= room } ?: forms.lastOrNull()
        }
        val full = forms.firstOrNull()
        val spoken = if (full != null && full != shown) {
            Modifier.semantics { contentDescription = full }
        } else {
            Modifier
        }
        Text(
            // An empty text has no height: the line keeps its own also with nothing to say.
            shown ?: text.ifEmpty { " " },
            modifier = textModifier.then(spoken),
            style = style,
            color = color,
            minLines = lines,
            // What is not of Match is never cut: an error stays whole.
            maxLines = if (forms.isEmpty() || whole) Int.MAX_VALUE else lines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

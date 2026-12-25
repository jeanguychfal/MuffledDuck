package com.muffledduck.app.ui.tracks

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.muffledduck.app.Note
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.edit.Selections
import com.muffledduck.app.edit.WaveformGeometry
import com.muffledduck.app.tracks.BarKind
import com.muffledduck.app.tracks.EditedTime
import com.muffledduck.app.tracks.MusicalKey
import com.muffledduck.app.tracks.NoteBar
import com.muffledduck.app.tracks.NoteBars
import com.muffledduck.app.tracks.NoteRules
import com.muffledduck.app.tracks.PitchMap
import com.muffledduck.app.tracks.TICKS_PER_SECOND
import com.muffledduck.app.tracks.TimeLine
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.tracks.of
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.phrase
import com.muffledduck.app.ui.tuner.dimColor
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.flow.StateFlow

/** A bar is this much of its row, and never lower than this, so that the three kinds stay apart. */
private const val BAR_OF_ROW = 0.7f
private val LEAST_BAR = 8.dp
private val BAR_CORNER = 2.dp
private val HOLLOW_LINE = 1.5.dp
private val DOT_RADIUS = 2.5.dp
private val PLAYED_LINE = 1.dp

/** Points of the line of the pitch played are at least this far apart, in pixels. */
private const val PLAYED_STEP = 2f

/** Rows lower than this do not all have their name. */
private val NAMED_ROW = 14.dp
private val NAME_SIZE = 11.sp

/** Large text does not make the names larger than this: they stay within the margin and their rows. */
private val MOST_NAME_SIZE = 12.dp
private val NAME_INDENT = 2.dp
private val ROW_LINE = 1.dp
private val BORDER = 2.dp
private const val ROW_ALPHA = 0.08f
private const val LINE_ALPHA = 0.08f
private const val DIMMED_ALPHA = 0.35f
private const val SELECTION_ALPHA = 0.25f

/** A note is also caught this far above and below its bar. */
private val BAR_REACH = 24.dp

/** A finger moves at least this far for one semitone. */
private val LEAST_SEMITONE = 16.dp

/** A drag ends this near an end of the sound: it goes there. */
private val SNAP = 8.dp

/** More than any move: what is left of it is as far as the notes go. */
private const val FARTHEST = 1000

/** "C♯4", for a MIDI number: C4 is 60. */
internal fun noteName(midi: Int): String = Note.entries[midi.mod(12)].sharpName + (midi.floorDiv(12) - 1)

/** A bar, and where its sound is in the recording: a frame of the edited sound plus [shift]. */
internal class ShownBar(val bar: NoteBar, val shift: Long)

/** The bars of [track]. To be kept: working them out takes 50 ms for a long track with many corrections. */
private fun shownBars(track: Track, map: PitchMap): List<ShownBar> {
    val pieces = EditedTime.pieces(track.recordedFrames, track.edits)
    return NoteBars.of(track, map).map { bar ->
        // Pieces are in order: the last one that starts before the bar has it.
        val piece = pieces.last { it.first <= bar.range.first }
        ShownBar(bar, piece.recorded - piece.first)
    }
}

/** Where the notes are drawn in a drawing of [width] by [height]: the common time line, and one row a semitone. */
internal class NoteGeometry(
    private val view: FrameRange,
    private val track: Track,
    val rows: IntRange,
    width: Float,
    val height: Float,
    density: Density,
) {
    private val time = WaveformGeometry(view, width, with(density) { TIME_MARGIN.toPx() })
    val left = time.margin
    val right = width - time.margin
    val row = height / rows.count()
    private val barHeight = maxOf(row * BAR_OF_ROW, with(density) { LEAST_BAR.toPx() })

    /** Of the frame [frame] of the edited sound. */
    fun x(frame: Long): Float = time.xOf(track.start + TimeLine.ticks(frame, track.sampleRate))

    /** The middle of the row of [midi]; between two rows for a pitch between two notes. */
    fun y(midi: Double): Float = ((rows.last - midi + 0.5) * row).toFloat()

    /** The bar of the frames [range] at the pitch [midi]; it may go past the margins. */
    fun bar(range: FrameRange, midi: Double): Rect {
        val first = x(range.first)
        val middle = y(midi)
        return Rect(first, middle - barHeight / 2, maxOf(first + 1f, x(range.end)), middle + barHeight / 2)
    }
}

private class NoteColors(
    val bar: Color,
    val chosen: Color,
    val surface: Color,
    val played: Color,
    val name: Color,
    val line: Color,
    /** The rows that are tinted are those in the key on a dark surface, the others on a light one. */
    val row: Color,
    val dark: Boolean,
)

@Composable
private fun noteColors(): NoteColors {
    val scheme = MaterialTheme.colorScheme
    return NoteColors(
        bar = scheme.secondary,
        chosen = scheme.primary,
        surface = scheme.surface,
        played = scheme.onSurface,
        name = dimColor(),
        line = scheme.onSurface.copy(alpha = LINE_ALPHA),
        row = scheme.onSurface.copy(alpha = ROW_ALPHA),
        dark = scheme.surface.luminance() < 0.5f,
    )
}

/**
 * The notes of the current track as bars, on the time line of the large view (design 007): each at the height of the
 * pitch heard, with a thin line at the pitch played. Full: automatic; with a dot: placed by hand; hollow: left as
 * played. [onMove] moves the chosen notes by semitones; [onDragged] tells how far they are being dragged, then null.
 * [onBars] is called each time the bars are worked out.
 */
@Composable
internal fun TrackNotes(
    state: TracksState,
    cursor: StateFlow<Long>,
    onTap: (Long) -> Unit,
    onSelect: (FrameRange) -> Unit,
    onRemoveSelection: () -> Unit,
    onShow: (FrameRange) -> Unit,
    onMove: (Int) -> Unit,
    onDragged: (Int?) -> Unit,
    modifier: Modifier = Modifier,
    onBars: () -> Unit = {},
) {
    val track = state.current
    val map = track?.let { state.pitchMaps.of(it) }
    val bars = remember(map, track?.edits, track?.autotune, if (mutant == 7) state else null) {
        if (track == null || map == null) {
            emptyList()
        } else {
            onBars()
            shownBars(track, map)
        }
    }
    val on = track?.autotune?.on == true
    val chosen = remember(bars, state.selection, on) {
        if (on) NoteBars.chosen(bars.map { it.bar }, state.selection) else emptySet()
    }
    val rows = remember(bars, track, state.view) {
        NoteBars.rows(
            bars.map { it.bar },
            if (track == null) {
                state.view
            } else {
                FrameRange(
                    TimeLine.frames(state.view.first - track.start, track.sampleRate),
                    TimeLine.frames(state.view.end - track.start, track.sampleRate),
                )
            },
        )
    }
    // Kept from the first touch to the last finger up, so that nothing moves under the finger.
    var held by remember { mutableStateOf<IntRange?>(null) }
    // Where the notes that are being dragged would go: the MIDI number of each.
    var moving by remember { mutableStateOf<Map<Int, Int>>(emptyMap()) }
    val shownRows = if (mutant == 6) rows else held ?: rows
    val current = rememberUpdatedState(state)
    val drawnBars = rememberUpdatedState(bars)
    val drawnRows = rememberUpdatedState(rows)
    val actions = rememberUpdatedState(Actions(onTap, onSelect, onRemoveSelection, onShow))
    val noteActions = rememberUpdatedState(
        NoteActions(onMove, onDragged, hold = { held = it }, preview = { moving = it }),
    )
    val colors = noteColors()
    val cursorColor = MaterialTheme.colorScheme.onSurface
    val at = cursor.collectAsState()
    val measurer = rememberTextMeasurer()
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = TIME_MARGIN),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ViewTime(state.view.first, "view_start")
            Text(
                track?.recording?.name ?: "",
                modifier = Modifier.weight(1f).testTag("current_name"),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            ViewTime(state.view.end, "view_end")
        }
        Box(
            Modifier.fillMaxWidth().weight(1f).testTag("notes_drawing")
                .noteGestures(current, cursor, drawnBars, drawnRows, actions, noteActions)
                .wheel(current, actions),
        ) {
            if (track != null && map != null) {
                Spacer(
                    Modifier.fillMaxSize().drawBehind {
                        val geometry = NoteGeometry(state.view, track, shownRows, size.width, size.height, this)
                        drawRows(geometry, track.autotune?.key, colors, measurer)
                        drawChosen(geometry, state.selection, colors.chosen)
                        clipRect(left = if (mutant == 28) 0f else geometry.left, right = if (mutant == 28) size.width else geometry.right) {
                            for (shown in bars) {
                                val midi = if (mutant == 11) null else moving[shown.bar.note]
                                // A note being moved is drawn as it will be: placed by hand.
                                val heard = midi?.toDouble() ?: shown.bar.heard
                                val kind = if (midi != null) BarKind.ByHand else shown.bar.kind
                                drawNote(geometry, shown, map, heard, kind, on, chosen, colors)
                            }
                        }
                    },
                )
                // A layer of its own: it moves while playing.
                Spacer(Modifier.fillMaxSize().drawBehind { drawCursor(state.view, at.value, cursorColor) })
            }
            SpokenNotes(state, cursor, bars, actions)
        }
    }
}

/** The rows, those outside the key darker, and their names at the left. */
private fun DrawScope.drawRows(geometry: NoteGeometry, key: MusicalKey?, colors: NoteColors, measurer: TextMeasurer) {
    val named = if ((mutant == 17) || geometry.row >= NAMED_ROW.toPx()) 1 else ceil(NAMED_ROW.toPx() / geometry.row).toInt()
    val style = TextStyle(fontSize = minOf(NAME_SIZE.toPx(), MOST_NAME_SIZE.toPx()).toSp())
    for (midi in geometry.rows) {
        val top = geometry.y(midi + 0.5)
        if (NoteRules.allowed(midi, if (mutant == 16) null else key) == colors.dark) {
            drawRect(colors.row, Offset(0f, top), Size(size.width, geometry.row))
        }
        drawRect(colors.line, Offset(0f, top), Size(size.width, ROW_LINE.toPx()))
        if (midi.mod(named) == 0) {
            val name = measurer.measure(noteName(midi), style)
            drawText(
                name,
                colors.name,
                Offset(NAME_INDENT.toPx(), geometry.y(midi.toDouble()) - name.size.height / 2f),
            )
        }
    }
}

/** The selection, with its borders: the chosen notes are those whose middle is in it. There are no grips. */
private fun DrawScope.drawChosen(geometry: NoteGeometry, selection: FrameRange?, color: Color) {
    if (selection == null) {
        return
    }
    val first = maxOf(geometry.x(selection.first), geometry.left)
    val end = minOf(geometry.x(selection.end), geometry.right)
    if (end <= first) {
        return
    }
    drawRect(color.copy(alpha = SELECTION_ALPHA), Offset(first, 0f), Size(end - first, size.height))
    val border = BORDER.toPx()
    if (geometry.x(selection.first) >= geometry.left) {
        drawRect(color, Offset(first - border, 0f), Size(border, size.height))
    }
    if (geometry.x(selection.end) <= geometry.right) {
        drawRect(color, Offset(end, 0f), Size(border, size.height))
    }
}

/** One bar, if it is in the view, with the line of the pitch played over it. */
private fun DrawScope.drawNote(
    geometry: NoteGeometry,
    shown: ShownBar,
    map: PitchMap,
    heard: Double,
    kind: BarKind,
    on: Boolean,
    chosen: Set<Int>,
    colors: NoteColors,
) {
    val rect = geometry.bar(shown.bar.range, heard)
    if (rect.right <= geometry.left || rect.left >= geometry.right) {
        return
    }
    val solid = if (shown.bar.note in chosen && !(mutant == 29)) colors.chosen else colors.bar
    val color = if (on || (mutant == 20)) solid else solid.copy(alpha = DIMMED_ALPHA)
    val corner = CornerRadius(BAR_CORNER.toPx())
    if (kind == BarKind.Original && !(mutant == 15)) {
        val line = HOLLOW_LINE.toPx()
        val inside = rect.deflate(line / 2)
        drawRoundRect(color, inside.topLeft, inside.size, corner, style = Stroke(line))
    } else {
        drawRoundRect(color, rect.topLeft, rect.size, corner)
    }
    drawPlayed(geometry, shown, map, if (on) colors.played else colors.played.copy(alpha = DIMMED_ALPHA))
    if (kind == BarKind.ByHand && !(mutant == 14)) {
        // In the middle of what is seen of the bar, over the line.
        val middle = (maxOf(rect.left, geometry.left) + minOf(rect.right, geometry.right)) / 2
        drawCircle(colors.surface, DOT_RADIUS.toPx(), Offset(middle, rect.center.y))
    }
}

/** The pitch played along the bar: one point for each 2 px at most. */
private fun DrawScope.drawPlayed(geometry: NoteGeometry, shown: ShownBar, map: PitchMap, color: Color) {
    val note = map.notes[shown.bar.note]
    // From the tuning of the map, 440 Hz, to that of the track.
    val offset = if (mutant == 13) 0.0 else note.midi - shown.bar.played
    val first = shown.bar.range.first + shown.shift
    val end = shown.bar.range.end + shown.shift
    val path = Path()
    var drawnAt: Float? = null
    for (mark in note.firstMark until note.endMark) {
        val frame = map.marks[mark].roundToLong()
        if (frame < first || frame >= end) {
            continue
        }
        val x = geometry.x(frame - shown.shift)
        val last = drawnAt
        if (last != null && x - last < (if (mutant == 30) 0f else PLAYED_STEP)) {
            continue
        }
        val y = geometry.y(map.pitches[mark] - offset)
        if (last == null) {
            path.moveTo(x, y)
        } else {
            path.lineTo(x, y)
        }
        drawnAt = x
    }
    drawPath(path, color, style = Stroke(PLAYED_LINE.toPx()))
}

/**
 * What the screen reader has in place of the drawing: the slider of the cursor with the actions of the waveform, and
 * one that chooses the note at the cursor. A node of its own, as on the waveform: only it follows the cursor.
 */
@Composable
private fun SpokenNotes(
    state: TracksState,
    cursor: StateFlow<Long>,
    bars: List<ShownBar>,
    actions: State<Actions>,
) {
    val ticks by cursor.collectAsState()
    val track = state.current
    val touchable = state.ready && track != null
    val label = phrase(Phrases.waveformLabel, TimeLine.text(track?.let { it.end - it.start } ?: 0))
    val selection = state.selection
    val description = if (track == null || selection == null) {
        phrase(Phrases.waveformPosition, TimeLine.text(ticks))
    } else {
        phrase(
            Phrases.waveformPositionSelected, TimeLine.text(ticks),
            TimeLine.text(track.ticksOf(selection.first)), TimeLine.text(track.ticksOf(selection.end)),
        )
    }
    val startHere = phrase(Phrases.selectionStartHere)
    val endHere = phrase(Phrases.selectionEndHere)
    val remove = phrase(Phrases.selectionRemove)
    val choose = phrase(Phrases.autotuneChooseHere)
    val here = if (track != null && (state.notesCanChange || (mutant == 21))) {
        val frame = track.frameOf(ticks)
        bars.firstOrNull { frame >= it.bar.range.first && frame < it.bar.range.end + (if (mutant == 22) 1 else 0) }?.bar
    } else {
        null
    }
    fun action(name: String, act: (Track) -> Unit) = CustomAccessibilityAction(name) {
        if (touchable && track != null) {
            act(track)
        }
        touchable
    }
    Spacer(
        Modifier.fillMaxSize().testTag("notes").semantics {
            contentDescription = label
            if (!touchable) {
                disabled()
            }
            stateDescription = description
            // In seconds.
            progressBarRangeInfo = ProgressBarRangeInfo(seconds(ticks), 0f..seconds(state.whole))
            setProgress { wanted ->
                if (touchable) {
                    val to = (wanted.toDouble() * TICKS_PER_SECOND).roundToLong().coerceIn(0, state.whole)
                    actions.value.tap(to)
                }
                touchable
            }
            customActions = listOfNotNull(
                here?.let { bar -> action(choose) { actions.value.select(noteRange(bar, it)) } },
                action(startHere) {
                    actions.value.select(
                        Selections.startHere(state.selection, it.frameOf(cursor.value), it.numFrames, it.minFrames),
                    )
                },
                action(endHere) {
                    actions.value.select(
                        Selections.endHere(state.selection, it.frameOf(cursor.value), it.numFrames, it.minFrames),
                    )
                },
                action(remove) { actions.value.removeSelection() },
            )
        },
    )
}

private fun seconds(ticks: Long): Float = (ticks.toDouble() / TICKS_PER_SECOND).toFloat()

private class NoteActions(
    val move: (Int) -> Unit,
    val dragged: (Int?) -> Unit,
    val hold: (IntRange?) -> Unit,
    val preview: (Map<Int, Int>) -> Unit,
)

/** The part of the sound that choosing [bar] selects. */
private fun noteRange(bar: NoteBar, track: Track): FrameRange =
    if (mutant == 24) bar.range else Selections.dragged(bar.range.first, bar.range.end, track.numFrames, track.minFrames)

/** The bar at [position] or within [reach] above or below it: the nearest one. */
private fun barAt(geometry: NoteGeometry, bars: List<ShownBar>, position: Offset, reach: Float): NoteBar? =
    bars.mapNotNull { shown ->
        val rect = geometry.bar(shown.bar.range, shown.bar.heard)
        val distance = maxOf(0f, rect.top - position.y, position.y - rect.bottom)
        val across = position.x >= maxOf(rect.left, geometry.left) && position.x <= minOf(rect.right, geometry.right)
        if (across && distance <= (if (mutant == 5) 0f else reach)) shown.bar to distance else null
    }.minByOrNull { it.second }?.first

/**
 * How far [notes] can be moved by hand: where each is moved from, and the semitones down and up that they can go
 * together. Asked from NoteBars, which alone says what a move does.
 */
private class MoveLimits(private val from: Map<Int, Int>, private val semitones: IntRange) {
    fun within(by: Int): Int = if (mutant == 23) by else by.coerceIn(semitones)

    /** The MIDI number of each note after a move [by] semitones; empty: nothing moves. */
    fun moved(by: Int): Map<Int, Int> = if (by == 0) emptyMap() else from.mapValues { it.value + by }

    companion object {
        fun of(notes: Set<Int>, track: Track, map: PitchMap): MoveLimits {
            fun after(by: Int): Map<Int, Int>? = NoteBars.moved(notes, by, track, map)?.let { autotune ->
                notes.associateWith { NoteRules.fixOf(map.notes[it], map, autotune.fixes)!!.midi!! }
            }
            val from = after(1)?.mapValues { it.value - 1 } ?: after(-1)?.mapValues { it.value + 1 }
                ?: return MoveLimits(emptyMap(), 0..0)
            val note = notes.first()
            val down = after(-FARTHEST)?.let { it.getValue(note) - from.getValue(note) } ?: 0
            val up = after(FARTHEST)?.let { it.getValue(note) - from.getValue(note) } ?: 0
            return MoveLimits(from, down..up)
        }
    }
}

/**
 * What one finger, or the mouse, does from [down] on. A drag on [hit], a bar, that is more vertical than horizontal
 * moves notes; any other drag selects, and a tap chooses [hit] or does what it does on the waveform. [start] is the
 * window at that moment, [track] its current track and [cursor] the cursor.
 */
private class NoteDrag(
    private val start: TracksState,
    private val track: Track,
    private val cursor: Long,
    private val down: PointerInputChange,
    private val bars: List<ShownBar>,
    private val hit: NoteBar?,
    /** Of the drawing, when the finger went down. */
    private val row: Float,
) {
    private var moved = false
    private var selecting = false

    /** Set once the drag is one that moves notes. */
    private var limits: MoveLimits? = null

    /** The height the semitones are counted from: where the drag was recognized. */
    private var from = 0f
    private var by = 0
    private var reported: Int? = null

    /** The selection last asked for. */
    private var sent: FrameRange? = null
    private var changed = false
    private var anchor = 0L

    fun move(scope: AwaitPointerEventScope, position: Offset, state: TracksState, actions: Actions, notes: NoteActions) {
        val slop = scope.slop(down.type)
        val across = position.x - down.position.x
        val up = position.y - down.position.y
        if ((position - down.position).getDistance() > slop) {
            moved = true
        }
        if (!selecting && limits == null) {
            if (hit != null && abs(up) > slop && ((mutant == 3) || abs(up) > abs(across))) {
                recognize(hit, state, actions)
                from = if (mutant == 1) down.position.y else down.position.y + if (up > 0) slop else -slop
            } else if (abs(across) > slop) {
                selecting = true
                // Where the finger went down, on the view of that moment.
                anchor = geometry(scope, start.view).frameAt(down.position.x)
            }
        }
        val limits = limits
        if (limits != null) {
            val semitone = (if (mutant == 2) row else maxOf(row, with(scope) { LEAST_SEMITONE.toPx() }))
            by = limits.within(((from - position.y) / semitone).roundToInt())
            if (by != reported) {
                reported = by
                notes.preview(limits.moved(by))
                notes.dragged(by)
            }
        } else if (selecting) {
            val range = range(scope, position.x, state)
            if (range == null) {
                putBack(state, actions, notes)
            } else {
                send(range, actions)
            }
        }
    }

    /** The notes to move: the chosen ones, after the one under the finger is chosen if it is not. */
    private fun recognize(hit: NoteBar, state: TracksState, actions: Actions) {
        val map = state.pitchMaps.of(track) ?: return
        val all = bars.map { it.bar }
        var chosen = NoteBars.chosen(all, start.selection)
        if (hit.note !in chosen && !(mutant == 8)) {
            val range = noteRange(hit, track)
            actions.select(range)
            // Not read back from the state: a second finger may come before the screen is redrawn.
            changed = !(mutant == 18)
            chosen = NoteBars.chosen(all, range)
        }
        limits = MoveLimits.of(chosen, track, map)
    }

    /** A drag ends: the notes are moved, or the selection goes to a near end of the sound. Without one, a tap. */
    fun release(
        scope: AwaitPointerEventScope,
        position: Offset,
        state: TracksState,
        actions: Actions,
        notes: NoteActions,
    ) {
        if (limits != null) {
            if ((by != 0 || (mutant == 10)) && ((mutant == 9) || state.notesCanChange)) {
                notes.move(by)
            }
            return
        }
        if (!selecting) {
            if (moved && !(mutant == 27)) {
                return
            }
            if (hit != null && !(mutant == 26)) {
                actions.select(noteRange(hit, track))
            } else {
                actions.tap(geometry(scope, state.view).frameAt(down.position.x))
            }
            return
        }
        val range = range(scope, position.x, state) ?: return
        val drawn = maxOf(1f, scope.size.width - 2 * with(scope) { TIME_MARGIN.toPx() })
        val near = with(scope) { SNAP.toPx() } / drawn * (state.view.end - state.view.first)
        val within = TimeLine.frames(near.toLong(), track.sampleRate)
        send(Selections.snapped(range, if (mutant == 25) 0L else within, track.numFrames, track.minFrames), actions)
    }

    /** The drag is over, or given up: nothing is being moved any more. */
    fun end(notes: NoteActions) {
        if (reported != null) {
            reported = null
            notes.preview(emptyMap())
            if (!(mutant == 12)) {
                notes.dragged(null)
            }
        }
    }

    /**
     * A second finger, or a touch taken away: the move is given up, and the selection and the cursor of before the drag
     * come back.
     */
    fun putBack(state: TracksState, actions: Actions, notes: NoteActions) {
        end(notes)
        if (!changed || !track.isStill(state.current)) {
            return
        }
        changed = false
        sent = null
        val old = start.selection
        if (old != null) {
            actions.select(old)
        } else {
            actions.removeSelection()
        }
        if (old == null || (cursor >= track.ticksOf(old.first) && cursor < track.ticksOf(old.end))) {
            actions.tap(cursor)
        }
    }

    /** The selection for a finger at [x]; null: the drag covers no sound. */
    private fun range(scope: AwaitPointerEventScope, x: Float, state: TracksState): FrameRange? {
        val to = geometry(scope, state.view).frameAt(x)
        if (maxOf(anchor, to) <= track.start || minOf(anchor, to) >= track.end) {
            return null
        }
        return Selections.dragged(track.frameOf(anchor), track.frameOf(to), track.numFrames, track.minFrames)
    }

    private fun send(range: FrameRange, actions: Actions) {
        if (range != sent) {
            sent = range
            changed = true
            actions.select(range)
        }
    }

    private fun geometry(scope: AwaitPointerEventScope, view: FrameRange) =
        WaveformGeometry(view, scope.size.width.toFloat(), with(scope) { TIME_MARGIN.toPx() })
}

/** The time of [frame] of the sound of this track, on the time line. */
private fun Track.ticksOf(frame: Long): Long = start + TimeLine.ticks(frame, sampleRate)

/** The frame of the sound of this track at [ticks] of the time line: below 0 or past the end where it has no sound. */
private fun Track.frameOf(ticks: Long): Long = TimeLine.frames(ticks - start, sampleRate)

/** The sound that a gesture started on is still there, at the same place. */
private fun Track.isStill(now: Track?): Boolean =
    now != null && now.id == id && now.numFrames == numFrames && now.start == start

/** Tap, drag to select or to move notes, and two fingers to zoom and scroll, as on the waveform. */
private fun Modifier.noteGestures(
    state: State<TracksState>,
    cursor: StateFlow<Long>,
    bars: State<List<ShownBar>>,
    rows: State<IntRange>,
    actions: State<Actions>,
    notes: State<NoteActions>,
): Modifier = pointerInput(cursor) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val start = state.value
        val track = start.current
        val mouse = down.type == PointerType.Mouse
        val touchable = start.ready && track != null
        if (track == null || !touchable || (mouse && !currentEvent.buttons.isPrimaryPressed)) {
            return@awaitEachGesture
        }
        val geometry = NoteGeometry(start.view, track, rows.value, size.width.toFloat(), size.height.toFloat(), this)
        val hit = if (start.notesCanChange || (mutant == 4)) barAt(geometry, bars.value, down.position, BAR_REACH.toPx()) else null
        val drag = NoteDrag(start, track, cursor.value, down, bars.value, hit, geometry.row)
        notes.value.hold(geometry.rows)
        try {
            var pinch: Pinch? = null
            var event = currentEvent
            while (true) {
                val fingers = event.changes.filter { it.pressed }
                val now = state.value
                if (pinch != null || fingers.size >= 2) {
                    if (pinch == null) {
                        drag.putBack(now, actions.value, notes.value)
                    }
                    if (fingers.size >= 2 && now.ready) {
                        if (pinch == null || !pinch.isOf(fingers)) {
                            pinch = Pinch(this, fingers[0], fingers[1], now)
                        } else {
                            pinch.move(this, fingers[0], fingers[1], now, actions.value)
                        }
                    }
                } else {
                    val change = event.changes.firstOrNull { it.id == down.id }
                    val released = change == null || !change.pressed || (mouse && !event.buttons.isPrimaryPressed)
                    if (change != null && change.takenAway && !(mutant == 19)) {
                        drag.putBack(now, actions.value, notes.value)
                    } else if (change != null && now.ready && track.isStill(now.current)) {
                        drag.move(this, change.position, now, actions.value, notes.value)
                        if (released) {
                            // The state as the drag left it: it may have chosen a note.
                            drag.release(this, change.position, state.value, actions.value, notes.value)
                        }
                    }
                    if (released) {
                        event.changes.forEach { it.consume() }
                        break
                    }
                }
                event.changes.forEach { it.consume() }
                if (fingers.isEmpty()) {
                    break
                }
                event = awaitPointerEvent()
            }
        } finally {
            drag.end(notes.value)
            notes.value.hold(null)
        }
    }
}

/** Temporary. */
internal var mutant = 0

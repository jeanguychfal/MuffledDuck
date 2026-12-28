package com.muffledduck.app.ui.tracks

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
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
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
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.tracks.BarKind
import com.muffledduck.app.tracks.EditedTime
import com.muffledduck.app.tracks.MusicalKey
import com.muffledduck.app.tracks.NoteBar
import com.muffledduck.app.tracks.NoteBars
import com.muffledduck.app.tracks.NoteRules
import com.muffledduck.app.tracks.PitchMap
import com.muffledduck.app.tracks.Reach
import com.muffledduck.app.tracks.Selections
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.tracks.WaveformGeometry
import com.muffledduck.app.tracks.frameAt
import com.muffledduck.app.tracks.of
import com.muffledduck.app.tracks.ticksAt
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

/** A bar narrower than this would be mostly erased by the dot: the dot goes above it, and hollow is two edges. */
private val NARROW_BAR = 7.dp
private val NARROW_EDGE = 2.dp
private val DOT_GAP = 1.5.dp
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


/** "C♯4", for a MIDI number: C4 is 60. */
internal fun noteName(midi: Int): String = Note.entries[midi.mod(12)].sharpName + (midi.floorDiv(12) - 1)

/** A bar, and where its sound is in the recording: a frame of the edited sound plus [shift]. */
internal class ShownBar(val bar: NoteBar, val shift: Long)

/** The bars of [track]. To be kept: working them out takes 50 ms for a long track with many corrections. */
private fun shownBars(track: Track, map: PitchMap): List<ShownBar> {
    val pieces = EditedTime.pieces(track.recordedFrames, track.edits)
    return NoteBars.of(track, map).map { bar ->
        // Pieces are in order: the last one that starts before the bar has it. With copies, too many to try each.
        val found = pieces.binarySearchBy(bar.range.first) { it.first }
        val piece = pieces[if (found >= 0) found else -found - 2]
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
    fun x(frame: Long): Float = time.xOf(track.ticksAt(frame))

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
 * The bars of the current track, worked out again only when its edits, its autotune or its map change. [onBars] is
 * called each time.
 */
@Composable
internal fun rememberShownBars(state: TracksState, onBars: () -> Unit = {}): List<ShownBar> {
    val track = state.current
    val map = track?.let { state.pitchMaps.of(it) }
    return remember(map, track?.edits, track?.autotune) {
        if (track == null || map == null) {
            emptyList()
        } else {
            onBars()
            shownBars(track, map)
        }
    }
}

/** Where the drawing is in the window: it moves when a line above it gets longer or shorter. */
private class Placement {
    var coordinates: LayoutCoordinates? = null

    val top: Float get() = coordinates?.takeIf { it.isAttached }?.positionInWindow()?.y ?: 0f
}

/**
 * The notes of the current track as bars, on the time line of the large view (design 007): each at the height of the
 * pitch heard, with a thin line at the pitch played. Full: automatic; with a dot: placed by hand; hollow: left as
 * played. [onMove] moves the chosen notes by semitones; [onDragged] tells how far they are being dragged, then null.
 * [onBars] is called each time the bars are worked out, [onDraw] each time the notes are drawn. [bars]: given by a
 * window that also needs them.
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
    onDraw: () -> Unit = {},
    bars: List<ShownBar> = rememberShownBars(state, onBars),
) {
    val track = state.current
    val map = track?.let { state.pitchMaps.of(it) }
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
                    track.frameAt(state.view.first),
                    track.frameAt(state.view.end),
                )
            },
        )
    }
    // Kept from the first touch to the last finger up, so that nothing moves under the finger.
    var held by remember { mutableStateOf<IntRange?>(null) }
    // Where the notes that are being dragged would go: the MIDI number of each.
    var moving by remember { mutableStateOf<Map<Int, Int>>(emptyMap()) }
    val shownRows = held ?: rows
    val current = rememberUpdatedState(state)
    val drawnBars = rememberUpdatedState(bars)
    val drawnRows = rememberUpdatedState(rows)
    val actions = rememberUpdatedState(Actions(onTap, onSelect, onRemoveSelection, onShow))
    val noteActions = rememberUpdatedState(
        NoteActions(onMove, onDragged, hold = { held = it }, preview = { moving = it }),
    )
    val ongoing = remember { Ongoing() }
    val placement = remember { Placement() }
    // Told at once, not at the next move of the finger.
    SideEffect { ongoing.drag?.seen(state) }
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
                .onGloballyPositioned { placement.coordinates = it }
                .gestures(current, cursor, actions) { down, start, track, at ->
                    val geometry = NoteGeometry(
                        start.view, track, drawnRows.value, size.width.toFloat(), size.height.toFloat(), this,
                    )
                    val bars = drawnBars.value
                    val hit = if (start.notesCanChange) {
                        barAt(geometry, bars, down.position, BAR_REACH.toPx())
                    } else {
                        null
                    }
                    noteActions.value.hold(geometry.rows)
                    NoteDrag(start, track, at, down, bars, hit, geometry.row, { placement.top }, noteActions, ongoing)
                        .also { ongoing.drag = it }
                }
                .wheel(current, actions),
        ) {
            if (track != null && map != null) {
                Spacer(
                    // A layer for the notes too: on the PC, a change of the cursor's layer records its parent again.
                    Modifier.fillMaxSize().graphicsLayer().drawBehind {
                        onDraw()
                        val geometry = NoteGeometry(state.view, track, shownRows, size.width, size.height, this)
                        drawRows(geometry, track.autotune?.key, colors, measurer)
                        drawChosen(geometry, state.selection, colors.chosen)
                        clipRect(left = geometry.left, right = geometry.right) {
                            for (shown in bars) {
                                val midi = moving[shown.bar.note]
                                // A note being moved is drawn as it will be: placed by hand. Past the rows, on the last.
                                val heard = midi?.coerceIn(geometry.rows)?.toDouble() ?: shown.bar.heard
                                val kind = if (midi != null) BarKind.ByHand else shown.bar.kind
                                drawNote(geometry, shown, map, heard, kind, on, chosen, colors)
                            }
                        }
                    },
                )
                // A layer of its own: it moves while playing.
                Spacer(Modifier.fillMaxSize().graphicsLayer().drawBehind { drawCursor(state.view, at.value, cursorColor) })
            }
            SpokenNotes(state, cursor, bars, actions)
        }
    }
}

/** The rows, those outside the key darker, and their names at the left. */
private fun DrawScope.drawRows(geometry: NoteGeometry, key: MusicalKey?, colors: NoteColors, measurer: TextMeasurer) {
    val named = if (geometry.row >= NAMED_ROW.toPx()) 1 else ceil(NAMED_ROW.toPx() / geometry.row).toInt()
    val style = TextStyle(fontSize = minOf(NAME_SIZE.toPx(), MOST_NAME_SIZE.toPx()).toSp())
    for (midi in geometry.rows) {
        val top = geometry.y(midi + 0.5)
        if (NoteRules.allowed(midi, key) == colors.dark) {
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
    val solid = if (shown.bar.note in chosen) colors.chosen else colors.bar
    val color = if (on) solid else solid.copy(alpha = DIMMED_ALPHA)
    val corner = CornerRadius(BAR_CORNER.toPx())
    // Of what is seen of the bar.
    val from = maxOf(rect.left, geometry.left)
    val to = minOf(rect.right, geometry.right)
    val narrow = to - from < NARROW_BAR.toPx()
    if (kind != BarKind.Original) {
        drawRoundRect(color, rect.topLeft, rect.size, corner)
    } else if (narrow) {
        val edge = Size(rect.width, NARROW_EDGE.toPx())
        drawRect(color, rect.topLeft, edge)
        drawRect(color, Offset(rect.left, rect.bottom - edge.height), edge)
    } else {
        val line = HOLLOW_LINE.toPx()
        val inside = rect.deflate(line / 2)
        drawRoundRect(color, inside.topLeft, inside.size, corner, style = Stroke(line))
    }
    val played = playedPath(geometry, shown, map)
    val stroke = Stroke(PLAYED_LINE.toPx())
    drawPath(played, if (on) colors.played else colors.played.copy(alpha = DIMMED_ALPHA), style = stroke)
    if (kind != BarKind.Original) {
        // Over the filled bar, the color of the dot.
        clipRect(rect.left, rect.top, rect.right, rect.bottom) { drawPath(played, colors.surface, style = stroke) }
    }
    if (kind == BarKind.ByHand) {
        val middle = (from + to) / 2
        val radius = DOT_RADIUS.toPx()
        if (narrow) {
            drawCircle(color, radius, Offset(middle, rect.top - DOT_GAP.toPx() - radius))
        } else {
            drawCircle(colors.surface, radius, Offset(middle, rect.center.y))
        }
    }
}

/** The pitch played along the bar: one point for each 2 px at most. */
private fun DrawScope.playedPath(geometry: NoteGeometry, shown: ShownBar, map: PitchMap): Path {
    val note = map.notes[shown.bar.note]
    // From the tuning of the map, 440 Hz, to that of the track.
    val offset = note.midi - shown.bar.played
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
        if (last != null && x - last < PLAYED_STEP) {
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
    return path
}

/**
 * The spoken node of the waveform, under the name of the notes, with first the action that chooses the note at the
 * cursor. A composable of its own: only it follows the cursor.
 */
@Composable
private fun SpokenNotes(state: TracksState, cursor: StateFlow<Long>, bars: List<ShownBar>, actions: State<Actions>) {
    val ticks by cursor.collectAsState()
    val track = state.current
    val choose = phrase(Phrases.autotuneChooseHere)
    val here = if (track != null && state.notesCanChange) {
        val frame = track.frameAt(ticks)
        bars.firstOrNull { frame >= it.bar.range.first && frame < it.bar.range.end }?.bar?.let { noteRange(it, track) }
    } else {
        null
    }
    val first = listOfNotNull(
        here?.let { range ->
            CustomAccessibilityAction(choose) {
                actions.value.select(range)
                true
            }
        },
    )
    Spoken(state, cursor, actions, tag = "notes", name = Phrases.autotuneNotesLabel, first = first)
}

private class NoteActions(
    val move: (Int) -> Unit,
    val dragged: (Int?) -> Unit,
    val hold: (IntRange?) -> Unit,
    val preview: (Map<Int, Int>) -> Unit,
)

/** The drag of the finger that is down, so that the composition can tell it what changed. */
private class Ongoing {
    var drag: NoteDrag? = null
}

/** The part of the sound that choosing [bar] selects. */
private fun noteRange(bar: NoteBar, track: Track): FrameRange =
    Selections.dragged(bar.range.first, bar.range.end, track.numFrames, track.minFrames)

/** The bar at [position] or within [reach] above or below it: the nearest one. */
private fun barAt(geometry: NoteGeometry, bars: List<ShownBar>, position: Offset, reach: Float): NoteBar? =
    bars.mapNotNull { shown ->
        val rect = geometry.bar(shown.bar.range, shown.bar.heard)
        val distance = maxOf(0f, rect.top - position.y, position.y - rect.bottom)
        val across = position.x >= maxOf(rect.left, geometry.left) && position.x <= minOf(rect.right, geometry.right)
        if (across && distance <= reach) shown.bar to distance else null
    }.minByOrNull { it.second }?.first

/**
 * What one finger, or the mouse, does from [down] on: [Drag], as on the waveform without its grips, and two things
 * more. A drag on [hit], a bar, that is more vertical than horizontal moves notes, and a tap on [hit] chooses it. It is
 * given up if the track, or a selection that it did not ask for, changes before the release.
 */
private class NoteDrag(
    private val start: TracksState,
    private val track: Track,
    cursor: Long,
    private val down: PointerInputChange,
    private val bars: List<ShownBar>,
    private val hit: NoteBar?,
    /** Of the drawing, when the finger went down. */
    private val row: Float,
    /** Of the drawing in the window, as it is now. */
    private val top: () -> Float,
    private val notes: State<NoteActions>,
    private val ongoing: Ongoing,
) : FingerDrag {
    private val drag = Drag(start, track, cursor, down, grip = null)

    private val topAtDown = top()

    /** Past the slop: not a tap any more. */
    private var moved = false

    /** Set once the drag is one that moves notes. */
    private var reach: Reach? = null

    /** The height the semitones are counted from: where the drag was recognized. */
    private var from = 0f
    private var by = 0
    private var reported: Int? = null

    /** The selection that the drag asked for last, and the last one seen in the window. */
    private var asked: FrameRange? = start.selection
    private var seen: FrameRange? = start.selection
    private var over = false

    /** The window as it is now, after each change. */
    fun seen(state: TracksState) {
        if (over) {
            return
        }
        if (state.current == track && (state.selection == asked || state.selection == seen)) {
            seen = state.selection
            return
        }
        over = true
        clearPreview()
    }

    /** [actions], noting the selection that is asked for. */
    private fun own(actions: Actions) = Actions(
        actions.tap,
        select = {
            asked = it
            actions.select(it)
        },
        removeSelection = {
            asked = null
            actions.removeSelection()
        },
        actions.show,
    )

    override fun move(scope: AwaitPointerEventScope, position: Offset, state: TracksState, actions: Actions) {
        if (over) {
            return
        }
        // Where the finger is on the drawing as it was when it went down: choosing a note may move the drawing.
        val kept = position + Offset(0f, top() - topAtDown)
        val slop = scope.slop(down.type)
        val across = kept.x - down.position.x
        val up = kept.y - down.position.y
        if ((kept - down.position).getDistance() > slop) {
            moved = true
        }
        if (reach == null && !drag.selecting && hit != null && abs(up) > slop && abs(up) > abs(across)) {
            recognize(hit, state, own(actions))
            from = down.position.y + if (up > 0) slop else -slop
        }
        val reach = reach
        if (reach == null) {
            drag.move(scope, kept, state, own(actions))
            return
        }
        val semitone = maxOf(row, with(scope) { LEAST_SEMITONE.toPx() })
        by = ((from - kept.y) / semitone).roundToInt().coerceIn(reach.by)
        if (by != reported) {
            reported = by
            notes.value.preview(if (by == 0) emptyMap() else reach.from.mapValues { it.value + by })
            notes.value.dragged(by)
        }
    }

    /** The notes to move: the chosen ones, after the one under the finger is chosen if it is not. */
    private fun recognize(hit: NoteBar, state: TracksState, actions: Actions) {
        val map = state.pitchMaps.of(track) ?: return
        val all = bars.map { it.bar }
        var chosen = NoteBars.chosen(all, start.selection)
        if (hit.note !in chosen) {
            val range = noteRange(hit, track)
            drag.send(range, actions)
            chosen = NoteBars.chosen(all, range)
        }
        reach = NoteBars.reach(chosen, track, map)
    }

    override fun release(scope: AwaitPointerEventScope, position: Offset, state: TracksState, actions: Actions) {
        if (over) {
            return
        }
        // What follows from the release is the drag's own.
        over = true
        if (reach != null) {
            if (by != 0) {
                notes.value.move(by)
            }
        } else if (hit != null && !moved) {
            actions.select(noteRange(hit, track))
        } else {
            drag.release(scope, position, state, actions)
        }
    }

    override fun putBack(state: TracksState, actions: Actions) {
        if (over) {
            return
        }
        over = true
        clearPreview()
        drag.putBack(state, actions)
    }

    override fun end() {
        clearPreview()
        notes.value.hold(null)
        ongoing.drag = null
    }

    /** Nothing is drawn as being moved any more. */
    private fun clearPreview() {
        if (reported != null) {
            reported = null
            notes.value.preview(emptyMap())
            notes.value.dragged(null)
        }
    }
}

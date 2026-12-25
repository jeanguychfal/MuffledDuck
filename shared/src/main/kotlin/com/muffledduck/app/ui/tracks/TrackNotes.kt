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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import androidx.compose.ui.platform.testTag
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
import com.muffledduck.app.edit.WaveformGeometry
import com.muffledduck.app.tracks.BarKind
import com.muffledduck.app.tracks.EditedTime
import com.muffledduck.app.tracks.MusicalKey
import com.muffledduck.app.tracks.NoteBar
import com.muffledduck.app.tracks.NoteBars
import com.muffledduck.app.tracks.NoteRules
import com.muffledduck.app.tracks.PitchMap
import com.muffledduck.app.tracks.TimeLine
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.tracks.of
import com.muffledduck.app.ui.tuner.dimColor
import kotlin.math.ceil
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
    val bars = remember(map, track?.edits, track?.autotune) {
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
        Box(Modifier.fillMaxWidth().weight(1f).testTag("notes_drawing")) {
            if (track != null && map != null) {
                Spacer(
                    Modifier.fillMaxSize().drawBehind {
                        val geometry = NoteGeometry(state.view, track, rows, size.width, size.height, this)
                        drawRows(geometry, track.autotune?.key, colors, measurer)
                        drawChosen(geometry, state.selection, colors.chosen)
                        clipRect(left = geometry.left, right = geometry.right) {
                            for (shown in bars) {
                                drawNote(geometry, shown, map, shown.bar.heard, shown.bar.kind, on, chosen, colors)
                            }
                        }
                    },
                )
                // A layer of its own: it moves while playing.
                Spacer(Modifier.fillMaxSize().drawBehind { drawCursor(state.view, at.value, cursorColor) })
            }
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
    if (kind == BarKind.Original) {
        val line = HOLLOW_LINE.toPx()
        val inside = rect.deflate(line / 2)
        drawRoundRect(color, inside.topLeft, inside.size, corner, style = Stroke(line))
    } else {
        drawRoundRect(color, rect.topLeft, rect.size, corner)
    }
    drawPlayed(geometry, shown, map, if (on) colors.played else colors.played.copy(alpha = DIMMED_ALPHA))
    if (kind == BarKind.ByHand) {
        // In the middle of what is seen of the bar, over the line.
        val middle = (maxOf(rect.left, geometry.left) + minOf(rect.right, geometry.right)) / 2
        drawCircle(colors.surface, DOT_RADIUS.toPx(), Offset(middle, rect.center.y))
    }
}

/** The pitch played along the bar: one point for each 2 px at most. */
private fun DrawScope.drawPlayed(geometry: NoteGeometry, shown: ShownBar, map: PitchMap, color: Color) {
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
    drawPath(path, color, style = Stroke(PLAYED_LINE.toPx()))
}

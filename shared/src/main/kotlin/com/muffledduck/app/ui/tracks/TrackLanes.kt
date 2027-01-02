package com.muffledduck.app.ui.tracks

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.model.TimeLine
import com.muffledduck.app.tracks.LaneState
import com.muffledduck.app.tracks.Placing
import com.muffledduck.app.tracks.Shapes
import com.muffledduck.app.tracks.Tempos
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.tracks.heardTempos
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.TempoPhrases
import com.muffledduck.app.ui.phrase
import com.muffledduck.app.ui.tuner.dimColor
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first

private val LANE_HEIGHT = 48.dp

/** Between a lane's edge and its name. */
private val NAME_INSET = 8.dp
private val TOP_PADDING = 2.dp

/** With the two below, a lane is 48 dp high at the normal text size, and its shape stays clear of the frame. */
private val BOTTOM_PADDING = 4.dp
private val SHAPE_HEIGHT = 26.dp
private val FRAME = 2.dp
private val SNAP = 8.dp

/** A finger this near to where it started is back there. */
private val BACK = 1.dp

/** A very short sound can still be seen. */
private val SHORTEST_SOUND = 8.dp
private const val MUTED_ALPHA = 0.35f

/** A screen reader moves a track by 1 s. */
private const val SPOKEN_STEP = TICKS_PER_SECOND.toLong()

/**
 * The track that is being moved: where it was and how long the view was when the drag started, and where it is shown.
 */
private class LaneDrag(
    val id: Int,
    val from: Long,
    val length: Long,
    val start: Long,
    /** Its beat lines, from its start, and those of the reference that they stick to; see [Placing.snapped]. */
    val lines: LongArray,
    val onto: LongArray,
) {
    fun at(start: Long) = LaneDrag(id, from, length, start, lines, onto)
}

/** The finger or the mouse on one lane, from where it first touched. */
private class Finger {
    /**
     * Sideways, from where the drag was recognized: the track does not leap by the slop. 0 too between there and where
     * the finger went down, and there.
     */
    var travel = 0f
    var takenAway = false

    /** A finger, or the left button of the mouse. */
    var primary = true

    /** It has gone further sideways than a click or a tap may. */
    var moved = false

    /** The drag of its lane has started, and nothing is moved yet. */
    var waiting = false
}

/** How many fingers are on the lanes. The list does not scroll by itself under one. */
private class Touches {
    var count by mutableIntStateOf(0)
}

/**
 * The list of tracks, one lane for each, on the same time line as the large view, and the cursor's line across them. It
 * scrolls up and down, and to the current lane when another track is current or the current one is changed, as by Undo,
 * once no finger is on the lanes. A drag sideways moves a track: its start is held here until the release, when [onMove] gets it. [onDragged] gets what to show meanwhile, and null when the drag ends. A
 * screen reader moves a track by 1 s with [onNudge]. Times are ticks. [onColumns] is called each time the columns of a
 * shape are computed. [settled] are the tracks as they are, not as previewed.
 */
@Composable
internal fun TrackLanes(
    state: TracksState,
    cursor: StateFlow<Long>,
    onChoose: (Int) -> Unit,
    onMove: (Int, Long) -> Unit,
    onNudge: (Int, Long) -> Unit,
    onDragged: (Long?) -> Unit,
    modifier: Modifier = Modifier,
    onColumns: () -> Unit = {},
    settled: List<Track> = state.tracks,
) {
    var drag by remember { mutableStateOf<LaneDrag?>(null) }
    val touches = remember { Touches() }
    val current = rememberUpdatedState(state)
    val dragged = rememberUpdatedState(onDragged)
    val choose = rememberUpdatedState(onChoose)
    val move = rememberUpdatedState(onMove)

    fun end(id: Int) {
        if (drag?.id == id) {
            drag = null
            dragged.value(null)
        }
    }

    // A take, an export: what is being dragged stays where it was.
    LaunchedEffect(state.ready) {
        if (!state.ready) {
            drag?.let { end(it.id) }
        }
    }

    val lineColors = beatColors()

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        // What the view takes. The same for every lane and for the large view.
        val width = maxOf(1f, constraints.maxWidth - 2 * with(density) { TIME_MARGIN.toPx() })
        val latestWidth = rememberUpdatedState(width)

        fun follow(track: Track, finger: Finger) {
            if (finger.waiting && finger.moved && drag == null) {
                finger.waiting = false
                val view = current.value.view
                val length = maxOf(1, view.end - view.first)
                val apart = (with(density) { LIST_APART.toPx() }.toDouble() / latestWidth.value * length).toLong()
                val (lines, onto) = beatsToStickTo(current.value, track.id, apart)
                drag = LaneDrag(track.id, track.start, length, track.start, lines, onto)
                dragged.value(track.start)
            }
            val held = drag?.takeIf { it.id == track.id } ?: return
            val wide = latestWidth.value
            val by = (finger.travel.toDouble() / wide * held.length).roundToLong()
            val within = (with(density) { SNAP.toPx() }.toDouble() / wide * held.length).toLong()
            // A finger that is back has done nothing: the start must not stick to anything from there.
            val start = if (finger.travel == 0f) {
                held.from
            } else {
                Placing.snapped(track, held.from + by, current.value.tracks, cursor.value, within, held.lines, held.onto)
            }
            if (start != held.start) {
                drag = held.at(start)
                dragged.value(start)
            }
        }

        Box(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                for (track in state.tracks) {
                    key(track.id) {
                        val finger = remember { Finger() }
                        val latest = rememberUpdatedState(track)
                        DisposableEffect(Unit) { onDispose { end(track.id) } }
                        val start = drag?.takeIf { it.id == track.id }?.start ?: track.start
                        // Kept while the track is the same: a drag asks for them at each frame.
                        val reference = state.referenceOf(track)
                        val lines = remember(
                            track, reference, state.match, state.tool, state.currentId, state.section,
                        ) {
                            state.laneLines(track)
                        }
                        Lane(
                            track = track,
                            settled = settled.firstOrNull { it.id == track.id } ?: track,
                            peaks = state.shapes[track.id] ?: NO_PEAKS,
                            view = state.view,
                            start = start,
                            beats = beatsOfLane(state, track, start, lines),
                            marks = marksOfLane(state, track, start),
                            starts = startsOfLane(state, track, start),
                            next = if (track.id != state.currentId) {
                                null
                            } else {
                                nextPlace(state, start - track.start, lines.own)
                            },
                            noBeat = lines.own?.frames?.isEmpty() == true,
                            state = state.match?.lanes?.get(track.id),
                            lineColors = lineColors,
                            selected = track.id == state.currentId,
                            enabled = state.ready,
                            finger = finger,
                            touches = touches,
                            // During a drag, what is shown stays that of the lane that is dragged.
                            onChoose = {
                                if (drag == null) {
                                    choose.value(track.id)
                                }
                            },
                            onDragStart = {
                                if (drag == null && finger.primary) {
                                    choose.value(track.id)
                                    finger.waiting = true
                                    follow(latest.value, finger)
                                }
                            },
                            onDrag = { follow(latest.value, finger) },
                            onDragStop = {
                                follow(latest.value, finger)
                                val held = drag?.takeIf { it.id == track.id }
                                finger.waiting = false
                                end(track.id)
                                if (held != null && !finger.takenAway && current.value.ready) {
                                    move.value(track.id, held.start)
                                }
                            },
                            onNudge = onNudge,
                            onColumns = onColumns,
                        )
                    }
                }
            }
            CursorLine(cursor, state.view, Modifier.matchParentSize())
        }
    }
}

/** What a lane says after its name (design 011): in words, not by color. */
private fun laneWord(state: LaneState): String = when (state) {
    LaneState.Leads -> phrase(TempoPhrases.laneLeads)
    LaneState.Together -> phrase(TempoPhrases.laneTogether)
    LaneState.Apart -> phrase(TempoPhrases.laneApart)
    LaneState.MarkTwoBeats -> phrase(TempoPhrases.laneMarkTwo)
    LaneState.PartRepeats -> phrase(TempoPhrases.laneRepeats)
    is LaneState.MarkNear -> phrase(TempoPhrases.laneMarkNear, minutes(state.at))
}

/** The name above the shape, which is at its place in time. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Lane(
    track: Track,
    settled: Track,
    peaks: FloatArray,
    view: FrameRange,
    start: Long,
    beats: Beats?,
    marks: LongArray,
    starts: LongArray,
    next: FrameRange?,
    noBeat: Boolean,
    state: LaneState?,
    lineColors: BeatColors,
    selected: Boolean,
    enabled: Boolean,
    finger: Finger,
    touches: Touches,
    onChoose: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: () -> Unit,
    onDragStop: () -> Unit,
    onNudge: (Int, Long) -> Unit,
    onColumns: () -> Unit,
) {
    val spoken = phrase(
        Phrases.mixLane, track.recording.name, TimeLine.text(start), TimeLine.text(track.end - track.start),
    )
    val tuned = track.autotune?.on == true
    // With several sections there is no one tempo: how many there are is said in its place.
    val heard = remember(track.sections, track.edits, track.tempo) { track.heardTempos() }
    val percent = heard.singleOrNull() ?: SAME_TEMPO
    val tempo = if (heard.size > 1) {
        phrase(TempoPhrases.sectionsInLane, heard.size)
    } else if (percent != SAME_TEMPO) {
        phrase(Phrases.tempoInLane, Tempos.text(percent))
    } else {
        null
    }
    // How the track is next to the leader: "mark two beats" also says that there is no beat.
    val none = noBeat && state != LaneState.MarkTwoBeats
    val label = listOfNotNull(
        spoken,
        state?.let { if (it == LaneState.Together) phrase(TempoPhrases.spokenTogether) else laneWord(it) },
        if (tuned) phrase(Phrases.autotuneInLane) else null,
        tempo,
        if (none) phrase(Phrases.beatNoneInLane) else null,
        if (track.muted) phrase(Phrases.mixMuted) else null,
    ).joinToString(", ")
    val latest = Placing.placed(track, TimeLine.LONGEST)
    val frame = if (selected) {
        Modifier.border(FRAME, MaterialTheme.colorScheme.primary, RoundedCornerShape(6.dp))
    } else {
        Modifier
    }
    val requester = remember { BringIntoViewRequester() }
    // Not for a preview: the list must not scroll under a finger that changes what it shows.
    LaunchedEffect(selected, settled) {
        if (selected) {
            snapshotFlow { touches.count }.first { it == 0 }
            // A track just added is not laid out yet.
            withFrameNanos {}
            requester.bringIntoView()
        }
    }
    Box(
        Modifier.fillMaxWidth()
            .heightIn(min = LANE_HEIGHT)
            .bringIntoViewRequester(requester)
            .testTag("lane_${track.id}")
            // Before the two others: it sees each event before they do.
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    finger.travel = 0f
                    finger.takenAway = false
                    finger.moved = false
                    finger.waiting = false
                    finger.primary = down.type != PointerType.Mouse || currentEvent.buttons.isPrimaryPressed
                    // A mouse starts a drag after almost nothing: a click that shakes is not one.
                    val slop = slop(down.type)
                    var id = down.id
                    var from = down.position.x
                    // The slop, on the side the drag went to, once it is one.
                    var recognized = 0f
                    touches.count++
                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == id } ?: break
                            if (change.takenAway) {
                                finger.takenAway = true
                                break
                            }
                            val gone = change.position.x - from
                            if (!finger.moved && abs(gone) > slop) {
                                finger.moved = true
                                recognized = if (gone > 0) slop else -slop
                            }
                            // Back where it went down, or between there and where the drag was recognized: the
                            // track is where it was.
                            val back = abs(gone) < BACK.toPx() || (gone * recognized > 0 && abs(gone) <= slop)
                            finger.travel = if (back) 0f else gone - recognized
                            if (!change.pressed) {
                                // As draggable does, the drag goes on with another finger of the lane.
                                val other = event.changes.firstOrNull { it.pressed } ?: break
                                id = other.id
                                from = other.position.x - gone
                            }
                        }
                    } finally {
                        touches.count--
                    }
                }
            }
            // On the PC a press gives the focus, and the list then scrolls to the lane, under the pointer. No focus
            // while pressed; the keyboard still reaches the lanes.
            .focusProperties { canFocus = touches.count == 0 }
            .selectable(selected = selected, enabled = enabled, onClick = onChoose)
            // Sideways only: a drag up or down is left to the column that scrolls.
            .draggable(
                rememberDraggableState { onDrag() },
                Orientation.Horizontal,
                enabled = enabled,
                onDragStarted = { onDragStart() },
                onDragStopped = { onDragStop() },
            )
            .semantics {
                contentDescription = label
                if (!enabled) {
                    disabled()
                }
                val now = start.toDouble() / TICKS_PER_SECOND
                progressBarRangeInfo =
                    ProgressBarRangeInfo(now.toFloat(), 0f..(latest.toDouble() / TICKS_PER_SECOND).toFloat())
                setProgress { seconds ->
                    // A screen reader asks for a step of its own size: only its direction counts.
                    val moves = enabled && seconds != now.toFloat()
                    if (moves) {
                        onNudge(track.id, if (seconds > now.toFloat()) SPOKEN_STEP else -SPOKEN_STEP)
                    }
                    moves
                }
            }
            .then(frame),
    ) {
        // The label says it all.
        val inside = Modifier.fillMaxWidth().padding(top = TOP_PADDING, bottom = BOTTOM_PADDING)
        Column(inside.clearAndSetSemantics {}) {
            val unclear = if (none) phrase(Phrases.beatNoneInLane) else null
            // With large text the end is cut off: that there is no beat comes first, as the panel has the tempo.
            val large = LocalDensity.current.fontScale > LARGE_TEXT
            val extras = listOfNotNull(
                state?.let { laneWord(it) },
                unclear.takeIf { large },
                if (tuned) phrase(Phrases.autotuneInLane) else null,
                tempo,
                unclear.takeUnless { large },
                if (track.muted) phrase(Phrases.mixMuted) else null,
            ).map { phrase(Phrases.mixMutedAfterName, it) }.joinToString("")
            LaneTitle(
                track.recording.name,
                extras,
                if (track.muted) dimColor() else MaterialTheme.colorScheme.onSurface,
                Modifier.padding(horizontal = NAME_INSET),
            )
            // The lines are not clipped with the shape: one at an end of the view is whole, as in the large view.
            Box(Modifier.fillMaxWidth().height(SHAPE_HEIGHT).laneBeats(view, beats, marks, next, lineColors, starts)) {
                Box(Modifier.fillMaxSize().padding(horizontal = TIME_MARGIN).clipToBounds()) {
                    LaneShape(track, peaks, view, start, onColumns)
                }
            }
        }
    }
}

/**
 * The name of a lane and [extras] after it, on one line. Where the two do not fit, what follows the name is cut with an
 * ellipsis, and the name too, but not to less than [NAME_LEAST] letters are high.
 */
@Composable
private fun LaneTitle(name: String, extras: String, color: Color, modifier: Modifier) {
    val style = MaterialTheme.typography.bodySmall
    val text = @Composable { line: String ->
        Text(line, style = style, color = color, softWrap = false, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    Layout(
        content = {
            text(name)
            text(extras)
        },
        modifier = modifier,
    ) { (first, second), constraints ->
        val width = constraints.maxWidth
        val least = minOf(first.maxIntrinsicWidth(constraints.maxHeight), (style.fontSize.toPx() * NAME_LEAST).toInt())
        val after = second.measure(Constraints(maxWidth = maxOf(0, width - least)))
        val named = first.measure(Constraints(maxWidth = width - after.width))
        layout(named.width + after.width, maxOf(named.height, after.height)) {
            named.placeRelative(0, 0)
            after.placeRelative(named.width, 0)
        }
    }
}

/**
 * The shape of [track] for [view] and one view more on each side, at the track's own start. A drag to [start] only moves
 * it sideways: its columns are not computed again, until it has gone further than a view. They are then computed around
 * where it is, so that nothing is blank.
 */
@Composable
private fun LaneShape(track: Track, peaks: FloatArray, view: FrameRange, start: Long, onColumns: () -> Unit) {
    val span = maxOf(1, view.end - view.first)
    // Where the shape is computed: the track's start, moved by the whole views that the drag has passed.
    val anchor = track.start + (start - track.start) / (span + 1) * span
    // One view on each side of the view, in frames; for an evened track in ticks, as it is shown in them.
    val shown = shownSound(track, view.first - anchor, view.end - anchor)
    val length = shown.view.end - shown.view.first
    val wide = FrameRange(shown.view.first - length, shown.view.first + 2 * length)
    val around = ShownSound(wide, shown.length, shown.speed)
    Box(
        Modifier.fillMaxSize()
            .layout { measurable, constraints ->
                val width = constraints.maxWidth
                val placeable = measurable.measure(Constraints.fixed(3 * width, constraints.maxHeight))
                val shift = ((start - anchor).toDouble() / span * width).roundToInt()
                layout(width, placeable.height) { placeable.place(shift - width, 0) }
            }
            .alpha(if (track.muted) MUTED_ALPHA else 1f),
    ) {
        val scale = remember(track.scale, peaks) { Shapes.scale(track, peaks) }
        WaveShape(
            peaks, track.numFrames, around, scale, 0.dp, onColumns,
            Modifier.onlySound(around.view, around.length, 0.dp, SHORTEST_SOUND),
        )
    }
}

/** The only reader of the cursor here, and only when drawing: the lanes are not redrawn with it. */
@Composable
private fun CursorLine(cursor: StateFlow<Long>, view: FrameRange, modifier: Modifier) {
    val at by cursor.collectAsState()
    val color = MaterialTheme.colorScheme.onSurface
    Spacer(modifier.testTag("lanes_line").drawBehind { drawCursor(view, at, color) })
}

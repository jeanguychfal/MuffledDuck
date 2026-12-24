package com.muffledduck.app.ui.mix

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.edit.editTime
import com.muffledduck.app.mix.MixSound
import com.muffledduck.app.mix.MixState
import com.muffledduck.app.mix.MixTime
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.phrase
import com.muffledduck.app.ui.tracks.WaveShape
import com.muffledduck.app.ui.tracks.slop
import com.muffledduck.app.ui.tracks.takenAway
import com.muffledduck.app.ui.tuner.dimColor
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.flow.StateFlow

private val LANE_HEIGHT = 48.dp

/** Between a lane's edge and 0:00, so that the frame of the chosen lane does not cover the sound. */
private val INSET = 8.dp
private val TOP_PADDING = 2.dp

/** With the two below, a lane is 48 dp high at the normal text size, and its shape stays clear of the frame. */
private val BOTTOM_PADDING = 4.dp
private val SHAPE_HEIGHT = 26.dp
private val FRAME = 2.dp
private val LINE = 2.dp
private val SNAP = 8.dp

/** A very short sound can still be seen. */
private val SHORTEST_SOUND = 8.dp
private const val MUTED_ALPHA = 0.35f

/** A screen reader moves a sound by 1 s. */
private const val SPOKEN_STEP_CS = 100L

/** 0:12.35, from hundredths of a second. */
private fun time(cs: Long): String = editTime(cs, 100)

/** The sound that is being moved: where it was and the time scale when the drag started, and where it is shown. */
private data class LaneDrag(val id: Int, val fromCs: Long, val scaleCs: Long, val startCs: Long)

/** The finger or the mouse on one lane, from where it first touched. */
private class Finger {
    var travel = 0f
    var takenAway = false

    /** A finger, or the left button of the mouse. */
    var primary = true

    /** It has gone further sideways than a click or a tap may. */
    var moved = false

    /** The drag of its lane has started, and nothing is moved yet. */
    var waiting = false
}

/**
 * The lanes of the mix, one for each sound, and the line at the position. All share one time scale. A drag sideways
 * moves a sound: its start is held here until the release, when [onMove] gets it. [onDragged] gets what to show
 * meanwhile, and null when the drag ends. A screen reader moves it by 1 s with [onNudge]. [onColumns] is called each
 * time the columns of a shape are computed.
 */
@Composable
internal fun MixLanes(
    state: MixState,
    positionMs: StateFlow<Long>,
    onSelect: (Int) -> Unit,
    onMove: (Int, Long) -> Unit,
    onNudge: (Int, Long) -> Unit,
    onDragged: (Long?) -> Unit,
    modifier: Modifier = Modifier,
    onColumns: () -> Unit = {},
) {
    var drag by remember { mutableStateOf<LaneDrag?>(null) }
    val current = rememberUpdatedState(state)
    val dragged = rememberUpdatedState(onDragged)
    val select = rememberUpdatedState(onSelect)
    val move = rememberUpdatedState(onMove)

    fun end(id: Int) {
        if (drag?.id == id) {
            drag = null
            dragged.value(null)
        }
    }

    // A take: what is being dragged stays where it was.
    LaunchedEffect(state.ready) {
        if (!state.ready) {
            drag?.let { end(it.id) }
        }
    }

    // Frozen during a drag.
    val scaleCs = drag?.scaleCs ?: MixTime.scaleCs(state.sounds)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        // What a time of scaleCs takes. The same for every lane.
        val width = maxOf(1f, constraints.maxWidth - 2 * with(density) { INSET.toPx() })
        val latestWidth = rememberUpdatedState(width)

        fun follow(sound: MixSound, finger: Finger) {
            if (finger.waiting && finger.moved && drag == null) {
                finger.waiting = false
                val scale = MixTime.scaleCs(current.value.sounds)
                drag = LaneDrag(sound.id, sound.startCs, scale, sound.startCs)
                dragged.value(sound.startCs)
            }
            val held = drag?.takeIf { it.id == sound.id } ?: return
            val wide = latestWidth.value
            val by = (finger.travel.toDouble() / wide * held.scaleCs).roundToLong()
            val within = (with(density) { SNAP.toPx() }.toDouble() / wide * held.scaleCs).toLong()
            val startCs = MixTime.snapped(sound, held.fromCs + by, current.value.sounds, within)
            if (startCs != held.startCs) {
                drag = held.copy(startCs = startCs)
                dragged.value(startCs)
            }
        }

        Column {
            for (sound in state.sounds) {
                key(sound.id) {
                    val finger = remember { Finger() }
                    val latest = rememberUpdatedState(sound)
                    DisposableEffect(Unit) { onDispose { end(sound.id) } }
                    Lane(
                        sound = sound,
                        startCs = drag?.takeIf { it.id == sound.id }?.startCs ?: sound.startCs,
                        selected = sound.id == state.selectedId,
                        enabled = state.ready,
                        scaleCs = scaleCs,
                        width = width,
                        density = density,
                        finger = finger,
                        // During a drag, what is shown stays that of the lane that is dragged.
                        onSelect = {
                            if (drag == null) {
                                select.value(sound.id)
                            }
                        },
                        onDragStart = {
                            if (drag == null && finger.primary) {
                                select.value(sound.id)
                                finger.waiting = true
                                follow(latest.value, finger)
                            }
                        },
                        onDrag = { follow(latest.value, finger) },
                        onDragStop = {
                            follow(latest.value, finger)
                            val held = drag?.takeIf { it.id == sound.id }
                            finger.waiting = false
                            end(sound.id)
                            if (held != null && !finger.takenAway && current.value.ready) {
                                move.value(sound.id, held.startCs)
                            }
                        },
                        onNudge = onNudge,
                        onColumns = onColumns,
                    )
                }
            }
        }
        PositionLine(positionMs, rememberUpdatedState(state.playing), scaleCs, width, Modifier.matchParentSize())
    }
}

/** The name above the shape, at its place in time. */
@Composable
private fun Lane(
    sound: MixSound,
    startCs: Long,
    selected: Boolean,
    enabled: Boolean,
    scaleCs: Long,
    width: Float,
    density: Density,
    finger: Finger,
    onSelect: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: () -> Unit,
    onDragStop: () -> Unit,
    onNudge: (Int, Long) -> Unit,
    onColumns: () -> Unit,
) {
    val lengthCs = MixTime.lengthCs(sound.numFrames, sound.sampleRate)
    val spoken = phrase(Phrases.mixLane, sound.recording.name, time(startCs), time(lengthCs))
    val label = if (sound.muted) "$spoken, ${phrase(Phrases.mixMuted)}" else spoken
    val latestCs = MixTime.placed(sound, MixTime.LONGEST_CS)
    val frame = if (selected) {
        Modifier.border(FRAME, MaterialTheme.colorScheme.primary, RoundedCornerShape(6.dp))
    } else {
        Modifier
    }
    Box(
        Modifier.fillMaxWidth()
            .heightIn(min = LANE_HEIGHT)
            .testTag("mix_lane_${sound.id}")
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
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == id } ?: break
                        if (change.takenAway) {
                            finger.takenAway = true
                            break
                        }
                        finger.travel = change.position.x - from
                        if (abs(finger.travel) > slop) {
                            finger.moved = true
                        }
                        if (!change.pressed) {
                            // As draggable does, the drag goes on with another finger of the lane.
                            val other = event.changes.firstOrNull { it.pressed } ?: break
                            id = other.id
                            from = other.position.x - finger.travel
                        }
                    }
                }
            }
            .selectable(selected = selected, enabled = enabled, onClick = onSelect)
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
                progressBarRangeInfo = ProgressBarRangeInfo(startCs / 100f, 0f..latestCs / 100f)
                setProgress { seconds ->
                    // A screen reader asks for a step of its own size: only its direction counts.
                    val now = startCs / 100f
                    val moves = enabled && seconds != now
                    if (moves) {
                        onNudge(sound.id, if (seconds > now) SPOKEN_STEP_CS else -SPOKEN_STEP_CS)
                    }
                    moves
                }
            }
            .then(frame),
    ) {
        // The label says it all.
        val inside = Modifier.fillMaxWidth()
            .padding(start = INSET, end = INSET, top = TOP_PADDING, bottom = BOTTOM_PADDING)
        Column(inside.clearAndSetSemantics {}) {
            Row {
                val style = MaterialTheme.typography.bodySmall
                val color = if (sound.muted) dimColor() else MaterialTheme.colorScheme.onSurface
                Text(
                    sound.recording.name,
                    modifier = Modifier.weight(1f, fill = false),
                    style = style,
                    color = color,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (sound.muted) {
                    Text(phrase(Phrases.mixMutedAfterName, phrase(Phrases.mixMuted)), style = style, color = color)
                }
            }
            val perCs = width / scaleCs
            val soundWidth = maxOf(with(density) { SHORTEST_SOUND.toPx() }, lengthCs * perCs)
            Box(
                Modifier.fillMaxWidth().height(SHAPE_HEIGHT).clipToBounds(),
                contentAlignment = AbsoluteAlignment.TopLeft,
            ) {
                // A drag only moves this: the shape keeps its size, and its columns are not computed again.
                Box(
                    Modifier.absoluteOffset { IntOffset((startCs * perCs).roundToInt(), 0) }
                        .width(with(density) { soundWidth.toDp() })
                        .fillMaxHeight()
                        .alpha(if (sound.muted) MUTED_ALPHA else 1f),
                ) {
                    val whole = FrameRange(0, sound.numFrames)
                    WaveShape(sound.peaks, sound.numFrames, whole, sound.scale, 0.dp, onColumns)
                }
            }
        }
    }
}

/**
 * The line across the lanes, while the sound plays or the position is past the start. The only reader of the position,
 * and only when drawing: the lanes are not redrawn with it.
 */
@Composable
private fun PositionLine(
    positionMs: StateFlow<Long>,
    playing: State<Boolean>,
    scaleCs: Long,
    width: Float,
    modifier: Modifier,
) {
    val position = positionMs.collectAsState()
    val color = MaterialTheme.colorScheme.onSurface
    Canvas(modifier.testTag("mix_line")) {
        val ms = position.value
        if (ms > 0 || playing.value) {
            val x = INSET.toPx() + ms / 10f / scaleCs * width
            val line = LINE.toPx()
            drawRect(color, Offset(x - line / 2, 0f), Size(line, size.height))
        }
    }
}

package com.muffledduck.app.ui.tracks

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.MAX_COPIES
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.model.TimeLine
import com.muffledduck.app.tracks.RepeatState
import com.muffledduck.app.tracks.Tool
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksController
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.tracks.VolumeState
import com.muffledduck.app.ui.Phrase
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.phrase
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Narrower than usual, so that the four edits and the bar stay on one line of a 360 dp screen. */
internal val NARROW_PADDING = PaddingValues(horizontal = 12.dp)

private val ICON = 16.dp
private val ROW = 48.dp
private val LEVEL_WIDTH = 52.dp

/** Above this text size, the level has a line of its own: beside the other controls, its slider would be too short. */
internal const val LARGE_TEXT = 1.3f

/** A button that is held repeats after this, then 10 times a second. */
private const val REPEAT_DELAY_MS = 400L
private const val REPEAT_PERIOD_MS = 100L

/** 0.01 s. */
private const val NUDGE = TICKS_PER_SECOND / 100L

/** The level, in dB, as TracksController keeps it. */
private val LEVELS = -30f..12f

/**
 * The start, the level, Mute, Tools and ✕ of the current track, the four edits, Repeat and Volume while a part of it is
 * selected, or the controls of the open tool, or of the notes chosen in the autotune. In portrait it has the same height in all
 * cases, so that nothing jumps. In [landscape] it is a column that also holds the name and This track only. [dragged] is
 * where a dragged track is shown. [a4Hz] is the tuning of the settings, and [onKey] asks for the key of the autotune.
 * [chosen]: the notes chosen on the large view, while they can be. [onTypeEvery] asks for One every of the Repeat
 * tool, and [onTypeTempo] for the tempo.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TrackPanel(
    tracks: TracksController,
    state: TracksState,
    dragged: Long?,
    landscape: Boolean,
    onTypeTime: (Int) -> Unit,
    a4Hz: Float,
    onKey: () -> Unit,
    chosen: ChosenNotes? = null,
    onTypeEvery: () -> Unit = {},
    onTypeTempo: () -> Unit,
    hold: Hold,
) {
    val track = state.current ?: return
    val start = dragged ?: track.start
    val selecting = state.selection != null
    val repeat = state.repeat
    val volume = state.volume
    if (landscape) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp).testTag("tracks_panel")) {
            Text(
                track.recording.name,
                modifier = Modifier.testTag("tracks_name"),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (state.tracks.size > 1) {
                OnlySwitch(tracks, state)
            }
            if (chosen != null) {
                NotesColumn(tracks, state, chosen)
            } else if (state.tool == Tool.Autotune) {
                key(track.id) {
                    AutotuneColumn(tracks, state, track, a4Hz, onKey)
                }
            } else if (repeat != null) {
                RepeatColumn(tracks, state, track, repeat, onTypeEvery)
            } else if (volume != null) {
                VolumeColumn(tracks, state, volume)
            } else if (state.tool == Tool.Tempo) {
                key(track.id) {
                    TempoColumn(tracks, state, track, hold, onTypeTempo)
                }
            } else if (selecting) {
                Edits(tracks, state)
                Unselect(tracks, state)
                // Side by side: one under the other, Volume would be below the fold of a phone held sideways.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RepeatButton(tracks, state)
                    VolumeButton(tracks, state)
                }
            } else {
                key(track.id) {
                    Text(phrase(Phrases.mixStart), style = MaterialTheme.typography.bodyMedium)
                    Stepper(tracks, state, track, start, onTypeTime)
                    StartHere(tracks, state, track)
                    LevelColumn(tracks, state, track)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        MuteButton(tracks, state, track)
                        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                            RemoveButton(tracks, state, track)
                        }
                    }
                    ToolsButton(tracks, state, track, a4Hz)
                }
            }
        }
        return
    }
    val placing = @Composable {
        key(track.id) {
            PlacingRows(tracks, state, track, start, onTypeTime, a4Hz)
        }
    }
    val editing = @Composable {
        Column(Modifier.fillMaxWidth()) {
            Box(Modifier.heightIn(min = ROW), contentAlignment = Alignment.CenterStart) { Edits(tracks, state) }
            Box(Modifier.heightIn(min = ROW), contentAlignment = Alignment.CenterStart) {
                // With large text, on two lines.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Unselect(tracks, state)
                    RepeatButton(tracks, state)
                    VolumeButton(tracks, state)
                }
            }
        }
    }
    val tuning = @Composable {
        key(track.id) {
            AutotuneRows(tracks, state, track, a4Hz, onKey)
        }
    }
    val stretching = @Composable {
        key(track.id) {
            TempoRows(tracks, state, track, hold, onTypeTempo)
        }
    }
    // Also measured while the Repeat tool is not open, with values as long as usual ones.
    val repeating = @Composable {
        val twoSeconds = 2L * track.sampleRate
        val measured = RepeatState(FrameRange(0, twoSeconds), copies = 1, every = twoSeconds, most = MAX_COPIES)
        RepeatRows(tracks, state, track, repeat ?: measured, onTypeEvery)
    }
    // Also measured while no note is chosen, with a name that is only as long as a real one.
    val correcting = @Composable { NotesRows(tracks, state, chosen ?: ChosenNotes(1, midi = 61, played = 61.0)) }
    // Also measured while the Volume tool is not open: with a part chosen, and without.
    val measuredVolume = volume ?: VolumeState(false, emptyList(), emptyList(), null, 0, 0)
    val choosing = @Composable { VolumeRows(tracks, state, measuredVolume, chosen = false) }
    val changing = @Composable { VolumeRows(tracks, state, measuredVolume, chosen = true) }
    val shown = if (chosen != null) {
        correcting
    } else if (state.tool == Tool.Autotune) {
        tuning
    } else if (repeat != null) {
        repeating
    } else if (volume != null) {
        if (selecting) changing else choosing
    } else if (state.tool == Tool.Tempo) {
        stretching
    } else if (selecting) {
        editing
    } else {
        placing
    }
    AsTallAsAll(
        shown = shown,
        others = listOf(placing, editing, tuning, correcting, repeating, choosing, changing, stretching)
            .filter { it !== shown },
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp).testTag("tracks_panel"),
    )
}

/** [shown], with the height that the tallest of it and [others] needs; those are only measured. */
@Composable
private fun AsTallAsAll(shown: @Composable () -> Unit, others: List<@Composable () -> Unit>, modifier: Modifier) {
    Layout(
        content = {
            Box { shown() }
            for (other in others) {
                Box(Modifier.clearAndSetSemantics {}) { other() }
            }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val loose = constraints.copy(minHeight = 0)
        val sizes = measurables.map { it.measure(loose) }
        val first = sizes.first()
        layout(first.width, sizes.maxOf { it.height }) {
            first.place(0, 0)
        }
    }
}

/** Without a selection, in portrait: the start and ✕ on one row, the level, Mute and Tools on the other. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlacingRows(
    tracks: TracksController,
    state: TracksState,
    track: Track,
    start: Long,
    onTypeTime: (Int) -> Unit,
    a4Hz: Float,
) {
    Column(Modifier.fillMaxWidth()) {
        FlowRow(Modifier.fillMaxWidth().heightIn(min = ROW)) {
            val middle = Modifier.align(Alignment.CenterVertically)
            Box(middle) { Stepper(tracks, state, track, start, onTypeTime) }
            Box(middle.padding(start = 8.dp)) { StartHere(tracks, state, track) }
            Box(middle.weight(1f), contentAlignment = Alignment.CenterEnd) { RemoveButton(tracks, state, track) }
        }
        if (LocalDensity.current.fontScale > LARGE_TEXT) {
            LevelColumn(tracks, state, track)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MuteButton(tracks, state, track)
                ToolsButton(tracks, state, track, a4Hz)
            }
        } else {
            val level = rememberLevel(state, track)
            Row(Modifier.fillMaxWidth().heightIn(min = ROW), verticalAlignment = Alignment.CenterVertically) {
                LevelValue(level.shown, Modifier.widthIn(min = LEVEL_WIDTH))
                LevelSlider(tracks, state, track, level, Modifier.weight(1f).padding(horizontal = 8.dp))
                MuteButton(tracks, state, track)
                Box(Modifier.padding(start = 4.dp)) { ToolsButton(tracks, state, track, a4Hz) }
            }
        }
    }
}

/** − the start +. A tap on the time types it. */
@Composable
private fun Stepper(
    tracks: TracksController,
    state: TracksState,
    track: Track,
    start: Long,
    onTypeTime: (Int) -> Unit,
) {
    val time = TimeLine.text(start)
    val label = phrase(Phrases.tracksStartOf, track.recording.name, time)
    Row(verticalAlignment = Alignment.CenterVertically) {
        StepButton(Phrases.mixEarlier, "tracks_start_minus", plus = false, state.ready) { goesOn ->
            tracks.nudge(track.id, -NUDGE, goesOn)
        }
        TextButton(
            onClick = { onTypeTime(track.id) },
            enabled = state.ready,
            contentPadding = PaddingValues(horizontal = 4.dp),
            modifier = Modifier.semantics { contentDescription = label }.testTag("tracks_start"),
        ) {
            Text(time)
        }
        StepButton(Phrases.mixLater, "tracks_start_plus", plus = true, state.ready) { goesOn ->
            tracks.nudge(track.id, NUDGE, goesOn)
        }
    }
}

/** A composable of its own: what it says follows the cursor. */
@Composable
private fun StartHere(tracks: TracksController, state: TracksState, track: Track) {
    val cursor by tracks.cursor.collectAsState()
    val label = phrase(Phrases.tracksStartAt, track.recording.name, TimeLine.text(cursor))
    OutlinedButton(
        onClick = tracks::startHere,
        enabled = state.ready,
        contentPadding = NARROW_PADDING,
        modifier = Modifier.semantics { contentDescription = label }.testTag("tracks_start_here"),
    ) {
        Text(phrase(Phrases.tracksStartHere))
    }
}

/** What the slider shows: the level of the track, or where the finger is until it is released. */
private class Level(private val track: Track) {
    var held by mutableStateOf<Float?>(null)
    val value: Float get() = held ?: track.levelDb.toFloat()
    val shown: Int get() = value.roundToInt()
}

@Composable
private fun rememberLevel(state: TracksState, track: Track): Level = remember(state.ready, track) { Level(track) }

@Composable
private fun LevelColumn(tracks: TracksController, state: TracksState, track: Track) {
    val level = rememberLevel(state, track)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(phrase(Phrases.mixLevel), style = MaterialTheme.typography.bodyMedium)
        LevelValue(level.shown, Modifier)
    }
    LevelSlider(tracks, state, track, level, Modifier.fillMaxWidth().padding(horizontal = 2.dp))
}

@Composable
private fun LevelValue(db: Int, modifier: Modifier) {
    Text(
        phrase(Phrases.recordLevelDb, db),
        modifier = modifier.testTag("tracks_level_value"),
        style = MaterialTheme.typography.bodyMedium,
    )
}

/** The level changes when the finger or the mouse is released: one use is one step. */
@Composable
private fun LevelSlider(
    tracks: TracksController,
    state: TracksState,
    track: Track,
    level: Level,
    modifier: Modifier,
) {
    val label = phrase(Phrases.mixLevelOf, track.recording.name, level.shown)
    val noTicks = SliderDefaults.colors(
        activeTickColor = Color.Transparent,
        inactiveTickColor = Color.Transparent,
        disabledActiveTickColor = Color.Transparent,
        disabledInactiveTickColor = Color.Transparent,
    )
    Slider(
        value = level.value,
        onValueChange = { level.held = it },
        onValueChangeFinished = {
            level.held?.let { tracks.setLevel(track.id, it.roundToInt()) }
            level.held = null
        },
        enabled = state.ready,
        valueRange = LEVELS,
        // One step for each dB.
        steps = (LEVELS.endInclusive - LEVELS.start).toInt() - 1,
        colors = noTicks,
        modifier = modifier.semantics { contentDescription = label }.testTag("tracks_level"),
    )
}

/** Filled while the track is muted. */
@Composable
private fun MuteButton(tracks: TracksController, state: TracksState, track: Track) {
    val modifier = Modifier.testTag("tracks_mute").semantics { toggleableState = ToggleableState(track.muted) }
    val onClick = { tracks.setMuted(track.id, !track.muted) }
    if (track.muted) {
        Button(onClick = onClick, enabled = state.ready, contentPadding = NARROW_PADDING, modifier = modifier) {
            Text(phrase(Phrases.mixMute))
        }
    } else {
        OutlinedButton(onClick = onClick, enabled = state.ready, contentPadding = NARROW_PADDING, modifier = modifier) {
            Text(phrase(Phrases.mixMute))
        }
    }
}

@Composable
private fun RemoveButton(tracks: TracksController, state: TracksState, track: Track) {
    val description = phrase(Phrases.tracksRemove, track.recording.name)
    IconAction(description, "tracks_remove", state.ready, { tracks.remove(track.id) }) { color ->
        val line = 2.dp.toPx()
        drawLine(color, Offset.Zero, Offset(size.width, size.height), line)
        drawLine(color, Offset(size.width, 0f), Offset(0f, size.height), line)
    }
}

/** With a large font, on two lines. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Edits(tracks: TracksController, state: TracksState) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        EditButton(Phrases.editTrim, "tracks_trim", state.canTrim) { tracks.apply(EditKind.Trim) }
        EditButton(Phrases.editCut, "tracks_cut", state.canCut) { tracks.apply(EditKind.Cut) }
        EditButton(Phrases.editFadeIn, "tracks_fade_in", state.canFade) { tracks.apply(EditKind.FadeIn) }
        EditButton(Phrases.editFadeOut, "tracks_fade_out", state.canFade) { tracks.apply(EditKind.FadeOut) }
    }
}

@Composable
internal fun Unselect(tracks: TracksController, state: TracksState, enabled: Boolean = state.ready) {
    EditButton(Phrases.tracksUnselect, "tracks_unselect", enabled, tracks::removeSelection)
}

@Composable
private fun EditButton(label: Phrase, tag: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled, contentPadding = NARROW_PADDING, modifier = Modifier.testTag(tag)) {
        Text(phrase(label))
    }
}

@Composable
internal fun IconAction(
    description: String,
    tag: String,
    enabled: Boolean,
    onClick: () -> Unit,
    draw: DrawScope.(Color) -> Unit,
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.testTag(tag)) {
        val color = LocalContentColor.current
        Canvas(Modifier.size(ICON).semantics { contentDescription = description }) { draw(color) }
    }
}

internal fun DrawScope.drawSign(color: Color, plus: Boolean) {
    val line = 2.dp.toPx()
    drawLine(color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), line)
    if (plus) {
        drawLine(color, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), line)
    }
}

/** What makes a button go on while it is held. [goesOn] is false for the first step of a press. */
private class Repeating(val interactions: MutableInteractionSource, val click: () -> Unit)

@Composable
private fun repeating(enabled: Boolean, onStep: (goesOn: Boolean) -> Unit): Repeating {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val step by rememberUpdatedState(onStep)
    // The release of a button that has repeated is not one more step.
    var repeated by remember { mutableStateOf(false) }
    // The click of a release comes before the loop below is stopped, at the next recomposition: it says so here.
    var released by remember { mutableStateOf(false) }
    LaunchedEffect(pressed, enabled) {
        if (!pressed || !enabled) {
            repeated = false
            return@LaunchedEffect
        }
        released = false
        delay(REPEAT_DELAY_MS)
        while (!released) {
            step(repeated)
            repeated = true
            delay(REPEAT_PERIOD_MS)
        }
    }
    return Repeating(interactions) {
        released = true
        if (!repeated) {
            step(false)
        }
        repeated = false
    }
}

/** − or + of a value: one step for a tap, at the release; held, it repeats. */
@Composable
internal fun StepButton(label: Phrase, tag: String, plus: Boolean, enabled: Boolean, onStep: (Boolean) -> Unit) {
    val held = repeating(enabled, onStep)
    val description = phrase(label)
    OutlinedButton(
        onClick = held.click,
        enabled = enabled,
        interactionSource = held.interactions,
        contentPadding = NARROW_PADDING,
        modifier = Modifier.testTag(tag).semantics { contentDescription = description },
    ) {
        val color = LocalContentColor.current
        Canvas(Modifier.size(ICON)) { drawSign(color, plus) }
    }
}

/** − or + of the zoom: held, it goes on. */
@Composable
internal fun ZoomButton(label: Phrase, tag: String, plus: Boolean, enabled: Boolean, onStep: () -> Unit) {
    val held = repeating(enabled) { onStep() }
    val description = phrase(label)
    IconButton(
        onClick = held.click,
        enabled = enabled,
        interactionSource = held.interactions,
        modifier = Modifier.testTag(tag),
    ) {
        val color = LocalContentColor.current
        Canvas(Modifier.size(ICON).semantics { contentDescription = description }) { drawSign(color, plus) }
    }
}

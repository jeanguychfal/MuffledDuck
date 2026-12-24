package com.muffledduck.app.ui.mix

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.muffledduck.app.edit.editTime
import com.muffledduck.app.mix.MAX_MIX_SOUNDS
import com.muffledduck.app.mix.MixController
import com.muffledduck.app.mix.MixProblem
import com.muffledduck.app.mix.MixSound
import com.muffledduck.app.mix.MixState
import com.muffledduck.app.ui.Phrase
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.SystemBack
import com.muffledduck.app.ui.ToolContext
import com.muffledduck.app.ui.TunerColors
import com.muffledduck.app.ui.edit.RecordingChoice
import com.muffledduck.app.ui.phrase
import com.muffledduck.app.ui.record.PlayButton
import com.muffledduck.app.ui.record.takeTime
import com.muffledduck.app.ui.tuner.dimColor
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private val EDGE = 16.dp

/** At the sides of the column beside the lanes, in landscape. */
private val SIDE = 8.dp

/** A slider's bounds for a screen reader go 10 dp past what is drawn: with [SIDE], they stay in the column. */
private val SLIDER_INSET = 2.dp
private val ICON = 16.dp

/** The lanes have their own 8 dp between their edge and 0:00: with these, 0:00 is under the texts. */
private val LANES_PADDING = 8.dp
private val STEP_PADDING = PaddingValues(horizontal = 12.dp)
private val TIME_WIDTH = 72.dp

/** The level, in dB, as MixController keeps it. */
private val LEVELS = -30f..12f

/** A button that is held repeats after this, then 10 times a second. */
private const val REPEAT_DELAY_MS = 400L
private const val REPEAT_PERIOD_MS = 100L
private const val NUDGE_CS = 1L

/**
 * The mix, in the Edit tab (design 005): the list to choose a sound from, or the mix itself. Both layouts hold the same
 * controls. During a take and a save, the controls are disabled.
 */
@Composable
internal fun MixScreen(context: ToolContext, landscape: Boolean) {
    val mixer = context.record.mixer
    val state by mixer.state.collectAsState()
    // Back does nothing while the mix is not ready.
    SystemBack(mixer::back)
    if (state.choosing || state.sounds.isEmpty()) {
        Choosing(context, state, landscape)
    } else {
        Mix(mixer, state, landscape)
    }
}

/** The recordings: a tap adds one. Dimmed while one is added, and during a take. */
@Composable
private fun Choosing(context: ToolContext, state: MixState, landscape: Boolean) {
    val mixer = context.record.mixer
    val recordings by context.record.recordings.collectAsState()
    Column(Modifier.fillMaxSize().testTag("mix_choose")) {
        TopBar {
            BackButton(mixer, if (state.sounds.isEmpty()) Phrases.editorBack else Phrases.mixBack, state.ready)
            Title(Modifier.weight(1f))
        }
        Column(Modifier.fillMaxSize().padding(horizontal = EDGE, vertical = 8.dp)) {
            Text(phrase(Phrases.mixListTitle), style = MaterialTheme.typography.titleSmall)
            if (state.blocked) {
                Text(phrase(Phrases.stopToEdit), Modifier.testTag("mix_info"), style = MaterialTheme.typography.bodyMedium)
            } else if (state.cannotAdd != null) {
                Text(
                    phrase(Phrases.mixCannotAdd),
                    Modifier.testTag("mix_info"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TunerColors.Off,
                )
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("mix_list")) {
                // Null until the folder has been read: nothing is known to be empty yet.
                val list = recordings ?: return@LazyColumn
                if (list.isEmpty()) {
                    item {
                        Text(phrase(Phrases.recordingsEmpty), modifier = Modifier.padding(vertical = 16.dp))
                    }
                }
                items(list, key = { it.name }) { recording ->
                    val duration = recording.durationMs?.let { takeTime((it / 1000).toInt()) }
                    val label = if (duration == null) {
                        phrase(Phrases.mixAddRow, recording.name)
                    } else {
                        phrase(Phrases.mixAddRowWithLength, recording.name, duration)
                    }
                    RecordingChoice(recording, label, "mix_add_${recording.name}", state.canAdd, landscape) {
                        mixer.add(recording)
                    }
                }
            }
            Text(
                phrase(Phrases.mixImportFirst),
                modifier = Modifier.padding(top = 4.dp).testTag("mix_import_first"),
                style = MaterialTheme.typography.bodySmall,
                color = dimColor(),
            )
        }
    }
}

/**
 * The bar and the row with ▶ always stay; the lanes between them scroll, and so do the rows of the chosen sound, below
 * them in portrait and beside them in landscape.
 */
@Composable
private fun Mix(mixer: MixController, state: MixState, landscape: Boolean) {
    val selected = state.sounds.find { it.id == state.selectedId } ?: state.sounds.first()
    // Where the sound that is being dragged is shown.
    var dragged by remember { mutableStateOf<Long?>(null) }
    val lanes = @Composable {
        MixLanes(
            state, mixer.positionMs, mixer::select, mixer::moveTo, mixer::nudge, { dragged = it },
            Modifier.padding(horizontal = LANES_PADDING),
        )
        if (state.sounds.size < MAX_MIX_SOUNDS) {
            OutlinedButton(
                onClick = mixer::choose,
                enabled = state.canAdd,
                modifier = Modifier.padding(horizontal = EDGE).testTag("mix_add"),
            ) {
                Text(phrase(Phrases.mixAddSound))
            }
        }
    }
    val startCs = dragged ?: selected.startCs
    if (landscape) {
        Row(Modifier.fillMaxSize().testTag("mix")) {
            Column(Modifier.weight(1.7f).fillMaxHeight()) {
                TopBar {
                    BackButton(mixer, Phrases.editorBack, state.ready)
                    Title(Modifier)
                    Time(mixer, state, Modifier.padding(start = 8.dp))
                }
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).testTag("mix_scroll")) {
                    SecondLine(state)
                    lanes()
                }
                PlayRow(mixer, state)
            }
            VerticalDivider()
            Column(Modifier.weight(1f).fillMaxHeight()) {
                // Above what scrolls: in a low window, Save stays.
                SaveButton(mixer, state, Modifier.align(Alignment.End).padding(top = 4.dp, end = SIDE))
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                        .padding(start = SIDE, end = SIDE, bottom = 4.dp),
                ) {
                    key(selected.id) {
                        SoundRows(mixer, state, selected, startCs, landscape = true)
                    }
                }
            }
        }
    } else {
        Column(Modifier.fillMaxSize().testTag("mix")) {
            TopBar {
                BackButton(mixer, Phrases.editorBack, state.ready)
                Title(Modifier.weight(1f))
                SaveButton(mixer, state, Modifier)
            }
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                // In a low window, the lanes keep a part of the height.
                val rows = maxHeight / 2
                Column(Modifier.fillMaxSize()) {
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).testTag("mix_scroll")) {
                        Time(mixer, state, Modifier.padding(start = EDGE, end = EDGE))
                        SecondLine(state)
                        lanes()
                    }
                    PlayRow(mixer, state)
                    Column(
                        Modifier.heightIn(max = rows).verticalScroll(rememberScrollState())
                            .padding(start = EDGE, end = 8.dp),
                    ) {
                        key(selected.id) {
                            SoundRows(mixer, state, selected, startCs, landscape = false)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopBar(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = EDGE, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
private fun BackButton(mixer: MixController, label: Phrase, enabled: Boolean) {
    IconAction(phrase(label), "mix_back", enabled, mixer::back) { color ->
        val line = 2.dp.toPx()
        val tip = Offset(0f, size.height / 2)
        drawLine(color, tip, Offset(size.width, size.height / 2), line)
        drawLine(color, tip, Offset(size.width / 2, 0f), line)
        drawLine(color, tip, Offset(size.width / 2, size.height), line)
    }
}

@Composable
private fun Title(modifier: Modifier) {
    Text(
        phrase(Phrases.mixTitle),
        modifier = modifier.padding(horizontal = 4.dp).testTag("mix_title"),
        style = MaterialTheme.typography.titleSmall,
    )
}

@Composable
private fun SaveButton(mixer: MixController, state: MixState, modifier: Modifier) {
    Button(onClick = mixer::save, enabled = state.canSave, modifier = modifier.testTag("mix_save")) {
        Text(phrase(if (state.saving) Phrases.editorSaving else Phrases.renameSave))
    }
}

/** The position and the length. */
@Composable
private fun Time(mixer: MixController, state: MixState, modifier: Modifier) {
    val position by mixer.positionMs.collectAsState()
    Text(
        "${editTime(position, 1000)} / ${editTime(state.lengthMs, 1000)}",
        modifier = modifier.testTag("mix_time"),
        style = MaterialTheme.typography.bodyMedium,
    )
}

/** The first that applies: a take, an error, saved, turned down, the hint. */
@Composable
private fun SecondLine(state: MixState) {
    val turnedDown = if (state.turnedDownDb > 0) phrase(Phrases.mixTurnedDown, state.turnedDownDb) else null
    val saved = state.savedAs
    val problem = state.problem
    var color = MaterialTheme.colorScheme.onSurface
    val text = if (state.blocked) {
        phrase(Phrases.stopToEdit)
    } else if (problem != null) {
        color = if (problem == MixProblem.CannotPlay) MaterialTheme.colorScheme.error else TunerColors.Off
        when (problem) {
            MixProblem.CannotPlay -> phrase(Phrases.playbackFailed)
            MixProblem.NotSaved -> phrase(Phrases.editorNotSaved)
            is MixProblem.SoundGone -> phrase(Phrases.mixSoundGone, problem.name)
        }
    } else if (saved != null) {
        listOfNotNull(phrase(Phrases.mixSavedAs, saved), turnedDown).joinToString(" ")
    } else if (turnedDown != null) {
        turnedDown
    } else {
        color = dimColor()
        phrase(Phrases.mixHint)
    }
    Text(
        text,
        modifier = Modifier.fillMaxWidth().padding(start = EDGE, end = EDGE, bottom = 4.dp).testTag("mix_info"),
        style = MaterialTheme.typography.bodyMedium,
        color = color,
    )
}

/** ▶ and the slider of the position. */
@Composable
private fun PlayRow(mixer: MixController, state: MixState) {
    val position by mixer.positionMs.collectAsState()
    val label = phrase(Phrases.playbackPosition)
    // While a finger moves the slider, the updates of the position would pull the thumb away from it.
    var dragged by remember(state.ready) { mutableStateOf<Float?>(null) }
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = EDGE), verticalAlignment = Alignment.CenterVertically) {
        PlayButton(
            phrase(Phrases.mixTitle),
            playing = state.playing,
            enabled = state.canPlay,
            onPlay = mixer::play,
            onPause = mixer::pause,
        )
        Slider(
            value = dragged ?: position.toFloat(),
            onValueChange = {
                dragged = it
                mixer.seekTo(it.toLong())
            },
            onValueChangeFinished = { dragged = null },
            enabled = state.canPlay,
            valueRange = 0f..state.lengthMs.coerceAtLeast(1).toFloat(),
            modifier = Modifier.weight(1f).padding(start = 8.dp).semantics { contentDescription = label }
                .testTag("mix_position"),
        )
    }
}

/** The three rows of the chosen sound: its name with Mute and ✕, its start, its level. */
@Composable
private fun ColumnScope.SoundRows(
    mixer: MixController,
    state: MixState,
    sound: MixSound,
    startCs: Long,
    landscape: Boolean,
) {
    val name = @Composable { modifier: Modifier ->
        Text(
            sound.recording.name,
            modifier = modifier.testTag("mix_name"),
            maxLines = if (landscape) 2 else 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    val mute = @Composable { MuteButton(mixer, state, sound) }
    val remove = @Composable {
        IconAction(phrase(Phrases.mixRemove, sound.recording.name), "mix_remove", state.ready, { mixer.remove(sound.id) }) {
                color ->
            val line = 2.dp.toPx()
            drawLine(color, Offset.Zero, Offset(size.width, size.height), line)
            drawLine(color, Offset(size.width, 0f), Offset(0f, size.height), line)
        }
    }
    val start = @Composable { Text(phrase(Phrases.mixStart), style = MaterialTheme.typography.bodyMedium) }
    val stepper = @Composable {
        StepButton(Phrases.mixEarlier, "mix_earlier", plus = false, state.ready) { mixer.nudge(sound.id, -NUDGE_CS) }
        Text(
            editTime(startCs, 100),
            modifier = Modifier.widthIn(min = TIME_WIDTH).padding(horizontal = 4.dp).testTag("mix_start"),
            textAlign = TextAlign.Center,
        )
        StepButton(Phrases.mixLater, "mix_later", plus = true, state.ready) { mixer.nudge(sound.id, NUDGE_CS) }
    }
    if (landscape) {
        name(Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            mute()
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) { remove() }
        }
        start()
        Row(verticalAlignment = Alignment.CenterVertically) { stepper() }
    } else {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            name(Modifier.weight(1f).padding(end = 8.dp))
            mute()
            remove()
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.padding(end = 12.dp)) { start() }
            stepper()
        }
    }
    LevelRow(mixer, state, sound, landscape)
}

/** Filled while the sound is muted. */
@Composable
private fun MuteButton(mixer: MixController, state: MixState, sound: MixSound) {
    val modifier = Modifier.testTag("mix_mute")
        .semantics { toggleableState = ToggleableState(sound.muted) }
    val onClick = { mixer.setMuted(sound.id, !sound.muted) }
    if (sound.muted) {
        Button(onClick = onClick, enabled = state.ready, modifier = modifier) { Text(phrase(Phrases.mixMute)) }
    } else {
        OutlinedButton(onClick = onClick, enabled = state.ready, modifier = modifier) { Text(phrase(Phrases.mixMute)) }
    }
}

/**
 * The level changes when the finger or the mouse is released: until then, only what is shown follows. In [landscape]
 * the column is narrow: the slider has a line of its own, below the name and the value.
 */
@Composable
private fun LevelRow(mixer: MixController, state: MixState, sound: MixSound, landscape: Boolean) {
    var held by remember(state.ready) { mutableStateOf<Float?>(null) }
    val db = held?.roundToInt() ?: sound.levelDb
    val label = phrase(Phrases.mixLevelOf, sound.recording.name, db)
    val noTicks = SliderDefaults.colors(
        activeTickColor = Color.Transparent,
        inactiveTickColor = Color.Transparent,
        disabledActiveTickColor = Color.Transparent,
        disabledInactiveTickColor = Color.Transparent,
    )
    val name = @Composable { Text(phrase(Phrases.mixLevel), style = MaterialTheme.typography.bodyMedium) }
    val slider = @Composable { modifier: Modifier ->
        Slider(
            value = held ?: sound.levelDb.toFloat(),
            onValueChange = { held = it },
            onValueChangeFinished = {
                held?.let { mixer.setLevel(sound.id, it.roundToInt()) }
                held = null
            },
            enabled = state.ready,
            valueRange = LEVELS,
            // One step for each dB.
            steps = (LEVELS.endInclusive - LEVELS.start).toInt() - 1,
            colors = noTicks,
            modifier = modifier.semantics { contentDescription = label }.testTag("mix_level"),
        )
    }
    val value = @Composable {
        Text(
            phrase(Phrases.recordLevelDb, db),
            modifier = Modifier.testTag("mix_level_value"),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    if (landscape) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            name()
            value()
        }
        slider(Modifier.fillMaxWidth().padding(horizontal = SLIDER_INSET))
    } else {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            name()
            slider(Modifier.weight(1f).padding(horizontal = 8.dp))
            value()
        }
    }
}

/** − or +: one step for a tap, at the release; held, it repeats. */
@Composable
private fun StepButton(label: Phrase, tag: String, plus: Boolean, enabled: Boolean, onStep: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val step by rememberUpdatedState(onStep)
    // The release of a button that has repeated is not one more step.
    var repeated by remember { mutableStateOf(false) }
    LaunchedEffect(pressed, enabled) {
        if (!pressed || !enabled) {
            repeated = false
            return@LaunchedEffect
        }
        delay(REPEAT_DELAY_MS)
        while (true) {
            repeated = true
            step()
            delay(REPEAT_PERIOD_MS)
        }
    }
    val description = phrase(label)
    OutlinedButton(
        onClick = {
            if (!repeated) {
                step()
            }
            repeated = false
        },
        enabled = enabled,
        interactionSource = interactions,
        contentPadding = STEP_PADDING,
        modifier = Modifier.testTag(tag).semantics { contentDescription = description },
    ) {
        val color = LocalContentColor.current
        Canvas(Modifier.size(ICON)) {
            val line = 2.dp.toPx()
            drawLine(color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), line)
            if (plus) {
                drawLine(color, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), line)
            }
        }
    }
}

@Composable
private fun IconAction(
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

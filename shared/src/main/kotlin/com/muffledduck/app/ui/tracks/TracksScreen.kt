package com.muffledduck.app.ui.tracks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.muffledduck.app.edit.Viewport
import com.muffledduck.app.tracks.Clarity
import com.muffledduck.app.tracks.TICKS_PER_SECOND
import com.muffledduck.app.tracks.TimeLine
import com.muffledduck.app.tracks.TracksController
import com.muffledduck.app.tracks.TracksProblem
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.SystemBack
import com.muffledduck.app.ui.ToolContext
import com.muffledduck.app.ui.TunerColors
import com.muffledduck.app.ui.phrase
import com.muffledduck.app.ui.record.PlayButton
import com.muffledduck.app.ui.tuner.dimColor

private val EDGE = 16.dp

/** The least that one lane takes, and that the panel shows before it scrolls. */
private val ONE_ROW = 48.dp

/** What a lane is besides its name, and the height of that name at the text size. */
private val LANE_WITHOUT_NAME = 32.dp
private val NAME_LINE = 16.sp

/** In portrait, two and a half lanes at most. */
private val MOST_TRACKS = 120.dp

/** In landscape, of the height of the column. */
private const val TRACKS_SHARE = 0.4f

/** What the large view keeps in a low window: 120 dp of waveform, under its times. */
private val LEAST_LARGE = 140.dp

private val PANEL_WIDTH = 208.dp

/**
 * The window of the tracks (design 005): the bar, the second line, the tracks, the navigator, the large view, ▶ and the
 * panel, which is below in portrait and beside in [landscape]. The picker lies over it, and its questions above all. It
 * is shown while tracks are open or one is opening.
 */
@Composable
internal fun TracksScreen(context: ToolContext, landscape: Boolean) {
    val tracks = context.record.tracks
    val state by tracks.state.collectAsState()
    // Where the track that is being dragged is shown.
    var dragged by remember { mutableStateOf<Long?>(null) }
    // By how many semitones the notes under the finger are being dragged.
    var draggedBy by remember { mutableStateOf<Int?>(null) }
    // Worked out once, for the large view and for the panel.
    val bars = if (state.notesShown) rememberShownBars(state) else emptyList()
    val chosen = rememberChosenNotes(state, bars)
    var exportAsked by rememberSaveable(key = "tracks_export") { mutableStateOf(false) }
    var timeAsked by rememberSaveable(key = "tracks_time") { mutableStateOf<Int?>(null) }
    var keyAsked by rememberSaveable(key = "tracks_key") { mutableStateOf<Long?>(null) }
    val settings by context.settings.settings.collectAsState()
    // The dialog of the key closes with the controls it was asked from.
    if (!state.autotuneOpen) {
        LaunchedEffect(Unit) { keyAsked = null }
    }
    // As in ForgetDialogs, while the first recording is being opened.
    if (state.tracks.isEmpty()) {
        LaunchedEffect(Unit) {
            exportAsked = false
            timeAsked = null
        }
    }
    val picking = state.picked != null
    if (state.tracks.isNotEmpty() || state.opening) {
        // It closes the controls of the autotune first.
        SystemBack(if (state.autotuneOpen) tracks::closeAutotune else tracks::leave)
    }
    Box(Modifier.fillMaxSize().testTag("tracks")) {
        // Under the picker, the window is neither seen nor read.
        val window = if (picking) Modifier.fillMaxSize().clearAndSetSemantics {} else Modifier.fillMaxSize()
        Box(window) {
            val bar = @Composable { time: @Composable () -> Unit ->
                TopBar(context, state, time, onExport = { exportAsked = true })
            }
            val panel = @Composable {
                TrackPanel(
                    tracks, state, dragged, landscape, onTypeTime = { timeAsked = it }, a4Hz = settings.a4Hz,
                    // A number of its own: what one dialog saved is not shown by the next.
                    onKey = { keyAsked = System.nanoTime() },
                    chosen = chosen,
                )
            }
            if (state.tracks.isEmpty()) {
                Column(Modifier.fillMaxSize()) {
                    bar {}
                    SecondLine(state, chosen = chosen, draggedBy = { draggedBy })
                }
            } else if (landscape) {
                Column(Modifier.fillMaxSize()) {
                    bar { PlayAndTime(tracks, state) }
                    Row(Modifier.fillMaxWidth().weight(1f)) {
                        Shares(
                            Modifier.weight(1f),
                            most = { height -> (height * TRACKS_SHARE).toInt() },
                            top = { SecondLine(state, chosen = chosen, draggedBy = { draggedBy }) },
                            lanes = { Lanes(tracks, state) { dragged = it } },
                            navigator = { NavigatorRow(tracks, state) },
                            large = { LargeView(tracks, state, bars, onDragged = { draggedBy = it }) },
                            navigatorLast = true,
                        )
                        VerticalDivider()
                        Column(
                            Modifier.width(PANEL_WIDTH).verticalScroll(rememberScrollState()).testTag("tracks_scroll"),
                        ) {
                            panel()
                        }
                    }
                }
            } else {
                Shares(
                    Modifier.fillMaxSize(),
                    most = { _ -> MOST_TRACKS.roundToPx() },
                    top = {
                        Column {
                            bar {}
                            SecondLine(state, chosen = chosen, draggedBy = { draggedBy })
                        }
                    },
                    lanes = { Lanes(tracks, state) { dragged = it } },
                    navigator = { NavigatorRow(tracks, state) },
                    large = { LargeView(tracks, state, bars, onDragged = { draggedBy = it }) },
                    play = { PlayRow(tracks, state) },
                    panel = {
                        Column(Modifier.verticalScroll(rememberScrollState()).testTag("tracks_scroll")) { panel() }
                    },
                )
            }
        }
        if (picking) {
            TrackPicker(context)
        }
    }
    val asked = timeAsked
    if (asked != null) {
        TypedTimeDialog(tracks, state, asked, onDismiss = { timeAsked = null })
    }
    if (exportAsked && state.tracks.isNotEmpty()) {
        ExportDialog(context, state, onDismiss = { exportAsked = false })
    }
    val autotune = state.current?.autotune
    val keyRun = keyAsked
    if (keyRun != null && state.autotuneOpen && autotune != null) {
        KeyDialog(
            autotune.key, settings.a4Hz, settings.instrument,
            onOk = { tracks.setKey(it, settings.a4Hz) },
            onDismiss = { keyAsked = null },
            saveKey = "tracks_key_$keyRun",
        )
    }
    Questions(tracks, state)
}

/**
 * For where there are no tracks. They are not saved, unlike which dialog of the window was asked for: after Android
 * ended the app, that is taken from what was saved and forgotten, so that no dialog comes back with the next sound.
 */
@Composable
internal fun ForgetDialogs() {
    var exportAsked by rememberSaveable(key = "tracks_export") { mutableStateOf(false) }
    var timeAsked by rememberSaveable(key = "tracks_time") { mutableStateOf<Int?>(null) }
    var keyAsked by rememberSaveable(key = "tracks_key") { mutableStateOf<Long?>(null) }
    LaunchedEffect(Unit) {
        exportAsked = false
        timeAsked = null
        keyAsked = null
    }
}

/**
 * One below the other. The large view takes what the others leave; in a low window, first the tracks shrink to one lane,
 * then the panel gets less than it needs and scrolls. [most] is what the tracks take at most. The navigator is above
 * the large view, or under it with [navigatorLast].
 */
@Composable
private fun Shares(
    modifier: Modifier,
    most: androidx.compose.ui.unit.Density.(height: Int) -> Int,
    top: @Composable () -> Unit,
    lanes: @Composable () -> Unit,
    navigator: @Composable () -> Unit,
    large: @Composable () -> Unit,
    play: @Composable () -> Unit = {},
    panel: @Composable () -> Unit = {},
    navigatorLast: Boolean = false,
) {
    Layout(
        content = {
            for (slot in listOf(top, lanes, navigator, large, play, panel)) {
                Box { slot() }
            }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        fun upTo(tallest: Int) = Constraints(width, width, 0, maxOf(0, tallest))
        val above = measurables[0].measure(upTo(height))
        val between = measurables[2].measure(upTo(height))
        val under = measurables[4].measure(upTo(height))
        val rest = maxOf(0, height - above.height - between.height - under.height)
        val one = ONE_ROW.roundToPx()
        // A lane is its name above its shape: higher with large text.
        val lane = maxOf(one, LANE_WITHOUT_NAME.roundToPx() + NAME_LINE.roundToPx())
        val least = LEAST_LARGE.roundToPx()
        val below = measurables[5].measure(upTo(minOf(rest, maxOf(one, rest - least - lane))))
        val tallestTracks = maxOf(lane, minOf(most(height), rest - least - below.height))
        val list = measurables[1].measure(upTo(minOf(tallestTracks, rest - below.height)))
        val view = measurables[3].measure(
            Constraints.fixed(width, maxOf(0, rest - below.height - list.height)),
        )
        layout(width, height) {
            var y = 0
            val middle = if (navigatorLast) listOf(view, between) else listOf(between, view)
            for (part in listOf(above, list) + middle + listOf(under, below)) {
                part.place(0, y)
                y += part.height
            }
        }
    }
}

/** ←, then what [time] puts beside it, and at the end Add a track, Undo and Export: on two lines where one is short. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TopBar(context: ToolContext, state: TracksState, time: @Composable () -> Unit, onExport: () -> Unit) {
    val tracks = context.record.tracks
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val leaves = !state.blocked && !state.exporting && state.finding == null
        IconAction(phrase(Phrases.tracksClose), "tracks_back", leaves, tracks::leave) { color ->
            val line = 2.dp.toPx()
            val tip = Offset(0f, size.height / 2)
            drawLine(color, tip, Offset(size.width, size.height / 2), line)
            drawLine(color, tip, Offset(size.width / 2, 0f), line)
            drawLine(color, tip, Offset(size.width / 2, size.height), line)
        }
        time()
        if (state.tracks.isNotEmpty()) {
            FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                OutlinedButton(
                    onClick = {
                        context.record.importer.clearMessage()
                        tracks.openPicker()
                    },
                    enabled = state.canAdd,
                    contentPadding = NARROW_PADDING,
                    modifier = Modifier.testTag("tracks_add"),
                ) {
                    Text(phrase(Phrases.tracksAdd))
                }
                OutlinedButton(
                    onClick = tracks::undo,
                    enabled = state.canUndo,
                    contentPadding = NARROW_PADDING,
                    modifier = Modifier.testTag("tracks_undo"),
                ) {
                    Text(phrase(Phrases.editUndo))
                }
                Button(
                    onClick = onExport,
                    enabled = state.canExport,
                    contentPadding = NARROW_PADDING,
                    modifier = Modifier.testTag("tracks_export"),
                ) {
                    Text(phrase(if (state.exporting) Phrases.tracksExporting else Phrases.tracksExport))
                }
            }
        }
    }
}

/**
 * The first that applies: a take, opening, an error, finding the notes, no clear note, the chosen notes, exported, too
 * loud, the selection, few clear notes, the hint. What is about the notes is said only while the autotune is open.
 */
@Composable
private fun SecondLine(state: TracksState, chosen: ChosenNotes? = null, draggedBy: () -> Int? = { null }) {
    val problem = state.problem
    val exported = state.exportedAs
    val turnedDown = if (state.turnedDownDb > 0) phrase(Phrases.tracksTurnedDown, state.turnedDownDb) else null
    val selection = state.selection
    val track = state.current
    val finding = state.finding
    val clarity = state.clarity.takeIf { state.autotuneOpen }
    var color = MaterialTheme.colorScheme.onSurface
    val text = if (state.blocked) {
        phrase(Phrases.stopToEdit)
    } else if (state.opening) {
        phrase(Phrases.editorOpening)
    } else if (problem != null) {
        color = if (problem == TracksProblem.NotSaved) TunerColors.Off else MaterialTheme.colorScheme.error
        when (problem) {
            TracksProblem.CannotPlay -> phrase(Phrases.playbackFailed)
            TracksProblem.NotSaved -> phrase(Phrases.editorNotSaved)
            is TracksProblem.SoundGone -> phrase(Phrases.tracksSoundGone, problem.name)
        }
    } else if (state.cannotOpen.isNotEmpty()) {
        color = MaterialTheme.colorScheme.error
        phrase(Phrases.tracksCannotOpen, state.cannotOpen.joinToString(", "))
    } else if (finding != null) {
        phrase(Phrases.autotuneFinding, finding)
    } else if (clarity == Clarity.None) {
        phrase(Phrases.autotuneNoClearNote)
    } else if (chosen != null) {
        chosen.told(draggedBy() ?: 0)
    } else if (exported != null) {
        listOfNotNull(phrase(Phrases.tracksExportedAs, exported), turnedDown).joinToString(" ")
    } else if (turnedDown != null) {
        turnedDown
    } else if (selection != null && track != null) {
        val first = track.start + TimeLine.ticks(selection.first, track.sampleRate)
        val end = track.start + TimeLine.ticks(selection.end, track.sampleRate)
        phrase(Phrases.editorSelected, TimeLine.text(first), TimeLine.text(end))
    } else if (clarity == Clarity.Few) {
        phrase(Phrases.autotuneFewClearNotes)
    } else {
        color = dimColor()
        if (state.autotuneOpen && track?.autotune?.on != true) {
            phrase(Phrases.autotuneOffHint)
        } else if (state.notesShown) {
            phrase(Phrases.autotuneNotesHint)
        } else if (state.autotuneOpen) {
            phrase(Phrases.autotuneHint)
        } else {
            phrase(if (state.tracks.size > 1) Phrases.tracksHintSeveral else Phrases.tracksHintOne)
        }
    }
    Text(
        text,
        modifier = Modifier.fillMaxWidth().padding(start = EDGE, end = 8.dp, bottom = 4.dp).testTag("tracks_info"),
        // Without the spacing of the letters, the longest hint stays on one line of a 360 dp screen on the PC too.
        style = MaterialTheme.typography.bodyMedium.copy(letterSpacing = 0.sp),
        color = color,
    )
}

@Composable
private fun Lanes(tracks: TracksController, state: TracksState, onDragged: (Long?) -> Unit) {
    TrackLanes(state, tracks.cursor, tracks::choose, tracks::moveTo, { id, by -> tracks.nudge(id, by, false) }, onDragged)
}

@Composable
private fun LargeView(tracks: TracksController, state: TracksState, bars: List<ShownBar>, onDragged: (Int?) -> Unit) {
    // The state of the controller as it is: a drag gives up when a selection is not one of its own.
    if (state.notesShown) {
        TrackNotes(
            state, tracks.cursor, tracks::tap, tracks::select, tracks::removeSelection, tracks::show, tracks::moveNotes,
            onDragged, Modifier.fillMaxSize(), bars = bars,
        )
    } else {
        TrackWaveform(
            state, tracks.cursor, tracks::tap, tracks::select, tracks::removeSelection, tracks::show,
            Modifier.fillMaxSize(),
        )
    }
}

/** The navigator between the two zoom buttons, which go on while held. */
@Composable
private fun NavigatorRow(tracks: TracksController, state: TracksState) {
    val view = state.view
    val length = view.end - view.first
    // From the latest state: two steps may come before the screen is redrawn.
    fun zoom(factor: Double) {
        val now = tracks.state.value
        val at = tracks.cursor.value
        val anchor = if (at in now.view.first..now.view.end) at else (now.view.first + now.view.end) / 2
        tracks.show(Viewport.zoom(now.view, factor, anchor, now.whole, TICKS_PER_SECOND))
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        ZoomButton(Phrases.zoomOut, "zoom_out", plus = false, state.ready && length < state.whole) { zoom(0.5) }
        Box(Modifier.weight(1f)) {
            Navigator(state, tracks.cursor, tracks::show)
        }
        val shortest = minOf(TICKS_PER_SECOND.toLong(), state.whole)
        ZoomButton(Phrases.zoomIn, "zoom_in", plus = true, state.ready && length > shortest) { zoom(2.0) }
    }
}

/** ▶, and the cursor's time over the length of the sound. */
@Composable
private fun PlayAndTime(tracks: TracksController, state: TracksState) {
    val current = state.current ?: return
    val name = if (state.tracks.size == 1 || state.only) current.recording.name else phrase(Phrases.mixTitle)
    Row(verticalAlignment = Alignment.CenterVertically) {
        PlayButton(
            name,
            playing = state.playing,
            enabled = state.canPlay,
            onPlay = tracks::play,
            onPause = tracks::pause,
        )
        Time(tracks, state.tracks.maxOf { it.end })
    }
}

/** A composable of its own: the cursor changes 30 times a second. */
@Composable
private fun Time(tracks: TracksController, length: Long) {
    val cursor by tracks.cursor.collectAsState()
    Text(
        "${TimeLine.text(cursor)} / ${TimeLine.text(length)}",
        modifier = Modifier.testTag("tracks_time"),
        style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center,
    )
}

/** ▶, the time and, with several tracks, This track only. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayRow(tracks: TracksController, state: TracksState) {
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Box(Modifier.align(Alignment.CenterVertically)) { PlayAndTime(tracks, state) }
        if (state.tracks.size > 1) {
            Box(Modifier.align(Alignment.CenterVertically)) { OnlySwitch(tracks, state) }
        }
    }
}

/** Filled while on. */
@Composable
internal fun OnlySwitch(tracks: TracksController, state: TracksState) {
    Row(
        Modifier.toggleable(value = state.only, enabled = state.ready, role = Role.Switch, onValueChange = tracks::setOnly)
            .testTag("tracks_only"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // With large text in a narrow column, the words take two lines and the switch stays whole.
        Text(
            phrase(Phrases.tracksOnly),
            modifier = Modifier.weight(1f, fill = false),
            style = MaterialTheme.typography.bodyMedium,
        )
        Switch(checked = state.only, onCheckedChange = null, enabled = state.ready, modifier = Modifier.padding(vertical = 8.dp))
    }
}

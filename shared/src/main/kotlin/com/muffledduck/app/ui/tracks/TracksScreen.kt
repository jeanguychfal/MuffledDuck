package com.muffledduck.app.ui.tracks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.model.TimeLine
import com.muffledduck.app.tracks.Clarity
import com.muffledduck.app.tracks.RepeatState
import com.muffledduck.app.tracks.Tool
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksController
import com.muffledduck.app.tracks.TracksProblem
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.tracks.Viewport
import com.muffledduck.app.tracks.findingBeats
import com.muffledduck.app.tracks.heardLonger
import com.muffledduck.app.tracks.ticks
import com.muffledduck.app.tracks.ticksAt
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

/** Of a project's name, what "changes not saved" leaves beside it, at least: so many times the height of its letters. */
internal const val NAME_LEAST = 5

/**
 * The window of the tracks (design 005): the bar, the second line, the tracks, the navigator, the large view, ▶ and the
 * panel, which is below in portrait and beside in [landscape]. The picker lies over it, and its questions above all. It
 * is shown while tracks are open or one is opening.
 */
@Composable
internal fun TracksScreen(context: ToolContext, landscape: Boolean) {
    val tracks = context.tracks
    val controlled by tracks.state.collectAsState()
    // By how many dB the volume under the finger is being dragged; the window alone knows.
    var draggedDb by remember { mutableStateOf<Int?>(null) }
    // What is shown: the preview of that drag, over what the controller knows.
    val state = remember(controlled, draggedDb) { previewed(controlled, draggedDb?.let(tracks::previewVolume)) }
    // The mark that is being dragged, which the tracks and the large view show where the finger has it.
    var heldMark by remember { mutableStateOf<MarkMove?>(null) }
    val marked = remember(state, heldMark) { withHeld(state, heldMark) }
    // Where the track that is being dragged is shown.
    var dragged by remember { mutableStateOf<Long?>(null) }
    // By how many semitones the notes under the finger are being dragged.
    var draggedBy by remember { mutableStateOf<Int?>(null) }
    // Worked out once, for the large view and for the panel.
    val bars = if (state.notesShown) rememberShownBars(state) else emptyList()
    val chosen = rememberChosenNotes(state, bars)
    var exportAsked by rememberSaveable(key = "tracks_export") { mutableStateOf(false) }
    var timeAsked by rememberSaveable(key = "tracks_time") { mutableStateOf<Int?>(null) }
    var soundAsked by rememberSaveable(key = "tracks_sound") { mutableStateOf<Int?>(null) }
    var keyAsked by rememberSaveable(key = "tracks_key") { mutableStateOf<Long?>(null) }
    var everyAsked by rememberSaveable(key = "tracks_every") { mutableStateOf(false) }
    var tempoAsked by rememberSaveable(key = "tracks_tempo") { mutableStateOf(false) }
    // While − or + is held, the panel, the name and the second line are of the section where it began.
    val hold = remember(state.currentId) { Hold() }
    val told = hold.section?.let { state.copy(section = it) } ?: state
    val settings by context.settings.settings.collectAsState()
    // The dialog of the key closes with the controls it was asked from.
    if (state.tool != Tool.Autotune) {
        LaunchedEffect(Unit) { keyAsked = null }
    }
    // And that of One every with the Repeat tool.
    if (state.repeat == null) {
        LaunchedEffect(Unit) { everyAsked = false }
    }
    // And that of the tempo with the Tempo tool.
    if (state.tool != Tool.Tempo) {
        LaunchedEffect(Unit) { tempoAsked = false }
    }
    // As in ForgetDialogs, while the first recording is being opened.
    if (state.tracks.isEmpty()) {
        LaunchedEffect(Unit) {
            exportAsked = false
            timeAsked = null
            soundAsked = null
        }
    }
    // Where there are projects, a take closes the dialogs (006).
    if (state.blocked && state.hasProjects) {
        LaunchedEffect(Unit) { exportAsked = false }
    }
    val picking = state.picked != null
    if (state.tracks.isNotEmpty() || state.opening) {
        // It closes the open tool first.
        SystemBack(if (state.tool != null) tracks::closeTool else tracks::leave)
    }
    Box(Modifier.fillMaxSize().testTag("tracks")) {
        // Under the picker, the window is neither seen nor read.
        val window = if (picking) Modifier.fillMaxSize().clearAndSetSemantics {} else Modifier.fillMaxSize()
        Box(window) {
            val bar = @Composable { time: @Composable () -> Unit ->
                TopBar(
                    context, state, landscape, time,
                    onExport = { exportAsked = true },
                    onSaveSound = { soundAsked = state.currentId },
                )
            }
            val panel = @Composable {
                TrackPanel(
                    tracks, state, dragged, landscape, onTypeTime = { timeAsked = it }, a4Hz = settings.a4Hz,
                    // A number of its own: what one dialog saved is not shown by the next.
                    onKey = { keyAsked = System.nanoTime() },
                    chosen = chosen,
                    onTypeEvery = { everyAsked = true },
                    onTypeTempo = { tempoAsked = true },
                    hold = hold,
                )
            }
            if (state.tracks.isEmpty()) {
                Column(Modifier.fillMaxSize()) {
                    bar {}
                    SecondLine(told, chosen = chosen, draggedBy = { draggedBy })
                }
            } else if (landscape) {
                Column(Modifier.fillMaxSize()) {
                    bar { PlayAndTime(tracks, state) }
                    Row(Modifier.fillMaxWidth().weight(1f)) {
                        Shares(
                            Modifier.weight(1f),
                            most = { height -> (height * TRACKS_SHARE).toInt() },
                            top = { SecondLine(told, chosen = chosen, draggedBy = { draggedBy }) },
                            lanes = { Lanes(tracks, marked, controlled, heldMark?.ticks) { dragged = it } },
                            navigator = { NavigatorRow(tracks, state) },
                            large = {
                                LargeView(
                                    tracks, marked, controlled, bars,
                                    onDragged = { draggedBy = it }, onVolume = { draggedDb = it },
                                    held = heldMark?.ticks, onMarkDrag = { heldMark = it }, heldSection = hold.section,
                                )
                            },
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
                            SecondLine(told, chosen = chosen, draggedBy = { draggedBy })
                        }
                    },
                    lanes = { Lanes(tracks, marked, controlled, heldMark?.ticks) { dragged = it } },
                    navigator = { NavigatorRow(tracks, state) },
                    large = {
                        LargeView(
                            tracks, marked, controlled, bars,
                            onDragged = { draggedBy = it }, onVolume = { draggedDb = it },
                            held = heldMark?.ticks, onMarkDrag = { heldMark = it }, heldSection = hold.section,
                        )
                    },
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
    if (everyAsked && state.repeat != null) {
        TypedEveryDialog(tracks, state, onDismiss = { everyAsked = false })
    }
    if (tempoAsked && state.tool == Tool.Tempo) {
        TypedTempoDialog(tracks, state, onDismiss = { tempoAsked = false })
    }
    if (exportAsked && state.tracks.isNotEmpty()) {
        ExportDialog(context, state, onDismiss = { exportAsked = false })
    }
    val sound = soundAsked
    if (sound != null && state.tracks.isNotEmpty()) {
        SoundDialog(tracks, state, sound, onDismiss = { soundAsked = null })
    }
    val naming = state.naming
    if (naming != null) {
        NameDialog(tracks, state, naming)
    }
    val autotune = state.current?.autotune
    val keyRun = keyAsked
    if (keyRun != null && state.tool == Tool.Autotune && autotune != null) {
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
    var soundAsked by rememberSaveable(key = "tracks_sound") { mutableStateOf<Int?>(null) }
    var keyAsked by rememberSaveable(key = "tracks_key") { mutableStateOf<Long?>(null) }
    var everyAsked by rememberSaveable(key = "tracks_every") { mutableStateOf(false) }
    var tempoAsked by rememberSaveable(key = "tracks_tempo") { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        exportAsked = false
        timeAsked = null
        soundAsked = null
        keyAsked = null
        everyAsked = false
        tempoAsked = false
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

/**
 * ←, then what [time] puts beside it, and at the end Add a track, Undo and Export: on two lines where one is short.
 * Where there are projects, Save is in the place of Export, which is in the ⋮ after it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TopBar(
    context: ToolContext,
    state: TracksState,
    landscape: Boolean,
    time: @Composable () -> Unit,
    onExport: () -> Unit,
    onSaveSound: () -> Unit,
) {
    val tracks = context.tracks
    val projects = state.hasProjects
    val bar = Modifier.fillMaxWidth().padding(start = 4.dp, end = if (projects) 4.dp else 12.dp, top = 4.dp)
    val back = @Composable {
        val leaves = !state.blocked && !state.exporting && !state.saving &&
            (state.finding == null || state.searchingOpened)
        IconAction(phrase(Phrases.tracksClose), "tracks_back", leaves, tracks::leave) { color ->
            val line = 2.dp.toPx()
            val tip = Offset(0f, size.height / 2)
            drawLine(color, tip, Offset(size.width, size.height / 2), line)
            drawLine(color, tip, Offset(size.width / 2, 0f), line)
            drawLine(color, tip, Offset(size.width / 2, size.height), line)
        }
    }
    // With ⋮ after them, closer and narrower: at 360 dp they stay on one line, also while Save reads "Saving…".
    val between = if (projects) 4.dp else 8.dp
    val padding = if (projects) PaddingValues(horizontal = 8.dp) else NARROW_PADDING
    val buttons = @Composable { modifier: Modifier ->
        FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(between, Alignment.End)) {
            OutlinedButton(
                onClick = {
                    context.importer.clearMessage()
                    tracks.openPicker()
                },
                enabled = state.canAdd,
                contentPadding = padding,
                modifier = Modifier.testTag("tracks_add"),
            ) {
                Text(phrase(Phrases.tracksAdd))
            }
            OutlinedButton(
                onClick = tracks::undo,
                enabled = state.canUndo,
                contentPadding = padding,
                modifier = Modifier.testTag("tracks_undo"),
            ) {
                Text(phrase(Phrases.editUndo))
            }
            if (projects) {
                Button(
                    onClick = tracks::save,
                    enabled = state.canSave,
                    contentPadding = padding,
                    modifier = Modifier.testTag("tracks_save"),
                ) {
                    Text(phrase(if (state.saving) Phrases.saveWorking else Phrases.renameSave))
                }
            } else {
                Button(
                    onClick = onExport,
                    enabled = state.canExport,
                    contentPadding = padding,
                    modifier = Modifier.testTag("tracks_export"),
                ) {
                    Text(phrase(if (state.exporting) Phrases.tracksExporting else Phrases.tracksExport))
                }
            }
        }
    }
    val more = @Composable {
        if (projects && state.tracks.isNotEmpty()) {
            MoreMenu(state, onExport, onSaveSound, onSaveAs = tracks::saveAs)
        }
    }
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints {
        // With large text in a narrow window, there is too little room for the buttons beside the time: they go under
        // it, on the whole width. Without projects the bar is as it was.
        if (projects && landscape && maxWidth < 200.dp + 225.dp * fontScale) {
            Column(bar) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    back()
                    time()
                    Spacer(Modifier.weight(1f))
                    more()
                }
                if (state.tracks.isNotEmpty()) {
                    buttons(Modifier.fillMaxWidth())
                }
            }
        } else {
            Row(bar, verticalAlignment = Alignment.CenterVertically) {
                back()
                time()
                if (state.tracks.isNotEmpty()) {
                    buttons(Modifier.weight(1f))
                    more()
                }
            }
        }
    }
}

/**
 * The first that applies: a take, opening, how far a long save or an export is, an error, preparing the sound, finding
 * the notes or the beats, no clear note, saved, the chosen notes, exported, too loud, the text of the Tempo, the Volume or the
 * Repeat tool (for the Tempo: what Match did or the beats it found, before the length), the selection, few clear notes; then the project and whether it has
 * changes, or the hint. In a project without changes, the hint of the autotune takes the place of the project's name.
 * What is about the notes is said only while the autotune is open.
 */
@Composable
internal fun SecondLine(state: TracksState, chosen: ChosenNotes? = null, draggedBy: () -> Int? = { null }) {
    val problem = state.problem
    val exported = state.exportedAs
    val raised = if (state.raisedByDb > 0) phrase(Phrases.saveRaised, state.raisedByDb) else null
    val saved = state.savedAs?.let { listOfNotNull(phrase(Phrases.saveDone, it), raised).joinToString(" ") }
    val percent = state.savingPercent.takeIf { state.saving }
    val project = state.project
    val turnedDown = if (state.turnedDownDb > 0) phrase(Phrases.tracksTurnedDown, state.turnedDownDb) else null
    val selection = state.selection
    val track = state.current
    val finding = state.finding
    val repeat = state.repeat
    val volume = state.volume
    val preparing = state.preparing
    // What a tap on Match waits for, else what the lines wait for.
    val beats = state.match?.percent ?: state.findingBeats
    val clarity = state.clarity.takeIf { state.tool == Tool.Autotune }
    var color = MaterialTheme.colorScheme.onSurface
    // What Match says, the longest form first: only where it is its turn to speak.
    var forms = emptyList<String>()
    // What Even out says is never cut, however long.
    var whole = false
    val text = if (state.blocked) {
        phrase(Phrases.stopToEdit)
    } else if (state.opening) {
        phrase(Phrases.editorOpening)
    } else if (percent != null) {
        phrase(Phrases.saveWorkingPercent, percent)
    } else if (state.exporting && state.hasProjects) {
        // Export is in ⋮ there: no button of the bar can say it.
        phrase(Phrases.tracksExporting)
    } else if (problem != null) {
        color = if (problem == TracksProblem.NotSaved) TunerColors.Off else MaterialTheme.colorScheme.error
        val message = when (problem) {
            TracksProblem.CannotPlay -> phrase(Phrases.playbackFailed)
            TracksProblem.NotSaved -> phrase(Phrases.editorNotSaved)
            is TracksProblem.SoundGone -> phrase(Phrases.tracksSoundGone, problem.name)
            TracksProblem.TooLoud -> phrase(Phrases.soundTooLoud)
            is TracksProblem.ProjectNewer -> phrase(Phrases.projectNewer, problem.name)
        }
        // A save with a sound whose file is missing says both.
        listOfNotNull(saved.takeIf { problem is TracksProblem.SoundGone }, message).joinToString(" ")
    } else if (state.cannotOpen.isNotEmpty()) {
        color = MaterialTheme.colorScheme.error
        phrase(Phrases.tracksCannotOpen, state.cannotOpen.joinToString(", "))
    } else if (volume?.unreadable == true) {
        // Also once the error itself is cleared.
        color = MaterialTheme.colorScheme.error
        volumeText(state, volume)
    } else if (preparing != null) {
        phrase(Phrases.tempoPreparing, preparing)
    } else if (finding != null) {
        phrase(Phrases.autotuneFinding, finding)
    } else if (volume?.finding == true) {
        phrase(Phrases.volumeFinding)
    } else if (beats != null) {
        phrase(Phrases.matchFinding, beats)
    } else if (clarity == Clarity.None) {
        phrase(Phrases.autotuneNoClearNote)
    } else if (saved != null) {
        listOfNotNull(saved, turnedDown).joinToString(" ")
    } else if (chosen != null) {
        chosen.told(draggedBy() ?: 0)
    } else if (exported != null) {
        listOfNotNull(phrase(Phrases.tracksExportedAs, exported), turnedDown).joinToString(" ")
    } else if (turnedDown != null) {
        turnedDown
    } else if (volume != null) {
        volumeText(state, volume)
    } else if (state.tool == Tool.Tempo && track != null) {
        val even = evenForms(state)
        whole = even.isNotEmpty()
        forms = even.ifEmpty { matchForms(state, track) }
        forms.firstOrNull() ?: tempoText(track)
    } else if (repeat != null && track != null) {
        repeatText(state, repeat)
    } else if (selection != null && track != null) {
        val first = track.ticksAt(selection.first)
        val end = track.ticksAt(selection.end)
        phrase(Phrases.editorSelected, TimeLine.text(first), TimeLine.text(end))
    } else if (clarity == Clarity.Few) {
        phrase(Phrases.autotuneFewClearNotes)
    } else {
        // The hint of the autotune takes the place of the project's name, when there is nothing to save.
        val ofAutotune = if (state.tool == Tool.Autotune && track?.autotune?.on != true) {
            Phrases.autotuneOffHint
        } else {
            Phrases.autotuneNotesHint.takeIf { state.notesShown }
        }
        if (project != null && (state.unsaved || ofAutotune == null)) {
            ProjectLine(project, state.unsaved)
            return
        }
        color = dimColor()
        phrase(ofAutotune ?: if (state.tracks.size > 1) Phrases.tracksHintSeveral else Phrases.tracksHintOne)
    }
    // With the Tempo tool, it is what a change of the tempo does: it is read aloud.
    if (state.tool == Tool.Tempo) {
        val told = Modifier.testTag("tracks_info").semantics { liveRegion = LiveRegionMode.Polite }
        TempoLine(text, forms, color, secondLineStyle(), Modifier.secondLine(), told, whole)
    } else {
        Text(text, modifier = Modifier.secondLine().testTag("tracks_info"), style = secondLineStyle(), color = color)
    }
}

/** How many copies there are and how much longer they make the track, or that there is no room for one. */
private fun repeatText(state: TracksState, repeat: RepeatState): String {
    if (repeat.most == 0) {
        return phrase(Phrases.repeatNoRoom)
    }
    val more = TimeLine.text(state.heardLonger)
    return if (repeat.copies == 1) {
        phrase(Phrases.repeatOneMore, more)
    } else {
        phrase(Phrases.repeatMore, repeat.copies, more)
    }
}

/** How long the track has become; empty at the tempo of its recording, where there is nothing to say. */
internal fun tempoText(track: Track): String {
    if (track.tempo == SAME_TEMPO && track.sections.all { it.tempo == SAME_TEMPO }) {
        return ""
    }
    val recorded = track.copy(tempo = SAME_TEMPO, sections = emptyList(), evening = emptyList())
    return phrase(
        Phrases.tempoLong,
        TimeLine.text(track.end - track.start),
        TimeLine.text(recorded.end - recorded.start),
    )
}

private fun Modifier.secondLine(): Modifier =
    fillMaxWidth().padding(start = EDGE, end = 8.dp, bottom = 4.dp)

/** Without the spacing of the letters, the longest hint stays on one line of a 360 dp screen on the PC too. */
@Composable
private fun secondLineStyle(): TextStyle = MaterialTheme.typography.bodyMedium.copy(letterSpacing = 0.sp)

/**
 * The project, and whether it has changes. It is permanent, so it takes one line: a long name ends with an ellipsis,
 * and that there are changes stays whole. Only where that would leave less of the name than [NAME_LEAST] letters are
 * high, as with large text on a narrow screen, it goes under the name. The whole line is what is spoken.
 */
@Composable
private fun ProjectLine(name: String, unsaved: Boolean) {
    val style = secondLineStyle()
    val color = if (unsaved) MaterialTheme.colorScheme.onSurface else dimColor()
    val spoken = if (unsaved) phrase(Phrases.saveNotSaved, name) else name
    val changes = if (unsaved) phrase(Phrases.saveNotSaved, "") else null
    BoxWithConstraints(Modifier.secondLine()) {
        val measurer = rememberTextMeasurer()
        val beside = changes == null || with(LocalDensity.current) {
            val named = measurer.measure(name, style).size.width
            val least = (style.fontSize.toPx() * NAME_LEAST).toInt()
            measurer.measure(changes, style).size.width + minOf(named, least) <= constraints.maxWidth
        }
        val title = @Composable { modifier: Modifier ->
            Text(
                name,
                modifier = modifier.clearAndSetSemantics {
                    text = AnnotatedString(spoken)
                    testTag = "tracks_info"
                },
                style = style,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // It is read with the name.
        val silent = Modifier.clearAndSetSemantics { testTag = "tracks_info_changes" }
        if (beside) {
            Row {
                // Laid out after what follows it: it gets what that leaves.
                title(Modifier.weight(1f, fill = false))
                if (changes != null) {
                    Text(changes, modifier = silent, style = style, color = color, softWrap = false, maxLines = 1)
                }
            }
        } else {
            Column {
                title(Modifier)
                Text(changes.orEmpty().trim(), modifier = silent, style = style, color = color)
            }
        }
    }
}

@Composable
private fun Lanes(
    tracks: TracksController,
    state: TracksState,
    real: TracksState,
    held: Long?,
    onDragged: (Long?) -> Unit,
) {
    val colors = beatColors()
    val line = Modifier.drawWithContent {
        drawContent()
        held?.let { drawHeld(state.view, it, colors) }
    }
    Box(line, propagateMinConstraints = true) {
        TrackLanes(
            state, tracks.cursor, tracks::choose, tracks::moveTo, { id, by -> tracks.nudge(id, by, false) }, onDragged,
            settled = real.tracks,
        )
    }
}

@Composable
private fun LargeView(
    tracks: TracksController,
    state: TracksState,
    real: TracksState,
    bars: List<ShownBar>,
    onDragged: (Int?) -> Unit,
    onVolume: (Int?) -> Unit,
    held: Long?,
    onMarkDrag: (MarkMove?) -> Unit,
    heldSection: Int?,
) {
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
            onVolumeDrag = onVolume,
            onVolumeChange = tracks::changeVolume,
            real = real,
            onHoldView = tracks::holdView,
            held = held,
            onMarkDrag = onMarkDrag,
            onMoveMark = tracks::moveMark,
            heldSection = heldSection,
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

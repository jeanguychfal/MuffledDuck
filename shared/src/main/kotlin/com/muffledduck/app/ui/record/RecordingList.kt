package com.muffledduck.app.ui.record

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.muffledduck.app.projects.Place
import com.muffledduck.app.record.PlaybackState
import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.TakePhase
import com.muffledduck.app.ui.Phrase
import com.muffledduck.app.ui.Phrases
import com.muffledduck.app.ui.PlatformTexts
import com.muffledduck.app.ui.phrase
import com.muffledduck.app.ui.tuner.dimColor
import com.muffledduck.app.wiring.AppControllers

private const val BYTES_PER_MB = 1_000_000f
private const val DIMMED_ALPHA = 0.38f

/** What the menu of a row asks to confirm or to type. */
private enum class Asking { Rename, Delete }

/**
 * The recordings, newest first. Only the rows scroll: the title above and the uninstall warning below stay.
 * During a take the rows are dimmed and cannot be played. [oneLine]: the short rows of landscape.
 */
@Composable
fun RecordingList(
    controllers: AppControllers,
    texts: PlatformTexts,
    oneLine: Boolean,
    onEdit: (Recording) -> Unit,
    modifier: Modifier = Modifier,
) {
    val record = controllers.record
    val state by record.state.collectAsState()
    val recordings by record.recordings.collectAsState()
    val playback by record.playback.state.collectAsState()
    val idle = state.phase == TakePhase.Idle
    val listState = rememberLazyListState()
    ShowNewTake(recordings, listState)
    // Keys of their own, so that an open dialog survives a rotation that changes the layout.
    var asking by rememberSaveable(key = "recording_asking") { mutableStateOf<Asking?>(null) }
    var askingAbout by rememberSaveable(key = "recording_asking_about") { mutableStateOf<String?>(null) }
    Column(modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(phrase(Phrases.recordingsTitle), style = MaterialTheme.typography.titleSmall)
        if (state.phase == TakePhase.Recording || state.phase == TakePhase.Saving) {
            Text(phrase(Phrases.recordingsBlocked), style = MaterialTheme.typography.bodyMedium)
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("recording_list"), state = listState) {
            // Null until the folder has been read: nothing is known to be empty yet.
            val list = recordings ?: return@LazyColumn
            if (list.isEmpty()) {
                item {
                    Text(phrase(Phrases.recordingsEmpty), modifier = Modifier.padding(vertical = 16.dp))
                }
            }
            items(list, key = { it.name }) { recording ->
                RecordingRow(
                    recording,
                    open = playback.takeIf { it.recording?.file == recording.file },
                    enabled = idle,
                    controllers = controllers,
                    oneLine = oneLine,
                    share = texts.share,
                    onPlay = { record.playback.play(recording) },
                    onPause = { record.playback.pause() },
                    onSeek = { record.playback.seekTo(it) },
                    onEdit = { onEdit(recording) },
                    onRename = {
                        askingAbout = recording.name
                        asking = Asking.Rename
                    },
                    onShare = { record.sharer.share(recording) },
                    onDelete = {
                        askingAbout = recording.name
                        asking = Asking.Delete
                    },
                )
            }
        }
        Text(
            phrase(texts.recordingsKept),
            modifier = Modifier.padding(top = 4.dp).testTag("uninstall_warning"),
            style = MaterialTheme.typography.bodySmall,
            color = dimColor(),
        )
    }
    val chosen = recordings?.firstOrNull { it.name == askingAbout }
    if (chosen != null) {
        val close = { asking = null }
        when (asking) {
            Asking.Rename -> RenameDialog(
                chosen.name,
                others = recordings.orEmpty().filter { it.file != chosen.file }.map { it.name },
                onSave = {
                    record.rename(chosen, it)
                    close()
                },
                onDismiss = close,
            )
            Asking.Delete -> DeleteDialog(
                chosen.name,
                onDelete = {
                    record.delete(chosen)
                    close()
                },
                onDismiss = close,
            )
            null -> Unit
        }
    }
}

/**
 * Scrolls to the top when a new recording is first in the list: the list would otherwise keep its first visible row
 * in place, with the new one above it. A rename or a delete adds nothing, so it moves nothing. [top] is the item that
 * is put at the top: where other things are above the recordings, the list's first one is not theirs.
 */
@Composable
internal fun ShowNewTake(recordings: List<Recording>?, listState: LazyListState, top: Int = 0) {
    // Saved with the scroll position, so that a take saved while the screen is recreated is still seen as new.
    var count by rememberSaveable { mutableStateOf<Int?>(null) }
    var first by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(recordings) {
        if (recordings == null) {
            return@LaunchedEffect
        }
        val before = count
        val added = before != null && recordings.size > before && recordings.first().name != first
        count = recordings.size
        first = recordings.firstOrNull()?.name
        if (added) {
            listState.scrollToItem(top)
        }
    }
}

/** [open]: the playback, if it is of this recording. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecordingRow(
    recording: Recording,
    open: PlaybackState?,
    enabled: Boolean,
    controllers: AppControllers,
    oneLine: Boolean,
    share: Phrase,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onEdit: () -> Unit,
    onRename: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    val duration = recording.durationMs?.let { takeTime((it / 1000).toInt()) }
    val dim = if (enabled) Modifier else Modifier.alpha(DIMMED_ALPHA)
    val view = remember { BringIntoViewRequester() }
    // Only after a tap on play: a row that is merely scrolled into sight must not move the list.
    var asked by remember { mutableStateOf(false) }
    if (asked && open != null) {
        LaunchedEffect(Unit) {
            try {
                withFrameNanos {} // the slider has its place in the row from the next frame
                view.bringIntoView()
            } finally {
                asked = false // also when a finger cancels the scroll: the next tap on play asks again
            }
        }
    }
    Column(Modifier.fillMaxWidth().bringIntoViewRequester(view).testTag("recording_${recording.name}")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (oneLine) {
                Text(recording.name, modifier = dim.weight(1f))
                if (duration != null) {
                    Text(duration, modifier = dim.padding(start = 8.dp), style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                Column(dim.weight(1f).padding(vertical = 4.dp)) {
                    Text(recording.name)
                    val size = phrase(Phrases.recordingSize, recording.sizeBytes / BYTES_PER_MB)
                    Text(
                        if (duration != null) phrase(Phrases.recordingDetails, duration, size) else size,
                        style = MaterialTheme.typography.bodySmall,
                        color = dimColor(),
                    )
                }
            }
            PlayButton(
                recording.name,
                playing = open?.playing == true,
                enabled = enabled,
                onPlay = {
                    asked = true
                    onPlay()
                },
                onPause = onPause,
            )
            RowMenu(controllers, recording, enabled, share, onEdit, onRename, onShare, onDelete)
        }
        if (open != null) {
            if (open.failed) {
                Text(
                    phrase(Phrases.playbackFailed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            } else {
                PositionBar(open, onSeek)
            }
        }
    }
}

@Composable
internal fun PlayButton(name: String, playing: Boolean, enabled: Boolean, onPlay: () -> Unit, onPause: () -> Unit) {
    val label = phrase(if (playing) Phrases.pauseRecording else Phrases.playRecording, name)
    IconButton(onClick = if (playing) onPause else onPlay, enabled = enabled, modifier = Modifier.testTag("play_$name")) {
        val color = LocalContentColor.current
        Canvas(Modifier.size(16.dp).semantics { contentDescription = label }) {
            if (playing) {
                val bar = Size(size.width / 3f, size.height)
                drawRect(color, size = bar)
                drawRect(color, topLeft = Offset(size.width - bar.width, 0f), size = bar)
            } else {
                val triangle = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(size.width, size.height / 2f)
                    lineTo(0f, size.height)
                    close()
                }
                drawPath(triangle, color)
            }
        }
    }
}

/**
 * The ⋮ of a row: edit, rename, share, delete. A recording of the tracks or of the unsaved work keeps its
 * file: it cannot be renamed or deleted, and the menu says why.
 */
@Composable
private fun RowMenu(
    controllers: AppControllers,
    recording: Recording,
    enabled: Boolean,
    share: Phrase,
    onEdit: () -> Unit,
    onRename: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    val name = recording.name
    var open by remember { mutableStateOf(false) }
    Box {
        MenuButton(name, enabled, "menu_$name") { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            // Read here, so that the items follow an import or a save that starts or ends while the menu is open.
            val take by controllers.record.state.collectAsState()
            val importing by controllers.importer.state.collectAsState()
            val window by controllers.tracks.state.collectAsState()
            val used by controllers.tracks.used.collectAsState()
            val projects by controllers.projects.state.collectAsState()
            val needed = projects.waiting?.document?.sounds.orEmpty()
                .any { it.place == Place.Recordings && it.file == recording.file.name }
            val canEdit = remember(
                take.phase, importing.phase, window.exporting, window.saving, window.opening, window.busy, window.finding,
            ) {
                controllers.canEdit()
            }
            val free = recording.file !in used
            DropdownMenuItem(
                text = { Text(phrase(Phrases.recordingEdit)) },
                onClick = {
                    open = false
                    onEdit()
                },
                modifier = Modifier.testTag("menu_edit"),
                enabled = canEdit,
            )
            if (!free) {
                Text(
                    phrase(if (needed) Phrases.recordingNeeded else Phrases.openInEditTab),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp).testTag("menu_open_note"),
                    style = MaterialTheme.typography.labelMedium,
                    color = dimColor(),
                )
            }
            DropdownMenuItem(
                text = { Text(phrase(Phrases.recordingRename)) },
                onClick = {
                    open = false
                    onRename()
                },
                modifier = Modifier.testTag("menu_rename"),
                enabled = free,
            )
            DropdownMenuItem(
                text = { Text(phrase(share)) },
                onClick = {
                    open = false
                    onShare()
                },
                modifier = Modifier.testTag("menu_share"),
            )
            DropdownMenuItem(
                text = { Text(phrase(Phrases.recordingDelete)) },
                onClick = {
                    open = false
                    onDelete()
                },
                modifier = Modifier.testTag("menu_delete"),
                enabled = free,
            )
        }
    }
}

/** The ⋮ of the row [name]. */
@Composable
internal fun MenuButton(name: String, enabled: Boolean, tag: String, onClick: () -> Unit) {
    val label = phrase(Phrases.recordingMenu, name)
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.testTag(tag)) {
        val color = LocalContentColor.current
        Canvas(Modifier.size(16.dp).semantics { contentDescription = label }) {
            for (dot in 0..2) {
                drawCircle(color, radius = size.width / 9f, center = Offset(size.width / 2f, size.height * (1 + 3 * dot) / 8f))
            }
        }
    }
}

@Composable
private fun PositionBar(playback: PlaybackState, onSeek: (Long) -> Unit) {
    val label = phrase(Phrases.playbackPosition)
    // While a finger moves the slider, the updates of the position would pull the thumb away from it.
    var dragged by remember { mutableStateOf<Float?>(null) }
    val position = dragged ?: playback.positionMs.toFloat()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            takeTime((position / 1000).toInt()),
            modifier = Modifier.testTag("playback_time"),
            style = MaterialTheme.typography.bodySmall,
        )
        Slider(
            value = position,
            onValueChange = {
                dragged = it
                onSeek(it.toLong())
            },
            onValueChangeFinished = { dragged = null },
            // The length is not known yet while a damaged file is being opened.
            valueRange = 0f..playback.durationMs.coerceAtLeast(1).toFloat(),
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp).semantics { contentDescription = label }.testTag("playback_slider"),
        )
        Text(
            takeTime((playback.durationMs / 1000).toInt()),
            modifier = Modifier.testTag("playback_total"),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

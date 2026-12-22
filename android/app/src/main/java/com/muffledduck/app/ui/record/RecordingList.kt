package com.muffledduck.app.ui.record

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.muffledduck.app.R
import com.muffledduck.app.record.PlaybackState
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.TakePhase
import com.muffledduck.app.ui.tuner.dimColor

private const val BYTES_PER_MB = 1_000_000f
private const val DIMMED_ALPHA = 0.38f

/**
 * The recordings, newest first. Only the rows scroll: the title above and the uninstall warning below stay.
 * During a take the rows are dimmed and cannot be played. [oneLine]: the short rows of landscape.
 */
@Composable
fun RecordingList(record: RecordController, oneLine: Boolean, modifier: Modifier = Modifier) {
    val state by record.state.collectAsState()
    val recordings by record.recordings.collectAsState()
    val playback by record.playback.state.collectAsState()
    val idle = state.phase == TakePhase.Idle
    val listState = rememberLazyListState()
    ShowNewTake(recordings, listState)
    Column(modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(stringResource(R.string.recordings_title), style = MaterialTheme.typography.titleSmall)
        if (state.phase == TakePhase.Recording || state.phase == TakePhase.Saving) {
            Text(stringResource(R.string.recordings_blocked), style = MaterialTheme.typography.bodyMedium)
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("recording_list"), state = listState) {
            // Null until the folder has been read: nothing is known to be empty yet.
            val list = recordings ?: return@LazyColumn
            if (list.isEmpty()) {
                item {
                    Text(stringResource(R.string.recordings_empty), modifier = Modifier.padding(vertical = 16.dp))
                }
            }
            items(list, key = { it.name }) { recording ->
                RecordingRow(
                    recording,
                    open = playback.takeIf { it.recording?.file == recording.file },
                    enabled = idle,
                    oneLine = oneLine,
                    onPlay = { record.playback.play(recording) },
                    onPause = { record.playback.pause() },
                    onSeek = { record.playback.seekTo(it) },
                )
            }
        }
        Text(
            stringResource(R.string.recordings_uninstall),
            modifier = Modifier.padding(top = 4.dp).testTag("uninstall_warning"),
            style = MaterialTheme.typography.bodySmall,
            color = dimColor(),
        )
    }
}

/**
 * Scrolls to the top when a new recording is first in the list: the list would otherwise keep its first visible row
 * in place, with the new one above it. A rename or a delete adds nothing, so it moves nothing.
 */
@Composable
private fun ShowNewTake(recordings: List<Recording>?, listState: LazyListState) {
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
            listState.scrollToItem(0)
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
    oneLine: Boolean,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onSeek: (Long) -> Unit,
) {
    val duration = recording.durationMs?.let { takeTime((it / 1000).toInt()) }
    val dim = if (enabled) Modifier else Modifier.alpha(DIMMED_ALPHA)
    val view = remember { BringIntoViewRequester() }
    // Only after a tap on play: a row that is merely scrolled into sight must not move the list.
    var asked by remember { mutableStateOf(false) }
    if (asked && open != null) {
        LaunchedEffect(Unit) {
            withFrameNanos {} // the slider has its place in the row from the next frame
            view.bringIntoView()
            asked = false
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
                    val size = stringResource(R.string.recording_size, recording.sizeBytes / BYTES_PER_MB)
                    Text(
                        if (duration != null) stringResource(R.string.recording_details, duration, size) else size,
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
        }
        if (open != null) {
            if (open.failed) {
                Text(
                    stringResource(R.string.playback_failed),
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
private fun PlayButton(name: String, playing: Boolean, enabled: Boolean, onPlay: () -> Unit, onPause: () -> Unit) {
    val label = stringResource(if (playing) R.string.pause_recording else R.string.play_recording, name)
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

@Composable
private fun PositionBar(playback: PlaybackState, onSeek: (Long) -> Unit) {
    val label = stringResource(R.string.playback_position)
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

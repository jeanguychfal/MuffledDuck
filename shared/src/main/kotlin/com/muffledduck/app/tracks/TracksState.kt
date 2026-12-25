package com.muffledduck.app.tracks

import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.record.Recording
import java.io.File

const val MAX_TRACKS = 8

sealed interface TracksProblem {
    data object CannotPlay : TracksProblem

    data object NotSaved : TracksProblem

    data class SoundGone(val name: String) : TracksProblem
}

sealed interface Question {
    data object Leave : Question

    data class OpenAnother(val recording: Recording, val canAdd: Boolean) : Question
}

enum class Answer { Add, Close, Cancel }

/** Everything the window shows, but the cursor. */
data class TracksState(
    val tracks: List<Track> = emptyList(),
    val currentId: Int? = null,
    /** The peaks of each track shown. */
    val shapes: Map<Int, FloatArray> = emptyMap(),
    /** Frames of the current track's edited sound. */
    val selection: FrameRange? = null,
    /** The visible part, in ticks. */
    val view: FrameRange = FrameRange(0, 0),
    /** "This track only". */
    val only: Boolean = false,
    /** From the tap on play, the preparation of the sound included. */
    val playing: Boolean = false,
    val opening: Boolean = false,
    /** An edit, an undo or an addition is being worked out. */
    val busy: Boolean = false,
    val exporting: Boolean = false,
    /** A take runs. */
    val blocked: Boolean = false,
    val undoable: Boolean = false,
    /** The recordings ticked in the picker; null: the picker is closed. */
    val picked: List<Recording>? = null,
    val question: Question? = null,
    val problem: TracksProblem? = null,
    /** The names of the recordings that could not be opened. */
    val cannotOpen: List<String> = emptyList(),
    val exportedAs: String? = null,
    /** Rounded up; 0: not turned down. */
    val turnedDownDb: Int = 0,
    /** The notes found, of each recording searched. */
    val pitchMaps: Map<File, PitchMap> = emptyMap(),
    val autotuneOpen: Boolean = false,
    /** The notes are being searched: how far, in percent; null: they are not. */
    val finding: Int? = null,
) {
    val current: Track? get() = tracks.firstOrNull { it.id == currentId }

    /** The whole time line, in ticks. */
    val whole: Long get() = Placing.whole(tracks)

    /** Of the recording of the current track; null: not searched. */
    val clarity: Clarity? get() = current?.let { pitchMaps.of(it)?.clarity }

    val ready: Boolean
        get() = tracks.isNotEmpty() && !blocked && !opening && !exporting && !busy && finding == null &&
            question == null

    val canTrim: Boolean
        get() = canFade && selection != FrameRange(0, current?.numFrames ?: 0)

    val canCut: Boolean
        get() {
            val track = current ?: return false
            val part = selection ?: return false
            return ready && track.numFrames - (part.end - part.first) >= track.minFrames
        }

    val canFade: Boolean get() = ready && current != null && selection != null

    val canUndo: Boolean get() = ready && undoable

    val canPlay: Boolean
        get() {
            val track = current ?: return false
            return ready && programOf(tracks, track, only, selection) != null
        }

    val canExport: Boolean get() = ready && tracks.any { !it.muted }

    val canAdd: Boolean get() = ready && tracks.size < MAX_TRACKS

    /** The large view shows the notes of the current track. */
    val notesShown: Boolean
        get() {
            val track = current ?: return false
            return autotuneOpen && track.autotune != null && pitchMaps.of(track)?.notes?.isNotEmpty() == true
        }

    /** The notes shown can be moved: the switch is on. */
    val notesCanChange: Boolean get() = notesShown && current?.autotune?.on == true && ready
}

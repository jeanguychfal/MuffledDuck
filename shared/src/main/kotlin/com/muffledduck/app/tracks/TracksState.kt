package com.muffledduck.app.tracks

import com.muffledduck.app.model.Autotune
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.MAX_EDITS
import com.muffledduck.app.model.MAX_GAINS
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.model.TimeLine
import com.muffledduck.app.record.Recording
import java.io.File

const val MAX_TRACKS = 8

sealed interface TracksProblem {
    data object CannotPlay : TracksProblem

    data object NotSaved : TracksProblem

    data class SoundGone(val name: String) : TracksProblem

    /** A sound that would change if it were written in a project. */
    data object TooLoud : TracksProblem

    /** The project [name] is of a newer version of the app. */
    data class ProjectNewer(val name: String) : TracksProblem
}

/** What comes once the window is closed. */
sealed interface Target {
    data object Close : Target

    data class Sound(val recording: Recording) : Target

    data class Project(val name: String) : Target
}

sealed interface Question {
    /** Something would be lost. [project]: that of the window, null before its first save. */
    data class Leave(val project: String? = null, val then: Target = Target.Close) : Question

    data class OpenAnother(val recording: Recording, val canAdd: Boolean) : Question

    /** Unsaved work is waiting: [name] is not opened before an answer. [then] opens it, after [Answer.Discard]. */
    data class WorkWaits(val name: String, val then: Target) : Question

    /** The project file of [name] cannot be read. Asked with no window open. */
    data class Damaged(val name: String) : Question
}

/** [Close]: "Close them", and where there are no projects the only way to close. */
enum class Answer { Add, Close, Cancel, Save, DontSave, Continue, Discard, OpenSounds }

/**
 * The dialog of the first save and of Save as. [soundCount] sounds of [bytes] would be copied. [then]: what was asked
 * before the save. [taken]: the names that no new project can have.
 */
data class Naming(
    val proposed: String,
    val soundCount: Int,
    val bytes: Long,
    val then: Target?,
    val taken: List<String> = emptyList(),
)

/**
 * What the last **Even out** of the track [id] says (ADR 0022), until something else is done. [at] is a time of the
 * time line.
 */
sealed interface EvenSaid {
    val id: Int

    /** Evened, with a part that is [percent] longer or shorter than the rest, more than 10. */
    data class LargeChange(override val id: Int, val at: Long, val percent: Int) : EvenSaid

    /** Nothing is changed: a part would leave 70 to 150% of the recording. */
    data class OutOfRange(override val id: Int, val at: Long) : EvenSaid

    /** Nothing is changed: the track would end after 31 minutes. */
    data class NoRoom(override val id: Int) : EvenSaid
}

/** What is open under the large view, one at a time (ADR 0016). */
enum class Tool { Autotune, Repeat, Volume, Tempo }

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
    /** The sound is waited for since more than 1 s: how far its preparation is, in percent; null: it is not. */
    val preparing: Int? = null,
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
    /** With [savedAs]: by how many dB *Save this sound* raised the level, to write its sound turned down; 0: not. */
    val raisedByDb: Int = 0,
    /** False: there is no folder of projects, and nothing is saved. */
    val hasProjects: Boolean = false,
    /** The project of the window; null before the first save. */
    val project: String? = null,
    /** The project's sounds, used or not. */
    val projectSounds: List<Recording> = emptyList(),
    /** Save would write other tracks than those of the last save. */
    val unsaved: Boolean = false,
    val saving: Boolean = false,
    /** Of a long save; null: not shown. */
    val savingPercent: Int? = null,
    /** The project of the last save, until something else is done. */
    val savedAs: String? = null,
    /** The dialog of the name is open. */
    val naming: Naming? = null,
    /**
     * Of a window without a project whose [projectSounds] are all in one project's folder, as those of a damaged one:
     * its name, for the heading of the picker.
     */
    val soundsFrom: String? = null,
    /** The notes found, of each recording searched. */
    val pitchMaps: Map<File, PitchMap> = emptyMap(),
    /** Null: none is open. */
    val tool: Tool? = null,
    /** Of the Repeat tool; null while it is not open. */
    val repeat: RepeatState? = null,
    /** Of the Volume tool; null while it is not open. */
    val volume: VolumeState? = null,
    /** The sounds of a project that could not be opened: they are never opened. */
    val unopened: Set<File> = emptySet(),
    /** The notes are being searched: how far, in percent; null: they are not. */
    val finding: Int? = null,
    /** The search is that of a window just opened, which can be left: no step waits for it. */
    val searchingOpened: Boolean = false,
    /** Of **Match**; null until the Tempo tool is first opened. */
    val match: MatchState? = null,
    /**
     * The tracks whose tempo the user was the last to change: Match leaves them alone, but for the current one. Not
     * saved: a project opens with every tempo other than 100% (ADR 0019).
     */
    val byHand: Set<Int> = emptySet(),
    val evenSaid: EvenSaid? = null,
    /**
     * The section of the current track that the cursor is in (ADR 0023), 0 without a split: its BPM, lines and marks
     * are those shown, and what the BPM sets. It follows the cursor.
     */
    val section: Int = 0,
    /** The sections whose tempo the user set with the BPM in this window, beside [byHand]. Not saved. */
    val sectionsByHand: Set<PartId> = emptySet(),
) {
    val current: Track? get() = tracks.firstOrNull { it.id == currentId }

    /** The whole time line, in ticks. */
    val whole: Long get() = Placing.whole(tracks)

    /** Of the recording of the current track; null: not searched. */
    val clarity: Clarity? get() = current?.let { pitchMaps.of(it)?.clarity }

    val ready: Boolean
        get() = tracks.isNotEmpty() && !blocked && !opening && !exporting && !saving && !busy && finding == null &&
            question == null && naming == null && volume?.finding != true && match?.percent == null

    val canTrim: Boolean
        get() = canFade && selection != FrameRange(0, current?.numFrames ?: 0)

    val canCut: Boolean
        get() {
            val track = current ?: return false
            val part = selection ?: return false
            return ready && track.numFrames - (part.end - part.first) >= track.minFrames
        }

    val canFade: Boolean get() = ready && current != null && selection != null

    /** The Repeat tool can be opened: on the selection, or without one on the whole sound of the current track. */
    val canRepeat: Boolean
        get() {
            val track = current ?: return false
            val length = selection?.let { it.end - it.first } ?: track.numFrames
            return ready && tool != Tool.Repeat && track.edits.size < MAX_EDITS && length >= track.minFrames &&
                track.id in shapes && track.recording.file !in unopened
        }

    /** The Tempo tool can be opened on the current track. */
    val canTempo: Boolean get() = ready && current != null && tool != Tool.Tempo

    /** The Volume tool can be opened on the current track. */
    val canVolume: Boolean
        get() {
            val track = current ?: return false
            return ready && tool != Tool.Volume && volumeFits(track) && track.id in shapes &&
                track.recording.file !in unopened
        }

    /** Minus, plus and a drag change the selection. */
    val canChangeVolume: Boolean
        get() {
            val track = current ?: return false
            // A change made since the part was selected is replaced: it takes no more room.
            val tool = volume ?: return false
            return ready && selection != null && !tool.unreadable && (tool.changedBy != 0 || volumeFits(track))
        }

    val canEvenOut: Boolean
        get() {
            val track = current ?: return false
            return ready && selection != null && volume?.shared != null && volumeFits(track)
        }

    val canEvenOutAll: Boolean
        get() {
            val track = current ?: return false
            return ready && (volume?.sounds?.size ?: 0) >= 2 && volumeFits(track)
        }

    /** The list of [track] takes one more edit, with a gain. */
    private fun volumeFits(track: Track): Boolean =
        track.edits.size < MAX_EDITS && track.edits.sumOf { it.gains.size } < MAX_GAINS

    /** An open Repeat tool can always be closed by it, even with no step to take back. */
    val canUndo: Boolean get() = ready && (undoable || tool == Tool.Repeat)

    val canPlay: Boolean
        get() {
            val track = current ?: return false
            return ready && programOf(tracks, track, only, selection) != null
        }

    val canExport: Boolean get() = ready && tracks.any { !it.muted }

    val canAdd: Boolean get() = ready && tracks.size < MAX_TRACKS

    /** In a project, only with something to save. */
    val canSave: Boolean get() = ready && hasProjects && picked == null && (project == null || unsaved)

    val canSaveAs: Boolean get() = ready && project != null && picked == null

    /**
     * *Save this sound*: the window has a project, and the current track has edits, a tempo, an evening or an autotune
     * that changes its sound. Not with an autotune that is on and whose notes are not found: the sound would be written
     * without it.
     */
    val canSaveSound: Boolean
        get() {
            val track = current ?: return false
            val map = pitchMaps.of(track)
            val heardAsRecorded = track.edits.isEmpty() && track.tempo == SAME_TEMPO && track.speedMap.nodes.isEmpty()
            return ready && project != null && picked == null && !(track.autotune?.on == true && map == null) &&
                (!heardAsRecorded || NoteRules.tuning(track.autotune, map) != null)
        }

    /**
     * The current track is heard for more than 31 minutes, the most that a sound of a project has: *Save this sound*
     * says so and writes nothing. A **Cut** can get one there: the silence between two copies has the tempo of the
     * section before it, which a cut can make a slower one.
     */
    val soundTooLong: Boolean
        get() {
            val track = current ?: return false
            return track.heardFrames > TimeLine.frames(TimeLine.LONGEST, track.sampleRate)
        }

    /** The current track is evened: **As played** takes that back. */
    val evened: Boolean get() = current?.evening?.isNotEmpty() == true

    /** The marks are not those that the current track was evened on: "Marks changed. Even out again?". */
    val marksChanged: Boolean
        get() {
            val track = current ?: return false
            return evened && track.evening.map { it.frame } != track.marks
        }

    /** **Even out** can be tapped: with the Tempo tool, and three marks in the sound. */
    val canEvenBeats: Boolean
        get() {
            val track = current ?: return false
            // Not by section yet (ADR 0023, until 9b).
            return tool == Tool.Tempo && ready && track.recording.file !in unopened && track.sections.isEmpty() &&
                match?.marked?.containsKey(PartId(track.id)) == true && keptMarks(track.markSeconds()) >= 3
        }

    /** **As played** can be tapped. */
    val canPlayAsPlayed: Boolean get() = tool == Tool.Tempo && ready && evened

    /** Another track uses the sound of the current one: it cannot be replaced. */
    val soundShared: Boolean
        get() {
            val file = current?.recording?.file ?: return false
            return tracks.count { it.recording.file == file } > 1
        }

    /** The large view shows the notes of the current track. */
    val notesShown: Boolean
        get() {
            val track = current ?: return false
            return tool == Tool.Autotune && track.autotune != null && pitchMaps.of(track)?.notes?.isNotEmpty() == true
        }

    /** The notes shown can be moved: the switch is on. */
    val notesCanChange: Boolean get() = notesShown && current?.autotune?.on == true && ready
}

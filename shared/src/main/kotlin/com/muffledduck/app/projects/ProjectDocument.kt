package com.muffledduck.app.projects

import com.muffledduck.app.model.Autotune
import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.SAME_TEMPO

// What a project file and the safety copy hold (ADR 0015). Plain data.

/** Where the file of a sound is. [Own], the project's folder, is in a project file only. */
sealed interface Place {
    data object Own : Place
    data object Recordings : Place
    data class Project(val name: String) : Place
}

/**
 * [name] is shown; [file] is a name in the folder of [place]. [made] is the file as the app made it, in a project file:
 * null if the app never made it, and always in a safety copy.
 */
data class SoundRef(val name: String, val file: String, val place: Place = Place.Own, val made: OwnedFile? = null)

/** A point of an evened track as saved: see `EvenPoint` of the tracks, which this package cannot use (ADR 0021). */
data class SavedPoint(val frame: Long, val evened: Long)

/** A later section of a track as saved: see `Section` of the tracks. [tempo] is in hundredths of a percent. */
data class SavedSection(val start: Long, val tempo: Int)

/**
 * A track as saved. [sound] is an index into [ProjectDocument.sounds], from 0. [sampleRate] and [recordedFrames] are
 * of the sound's file, unedited. [scale] is what the waveform is drawn times, in thousandths. [start] is in ticks.
 */
data class SavedTrack(
    val sound: Int,
    val sampleRate: Int,
    val recordedFrames: Long,
    val scale: Int,
    val edits: List<Edit>,
    val start: Long,
    val levelDb: Int,
    val muted: Boolean,
    /** Null: the track never had one. */
    val autotune: Autotune? = null,
    /** In hundredths of a percent. */
    val tempo: Int = SAME_TEMPO,
    /** The beats marked by hand: frames of the recording, in order (ADR 0022). */
    val marks: List<Long> = emptyList(),
    /** Empty: not evened. In order of the recording. */
    val evening: List<SavedPoint> = emptyList(),
    /** As the user counts its beats, from -3 to 3; null: not chosen. */
    val count: Int? = null,
    /** The sections after the first one, whose tempo is [tempo], in order of their starts (ADR 0023). */
    val sections: List<SavedSection> = emptyList(),
)

/** A file that the app made, with what it was: only then may it be deleted. */
data class OwnedFile(val file: String, val bytes: Long, val modifiedMs: Long)

/**
 * [work] and [revision] say which window saved it, and how many changes it had. [leftovers] are files that the project
 * made and no longer uses. [project] is in the safety copy only.
 */
data class ProjectDocument(
    val work: String,
    val revision: Long,
    val savedAtMs: Long,
    val sounds: List<SoundRef>,
    val tracks: List<SavedTrack>,
    val leftovers: List<OwnedFile> = emptyList(),
    val project: String? = null,
) {
    /** The projects that the document names: those of its sounds and its own. */
    internal fun namedProjects(): List<String> =
        sounds.mapNotNull { (it.place as? Place.Project)?.name } + listOfNotNull(project)
}

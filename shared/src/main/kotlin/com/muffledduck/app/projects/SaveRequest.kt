package com.muffledduck.app.projects

import com.muffledduck.app.record.Recording
import java.io.File

// What a save is asked to do, and what it answers (ADR 0015).

/** A sound of the project to save. [recording] is what the track has now. */
class ProjectSound(val recording: Recording, val make: Make)

/** How the project gets the file of a sound. */
sealed interface Make {
    /** It is in the project already. */
    data object Keep : Make

    /** A copy of the recording's file. */
    data object Copy : Make

    /** [to] writes it, of about [bytes], into the file it is given. */
    class Write(val bytes: Long, val to: (File) -> Made) : Make
}

enum class Made { Done, SoundGone, NotWritten, TooLoud }

/**
 * [isNew]: refused if the name was taken meanwhile. [document] gets the sounds in the order of [sounds], with their
 * final names.
 */
class SaveRequest(
    val name: String,
    val isNew: Boolean,
    val sounds: List<ProjectSound>,
    /**
     * Of a save into a project that is there: the time of its last save as the window has it, by which the project is
     * known. With another one in the file nothing is written. Null: not asked.
     */
    val savedAtMs: Long? = null,
    val document: (List<SoundRef>) -> ProjectDocument,
)

sealed interface SaveOutcome {
    /**
     * [sounds] are those of [SaveRequest.sounds], now in the project. [missing] are the names of those not there.
     * [savedAtMs]: the time that the project file has now.
     */
    class Saved(val sounds: List<Recording>, val missing: List<String>, val savedAtMs: Long) : SaveOutcome
    class SoundGone(val name: String) : SaveOutcome
    data object TooLoud : SaveOutcome
    data object NotSaved : SaveOutcome
}

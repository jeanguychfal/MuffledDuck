package com.muffledduck.app.tracks

/** A major or natural minor key, in concert pitch. [tonic] is 0 for C to 11 for B. */
data class MusicalKey(val tonic: Int, val minor: Boolean)

/** The corrections by hand that one autotune can hold: more would pass the size of a project file (ADR 0015). */
internal const val MAX_FIXES = 16_000

/** A note placed by hand on [midi], or left as played (null). [frame] is of the recording, within the note. */
data class NoteFix(val frame: Long, val midi: Int?)

/**
 * The autotune of a track, as project files will save it. No [key]: all 12 notes. [strength] is 0 to 100, [a4Hz] the
 * tuning the notes go to.
 */
data class Autotune(
    val on: Boolean = true,
    val key: MusicalKey? = null,
    val strength: Int = 50,
    val a4Hz: Float = 440f,
    val fixes: List<NoteFix> = emptyList(),
)

/**
 * A note of a recording: its marks from [firstMark] to [endMark], without it. [midi] is the pitch played, for
 * A4 = 440 Hz. [joined]: it goes on from the note before, without a break.
 */
data class FoundNote(val firstMark: Int, val endMark: Int, val midi: Double, val joined: Boolean)

/** How much of a recording has a clear note. */
enum class Clarity { None, Few, Good }

/** What was found in a recording, as tune::PitchMap. Never changed. Two are equal only if they are the same object. */
class PitchMap(
    val sampleRate: Int,
    val recordedFrames: Long,
    val marks: DoubleArray,
    val pitches: FloatArray,
    val notes: List<FoundNote>,
    val clearSeconds: Double,
    val soundSeconds: Double,
) {
    val clarity: Clarity
        get() = when {
            notes.isEmpty() -> Clarity.None
            clearSeconds < 0.5 * soundSeconds -> Clarity.Few
            else -> Clarity.Good
        }
}

/** How a note is moved: by [semitones], with [flatten] (0 to 1) of what is inside it made flat. */
data class NoteMove(val semitones: Float, val flatten: Float)

/** What the mixer needs of an autotune: one of the [moves] for each note of the [map]. */
data class Tuning(val map: PitchMap, val moves: List<NoteMove>)

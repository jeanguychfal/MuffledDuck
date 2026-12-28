package com.muffledduck.app.tracks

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

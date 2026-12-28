package com.muffledduck.app.model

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

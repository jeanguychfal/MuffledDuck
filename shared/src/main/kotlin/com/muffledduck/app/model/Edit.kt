package com.muffledduck.app.model

/** The limits of the edits of a track. */
const val MAX_EDITS = 1000
/** For one track, all its edits together. */
const val MAX_GAINS = 8000
const val MAX_COPIES = 99

/** The tempo of a track, in hundredths of a percent (ADR 0018): that of the recording, and the limits. */
const val SAME_TEMPO = 10_000
const val SLOWEST_TEMPO = 7_000
const val FASTEST_TEMPO = 15_000

/** A change of volume of [range], in hundredths of dB. */
data class Gain(val range: FrameRange, val centibels: Int)

/**
 * An edit of a track. [range] is in frames of the sound that the edits before it leave. A Repeat puts [copies] of it
 * after it, [every] frames from the start of one to that of the next: at least the length of [range], and what is
 * more is silence. A Volume changes the ranges of [gains], which are in order; its [range] is from the first of them
 * to the end of the last.
 */
data class Edit(
    val kind: EditKind,
    val range: FrameRange,
    val copies: Int = 0,
    val every: Long = 0,
    val gains: List<Gain> = emptyList(),
)

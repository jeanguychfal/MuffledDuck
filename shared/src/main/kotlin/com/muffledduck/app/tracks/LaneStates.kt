package com.muffledduck.app.tracks

/**
 * What the lane of a track says next to the leader (ADR 0024). It tells how the track is heard now, not what the last
 * tap did. Pure.
 */
sealed interface LaneState {
    data object Leads : LaneState

    /** Every known beat is within 0.03 s of a line of the leader. */
    data object Together : LaneState

    data object Apart : LaneState

    data object MarkTwoBeats : LaneState

    data object PartRepeats : LaneState

    /** One place keeps the track from being together: [at], in ticks of the time line. */
    data class MarkNear(val at: Long) : LaneState
}

/**
 * One stretch of a track that is heard as one section; without a split, the track. [lines]: it has a known line.
 * [apart]: how it is heard next to the leader; null: that cannot be told. [far] is the first of its beats that is off,
 * and [unsure] the place where its count of beats is not sure: ticks of the time line, null: none.
 */
internal class Compared(val lines: Boolean, val apart: Apart?, val far: Long?, val unsure: Long?)

/**
 * Of a track that does not lead, heard in [runs]. [repeats]: a part of it is heard twice. [refused]: it has less than
 * two marks and the last match could not tell where it goes. Together is said only where all of it can be told.
 */
internal fun laneState(runs: List<Compared>, repeats: Boolean, refused: Boolean): LaneState {
    if (runs.any { !it.lines }) {
        return LaneState.MarkTwoBeats
    }
    val heard = runs.mapNotNull { it.apart }
    val told = heard.size == runs.size
    val unsure = runs.firstNotNullOfOrNull { it.unsure }
    val near = told && heard.all { it.known > 0 && it.far.isEmpty() }
    if (near && unsure == null) {
        return LaneState.Together
    }
    if (repeats) {
        return LaneState.PartRepeats
    }
    if (unsure != null) {
        return LaneState.MarkNear(unsure)
    }
    val place = runs.firstNotNullOfOrNull { it.far }
    val few = told && heard.all { it.far.isEmpty() || it.few }
    return when {
        few && place != null -> LaneState.MarkNear(place)
        refused -> LaneState.MarkTwoBeats
        else -> LaneState.Apart
    }
}

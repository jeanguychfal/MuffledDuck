package com.muffledduck.app.tracks

import com.muffledduck.app.model.FASTEST_TEMPO
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.model.SLOWEST_TEMPO
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.model.TimeLine
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.math.sign

/*
 * The points of `Track.evening`, which **Even out** and **Match all** write (ADR 0022 and 0024). Pure.
 */

/** A frame of a sound: [recorded] is that of the recording, [frame] that of the edited sound. */
internal class Placed(val recorded: Long, val frame: Long)

/** Between two places: [frames] of the edited sound are to last [evened], both at 100%. */
internal class Part(val from: Placed, val to: Placed, val frames: Long, val evened: Long) {
    /**
     * Within 70 to 150% of the recording, evened alone and at [tempo] too: the speed is [frames] over how long they
     * then last. A frame is left for what the nodes round off.
     */
    fun fits(tempo: Int): Boolean = evened > 1 && listOf(SAME_TEMPO, tempo).all {
        frames * it >= (evened + 1) * SLOWEST_TEMPO && frames * it <= (evened - 1) * FASTEST_TEMPO
    }

    val percent: Double get() = 100.0 * abs(evened - frames) / frames
}

/**
 * A point for each of [marks]. Between two of those [counted] that are the ends of a part, the recording is stretched
 * as it says; between others and outside them, it is as recorded. A cut between two of them changes no speed.
 */
internal fun evenPoints(marks: List<Long>, counted: List<Long>, parts: List<Part>): List<EvenPoint> {
    val byEnds = parts.associateBy { it.from.recorded to it.to.recorded }
    val at = counted.sorted()
    val goesTo = at.toLongArray()
    for (i in 1 until at.size) {
        val length = at[i] - at[i - 1]
        val part = byEnds[at[i - 1] to at[i]]
        goesTo[i] = goesTo[i - 1] +
            if (part == null) length else (length.toDouble() * part.evened / part.frames).roundToLong()
    }
    return marks.map { mark ->
        val after = at.indexOfFirst { it >= mark }
        val evened = when {
            after == 0 -> goesTo.first() + mark - at.first()
            after < 0 -> goesTo.last() + mark - at.last()
            else -> {
                val share = (mark - at[after - 1]).toDouble() / (at[after] - at[after - 1])
                goesTo[after - 1] + (share * (goesTo[after] - goesTo[after - 1])).roundToLong()
            }
        }
        EvenPoint(mark, evened)
    }
}

/**
 * How far the points have moved as a whole, which no speed depends on: the frames at 100% that the starts given by
 * **Even out** and **Match all** have added up to, for **As played** to take back.
 */
internal val List<EvenPoint>.shift: Long get() = firstOrNull()?.let { it.evened - it.frame } ?: 0

/** The ticks that [frames] at 100% of this track last at its tempo; negative too. */
internal fun Track.heardAtTempo(frames: Long): Long =
    TimeLine.heard(TimeLine.ticks(abs(frames), sampleRate), tempo) * frames.sign

/**
 * This track as recorded, at the place that it has at one speed: what **As played** gives, but that the start can be
 * before 0:00. A match starts from this, never from the last result.
 */
internal fun Track.asRecorded(): Track =
    if (evening.isEmpty()) this else copy(evening = emptyList(), start = start - heardAtTempo(evening.shift))

/** Frames by which the same match can round differently when it starts from its own last result. */
private const val ROUNDING = 2L

/**
 * Whether [other] is this track, but for rounding in its points: a match of a track that stays apart gives that, and
 * writing it would add a step of **Undo** with nothing in it (AC9 of design 011).
 */
internal fun Track.sameButRounding(other: Track): Boolean =
    copy(evening = emptyList()) == other.copy(evening = emptyList()) && evening.size == other.evening.size &&
        evening.zip(other.evening).all { (a, b) -> a.frame == b.frame && abs(a.evened - b.evened) <= ROUNDING }

/** No frame of the recording is heard twice, and none before one that comes before it: the sound can be bent. */
internal val Track.playsInOrder: Boolean
    get() = EditedTime.pieces(recordedFrames, edits).zipWithNext().all { (before, after) ->
        after.recorded >= before.recorded + before.length
    }

/**
 * This track, which [asRecorded] gave and which [playsInOrder] if [match] bends it, as [match] has it: its tempo, its
 * start and its points. The bends are places of the edited sound; the points are of the recording, and the first one
 * carries how far the start is from where one speed would have it. Null: a part would be heard outside 70 to 150% of
 * the recording, which a project file does not take.
 */
internal fun Track.bent(match: LineMatch): Track? {
    val next = copy(
        tempo = match.tempo,
        start = (match.startSeconds * TICKS_PER_SECOND).roundToLong().coerceAtLeast(0),
        evening = emptyList(),
    )
    if (match.bends.isEmpty()) {
        return next
    }
    val pieces = EditedTime.pieces(recordedFrames, edits)
    fun placed(frame: Long): Placed {
        val piece = pieces.last { it.first <= frame }
        return Placed(piece.recorded + minOf(frame - piece.first, piece.length), frame)
    }
    // Each bend at a frame of its own, with the frame where it goes, before the whole is moved.
    val places = match.bends.map {
        val frame = (it.time * sampleRate).roundToLong().coerceIn(0, numFrames)
        frame to frame + (it.by * sampleRate).roundToLong()
    }.distinctBy { it.first }
    if (places.size < 2) {
        return next
    }
    val at = places.map { placed(it.first) }
    val parts = (1 until places.size).map {
        Part(at[it - 1], at[it], at[it].frame - at[it - 1].frame, places[it].second - places[it - 1].second)
    }
    if (parts.any { !it.fits(match.tempo) }) {
        return null
    }
    val recorded = at.map { it.recorded }
    val shift = (match.bends.first().by * sampleRate).roundToLong()
    return next.copy(evening = evenPoints(recorded, recorded, parts).map { EvenPoint(it.frame, it.evened + shift) })
}

package com.muffledduck.app.tracks

import java.io.File
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Finds the beats of recordings, and puts those of one track on those of another (ADR 0019). Worker thread. */
interface BeatEngine {
    /** The rises of a recording. The rate and the length are the track's. Null: refused, and the reason is logged. */
    fun open(file: File, sampleRate: Int, recordedFrames: Long): RisesSearch?

    /**
     * The beats of a track: the [rises] of its recording, moved through the [pieces] that its edits leave of it.
     * Without a clear beat, it has no line. Null: failed, and the reason is logged.
     */
    fun beats(rises: FloatArray, sampleRate: Int, pieces: List<Piece>): FoundBeats?

    /**
     * The tempo and start that put the beats of [track] on those of [reference]. Null: not sure, or failed and logged.
     * [trackFromMarks]: those of [track] come from its marks, so it moves by whole beats of the reference only.
     */
    fun match(reference: PlacedBeats, track: PlacedBeats, trackFromMarks: Boolean = false): BeatMatch?

    /**
     * [match] for a track with sections (ADR 0023): the tempo of each section of [track] and the start of the first one,
     * now at [startSeconds], that put their beats on those of [reference], which starts at [referenceStart]. Both lists
     * are in order and not empty; a reference without a split is one section. Null: not sure, or failed and logged; an
     * engine without native code is never sure.
     */
    fun matchSections(
        reference: List<PlacedSection>,
        referenceStart: Double,
        track: List<PlacedSection>,
        startSeconds: Double,
    ): SectionsMatch? = null

    /**
     * Puts the known beats of [track] on the lines of a leader (ADR 0024), which starts at [leaderStart], as
     * [matchSections] takes its reference. [marks] are the times of the beats of [track] that are marks, in order, in
     * seconds of its sound at 100%; with marks, the beats of [track] are [MarkedLines.known]. [bend] false: one speed (a
     * repeated part, a count that is not sure). Null: not sure, or failed and logged; an engine without native code is
     * never sure.
     */
    fun matchLines(
        leader: List<PlacedSection>,
        leaderStart: Double,
        track: PlacedBeats,
        marks: DoubleArray,
        bend: Boolean,
    ): LineMatch? = null

    /**
     * How [track] is heard next to the leader now. Pure: any thread, the main one too. Null: no beats in one of them, or
     * failed and logged.
     */
    fun apartFrom(leader: List<PlacedSection>, leaderStart: Double, track: PlacedBeats): Apart? = null

    /**
     * The beats that marks made by hand give a track (ADR 0022). [marks], in order and not empty, [likely] and
     * [soundSeconds] are seconds of the edited sound, as are [MarkedLines.unsure] and [MarkedLines.next]; the lines
     * are frames of the recording, through [pieces], as those of [beats]. [found] are the beats of the track, null if
     * not known. [likely] is the period that two marks alone should come near to. [neighbor]: it is the period of the
     * section beside, which also counts the beats between the two nearest of more marks. Pure: any thread, the main one
     * too. Null: failed, and the reason is logged.
     */
    fun marked(
        marks: DoubleArray,
        found: FoundBeats?,
        likely: Double,
        soundSeconds: Double,
        sampleRate: Int,
        pieces: List<Piece>,
        neighbor: Boolean = false,
    ): MarkedLines?
}

/** The rises of a recording being made. Worker thread. */
interface RisesSearch {
    /** How far it is, per mille; 1000: done. Null: failed, and the reason is logged. */
    fun step(): Int?

    /** After [step] gave 1000. */
    fun result(): FloatArray

    /** Always called. */
    fun close()
}

/**
 * The lines to draw for the beats of a track. [frames] are of its recording, in order; a line in a copy is that of the
 * part it repeats. [bpm] is that of these lines at 100%, in the count of the reference. Without a clear beat: no line,
 * and 0.
 */
class BeatLines(val frames: LongArray, val bpm: Float)

/** The beats of a track. [grids] is for [BeatEngine.match] only; [strongest] is what is shown before a match. */
class FoundBeats(val grids: DoubleArray, val strongest: BeatLines)

/** The beats of a track, and how it is heard now: [tempo] in hundredths of a percent, [startSeconds] on the time line. */
class PlacedBeats(val beats: FoundBeats, val tempo: Int, val startSeconds: Double)

/**
 * A section of a track: its beats, of the strongest grid alone, in seconds from its start at 100%, its length in those
 * [seconds], and its [tempo] now in hundredths of a percent. [kept]: set by hand and not to be matched; of no use in a
 * reference. [marks] are the times of its beats that are marks, in order, in seconds from the start of the section at
 * 100%: of use in the leader of [BeatEngine.matchLines] and [BeatEngine.apartFrom], which trusts them.
 */
class PlacedSection(
    val beats: FoundBeats,
    val seconds: Double,
    val tempo: Int,
    val kept: Boolean,
    val marks: DoubleArray = DoubleArray(0),
)

/**
 * What a match gives a track with sections: the [tempos] in hundredths of a percent, the start of the first one, and of
 * each the largest distance in seconds of a beat from its place, 0 without beats.
 */
class SectionsMatch(val tempos: List<Int>, val startSeconds: Double, val apart: List<Float>)

/**
 * The beats of marked beats. [beats] has one grid, what [BeatEngine.match] takes, and its lines; a single mark without
 * a clear beat has no line, and a BPM of 0. [unsure] is the middle of a gap whose count is not sure, and [next] the
 * place where a mark helps most: seconds of the edited sound, null: none. [apart] is the largest distance in seconds of
 * a mark from its line; [slowest] and [fastest] are the beats a minute between marks next to each other. [split] is
 * the mark at which a change of tempo is named (ADR 0023), in seconds of the edited sound; null: nowhere. [known] is
 * what [BeatEngine.matchLines] and [BeatEngine.apartFrom] take (ADR 0024): the marks and the found beats that hold. Its
 * lines go through the marks, those of [beats] are evenly spaced.
 */
class MarkedLines(
    val beats: FoundBeats,
    val unsure: Double?,
    val next: Double?,
    val apart: Double,
    val slowest: Double,
    val fastest: Double,
    val split: Double? = null,
    val known: FoundBeats = beats,
)

/**
 * What a match gives the track: a [tempo] in hundredths of a percent and a start. [apart] is the largest distance in
 * seconds between the beats of the two, averaged over 9. [reference] and [track] are the lines that the match used.
 */
data class BeatMatch(
    val tempo: Int,
    val startSeconds: Double,
    val apart: Float,
    val reference: BeatLines,
    val track: BeatLines,
)

/**
 * How much later the sound goes at a place of it (ADR 0024): [time] in seconds of the sound at 100%, [by] in seconds at
 * 100%.
 */
data class Bend(val time: Double, val by: Double)

/**
 * A track put on the lines of a leader (ADR 0024). A place u of its sound, seconds at 100%, is then heard at
 * [startSeconds] + (u + by(u) - by of the first bend) * 10000 / [tempo]: by(u) goes evenly from one of [bends] to the
 * next and stays as it is before the first and after the last. So the start of the track includes the first bend: at one
 * speed it would be that bend earlier. [bends] are none, or two and more: none is one speed. [leftOut] are the times of
 * the known beats that were left out, in seconds of the sound; [most] is the largest change of speed, 0.04 is 4%.
 * [track] has the lines that the match used, with the BPM in the count of the leader, as [BeatMatch.track].
 */
class LineMatch(
    val tempo: Int,
    val startSeconds: Double,
    val bends: List<Bend>,
    val leftOut: DoubleArray,
    val most: Double,
    val track: BeatLines,
)

/**
 * How a track is heard next to the leader (ADR 0024): [most] is the largest distance in seconds of a known beat from its
 * line, [far] the times in seconds of its sound of those over 0.03 s off, [known] how many have a line, and [few]
 * whether so few are far that the lane says where to mark.
 */
class Apart(val most: Double, val far: DoubleArray, val known: Int, val few: Boolean)

/** Where the beats of the edited sound come from in the recording. Pure functions. */
internal object BeatTime {
    /** As beat::kRisesPerSecond (C++). */
    const val RISES_PER_SECOND = 200

    /**
     * The rises of a recording as they are in its edited sound, repeated for copies and 0 in a gap. A piece moves by a
     * whole number of values, so no rise is lost or doubled.
     */
    fun through(rises: FloatArray, sampleRate: Int, pieces: List<Piece>): FloatArray {
        val last = pieces.lastOrNull() ?: return FloatArray(0)
        val moved = FloatArray(((last.first + last.length) * RISES_PER_SECOND / sampleRate).toInt())
        for (piece in pieces) {
            val offset = ((piece.recorded - piece.first) * RISES_PER_SECOND.toDouble() / sampleRate).roundToInt()
            val from = valueFrom(piece.first, sampleRate)
            val end = minOf(valueFrom(piece.first + piece.length, sampleRate), moved.size)
            for (i in from until end) {
                if (i + offset in rises.indices) {
                    moved[i] = rises[i + offset]
                }
            }
        }
        return moved
    }

    /**
     * The frames of the recording that are heard at [lines], seconds of the edited sound, in order. A line where there
     * is no sound of the recording is left out, and so is one in a part that an earlier [pieces] has already: a copy
     * shows the lines of what it repeats.
     */
    fun recordingFrames(lines: DoubleArray, sampleRate: Int, pieces: List<Piece>): LongArray {
        val frames = LongArray(lines.size)
        var count = 0
        for (seconds in lines) {
            val frame = (seconds * sampleRate).roundToLong()
            val at = pieces.indexOfFirst { frame >= it.first && frame < it.first + it.length }
            if (at < 0) {
                continue
            }
            val recorded = pieces[at].recorded + frame - pieces[at].first
            if ((0 until at).none { recorded >= pieces[it].recorded && recorded < pieces[it].recorded + pieces[it].length }) {
                frames[count++] = recorded
            }
        }
        // A copy can have a part that the original has lost, so the order of the sound is not that of the recording.
        return frames.copyOf(count).apply { sort() }
    }

    /** The first value of the rises at [frame] or after it. */
    private fun valueFrom(frame: Long, sampleRate: Int): Int =
        ((frame * RISES_PER_SECOND + sampleRate - 1) / sampleRate).toInt()
}

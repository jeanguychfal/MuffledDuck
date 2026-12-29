package com.muffledduck.app.tracks

import com.muffledduck.app.model.FASTEST_TEMPO
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.model.SLOWEST_TEMPO
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/*
 * The lines and the BPM that a track shows, whatever they come from: its marks, the last match, or its found beat
 * (ADR 0022). Pure.
 */

/** Two BPM this near are the same, to a float's precision. */
private const val AS_NEAR = 0.1001f

/** A mark heard further than this from its line: the playing is uneven. In seconds. */
private const val UNEVEN = 0.02

/** With fewer marks, a tempo between two of them says nothing about the playing. */
private const val UNEVEN_MARKS = 3

/**
 * The beats of the track [id] as they are found: from the search, and until it has said, from the last tap. Null: not
 * known. Only the search says that there is no clear beat: what a tap found may be of the sound before an edit.
 */
private fun MatchState.own(id: Int): BeatLines? =
    lines[id] ?: found[id]?.strongest?.takeIf { it.frames.isNotEmpty() }

/** The lines that the marks of the track [id] give; null: none, as without a mark, or with one and no found beat. */
private fun MatchState.ofMarks(id: Int): BeatLines? = marked[id]?.beats?.strongest?.takeIf { it.frames.isNotEmpty() }

/**
 * The lines of the track [id], in frames of its recording (ADR 0022): those of its marks, else those that a match used,
 * else those found. Empty: the track was searched and has no clear beat. Null: none are to be drawn, as without the
 * Tempo tool, or while the track is still being searched ([findingBeats]), or when its file cannot be read.
 */
internal fun TracksState.linesOf(id: Int): BeatLines? {
    val match = match?.takeIf { tool == Tool.Tempo } ?: return null
    val used = if (id == match.reference) match.matched[currentId]?.reference else match.matched[id]?.track
    val marked = match.ofMarks(id)?.let { lines -> tracks.firstOrNull { it.id == id }?.let(lines::evened) ?: lines }
    return marked ?: used ?: match.own(id)
}

/**
 * The lines of marks, for [track]: they are worked out in its sound once evened ([markSeconds]), and are given here
 * in frames of the recording again.
 */
private fun BeatLines.evened(track: Track): BeatLines {
    if (track.evening.isEmpty()) {
        return this
    }
    val pieces = EditedTime.pieces(track.recordedFrames, track.edits)
    val moved = frames.toList().mapNotNull { recorded ->
        val piece = pieces.firstOrNull { recorded >= it.recorded && recorded < it.recorded + it.length }
        val frame = piece?.let { track.speedMap.unevened(it.first + recorded - it.recorded) }
        frame?.let { at -> pieces.firstOrNull { at >= it.first && at < it.first + it.length } }
            ?.let { it.recorded + frame - it.first }
    }
    return BeatLines(moved.sorted().distinct().toLongArray(), bpm)
}

/**
 * The lines of the large view (ADR 0019): [reference], those of the track [referenceId], and [track], those of the
 * current track. Null: none. If the current track is the reference, or the only one, it has [reference] only.
 */
class ShownLines(val referenceId: Int, val reference: BeatLines?, val track: BeatLines?)

/** The lines to draw; null: none, as without the Tempo tool or before any are found. */
val TracksState.shownLines: ShownLines?
    get() {
        val match = match?.takeIf { tool == Tool.Tempo } ?: return null
        val current = current ?: return null
        val reference = match.reference ?: current.id
        val theirs = linesOf(reference)?.takeIf { it.frames.isNotEmpty() }
        val ours = if (current.id == reference) null else linesOf(current.id)?.takeIf { it.frames.isNotEmpty() }
        return if (theirs == null && ours == null) null else ShownLines(reference, theirs, ours)
    }

/**
 * The BPM of the current track as it is heard. [reference] and [referenceBpm]: those of the reference, in the same
 * count; null: the current track is the reference, or the reference has no clear beat. [asReference]: the two are
 * within 0.1. [slowest] and [fastest]: between two marks next to each other, in the same count; null unless there are
 * three marks or more and one is heard more than 0.02 s from its line.
 */
data class BeatsPerMinute(
    val bpm: Float,
    val reference: Int? = null,
    val referenceBpm: Float? = null,
    val asReference: Boolean = false,
    val slowest: Float? = null,
    val fastest: Float? = null,
)

/**
 * What the second line can say of the current track; null: nothing, as without a found beat or two marks. A track that
 * the last match could not place has its beats said again once its tempo is set by hand.
 */
val TracksState.beatsPerMinute: BeatsPerMinute?
    get() {
        val match = match ?: return null
        val id = currentId ?: return null
        val notPlaced = match.ofMarks(id) == null && id in match.unsure && id !in byHand &&
            (id == match.reference || id !in match.matched)
        return heardBeats().takeUnless { notPlaced }
    }

/**
 * The BPM of the current track as it is heard, which the panel shows and sets; null: not known, as without a found beat
 * or two marks, or without the Tempo tool. Also for a track that a match could not place.
 */
val TracksState.tempoBpm: Float?
    get() = heardBeats()?.bpm

/**
 * The tempo, in hundredths of a percent, at which the current track has [bpm], in hundredths of a BPM. Null: no BPM is
 * known, or the tempo would be outside the limits (see [Placing.tempo]).
 */
internal fun TracksState.tempoAt(bpm: Int): Int? {
    val track = current ?: return null
    val heard = tempoBpm ?: return null
    return Tempos.at(track.tempo, heard, bpm / 100.0).takeIf { it in Placing.tempo(track, SLOWEST_TEMPO)..FASTEST_TEMPO }
}

/** What − or + gives the current track: the next whole BPM, within the limits. Null: no BPM is known. */
internal fun TracksState.steppedTempo(faster: Boolean): Int? {
    val track = current ?: return null
    val heard = tempoBpm ?: return null
    return Placing.tempo(track, Tempos.at(track.tempo, heard, Tempos.next(heard, faster).toDouble()))
}

/** The least and the most whole BPM that [tempoAt] takes. Null: no BPM is known. */
internal val TracksState.bpmLimits: IntRange?
    get() {
        val track = current ?: return null
        // The BPM of a hundredth of a percent.
        val each = (tempoBpm ?: return null).toDouble() / track.tempo
        val least = each * Placing.tempo(track, SLOWEST_TEMPO)
        // As near as a typed number can be.
        return ceil(least - 0.005).toInt()..floor(each * FASTEST_TEMPO + 0.005).toInt()
    }

/** A power of 2: the count that brings [bpm] nearest to [to]. */
private fun countOf(to: Float, bpm: Float): Float = 2f.pow(log2(to / bpm).roundToInt())

/** The BPM of the current track, and of the reference. Null: the current track has no known beat. */
private fun TracksState.heardBeats(): BeatsPerMinute? {
    val match = match?.takeIf { tool == Tool.Tempo } ?: return null
    val current = current ?: return null
    val reference = tracks.firstOrNull { it.id == match.reference }?.takeIf { it.id != current.id }
    val pair = match.matched[current.id].takeIf { reference != null }
    val marks = match.ofMarks(current.id)
    val own = marks ?: pair?.track ?: match.own(current.id)
    if (own == null || own.frames.isEmpty()) {
        return null
    }
    val theirs = reference?.let { match.ofMarks(it.id) ?: pair?.reference ?: match.own(it.id) }
        ?.takeIf { it.frames.isNotEmpty() }
    val referenceBpm = theirs?.let { it.bpm * checkNotNull(reference).tempo / SAME_TEMPO }
    // A match has chosen the count. Without one, that nearest to the reference: taken at the tempo of the recording,
    // or a step of the tempo could halve the number.
    val count = when {
        pair != null -> countOf(pair.track.bpm, own.bpm)
        referenceBpm != null -> countOf(referenceBpm, own.bpm)
        else -> 1f
    }
    val bpm = own.bpm * count * current.tempo / SAME_TEMPO
    val uneven = match.marked[current.id]?.takeIf {
        marks != null && keptMarks(current.markSeconds()) >= UNEVEN_MARKS &&
            it.apart * SAME_TEMPO / current.tempo > UNEVEN
    }
    val heard = current.tempo * count / SAME_TEMPO
    return BeatsPerMinute(
        bpm,
        reference?.id?.takeIf { referenceBpm != null },
        referenceBpm,
        referenceBpm != null && abs(bpm - referenceBpm) <= AS_NEAR,
        uneven?.let { it.slowest.toFloat() * heard },
        uneven?.let { it.fastest.toFloat() * heard },
    )
}

/**
 * What the marks of the current track ask for. Places are ticks of the time line. [next]: where a mark helps most;
 * null: nowhere, or **Match** was tapped since the marks changed. [unsure]: the middle of the earliest gap between two
 * marks whose count of beats is not sure; null: every count is sure. [beats]: the lines from the first mark to the
 * last.
 */
data class Marking(val next: Long?, val unsure: Long?, val beats: Int)

/** Of the current track; null: it has no mark, or there is no Tempo tool. */
val TracksState.marking: Marking?
    get() {
        val match = match?.takeIf { tool == Tool.Tempo } ?: return null
        val current = current ?: return null
        val marked = match.marked[current.id] ?: return null
        val seconds = current.markSeconds()
        if (seconds.isEmpty()) {
            return null
        }
        // A place of the sound once evened.
        fun ticks(place: Double) =
            current.ticksAt(current.speedMap.unevened((place * current.sampleRate).roundToLong()))
        val next = marked.next?.takeIf { match.told[current.id] != current.marks }
        val beats = ((seconds.last() - seconds.first()) * marked.beats.strongest.bpm / 60).roundToInt()
        return Marking(next?.let(::ticks), marked.unsure?.let(::ticks), beats)
    }

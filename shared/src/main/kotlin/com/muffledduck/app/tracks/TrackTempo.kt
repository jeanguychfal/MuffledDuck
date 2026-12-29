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
 * (ADR 0022). Pure. The count of a track, double or half as many beats, is applied here and nowhere else: it changes
 * lines and numbers, never the sound.
 */

/** Two BPM this near are the same, to a float's precision. */
private const val AS_NEAR = 0.1001f

/** A mark heard further than this from its line: the playing is uneven. In seconds. */
private const val UNEVEN = 0.02

/** With fewer marks, a tempo between two of them says nothing about the playing. */
private const val UNEVEN_MARKS = 3

/** A track is counted at most 2 to this as many, or as few, as its own beats. */
private const val MAX_COUNT = 3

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
 * else those found, in the count of the track. Empty: the track was searched and has no clear beat. Null: none are to
 * be drawn, as without the Tempo tool, or while the track is still being searched ([findingBeats]), or when its file
 * cannot be read.
 */
internal fun TracksState.linesOf(id: Int): BeatLines? {
    val track = tracks.firstOrNull { it.id == id } ?: return null
    val lines = uncounted(id) ?: return null
    return counted(lines, doublings(track, lines), track.recordedFrames, track.marks.firstOrNull())
}

/** As [linesOf], in whatever count they come. */
private fun TracksState.uncounted(id: Int): BeatLines? {
    val match = match?.takeIf { tool == Tool.Tempo } ?: return null
    val used = if (id == match.reference) match.matched[currentId]?.reference else match.matched[id]?.track
    return match.ofMarks(id) ?: used ?: match.own(id)
}

/**
 * How many times the [lines] of [track], as they come, are doubled; below 0: halved. A count that the user chose
 * ([Track.count]) is of the track's own beats, those of its marks or those found, so that no match changes it. Without
 * one, the track is counted as near as possible to the reference.
 */
private fun TracksState.doublings(track: Track, lines: BeatLines): Int {
    val match = match ?: return 0
    if (lines.bpm <= 0f) {
        return 0
    }
    track.count?.let { return octaves(ownBpm(track.id, lines), lines.bpm) + it }
    val reference = tracks.firstOrNull { it.id == match.reference && it.id != track.id } ?: return 0
    val theirs = uncounted(reference.id)?.takeIf { it.frames.isNotEmpty() && it.bpm > 0f }
    val pair = match.matched[track.id]
    return when {
        // A match has chosen the count. It follows what the user chose for the reference.
        pair != null -> {
            val shift = reference.count?.let { octaves(ownBpm(reference.id, pair.reference), pair.reference.bpm) + it }
            octaves(pair.track.bpm, lines.bpm) + (shift ?: 0)
        }
        // Taken at the tempo of the recording of the track, or a step of its tempo could halve the number.
        theirs != null ->
            octaves(theirs.bpm * 2f.pow(doublings(reference, theirs)) * reference.tempo / SAME_TEMPO, lines.bpm)
        else -> 0
    }
}

/** The BPM of the own beats of the track [id], which a chosen count is of; that of [lines] while they are not known. */
private fun TracksState.ownBpm(id: Int, lines: BeatLines): Float =
    match?.let { it.ofMarks(id) ?: it.own(id) }?.bpm?.takeIf { it > 0f } ?: lines.bpm

/** The power of 2 that brings [bpm] nearest to [to]. */
private fun octaves(to: Float, bpm: Float): Int = log2(to / bpm).roundToInt()

/**
 * [lines] of a recording of [frames] frames, [times] doubled, or halved where below 0. A line goes between each two,
 * and half a spacing on before the first and after the last; a gap of several beats, as a cut leaves one, counts as
 * that many. Of the lines taken away, none is the one nearest to [kept], the first mark, or without one the first line.
 */
private fun counted(lines: BeatLines, times: Int, frames: Long, kept: Long?): BeatLines {
    val old = lines.frames
    if (times == 0 || old.isEmpty()) {
        return lines
    }
    val bpm = lines.bpm * 2f.pow(times)
    if (old.size < 2) {
        return BeatLines(old, bpm)
    }
    val gap = LongArray(old.size - 1) { old[it + 1] - old[it] }.apply { sort() }[(old.size - 1) / 2]
    val beats = IntArray(old.size)
    for (i in 1 until old.size) {
        beats[i] = beats[i - 1] + maxOf(1, ((old[i] - old[i - 1]).toDouble() / gap).roundToInt())
    }
    if (times < 0) {
        val at = if (kept == null) 0 else old.indices.minBy { abs(old[it] - kept) }
        val left = old.indices.filter { Math.floorMod(beats[it] - beats[at], 1 shl -times) == 0 }
        return BeatLines(LongArray(left.size) { old[left[it]] }, bpm)
    }
    val parts = 1 shl times
    val all = ArrayList<Long>()
    for (part in parts - 1 downTo 1) {
        all.add(old.first() - gap * part / parts)
    }
    for (i in 0 until old.size - 1) {
        val between = (beats[i + 1] - beats[i]) * parts
        for (part in 0 until between) {
            all.add(old[i] + (old[i + 1] - old[i]) * part / between)
        }
    }
    for (part in 0 until parts) {
        all.add(old.last() + gap * part / parts)
    }
    return BeatLines(all.filter { it in 0 until frames }.toLongArray(), bpm)
}

/**
 * The count of the current track once it is doubled [by] 1, or halved by -1. Null: no BPM is known, or the track would
 * be counted more than 8 times as many, or as few, as its own beats.
 */
internal fun TracksState.countAfter(by: Int): Int? {
    val track = current ?: return null
    val lines = linesOf(track.id)?.takeIf { it.frames.isNotEmpty() && it.bpm > 0f } ?: return null
    val count = track.count ?: octaves(lines.bpm, ownBpm(track.id, lines))
    return (count + by).takeIf { it in -MAX_COUNT..MAX_COUNT }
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
    val tempos = Placing.tempo(track, SLOWEST_TEMPO)..Placing.tempo(track, FASTEST_TEMPO)
    return Tempos.at(track.tempo, heard, bpm / 100.0).takeIf { it in tempos }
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
        return ceil(least - 0.005).toInt()..floor(each * Placing.tempo(track, FASTEST_TEMPO) + 0.005).toInt()
    }

/** The BPM of the current track, and of the reference. Null: the current track has no known beat. */
private fun TracksState.heardBeats(): BeatsPerMinute? {
    val match = match?.takeIf { tool == Tool.Tempo } ?: return null
    val current = current ?: return null
    val reference = tracks.firstOrNull { it.id == match.reference }?.takeIf { it.id != current.id }
    val own = linesOf(current.id)?.takeIf { it.frames.isNotEmpty() } ?: return null
    val theirs = reference?.let { linesOf(it.id) }?.takeIf { it.frames.isNotEmpty() }
    val referenceBpm = theirs?.let { it.bpm * checkNotNull(reference).tempo / SAME_TEMPO }
    val bpm = own.bpm * current.tempo / SAME_TEMPO
    val marks = match.ofMarks(current.id)
    val uneven = match.marked[current.id]?.takeIf {
        marks != null && keptMarks(current.markSeconds()) >= UNEVEN_MARKS &&
            it.apart * SAME_TEMPO / current.tempo > UNEVEN
    }
    // From the count and tempo of the marks as they come to those shown.
    val heard = marks?.let { bpm / it.bpm } ?: 1f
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

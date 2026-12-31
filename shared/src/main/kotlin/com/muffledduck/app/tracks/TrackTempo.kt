package com.muffledduck.app.tracks

import com.muffledduck.app.model.FASTEST_TEMPO
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.model.SLOWEST_TEMPO
import com.muffledduck.app.model.TICKS_PER_SECOND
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
 * The beats of the section [id] as they are found: from the search, and until it has said, from the last tap. Null: not
 * known. Only the search says that there is no clear beat: what a tap found may be of the sound before an edit.
 */
private fun MatchState.own(id: PartId): BeatLines? =
    lines[id] ?: found[id]?.strongest?.takeIf { it.frames.isNotEmpty() }

/**
 * The lines that the marks of the section [id] give; null: none, as without a mark, or with one and no found beat. They
 * are those of the known beats, so they go through the marks (ADR 0024); the BPM is the average of the marks.
 */
private fun MatchState.ofMarks(id: PartId): BeatLines? = marked[id]?.let { marked ->
    BeatLines(marked.known.strongest.frames, marked.beats.strongest.bpm).takeIf { it.frames.isNotEmpty() }
}

/**
 * The lines of the track [id], in frames of its recording (ADR 0022): those of its marks, else those that a match used,
 * else those found, in the count of the track. Empty: the track was searched and has no clear beat. Null: none are to
 * be drawn, as without the Tempo tool, or while the track is still being searched ([findingBeats]), or when its file
 * cannot be read.
 *
 * With sections (ADR 0023), each has its own, from its start to the next one; [BeatLines.bpm] is then that of the
 * section at the cursor, or of the first with lines.
 */
internal fun TracksState.linesOf(id: Int): BeatLines? {
    val track = tracks.firstOrNull { it.id == id } ?: return null
    if (track.sections.isEmpty()) {
        return linesOf(track.parts().first())
    }
    val parts = track.parts()
    val lines = parts.map { it to linesOf(it) }
    val some = lines.filter { (_, its) -> its != null && its.frames.isNotEmpty() }
    if (some.isEmpty()) {
        return if (lines.any { it.second == null }) null else BeatLines(LongArray(0), 0f)
    }
    val frames = some.flatMap { (part, its) ->
        val n = part.id.section
        val first = if (n == 0) 0 else track.sections[n - 1].start
        val end = track.sections.getOrNull(n)?.start ?: track.recordedFrames
        checkNotNull(its).frames.filter { it >= first && it < end }
    }.toLongArray().apply { sort() }
    val shown = some.firstOrNull { it.first.id.section == section && id == currentId } ?: some.first()
    return BeatLines(frames, checkNotNull(shown.second).bpm)
}

/** As [linesOf], of one section of a track, or of a track without a split. */
internal fun TracksState.linesOf(part: SectionPart): BeatLines? {
    val track = part.track
    val lines = uncounted(part.id) ?: return null
    val times = doublings(track, part.id, lines)
    // Of the lines taken away, none is the first mark, or without one the line that the reference has too.
    val first = if (times >= 0) {
        null
    } else if (tracks.first { it.id == track.id }.sections.isEmpty()) {
        track.marks.firstOrNull()
    } else {
        track.heardMarks().minOfOrNull { it.mark }
    }
    val kept = if (times < 0) first ?: lineOfTheReference(track, part.id, lines) else null
    return counted(lines, times, track, kept)
}

/**
 * The first of the [lines] of [track] that is heard on a line of the reference, within a quarter of a beat, in frames of
 * its recording: tracks that a match has put on the reference are halved so that the lines stay one under the other.
 * Null: [track] was not matched, or no line is so near.
 */
private fun TracksState.lineOfTheReference(track: Track, id: PartId, lines: BeatLines): Long? {
    val match = match ?: return null
    val reference = tracks.firstOrNull { it.id == match.reference && it.id != track.id } ?: return null
    // With sections on either side, a match leaves no lines of its own: the line on the reference is taken as it is,
    // also before any match, when the track has not been put on the reference.
    val split = reference.sections.isNotEmpty() || tracks.first { it.id == id.track }.sections.isNotEmpty()
    if (id !in match.matched && !split) {
        return null
    }
    val theirs = linesOf(reference.id) ?: return null
    val heard = reference.heardLines(theirs.frames).map { it.second }.sorted().toLongArray()
    val quarter = TICKS_PER_SECOND * 60.0 * SAME_TEMPO / (lines.bpm.toDouble() * track.tempo) / 4
    return track.heardLines(lines.frames).firstOrNull { (_, at) ->
        val found = heard.binarySearch(at)
        val after = if (found >= 0) found else -found - 1
        listOf(after - 1, after).any { it in heard.indices && abs(heard[it] - at) <= quarter }
    }?.first
}

/** The [frames] of the recording that are heard, each with its place on the time line, in each copy of its part. */
private fun Track.heardLines(frames: LongArray): List<Pair<Long, Long>> =
    EditedTime.pieces(recordedFrames, edits).flatMap { piece ->
        frames.filter { it >= piece.recorded && it < piece.recorded + piece.length }
            .map { it to ticksAt(piece.first + it - piece.recorded) }
    }

/** As [linesOf], in whatever count they come. */
private fun TracksState.uncounted(id: PartId): BeatLines? {
    val match = match?.takeIf { tool == Tool.Tempo } ?: return null
    val used = if (id.track == match.reference) {
        currentId?.let { match.matched[PartId(it)] }?.reference
    } else {
        match.matched[id]?.track
    }
    return match.ofMarks(id) ?: used ?: match.own(id)
}

/**
 * How many times the [lines] of the section [id], which is [track], as they come, are doubled; below 0: halved. A count
 * that the user chose ([Track.count]) is of the section's own beats, those of its marks or those found, so that no match
 * changes it. Without one, it is counted as near as possible to the reference, which has no split. With sections, a
 * chosen count keeps them as far apart as they were counted by themselves, so that one step moves each by one.
 */
private fun TracksState.doublings(track: Track, id: PartId, lines: BeatLines): Int {
    if (match == null || lines.bpm <= 0f) {
        return 0
    }
    val count = track.count ?: return automatic(track, id, lines)
    return octaves(ownBpm(id, lines), lines.bpm) + count + apart(track, id, lines)
}

/** As [doublings] without a chosen count. */
private fun TracksState.automatic(track: Track, id: PartId, lines: BeatLines): Int {
    val match = match ?: return 0
    val reference = tracks.firstOrNull { it.id == match.reference && it.id != track.id } ?: return 0
    // Of a reference with sections, the first one that has beats.
    val beside = reference.parts().firstNotNullOfOrNull { part ->
        uncounted(part.id)?.takeIf { it.frames.isNotEmpty() && it.bpm > 0f }?.let { part to it }
    }
    val pair = match.matched[id]
    return when {
        // A match has chosen the count. It follows what the user chose for the reference.
        pair != null -> {
            val shift = reference.count?.let {
                octaves(ownBpm(PartId(reference.id), pair.reference), pair.reference.bpm) + it
            }
            octaves(pair.track.bpm, lines.bpm) + (shift ?: 0)
        }
        // Taken at the tempo of the recording of the track, or a step of its tempo could halve the number.
        beside != null -> {
            val (part, theirs) = beside
            val doubled = theirs.bpm * 2f.pow(doublings(part.track, part.id, theirs))
            octaves(doubled * part.track.tempo / SAME_TEMPO, lines.bpm)
        }
        else -> 0
    }
}

/**
 * How many more times than the first section the section [id], which is [track] with [lines], would double its own
 * beats without a chosen count. 0 for the first one, and without a split.
 */
private fun TracksState.apart(track: Track, id: PartId, lines: BeatLines): Int {
    val whole = tracks.first { it.id == track.id }
    if (whole.sections.isEmpty()) {
        return 0
    }
    val first = whole.parts().first()
    val theirs = uncounted(first.id)?.takeIf { first.id != id && it.bpm > 0f } ?: return 0
    fun ownSteps(part: Track, its: PartId, found: BeatLines) =
        automatic(part, its, found) - octaves(ownBpm(its, found), found.bpm)
    return ownSteps(track, id, lines) - ownSteps(first.track, first.id, theirs)
}

/** The BPM of the own beats of the section [id], which a chosen count is of; that of [lines] while not known. */
private fun TracksState.ownBpm(id: PartId, lines: BeatLines): Float =
    match?.let { it.ofMarks(id) ?: it.own(id) }?.bpm?.takeIf { it > 0f } ?: lines.bpm

/** The power of 2 that brings [bpm] nearest to [to]. */
private fun octaves(to: Float, bpm: Float): Int = log2(to / bpm).roundToInt()

/** A line of the recording, and its place in the sound of the track once evened, where the beats are even. */
private class Line(val frame: Long, val place: Long)

/** The lines of the part of the recording that [piece] is. */
private class LinesOfPiece(val piece: Piece, val lines: List<Line>)

/**
 * [lines] of [track], [times] doubled, or halved where below 0. Beats are counted and divided as they are heard: in the
 * edited sound once evened, where a cut leaves no gap that is not heard. Of the lines taken away, none is the one
 * nearest to [kept], a frame of the recording, or without it the first line.
 */
private fun counted(lines: BeatLines, times: Int, track: Track, kept: Long?): BeatLines {
    if (times == 0 || lines.frames.isEmpty()) {
        return lines
    }
    val bpm = lines.bpm * 2f.pow(times)
    val pieces = EditedTime.pieces(track.recordedFrames, track.edits)
    fun place(piece: Piece, frame: Long) = track.speedMap.evened(piece.first + frame - piece.recorded)
    // A line is of the first part that has it: a copy shows those of what it repeats.
    fun earlier(at: Int, frame: Long) =
        (0 until at).any { frame >= pieces[it].recorded && frame < pieces[it].recorded + pieces[it].length }
    val parts = pieces.map { piece ->
        val within = lines.frames.filter { it >= piece.recorded && it < piece.recorded + piece.length }
        LinesOfPiece(piece, within.map { Line(it, place(piece, it)) })
    }
    val gaps = parts.flatMap { part -> part.lines.zipWithNext { a, b -> b.place - a.place } }.sorted()
    // Without two lines in one part, what the BPM says.
    val gap = gaps.getOrNull(gaps.size / 2) ?: (track.sampleRate * 60.0 / lines.bpm).roundToLong()
    fun beats(from: Line, to: Line) = maxOf(1, ((to.place - from.place).toDouble() / gap).roundToInt())
    val result = if (times < 0) {
        val own = parts.flatMapIndexed { at, part -> part.lines.filterNot { earlier(at, it.frame) } }
        everyOther(own, 1 shl -times, kept, ::beats)
    } else {
        parts.flatMapIndexed { at, part ->
            between(part, 1 shl times, track, gap, ::beats).filterNot { earlier(at, it) }
        }
    }
    return BeatLines(result.toLongArray().apply { sort() }, bpm)
}

/** One beat in [every] of the [lines], in order of the sound, that of the line nearest to [kept] among them. */
private fun everyOther(lines: List<Line>, every: Int, kept: Long?, beats: (Line, Line) -> Int): List<Long> {
    if (lines.isEmpty()) {
        return emptyList()
    }
    val count = IntArray(lines.size)
    for (i in 1 until lines.size) {
        count[i] = count[i - 1] + beats(lines[i - 1], lines[i])
    }
    val anchor = if (kept == null) 0 else lines.indices.minBy { abs(lines[it].frame - kept) }
    return lines.indices.filter { Math.floorMod(count[it] - count[anchor], every) == 0 }.map { lines[it].frame }
}

/**
 * The lines of [part] with [parts] for each beat: between each two, and on from the first and the last one, less than a
 * beat, as far as the part goes. There the beat is that of the two nearest lines, or else [gap].
 */
private fun between(part: LinesOfPiece, parts: Int, track: Track, gap: Long, beats: (Line, Line) -> Int): List<Long> {
    val lines = part.lines
    if (lines.isEmpty()) {
        return emptyList()
    }
    val piece = part.piece
    fun frame(place: Long) = piece.recorded + track.speedMap.unevened(place) - piece.first
    fun beat(from: Int): Long =
        if (from < 0 || from + 1 > lines.lastIndex) {
            gap
        } else {
            (lines[from + 1].place - lines[from].place) / beats(lines[from], lines[from + 1])
        }
    val start = track.speedMap.evened(piece.first)
    val end = track.speedMap.evened(piece.first + piece.length)
    val result = mutableListOf<Long>()
    val first = beat(0)
    for (step in 1 until parts) {
        val place = lines.first().place - first * step / parts
        if (place >= start) {
            result.add(frame(place))
        }
    }
    for ((from, to) in lines.zipWithNext()) {
        result.add(from.frame)
        val steps = beats(from, to) * parts
        for (step in 1 until steps) {
            result.add(frame(from.place + (to.place - from.place) * step / steps))
        }
    }
    result.add(lines.last().frame)
    val last = beat(lines.lastIndex - 1)
    for (step in 1 until parts) {
        val place = lines.last().place + last * step / parts
        if (place < end) {
            result.add(frame(place))
        }
    }
    return result
}

/**
 * The count of the current track once it is doubled [by] 1, or halved by -1. Null: no BPM is known, or the track would
 * be counted more than 8 times as many, or as few, as its own beats.
 */
internal fun TracksState.countAfter(by: Int): Int? {
    val part = partAtCursor() ?: return null
    val lines = linesOf(part)?.takeIf { it.frames.isNotEmpty() && it.bpm > 0f } ?: return null
    val count = part.track.count ?: uncounted(part.id)?.let {
        octaves(lines.bpm, ownBpm(part.id, it)) - apart(part.track, part.id, it)
    } ?: return null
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
 * The BPM of the current track as it is heard. [reference] and [referenceBpm]: those of the reference, each of the two
 * in the count of its own track; null: the current track is the reference, or the reference has no clear beat. [asReference]: the two are
 * within 0.1. [slowest] and [fastest]: between two marks next to each other, in the count of the current track; null unless there are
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
 * What the second line can say of the section at the cursor; null: nothing, as without a found beat or two marks, or
 * for a section that the last match could not place (see [MatchState.unsure]).
 */
val TracksState.beatsPerMinute: BeatsPerMinute?
    get() {
        val match = match ?: return null
        val id = currentId ?: return null
        val part = PartId(id, section)
        val notPlaced = match.ofMarks(part) == null && part in match.unsure &&
            (id == match.reference || part !in match.matched)
        return heardBeats().takeUnless { notPlaced }
    }

/**
 * The BPM of the current track at the cursor as it is heard, which the panel shows and sets; null: not known, as
 * without a found beat or two marks, or without the Tempo tool. Also for a track that a match could not place.
 */
val TracksState.tempoBpm: Float?
    get() = heardBeats()?.bpm

/**
 * The tempo, in hundredths of a percent, at which the section at the cursor has [bpm], in hundredths of a BPM. Null: no
 * BPM is known, or the tempo would be outside the limits (see [limitedTempo]).
 */
internal fun TracksState.tempoAt(bpm: Int): Int? {
    val heard = tempoBpm ?: return null
    val tempos = limitedTempo(SLOWEST_TEMPO)..limitedTempo(FASTEST_TEMPO)
    return Tempos.at(sectionTempo, heard, bpm / 100.0).takeIf { it in tempos }
}

/** What − or + gives the section at the cursor: the next whole BPM, within the limits. Null: no BPM is known. */
internal fun TracksState.steppedTempo(faster: Boolean): Int? {
    val heard = tempoBpm ?: return null
    return limitedTempo(Tempos.at(sectionTempo, heard, Tempos.next(heard, faster).toDouble()))
}

/** The least and the most whole BPM that [tempoAt] takes. Null: no BPM is known. */
internal val TracksState.bpmLimits: IntRange?
    get() {
        // The BPM of a hundredth of a percent.
        val each = (tempoBpm ?: return null).toDouble() / sectionTempo
        val least = each * limitedTempo(SLOWEST_TEMPO)
        // As near as a typed number can be.
        return ceil(least - 0.005).toInt()..floor(each * limitedTempo(FASTEST_TEMPO) + 0.005).toInt()
    }

/**
 * The BPM of [reference] as it is heard: with sections, that of the one heard in the middle of the section [part] of
 * [current], or of the first with lines if that one has none. Null: it has no known beat.
 */
private fun TracksState.heardBpm(reference: Track, current: Track, part: SectionPart): Float? {
    val parts = reference.parts()
    val end = current.heardSections().first { part.first < it.end }.end
    val there = reference.sectionAt(current.ticksAt((part.first + end) / 2))
    return parts.sortedBy { it.id.section != there }.firstNotNullOfOrNull { its ->
        linesOf(its)?.takeIf { it.frames.isNotEmpty() }?.let { it.bpm * its.track.tempo / SAME_TEMPO }
    }
}

/** The BPM of the section at the cursor, and of the reference. Null: it has no known beat. */
private fun TracksState.heardBeats(): BeatsPerMinute? {
    val match = match?.takeIf { tool == Tool.Tempo } ?: return null
    val part = partAtCursor() ?: return null
    val current = part.track
    val reference = tracks.firstOrNull { it.id == match.reference }?.takeIf { it.id != current.id }
    val own = linesOf(part)?.takeIf { it.frames.isNotEmpty() } ?: return null
    val referenceBpm = reference?.let { heardBpm(it, checkNotNull(this.current), part) }
    val bpm = own.bpm * current.tempo / SAME_TEMPO
    val marks = match.ofMarks(part.id)
    val uneven = match.marked[part.id]?.takeIf {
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
 * What the marks of the section at the cursor ask for. Places are ticks of the time line. [next]: where a mark helps
 * most; null: nowhere, or **Match** was tapped since the marks changed. [unsure]: the middle of the earliest gap between
 * two marks whose count of beats is not sure; null: every count is sure. [beats]: the lines from the first mark to the
 * last.
 */
data class Marking(val next: Long?, val unsure: Long?, val beats: Int)

/** Of the current track at the cursor; null: that section has no mark, or there is no Tempo tool. */
val TracksState.marking: Marking?
    get() {
        val match = match?.takeIf { tool == Tool.Tempo } ?: return null
        val current = current ?: return null
        val part = partAtCursor() ?: return null
        val marked = match.marked[part.id] ?: return null
        val sound = part.track
        val seconds = sound.markSeconds()
        if (seconds.isEmpty()) {
            return null
        }
        // A place of the section once evened, on the map of the whole track: that of a part can be off.
        fun ticks(place: Double) = current.ticksAt(
            part.frameOf(sound.speedMap.unevened((place * current.sampleRate).roundToLong())),
        )
        val next = marked.next?.takeIf { match.told[part.id] != current.marks }
        val beats = ((seconds.last() - seconds.first()) * marked.beats.strongest.bpm / 60).roundToInt()
        return Marking(next?.let(::ticks), marked.unsure?.let(::ticks), beats)
    }

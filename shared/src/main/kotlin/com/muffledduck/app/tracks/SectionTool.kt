package com.muffledduck.app.tracks

import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TICKS_PER_SECOND
import kotlin.math.abs

/*
 * The sections of a track in the window (ADR 0023): **Split here**, **Join**, and the section that the cursor is in,
 * whose BPM, lines and marks are shown. Pure functions, but [SectionTool].
 */

/** **Split here** needs so many seconds of the edited sound on both sides. */
private const val SHORTEST_SECONDS = 2

/**
 * The cursor counts as in a section from this far before its start: 5 ms, as it is on a mark, well over what a frame
 * and a tick round off.
 */
private const val ON_START = TICKS_PER_SECOND / 200L

/**
 * The section [id] as a track of its own, [track]; [first] is the frame of the whole edited sound where it is first
 * heard, and [frameOf] gives that of each frame of [track].
 */
internal class SectionPart(val id: PartId, val first: Long, val track: Track, val frameOf: (Long) -> Long)

/**
 * Every section that is heard, in order of its number, each as a track of its own: as [alone] has it, or, where it
 * is heard in several runs, as by a repeat across a split, with what all of them have. A track without a split is its
 * one section.
 */
internal fun Track.parts(): List<SectionPart> {
    if (sections.isEmpty()) {
        return listOf(SectionPart(PartId(id), 0, this) { it })
    }
    val heard = heardSections()
    return heard.indices.distinctBy { heard[it].n }.sortedBy { heard[it].n }.map { i ->
        val section = heard[i]
        val n = section.n
        if (heard.count { it.n == n } > 1) {
            joinedRuns(n, section.first)
        } else {
            SectionPart(PartId(id, n), section.first, alone(heard, i)) { section.first + it }
        }
    }
}

/**
 * The section [n], heard first at [first], as every frame of the recording that any of its runs has, each once and in
 * the order of the recording: the marks count wherever they are heard, and what is found in them is in every run.
 */
private fun Track.joinedRuns(n: Int, first: Long): SectionPart {
    val from = if (n == 0) 0 else sections[n - 1].start
    // With the first frame of the next section, which the mark at the split needs.
    val to = sections.getOrNull(n)?.let { it.start + 1 } ?: recordedFrames
    val whole = EditedTime.pieces(recordedFrames, edits)
    val kept = mutableListOf<LongRange>()
    for (piece in whole.sortedBy { it.recorded }) {
        val start = maxOf(from, piece.recorded)
        val end = minOf(to, piece.recorded + piece.length)
        val last = kept.lastOrNull()
        if (start >= end) {
            continue
        }
        if (last != null && start <= last.last + 1) {
            kept[kept.lastIndex] = last.first..maxOf(last.last, end - 1)
        } else {
            kept.add(start..end - 1)
        }
    }
    // All else is cut, the last first, so that the frames of each cut are still those of the recording.
    val starts = listOf(0L) + kept.map { it.last + 1 }
    val ends = kept.map { it.first } + recordedFrames
    val cuts = starts.zip(ends).filter { (start, end) -> start < end }.asReversed()
        .map { (start, end) -> Edit(EditKind.Cut, FrameRange(start, end)) }
    val part = copy(
        tempo = tempoOf(n),
        sections = emptyList(),
        edits = cuts,
        numFrames = kept.sumOf { it.last - it.first + 1 },
        start = ticksAt(first),
    )
    val own = EditedTime.pieces(recordedFrames, cuts)
    return SectionPart(PartId(id, n), first, part) { frame ->
        val piece = own.lastOrNull { frame >= it.first } ?: own.first()
        val recorded = piece.recorded + (frame - piece.first).coerceIn(0, piece.length - 1)
        // Where it is heard first.
        val there = whole.first { recorded >= it.recorded && recorded < it.recorded + it.length }
        there.first + recorded - there.recorded
    }
}

/**
 * Where the cursor at [cursor] goes when [next] replaces [former] with other tempos: to the same place of the sound, and
 * not into another section. Null: it stays, as where there is no sound.
 */
internal fun cursorAfter(former: Track, next: Track, cursor: Long): Long? {
    val frame = former.frameAt(cursor)
    if (frame < 0 || frame > former.numFrames) {
        return null
    }
    val at = next.ticksAt(frame)
    val heard = former.heardSections()
    val section = heard.firstOrNull { cursor + ON_START < former.ticksAt(it.end) } ?: heard.last()
    // A shorter sound can bring the cursor as near to the next start as counts as on it.
    return if (section === heard.last()) at else minOf(at, next.ticksAt(section.end) - ON_START - 1)
}

/** The section of the current track that [cursor] is in; 0 without a current track or a split. */
internal fun TracksState.sectionAtCursor(cursor: Long): Int {
    val track = current?.takeIf { it.sections.isNotEmpty() } ?: return 0
    return track.sectionAt(cursor + ON_START)
}

/** The section of the current track at the cursor, [TracksState.section]; null: there is no current track. */
internal fun TracksState.partAtCursor(): SectionPart? {
    val parts = current?.parts() ?: return null
    return parts.firstOrNull { it.id.section == section } ?: parts.first()
}

/** The tempo of the section at the cursor, which the panel shows and sets, in hundredths of a percent. */
internal val TracksState.sectionTempo: Int get() = current?.tempoOf(section) ?: 0

/** [tempo] for the section at the cursor, as near as the limits allow. 0 without a current track. */
internal fun TracksState.limitedTempo(tempo: Int): Int = current?.withTempo(section, tempo)?.tempoOf(section) ?: 0

/** How many sections of this track are heard: 1 without a split. */
internal val Track.sectionCount: Int get() = if (sections.isEmpty()) 1 else heardSections().distinctBy { it.n }.size

/** The section at the cursor is the [number]th, from 1, of the [of] that are heard. */
internal class SectionNumber(val number: Int, val of: Int)

/** Of the current track; null: only one of its sections is heard, as without a split. */
internal val TracksState.sectionNumber: SectionNumber?
    get() {
        val numbers = current?.heardSections()?.map { it.n }?.distinct()?.sorted() ?: return null
        return SectionNumber(numbers.indexOf(section) + 1, numbers.size).takeIf { numbers.size > 1 }
    }

/** The current track, if its sections can be changed: with the Tempo tool, and nothing plays. */
private fun TracksState.splittable(): Track? =
    current?.takeIf { tool == Tool.Tempo && ready && !playing && it.recording.file !in unopened }

/**
 * The frame of the recording where **Split here** splits the current track with the cursor at [cursor]: that of the mark
 * that the cursor is on, or of the sound at the cursor. Null: it is disabled.
 */
internal fun TracksState.splitPlace(cursor: Long): Long? {
    val track = splittable() ?: return null
    val pieces = EditedTime.pieces(track.recordedFrames, track.edits)
    val mark = markAt(cursor)
    val frame: Long
    val recorded: Long
    if (mark == null) {
        frame = track.frameAt(cursor)
        val piece = pieces.firstOrNull { frame >= it.first && frame < it.first + it.length } ?: return null
        recorded = piece.recorded + frame - piece.first
    } else {
        recorded = mark
        // In the copy that the cursor is on.
        frame = pieces.filter { mark >= it.recorded && mark < it.recorded + it.length }
            .map { it.first + mark - it.recorded }
            .minBy { abs(track.ticksAt(it) - cursor) }
    }
    return recorded.takeIf { track.canSplitAt(recorded, frame) }
}

/**
 * Whether **Split here** can split this track at [mark], a frame of the recording that the cursor finds at [frame] of
 * the edited sound: 2 seconds from the ends and from every start.
 */
internal fun Track.canSplitAt(mark: Long, frame: Long): Boolean {
    val shortest = SHORTEST_SECONDS.toLong() * sampleRate
    val starts = heardSections().drop(1).map { it.first }
    return sections.size < MAX_SECTIONS && frame >= shortest && numFrames - frame >= shortest &&
        starts.none { abs(frame - it) < shortest } && splitsAt(mark, shortest)
}

/**
 * Whether splitting at [mark], a frame of the recording, with a mark there first, changes the track, and leaves every
 * start that this adds to what is heard, in every copy, [shortest] frames or more from the ends and from the others.
 */
private fun Track.splitsAt(mark: Long, shortest: Long): Boolean {
    val marked = if (mark in marks) this else withMark(mark)
    val next = marked.split(mark)
    // Without room for a mark, or with no section to add.
    if (mark !in marked.marks || next == marked) {
        return false
    }
    val former = heardSections().drop(1).map { it.first }.toSet()
    val starts = next.heardSections().drop(1).map { it.first }
    return starts.filter { it !in former }.all { added ->
        added >= shortest && numFrames - added >= shortest &&
            starts.none { it != added && abs(it - added) < shortest }
    }
}

/** Where the cursor is on the start of section [to], which **Join** joins with [from], the one heard before it. */
private class Joint(val from: Int, val to: Int)

private fun TracksState.jointAt(cursor: Long): Joint? {
    val track = splittable()?.takeIf { it.sections.isNotEmpty() } ?: return null
    return track.heardSections().zipWithNext()
        .filter { (before, after) -> after.n > before.n }
        .firstOrNull { (_, after) -> abs(track.ticksAt(after.first) - cursor) <= ON_START }
        ?.let { (before, after) -> Joint(before.n, after.n) }
}

/**
 * The number, as [sectionNumber] counts, of the section that **Join with section n** joins with, with the cursor at
 * [cursor]; null: the cursor is on no start, or something plays.
 */
internal fun TracksState.joinsWith(cursor: Long): Int? {
    val joint = jointAt(cursor) ?: return null
    return current?.heardSections()?.map { it.n }?.distinct()?.sorted()?.indexOf(joint.from)?.plus(1)
}

/** These, after the section [n] of the track [track] was split: both halves as that one was. */
private fun Set<PartId>.afterSplit(track: Int, n: Int): Set<PartId> {
    val moved = mapTo(mutableSetOf()) { if (it.track == track && it.section > n) PartId(track, it.section + 1) else it }
    if (PartId(track, n) in this) {
        moved.add(PartId(track, n + 1))
    }
    return moved
}

/** These, after the section [n] of the track [track] was joined with the one before, which stays as it was. */
internal fun Set<PartId>.afterJoin(track: Int, n: Int): Set<PartId> =
    filter { it != PartId(track, n) }
        .mapTo(mutableSetOf()) { if (it.track == track && it.section > n) PartId(track, it.section - 1) else it }

/**
 * **Split here** and **Join** (ADR 0023), for the current track, with the Tempo tool: each is one step. Splitting
 * changes no sound; joining two tempos does, as the first one goes on. Main thread.
 */
internal class SectionTool(private val window: ToolWindow) {
    /** At [cursor], with a mark there first if there is none. Nothing where [splitPlace] gives none. */
    fun split(cursor: Long) {
        val s = window.state
        val mark = s.splitPlace(cursor) ?: return
        val track = checkNotNull(s.current)
        val marked = if (mark in track.marks) track else track.withMark(mark)
        val next = marked.split(mark)
        if (next == marked) {
            return
        }
        val n = track.sections.count { it.start < mark }
        window.change(listOf(Changed(next, null)), null, s.view, null)
        window.show(window.state.copy(sectionsByHand = window.state.sectionsByHand.afterSplit(track.id, n)))
    }

    /**
     * Joins the section that starts at [cursor] with the one heard before it, and any cut away between the two. Where
     * the track would end after 31 minutes, nothing changes, and that is said.
     */
    fun join(cursor: Long) {
        val s = window.state
        val joint = s.jointAt(cursor) ?: return
        val track = checkNotNull(s.current)
        var next = track
        var byHand = s.sectionsByHand
        for (n in joint.to downTo joint.from + 1) {
            val joined = next.joined(n)
            if (joined == next) {
                window.show(s.copy(evenSaid = EvenSaid.NoRoom(track.id)))
                return
            }
            next = joined
            byHand = byHand.afterJoin(track.id, n)
        }
        val view = viewAfter(s, next)
        window.change(listOf(Changed(next, null)), null, view, null)
        window.show(window.state.copy(sectionsByHand = byHand))
    }
}

/** The view once [next] replaces its track: a whole view stays whole. */
internal fun viewAfter(s: TracksState, next: Track): FrameRange =
    if (s.view == FrameRange(0, s.whole)) {
        FrameRange(0, Placing.whole(s.tracks.map { if (it.id == next.id) next else it }))
    } else {
        s.view
    }

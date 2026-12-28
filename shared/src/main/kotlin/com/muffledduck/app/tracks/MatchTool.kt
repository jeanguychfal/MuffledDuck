package com.muffledduck.app.tracks

import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.model.TimeLine
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** A largest distance above this is said: the match is one "on average" (ADR 0019). In seconds. */
private const val ON_AVERAGE = 0.05f

/** Two BPM this near are the same, to a float's precision. */
private const val AS_NEAR = 0.1001f

/** What the last tap on Match did, until something else is done. */
sealed interface MatchSaid {
    /** The reference that was chosen or kept has no clear beat: nothing is done. */
    data class NoBeatInReference(val id: Int) : MatchSaid

    /** No track has a clear beat: nothing is done. */
    data object NoBeat : MatchSaid

    /**
     * [matched]: the tracks that are now at the beats of the reference. [apart]: the largest distance of their beats, in
     * seconds, if it is more than 0.05: "on average". Left as they were: [noBeat], without a clear beat or not sure;
     * [byHand], set by hand; [noRoom], which would end after 31 minutes.
     */
    data class Done(
        val matched: List<Int>,
        val apart: Float?,
        val noBeat: List<Int>,
        val byHand: List<Int>,
        val noRoom: List<Int>,
    ) : MatchSaid
}

/**
 * Of **Match**, kept while the window is open (ADR 0019). [reference]: the track that the others are matched to; null:
 * there is none, with fewer than two tracks. [chosen]: the user chose it. [percent]: how far the search for the beats is
 * that a tap waits for; null: nothing is waited for. [found]: the beats of each track at the last tap. [matched]: the
 * lines that the match of each track used. [unsure]: the tracks that the last match of each could not place.
 *
 * With the Tempo tool, and empty or null without it (ADR 0022): [lines], those of each track whose search has ended,
 * none of them in a track without a clear beat; [finding], how far the search of all tracks is, in percent, while the
 * lines of one are still to come. Read them with [linesOf] and [findingBeats].
 */
data class MatchState(
    val reference: Int? = null,
    val chosen: Boolean = false,
    val percent: Int? = null,
    val found: Map<Int, FoundBeats> = emptyMap(),
    val matched: Map<Int, BeatMatch> = emptyMap(),
    val said: MatchSaid? = null,
    val unsure: Set<Int> = emptySet(),
    val lines: Map<Int, BeatLines> = emptyMap(),
    val finding: Int? = null,
)

/** **Match** can be tapped. */
val TracksState.canMatch: Boolean
    get() = tool == Tool.Tempo && ready && tracks.count { it.recording.file !in unopened } >= 2

/**
 * The beats of the track [id] as they are found: from the search, and until it has said, from the last tap. Null: not
 * known. Only the search says that there is no clear beat: what a tap found may be of the sound before an edit.
 */
private fun MatchState.own(id: Int): BeatLines? =
    lines[id] ?: found[id]?.strongest?.takeIf { it.frames.isNotEmpty() }

/**
 * The lines of the track [id], in frames of its recording (ADR 0022): those that a match used, else those found. Empty:
 * the track was searched and has no clear beat. Null: none are to be drawn, as without the Tempo tool, or while the track
 * is still being searched ([findingBeats]), or when its file cannot be read.
 */
internal fun TracksState.linesOf(id: Int): BeatLines? {
    val match = match?.takeIf { tool == Tool.Tempo } ?: return null
    val used = if (id == match.reference) match.matched[currentId]?.reference else match.matched[id]?.track
    return used ?: match.own(id)
}

/**
 * How far the search for the beats of all tracks is, in percent; null: no lines are still to come, no Tempo tool, or a
 * take, an export or a save has stopped the search.
 */
val TracksState.findingBeats: Int?
    get() = match?.finding?.takeIf { tool == Tool.Tempo && !blocked && !exporting && !saving }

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
        val matched = match.matched[current.id]
        val theirs = (matched?.reference ?: match.own(reference))?.takeIf { it.frames.isNotEmpty() }
        val ours = if (current.id == reference) {
            null
        } else {
            (matched?.track ?: match.own(current.id))?.takeIf { it.frames.isNotEmpty() }
        }
        return if (theirs == null && ours == null) null else ShownLines(reference, theirs, ours)
    }

/**
 * The BPM of the current track as it is heard. [reference] and [referenceBpm]: those of the reference, in the same
 * count; null: the current track is the reference, or the reference has no clear beat. [asReference]: the two are
 * within 0.1.
 */
data class BeatsPerMinute(
    val bpm: Float,
    val reference: Int? = null,
    val referenceBpm: Float? = null,
    val asReference: Boolean = false,
)

/**
 * What the second line can say of the current track; null: nothing, as without a clear beat or before a match. A track
 * that the last match could not place has its beats said again once its tempo is set by hand.
 */
val TracksState.beatsPerMinute: BeatsPerMinute?
    get() {
        val match = match?.takeIf { tool == Tool.Tempo } ?: return null
        val current = current ?: return null
        val reference = tracks.firstOrNull { it.id == match.reference }?.takeIf { it.id != current.id }
        val pair = match.matched[current.id].takeIf { reference != null }
        val own = pair?.track ?: match.found[current.id]?.strongest
        if (own == null || own.frames.isEmpty() || (pair == null && current.id in match.unsure && current.id !in byHand)) {
            return null
        }
        var bpm = own.bpm * current.tempo / SAME_TEMPO
        val theirs = reference?.let { pair?.reference ?: match.found[it.id]?.strongest }
        if (reference == null || theirs == null || theirs.frames.isEmpty()) {
            return BeatsPerMinute(bpm)
        }
        val referenceBpm = theirs.bpm * reference.tempo / SAME_TEMPO
        if (pair == null) {
            // Not matched: the two may be counted differently. The count of the reference is the nearest.
            bpm *= 2f.pow(log2(referenceBpm / bpm).roundToInt())
        }
        return BeatsPerMinute(bpm, reference.id, referenceBpm, abs(bpm - referenceBpm) <= AS_NEAR)
    }

/** What the step of one tap on Match is known by: each is one of its own. */
internal data class MatchUse(val press: Int)

/**
 * **Match** (ADR 0019): one tap puts all tracks at the tempo and on the beats of the reference, except those set by
 * hand, the current one excepted. The rules, without sound: which track is the reference, which ones change, what is
 * said. Main thread.
 */
internal class MatchTool(private val window: ToolWindow, private val search: BeatSearch) {
    /** The reference that the user chose, or that of the last match. */
    private var kept: Int? = null
    private var chosen = false

    /** A tap waits for the beats. */
    private var waiting = false

    private var press = 0

    /**
     * Of each track in [MatchState.found], the rises it was found in: they stand for the sound of its file. They follow
     * the copies that a save makes; a sound that is written anew, or brought back by Undo, has others or none.
     */
    private var foundIn: Map<Int, FloatArray> = emptyMap()

    /** The Tempo tool has opened. */
    fun opened() {
        val s = window.state
        if (s.match == null) {
            window.show(s.copy(match = MatchState()))
        }
    }

    fun setReference(id: Int) {
        val s = window.state
        val match = s.match ?: return
        if (s.tool != Tool.Tempo || !s.ready || s.tracks.none { it.id == id && it.recording.file !in s.unopened }) {
            return
        }
        // The lines of a match are those of its reference.
        val same = id == match.reference
        kept = id
        chosen = true
        window.show(
            s.copy(
                match = match.copy(
                    reference = id,
                    chosen = true,
                    matched = if (same) match.matched else emptyMap(),
                    unsure = if (same) match.unsure else emptySet(),
                    said = if (same) match.said else null,
                ),
            ),
        )
    }

    fun match() {
        val s = window.state
        if (!s.canMatch) {
            return
        }
        val match = s.match ?: return
        window.pause()
        search.retry()
        waiting = true
        window.show(window.state.copy(match = match.copy(percent = 0, said = null), problem = null))
        advance()
    }

    /** Gives the tap up: nothing has changed. */
    fun giveUp() {
        val s = window.state
        if (s.match?.percent == null) {
            return
        }
        waiting = false
        search.giveUpWork()
        window.show(s.copy(match = s.match?.copy(percent = null)))
    }

    /** The window closes. */
    fun close() {
        waiting = false
        kept = null
        chosen = false
        foundIn = emptyMap()
        search.clear()
    }

    /** [next] with what follows from it, from [previous] on. Pure but for what is kept of the reference. */
    fun shown(previous: TracksState, next: TracksState): TracksState {
        var match = ofTheSounds(next.match ?: return next, next.tracks)
        val before = previous.match
        val changed = previous.tracks != next.tracks || previous.currentId != next.currentId ||
            previous.tool != next.tool
        if (changed && match.said === before?.said) {
            match = match.copy(said = null)
        }
        if (previous.tracks != next.tracks) {
            val edits = previous.tracks.associate { it.id to it.edits }
            val same = next.tracks.filter { edits[it.id] == it.edits }.map { it.id }.toSet()
            val edited = next.tracks.map { it.id }.filter { it in edits && it !in same }.toSet()
            // The lines of a match are those of the sounds that it had: after an edit, they are searched again.
            val matched = if (match.reference in edited) emptyMap() else match.matched - edited
            match = match.copy(unsure = match.unsure intersect same, matched = matched)
        }
        val reference = referenceOf(next)
        // Gone with the reference of the match: its lines.
        if (before?.reference != null && next.tracks.none { it.id == before.reference }) {
            match = match.copy(matched = emptyMap())
        }
        return next.copy(match = searched(next, match.copy(reference = reference, chosen = chosen && reference == kept)))
    }

    /** [match] with the lines that the search has for the tracks of [s] as they are, and how far it is. */
    private fun searched(s: TracksState, match: MatchState): MatchState {
        if (s.tool != Tool.Tempo) {
            return match.copy(lines = emptyMap(), finding = null)
        }
        val usable = s.tracks.filter { it.recording.file !in s.unopened }
        val lines = usable
            .mapNotNull { t -> search.foundOf(t.recording.file, t.edits)?.let { t.id to it.strongest } }
            .toMap()
        val files = usable.map { it.recording.file }.distinct().filterNot(search::failed)
        val waiting = usable.any { it.id !in lines && !search.failed(it.recording.file) }
        val percent = if (waiting) minOf(99, files.sumOf(search::reached) / maxOf(1, files.size) / 10) else null
        return match.copy(lines = lines, finding = percent)
    }

    /** The search has gone further: the state shows what it has now. */
    fun searched() {
        advance()
        window.show(window.state)
    }

    /**
     * [match] without what was found in another sound than the one that its track has in [tracks]. The lines of a match
     * are of two sounds: with that of the reference, all go.
     */
    private fun ofTheSounds(match: MatchState, tracks: List<Track>): MatchState {
        val stale = tracks
            .filter { it.id in match.found && search.risesOf(it.recording.file) !== foundIn[it.id] }
            .map { it.id }
            .toSet()
        if (stale.isEmpty()) {
            return match
        }
        return match.copy(
            found = match.found - stale,
            matched = if (match.reference in stale) emptyMap() else match.matched - stale,
            unsure = match.unsure - stale,
        )
    }

    /** The sounds that a tap, or the open tool, wants searched: the current track and the reference first. */
    fun wanted(s: TracksState): List<Recorded> {
        val first = listOfNotNull(s.currentId, s.match?.reference)
        return s.tracks
            .filter { it.recording.file !in s.unopened }
            .sortedBy { track -> first.indexOf(track.id).let { if (it < 0) first.size else it } }
            .map { Recorded(it.recording.file, it.sampleRate, it.recordedFrames, it.edits) }
            .distinct()
    }

    private fun referenceOf(s: TracksState): Int? {
        if (s.tracks.size < 2) {
            return null
        }
        val usable = s.tracks.filter { it.recording.file !in s.unopened }
        return usable.firstOrNull { it.id == kept }?.id ?: usable.firstOrNull { it.id != s.currentId }?.id
    }

    /** While a tap waits: says how far the search is, and matches once every file is searched. */
    fun advance() {
        if (!waiting) {
            return
        }
        val s = window.state
        val match = s.match ?: return
        val files = wanted(s).distinctBy { it.file }
        val percent = minOf(99, files.sumOf { search.reached(it.file) } / maxOf(1, files.size) / 10)
        if (percent > (match.percent ?: 0)) {
            window.show(s.copy(match = match.copy(percent = percent)))
        }
        if (files.all { search.risesOf(it.file) != null || search.failed(it.file) }) {
            compute()
        }
    }

    /** What a match is worked out of. */
    private class Asked(
        val tracks: List<Track>,
        val usable: List<Track>,
        val rises: Map<java.io.File, FloatArray>,
        val currentId: Int,
        /** The reference that must be used; null: the first with a clear beat. */
        val kept: Int?,
        val byHand: Set<Int>,
    )

    private class Worked(
        /** Null: none has a clear beat. */
        val reference: Int?,
        val said: MatchSaid,
        val changed: List<Track>,
        val found: Map<Int, FoundBeats>,
        val matched: Map<Int, BeatMatch>,
    )

    private fun compute() {
        val s = window.state
        val usable = s.tracks.filter { it.recording.file !in s.unopened }
        val asked = Asked(
            tracks = s.tracks,
            usable = usable.filter { search.risesOf(it.recording.file) != null },
            rises = usable.mapNotNull { t -> search.risesOf(t.recording.file)?.let { t.recording.file to it } }.toMap(),
            currentId = s.currentId ?: return,
            kept = kept?.takeIf { id -> usable.any { it.id == id } },
            byHand = s.byHand,
        )
        val gone = usable.filter { search.failed(it.recording.file) }.map { it.recording.name }.distinct()
        // Asked once: a search that goes on must not ask again.
        waiting = false
        search.work({ worked(it, asked) }) { apply(asked, it, gone) }
    }

    /** Worker thread. */
    private fun worked(engine: BeatEngine, asked: Asked): Worked {
        val found = asked.usable.associate { track ->
            val beats = engine.beats(
                asked.rises.getValue(track.recording.file),
                track.sampleRate,
                EditedTime.pieces(track.recordedFrames, track.edits),
            )
            track.id to (beats ?: NO_BEATS)
        }
        fun clear(id: Int) = found[id]?.strongest?.frames?.isNotEmpty() == true
        // A kept reference that cannot be read is not replaced.
        if (asked.kept != null && asked.kept !in found) {
            return Worked(asked.kept, MatchSaid.Done(emptyList(), null, emptyList(), emptyList(), emptyList()),
                emptyList(), found, emptyMap())
        }
        val reference = asked.kept
            ?: asked.usable.firstOrNull { it.id != asked.currentId && clear(it.id) }?.id
        if (reference != null && !clear(reference)) {
            return Worked(reference, MatchSaid.NoBeatInReference(reference), emptyList(), found, emptyMap())
        }
        if (reference == null && asked.usable.none { clear(it.id) }) {
            return Worked(null, MatchSaid.NoBeat, emptyList(), found, emptyMap())
        }
        // With a clear beat in the current track only, there is nothing to match to: the others are named.
        val others = asked.usable.filter { it.id != reference && (reference != null || !clear(it.id)) }
        val (byHand, targets) = others.partition { it.id != asked.currentId && it.id in asked.byHand }
        val theirs = asked.tracks.firstOrNull { it.id == reference }
        val matched = mutableMapOf<Int, BeatMatch>()
        val changed = mutableListOf<Track>()
        val noBeat = mutableListOf<Int>()
        val noRoom = mutableListOf<Int>()
        for (track in targets) {
            val match = theirs?.takeIf { clear(track.id) }?.let {
                engine.match(placed(it, found.getValue(it.id)), placed(track, found.getValue(track.id)))
            }
            if (match == null) {
                noBeat.add(track.id)
                continue
            }
            val start = (match.startSeconds * TICKS_PER_SECOND).roundToLong().coerceAtLeast(0)
            val next = track.copy(tempo = match.tempo, start = start)
            if (next.end > TimeLine.LONGEST) {
                noRoom.add(track.id)
                continue
            }
            matched[track.id] = match
            if (next != track) {
                changed.add(next)
            }
        }
        val apart = matched.values.maxOfOrNull { it.apart }?.takeIf { it > ON_AVERAGE }
        val said = MatchSaid.Done(matched.keys.toList(), apart, noBeat, byHand.map { it.id }, noRoom)
        return Worked(reference, said, changed, found, matched)
    }

    private fun placed(track: Track, beats: FoundBeats) =
        PlacedBeats(beats, track.tempo, track.start.toDouble() / TICKS_PER_SECOND)

    private fun apply(asked: Asked, worked: Worked?, gone: List<String>) {
        val s = window.state
        val before = s.match ?: return
        if (worked == null || s.tracks != asked.tracks) {
            window.show(s.copy(match = before.copy(percent = null)))
            return
        }
        // Ready again, for the step.
        window.show(s.copy(match = before.copy(percent = null)))
        // The reference of this match is kept for the next ones.
        val sameReference = worked.reference == before.reference
        if (worked.reference != null) {
            kept = worked.reference
        }
        if (worked.changed.isNotEmpty()) {
            val current = checkNotNull(window.state.current)
            val next = window.state.tracks.map { t -> worked.changed.find { it.id == t.id } ?: t }
            val whole = Placing.whole(next)
            val state = window.state
            val view = if (state.view == FrameRange(0, state.whole)) FrameRange(0, whole) else state.view
            // The current track first, so that the step is its own, and Undo keeps it.
            val changes = listOf(next.first { it.id == current.id }) + worked.changed.filter { it.id != current.id }
            window.change(changes.map { Changed(it, null) }, null, view, MatchUse(++press))
        }
        val after = window.state
        val done = worked.said as? MatchSaid.Done
        // What was tried now replaces what was known of these tracks; a track set by hand keeps its own.
        val tried = (done?.run { matched + noBeat + noRoom } ?: emptyList()).toSet()
        val old = if (sameReference) before.matched.filterKeys { it !in tried } else emptyMap()
        val unsure = if (sameReference) before.unsure - tried else emptySet()
        foundIn = asked.tracks
            .filter { it.id in worked.found }
            .associate { it.id to asked.rises.getValue(it.recording.file) }
        window.show(
            after.copy(
                byHand = after.byHand - worked.matched.keys,
                problem = gone.takeIf { it.isNotEmpty() }?.let { TracksProblem.SoundGone(it.joinToString(", ")) },
                match = checkNotNull(after.match).copy(
                    reference = worked.reference ?: after.match.reference,
                    found = worked.found,
                    matched = old + worked.matched,
                    unsure = unsure + (done?.noBeat ?: emptyList()),
                    said = worked.said,
                ),
            ),
        )
    }
}

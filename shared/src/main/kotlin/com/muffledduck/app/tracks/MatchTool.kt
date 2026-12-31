package com.muffledduck.app.tracks

import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.model.TimeLine
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToLong

/** A largest distance of a section above this is said: the match is one "on average" (ADR 0019). In seconds. */
private const val ON_AVERAGE = 0.05f

/** The period that two marks alone should come near to, without a reference: that of 100 BPM. In seconds. */
private const val LIKELY_PERIOD = 0.6

/** A match that gives a tempo under or over these is told (design 010), in hundredths of a percent. */
private const val SMALLEST_USUAL = SAME_TEMPO * 9 / 10
private const val LARGEST_USUAL = SAME_TEMPO * 11 / 10

/** What the last tap on Match did, until something else is done. */
sealed interface MatchSaid {
    /** The reference that was chosen or kept has no clear beat: nothing is done. */
    data class NoBeatInReference(val id: Int) : MatchSaid

    /** No track has a clear beat: nothing is done. */
    data object NoBeat : MatchSaid

    /**
     * [matched]: the tracks that are now at the beats of the reference. Left as they were: [noBeat], without a clear beat or not sure; [noRoom], which would
     * end after 31 minutes. [onBeat]: without a found beat and with one mark, only moved so that the mark is on a line
     * of the reference; they are not in [matched]. [sections]: of each section that was matched in a track with
     * sections, the largest distance of a beat from its place. [partly]: those of [matched] with a section that was
     * left as it was, because another one is heard again before it: *Save this sound* first.
     */
    data class Done(
        val matched: List<Int>,
        val noBeat: List<Int>,
        val noRoom: List<Int>,
        val onBeat: List<Int> = emptyList(),
        val sections: Map<PartId, Float> = emptyMap(),
        val partly: List<Int> = emptyList(),
    ) : MatchSaid
}

/** The tempo, in hundredths of a percent, that a match has given the track [id], or a section of it. */
internal class LargeChange(val id: Int, val tempo: Int)

/**
 * The large change that [done] is warned of: that of the current track, of its section at the cursor, else the one
 * furthest from the recording's own tempo. Null: no tempo of a match is under 90% or over 110%.
 */
internal fun TracksState.largeChange(done: MatchSaid.Done): LargeChange? {
    val changes = tracks.filter { it.id in done.matched }.flatMap { track ->
        if (track.sections.isEmpty()) {
            listOf(LargeChange(track.id, track.tempo))
        } else {
            done.sections.keys.filter { it.track == track.id && (track.id != currentId || it.section == section) }
                .map { LargeChange(track.id, track.tempoOf(it.section)) }
        }
    }.filter { it.tempo < SMALLEST_USUAL || it.tempo > LARGEST_USUAL }
    return changes.firstOrNull { it.id == currentId } ?: changes.maxByOrNull { abs(it.tempo - SAME_TEMPO) }
}

/** The largest distance of a section that [done] says: of the current track, that of its section at the cursor. */
internal fun TracksState.apartOf(done: MatchSaid.Done): Float? {
    val told = done.sections.filterKeys { it.track != currentId || it.section == section }.values
    return told.filter { it > ON_AVERAGE }.maxOrNull()
}

/**
 * Of **Match**, kept while the window is open (ADR 0019). [reference]: the track that leads, which the others are
 * matched to (ADR 0024); null: there is none, with fewer than two tracks. [chosen]: the user chose it. [percent]: how far the search for the beats is
 * that a tap waits for; null: nothing is waited for. [found]: the beats of each track at the last tap. [matched]: the
 * lines that the match of each track used. [unsure]: the tracks that the last match of each could not place.
 *
 * All that is of the beats is of each section (ADR 0023), known by its [PartId]; a track without a split is one.
 *
 * With the Tempo tool, and empty or null without it (ADR 0022): [lines], those of each section whose search has ended,
 * none of them in a track without a clear beat; [finding], how far the search of all tracks is, in percent, while the
 * lines of one are still to come. Read them with [linesOf] and [findingBeats].
 *
 * Also with the Tempo tool only: [marked], what the marks of each track that has some give. [told]: the marks of each
 * track as the last tap that matched it, or another one to it, had them: no place for the next one is named until they
 * change (see [marking]). [lanes]: see [LaneState].
 */
data class MatchState(
    val reference: Int? = null,
    val chosen: Boolean = false,
    val percent: Int? = null,
    val found: Map<PartId, FoundBeats> = emptyMap(),
    val matched: Map<PartId, BeatMatch> = emptyMap(),
    val said: MatchSaid? = null,
    val unsure: Set<PartId> = emptySet(),
    val lines: Map<PartId, BeatLines> = emptyMap(),
    val finding: Int? = null,
    val marked: Map<PartId, MarkedLines> = emptyMap(),
    val told: Map<PartId, List<Long>> = emptyMap(),
    /** With the Tempo tool, what the lane of each track says; none while the beats are searched. */
    val lanes: Map<Int, LaneState> = emptyMap(),
)

/** **Match** can be tapped. */
val TracksState.canMatch: Boolean
    get() = tool == Tool.Tempo && ready && tracks.count { it.recording.file !in unopened } >= 2

/**
 * How far the search for the beats of all tracks is, in percent; null: no lines are still to come, no Tempo tool, or
 * something has stopped the search: a take, an export, a save, an opening or an edit.
 */
val TracksState.findingBeats: Int?
    get() = match?.finding?.takeIf { tool == Tool.Tempo && !blocked && !exporting && !saving && !busy && !opening }

/** What the step of one tap on Match is known by: each is one of its own. */
internal data class MatchUse(val press: Int)

/**
 * **Match all** (ADR 0024): one tap puts all the other tracks on the beats of the one that leads, which never changes:
 * a track without sections line by line, one with sections at a tempo for each. The rules, without sound: which track
 * leads, which ones change, what is said. Main thread.
 */
internal class MatchTool(private val window: ToolWindow, private val search: BeatSearch) {
    /** The leader that the user chose, or that of the last match. */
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

    /** What [BeatSearch.marked] gave each track, and out of what: it is asked again only when that changes. */
    private val markedOf = mutableMapOf<PartId, Pair<Marks, MarkedLines?>>()

    /** What each lane says, and out of what: it is worked out again only when that changes. */
    private val laneOf = mutableMapOf<Int, Pair<List<Any?>, LaneState>>()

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
        val usable = s.tracks.any { it.id == id && it.recording.file !in s.unopened }
        if (s.tool != Tool.Tempo || !s.ready || !usable) {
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
        markedOf.clear()
        laneOf.clear()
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
            // What the beats of a track and of its sections are found in; a tempo alone changes none.
            fun sound(track: Track) = Triple(track.edits, track.marks, track.sections.map { it.start })
            val before = previous.tracks.associate { it.id to sound(it) }
            val same = next.tracks.filter { before[it.id] == sound(it) }.map { it.id }.toSet()
            // A track that a match could not place says its beats again once its tempo has changed.
            fun tempos(track: Track) = track.tempo to track.sections.map { it.tempo }
            val former = previous.tracks.associate { it.id to tempos(it) }
            val placeable = next.tracks.filter { it.id in same && former[it.id] == tempos(it) }.map { it.id }.toSet()
            val edited = next.tracks.map { it.id }.filter { it in before && it !in same }.toSet()
            // The lines of a match are those of the sounds, the marks and the sections that it had.
            val matched = if (match.reference in edited) {
                emptyMap()
            } else {
                match.matched.filterKeys { it.track !in edited }
            }
            match = match.copy(unsure = match.unsure.filter { it.track in placeable }.toSet(), matched = matched)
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
            return match.copy(lines = emptyMap(), finding = null, marked = emptyMap(), lanes = emptyMap())
        }
        val usable = s.tracks.filter { it.recording.file !in s.unopened }
        val parts = usable.associate { it.id to it.parts() }
        val sounds = parts.values.flatten()
        val lines = sounds
            .mapNotNull { part ->
                search.foundOf(part.track.recording.file, part.track.edits)?.let { part.id to it.strongest }
            }
            .toMap()
        val files = usable.map { it.recording.file }.distinct().filterNot(search::failed)
        val waiting = sounds.any { it.id !in lines && !search.failed(it.track.recording.file) }
        val percent = if (waiting) minOf(99, files.sumOf(search::reached) / maxOf(1, files.size) / 10) else null
        val marked = markedIn(s, match, parts, lines)
        val lanes = if (percent != null) emptyMap() else lanesIn(s, match, lines, marked)
        return match.copy(lines = lines, finding = percent, marked = marked, lanes = lanes)
    }

    /** A stretch of a track that is heard as one section, as a track of its own, with its found beats. */
    private class Run(val heard: HeardSection, val track: Track, val found: FoundBeats)

    /** The runs of [track]; null: the beats of one are not found. */
    private fun runsOf(track: Track): List<Run>? {
        val heard = if (track.sections.isEmpty()) listOf(HeardSection(0, 0, track.numFrames)) else track.heardSections()
        return heard.indices.map { i ->
            val alone = track.alone(heard, i)
            Run(heard[i], alone, search.foundOf(alone.recording.file, alone.edits) ?: return null)
        }
    }

    /** The lane of each track of [s], see [LaneState]. It needs no tap: an opened project has them too. */
    private fun lanesIn(
        s: TracksState,
        match: MatchState,
        lines: Map<PartId, BeatLines>,
        marked: Map<PartId, MarkedLines>,
    ): Map<Int, LaneState> {
        val leader = s.tracks.firstOrNull { it.id == match.reference } ?: return emptyMap()
        val theirs = runsOf(leader) ?: return emptyMap()
        val pulse = leader.parts().firstNotNullOfOrNull { part ->
            val own = marked[part.id]?.beats?.strongest?.takeIf { it.frames.isNotEmpty() }
            pulseOf(part, own ?: lines[part.id])
        }

        /** The known beats of [run] of [track] as they are heard, and the place whose count is not sure. */
        fun known(track: Track, run: Run, all: List<Run>): Pair<FoundBeats, Double?> {
            val marks = marksOf(run.track, run.found, pulse)
                ?: return run.found.evened(run.track, known = true) to null
            // A section that is heard once has been asked already, with the period of the one beside it.
            val once = all.count { it.heard.n == run.heard.n } == 1
            val asked = marked[PartId(track.id, run.heard.n)]?.takeIf { once } ?: marks.ask(run.track, search::marked)
            return (asked?.known ?: NO_BEATS) to asked?.unsure
        }

        /** What [track], in [runs], is heard as; a change of it is one of its lane. */
        fun heardAs(track: Track, runs: List<Run>): List<Any?> = listOf(
            track.recording.file, track.recordedFrames, track.edits, track.marks, track.sections, track.tempo,
            track.start, track.evening,
        ) + runs.map { it.found }

        val led = heardAs(leader, theirs)
        val their by lazy { theirs.map { it to known(leader, it, theirs) } }
        val sections by lazy {
            their.map { (run, known) ->
                val frames = leader.speedMap.evened(run.heard.end) - leader.speedMap.evened(run.heard.first)
                val long = maxOf(frames.toDouble(), 1.0) / leader.sampleRate
                PlacedSection(known.first, long, run.track.tempo, run.track.markSeconds())
            }
        }

        fun state(track: Track, runs: List<Run>, refused: Boolean): LaneState {
            val compared = runs.map { run ->
                val (known, unsure) = known(track, run, runs)
                val lined = known.strongest.frames.isNotEmpty()
                // Without a line, there is nothing to ask of.
                val apart = if (!lined) {
                    null
                } else {
                    search.apartFrom(sections, seconds(leader), PlacedBeats(known, run.track.tempo, seconds(run.track)))
                }
                fun ticks(place: Double): Long = track.ticksAt(
                    run.heard.first + run.track.speedMap.unevened((place * track.sampleRate).roundToLong()),
                )
                Compared(
                    lined,
                    apart,
                    apart?.far?.firstOrNull()?.let(::ticks),
                    unsure?.let(::ticks),
                )
            }
            return laneState(compared, !track.playsInOrder, refused)
        }

        val lanes = mutableMapOf<Int, LaneState>()
        for (track in s.tracks.filter { it.recording.file !in s.unopened }) {
            val runs = if (track.id == leader.id) theirs else runsOf(track) ?: continue
            val refused = track.marks.size < 2 && match.unsure.any { it.track == track.id }
            val of = listOf(led, heardAs(track, runs), track.id == leader.id, refused)
            val kept = laneOf[track.id]?.takeIf { it.first == of }
            val lane = kept?.second ?: if (track.id != leader.id) {
                state(track, runs, refused)
            } else if (their.any { it.second.first.strongest.frames.isNotEmpty() }) {
                LaneState.Leads
            } else {
                LaneState.MarkTwoBeats
            }
            laneOf[track.id] = of to lane
            lanes[track.id] = lane
        }
        return lanes
    }

    /** What the marks give, of each section of [s] that has some: the reference first, whose beat the others take. */
    private fun markedIn(
        s: TracksState,
        match: MatchState,
        parts: Map<Int, List<SectionPart>>,
        lines: Map<PartId, BeatLines>,
    ): Map<PartId, MarkedLines> {
        val marked = mutableMapOf<PartId, MarkedLines>()
        val reference = s.tracks.firstOrNull { it.id == match.reference }
        var theirs: Pulse? = null

        /** [neighbor]: the period of the section beside, in seconds of the sound; null: there is none. */
        fun ask(part: SectionPart, neighbor: Double?): MarkedLines? {
            val track = part.track
            val found = search.foundOf(track.recording.file, track.edits)
            val marks = marksOf(track, found, theirs, neighbor) ?: return null
            val known = markedOf[part.id]?.takeIf { (of, _) -> of == marks }
                ?: (marks to marks.ask(track, search::marked)).also { markedOf[part.id] = it }
            return known.second?.also { marked[part.id] = it }
        }

        val tracks = s.tracks.filter { it.recording.file !in s.unopened }.sortedBy { it.id != reference?.id }
        for (track in tracks) {
            val its = parts.getValue(track.id)
            if (track.sections.isEmpty()) {
                ask(its.first(), null)
            } else {
                askOutwards(its, lines, ::ask)
            }
            if (track.id == reference?.id) {
                theirs = its.firstNotNullOfOrNull { part ->
                    val own = marked[part.id]?.beats?.strongest?.takeIf { it.frames.isNotEmpty() }
                    pulseOf(part, own ?: lines[part.id])
                }
            }
        }
        return marked
    }

    /**
     * The sections of one track (ADR 0023): the one with the two nearest marks first, as a sound of its own, then those
     * after it and those before it, each with the period of the last one asked on the way there that has a beat.
     */
    private fun askOutwards(
        parts: List<SectionPart>,
        lines: Map<PartId, BeatLines>,
        ask: (SectionPart, Double?) -> MarkedLines?,
    ) {
        fun nearest(part: SectionPart): Double {
            val seconds = part.track.markSeconds()
            return (1 until seconds.size).map { seconds[it] - seconds[it - 1] }
                .filter { keptMarks(doubleArrayOf(0.0, it)) == 2 }
                .minOrNull() ?: Double.POSITIVE_INFINITY
        }
        val anchor = parts.indices.minBy { nearest(parts[it]) }
        fun period(part: SectionPart, result: MarkedLines?): Double? {
            val bpm = result?.beats?.strongest?.bpm?.takeIf { it > 0 } ?: lines[part.id]?.bpm?.takeIf { it > 0 }
            return bpm?.let { 60.0 / it }
        }
        val first = period(parts[anchor], ask(parts[anchor], null))
        for (side in listOf(anchor + 1..parts.lastIndex, anchor - 1 downTo 0)) {
            var last = first
            for (i in side) {
                last = period(parts[i], ask(parts[i], last)) ?: last
            }
        }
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
        val found = match.found.keys.map { it.track }.toSet()
        val stale = tracks
            .filter { it.id in found && search.risesOf(it.recording.file) !== foundIn[it.id] }
            .map { it.id }
            .toSet()
        if (stale.isEmpty()) {
            return match
        }
        return match.copy(
            found = match.found.filterKeys { it.track !in stale },
            matched = if (match.reference in stale) {
                emptyMap()
            } else {
                match.matched.filterKeys { it.track !in stale }
            },
            unsure = match.unsure.filter { it.track !in stale }.toSet(),
        )
    }

    /** The sounds that a tap, or the open tool, wants searched: the current track and the reference first. */
    fun wanted(s: TracksState): List<Recorded> {
        val first = listOfNotNull(s.currentId, s.match?.reference)
        return s.tracks
            .filter { it.recording.file !in s.unopened }
            .sortedBy { track -> first.indexOf(track.id).let { if (it < 0) first.size else it } }
            .flatMap { track ->
                // And each run of a section that is heard several times, which its lane is told by.
                val heard = if (track.sections.isEmpty()) emptyList() else track.heardSections()
                track.parts().map { it.track } + heard.indices.map { track.alone(heard, it) }
            }
            .map { Recorded(it.recording.file, it.sampleRate, it.recordedFrames, it.edits) }
            .distinct()
    }

    private fun referenceOf(s: TracksState): Int? {
        if (s.tracks.size < 2) {
            return null
        }
        val usable = s.tracks.filter { it.recording.file !in s.unopened }
        // In advance, whichever track is current: the first that could lead; while that is not known, the first.
        return usable.firstOrNull { it.id == kept }?.id ?: (usable.firstOrNull(::hasBeat) ?: usable.firstOrNull())?.id
    }

    /** It has a found beat, as far as the search knows, or two marks. */
    private fun hasBeat(track: Track): Boolean =
        track.parts().any { part ->
            search.foundOf(part.track.recording.file, part.track.edits)?.strongest?.frames?.isNotEmpty() == true
        } || keptMarks(track.markSeconds()) >= 2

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

    /** What [BeatEngine.marked] is asked for one track. */
    private data class Marks(
        val seconds: List<Double>,
        val found: FoundBeats?,
        val likely: Double,
        val soundSeconds: Double,
        val sampleRate: Int,
        val pieces: List<Piece>,
        val evening: List<EvenPoint>,
        /** [likely] is the period of the section beside. */
        val neighbor: Boolean,
    ) {
        fun ask(
            track: Track,
            marked: (DoubleArray, FoundBeats?, Double, Double, Int, List<Piece>, Boolean) -> MarkedLines?,
        ): MarkedLines? =
            if (evening.isEmpty()) {
                marked(seconds.toDoubleArray(), found, likely, soundSeconds, sampleRate, pieces, neighbor)
            } else {
                track.askEvened(marked, seconds.toDoubleArray(), found, likely, neighbor)
            }
    }

    /** The beat of a section of the track [id], which is the reference: its BPM at 100%, and its tempo. */
    private class Pulse(val id: Int, val bpm: Float, val tempo: Int)

    /** Of [part] with [lines]; null: none. */
    private fun pulseOf(part: SectionPart, lines: BeatLines?): Pulse? =
        lines?.takeIf { it.bpm > 0 }?.let { Pulse(part.id.track, it.bpm, part.track.tempo) }

    /**
     * Of the marks of [track], whose found beats are [found]; null: its edits leave none. [theirs], of the reference,
     * says what two marks alone should come near to: its beat at the tempo of [track]; or else [neighbor], the period
     * of the section beside.
     */
    private fun marksOf(track: Track, found: FoundBeats?, theirs: Pulse?, neighbor: Double? = null): Marks? {
        val seconds = track.markSeconds()
        if (seconds.isEmpty()) {
            return null
        }
        val beside = theirs?.takeIf { it.id != track.id }
        return Marks(
            seconds.asList(),
            found?.takeIf { it.strongest.bpm > 0 },
            neighbor ?: if (beside == null) LIKELY_PERIOD else 60.0 * track.tempo / (beside.bpm * beside.tempo),
            track.speedMap.evened(track.numFrames).toDouble() / track.sampleRate,
            track.sampleRate,
            EditedTime.pieces(track.recordedFrames, track.edits),
            track.evening,
            neighbor != null,
        )
    }

    /** What a match is worked out of. */
    private class Asked(
        val tracks: List<Track>,
        val usable: List<Track>,
        val rises: Map<java.io.File, FloatArray>,
        val currentId: Int,
        /** The reference that must be used; null: the first with a clear beat. */
        val kept: Int?,
    )

    private class Worked(
        /** Null: none has a clear beat. */
        val reference: Int?,
        val said: MatchSaid,
        val changed: List<Track>,
        val found: Map<PartId, FoundBeats>,
        /** Of the tracks matched without sections on either side. */
        val matched: Map<Int, BeatMatch>,
        /** An evened track that the match would have taken out of the limits. */
        val out: EvenSaid.OutOfRange? = null,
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
        )
        val gone = usable.filter { search.failed(it.recording.file) }.map { it.recording.name }.distinct()
        // Asked once: a search that goes on must not ask again.
        waiting = false
        search.work({ worked(it, asked) }) { apply(asked, it, gone) }
    }

    /**
     * A track as a match takes it: each stretch of it that is heard as one section, as a track of its own, in the order
     * of the sound; without a split, the track itself. [found] are its beats as they are searched, [beats] those that
     * the match takes: in its sound once evened, and of its marks where it has some. Worker thread.
     */
    private inner class Sounds(private val engine: BeatEngine, val track: Track, rises: FloatArray) {
        val runs: List<SectionPart>

        /** Where each run ends, in frames of the edited sound of the track. */
        private val ends: List<Long>

        init {
            if (track.sections.isEmpty()) {
                runs = listOf(SectionPart(PartId(track.id), 0, track) { it })
                ends = listOf(track.numFrames)
            } else {
                val heard = track.heardSections()
                runs = heard.mapIndexed { i, it ->
                    SectionPart(PartId(track.id, it.n), it.first, track.alone(heard, i)) { frame -> it.first + frame }
                }
                ends = heard.map { it.end }
            }
        }

        private val search = { it: Track ->
            engine.beats(rises, it.sampleRate, EditedTime.pieces(it.recordedFrames, it.edits)) ?: NO_BEATS
        }

        val found: List<FoundBeats> = runs.map { search(it.track) }

        val beats: MutableList<FoundBeats> = runs.indices.map { found[it].evened(runs[it].track) }.toMutableList()

        /** How many runs, from the first one, a match does: up to the first section that is heard again. */
        val once: Int = runs.indices.firstOrNull { i -> (0 until i).any { runs[it].id == runs[i].id } } ?: runs.size

        /**
         * Of the last of the [once] runs, where its section is heard again further on, which [mark] fills: the beats of
         * all its runs together, as they give its lines and its BPM (ADR 0023). The run itself can have few of its
         * marks. It starts where they start, so their times are those of the run, also past its end.
         */
        private var whole: FoundBeats? = null

        val clear: Boolean get() = (beats + listOfNotNull(whole)).any { it.strongest.frames.isNotEmpty() }

        val pulse: Pulse? get() = runs.indices.firstNotNullOfOrNull { pulseOf(runs[it], beats[it].strongest) }

        /**
         * What is put on lines, and what the lines of a leader are (ADR 0024): the known beats of each run, in its
         * sound once evened. Of a run with marks, those of its marks and found beats, which [mark] fills in.
         */
        val known: MutableList<FoundBeats> =
            runs.indices.map { found[it].evened(runs[it].track, known = true) }.toMutableList()

        /** A count of beats between two marks is not sure: the sound is not bent. */
        var unsure = false
            private set

        /** [beats] of the runs that have marks, from those marks. [theirs]: see [marksOf]. */
        fun mark(theirs: Pulse?) {
            fun ask(part: SectionPart, neighbor: Double?): MarkedLines? {
                val i = runs.indexOf(part)
                val marks = marksOf(part.track, found[i], theirs, neighbor) ?: return null
                return marks.ask(part.track, engine::marked).also {
                    beats[i] = it?.beats ?: NO_BEATS
                    known[i] = it?.known ?: NO_BEATS
                    unsure = unsure || it?.unsure != null
                }
            }
            if (track.sections.isEmpty()) {
                ask(runs.first(), null)
            } else {
                val lines = runs.indices.associate { runs[it].id to found[it].strongest }
                askOutwards(runs, lines, ::ask)
                val cut = once - 1
                if (runs.drop(once).any { it.id == runs[cut].id }) {
                    val part = track.parts().first { it.id == runs[cut].id }
                    val own = search(part.track)
                    val beside = beats.getOrNull(cut - 1)?.strongest?.bpm?.takeIf { it > 0 }
                    val marks = marksOf(part.track, own, theirs, beside?.let { 60.0 / it })
                    whole = if (marks == null) {
                        own.evened(part.track)
                    } else {
                        marks.ask(part.track, engine::marked)?.beats ?: NO_BEATS
                    }
                }
            }
        }

        /** The first [count] runs as [BeatEngine.matchSections] takes them. */
        fun placed(count: Int = runs.size): List<PlacedSection> = (0 until count).map {
            val own = whole?.takeIf { _ -> it == count - 1 && count < runs.size } ?: beats[it]
            PlacedSection(own, seconds(it), runs[it].track.tempo)
        }

        /** All runs as the leader of [BeatEngine.matchLines]: their known beats, and which of them are marks. */
        fun leader(): List<PlacedSection> = runs.indices.map {
            PlacedSection(known[it], seconds(it), runs[it].track.tempo, runs[it].track.markSeconds())
        }

        /** How long the run [i] is once evened, at 100%. */
        private fun seconds(i: Int): Double {
            val frames = track.speedMap.evened(ends[i]) - track.speedMap.evened(runs[i].first)
            // A stretch of a frame or so can round to none.
            return maxOf(frames.toDouble(), 1.0) / track.sampleRate
        }

        /** The lines of the run [i] as they are drawn. */
        private fun drawn(i: Int): BeatLines =
            known[i].strongest.takeIf { it.frames.isNotEmpty() } ?: beats[i].strongest

        /**
         * The start that puts the one mark of this track on the line of [reference] that is nearest to it, of those
         * that do not make the track begin before 0:00. The lines of the reference, one at least, go on at their
         * spacing past both of their ends, as they do for `match`.
         */
        fun onLine(reference: Sounds): Long {
            val place = (track.markSeconds().first() * track.sampleRate).roundToLong()
            val into = track.ticks(track.speedMap.unevened(place))
            val mark = track.start + into
            val theirs = reference.runs.indices.filter { reference.beats[it].strongest.frames.isNotEmpty() }
            // Where the lines are heard: in each copy of the part that one is in.
            val heard = theirs.flatMap { reference.heard(it) }
            fun spacing(i: Int) =
                60.0 * TICKS_PER_SECOND / reference.beats[i].strongest.bpm * SAME_TEMPO / reference.runs[i].track.tempo
            val before = spacing(theirs.first())
            val after = spacing(theirs.last())
            val first = heard.first()
            val last = heard.last()
            var line = when {
                mark < first -> first - (((first - mark) / before).roundToLong() * before).roundToLong()
                mark > last -> last + (((mark - last) / after).roundToLong() * after).roundToLong()
                else -> heard.minBy { abs(it - mark) }
            }
            // That would begin before 0:00: the first line that does not.
            if (line < into) {
                line = when {
                    into <= first -> first - (floor((first - into) / before) * before).roundToLong()
                    into > last -> last + (ceil((into - last) / after) * after).roundToLong()
                    else -> heard.first { it >= into }
                }
            }
            return (line - into).coerceAtLeast(0)
        }

        /** The ticks of the time line where the lines of the run [i] are heard. */
        private fun heard(i: Int): List<Long> {
            val part = runs[i]
            return EditedTime.pieces(part.track.recordedFrames, part.track.edits).flatMap { piece ->
                drawn(i).frames
                    .filter { it >= piece.recorded && it < piece.recorded + piece.length }
                    .map { part.first + piece.first + it - piece.recorded }
                    .map(track::ticksAt)
            }
        }

        /**
         * Where [tempos], by section, would take an evened part of the track out of the limits: the ticks of the time
         * line; null: nowhere.
         */
        fun beyond(tempos: Map<Int, Int>): Long? = runs.firstNotNullOfOrNull { part ->
            val tempo = tempos[part.id.section] ?: return@firstNotNullOfOrNull null
            part.track.speedMap.beyond(tempo)?.let { track.ticksAt(part.first + it) }
        }
    }

    /** Worker thread. */
    private fun worked(engine: BeatEngine, asked: Asked): Worked {
        val sounds = asked.usable.associate { it.id to Sounds(engine, it, asked.rises.getValue(it.recording.file)) }
        val found = sounds.values.flatMap { its -> its.runs.indices.map { its.runs[it].id to its.found[it] } }.toMap()
        sounds.values.forEach { it.mark(null) }
        fun clear(id: Int) = sounds[id]?.clear == true
        fun unchanged(reference: Int?, said: MatchSaid) = Worked(reference, said, emptyList(), found, emptyMap())
        // A kept reference that cannot be read is not replaced.
        if (asked.kept != null && asked.kept !in sounds) {
            return unchanged(asked.kept, MatchSaid.Done(emptyList(), emptyList(), emptyList()))
        }
        val reference = asked.kept ?: asked.usable.firstOrNull { clear(it.id) }?.id
            ?: return unchanged(null, MatchSaid.NoBeat)
        if (!clear(reference)) {
            return unchanged(reference, MatchSaid.NoBeatInReference(reference))
        }
        // The leader never moves.
        val leader by lazy { sounds.getValue(reference).leader() }
        val targets = asked.usable.filter { it.id != reference }
        val theirs = sounds.getValue(reference)
        val did = mutableListOf<Int>()
        val matched = mutableMapOf<Int, BeatMatch>()
        val apartOfSections = mutableMapOf<PartId, Float>()
        val changed = mutableListOf<Track>()
        val noBeat = mutableListOf<Int>()
        val noRoom = mutableListOf<Int>()
        val onBeat = mutableListOf<Int>()
        val partly = mutableListOf<Int>()
        val beyond = mutableListOf<EvenSaid.OutOfRange>()
        for (track in targets) {
            val ours = sounds.getValue(track.id)
            ours.mark(theirs.pulse)
            val alone = ours.found.all { it.strongest.frames.isEmpty() } && keptMarks(track.markSeconds()) == 1
            if (alone) {
                val next = track.copy(start = ours.onLine(theirs))
                if (next.end > TimeLine.LONGEST) {
                    noRoom.add(track.id)
                    continue
                }
                onBeat.add(track.id)
                if (next != track) {
                    changed.add(next)
                }
                continue
            }
            if (!ours.clear) {
                noBeat.add(track.id)
                continue
            }
            if (track.sections.isEmpty()) {
                // From the recording, never on top of the last result.
                val plain = if (track.evening.isEmpty()) {
                    ours
                } else {
                    Sounds(engine, track.asRecorded(), asked.rises.getValue(track.recording.file))
                        .also { it.mark(theirs.pulse) }
                }
                val lined = lineByLine(engine, leader, seconds(theirs.track), track, plain)
                when {
                    lined == null -> noBeat.add(track.id)
                    lined.next.end > TimeLine.LONGEST -> noRoom.add(track.id)
                    else -> {
                        did.add(track.id)
                        // With sections on either side, a match leaves no lines of its own.
                        if (lined.lines != null && theirs.track.sections.isEmpty()) {
                            matched[track.id] = BeatMatch(
                                lined.next.tempo,
                                seconds(lined.next),
                                0f,
                                theirs.known.first().strongest,
                                lined.lines,
                            )
                        }
                        if (lined.next != track) {
                            changed.add(lined.next)
                        }
                    }
                }
                continue
            }
            val result = engine.matchSections(
                theirs.placed(),
                seconds(theirs.track),
                ours.placed(ours.once),
                seconds(track),
            )
            if (result == null) {
                noBeat.add(track.id)
                continue
            }
            val ids = ours.runs.take(ours.once).map { it.id }
            val tempos = ids.indices.associate { ids[it].section to result.tempos[it] }
            val left = ours.runs.drop(ours.once).any { it.id !in ids }
            // An evened track stays even: it is left as it is, and the part that stops it is named.
            val part = ours.beyond(tempos)
            if (part != null) {
                beyond.add(EvenSaid.OutOfRange(track.id, part))
                continue
            }
            val start = (result.startSeconds * TICKS_PER_SECOND).roundToLong().coerceAtLeast(0)
            val next = track.copy(
                tempo = tempos[0] ?: track.tempo,
                sections = track.sections.mapIndexed { i, it -> it.copy(tempo = tempos[i + 1] ?: it.tempo) },
                start = start,
            )
            if (next.end > TimeLine.LONGEST) {
                noRoom.add(track.id)
                continue
            }
            did.add(track.id)
            if (left) {
                partly.add(track.id)
            }
            ids.indices.forEach { apartOfSections[ids[it]] = result.apart[it] }
            if (next != track) {
                changed.add(next)
            }
        }
        val said = MatchSaid.Done(did, noBeat, noRoom, onBeat, apartOfSections, partly)
        val out = beyond.firstOrNull { it.id == asked.currentId } ?: beyond.firstOrNull()
        return Worked(reference, said, changed, found, matched, out)
    }

    /** A track without sections as a match line by line leaves it, and the lines of it that the match used. */
    private class Lined(val next: Track, val lines: BeatLines?)

    /**
     * [track] on the lines of [leader] (ADR 0024). [plain] is the track as recorded, from which a match starts. A track
     * that is together with the leader already is left as it is. Null: not sure.
     */
    private fun lineByLine(
        engine: BeatEngine,
        leader: List<PlacedSection>,
        leaderStart: Double,
        track: Track,
        plain: Sounds,
    ): Lined? {
        val own = plain.known.first()
        // A part that is heard twice has one stretch for both, and a count that is not sure none that could be told.
        val bend = !plain.unsure && plain.track.playsInOrder
        fun matched(bend: Boolean) = engine.matchLines(
            leader,
            leaderStart,
            PlacedBeats(own, plain.track.tempo, seconds(plain.track)),
            plain.track.markSeconds(),
            bend,
        )
        val match = matched(bend)
        val heard = PlacedBeats(own.evened(track, known = true), track.tempo, seconds(track))
        if (engine.apartFrom(leader, leaderStart, heard)?.far?.isEmpty() == true) {
            return Lined(track, match?.track)
        }
        if (match == null) {
            return null
        }
        // Where a part would be stretched further than a track can be: at one speed.
        val next = plain.track.bent(match) ?: matched(false)?.let { plain.track.bent(it) } ?: return null
        return Lined(if (next.sameButRounding(track)) track else next, match.track)
    }

    private fun seconds(track: Track): Double = track.start.toDouble() / TICKS_PER_SECOND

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
        val did = done?.matched.orEmpty()
        // What was tried now replaces what was known of these tracks.
        val tried = (done?.run { matched + onBeat + noBeat + noRoom } ?: emptyList()).toSet()
        val old = if (sameReference) before.matched.filterKeys { it.track !in tried } else emptyMap()
        val unsure = if (sameReference) before.unsure.filter { it.track !in tried }.toSet() else emptySet()
        // The reference was part of a match that matched at least one track.
        val moved = did + done?.onBeat.orEmpty()
        val placed = moved + listOfNotNull(worked.reference.takeIf { moved.isNotEmpty() })
        foundIn = asked.tracks
            .filter { track -> worked.found.keys.any { it.track == track.id } }
            .associate { it.id to asked.rises.getValue(it.recording.file) }
        fun partsOf(ids: List<Int>) = asked.tracks.filter { it.id in ids }
            .flatMap { track -> track.parts().map { it.id to track } }
        window.show(
            after.copy(
                evenSaid = worked.out,
                problem = gone.takeIf { it.isNotEmpty() }?.let { TracksProblem.SoundGone(it.joinToString(", ")) },
                match = checkNotNull(after.match).copy(
                    reference = worked.reference ?: after.match.reference,
                    found = worked.found,
                    matched = old + worked.matched.mapKeys { PartId(it.key) },
                    unsure = unsure + partsOf(done?.noBeat.orEmpty()).map { it.first },
                    said = worked.said,
                    told = after.match.told + partsOf(placed).associate { (part, track) -> part to track.marks },
                ),
            ),
        )
    }
}

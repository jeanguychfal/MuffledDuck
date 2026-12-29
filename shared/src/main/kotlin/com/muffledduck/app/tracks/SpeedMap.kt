package com.muffledduck.app.tracks

import com.muffledduck.app.model.FASTEST_TEMPO
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.model.SLOWEST_TEMPO
import com.muffledduck.app.model.TimeLine
import kotlin.math.roundToLong

/** The shortest pair of nodes, in parts of a second: one frame off in a shorter one would count as a steep speed. */
private const val PAIRS_PER_SECOND = 20

/** [length] frames of the edited sound, which last [length] * [evened] / [frames] once evened. */
private class Stretch(var length: Long, val evened: Long, val frames: Long)

/**
 * The sound of a track with several tempos from [first] on, up to the next one: a track of its own, whose map is [map],
 * heard [from] ticks after the start.
 */
private class Run(val first: Long, val length: Long, val from: Long, val map: SpeedMap)

/** Places of the sound and where each is, both increasing. */
private class Knots(val at: LongArray, val goesTo: LongArray) {
    /** Where [value] goes: evenly between two knots; before the first and after the last, as [outside] has it. */
    fun map(value: Long, outside: (Long) -> Long): Long {
        if (value <= at.first()) {
            return goesTo.first() + outside(value - at.first())
        }
        if (value >= at.last()) {
            return goesTo.last() + outside(value - at.last())
        }
        val found = at.binarySearch(value)
        if (found >= 0) {
            return goesTo[found]
        }
        val next = -found - 1
        val part = (value - at[next - 1]).toDouble() / (at[next] - at[next - 1])
        return goesTo[next - 1] + (part * (goesTo[next] - goesTo[next - 1])).roundToLong()
    }
}

/**
 * Where a frame of the edited sound of [track] is heard, after its evening and its tempos, both ways (ADR 0022 and
 * 0023): the one place that knows it, for the drawing and for the sound. Times are ticks from the start of the track.
 * Without evening, and with one tempo for all that is heard, that tempo alone, as [TimeLine] has it. Pure.
 */
internal class SpeedMap(private val track: Track) {
    private val rate = track.sampleRate

    /** The one tempo of all that is heard; null: there are several. */
    private val tempo: Int?

    /** Where there are several tempos, each as long as it can be; else empty. */
    private val runs: List<Run>

    /** At 100%: a frame of the edited sound, and its frame once evened. Null: nothing is evened. */
    private val even: Knots? = evenKnots()

    /**
     * For the engine ([MixPart.nodes]): for each node, a frame of the edited sound and the frame where it is heard.
     * One only where the speed changes. Empty: [Track.tempo] alone.
     */
    val nodes: LongArray

    /** [nodes] in ticks, both ways; null: there are none. */
    private val there: Knots?
    private val back: Knots?

    init {
        val knots = even
        val heardSections = if (track.sections.isEmpty()) emptyList() else track.heardSections()
        tempo = if (track.sections.isEmpty()) {
            track.tempo
        } else {
            heardSections.map { track.tempoOf(it.n) }.distinct().singleOrNull()
        }
        runs = if (tempo == null) runsOf(heardSections) else emptyList()
        // The tempo field of a track says nothing of one that is another: then there are nodes too.
        val plain = tempo == track.tempo && knots == null
        if (plain) {
            nodes = LongArray(0)
            there = null
            back = null
        } else if (tempo != null) {
            val at = knots?.at ?: longArrayOf(0, track.numFrames)
            val goesTo = knots?.goesTo ?: at
            val heard = LongArray(at.size) { TimeLine.heard(goesTo[it], tempo) }
            nodes = LongArray(at.size * 2) { if (it % 2 == 0) at[it / 2] else heard[it / 2] }
            val from = LongArray(heard.size) { TimeLine.ticks(at[it], rate) }
            val to = LongArray(heard.size) { TimeLine.ticks(heard[it], rate) }
            there = knots?.let { Knots(from, to) }
            back = knots?.let { Knots(to, from) }
        } else {
            nodes = joinedNodes()
            there = null
            back = null
        }
    }

    /**
     * The sections that are heard, those next to each other at one tempo together, so that a split between them changes
     * nothing.
     */
    private fun runsOf(sections: List<HeardSection>): List<Run> {
        var from = 0L
        var first = 0
        return sections.indices.mapNotNull { i ->
            val tempo = track.tempoOf(sections[i].n)
            val next = sections.getOrNull(i + 1)
            if (next != null && track.tempoOf(next.n) == tempo) {
                return@mapNotNull null
            }
            val start = sections[first].first
            val length = sections[i].end - start
            // With the first frame of a later section, as [part] has it: both are then heard alike, to the tick.
            val extra = if (next != null && next.n > sections[i].n) 1 else 0
            val map = SpeedMap(track.slice(start, sections[i].end + extra, tempo))
            val run = Run(start, length, from, map)
            first = i + 1
            from += map.heard(length)
            run
        }
    }

    /** [nodes] of a track with several tempos: those of its runs, one after the other. */
    private fun joinedNodes(): LongArray {
        val at = mutableListOf<Long>()
        val heard = mutableListOf<Long>()
        fun add(run: Run, frame: Long, ticks: Long) {
            at.add(run.first + frame)
            heard.add(TimeLine.frames(run.from + ticks, rate))
        }
        for (run in runs) {
            val own = run.map.nodes
            // Where the run starts, then the changes of speed within it.
            add(run, 0, 0)
            for (i in 2 until own.size step 2) {
                if (own[i] < run.length) {
                    add(run, own[i], TimeLine.ticks(own[i + 1], rate))
                }
            }
        }
        val last = runs.last()
        add(last, last.length, last.map.heard(last.length))
        return apart(at.toLongArray()).flatMap { listOf(at[it], heard[it]) }.toLongArray()
    }

    /** The indexes of the places [at] that are kept: a pair of a few frames is joined with its neighbor. */
    private fun apart(at: LongArray): List<Int> {
        val shortest = rate / PAIRS_PER_SECOND
        val kept = mutableListOf(0)
        for (i in 1 until at.lastIndex) {
            if (at[i] - at[kept.last()] >= shortest && at.last() - at[i] >= shortest) {
                kept.add(i)
            }
        }
        kept.add(at.lastIndex)
        return kept
    }

    /**
     * The tempos, in hundredths of a percent, at which every part is heard within 70 to 150% of the recording: the
     * track is kept to them, so that it stays even (design 010).
     */
    val tempos: IntRange = temposOf(even)

    /** The frame in the middle of the first part that [tempo] would take out of the limits; null: none. */
    fun beyond(tempo: Int): Long? {
        val knots = even ?: return null
        val i = (1 until knots.at.size).firstOrNull { tempo !in temposOfPair(knots, it) } ?: return null
        return (knots.at[i - 1] + knots.at[i]) / 2
    }

    /** The ticks from the start of the track at which [frame] is heard. */
    fun heard(frame: Long): Long {
        if (tempo == null) {
            val run = runs.lastOrNull { it.first <= frame } ?: runs.first()
            return run.from + run.map.heard(frame - run.first)
        }
        val ticks = TimeLine.ticks(frame, rate)
        return there?.map(ticks) { TimeLine.heard(it, tempo) } ?: TimeLine.heard(ticks, tempo)
    }

    /** The frame that is heard [heard] ticks after the start of the track; below 0 or past the end: no sound. */
    fun frame(heard: Long): Long {
        if (tempo == null) {
            val run = runs.lastOrNull { it.from <= heard } ?: runs.first()
            return run.first + run.map.frame(heard - run.from)
        }
        val ticks = back?.map(heard) { TimeLine.recorded(it, tempo) } ?: TimeLine.recorded(heard, tempo)
        return TimeLine.frames(ticks, rate)
    }

    /** Where [frame] is once evened, in frames at 100%. */
    fun evened(frame: Long): Long = even?.map(frame) { it } ?: frame

    /** The frame that is at [evened] once evened: [evened], the other way. */
    fun unevened(evened: Long): Long = even?.let { Knots(it.goesTo, it.at).map(evened) { past -> past } } ?: evened

    /** The stretches of the edited sound, each as long as it can be at one speed. */
    private fun stretches(): List<Stretch> {
        val points = track.evening
        val stretches = mutableListOf<Stretch>()
        fun add(length: Long, evened: Long, frames: Long) {
            val last = stretches.lastOrNull()
            when {
                length <= 0 -> Unit
                last != null && last.evened * frames == evened * last.frames -> last.length += length
                else -> stretches.add(Stretch(length, evened, frames))
            }
        }
        var done = 0L
        for (piece in EditedTime.pieces(track.recordedFrames, track.edits)) {
            // The silence between two copies.
            add(piece.first - done, 1, 1)
            var from = piece.recorded
            val end = piece.recorded + piece.length
            var next = points.indexOfFirst { it.frame > from }.let { if (it < 0) points.size else it }
            while (from < end) {
                val to = if (next < points.size) minOf(end, points[next].frame) else end
                if (next == 0 || next == points.size) {
                    add(to - from, 1, 1)
                } else {
                    val before = points[next - 1]
                    add(to - from, points[next].evened - before.evened, points[next].frame - before.frame)
                }
                from = to
                next++
            }
            done = piece.first + piece.length
        }
        add(track.numFrames - done, 1, 1)
        return stretches
    }

    private fun evenKnots(): Knots? {
        if (track.evening.isEmpty()) {
            return null
        }
        val stretches = stretches()
        if (stretches.all { it.evened == it.frames }) {
            return null
        }
        val at = LongArray(stretches.size + 1)
        val goesTo = LongArray(stretches.size + 1)
        stretches.forEachIndexed { i, it ->
            at[i + 1] = at[i] + it.length
            goesTo[i + 1] = goesTo[i] + (it.length * it.evened + it.frames / 2) / it.frames
        }
        val kept = apart(at)
        return Knots(LongArray(kept.size) { at[kept[it]] }, LongArray(kept.size) { goesTo[kept[it]] })
    }

    /** At the speed of the knots before [i], a sound of [sound] frames lasts `evened` at 100%. */
    private fun temposOfPair(knots: Knots, i: Int): IntRange {
        val sound = knots.at[i] - knots.at[i - 1]
        val evened = knots.goesTo[i] - knots.goesTo[i - 1]
        val slowest = (evened * SLOWEST_TEMPO + sound - 1) / sound
        return slowest.toInt()..(evened * FASTEST_TEMPO / sound).toInt()
    }

    private fun temposOf(knots: Knots?): IntRange {
        var slowest = SLOWEST_TEMPO
        var fastest = FASTEST_TEMPO
        for (i in 1 until (knots?.at?.size ?: 0)) {
            val pair = temposOfPair(checkNotNull(knots), i)
            slowest = maxOf(slowest, pair.first)
            fastest = minOf(fastest, pair.last)
        }
        // Each part was within the limits at 100% when it was evened: a frame of rounding takes that away from none.
        return minOf(slowest, SAME_TEMPO)..maxOf(fastest, SAME_TEMPO)
    }
}

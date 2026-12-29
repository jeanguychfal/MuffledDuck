package com.muffledduck.app.tracks

import com.muffledduck.app.model.FASTEST_TEMPO
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.model.SLOWEST_TEMPO
import com.muffledduck.app.model.TimeLine
import kotlin.math.roundToLong

/** The shortest pair of nodes, in parts of a second: one frame off in a shorter one would count as a steep speed. */
private const val PAIRS_PER_SECOND = 20

/** [length] frames of the edited sound, which last [length] * [evened] / [frames] once evened, then have [tempo]. */
private class Stretch(var length: Long, val evened: Long, val frames: Long, val tempo: Int) {
    /** How long it is once evened, in frames at 100%. */
    val evenedLength: Long get() = (length * evened + frames / 2) / frames
}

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
 * Without evening, and with one tempo for all that is heard, that tempo alone, as [TimeLine] has it; with several, what
 * the [nodes] play, so that nothing is drawn where it is not heard. Pure.
 */
internal class SpeedMap(private val track: Track) {
    private val rate = track.sampleRate

    private val pieces = EditedTime.pieces(track.recordedFrames, track.edits)

    /** At 100%: a frame of the edited sound, and its frame once evened. Null: nothing is evened. */
    private val even: Knots? = evenKnots()

    /** The tempos before the first node and after the last one; without nodes, the one tempo. */
    private val firstTempo: Int
    private val lastTempo: Int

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
        val stretches = if (track.sections.isEmpty()) emptyList() else stretches(track.sections)
        firstTempo = stretches.firstOrNull()?.tempo ?: track.tempo
        lastTempo = stretches.lastOrNull()?.tempo ?: track.tempo
        // Null: there are several.
        val tempo = if (stretches.all { it.tempo == firstTempo }) firstTempo else null
        // The tempo field of a track says nothing of one that is another: then there are nodes too.
        if (tempo == track.tempo && knots == null) {
            nodes = LongArray(0)
            there = null
            back = null
        } else {
            val played = if (tempo == null) played(stretches) else steady(knots, tempo)
            val at = played.at
            val heard = played.goesTo
            nodes = LongArray(at.size * 2) { if (it % 2 == 0) at[it / 2] else heard[it / 2] }
            val from = LongArray(at.size) { TimeLine.ticks(at[it], rate) }
            val to = LongArray(at.size) { TimeLine.ticks(heard[it], rate) }
            // Without evening, one tempo says it to the tick, which whole frames do not.
            val exact = tempo != null && knots == null
            there = if (exact) null else Knots(from, to)
            back = if (exact) null else Knots(to, from)
        }
    }

    /** The nodes of the sound at one [tempo], evened as [knots] say: frames, and where each is heard. */
    private fun steady(knots: Knots?, tempo: Int): Knots {
        val at = knots?.at ?: longArrayOf(0, track.numFrames)
        val goesTo = knots?.goesTo ?: at
        return Knots(at, LongArray(at.size) { TimeLine.heard(goesTo[it], tempo) })
    }

    /**
     * The nodes of [stretches] at several tempos. Stretches next to each other at one tempo are heard as one: a split
     * between them changes nothing.
     */
    private fun played(stretches: List<Stretch>): Knots {
        val at = LongArray(stretches.size + 1)
        val heard = LongArray(stretches.size + 1)
        // Where the stretches at one tempo start, in ticks as heard, and how long they are so far once evened.
        var from = 0L
        var evened = 0L
        var tempo = firstTempo
        fun length() = TimeLine.heard(TimeLine.ticks(evened, rate), tempo)
        stretches.forEachIndexed { i, it ->
            if (it.tempo != tempo) {
                from += length()
                evened = 0
                tempo = it.tempo
            }
            evened += it.evenedLength
            at[i + 1] = at[i] + it.length
            heard[i + 1] = TimeLine.frames(from + length(), rate)
        }
        return thinned(at, heard)
    }

    /** The knots at [at] with a pair of a few frames joined with its neighbor. */
    private fun thinned(at: LongArray, goesTo: LongArray): Knots {
        val kept = apart(at)
        return Knots(LongArray(kept.size) { at[kept[it]] }, LongArray(kept.size) { goesTo[kept[it]] })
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
        val ticks = TimeLine.ticks(frame, rate)
        return there?.map(ticks) { TimeLine.heard(it, if (it < 0) firstTempo else lastTempo) }
            ?: TimeLine.heard(ticks, firstTempo)
    }

    /** The frame that is heard [heard] ticks after the start of the track; below 0 or past the end: no sound. */
    fun frame(heard: Long): Long {
        val ticks = back?.map(heard) { TimeLine.recorded(it, if (it < 0) firstTempo else lastTempo) }
            ?: TimeLine.recorded(heard, firstTempo)
        return TimeLine.frames(ticks, rate)
    }

    /** Where [frame] is once evened, in frames at 100%. */
    fun evened(frame: Long): Long = even?.map(frame) { it } ?: frame

    /** The frame that is at [evened] once evened: [evened], the other way. */
    fun unevened(evened: Long): Long = even?.let { Knots(it.goesTo, it.at).map(evened) { past -> past } } ?: evened

    /** The stretches of the edited sound, each as long as it can be at one speed, with the tempos of [sections]. */
    private fun stretches(sections: List<Section>): List<Stretch> {
        val points = track.evening
        val stretches = mutableListOf<Stretch>()
        var tempo = track.tempo
        fun add(length: Long, evened: Long, frames: Long) {
            val last = stretches.lastOrNull()
            when {
                length <= 0 -> Unit
                last != null && last.tempo == tempo && last.evened * frames == evened * last.frames ->
                    last.length += length
                else -> stretches.add(Stretch(length, evened, frames, tempo))
            }
        }
        var done = 0L
        for (piece in pieces) {
            // The silence between two copies, at the tempo of what is before it.
            add(piece.first - done, 1, 1)
            var from = piece.recorded
            val end = piece.recorded + piece.length
            var next = points.indexOfFirst { it.frame > from }.let { if (it < 0) points.size else it }
            var section = sections.count { it.start <= from }
            while (from < end) {
                val point = if (next < points.size) points[next].frame else end
                val start = if (section < sections.size) sections[section].start else end
                val to = minOf(end, point, start)
                tempo = if (section == 0) track.tempo else sections[section - 1].tempo
                if (next == 0 || next == points.size) {
                    add(to - from, 1, 1)
                } else {
                    val before = points[next - 1]
                    add(to - from, points[next].evened - before.evened, points[next].frame - before.frame)
                }
                from = to
                if (to == point) {
                    next++
                }
                if (to == start) {
                    section++
                }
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
        val stretches = stretches(emptyList())
        if (stretches.all { it.evened == it.frames }) {
            return null
        }
        val at = LongArray(stretches.size + 1)
        val goesTo = LongArray(stretches.size + 1)
        stretches.forEachIndexed { i, it ->
            at[i + 1] = at[i] + it.length
            goesTo[i + 1] = goesTo[i] + it.evenedLength
        }
        return thinned(at, goesTo)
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

package com.muffledduck.app.tracks

import com.muffledduck.app.fakes.FakeBeatEngine
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.ui.tracks.evenForms
import com.muffledduck.app.ui.tracks.marksApart
import java.util.Random
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val GUITAR = "guitar_E2"
private const val SAX = "sax solo"
private const val RATE = 48_000L
private const val SECOND = TICKS_PER_SECOND.toLong()

/** The beat of the guitar, in seconds; the sax is played up to 3% off it. */
private const val BEAT = 0.5

/** How far a mark can be from its line after a **Match**, in seconds: all marks are tapped on their beats. */
private const val NEAR = 0.012

/**
 * **Match** of tracks with sections in the window (ADR 0023, AC28). The beats of marks and both matches are those of
 * the real library; no sound has a found beat. Every recording is 10 s, and every track is made as the app makes one.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MatchSectionsTest private constructor(private val window: TestWindow) : TrackWindow by window {
    constructor() : this(TestWindow())

    @get:Rule
    override val temporary = window.temporary

    private val files = FakeBeatEngine()
    private val library = NativeBeatEngine()

    private val beats = object : BeatEngine by files {
        override fun beats(rises: FloatArray, sampleRate: Int, pieces: List<Piece>) =
            library.beats(FloatArray(0), sampleRate, pieces)

        override fun match(reference: PlacedBeats, track: PlacedBeats, trackFromMarks: Boolean) =
            library.match(reference, track, trackFromMarks)

        override fun matchSections(
            reference: List<PlacedSection>,
            referenceStart: Double,
            track: List<PlacedSection>,
            startSeconds: Double,
        ) = library.matchSections(reference, referenceStart, track, startSeconds)

        override fun marked(
            marks: DoubleArray,
            found: FoundBeats?,
            likely: Double,
            soundSeconds: Double,
            sampleRate: Int,
            pieces: List<Piece>,
            neighbor: Boolean,
        ) = library.marked(marks, found, likely, soundSeconds, sampleRate, pieces, neighbor)
    }

    @Before
    fun setUp() {
        writeRecordings(GUITAR, SAX)
        startApp(withProjects = true, beatEngine = beats)
        run()
    }

    private fun openTempo() {
        tracks.openTempo()
        run()
    }

    private fun tap(seconds: Double) {
        tracks.tap((seconds * SECOND).roundToLong())
        run()
    }

    private fun match() {
        tracks.match()
        run()
    }

    private fun said() = checkNotNull(state.match).said as MatchSaid.Done

    /**
     * A played sound: the [times] of its beats in seconds of the recording, the index of the first beat of each section
     * after the first, and the seconds that a beat of each section lasts.
     */
    private class Played(val times: List<Double>, val splits: List<Int>, val periods: List<Double>) {
        /** The section of the beat [i]; that of a split is of the section that it starts. */
        fun sectionOf(i: Int): Int = splits.count { it <= i }
    }

    private fun played(first: Double, periods: List<Double>, counts: List<Int>): Played {
        val times = mutableListOf(first)
        val splits = mutableListOf<Int>()
        periods.forEachIndexed { s, period ->
            if (s > 0) {
                splits.add(times.lastIndex)
            }
            repeat(counts[s]) { times.add(times.last() + period) }
        }
        return Played(times, splits, periods)
    }

    /** Opens [name] as the current track, with a mark at each of [marks] seconds of its recording, then its splits. */
    private fun open(name: String, marks: List<Double>, splits: List<Double>): Int {
        val id = if (state.tracks.isEmpty()) openSound(recording(name)) else addTracks(recording(name)).single()
        tracks.choose(id)
        openTempo()
        for (mark in marks) {
            tap(mark)
            tracks.markBeat(0)
            run()
        }
        for (split in splits) {
            tap(split)
            tracks.splitHere()
            run()
        }
        assertEquals("$name: the splits", splits.size, track(id).sections.size)
        tracks.closeTool()
        return id
    }

    /**
     * The guitar: a beat every [BEAT] from 0.5 s on; with [later], split at 5 s with that period from there; with
     * [repeated], five beats across that split are heard twice. Gives its beats as they are heard.
     */
    private fun guitar(later: Double? = null, repeated: Boolean = false): Pair<Int, List<Double>> {
        val played = if (later == null) {
            played(BEAT, listOf(BEAT), listOf(18))
        } else {
            played(BEAT, listOf(BEAT, later), listOf(9, ((9.9 - 5.0) / later).toInt()))
        }
        val id = open(GUITAR, played.times, played.splits.map { played.times[it] })
        if (!repeated) {
            return id to played.times
        }
        val times = played.times
        tracks.select(FrameRange(frame(times[7]), frame(times[12])))
        tracks.openRepeat()
        run()
        tracks.setCopies(1)
        run()
        tracks.closeTool()
        run()
        assertTrue(track(id).numFrames > 10 * RATE)
        val again = times[12] - times[7]
        return id to times.take(13) + times.drop(8).map { it + again }
    }

    /** Where the reference has its beat [n], along its first and last period past its ends. */
    private fun beatOf(beats: List<Double>, n: Int): Double = when {
        n < 0 -> beats.first() + n * (beats[1] - beats[0])
        n > beats.lastIndex -> beats.last() + (n - beats.lastIndex) * (beats.last() - beats[beats.lastIndex - 1])
        else -> beats[n]
    }

    private fun countOf(beats: List<Double>, seconds: Double): Int =
        (-60..90).minBy { abs(beatOf(beats, it) - seconds) }

    /** A mark of the track, and the number of its beat as it was played. */
    private class Marked(val recorded: Long, val beat: Int)

    /**
     * The [marks], up to the frame [until] of the edited sound of the track [id], are each on the beat of [reference]
     * that is as many beats after that of the first one as was played.
     */
    private fun assertOnTheirBeats(said: String, id: Int, marks: List<Marked>, reference: List<Double>, until: Long) {
        val track = track(id)
        val pieces = EditedTime.pieces(track.recordedFrames, track.edits)
        var zero: Int? = null
        var checked = 0
        for (mark in marks) {
            val frame = pieces.firstOrNull { mark.recorded >= it.recorded && mark.recorded < it.recorded + it.length }
                ?.let { it.first + mark.recorded - it.recorded } ?: continue
            if (frame >= until) {
                continue
            }
            val seconds = track.ticksAt(frame).toDouble() / SECOND
            val count = countOf(reference, seconds)
            val first = zero ?: (count - mark.beat)
            zero = first
            assertEquals("$said: beat ${mark.beat} at $seconds", first + mark.beat, count)
            assertEquals("$said: beat ${mark.beat}", beatOf(reference, count), seconds, NEAR)
            checked++
        }
        assertTrue("$said: $checked marks", checked >= 3)
    }

    /** [match], then a second one that changes nothing, then **Undo** that gives back all there was. */
    private fun matchTwiceAndUndo(said: String) {
        val before = state
        match()
        val matched = state.tracks
        val byHand = state.byHand to state.sectionsByHand
        match()
        assertEquals("$said: a second Match", matched, state.tracks)
        assertEquals("$said: a second Match", byHand, state.byHand to state.sectionsByHand)
        undo()
        assertEquals("$said: Undo", before.tracks, state.tracks)
        assertEquals("$said: Undo", before.byHand to before.sectionsByHand, state.byHand to state.sectionsByHand)
        match()
        assertEquals("$said: again", matched, state.tracks)
    }

    private fun savedAndOpened(name: String) {
        val saved = state.tracks
        tracks.closeTool()
        tracks.save()
        run()
        tracks.saveNamed(name)
        run()
        startApp(withProjects = true, beatEngine = beats)
        run()
        tracks.openProject(name)
        run()
        assertEquals(saved.map { it.copy(recording = it.recording.copy(file = state.tracks[0].recording.file)) }.map {
            listOf(it.tempo, it.sections, it.marks, it.start, it.edits)
        }, state.tracks.map { listOf(it.tempo, it.sections, it.marks, it.start, it.edits) })
    }

    private enum class Case { Plain, SplitReference, WithoutInnerMarks, Cut, Repeat, ByHand, NoSplit }

    private fun frame(seconds: Double) = (seconds * RATE).roundToLong()

    private fun randomTrack(seed: Int) {
        val random = Random(seed.toLong())
        val case = Case.entries[seed % Case.entries.size]
        val said = "seed $seed, $case"
        setUp()
        val changes = case == Case.SplitReference
        val period2 = if (changes) BEAT * (0.97 + 0.06 * random.nextDouble()) else null
        val (_, reference) = guitar(period2, repeated = changes && random.nextBoolean())

        val sections = when (case) {
            Case.NoSplit -> 1
            // A middle section.
            Case.WithoutInnerMarks -> 3
            else -> 2 + random.nextInt(2)
        }
        val periods = List(sections) { BEAT * (0.97 + 0.06 * random.nextDouble()) }
        // A split needs 2 s of sound on both of its sides.
        val counts = List(sections) { if (sections == 2) 7 + random.nextInt(2) else 5 }
        val played = played(0.2 + 0.7 * random.nextDouble(), periods, counts)
        val bare = if (case == Case.WithoutInnerMarks) 1 else -1
        var last = 0
        val marked = played.times.indices.filter { i ->
            val split = i == 0 || i == played.times.lastIndex || i in played.splits
            // The beat after a start is marked: the two nearest marks of a section are taken as one beat.
            val inner = !split && played.sectionOf(i) != bare &&
                (case == Case.Repeat || i - 1 == 0 || i - 1 in played.splits || i - last >= 3 || random.nextBoolean())
            (split || inner).also { if (it) last = i }
        }
        val sax = open(SAX, marked.map { played.times[it] }, played.splits.map { played.times[it] })
        val marks = track(sax).marks
        assertEquals(said, marked.size, marks.size)
        var expected = marked.mapIndexed { k, i -> Marked(marks[k], i) }
        var until = Long.MAX_VALUE

        if (case == Case.Cut) {
            // Two whole beats inside the last section.
            val from = played.splits.last() + 1
            val period = periods.last()
            tracks.select(
                FrameRange(frame(played.times[from] + period / 2), frame(played.times[from] + period * 2.5)),
            )
            tracks.apply(EditKind.Cut)
            run()
            val gone = from + 1..from + 2
            expected = expected.mapIndexedNotNull { k, it ->
                val i = marked[k]
                if (i in gone) null else Marked(it.recorded, if (i > from + 2) i - 2 else i)
            }
        }
        if (case == Case.Repeat) {
            // A part across the first split is heard twice: the sections up to it, heard once, are done.
            val split = played.splits.first()
            tracks.select(FrameRange(frame(played.times[split - 2]), frame(played.times[split + 4])))
            tracks.openRepeat()
            run()
            tracks.setCopies(1)
            run()
            tracks.closeTool()
            run()
            assertTrue("$said: a copy", track(sax).numFrames > 10 * RATE)
            until = frame(played.times[split + 4])
        }
        openTempo()
        // Of a part heard twice across a split, the two sections up to it.
        val later = if (case == Case.Repeat) track(sax).sections.drop(1).map { it.tempo } else emptyList()
        if (case == Case.ByHand) {
            // The last section is set to the tempo that it was played at, and the cursor is in the first one.
            tap(9.5)
            tracks.setTempo((10_000 * periods.last() / BEAT).roundToInt())
            run()
        }
        val start = (random.nextDouble() * 0.4 * SECOND).roundToLong()
        tracks.moveTo(sax, start)
        run()
        tap(start.toDouble() / SECOND + 0.05)
        assertEquals("$said: the cursor", 0, state.section)
        val former = track(sax)

        matchTwiceAndUndo(said)
        val done = said()
        assertEquals(said, listOf(sax), done.matched)
        val rest = track(sax).sections.drop(1).map { it.tempo }
        assertEquals("$said: the rest keeps its tempo", later, rest.takeLast(later.size))
        assertOnTheirBeats(said, sax, expected, reference, until)
        assertTrue("$said: from 0:00", track(sax).start >= 0)
        assertEquals("$said: no sample, no mark", former.marks to former.edits, track(sax).marks to track(sax).edits)
        assertEquals(said, former.sections.map { it.start }, track(sax).sections.map { it.start })
        val kept = if (case == Case.ByHand) setOf(PartId(sax, sections - 1)) else emptySet()
        assertEquals(said, kept, state.sectionsByHand)
        assertEquals("$said: the cursor stays in its section", 0, state.section)
        if (seed % 9 == 0) {
            savedAndOpened("seed $seed")
        }
    }

    @Test
    fun everyMarkOfARandomTrackComesOntoItsOwnBeatOfTheReference() {
        for (seed in 0 until 140) {
            randomTrack(seed)
        }
    }

    @Test
    fun anEvenedTrackThatIsSplitKeepsEveryMarkOnItsBeat() {
        val random = Random(4)
        repeat(12) { case ->
            setUp()
            val (_, reference) = guitar()
            val period = BEAT * (0.97 + 0.06 * random.nextDouble())
            val times = List(17) { 0.4 + it * period + 0.02 * (random.nextDouble() - 0.5) }
            val sax = open(SAX, times, emptyList())
            openTempo()
            tracks.evenBeats()
            run()
            assertTrue(track(sax).evening.isNotEmpty())
            for (at in listOf(times[6], times[11])) {
                tap(track(sax).ticksAt(frame(at)).toDouble() / SECOND)
                tracks.splitHere()
                run()
            }
            assertEquals(2, track(sax).sections.size)
            tap(0.0)
            val marks = track(sax).marks.mapIndexed { i, it -> Marked(it, i) }
            matchTwiceAndUndo("evened $case")
            assertEquals(listOf(sax), said().matched)
            assertOnTheirBeats("evened $case", sax, marks, reference, Long.MAX_VALUE)
        }
    }

    /** A guitar with two sections, and a sax with two at other tempos, current, the cursor in its first section. */
    private fun twoSections(): Pair<Int, Int> {
        val (guitar) = guitar()
        val played = played(0.5, listOf(0.55, 0.45), listOf(8, 8))
        val sax = open(SAX, played.times, played.splits.map { played.times[it] })
        openTempo()
        return guitar to sax
    }

    @Test
    fun theSecondLineSaysTheResultOfTheSectionAtTheCursor() {
        val (_, sax) = twoSections()
        tap(1.0)
        match()
        val done = said()
        assertEquals(setOf(PartId(sax), PartId(sax, 1)), done.sections.keys)
        // 0.55 s a beat gives 110%, 0.45 s gives 90%: both are within what is usual.
        assertEquals(11_000.0, track(sax).tempo.toDouble(), 2.0)
        assertEquals(9_000.0, track(sax).sections.single().tempo.toDouble(), 2.0)
        val changed = done.copy(sections = mapOf(PartId(sax) to 0.2f, PartId(sax, 1) to 0f))
        assertEquals(0.2f, state.apartOf(changed))
        tap(track(sax).end.toDouble() / SECOND - 0.5)
        assertEquals(1, state.section)
        assertEquals(null, state.apartOf(changed))
        assertEquals(120f, checkNotNull(state.tempoBpm), 0.05f)
        assertTrue(checkNotNull(state.beatsPerMinute).asReference)
    }

    @Test
    fun theCursorStaysInItsSectionThroughAMatch() {
        guitar()
        val played = played(0.5, listOf(0.45, 0.55), listOf(8, 8))
        open(SAX, played.times, played.splits.map { played.times[it] })
        openTempo()
        // Just after the split, which the match moves to 4.5 s.
        tap(4.2)
        assertEquals(1, state.section)
        match()
        assertEquals(1, state.section)
    }

    @Test
    fun aLargeChangeIsToldOfTheSectionAtTheCursor() {
        guitar()
        val played = played(0.5, listOf(0.5, 0.4), listOf(8, 8))
        val sax = open(SAX, played.times, played.splits.map { played.times[it] })
        openTempo()
        tap(1.0)
        match()
        assertEquals(null, state.largeChange(said()))
        tap(track(sax).end.toDouble() / SECOND - 0.5)
        assertEquals(8_000.0, checkNotNull(state.largeChange(said())).tempo.toDouble(), 2.0)
    }

    @Test
    fun anEvenedPartThatAMatchWouldTakeOutOfTheLimitsStopsIt() {
        guitar()
        val times = (0..16).map { 0.5 + it * 0.4 - if (it > 3) 0.07 else 0.0 }
        val sax = open(SAX, times, emptyList())
        openTempo()
        tracks.evenBeats()
        run()
        assertTrue(track(sax).evening.isNotEmpty())
        tap(track(sax).ticksAt(frame(times[9])).toDouble() / SECOND)
        tracks.splitHere()
        run()
        val before = track(sax)
        assertEquals(1, before.sections.size)
        match()
        assertEquals(before, track(sax))
        assertEquals(sax, (state.evenSaid as EvenSaid.OutOfRange).id)
        assertEquals(emptyList<Int>(), said().matched)
    }

    @Test
    fun aTrackWithOneSectionSetByHandIsLeftAloneFromAnotherTrackAndNamed() {
        val (guitar, sax) = twoSections()
        tracks.setTempo(9_000)
        run()
        tracks.closeTool()
        tracks.choose(guitar)
        openTempo()
        tracks.setReference(sax)
        run()
        assertEquals("a track with sections can be the reference", sax, checkNotNull(state.match).reference)
        match()
        assertEquals(listOf(guitar), said().matched)

        tracks.closeTool()
        tracks.choose(sax)
        openTempo()
        tracks.setReference(guitar)
        tracks.closeTool()
        tracks.choose(guitar)
        openTempo()
        tracks.setReference(guitar)
        val before = track(sax)
        match()
        assertEquals(before, track(sax))
        assertEquals(listOf(sax), said().byHand)

        // From inside it, the section at the cursor is done too, and nothing of it is set by hand any more.
        tracks.closeTool()
        tracks.choose(sax)
        openTempo()
        tap(track(sax).end.toDouble() / SECOND - 0.5)
        match()
        assertEquals(listOf(sax), said().matched)
        assertEquals(emptySet<PartId>(), state.sectionsByHand)
        assertTrue(sax !in state.byHand)
    }

    @Test
    fun howFarTheMarksStayFromTheirLinesIsOfTheSectionAtTheCursor() {
        // Marks every 0.5 s, the third of the second section 0.15 s late.
        val times = List(17) { 0.5 + it * 0.5 + if (it == 12) 0.15 else 0.0 }
        open(SAX, times, listOf(times[8]))
        openTempo()
        tap(1.0)
        assertEquals(0.0, checkNotNull(marksApart(state, current)), 0.002)
        tap(8.0)
        assertTrue("${marksApart(state, current)}", checkNotNull(marksApart(state, current)) > 0.1)
    }

    @Test
    fun evenOutAgainIsSaidWhereTheSectionAtTheCursorIsEvened() {
        val times = listOf(0.5, 1.0, 1.57, 2.0, 2.5, 3.0, 3.5, 4.0)
        val sax = open(SAX, times, emptyList())
        openTempo()
        tracks.evenBeats()
        run()
        assertTrue(track(sax).evening.isNotEmpty())
        // After the last mark, the sound is as recorded: the second section has no evening.
        tap(track(sax).ticksAt(frame(4.0)).toDouble() / SECOND)
        tracks.splitHere()
        run()
        assertEquals(1, track(sax).sections.size)
        fun line(at: Double): String {
            tap(at)
            return evenForms(state.copy(evenSaid = EvenSaid.OutOfRange(sax, 0))).single()
        }
        assertTrue(line(1.0), "Even out again" in line(1.0))
        assertTrue(line(8.0), "Even out again" !in line(8.0))
    }

    @Test
    fun aReferenceWithSectionsIsOneGridAsItIsHeardAlsoForATrackWithoutASplit() {
        val (guitar, reference) = guitar(0.52)
        val sax = open(SAX, List(17) { 0.7 + it * 0.53 }, emptyList())
        openTempo()
        assertEquals(guitar, checkNotNull(state.match).reference)
        val marks = track(sax).marks.mapIndexed { i, it -> Marked(it, i) }
        match()
        assertEquals(listOf(sax), said().matched)
        // One tempo for two of the reference: the first mark on a beat, and the BPM between the two.
        assertEquals(10_392.0, track(sax).tempo.toDouble(), 120.0)
        val first = track(sax).ticksAt(marks.first().recorded).toDouble() / SECOND
        assertEquals(beatOf(reference, countOf(reference, first)), first, 0.08)
        assertTrue(checkNotNull(state.beatsPerMinute).referenceBpm != null)

        // A single mark goes onto a line of the reference, also past the split, and nothing else changes.
        tracks.closeTool()
        tracks.remove(sax)
        run()
        val one = open(SAX, listOf(7.3), emptyList())
        openTempo()
        match()
        assertEquals(listOf(one), said().onBeat)
        val at = track(one).ticksAt(frame(7.3)).toDouble() / SECOND
        assertEquals(beatOf(reference, countOf(reference, at)), at, NEAR)
        assertEquals(10_000, track(one).tempo)
    }
}

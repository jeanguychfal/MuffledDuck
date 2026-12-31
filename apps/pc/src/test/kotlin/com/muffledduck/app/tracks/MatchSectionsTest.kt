package com.muffledduck.app.tracks

import com.muffledduck.app.fakes.FakeBeatEngine
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.model.TimeLine
import com.muffledduck.app.ui.tracks.evenForms
import com.muffledduck.app.ui.tracks.marksApart
import com.muffledduck.app.ui.tracks.matchForms
import java.util.Random
import kotlin.math.abs
import kotlin.math.floor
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

    /**
     * A mark of the track, the number of its beat as it was played, not whole for a place between two, and how far from
     * that it can be heard.
     */
    private class Marked(val recorded: Long, val beat: Double, val near: Double = NEAR) {
        constructor(recorded: Long, beat: Int) : this(recorded, beat.toDouble())
    }

    /** Where the reference has the place [beat] between two of its beats. */
    private fun beatAt(reference: List<Double>, beat: Double): Double {
        val n = floor(beat).toInt()
        return beatOf(reference, n) + (beat - n) * (beatOf(reference, n + 1) - beatOf(reference, n))
    }

    /**
     * The [marks], wherever they are heard in the sound of the track [id], are each as many beats of [reference] after
     * the first one as was played. What is heard after a part that is repeated is [repeated] beats later than that, a
     * number that is not whole if the part is no whole number of beats.
     */
    private fun assertOnTheirBeats(
        said: String,
        id: Int,
        marks: List<Marked>,
        reference: List<Double>,
        repeated: Double = 0.0,
    ) {
        val track = track(id)
        val pieces = EditedTime.pieces(track.recordedFrames, track.edits)
        var zero: Int? = null
        var checked = 0
        for (mark in marks) {
            val heard = pieces.filter { mark.recorded >= it.recorded && mark.recorded < it.recorded + it.length }
            for (piece in heard) {
                val seconds = track.ticksAt(piece.first + mark.recorded - piece.recorded).toDouble() / SECOND
                val beat = mark.beat + if (piece.first > piece.recorded) repeated else 0.0
                val first = zero ?: (countOf(reference, seconds) - beat).roundToInt()
                zero = first
                assertEquals("$said: beat $beat at $seconds", beatAt(reference, first + beat), seconds, mark.near)
                checked++
            }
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

    private fun randomTrack(seed: Int, case: Case) {
        val random = Random(seed.toLong())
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
        var repeated = 0.0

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
            // A part across the first split, from anywhere to anywhere, is heard twice.
            val split = played.splits.first()
            val from = split - 0.3 - 3.4 * random.nextDouble()
            val to = split + 0.2 + 3.6 * random.nextDouble()
            fun at(beat: Double) =
                played.times[split] + (beat - split) * periods[if (beat < split) 0 else 1]
            tracks.select(FrameRange(frame(at(from)), frame(at(to))))
            tracks.openRepeat()
            run()
            tracks.setCopies(1)
            run()
            tracks.closeTool()
            run()
            assertTrue("$said: a copy", track(sax).numFrames > track(sax).recordedFrames)
            repeated = to - from
            // The third section is not done: it keeps its tempo, as asserted below.
            if (sections > 2) {
                val done = marks.take(marked.count { it <= played.splits[1] }).toSet()
                expected = expected.filter { it.recorded in done }
            }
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
        assertOnTheirBeats(said, sax, expected, reference, repeated)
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
        val cases = Case.entries - Case.Repeat
        for (seed in 0 until 3 * cases.size) {
            randomTrack(seed, cases[seed % cases.size])
        }
    }

    @Test
    fun everyMarkOfARandomTrackWithARepeatAcrossASplitComesOntoItsPlaceWhereverItIsHeard() {
        for (seed in 0 until 8) {
            randomTrack(seed, Case.Repeat)
        }
    }

    /** A guitar, and a sax of three sections, current, with the beats around its first split heard twice. */
    private fun repeatedBeforeTheLastSection(): Int {
        guitar()
        val played = played(0.5, listOf(0.52, 0.48, 0.5), listOf(6, 6, 6))
        val sax = open(SAX, played.times, played.splits.map { played.times[it] })
        tracks.select(FrameRange(frame(played.times[4]), frame(played.times[8])))
        tracks.openRepeat()
        run()
        tracks.setCopies(1)
        run()
        tracks.closeTool()
        openTempo()
        return sax
    }

    private fun line() = matchForms(state, checkNotNull(state.current)).firstOrNull().orEmpty()

    @Test
    fun aSectionLeftOutOfAMatchIsSaidAndSaveThisSoundThenMatchDoesAll() {
        val sax = repeatedBeforeTheLastSection()
        tap(1.0)
        match()
        assertEquals(listOf(sax), said().partly)
        assertEquals("Not all matched. Save this sound, then Match.", line())
        tracks.closeTool()
        tracks.save()
        run()
        tracks.saveNamed("jam")
        run()
        tracks.saveSound(false, "copy")
        run()
        openTempo()
        match()
        assertEquals(listOf(sax), said().matched)
        assertEquals(emptyList<Int>(), said().partly)
        assertEquals((0..track(sax).sections.size).map { PartId(sax, it) }.toSet(), said().sections.keys)
        assertTrue(line(), "Not all" !in line())
    }

    @Test
    fun aSectionKeptAsItWasSetByHandIsNotSaidToBeLeftOut() {
        val sax = repeatedBeforeTheLastSection()
        tap(track(sax).end.toDouble() / SECOND - 0.5)
        tracks.setTempo(10_100)
        run()
        tap(1.0)
        match()
        assertEquals(listOf(sax), said().matched)
        assertEquals(emptyList<Int>(), said().partly)
    }

    @Test
    fun whatIsLeftOutIsSaidInShorterFormsAfterAWarningAndByNameOfAnotherTrack() {
        val sax = repeatedBeforeTheLastSection()
        tap(1.0)
        match()
        val done = said()
        fun forms(changed: MatchSaid.Done): List<String> {
            val shown = state.copy(match = checkNotNull(state.match).copy(said = changed))
            return matchForms(shown, checkNotNull(shown.current))
        }
        val short = "Not all sections matched."
        val long = "Not all matched. Save this sound, then Match."
        assertEquals(listOf(long, short), forms(done))
        val guitar = state.tracks.first { it.id != sax }.id
        val warned = forms(done.copy(noBeat = listOf(guitar)))
        assertTrue("$warned", "No clear beat" in warned.first() && warned.first().endsWith(" $short"))
        assertTrue("$warned", short !in warned.last())
        val full = forms(done.copy(noRoom = listOf(guitar)))
        assertTrue("$full", full.first().endsWith(" $short") && "No room" in full.last() && short !in full.last())
        val name = track(guitar).recording.name
        val other = forms(done.copy(matched = listOf(guitar, sax), partly = listOf(guitar)))
        assertTrue("$other", other.any { it.endsWith(" $name: $long") })
        assertTrue("$other", other.containsAll(listOf("$name: $long", "$name: $short")))
        // Of the current track alone: a large change and a mark that is not sure go first.
        val shown = state.copy(match = checkNotNull(state.match).copy(said = done))
        val fast = shown.copy(tracks = shown.tracks.map { if (it.id == sax) it.copy(tempo = 13_000) else it })
        val large = matchForms(fast, checkNotNull(fast.current))
        assertTrue("$large", large.size == 2 && large.first() == "${large.last()} $short")
        assertTrue("$large", large.last().startsWith("Large change"))
        val match = checkNotNull(shown.match)
        val part = PartId(sax, shown.section)
        val lines = checkNotNull(match.marked[part])
        val unsure = MarkedLines(lines.beats, 1.0, lines.next, lines.apart, lines.slowest, lines.fastest)
        val doubted = shown.copy(match = match.copy(marked = match.marked + (part to unsure)))
        val asked = matchForms(doubted, checkNotNull(doubted.current))
        assertTrue("$asked", asked.single().startsWith("Not sure of the beats near"))
    }

    /**
     * A sax of two sections of 8 beats, of 0.52 s and 0.48 s, with a mark on every beat, the one on the beat 9 [late]
     * seconds late, split on the beat 8, with the beats 6 up to [to] heard twice; matched to the guitar.
     */
    private fun repeatAcrossTheSplit(to: Int, late: Double) {
        val (_, reference) = guitar()
        val played = played(0.5, listOf(0.52, 0.48), listOf(8, 8))
        val sax = open(SAX, played.times.mapIndexed { i, it -> if (i == 9) it + late else it }, listOf(played.times[8]))
        val marks = track(sax).marks.mapIndexed { i, it -> Marked(it, i.toDouble(), near(i, late)) }
        tracks.select(FrameRange(frame(played.times[6]), frame(played.times[to])))
        tracks.openRepeat()
        run()
        tracks.setCopies(1)
        run()
        tracks.closeTool()
        run()
        openTempo()
        tap(1.0)
        match()
        assertEquals(listOf(sax), said().matched)
        assertEquals(10_400.0, track(sax).tempo.toDouble(), 30.0)
        assertEquals(9_600.0, track(sax).sections.single().tempo.toDouble(), 40.0)
        assertOnTheirBeats("to $to", sax, marks, reference, (to - 6).toDouble())
    }

    private fun near(beat: Int, late: Double) = if (beat == 9) NEAR + late else NEAR

    @Test
    fun aSectionHeardAgainHasTheTempoOfAllItsMarksNotOfTheFewBeforeTheRepeat() {
        repeatAcrossTheSplit(to = 10, late = 0.02)
    }

    @Test
    fun aSectionHeardAgainThatFirstHasOnlyItsFirstMarkIsMatchedByAllItsMarks() {
        repeatAcrossTheSplit(to = 9, late = 0.0)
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
            assertOnTheirBeats("evened $case", sax, marks, reference)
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
    fun upToSoManySecondsApartIsSaidOfTheSectionAtTheCursorWhereThatOneIsNotEvened() {
        guitar()
        // Marks every 0.5 s, the third of the second section 0.12 s late, that of the first one only 0.02 s.
        val late = mapOf(3 to 0.02, 11 to 0.12)
        val times = List(17) { 0.5 + it * 0.5 + (late[it] ?: 0.0) }
        val sax = open(SAX, times, listOf(times[8]))
        openTempo()
        tap(1.0)
        tracks.evenBeats()
        run()
        assertTrue(state.evened)
        match()
        assertEquals(listOf(sax), said().matched)
        fun line(at: Double): String {
            tap(at)
            return matchForms(state, current).first()
        }
        assertTrue(line(1.0), "Up to " !in line(1.0))
        assertTrue(line(8.0), "Up to " in line(8.0))
    }

    @Test
    fun aTrackWithSectionsThatAMatchWouldMakeEndAfterThirtyOneMinutesStays() {
        guitar()
        val played = played(0.5, listOf(0.45, 0.45), listOf(8, 8))
        val sax = open(SAX, played.times, played.splits.map { played.times[it] })
        tracks.moveTo(sax, TimeLine.LONGEST)
        run()
        openTempo()
        val before = track(sax)
        assertEquals(TimeLine.LONGEST, before.end)
        match()
        assertEquals(before, track(sax))
        assertEquals(listOf(sax), said().noRoom)
        assertEquals(emptyList<Int>(), said().matched)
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

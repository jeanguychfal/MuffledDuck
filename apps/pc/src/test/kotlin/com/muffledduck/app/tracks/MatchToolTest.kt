package com.muffledduck.app.tracks

import com.muffledduck.app.DirectExecutor
import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.audio.NativeTunerEngine
import com.muffledduck.app.fakes.FakeBeatEngine
import com.muffledduck.app.fakes.FakeCallMonitor
import com.muffledduck.app.fakes.FakeFilePlayer
import com.muffledduck.app.fakes.FakeImportEngine
import com.muffledduck.app.fakes.FakePitchEngine
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.fakes.FakeToneEngine
import com.muffledduck.app.fakes.FakeTunerEngine
import com.muffledduck.app.fakes.beatLines
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.model.TimeLine
import com.muffledduck.app.record.Recording
import com.muffledduck.app.wiring.AppControllers
import java.io.File
import java.lang.reflect.Modifier
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.roundToLong
import kotlin.math.abs
import kotlin.math.PI
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val GUITAR = "guitar_E2"
private const val SAX = "sax solo"
private const val DRUMS = "drum loop"
private const val VOICE = "my voice"
private const val RATE = 48_000L
private const val FRAMES = 10 * RATE
private const val SECOND = TICKS_PER_SECOND.toLong()

/**
 * **Match** in the window, with fakes (ADR 0019). Every recording is 10 s. The fake engine gives guitar 100 BPM, sax
 * 96, drums 120 and voice 80, and brings a track to the BPM of the reference without moving it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MatchToolTest private constructor(private val window: TestWindow) : TrackWindow by window {
    constructor() : this(TestWindow())

    @get:Rule
    override val temporary = window.temporary

    private val beats = FakeBeatEngine()
    private val worker = Gate(dispatcher)

    private val match: MatchState get() = checkNotNull(state.match)

    @Before
    fun setUp() {
        writeRecordings(GUITAR, SAX, DRUMS, VOICE)
        startApp(importDispatcher = worker, withProjects = true, beatEngine = beats)
        run()
        for ((name, bpm) in listOf(GUITAR to 100f, SAX to 96f, DRUMS to 120f, VOICE to 80f)) {
            beats.lines[recording(name).file] = beatLines(bpm)
        }
    }

    /** Opens the [names] as tracks, the last one current. Gives their ids. */
    private fun open(vararg names: String): List<Int> {
        tracks.open(recording(names.first()))
        run()
        if (names.size > 1) {
            tracks.openPicker()
            names.drop(1).forEach { tracks.toggle(recording(it)) }
            tracks.addPicked()
            run()
        }
        return state.tracks.map { it.id }
    }

    private fun openTempo() {
        tracks.openTempo()
        run()
    }

    private fun tap() {
        tracks.match()
        run()
    }

    private fun done(): MatchSaid.Done = match.said as MatchSaid.Done

    private fun undoAll(): Int {
        var steps = 0
        while (state.canUndo) {
            tracks.undo()
            run()
            steps++
        }
        return steps
    }

    private fun setTempo(id: Int, tempo: Int) {
        tracks.choose(id)
        openTempo()
        tracks.setTempo(tempo)
        run()
    }

    // ---- One tap (AC38) ----

    @Test
    fun oneTapAfterTempoOpensMatchesTheTracksInOneStep() {
        val (guitar, sax) = open(GUITAR, SAX)
        openTempo()
        assertTrue(state.canMatch)
        assertEquals(guitar, match.reference)
        tap()
        assertEquals(10_417, track(sax).tempo)
        assertEquals("the reference never changes", 10_000, track(guitar).tempo)
        assertEquals(listOf(sax), done().matched)
        assertNull(done().apart)
        assertNull(state.question)
        assertEquals(Tool.Tempo, state.tool)
        assertNull(match.percent)
        assertEquals("the step of adding, and that of the match", 2, undoAll())
    }

    @Test
    fun withOneTrackThereIsNothingToMatch() {
        open(GUITAR)
        openTempo()
        assertFalse(state.canMatch)
        assertNull(match.reference)
        tap()
        assertNull(match.percent)
        assertNull(match.said)
    }

    @Test
    fun matchAndTheChoiceOfTheReferenceNeedTheTempoTool() {
        val (_, sax) = open(GUITAR, SAX)
        tap()
        tracks.setReference(sax)
        assertNull(state.match)
        openTempo()
        tracks.closeTool()
        tap()
        tracks.setReference(sax)
        assertNull(match.said)
        assertFalse(match.chosen)
        assertEquals(10_000, track(sax).tempo)
    }

    @Test
    fun theBeatsOfATrackWithMarksAreMatchedAsMarks() {
        val (guitar, sax, drums) = open(GUITAR, SAX, DRUMS)
        openTempo()
        // Marks in the reference do not count: only those of the track that moves.
        for ((id, at) in listOf(guitar to SECOND, guitar to 2 * SECOND, sax to SECOND, sax to 2 * SECOND)) {
            tracks.choose(id)
            tracks.tap(at)
            tracks.markBeat(0)
            run()
        }
        tracks.choose(drums)
        tap()
        val from = beats.matches.map { it.second }.zip(beats.matchedFromMarks).toMap()
        assertEquals(mapOf(recording(SAX).file to true, recording(DRUMS).file to false), from)
    }

    // ---- The reference (AC41) ----

    @Test
    fun theReferenceIsTheFirstOtherTrackWithAClearBeat() {
        val (guitar, sax, drums) = open(GUITAR, SAX, DRUMS)
        beats.noBeat.add(recording(GUITAR).file)
        openTempo()
        assertEquals("in advance, before any tap", sax, match.reference)
        tap()
        assertEquals(sax, match.reference)
        assertFalse(match.chosen)
        assertEquals(10_000, track(sax).tempo)
        assertEquals(8_000, track(drums).tempo)
        assertEquals(listOf(guitar), done().noBeat)
        // It stays, also with another current track.
        tracks.choose(sax)
        assertEquals(sax, match.reference)
    }

    @Test
    fun oneTrackLeadsWhicheverIsCurrentAndNeverMoves() {
        val (guitar, sax, drums) = open(GUITAR, SAX, DRUMS)
        openTempo()
        for (id in listOf(sax, guitar, drums)) {
            tracks.choose(id)
            assertEquals(guitar, match.reference)
        }
        // The leader is the current one: the tap works too.
        tracks.choose(guitar)
        val before = track(guitar)
        tap()
        assertEquals(listOf(sax, drums), done().matched)
        assertEquals(before, track(guitar))
        // The BPM of the leader changes, and the others follow at the next tap.
        tracks.setTempo(9_000)
        tap()
        assertEquals(listOf(9_000, 9_375, 7_500), listOf(guitar, sax, drums).map { track(it).tempo })
    }

    @Test
    fun theFirstMatchFixesTheLeader() {
        val (guitar, sax) = open(GUITAR, SAX)
        beats.noBeat.add(recording(GUITAR).file)
        openTempo()
        assertEquals(sax, match.reference)
        tap()
        beats.noBeat.clear()
        tracks.closeTool()
        openTempo()
        assertEquals("not the first with a beat now", sax, match.reference)
        tap()
        assertEquals(listOf(guitar), done().matched)
        // Without its beats it is said, and no other one takes its place.
        beats.noBeat.add(recording(SAX).file)
        tracks.closeTool()
        openTempo()
        val before = state.tracks
        tap()
        assertEquals(MatchSaid.NoBeatInReference(sax), match.said)
        assertEquals(before, state.tracks)
    }

    @Test
    fun aChosenReferenceIsUsedAndNeverReplaced() {
        val (guitar, sax, drums) = open(GUITAR, SAX, DRUMS)
        openTempo()
        tracks.setReference(sax)
        assertEquals(sax, match.reference)
        assertTrue(match.chosen)
        assertEquals("choosing changes no tempo", listOf(10_000, 10_000, 10_000), state.tracks.map { it.tempo })
        assertEquals("and is no step", 1, state.tracks.count { it.id == guitar })
        tap()
        assertEquals(10_000, track(sax).tempo)
        assertEquals(8_000, track(drums).tempo)

        // Without a clear beat, it is said, and nothing changes.
        beats.noBeat.add(recording(SAX).file)
        val before = state.tracks
        tracks.closeTool()
        openTempo()
        tap()
        assertEquals(MatchSaid.NoBeatInReference(sax), match.said)
        assertEquals(sax, match.reference)
        assertEquals(before, state.tracks)
    }

    @Test
    fun aMutedTrackCanBeTheReferenceAndIsMatchedToo() {
        val (guitar, sax, drums) = open(GUITAR, SAX, DRUMS)
        tracks.setMuted(guitar, true)
        tracks.setMuted(sax, true)
        openTempo()
        tap()
        assertEquals(guitar, match.reference)
        assertEquals(10_417, track(sax).tempo)
        assertEquals(listOf(sax, drums), done().matched)
    }

    @Test
    fun aRemovedReferenceIsReplaced() {
        val (guitar, sax, drums) = open(GUITAR, SAX, DRUMS)
        openTempo()
        tracks.setReference(sax)
        tap()
        tracks.remove(sax)
        run()
        openTempo()
        assertEquals(guitar, match.reference)
        assertFalse(match.chosen)
        assertTrue(match.matched.isEmpty())
        assertNotNull(track(drums))
    }

    // ---- Which tracks change (AC42, AC46) ----

    @Test
    fun tracksSetByHandAreMatchedTooInOneStep() {
        val (_, sax, drums, voice) = open(GUITAR, SAX, DRUMS, VOICE)
        setTempo(sax, 9_000)
        setTempo(drums, 11_000)
        tracks.choose(voice)
        val before = state.tracks
        tap()
        assertEquals(listOf(10_417, 8_333, 12_500), listOf(sax, drums, voice).map { track(it).tempo })
        assertEquals(listOf(sax, drums, voice), done().matched)
        tracks.undo()
        run()
        assertEquals(before, state.tracks)
    }

    @Test
    fun aSecondMatchAddsNoStepAndUndoTakesTheWholeMatchBack() {
        val (_, sax, drums) = open(GUITAR, SAX, DRUMS)
        beats.answer = { _, _, found -> BeatMatch(found.tempo, 1.5, found.apart, found.reference, found.track) }
        openTempo()
        val before = state.tracks
        tap()
        val matched = state.tracks
        assertEquals(1.5 * SECOND, track(sax).start.toDouble(), 0.5)
        assertEquals(1.5 * SECOND, track(drums).start.toDouble(), 0.5)
        tap()
        assertEquals(matched, state.tracks)
        assertEquals(listOf(sax, drums), done().matched)
        tracks.undo()
        run()
        assertEquals(before, state.tracks)
        assertNull("what was said is over", match.said)
    }

    @Test
    fun trackCountedAtSixtyAndAHundredAndTwentyAreMatchedAtOneHundredPercent() {
        val (_, sax) = open(GUITAR, SAX)
        beats.lines[recording(GUITAR).file] = beatLines(60f)
        beats.lines[recording(SAX).file] = beatLines(120f)
        openTempo()
        tap()
        assertEquals(10_000, track(sax).tempo)
        assertEquals(BeatsPerMinute(60f, state.tracks.first().id, 60f, true), state.beatsPerMinute)
    }

    @Test
    fun aTrackThatIsNotSureStaysAndIsNamedAndWithNoChangeThereIsNoStep() {
        val (_, sax, drums) = open(GUITAR, SAX, DRUMS)
        beats.answer = { _, track, found -> found.takeIf { track != recording(SAX).file } }
        beats.noBeat.add(recording(DRUMS).file)
        openTempo()
        tap()
        assertEquals(10_000, track(sax).tempo)
        assertEquals(listOf(sax, drums), done().noBeat)
        assertTrue(done().matched.isEmpty())
        assertEquals("only the step of adding", 1, undoAll())
    }

    @Test
    fun withNoClearBeatAnywhereNothingIsDone() {
        open(GUITAR, SAX)
        beats.noBeat.add(recording(GUITAR).file)
        beats.noBeat.add(recording(SAX).file)
        openTempo()
        tap()
        assertEquals(MatchSaid.NoBeat, match.said)
        assertNull(state.beatsPerMinute)
        assertEquals(1, undoAll())
    }

    @Test
    fun withAClearBeatInTheCurrentTrackOnlyTheOthersAreNamed() {
        val (guitar, sax) = open(GUITAR, SAX)
        beats.noBeat.add(recording(GUITAR).file)
        openTempo()
        tap()
        assertEquals(10_000, track(sax).tempo)
        assertEquals(listOf(guitar), done().noBeat)
    }

    @Test
    fun aTrackThatWouldEndAfterThirtyOneMinutesStays() {
        val (_, sax, drums) = open(GUITAR, SAX, DRUMS)
        tracks.moveTo(sax, TimeLine.LONGEST)
        beats.lines[recording(SAX).file] = beatLines(120f)
        openTempo()
        val before = track(sax)
        tap()
        assertEquals(before, track(sax))
        assertEquals(listOf(sax), done().noRoom)
        assertEquals(listOf(drums), done().matched)
    }

    @Test
    fun aFileThatCannotBeReadIsSaidAndTheOthersAreMatched() {
        val (_, sax, drums) = open(GUITAR, SAX, DRUMS)
        beats.failing.add(recording(SAX).file)
        openTempo()
        tap()
        assertEquals(TracksProblem.SoundGone(SAX), state.problem)
        assertEquals(10_000, track(sax).tempo)
        assertEquals(listOf(drums), done().matched)
        assertTrue(lines.none { SAX in it || folder.path in it })
        // It is tried again at the next tap.
        beats.failing.clear()
        tap()
        assertNull(state.problem)
        assertEquals(10_417, track(sax).tempo)
    }

    @Test
    fun beatsThatFailAreNoClearBeat() {
        val (_, sax) = open(GUITAR, SAX)
        beats.beatsFailing.add(recording(SAX).file)
        openTempo()
        tap()
        assertEquals(listOf(sax), done().noBeat)
    }

    @Test
    fun aMatchThatThrowsChangesNothing() {
        open(GUITAR, SAX)
        beats.answer = { _, _, _ -> throw IllegalStateException(folder.path) }
        openTempo()
        val before = state.tracks
        tap()
        assertEquals(before, state.tracks)
        assertNull(match.percent)
        assertTrue(state.ready)
        assertTrue(lines.any { "cannot be matched" in it })
        assertTrue(lines.none { folder.path in it })
    }

    @Test
    fun theBeatsAreThoseThatTheEditsLeave() {
        val (guitar, sax) = open(GUITAR, SAX)
        tracks.select(FrameRange(RATE, 3 * RATE))
        tracks.apply(EditKind.Cut)
        run()
        openTempo()
        tap()
        val pieces = beats.beatsCalls.associate { it.first to it.second }
        assertEquals(listOf(Piece(0, 0, FRAMES)), pieces[recording(GUITAR).file])
        assertEquals(EditedTime.pieces(FRAMES, track(sax).edits), pieces[recording(SAX).file])
        assertNotNull(track(guitar))
    }

    // ---- The search ----

    @Test
    fun openingTempoSearchesTheCurrentTrackAndTheReferenceFirstAndChangesNothing() {
        val ids = open(GUITAR, SAX, DRUMS)
        val before = state.tracks
        openTempo()
        assertEquals(listOf(DRUMS, GUITAR, SAX).map { recording(it).file }, beats.opens)
        assertEquals(3, beats.closes)
        assertEquals(before, state.tracks)
        assertNull(match.percent)
        assertNull(match.said)
        assertEquals("that of the lines heard", 120f, state.beatsPerMinute!!.bpm, 0.01f)
        assertTrue(beats.matches.isEmpty())
        // Kept while the window is open.
        tracks.closeTool()
        openTempo()
        tap()
        assertEquals(3, beats.opens.size)
        assertEquals(ids, state.tracks.map { it.id })
    }

    @Test
    fun aSearchIsStoppedByWhatNeedsTheMachineAndGoesOnAfterwards() {
        val stops = listOf<() -> Unit>(
            { tracks.setBlocked(true) },
            { tracks.closeTool() },
        )
        open(GUITAR, SAX)
        for ((index, stop) in stops.withIndex()) {
            tracks.setBlocked(false)
            val taken = beats.stepsTaken
            var stopped = false
            beats.onStep = {
                if (!stopped) {
                    stopped = true
                    stop()
                }
            }
            openTempo()
            assertEquals("stop $index: at the end of its step", taken + 1, beats.stepsTaken)
            assertEquals(beats.opens.size, beats.closes)
        }
        beats.onStep = {}
        openTempo()
        assertEquals("then each file to its end", 2 + 2 * beats.steps, beats.stepsTaken)
    }

    @Test
    fun theSplicesWaitForTheSearch() {
        val (_, sax) = open(GUITAR, SAX)
        setTempo(sax, 9_000)
        tracks.closeTool()
        engine.plannings.clear()
        // A track that is not searched yet.
        tracks.openPicker()
        tracks.toggle(recording(DRUMS))
        tracks.addPicked()
        run()
        // Nothing is left on its way, and the splices of the window as it is are planned.
        pass(1_000)
        engine.plannings.clear()
        worker.held = true
        openTempo()
        pass(1_000)
        assertTrue("not beside the search", engine.plannings.isEmpty())
        assertEquals("nor waiting for the worker beside it", 1, worker.waiting.size)
        worker.held = false
        while (worker.waiting.isNotEmpty()) {
            worker.waiting.removeFirst().run()
            run()
        }
        pass(300)
        assertEquals(1, engine.plannings.size)
    }

    @Test
    fun theTapPausesSaysHowFarAndDisablesTheRest() {
        val (guitar, sax) = open(GUITAR, SAX)
        val percents = mutableListOf<Int?>()
        openTempo()
        tracks.closeTool()
        // The search of the opening is given up before its first step is done.
        beats.opens.clear()
        tracks.open(recording(GUITAR))
        tracks.choose(sax)
        openTempo()
        tracks.closeTool()
        tracks.play()
        assertTrue(state.playing)
        worker.held = true
        openTempo()
        tracks.match()
        assertFalse(state.playing)
        assertNotNull(match.percent)
        assertFalse(state.ready)
        assertFalse(state.canUndo)
        assertFalse(state.canMatch)
        val before = state.tracks
        tracks.setTempo(9_000)
        tracks.moveTo(sax, SECOND)
        tracks.choose(guitar)
        tracks.setReference(sax)
        tracks.play()
        tracks.openVolume()
        assertEquals(before, state.tracks)
        assertEquals(sax, state.currentId)
        assertFalse(state.playing)
        assertEquals(Tool.Tempo, state.tool)
        percents.add(match.percent)
        worker.held = false
        while (worker.waiting.isNotEmpty()) {
            worker.waiting.removeFirst().run()
            run()
            percents.add(match.percent)
        }
        assertNull(match.percent)
        assertEquals(10_417, track(sax).tempo)
    }

    @Test
    fun thePercentageNeverGoesBack() {
        open(GUITAR, SAX, DRUMS)
        beats.steps = 10
        val percents = mutableListOf<Int>()
        // The drums fail late in their search: what was counted of them is not taken back.
        beats.failing.clear()
        beats.onStep = {
            if (it == 8 && beats.opens.last() == recording(DRUMS).file) {
                beats.failing.add(recording(DRUMS).file)
            }
            state.match?.percent?.let { percent -> percents.add(percent) }
        }
        worker.held = true
        openTempo()
        tracks.match()
        worker.held = false
        while (worker.waiting.isNotEmpty()) {
            worker.waiting.removeFirst().run()
            run()
        }
        assertEquals(percents.sorted(), percents)
        assertTrue(percents.toString(), percents.distinct().size > 10)
        assertTrue(percents.all { it in 0..99 })
    }

    @Test
    fun givenUpAtAnyMomentNothingHasChanged() {
        val gives = listOf<Pair<String, () -> Unit>>(
            "done" to { tracks.closeTool() },
            "a take" to { tracks.setBlocked(true) },
            "leaving" to { tracks.leave() },
        )
        for ((name, give) in gives) {
            // Each step of each file, then the match itself.
            var moment = 0
            var finished = false
            while (!finished) {
                tracks.setBlocked(false)
                if (state.question != null) {
                    tracks.answer(Answer.Cancel)
                }
                // A new window: nothing is known, so that every step is taken again.
                if (state.tracks.isNotEmpty()) {
                    tracks.leave()
                    tracks.answer(Answer.Close)
                    run()
                }
                open(GUITAR, SAX)
                val was = state.tracks
                worker.held = true
                openTempo()
                tracks.match()
                var steps = 0
                while (worker.waiting.isNotEmpty() && steps < moment) {
                    worker.waiting.removeFirst().run()
                    run()
                    steps++
                }
                finished = state.match?.percent == null
                if (!finished) {
                    give()
                }
                worker.held = false
                while (worker.waiting.isNotEmpty()) {
                    worker.waiting.removeFirst().run()
                    run()
                }
                if (!finished && state.tracks.isNotEmpty()) {
                    assertNull("$name, $moment", state.match?.percent)
                    assertNull("$name, $moment", state.match?.said)
                    assertEquals("$name, $moment", was, state.tracks)
                }
                moment++
            }
            assertTrue("$name was given up at several moments", moment > 2)
        }
    }

    @Test
    fun givenUpWhileTheMatchIsWorkedOutNothingChanges() {
        open(GUITAR, SAX)
        openTempo()
        val before = state.tracks
        for (give in listOf<() -> Unit>({ tracks.closeTool() }, { tracks.setBlocked(true) })) {
            tracks.setBlocked(false)
            openTempo()
            // The rises are known: what waits is the match.
            worker.held = true
            tracks.match()
            run()
            assertEquals(1, worker.waiting.size)
            give()
            worker.held = false
            worker.waiting.removeFirst().run()
            run()
            assertEquals(before, state.tracks)
            assertNull(match.percent)
            assertNull(match.said)
            assertTrue(beats.matches.isEmpty())
        }
    }

    @Test
    fun aRecordingCannotBeOpenedOverASearchAndTheWindowCanBeLeft() {
        open(GUITAR, SAX)
        worker.held = true
        openTempo()
        tracks.match()
        tracks.open(recording(DRUMS))
        assertNull(state.question)
        assertNotNull(match.percent)
        tracks.leave()
        assertNull(state.match?.percent)
        if (state.question != null) {
            tracks.answer(Answer.Close)
        }
        worker.held = false
        while (worker.waiting.isNotEmpty()) {
            worker.waiting.removeFirst().run()
            run()
        }
        run()
        assertTrue(state.tracks.all { it.tempo == 10_000 })
    }

    // ---- Correcting by hand (AC45, AC47, AC48) ----

    @Test
    fun rightAfterAMatchTheTempoIsChangedByHandFromTheMatchedValue() {
        val (_, sax) = open(GUITAR, SAX)
        openTempo()
        tap()
        tracks.changeTempo(10, goesOn = false)
        assertEquals(10_427, track(sax).tempo)
        tracks.changeTempo(-10, goesOn = false)
        assertEquals(10_417, track(sax).tempo)
        tracks.setTempo(10_420)
        tracks.changeTempo(10, goesOn = false)
        assertEquals(10_430, track(sax).tempo)
    }

    @Test
    fun afterACorrectionUndoGivesTheMatchedTempoThenThatOfBefore() {
        val (_, sax) = open(GUITAR, SAX)
        beats.answer = { _, _, found -> BeatMatch(found.tempo, 2.0, 0f, found.reference, found.track) }
        openTempo()
        tap()
        tracks.setTempo(9_900)
        tracks.undo()
        run()
        assertEquals(10_417, track(sax).tempo)
        tracks.undo()
        run()
        assertEquals(10_000, track(sax).tempo)
        assertEquals(0, track(sax).start)
    }

    @Test
    fun undoKeepsAWholeViewWholeWhenOnlyAnotherTrackMoved() {
        val (guitar, sax) = open(GUITAR, SAX)
        beats.answer = { _, _, found -> BeatMatch(10_000, 30.0, 0f, found.reference, found.track) }
        openTempo()
        tracks.setReference(sax)
        assertEquals(sax, state.currentId)
        assertEquals(FrameRange(0, state.whole), state.view)
        val short = state.whole
        tap()
        assertEquals(30 * SECOND, track(guitar).start)
        assertTrue(state.whole > short)
        assertEquals(FrameRange(0, state.whole), state.view)
        assertEquals("the current track stays", sax, state.currentId)
        tracks.undo()
        run()
        assertEquals(FrameRange(0, short), state.view)
        assertEquals(sax, state.currentId)
    }

    @Test
    fun undoOfAMatchThatBroughtATrackBackKeepsAWholeViewWhole() {
        val (guitar, sax) = open(GUITAR, SAX)
        tracks.moveTo(guitar, 30 * SECOND)
        beats.answer = { _, _, found -> BeatMatch(10_000, 0.0, 0f, found.reference, found.track) }
        openTempo()
        tracks.setReference(sax)
        tracks.show(FrameRange(0, state.whole))
        val long = state.whole
        tap()
        assertEquals(0, track(guitar).start)
        assertEquals(FrameRange(0, state.whole), state.view)
        tracks.undo()
        run()
        assertEquals(FrameRange(0, long), state.view)
    }

    @Test
    fun theBeatsPerMinuteFollowEachCorrectionAndAgreeWithinATenth() {
        val (guitar, _) = open(GUITAR, SAX)
        openTempo()
        assertEquals("before a match, that of the lines heard", 96f, state.beatsPerMinute!!.bpm, 0.01f)
        tap()
        val matched = checkNotNull(state.beatsPerMinute)
        assertEquals(100f, matched.bpm, 0.01f)
        assertEquals(100f, matched.referenceBpm)
        assertEquals(guitar, matched.reference)
        assertTrue(matched.asReference)
        for ((tempo, agrees) in listOf(10_427 to true, 10_428 to false, 10_406 to false, 10_407 to true)) {
            tracks.setTempo(tempo)
            val said = checkNotNull(state.beatsPerMinute)
            assertEquals(96f * tempo / 10_000, said.bpm, 0.001f)
            assertEquals("$tempo", agrees, said.asReference)
            assertNull("the figure of the tap is over", match.said)
        }
        tracks.choose(guitar)
        assertEquals(BeatsPerMinute(100f), state.beatsPerMinute)
        tracks.setTempo(11_000)
        assertEquals(110f, checkNotNull(state.beatsPerMinute).bpm, 0.01f)
        tracks.closeTool()
        assertNull(state.beatsPerMinute)
    }

    @Test
    fun aTrackNotMatchedIsGivenInTheCountOfTheReference() {
        val (_, sax) = open(GUITAR, SAX)
        beats.lines[recording(GUITAR).file] = beatLines(60f)
        beats.lines[recording(SAX).file] = beatLines(120f)
        setTempo(sax, 10_000 - 1)
        setTempo(sax, 10_000)
        val drums = run {
            tracks.openPicker()
            tracks.toggle(recording(DRUMS))
            tracks.addPicked()
            run()
            state.currentId!!
        }
        openTempo()
        tap()
        tracks.choose(sax)
        val said = checkNotNull(state.beatsPerMinute)
        assertEquals(60f, said.bpm, 0.01f)
        assertTrue(said.asReference)
        assertNotNull(drums)
    }

    // ---- The lines (AC49, which ones) ----

    @Test
    fun theLinesAreThoseThatTheMatchUsed() {
        val (guitar, sax, drums) = open(GUITAR, SAX, DRUMS)
        val used = beatLines(50f)
        beats.answer = { _, track, found ->
            BeatMatch(found.tempo, found.startSeconds, 0f, found.reference, used)
                .takeIf { track == recording(SAX).file }
        }
        openTempo()
        tracks.choose(sax)
        assertTrue("before a match, those found", state.shownLines?.track === beats.lines[recording(SAX).file])
        tap()
        val shown = checkNotNull(state.shownLines)
        assertEquals(guitar, shown.referenceId)
        assertTrue("the leader has its own", shown.reference === beats.lines[recording(GUITAR).file])
        assertTrue(shown.track === used)
        // Not matched: the strongest of each.
        tracks.choose(drums)
        val own = checkNotNull(state.shownLines)
        assertTrue(own.reference === beats.lines[recording(GUITAR).file])
        assertTrue(own.track === beats.lines[recording(DRUMS).file])
        assertNull("not sure: no figure", state.beatsPerMinute)
        // The reference has its own lines only.
        tracks.choose(guitar)
        val alone = checkNotNull(state.shownLines)
        assertEquals(guitar, alone.referenceId)
        assertNotNull(alone.reference)
        assertNull(alone.track)
        tracks.closeTool()
        assertNull(state.shownLines)
    }

    @Test
    fun withAnotherReferenceTheLinesOfTheMatchAreGone() {
        val (_, sax, drums) = open(GUITAR, SAX, DRUMS)
        openTempo()
        tap()
        tracks.setReference(drums)
        tracks.choose(sax)
        val shown = checkNotNull(state.shownLines)
        assertTrue(shown.reference === beats.lines[recording(DRUMS).file])
        assertTrue(shown.track === beats.lines[recording(SAX).file])
        assertEquals(drums, state.beatsPerMinute?.reference)
    }

    @Test
    fun withoutAClearBeatOnlyTheLinesOfTheReferenceAreShown() {
        open(GUITAR, SAX)
        beats.noBeat.add(recording(SAX).file)
        openTempo()
        tap()
        val shown = checkNotNull(state.shownLines)
        assertNotNull(shown.reference)
        assertNull(shown.track)
    }

    // ---- The lines before a match (ADR 0022) ----

    /** Runs what waits for the worker one by one, and [after] each. */
    private fun work(after: () -> Unit = {}) {
        while (worker.waiting.isNotEmpty()) {
            worker.waiting.removeFirst().run()
            run()
            after()
        }
        worker.held = false
    }

    @Test
    fun eachTrackHasItsLinesWhenItsOwnSearchEndsAndNothingWaitsForThem() {
        val (guitar, sax, drums) = open(GUITAR, SAX, DRUMS)
        beats.noBeat.add(recording(SAX).file)
        val before = state.tracks
        worker.held = true
        openTempo()
        assertNull("still searching", state.linesOf(sax))
        assertEquals(0, state.findingBeats)
        assertTrue(state.ready)
        val arrived = mutableListOf<Int>()
        val percents = mutableListOf<Int>()
        work {
            arrived.addAll(listOf(guitar, sax, drums).filter { it !in arrived && state.linesOf(it) != null })
            state.findingBeats?.let { percents.add(it) }
        }
        assertEquals("the current one and the reference first", listOf(drums, guitar, sax), arrived)
        assertEquals("by the files searched", listOf(33, 33, 66, 66, 99), percents)
        assertNull(state.findingBeats)
        assertTrue(state.linesOf(guitar) === beats.lines[recording(GUITAR).file])
        assertEquals("no clear beat", 0, state.linesOf(sax)?.frames?.size)
        assertEquals(before, state.tracks)
        assertNull(match.said)
        assertEquals("only the step of adding", 1, undoAll())
        tracks.closeTool()
        assertNull(state.linesOf(guitar))
    }

    @Test
    fun aTrackAloneHasItsLinesAndUndoOfACutSearchesNoFileAgain() {
        val (sax) = open(SAX)
        tracks.select(FrameRange(RATE, 3 * RATE))
        tracks.apply(EditKind.Cut)
        run()
        openTempo()
        assertEquals(sax, state.shownLines?.referenceId)
        assertNotNull(state.shownLines?.reference)
        assertNull(state.shownLines?.track)
        assertEquals(EditedTime.pieces(FRAMES, track(sax).edits), beats.beatsCalls.last().second)
        tracks.undo()
        run()
        assertEquals(listOf(Piece(0, 0, FRAMES)), beats.beatsCalls.last().second)
        assertNotNull(state.linesOf(sax))
        assertEquals("the rises are known", 1, beats.opens.size)
    }

    @Test
    fun theSearchGoesOnUnderAPlaybackAndATakeStopsIt() {
        val (guitar, sax) = open(GUITAR, SAX)
        worker.held = true
        openTempo()
        tracks.play()
        work()
        assertTrue(state.playing)
        assertNotNull(state.linesOf(guitar))
        assertNotNull(state.linesOf(sax))

        // Another window, so that nothing is known.
        tracks.leave()
        run()
        tracks.answer(Answer.Close)
        run()
        val (again) = open(GUITAR)
        worker.held = true
        openTempo()
        tracks.setBlocked(true)
        work()
        assertNull(state.linesOf(again))
        tracks.setBlocked(false)
        run()
        assertNotNull(state.linesOf(again))
    }

    @Test
    fun anEditedTrackLosesTheLinesOfItsMatch() {
        val (_, sax) = open(GUITAR, SAX)
        beats.answer = { _, _, found ->
            BeatMatch(found.tempo, found.startSeconds, 0f, found.reference, beatLines(50f))
        }
        openTempo()
        tap()
        assertEquals(50f, state.linesOf(sax)?.bpm)
        tracks.closeTool()
        tracks.select(FrameRange(0, RATE))
        tracks.apply(EditKind.FadeIn)
        run()
        openTempo()
        assertTrue(state.linesOf(sax) === beats.lines[recording(SAX).file])
    }

    @Test
    fun aFileThatCannotBeReadLeavesNoSearchShownAndNoLine() {
        val (guitar, sax) = open(GUITAR, SAX)
        beats.failing.add(recording(SAX).file)
        openTempo()
        assertNull(state.findingBeats)
        assertNull("not \"no clear beat\"", state.linesOf(sax))
        assertNotNull(state.linesOf(guitar))
    }

    @Test
    fun beatsThatFailedAreSearchedAgainAtTheNextTap() {
        val (guitar, _) = open(GUITAR, SAX)
        beats.beatsFailing.add(recording(GUITAR).file)
        openTempo()
        tap()
        beats.beatsFailing.clear()
        tap()
        assertEquals(listOf(guitar), done().matched)
    }

    @Test
    fun afterACutATrackWithoutAClearBeatHasNoLinesUntilItIsSearchedAgain() {
        val (_, sax) = open(GUITAR, SAX)
        beats.noBeat.add(recording(SAX).file)
        openTempo()
        tap()
        tracks.closeTool()
        tracks.select(FrameRange(0, RATE))
        tracks.apply(EditKind.Cut)
        run()
        worker.held = true
        openTempo()
        assertNull("still searching", state.linesOf(sax))
        work()
        assertEquals("no clear beat", 0, state.linesOf(sax)?.frames?.size)
    }

    /** An export or a save stops the search, a take too: how far it was is not left on the screen. */
    @Test
    fun aSearchThatIsStoppedIsNotShown() {
        val searching = TracksState(tool = Tool.Tempo, match = MatchState(finding = 40))
        assertEquals(40, searching.findingBeats)
        for (stopped in listOf(
            searching.copy(exporting = true), searching.copy(saving = true), searching.copy(blocked = true),
            searching.copy(busy = true), searching.copy(opening = true),
        )) {
            assertNull(stopped.findingBeats)
        }
    }

    // ---- Projects (AC46, AC50) ----

    private fun save(name: String) {
        tracks.save()
        run()
        if (state.naming != null) {
            tracks.saveNamed(name)
            run()
        }
        assertFalse(state.saving)
        assertEquals(name, state.savedAs)
    }

    private fun leaveAndOpen(name: String) {
        tracks.leave()
        run()
        assertTrue(state.tracks.isEmpty())
        assertNull(state.match)
        tracks.openProject(name)
        run()
    }

    private fun projectText(name: String): String =
        File(projects, name).listFiles()!!.single { it.name.endsWith(".muffledduck") }.readText()

    @Test
    fun aTempoSetByHandInAnOpenedProjectIsMatchedAsTheOthers() {
        val (_, sax) = open(GUITAR, SAX)
        setTempo(sax, 9_000)
        save("Jam")
        leaveAndOpen("Jam")
        // The sounds of the project are its own copies.
        state.tracks.zip(listOf(100f, 96f)).forEach { (track, bpm) -> beats.lines[track.recording.file] = beatLines(bpm) }
        openTempo()
        tap()
        val matched = state.tracks.last()
        assertEquals(listOf(matched.id), done().matched)
        assertEquals(10_417, matched.tempo)
    }

    @Test
    fun aMatchedProjectIsWrittenAsOneWithATypedTempo() {
        val (_, sax) = open(GUITAR, SAX)
        openTempo()
        tap()
        save("Matched")
        val matched = projectText("Matched").substringAfter("[track]")
        leaveAndOpen("Matched")
        assertEquals(10_417, track(state.tracks.last().id).tempo)
        tracks.leave()
        run()
        val (_, again) = open(GUITAR, SAX)
        setTempo(again, 10_417)
        save("By hand")
        assertEquals(matched, projectText("By hand").substringAfter("[track]"))
        assertNotNull(sax)
    }

    @Test
    fun saveThisSoundDropsWhatWasFoundInTheOldSound() {
        val (guitar, sax) = open(GUITAR, SAX)
        setTempo(sax, 9_000)
        tap()
        tracks.setTempo(9_500)
        save("Jam")
        val opens = beats.opens.size
        tracks.saveSound(replace = true, copyName = "")
        run()
        assertEquals(10_000, track(sax).tempo)
        assertFalse(PartId(sax) in match.found)
        assertFalse(PartId(sax) in match.matched)
        assertTrue(PartId(guitar) in match.found)
        openTempo()
        tap()
        assertEquals("its rises are made again", track(sax).recording.file, beats.opens.drop(opens).single())
    }

    // What was found belongs to a sound: none of it is shown over another one.

    private fun saveThisSound() {
        tracks.saveSound(replace = true, copyName = "")
        run()
        assertNull(state.problem)
    }

    @Test
    fun afterSaveThisSoundOnTheReferenceNoFigureAndNoLineOfItsOldSoundIsLeft() {
        val (guitar, sax, drums) = open(GUITAR, SAX, DRUMS)
        setTempo(guitar, 9_000)
        tracks.choose(sax)
        openTempo()
        tracks.setReference(guitar)
        tap()
        val old = checkNotNull(state.shownLines?.reference)
        save("Jam")
        assertTrue("a save of the project keeps them", state.shownLines?.reference === old)
        tracks.choose(guitar)
        saveThisSound()
        openTempo()
        for (id in listOf(sax, drums)) {
            tracks.choose(id)
            assertEquals("that of the written sound", 120f, state.beatsPerMinute?.referenceBpm)
            // The fake finds 120 BPM in a file that it was not told of.
            assertEquals("those of the written sound", 120f, state.shownLines?.reference?.bpm)
            assertNotNull("its own stay", state.shownLines?.track)
        }
        assertTrue(match.matched.isEmpty())
    }

    @Test
    fun afterUndoOfSaveThisSoundNothingOfTheWrittenSoundIsShownOverTheRecording() {
        val (_, sax) = open(GUITAR, SAX)
        setTempo(sax, 9_000)
        save("Jam")
        tracks.closeTool()
        saveThisSound()
        val written = beatLines(86f)
        beats.lines[track(sax).recording.file] = written
        openTempo()
        beats.answer = { _, _, _ -> null }
        tap()
        assertTrue(state.shownLines?.track === written)
        tracks.undo()
        run()
        assertEquals(9_000, track(sax).tempo)
        assertEquals("that of the recording, at 90%", 86.4f, state.beatsPerMinute!!.bpm, 0.01f)
        val recorded = beats.lines[recording(SAX).file]
        assertTrue("those of the recording", state.shownLines?.track === recorded)

        // And by a new save, after it: what is found is of the sound that is there.
        tracks.closeTool()
        saveThisSound()
        val again = beatLines(87f)
        beats.lines[track(sax).recording.file] = again
        openTempo()
        assertEquals(87f, state.beatsPerMinute!!.bpm, 0.01f)
        assertTrue(state.shownLines?.track === again)
        tap()
        assertTrue(state.shownLines?.track === again)
    }

    @Test
    fun theRisesFollowTheCopiesThatASaveMakes() {
        open(GUITAR, SAX)
        openTempo()
        val opens = beats.opens.size
        save("Jam")
        tap()
        assertEquals(opens, beats.opens.size)
    }

    @Test
    fun aChosenReferenceThatCannotBeReadIsNotReplaced() {
        val (_, sax, drums) = open(GUITAR, SAX, DRUMS)
        beats.failing.add(recording(SAX).file)
        openTempo()
        tracks.setReference(sax)
        tap()
        assertEquals(TracksProblem.SoundGone(SAX), state.problem)
        assertEquals(
            "nothing is said of its beat",
            MatchSaid.Done(emptyList(), null, emptyList(), emptyList()),
            match.said,
        )
        assertEquals(sax, match.reference)
        assertEquals(10_000, track(drums).tempo)
        assertTrue(beats.matches.isEmpty())
    }

    @Test
    fun aTrackThatWasNotSureHasItsFigureAgainOnceItsTempoIsSet() {
        val (_, sax) = open(GUITAR, SAX)
        beats.answer = { _, _, _ -> null }
        openTempo()
        tap()
        assertEquals(sax, state.currentId)
        assertNull(state.beatsPerMinute)
        tracks.setTempo(9_900)
        run()
        assertNotNull(state.beatsPerMinute)
    }

    @Test
    fun undoAcrossAChangeOfLeaderGivesTheTracksBackAndKeepsTheLeader() {
        val (guitar, sax, drums) = open(GUITAR, SAX, DRUMS)
        openTempo()
        tap()
        tracks.setReference(sax)
        // Together with any leader of the first match: the new one gets another tempo, which they are to take.
        setTempo(sax, 9_000)
        val first = state.tracks
        tap()
        assertEquals(listOf(guitar, drums), done().matched)
        assertEquals(track(sax), first[1])
        tracks.undo()
        run()
        assertEquals(first, state.tracks)
        assertEquals(sax, match.reference)
        // The leader is removed: the first one with a beat leads.
        tracks.remove(sax)
        run()
        openTempo()
        assertEquals(guitar, match.reference)
        tap()
        assertEquals(listOf(drums), done().matched)
    }

    @Test
    fun aTrackThatWasNotSureHasItsFigureAgainOnceItIsEdited() {
        val (_, sax) = open(GUITAR, SAX)
        beats.answer = { _, _, _ -> null }
        openTempo()
        tap()
        assertNull(state.beatsPerMinute)
        tracks.closeTool()
        tracks.select(FrameRange(0, RATE))
        tracks.apply(EditKind.FadeIn)
        run()
        openTempo()
        assertFalse(PartId(sax) in match.unsure)
        assertNotNull(state.beatsPerMinute)
    }

    @Test
    fun aMissingSoundIsLeftOutAndCannotBeTheReference() {
        open(GUITAR, SAX, DRUMS)
        save("Jam")
        tracks.leave()
        run()
        assertTrue(File(projects, "Jam").listFiles()!!.single { it.name.startsWith(GUITAR) }.delete())
        tracks.openProject("Jam")
        run()
        val (guitar, sax, drums) = state.tracks.map { it.id }
        tracks.choose(sax)
        openTempo()
        assertEquals(sax, match.reference)
        tracks.setReference(guitar)
        assertEquals(sax, match.reference)
        tap()
        assertEquals(listOf(drums), done().matched)
        assertTrue(done().noBeat.isEmpty())
    }

    // ---- AC46: a list of every public command ----

    @Test
    fun noCommandButMatchAndThoseOfTheUserChangesATempo() {
        val (guitar, sax, drums) = open(GUITAR, SAX, DRUMS)
        setTempo(sax, 9_000)
        tracks.choose(drums)
        openTempo()
        tap()
        tracks.closeTool()
        save("Jam")
        val some = recording(VOICE)
        val others: Map<String, () -> Unit> = mapOf(
            "open" to { tracks.open(some) },
            "leave" to { tracks.leave() },
            "answer" to { tracks.answer(Answer.Cancel) },
            "openProject" to { tracks.openProject("Jam") },
            "save" to { tracks.save() },
            "saveAs" to { tracks.saveAs() },
            "saveNamed" to { tracks.saveNamed("Again") },
            "cancelNaming" to { tracks.cancelNaming() },
            "continueWork" to { tracks.continueWork() },
            "discardWork" to { tracks.discardWork() },
            "proposedCopyName" to { tracks.proposedCopyName() },
            "openPicker" to { tracks.openPicker() },
            "toggle" to { tracks.toggle(some) },
            "addPicked" to { tracks.addPicked() },
            "closePicker" to { tracks.closePicker() },
            "imported" to { tracks.imported(some) },
            "choose" to { tracks.choose(guitar) },
            "moveTo" to { tracks.moveTo(guitar, SECOND) },
            "startHere" to { tracks.startHere() },
            "nudge" to { tracks.nudge(guitar, SECOND, false) },
            "setLevel" to { tracks.setLevel(guitar, -3) },
            "setMuted" to { tracks.setMuted(guitar, true) },
            "select" to { tracks.select(FrameRange(0, RATE)) },
            "removeSelection" to { tracks.removeSelection() },
            "tap" to { tracks.tap(SECOND) },
            "holdView" to { tracks.holdView(true) },
            "show" to { tracks.show(FrameRange(0, SECOND)) },
            "apply" to { tracks.apply(EditKind.FadeIn) },
            "setOnly" to { tracks.setOnly(true) },
            "play" to { tracks.play() },
            "pause" to { tracks.pause() },
            "proposedName" to { tracks.proposedName(false) },
            "export" to { tracks.export("Mix", false) },
            "openRepeat" to { tracks.openRepeat() },
            "setCopies" to { tracks.setCopies(2) },
            "setEvery" to { tracks.setEvery(SECOND) },
            "openVolume" to { tracks.openVolume() },
            "openTempo" to { tracks.openTempo() },
            "changeVolume" to { tracks.changeVolume(1) },
            "previewVolume" to { tracks.previewVolume(1) },
            "evenOut" to { tracks.evenOut() },
            "evenOutAll" to { tracks.evenOutAll() },
            "evenBeats" to { tracks.evenBeats() },
            "playAsPlayed" to { tracks.playAsPlayed() },
            "closeTool" to { tracks.closeTool() },
            "openAutotune" to { tracks.openAutotune(440f) },
            "closeAutotune" to { tracks.closeAutotune() },
            "setAutotune" to { tracks.setAutotune(true, 440f) },
            "setKey" to { tracks.setKey(null, 442f) },
            "setStrength" to { tracks.setStrength(50) },
            "moveNotes" to { tracks.moveNotes(1) },
            "originalNotes" to { tracks.originalNotes() },
            "automaticNotes" to { tracks.automaticNotes() },
            "clearMessage" to { tracks.clearMessage() },
            "setReference" to { tracks.setReference(guitar) },
            "markBeat" to { tracks.markBeat(0) },
            "countBeats" to { tracks.countBeats(true) },
            "removeMark" to { tracks.removeMark(RATE) },
            "splitHere" to { tracks.splitHere() },
            "joinHere" to { tracks.joinHere() },
            "moveMark" to { tracks.moveMark(RATE, 2 * RATE) },
            "remove" to { tracks.remove(guitar) },
        )
        // What changes a tempo, when tapped: tested above, and by TempoToolTest and ProjectWindowTest.
        val changing = setOf("match", "setTempo", "stepTempo", "undo", "saveSound")
        val getters = setOf("getState", "getCursor", "getUsed")
        val public = TracksController::class.java.declaredMethods
            .filter { Modifier.isPublic(it.modifiers) && !it.isSynthetic && '$' !in it.name }
            .map { it.name }.toSet()
        assertEquals("a command is not in this list", public - changing - getters, others.keys)

        fun tempos() = state.tracks.associate { it.id to it.tempo }
        val before = tempos()
        for ((name, command) in others) {
            if (state.tracks.isEmpty()) {
                tracks.openProject("Jam")
                run()
            }
            openTempo()
            command()
            pass(1_000)
            val after = tempos()
            assertEquals(name, before.filterKeys { it in after }, after.filterKeys { it in before })
            tracks.pause()
            tracks.closePicker()
            tracks.cancelNaming()
            tracks.answer(Answer.Cancel)
            run()
        }
    }
}

/** What no command of the controller can do while a tap waits: the tracks change under it. */
@OptIn(ExperimentalCoroutinesApi::class)
class MatchApplyTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private class Window(override var state: TracksState) : ToolWindow {
        var changes = 0

        override fun change(changed: List<Changed>, selection: FrameRange?, view: FrameRange, use: Any?) {
            changes++
        }

        override fun show(state: TracksState) {
            this.state = state
        }

        override fun pause() {}
    }

    @Test
    fun aMatchOfTracksThatAreNoLongerThoseIsDropped() {
        val scope = TestScope(StandardTestDispatcher())
        val work = StandardTestDispatcher(scope.testScheduler)
        val engine = FakeBeatEngine()
        val search = BeatSearch(engine, scope, work, work, { it() }) {}
        val tracks = listOf(96f, 100f).mapIndexed { index, bpm ->
            val recording = Recording("$index", temporary.newFile("$index.wav"), 0, null)
            engine.lines[recording.file] = beatLines(bpm)
            Track(index + 1, recording, 48_000, FRAMES, 2_400, 1f)
        }
        val window = Window(TracksState(tracks = tracks, currentId = 2, tool = Tool.Tempo))
        val match = MatchTool(window, search)
        search.onSearched = match::advance
        match.opened()
        search.follow(match.wanted(window.state))
        scope.runCurrent()
        match.match()
        window.state = window.state.copy(tracks = listOf(tracks[0], tracks[1].copy(levelDb = -3)))
        scope.runCurrent()
        assertEquals(1, engine.matches.size)
        assertEquals(0, window.changes)
        assertNull(window.state.match?.percent)
        assertNull(window.state.match?.said)
    }
}

/** A low rate, so that the sounds are quick to make and to analyse. */
private const val LOW = 16_000

/** **Match** with the real library, on files (ADR 0019, "Tests"). */
@OptIn(ExperimentalCoroutinesApi::class)
class NativeMatchTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private val audio = AudioController(FakeTunerEngine(), FakeToneEngine(), scope, autoPoll = false)

    private lateinit var folder: File
    private lateinit var controllers: AppControllers
    private val record get() = controllers.record
    private lateinit var tracks: TracksController

    private val state: TracksState get() = tracks.state.value

    private fun run() = scope.runCurrent()

    /** Short noises that die away, at [times] in seconds. */
    private fun write(name: String, times: List<Double>, seconds: Double) {
        val samples = FloatArray((seconds * LOW).toInt())
        val noise = Random(7)
        for (time in times) {
            val at = (time * LOW).roundToInt()
            for (i in 0 until LOW / 20) {
                if (at + i < samples.size) {
                    samples[at + i] += (noise.nextFloat() - 0.5f) * exp(-i / (LOW * 0.01f))
                }
            }
        }
        val data = ByteBuffer.allocate(44 + samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + samples.size * 2).put("WAVEfmt ".toByteArray())
        data.putInt(16).putShort(1).putShort(1).putInt(LOW).putInt(LOW * 2).putShort(2).putShort(16)
        data.put("data".toByteArray()).putInt(samples.size * 2)
        samples.forEach { data.putShort((it * 32_000).roundToInt().toShort()) }
        File(folder, "$name.wav").writeBytes(data.array())
    }

    private fun start() {
        controllers = AppControllers(
            audio, NativeTunerEngine(), folder, FakeCallMonitor(), FakeFilePlayer(), FakeRecordingSharer(), scope,
            dispatcher,
            postToMain = { it() }, previewFile = File(temporary.newFolder(), "preview.wav"),
            importEngine = FakeImportEngine(), importCopies = temporary.newFolder(), importDispatcher = dispatcher,
            trackEngine = NativeTrackEngine(), pitchEngine = FakePitchEngine(), beatEngine = NativeBeatEngine(),
            projectsFolder = File(folder, "Projects"),
            safetyFile = File(temporary.newFolder(), "unsaved.muffledduck"), safetyThread = DirectExecutor(),
        )
        tracks = controllers.tracks
        audio.setForeground(true)
        controllers.start()
        run()
    }

    private fun open(vararg names: String) {
        fun recording(name: String) = record.recordings.value!!.single { it.name == name }
        tracks.open(recording(names.first()))
        run()
        tracks.openPicker()
        names.drop(1).forEach { tracks.toggle(recording(it)) }
        tracks.addPicked()
        run()
    }

    private fun match() {
        tracks.openTempo()
        run()
        tracks.match()
        run()
    }

    @Before
    fun setUp() {
        folder = temporary.newFolder("recordings")
    }

    @Test
    fun oneTapMatchesSoundsAndTheSavedProjectExportsTheSameFile() {
        write("slow", List(32) { 1.5 + it * 0.5 }, 18.0)
        write("fast", List(32) { 1.55 + it * 0.47 }, 18.0)
        start()
        open("slow", "fast")
        // Room before them: a slowed track would otherwise start before 0:00, and go on by a step.
        state.tracks.forEach { tracks.moveTo(it.id, 2L * TICKS_PER_SECOND) }
        match()
        val matched = state.tracks
        assertEquals(9_400.0, matched[1].tempo.toDouble(), 20.0)
        // The first beats are at the same place, 3.5 s.
        assertEquals(3.5, matched[1].start.toDouble() / TICKS_PER_SECOND + 1.55 * 10_000 / matched[1].tempo, 0.03)
        tracks.match()
        run()
        assertEquals("a second match changes nothing", matched, state.tracks)

        tracks.save()
        run()
        tracks.saveNamed("Jam")
        run()
        tracks.export("before", false)
        run()
        tracks.leave()
        run()
        tracks.openProject("Jam")
        run()
        assertEquals(matched.map { it.tempo to it.start }, state.tracks.map { it.tempo to it.start })
        tracks.export("after", false)
        run()
        assertArrayEquals(File(folder, "before.wav").readBytes(), File(folder, "after.wav").readBytes())
    }

    /** A player who speeds up by 4%: what is kept of a second match is exactly what the first gave. */
    @Test
    fun aSecondMatchOfATrackThatDriftsAddsNoStep() {
        write("steady", List(40) { 2.0 + it * 0.4 }, 19.0)
        val times = generateSequence(0.3) { it + 0.408 * (1 - 0.04 * it / 16) }.takeWhile { it < 16.5 }.toList()
        write("drifting", times, 17.0)
        start()
        open("steady", "drifting")
        match()
        val matched = state.tracks
        assertFalse("it was matched", matched[1].tempo == 10_000 && matched[1].start == 0L)
        tracks.match()
        run()
        assertEquals(matched, state.tracks)
    }

    /** The times of [count] beats from 0.7 s on, [period] apart but for a speed that wanders by 4% both ways. */
    private fun wavering(count: Int, period: Double, waver: Double, phase: Double) =
        generateSequence(0 to 0.7) { (n, at) -> n + 1 to at + period * (1 + waver * sin(2 * PI * n / 24 + phase)) }
            .take(count).map { it.second }.toList()

    /** Where the beats at [times] seconds of the recording of [track] are heard. */
    private fun heard(track: Track, times: List<Double>): List<Double> =
        times.map { track.ticksAt((it * LOW).roundToLong()).toDouble() / TICKS_PER_SECOND }

    /** The largest distance of [beats] from the nearest of [lines], which go on evenly past both ends. */
    private fun apart(beats: List<Double>, lines: List<Double>): Double {
        val before = lines[1] - lines[0]
        val after = lines.last() - lines[lines.size - 2]
        val all = List(40) { lines.first() - (it + 1) * before } + lines +
            List(40) { lines.last() + (it + 1) * after }
        return beats.maxOf { beat -> all.minOf { abs(it - beat) } }
    }

    @Test
    fun oneTapPutsWaveringPlayersOnTheLinesOfAWaveringLeaderAndTheProjectReadsBack() {
        val played = listOf(
            "leader" to wavering(36, 0.5, 0.03, 0.0),
            "second" to wavering(36, 0.5, 0.04, 2.0),
            "third" to wavering(36, 0.51, 0.04, 4.0),
            "double" to wavering(71, 0.25, 0.02, 1.0),
        )
        played.forEach { (name, times) -> write(name, times, times.last() + 0.6) }
        start()
        open(*played.map { it.first }.toTypedArray())
        state.tracks.forEach { tracks.moveTo(it.id, 2L * TICKS_PER_SECOND) }
        val before = state.tracks

        match()

        val matched = state.tracks
        assertEquals("the leader never moves", before[0], matched[0])
        val lines = heard(matched[0], played[0].second)
        for (i in 1..2) {
            assertTrue("$i is bent", matched[i].evening.isNotEmpty())
            val far = apart(heard(matched[i], played[i].second), lines)
            assertTrue("$i: $far", far < 0.04)
        }
        // Counted twice as fast: every second beat is on a line, as near as beats are found in a sound (ADR 0024).
        val halves = listOf(0, 1).map { half ->
            apart(heard(matched[3], played[3].second.filterIndexed { n, _ -> n % 2 == half }), lines)
        }
        assertTrue("$halves", halves.min() < 0.048 && halves.max() > 0.2)

        tracks.match()
        run()
        assertEquals("a second tap changes nothing", matched, state.tracks)
        tracks.undo()
        run()
        assertEquals("one step", before, state.tracks)
        match()
        assertEquals(matched.map { it.evening }, state.tracks.map { it.evening })

        tracks.save()
        run()
        tracks.saveNamed("Jam")
        run()
        tracks.export("before", false)
        run()
        tracks.leave()
        run()
        tracks.openProject("Jam")
        run()
        tracks.export("after", false)
        run()
        assertArrayEquals(File(folder, "before.wav").readBytes(), File(folder, "after.wav").readBytes())
        fun placed(tracks: List<Track>) = tracks.map { Triple(it.tempo, it.start, it.evening) }
        assertEquals(placed(matched), placed(state.tracks))
        match()
        assertEquals("still together", placed(matched), placed(state.tracks))
    }

    /** Beats with a random lilt: a step of [period] each, [wider] times as long at [at]. */
    private fun uneven(period: Double, waver: Double, seed: Int, at: Int, wider: Double): List<Double> {
        val noise = Random(seed.toLong())
        return generateSequence(0 to 0.5) { (n, time) ->
            n + 1 to time + period * (if (n == at) wider else 1.0) * (1 + waver * sin(n * 0.35 + seed))
        }.take(60).map { it.second + noise.nextFloat() * 0.01 - 0.005 }.toList()
    }

    @Test
    fun manyTapsOnTracksThatStayApartAddNoStep() {
        // A beat left out: each of these is still apart after the first tap.
        val played = listOf(uneven(0.5, 0.0, 0, -1, 1.0)) +
            (1..5).map { uneven(0.5, 0.01 * (1 + it % 3), it, 20 + 2 * it, 1.4) }
        val names = played.indices.map { "take$it" }
        names.zip(played).forEach { (name, times) -> write(name, times, times.last() + 0.6) }
        start()
        open(*names.toTypedArray())
        state.tracks.forEach { tracks.moveTo(it.id, 2L * TICKS_PER_SECOND) }
        val before = state.tracks
        match()
        val matched = state.tracks
        repeat(6) {
            tracks.match()
            run()
            assertEquals("tap ${it + 2}", matched, state.tracks)
        }
        tracks.undo()
        run()
        assertEquals("one step", before, state.tracks)
    }

    /** The times at which the lines of [track] are heard, in seconds. */
    private fun linesHeard(track: Track): List<Double> =
        checkNotNull(state.linesOf(track.id)).frames.map { track.ticksAt(it).toDouble() / TICKS_PER_SECOND }

    /** A steady leader and a wavering player, matched. Gives where the lines of the player are then drawn. */
    private fun matchedWavering(): List<Double> {
        val steady = wavering(36, 0.5, 0.0, 0.0)
        val played = wavering(36, 0.5, 0.04, 2.0)
        write("leader", steady, steady.last() + 0.6)
        write("player", played, played.last() + 0.6)
        start()
        open("leader", "player")
        state.tracks.forEach { tracks.moveTo(it.id, 2L * TICKS_PER_SECOND) }
        match()
        assertTrue(state.tracks[1].evening.isNotEmpty())
        return linesHeard(state.tracks[1])
    }

    /**
     * Every one of [beats] has a line of [track] by it. The lines of a sound that is nearly steady are one steady grid,
     * which is up to 23 ms from the lines that were drawn on the bent track.
     */
    private fun assertLinesAt(beats: List<Double>, track: Track) {
        val found = linesHeard(track)
        assertEquals(beats.size, found.size)
        val far = beats.maxOf { beat -> found.minOf { abs(it - beat) } }
        assertTrue("$far", far < 0.025)
    }

    @Test
    fun saveThisSoundWritesABentTrackAsItIsHeardAndTheNextMatchLeavesIt() {
        val drawn = matchedWavering()
        save("Jam")
        tracks.choose(state.tracks[1].id)
        run()
        tracks.saveSound(replace = true, copyName = "")
        run()
        assertNull(state.problem)
        val written = state.tracks[1]
        assertTrue(written.evening.isEmpty())
        assertEquals(10_000, written.tempo)
        tracks.openTempo()
        run()

        assertLinesAt(drawn, written)
        val before = state.tracks
        tracks.match()
        run()
        assertEquals("a second match changes nothing", before, state.tracks)
    }

    @Test
    fun theExportOfABentTrackHasItsBeatsWhereTheyAreHeard() {
        val drawn = matchedWavering()
        // The export of the player alone starts where its track does.
        val from = state.tracks[1].start.toDouble() / TICKS_PER_SECOND
        save("Jam")
        tracks.setMuted(state.tracks[0].id, true)
        tracks.export("mix", false)
        run()
        save("Jam")
        tracks.leave()
        run()
        tracks.open(record.recordings.value!!.single { it.name == "mix" })
        run()
        tracks.openTempo()
        run()

        assertLinesAt(drawn.map { it - from }, state.tracks.single())
    }

    private fun save(name: String) {
        tracks.save()
        run()
        tracks.saveNamed(name)
        run()
    }

    /** One bar, repeated 4 times: its copies count as beats, so a single short take can be matched. */
    @Test
    fun aBarRepeatedFourTimesCountsWithItsCopies() {
        write("bar", List(4) { it * 0.5 }, 2.0)
        write("long", List(32) { 0.02 + it * 0.52 }, 17.0)
        start()
        open("long", "bar")
        tracks.openRepeat()
        run()
        tracks.setCopies(3)
        run()
        tracks.closeTool()
        match()
        val said = state.match?.said as MatchSaid.Done
        assertEquals(listOf(state.tracks[1].id), said.matched)
        assertEquals(9_615.0, state.tracks[1].tempo.toDouble(), 30.0)
    }
}

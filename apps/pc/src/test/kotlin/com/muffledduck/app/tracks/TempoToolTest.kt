package com.muffledduck.app.tracks

import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.createRecordController
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.fakes.FakeCallMonitor
import com.muffledduck.app.fakes.FakeFilePlayer
import com.muffledduck.app.fakes.FakeImportEngine
import com.muffledduck.app.fakes.FakePitchEngine
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.fakes.FakeToneEngine
import com.muffledduck.app.fakes.FakeTrackEngine
import com.muffledduck.app.fakes.FakeTunerEngine
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.record.Recording
import java.io.File
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val GUITAR = "guitar_E2"
private const val SAX = "sax solo"
private const val RATE = 48_000L
private const val SECOND = TICKS_PER_SECOND.toLong()

/** The Tempo tool in the window, with fakes (ADR 0018 and 0016, "Tools in the app"). Every recording is 10 s. */
@OptIn(ExperimentalCoroutinesApi::class)
class TempoToolTest {
    @get:Rule
    val temporary = TemporaryFolder()

    /** A safety copy that is written where it is asked. */
    private class Direct : AbstractExecutorService() {
        override fun execute(command: Runnable) = command.run()

        override fun shutdown() {}

        override fun shutdownNow(): List<Runnable> = emptyList()

        override fun isShutdown() = false

        override fun isTerminated() = false

        override fun awaitTermination(timeout: Long, unit: TimeUnit) = true
    }

    /** The audio-control thread; while [held], its work waits, so that time can pass before it is done. */
    private class Gate(private val behind: CoroutineDispatcher) : CoroutineDispatcher() {
        var held = false
        val waiting = ArrayDeque<Runnable>()

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            if (held) {
                waiting.add(block)
            } else {
                behind.dispatch(context, block)
            }
        }
    }

    private val engine = FakeTrackEngine()
    private val recorder = FakeRecorderEngine()
    private val player = FakeFilePlayer()
    private val dispatcher = StandardTestDispatcher()
    private val gate = Gate(dispatcher)
    private val scope = TestScope(dispatcher)
    private val audio = AudioController(FakeTunerEngine(), FakeToneEngine(), scope, autoPoll = false)

    private lateinit var folder: File
    private lateinit var record: RecordController
    private lateinit var tracks: TracksController
    private lateinit var guitar: Recording
    private lateinit var sax: Recording

    private val state: TracksState get() = tracks.state.value
    private val cursor: Long get() = tracks.cursor.value
    private val current: Track get() = checkNotNull(state.current) { "no track" }

    @Before
    fun setUp() {
        folder = temporary.newFolder("recordings")
        listOf(GUITAR, SAX).forEachIndexed { age, name ->
            val file = File(folder, "$name.wav")
            FakeRecorderEngine.writeWav(file, 10_000)
            assertTrue(file.setLastModified(1_700_000_000_000L - age * 100_000L))
        }
        record = createRecordController(
            audio, recorder, folder, FakeCallMonitor(), player, FakeRecordingSharer(), scope, gate,
            postToMain = { it() }, log = {}, previewFile = File(temporary.newFolder(), "preview.wav"),
            importEngine = FakeImportEngine(), importCopies = temporary.newFolder(), importDispatcher = dispatcher,
            trackEngine = engine, pitchEngine = FakePitchEngine(),
            projectsFolder = File(folder, "Projects"),
            safetyFile = File(temporary.newFolder("files"), "unsaved.muffledduck"), safetyThread = Direct(),
        )
        tracks = record.tracks
        player.durationMs = 60_000
        audio.setForeground(true)
        record.start()
        run()
        guitar = recording(GUITAR)
        sax = recording(SAX)
    }

    private fun run() = scope.runCurrent()

    private fun pass(ms: Long) {
        scope.advanceTimeBy(ms)
        run()
    }

    private fun recording(name: String): Recording = record.recordings.value!!.single { it.name == name }

    private fun open(recording: Recording = guitar): Int {
        tracks.open(recording)
        run()
        return current.id
    }

    private fun add(recording: Recording): Int {
        tracks.openPicker()
        tracks.toggle(recording)
        tracks.addPicked()
        run()
        return state.tracks.last().id
    }

    private fun track(id: Int): Track = state.tracks.single { it.id == id }

    private fun openTempo() {
        tracks.openTempo()
        run()
    }

    private fun openTool(): Int {
        val id = open()
        openTempo()
        return id
    }

    private fun tempo(value: Int, goesOn: Boolean = false) {
        tracks.setTempo(value, goesOn)
        run()
    }

    private fun by(value: Int, goesOn: Boolean = false) {
        tracks.changeTempo(value, goesOn)
        run()
    }

    private fun undo() {
        tracks.undo()
        run()
    }

    private fun play() {
        tracks.play()
        run()
    }

    private fun take() {
        record.record()
        pass(500)
        recorder.hear(1000)
        record.pollOnce(0)
        run()
        assertTrue(state.blocked)
    }

    /** The length of 10 s at [tempo], in ticks. */
    private fun length(tempo: Int): Long = TimeLine.heard(10 * SECOND, tempo)

    private fun assertInside() {
        assertTrue("view ${state.view}", state.view.first >= 0 && state.view.end <= state.whole)
        assertTrue("view ${state.view}", state.view.end > state.view.first)
        assertTrue("cursor $cursor", cursor in 0..state.whole)
    }

    // Opening and closing

    @Test
    fun openingRemovesTheSelectionAndMakesNoStep() {
        open()
        tracks.select(FrameRange(RATE, 2 * RATE))
        tracks.export(tracks.proposedName(false), false)
        run()
        // The export has cleared nothing of the selection.
        tracks.select(FrameRange(RATE, 2 * RATE))
        tracks.export(tracks.proposedName(false), false)
        run()
        assertTrue(state.exportedAs != null)
        assertTrue(state.canTempo)
        openTempo()
        assertEquals(Tool.Tempo, state.tool)
        assertNull(state.selection)
        assertNull(state.exportedAs)
        assertFalse(state.undoable)
        assertFalse(state.canTempo)
        tracks.closeTool()
        assertNull(state.tool)
        assertTrue(state.canTempo)
    }

    @Test
    fun withNoTrackOrDuringATakeItDoesNotOpen() {
        assertFalse(state.canTempo)
        openTempo()
        assertNull(state.tool)
        open()
        take()
        assertFalse(state.canTempo)
        openTempo()
        assertNull(state.tool)
    }

    @Test
    fun openingClosesTheOtherTool() {
        open()
        tracks.openRepeat()
        openTempo()
        assertEquals(Tool.Tempo, state.tool)
        assertNull(state.repeat)
        assertNull(state.selection)
        assertEquals("the copy stays", 20 * RATE, current.numFrames)
        tracks.closeTool()
        tracks.openVolume()
        run()
        openTempo()
        assertEquals(Tool.Tempo, state.tool)
        assertNull(state.volume)
        tracks.openAutotune(440f)
        run()
        openTempo()
        assertEquals(Tool.Tempo, state.tool)
        assertFalse(state.notesShown)
    }

    @Test
    fun openingWhilePlayingIsHeardWithoutTheSelection() {
        open()
        tracks.select(FrameRange(RATE, 2 * RATE))
        play()
        openTempo()
        pass(400)
        assertTrue(state.playing)
        assertEquals("the recording itself", guitar.file, player.file)
    }

    @Test
    fun aClosedToolSetsNothing() {
        open()
        tempo(9_000)
        by(10)
        assertEquals(SAME_TEMPO, current.tempo)
        assertFalse(state.undoable)
    }

    // The values

    @Test
    fun aTempoChangesTheLengthAndAWholeViewStaysWhole() {
        val id = openTool()
        for (value in listOf(9_000, 7_000, 9_700, 15_000, 10_420)) {
            tempo(value)
            assertEquals(value, track(id).tempo)
            assertEquals(length(value), current.end)
            assertEquals(FrameRange(0, state.whole), state.view)
            assertEquals(length(value), state.whole)
            assertNull(state.selection)
            assertInside()
        }
        assertEquals("no shape is made or read", 10 * RATE / 64, state.shapes.getValue(id).size.toLong())
    }

    @Test
    fun whatIsOutOfTheLimitsIsBounded() {
        openTool()
        for ((asked, set) in listOf(Int.MAX_VALUE to 15_000, Int.MIN_VALUE to 7_000, 0 to 7_000, 15_001 to 15_000)) {
            tempo(SAME_TEMPO)
            tempo(asked)
            assertEquals(set, current.tempo)
        }
        by(Int.MAX_VALUE)
        assertEquals(15_000, current.tempo)
        by(Int.MIN_VALUE)
        assertEquals(7_000, current.tempo)
        by(Int.MAX_VALUE)
        assertEquals(15_000, current.tempo)
    }

    @Test
    fun aTrackThatWouldEndTooLateIsSlowedNoFurther() {
        val id = openTool()
        tracks.moveTo(id, TimeLine.LONGEST - 11 * SECOND)
        tempo(7_000)
        assertTrue("tempo ${current.tempo}", current.tempo > 9_000 && current.tempo < 9_100)
        assertTrue(current.end <= TimeLine.LONGEST)
        assertTrue(current.copy(tempo = current.tempo - 1).end > TimeLine.LONGEST)
        assertInside()
    }

    // Undo

    @Test
    fun eachTypedValueOrReleaseIsOneStep() {
        openTool()
        tempo(9_000)
        tempo(9_500)
        undo()
        assertEquals(9_000, current.tempo)
        undo()
        assertEquals(SAME_TEMPO, current.tempo)
        assertFalse(state.undoable)
        assertEquals(Tool.Tempo, state.tool)
    }

    @Test
    fun oneUseOfTheSliderIsOneStep() {
        openTool()
        tempo(9_900)
        tempo(9_800, goesOn = true)
        tempo(9_000, goesOn = true)
        tempo(8_000)
        tempo(8_100, goesOn = true)
        undo()
        assertEquals(9_000, current.tempo)
        undo()
        assertEquals(SAME_TEMPO, current.tempo)
        assertFalse(state.undoable)
    }

    @Test
    fun aUseThatComesBackToItsStartLeavesNoStep() {
        openTool()
        tempo(9_900)
        tempo(SAME_TEMPO, goesOn = true)
        assertEquals(SAME_TEMPO, current.tempo)
        assertFalse(state.undoable)
    }

    @Test
    fun aSetThatChangesNothingIsNoStep() {
        openTool()
        tracks.export(tracks.proposedName(false), false)
        run()
        val said = state.exportedAs
        tempo(SAME_TEMPO)
        assertFalse(state.undoable)
        assertEquals("nothing was done", said, state.exportedAs)
    }

    @Test
    fun aHeldButtonIsOneStepAndTheNextPressAnother() {
        openTool()
        tempo(10_420)
        by(10)
        assertEquals("AC45: + after 104.2% gives 104.3%", 10_430, current.tempo)
        repeat(9) { by(10, goesOn = true) }
        assertEquals(10_520, current.tempo)
        by(-10)
        assertEquals(10_510, current.tempo)
        undo()
        assertEquals(10_520, current.tempo)
        undo()
        assertEquals(10_420, current.tempo)
        undo()
        assertEquals(SAME_TEMPO, current.tempo)
    }

    @Test
    fun aMoveDuringOneTempoStepKeepsItsOwn() {
        val id = open()
        add(sax)
        tracks.choose(id)
        openTempo()
        by(10)
        tracks.nudge(id, SECOND, goesOn = true)
        assertEquals(SECOND, current.start)
        undo()
        assertEquals(0, current.start)
        assertEquals(10_010, current.tempo)
    }

    @Test
    fun undoKeepsTheToolOpenForTheTrackOfTheStepWithoutItsSelection() {
        val first = open()
        tracks.select(FrameRange(RATE, 2 * RATE))
        tracks.setLevel(first, -3)
        val second = add(sax)
        openTempo()
        tempo(9_000)
        tracks.choose(first)
        undo()
        assertEquals(second, state.currentId)
        assertEquals(SAME_TEMPO, track(second).tempo)
        assertEquals(Tool.Tempo, state.tool)
        undo()
        assertEquals("the sax is taken away", 1, state.tracks.size)
        assertEquals(Tool.Tempo, state.tool)
        undo()
        assertEquals(0, track(first).levelDb)
        assertNull("the selection of the step", state.selection)
        assertEquals(Tool.Tempo, state.tool)
        assertInside()
    }

    @Test
    fun undoOfATempoKeepsAWholeViewWhole() {
        openTool()
        tempo(9_000)
        tracks.closeTool()
        undo()
        assertEquals(FrameRange(0, 10 * SECOND), state.view)
    }

    // The view and the cursor

    @Test
    fun aPartOfTheViewKeepsItsPlaceUnlessItMustMove() {
        openTool()
        tracks.show(FrameRange(2 * SECOND, 5 * SECOND))
        tempo(9_000)
        assertEquals(FrameRange(2 * SECOND, 5 * SECOND), state.view)
        tracks.show(FrameRange(7 * SECOND, state.whole))
        tracks.tap(state.whole)
        tempo(15_000)
        assertEquals(state.whole, state.view.end)
        assertEquals(state.whole, cursor)
        assertInside()
    }

    // The drag (AC29)

    @Test
    fun aDraggedMomentIsUnderTheFinger() {
        val start = 3 * SECOND
        for (tempo0 in listOf(10_000, 7_000, 9_300, 15_000)) {
            val track = Track(1, guitar, RATE.toInt(), 10 * RATE, 1, 1f, tempo = tempo0, start = start)
            for (from in listOf(start + 2 * SECOND, start + 5 * SECOND, track.end)) {
                for (percent in listOf(80, 93, 100, 107, 125)) {
                    val to = start + (from - start) * percent / 100
                    val tempo = Tempos.dragged(track, from, to)
                    if (tempo == SLOWEST_TEMPO || tempo == FASTEST_TEMPO) {
                        continue
                    }
                    // The moment held, in time of the recording, and where it is heard now.
                    val held = TimeLine.recorded(from - start, tempo0)
                    val now = start + TimeLine.heard(held, tempo)
                    // Half of 0.01% of the longest way to the finger.
                    val rounding = (to - start) / 2 / SLOWEST_TEMPO + 2
                    assertTrue("$tempo0 $from $to gives $tempo", abs(now - to) <= rounding)
                }
            }
        }
    }

    @Test
    fun aDragToOrPastTheStartGivesTheFastestAndTheLimitsHold() {
        val track = Track(1, guitar, RATE.toInt(), 10 * RATE, 1, 1f, tempo = 9_000, start = 3 * SECOND)
        val from = 8 * SECOND
        for (to in listOf(3 * SECOND, 2 * SECOND, 0L, -SECOND, Long.MIN_VALUE, 3 * SECOND + 1)) {
            assertEquals("to $to", FASTEST_TEMPO, Tempos.dragged(track, from, to))
        }
        for (to in listOf(100 * SECOND, TimeLine.LONGEST, Long.MAX_VALUE)) {
            assertEquals("to $to", SLOWEST_TEMPO, Tempos.dragged(track, from, to))
        }
        // Nothing of the track is held before its start.
        for (held in listOf(3 * SECOND, SECOND, 0L, Long.MIN_VALUE)) {
            assertEquals("from $held", 9_000, Tempos.dragged(track, held, 5 * SECOND))
        }
        assertEquals(9_000, Tempos.dragged(track, from, from))
        assertTrue(Tempos.dragged(track, Long.MAX_VALUE, from) == FASTEST_TEMPO)
    }

    @Test
    fun aDragStopsWhereTheTrackWouldEndTooLate() {
        val track = Track(1, guitar, RATE.toInt(), 10 * RATE, 1, 1f, start = TimeLine.LONGEST - 11 * SECOND)
        val tempo = Tempos.dragged(track, track.start + SECOND, track.start + 3 * SECOND)
        assertEquals(Placing.tempo(track, SLOWEST_TEMPO), tempo)
    }

    @Test
    fun whatADragShowsIsWhatItsReleaseSets() {
        val id = open()
        add(sax)
        tracks.choose(id)
        tracks.moveTo(id, SECOND)
        openTempo()
        val preview = Tempos.dragged(current, 9 * SECOND, 8 * SECOND)
        tempo(preview)
        assertEquals(preview, current.tempo)
        assertEquals("8 s of 7 of them", 11_429, current.tempo)
    }

    // Typed

    @Test
    fun theTypedFormsAreUnderstood() {
        assertEquals(10_400, Tempos.parsed("104"))
        assertEquals(10_375, Tempos.parsed("103.75"))
        assertEquals(10_375, Tempos.parsed("103,75"))
        assertEquals(10_420, Tempos.parsed(" 104.2 "))
        assertEquals(7_000, Tempos.parsed("70"))
        assertEquals(15_000, Tempos.parsed("150.00"))
    }

    @Test
    fun whatCannotBeReadGivesNothing() {
        val unreadable = listOf(
            "", " ", "69.99", "150.01", "69", "151", "0", "-104", "+104", "104%", "104.", ".5", "104.123", "1e2",
            "104 5", "104,5,0", "NaN", "Infinity", "0x70", "１０４", "1000", "99999999999999999999",
            "1".repeat(10_000), "100." + "0".repeat(10_000),
        )
        for (typed in unreadable) {
            assertNull(typed.take(30), Tempos.parsed(typed))
        }
    }

    @Test
    fun theTextOfATempoIsShownToAHundredthAndReadBack() {
        assertEquals("104.2", Tempos.text(10_420))
        assertEquals("96", Tempos.text(9_600))
        assertEquals("103.75", Tempos.text(10_375))
        assertEquals("100.05", Tempos.text(10_005))
        for (tempo in SLOWEST_TEMPO..FASTEST_TEMPO) {
            assertEquals(tempo, Tempos.parsed(Tempos.text(tempo)))
        }
    }

    // Tracks (AC33)

    @Test
    fun severalTemposInARowGiveTheSameAsTheLastAtOnce() {
        openTool()
        for (value in listOf(9_000, 12_000, 9_500)) {
            tempo(value)
        }
        val after = current
        val view = state.view
        play()
        val heard = engine.writes.last().program
        tracks.pause()
        tempo(SAME_TEMPO)
        tempo(9_500)
        assertEquals(after, current)
        assertEquals(view, state.view)
        play()
        assertEquals(heard, engine.writes.last().program)
    }

    @Test
    fun twoTracksOfOneRecordingHaveTemposOfTheirOwn() {
        val first = open()
        val second = add(guitar)
        openTempo()
        tempo(9_000)
        tracks.choose(first)
        assertEquals("the tool is now of the other", Tool.Tempo, state.tool)
        tempo(11_000)
        assertEquals(11_000, track(first).tempo)
        assertEquals(9_000, track(second).tempo)
    }

    // The commands

    @Test
    fun theCommandsOfTheTimeLineLeaveItOpen() {
        val first = open()
        add(sax)
        tracks.choose(first)
        openTempo()
        tracks.moveTo(first, SECOND)
        tracks.nudge(first, SECOND, goesOn = false)
        tracks.tap(4 * SECOND)
        tracks.startHere()
        tracks.setLevel(first, -3)
        tracks.setMuted(first, true)
        tracks.setMuted(first, false)
        tracks.setOnly(true)
        tracks.show(FrameRange(0, 5 * SECOND))
        tracks.select(FrameRange(RATE, 2 * RATE))
        tracks.removeSelection()
        tracks.export(tracks.proposedName(true), true)
        run()
        tracks.saveAs()
        tracks.cancelNaming()
        play()
        tracks.pause()
        assertEquals(Tool.Tempo, state.tool)
        assertNull(state.selection)
        assertEquals(4 * SECOND, track(first).start)
    }

    @Test
    fun aSelectionDoesNothingAndATapPutsTheCursor() {
        openTool()
        tracks.tap(4 * SECOND)
        tracks.select(FrameRange(RATE, 2 * RATE))
        assertNull(state.selection)
        assertEquals(4 * SECOND, cursor)
        assertEquals(Tool.Tempo, state.tool)
    }

    @Test
    fun aTrackAddedOrRemovedClosesIt() {
        val first = openTool()
        val second = add(sax)
        assertNull(state.tool)
        openTempo()
        tracks.remove(second)
        run()
        assertNull(state.tool)
        openTempo()
        tracks.remove(first)
        run()
        assertNull("also before the question of the last track", state.tool)
    }

    @Test
    fun theAutotuneAndTheOtherToolsTakeItsPlace() {
        openTool()
        tracks.setAutotune(true, 440f)
        run()
        assertNull(state.tool)
        openTempo()
        tracks.setStrength(50)
        assertNull(state.tool)
        openTempo()
        tracks.openAutotune(440f)
        run()
        assertEquals(Tool.Autotune, state.tool)
        openTempo()
        tracks.openRepeat()
        assertEquals(Tool.Repeat, state.tool)
        openTempo()
        tracks.openVolume()
        run()
        assertEquals(Tool.Volume, state.tool)
    }

    @Test
    fun savingThisSoundLeavesItOpenAtTheTempoOfOne() {
        val id = openTool()
        tracks.save()
        run()
        tracks.saveNamed("Jam")
        run()
        tempo(9_000)
        tracks.tap(state.whole)
        tracks.saveSound(replace = true, copyName = "")
        run()
        assertEquals(Tool.Tempo, state.tool)
        assertEquals(SAME_TEMPO, track(id).tempo)
        assertInside()
        tempo(9_000)
        assertEquals(9_000, track(id).tempo)
        undo()
        undo()
        assertEquals(9_000, track(id).tempo)
        assertEquals(Tool.Tempo, state.tool)
    }

    @Test
    fun aTakeKeepsItAndRefusesEveryChange() {
        openTool()
        tempo(9_000)
        take()
        assertEquals(Tool.Tempo, state.tool)
        tracks.setTempo(8_000)
        tracks.changeTempo(10, goesOn = false)
        tracks.undo()
        assertEquals(9_000, current.tempo)
        tracks.closeTool()
        assertNull("Done works during a take", state.tool)
    }

    // While playing

    @Test
    fun whilePlayingItIsHeardFromTheSameTime() {
        openTool()
        play()
        player.positionMs = 4_000
        pass(100)
        tempo(9_000)
        pass(400)
        assertTrue(state.playing)
        assertEquals(9_000, engine.writes.last().program.parts.single().tempo)
        assertEquals(4 * SECOND, cursor)
        assertEquals(4_000L, player.positionMs)
    }

    @Test
    fun theCursorOfTheSoundStillHeardStaysInside() {
        openTool()
        play()
        tempo(15_000)
        player.positionMs = 9_000
        pass(100)
        assertInside()
        tracks.pause()
        assertInside()
    }

    // "Preparing the sound" (AC34)

    /** ▶ on a stretched sound whose writing, of [steps] steps, is held. */
    private fun playHeld(steps: Int = 4) {
        openTool()
        tempo(9_000)
        engine.steps = steps
        gate.held = true
        play()
    }

    /** Does the work held, and records what was shown before each step. */
    private fun prepare(shown: MutableList<Int?>) {
        engine.onStep = { shown.add(state.preparing) }
        while (gate.waiting.isNotEmpty()) {
            gate.waiting.removeFirst().run()
        }
        run()
    }

    @Test
    fun theWaitShowsAfterOneSecondWithItsPercentage() {
        playHeld()
        assertNull(state.preparing)
        pass(999)
        assertNull(state.preparing)
        pass(1)
        assertEquals(0, state.preparing)
        val shown = mutableListOf<Int?>()
        prepare(shown)
        assertEquals(listOf<Int?>(0, 25, 50, 75), shown)
        assertNull("the sound has started", state.preparing)
        assertTrue(player.playing)
        pass(5_000)
        assertNull(state.preparing)
        gate.held = true
        tempo(8_000)
        pass(1_300)
        assertEquals("the next wait begins at nothing", 0, state.preparing)
    }

    @Test
    fun aChangeDoesNotBeginTheSecondAgain() {
        playHeld()
        pass(600)
        tempo(8_000)
        // The sound as it now is is begun at 900 ms.
        pass(400)
        assertEquals(0, state.preparing)
    }

    @Test
    fun theSilenceAfterAChangeWhilePlayingIsAWaitToo() {
        openTool()
        play()
        engine.steps = 4
        gate.held = true
        tempo(9_000)
        pass(300)
        assertNull(state.preparing)
        pass(1_000)
        assertEquals(0, state.preparing)
        prepare(mutableListOf())
        assertNull(state.preparing)
        assertTrue(player.playing)
    }

    @Test
    fun aShortWaitShowsNothing() {
        playHeld()
        pass(500)
        val shown = mutableListOf<Int?>()
        prepare(shown)
        assertEquals(listOf<Int?>(null, null, null, null), shown)
        pass(5_000)
        assertNull(state.preparing)
    }

    @Test
    fun pauseGivesTheWaitUp() {
        playHeld()
        pass(1_000)
        tracks.pause()
        assertNull(state.preparing)
        pass(2_000)
        assertNull(state.preparing)
        play()
        pass(999)
        assertNull("a new wait", state.preparing)
    }

    @Test
    fun aChangeDuringTheWaitDoesNotTakeThePercentageBack() {
        playHeld()
        pass(1_000)
        var steps = 0
        engine.onStep = {
            steps++
            if (steps == 3) {
                // At 50%: another tempo, so this writing is abandoned.
                tracks.setTempo(8_000)
            }
        }
        while (gate.waiting.isNotEmpty()) {
            gate.waiting.removeFirst().run()
        }
        run()
        val reached = checkNotNull(state.preparing)
        assertEquals("not that of the step of the writing given up", 50, reached)
        pass(300)
        val shown = mutableListOf<Int?>()
        prepare(shown)
        assertTrue("shown $shown", shown.isNotEmpty() && shown.all { it != null && it >= reached })
        assertNull(state.preparing)
    }

    @Test
    fun aSoundThatCannotBeWrittenEndsTheWait() {
        playHeld()
        pass(1_000)
        engine.writeSucceeds = false
        prepare(mutableListOf())
        assertNull(state.preparing)
        assertFalse(state.playing)
        pass(2_000)
        assertNull(state.preparing)
    }

    @Test
    fun closingTheWindowEndsTheWait() {
        playHeld()
        pass(1_000)
        tracks.leave()
        tracks.answer(Answer.DontSave)
        tracks.answer(Answer.Close)
        run()
        pass(2_000)
        assertTrue(state.tracks.isEmpty())
        assertNull(state.preparing)
    }
}

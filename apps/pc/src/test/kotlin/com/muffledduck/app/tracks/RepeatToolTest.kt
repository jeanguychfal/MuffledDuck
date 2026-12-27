package com.muffledduck.app.tracks

import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.createRecordController
import com.muffledduck.app.edit.EditKind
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val GUITAR = "guitar_E2"
private const val SAX = "sax solo"
private const val DRUMS = "drums"
private const val RATE = 48_000L
private const val SECOND = TICKS_PER_SECOND.toLong()

/**
 * The Repeat tool in the window, with fakes (ADR 0016, "Tools in the app"). Every recording is 10 s at 48 kHz unless a
 * test says otherwise.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RepeatToolTest {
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

    private val engine = FakeTrackEngine()
    private val recorder = FakeRecorderEngine()
    private val player = FakeFilePlayer()
    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private val audio = AudioController(FakeTunerEngine(), FakeToneEngine(), scope, autoPoll = false)

    private lateinit var folder: File
    private lateinit var projects: File
    private lateinit var safety: File
    private lateinit var record: RecordController
    private lateinit var tracks: TracksController
    private lateinit var guitar: Recording
    private lateinit var sax: Recording
    private lateinit var drums: Recording

    private val state: TracksState get() = tracks.state.value
    private val cursor: Long get() = tracks.cursor.value
    private val current: Track get() = checkNotNull(state.current) { "no track" }
    private val repeat: RepeatState get() = checkNotNull(state.repeat) { "the tool is not open" }

    @Before
    fun setUp() {
        folder = temporary.newFolder("recordings")
        projects = File(folder, "Projects")
        safety = File(temporary.newFolder("files"), "unsaved.muffledduck")
        listOf(GUITAR, SAX, DRUMS).forEachIndexed { age, name ->
            val file = File(folder, "$name.wav")
            FakeRecorderEngine.writeWav(file, 10_000)
            assertTrue(file.setLastModified(1_700_000_000_000L - age * 100_000L))
        }
        launch()
        guitar = recording(GUITAR)
        sax = recording(SAX)
        drums = recording(DRUMS)
    }

    private fun launch() {
        record = createRecordController(
            audio, recorder, folder, FakeCallMonitor(), player, FakeRecordingSharer(), scope, dispatcher,
            postToMain = { it() }, log = {}, previewFile = File(temporary.newFolder(), "preview.wav"),
            importEngine = FakeImportEngine(), importCopies = temporary.newFolder(), importDispatcher = dispatcher,
            trackEngine = engine, pitchEngine = FakePitchEngine(),
            projectsFolder = projects, safetyFile = safety, safetyThread = Direct(),
        )
        tracks = record.tracks
        player.durationMs = 60_000
        audio.setForeground(true)
        record.start()
        run()
    }

    private fun run() = scope.runCurrent()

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

    private fun seconds(from: Long, to: Long) = FrameRange(from * RATE, to * RATE)

    private fun view(from: Long, to: Long) = FrameRange(from * SECOND, to * SECOND)

    private fun select(from: Long, to: Long) = tracks.select(seconds(from, to))

    private fun apply(kind: EditKind, from: Long, to: Long) {
        select(from, to)
        tracks.apply(kind)
        run()
    }

    private fun openRepeat() {
        tracks.openRepeat()
        run()
    }

    /** The tool open on the second from 1 to 2 of a 10 s track. */
    private fun openOnASecond(): Int {
        val id = open()
        select(1, 2)
        openRepeat()
        return id
    }

    private fun undo() {
        tracks.undo()
        run()
    }

    private fun play() {
        tracks.play()
        run()
    }

    private fun save(name: String) {
        tracks.save()
        run()
        tracks.saveNamed(name)
        run()
    }

    private fun repeatEdit(from: Long, to: Long, copies: Int, every: Long = (to - from) * RATE) =
        Edit(EditKind.Repeat, seconds(from, to), copies, every)

    private fun assertClosed() {
        assertNull(state.tool)
        assertNull(state.repeat)
    }

    // Opening, copies and the time between them

    @Test
    fun itOpensWithOneCopyOfTheSelection() {
        val id = open()
        select(1, 3)
        val reads = engine.reads.size
        openRepeat()
        assertEquals(Tool.Repeat, state.tool)
        assertEquals(RepeatState(seconds(1, 3), copies = 1, every = 2 * RATE, most = 99), repeat)
        assertEquals(listOf(repeatEdit(1, 3, 1)), current.edits)
        assertEquals(12 * RATE, current.numFrames)
        assertEquals("the part and its copy", seconds(1, 5), state.selection)
        assertEquals(SECOND, cursor)
        assertTrue(state.undoable)
        assertEquals("no file is read", reads, engine.reads.size)
        assertEquals(id, state.currentId)
    }

    @Test
    fun withoutASelectionTheWholeSoundIsRepeated() {
        open()
        openRepeat()
        assertEquals(seconds(0, 10), repeat.part)
        assertEquals(listOf(repeatEdit(0, 10, 1)), current.edits)
        assertEquals(seconds(0, 20), state.selection)
        assertEquals("a whole view stays whole", view(0, 20), state.view)
    }

    @Test
    fun theCopiesReplaceOneEditAndNeverStack() {
        open()
        apply(EditKind.FadeIn, 0, 1)
        val before = current.edits
        select(1, 2)
        openRepeat()
        val reads = engine.reads.size
        for (copies in listOf(3, 99, 2)) {
            tracks.setCopies(copies)
            assertEquals(before + repeatEdit(1, 2, copies), current.edits)
            assertEquals((10 + copies) * RATE, current.numFrames)
            assertEquals(copies, repeat.copies)
            assertEquals(seconds(1, 2 + copies.toLong()), state.selection)
        }
        assertEquals("no call of read for a copy more", reads, engine.reads.size)
    }

    @Test
    fun theCopiesAreFrom0To99() {
        open()
        openRepeat()
        tracks.setCopies(100)
        assertEquals(99, repeat.copies)
        tracks.setCopies(-1)
        assertEquals(0, repeat.copies)
        assertEquals(emptyList<Edit>(), current.edits)
        assertEquals(10 * RATE, current.numFrames)
        assertEquals(seconds(0, 10), state.selection)
        assertEquals("still open", Tool.Repeat, state.tool)
    }

    @Test
    fun theShapeIsAlwaysWorkedOutFromThatOfTheOpening() {
        val id = open()
        val peaks = checkNotNull(state.shapes[id])
        select(1, 2)
        openRepeat()
        tracks.setCopies(5)
        tracks.setCopies(2)
        val expected = Shapes.repeated(peaks, 10 * RATE, repeatEdit(1, 2, 2))
        assertArrayEquals(expected, state.shapes[id], 0f)
        tracks.setCopies(0)
        assertArrayEquals(peaks, state.shapes[id], 0f)
    }

    @Test
    fun oneEveryIsTypedInTicksAndKeptInFrames() {
        open()
        select(1, 2)
        openRepeat()
        tracks.setCopies(3)
        tracks.setEvery(SECOND * 5 / 2)
        assertEquals(RATE * 5 / 2, repeat.every)
        assertEquals(listOf(repeatEdit(1, 2, 3, every = RATE * 5 / 2)), current.edits)
        assertEquals(10 * RATE + 3 * (RATE * 5 / 2), current.numFrames)
        assertEquals(FrameRange(RATE, 2 * RATE + 3 * (RATE * 5 / 2)), state.selection)
    }

    @Test
    fun oneEveryIsNeverShorterThanThePart() {
        open()
        select(1, 3)
        openRepeat()
        tracks.setEvery(SECOND)
        assertEquals(2 * RATE, repeat.every)
        tracks.setEvery(-SECOND)
        assertEquals(2 * RATE, repeat.every)
    }

    @Test
    fun whatIsAfterThePartComesLaterAndNothingElseMoves() {
        val first = open()
        val other = add(sax)
        tracks.choose(first)
        tracks.moveTo(first, 2 * SECOND)
        val untouched = track(other)
        select(1, 2)
        openRepeat()
        tracks.setCopies(3)
        tracks.setEvery(2 * SECOND)
        assertEquals(2 * SECOND, current.start)
        assertEquals(10 * RATE + 3 * 2 * RATE, current.numFrames)
        assertEquals(untouched, track(other))
        val pieces = EditedTime.pieces(current.recordedFrames, current.edits)
        assertEquals("before the part and the part", Piece(0, 0, 2 * RATE), pieces.first())
        assertEquals("what was after it", Piece(2 * RATE, 2 * RATE + 3 * 2 * RATE, 8 * RATE), pieces.last())
    }

    @Test
    fun aHugeOneEveryStopsAtTheLongestThatFits() {
        openOnASecond()
        tracks.setCopies(2)
        // As typed: 7 000 000 seconds. In frames it does not fit in a Long on the way.
        for (ticks in listOf(7_000_000L * SECOND, Long.MAX_VALUE)) {
            tracks.setEvery(SECOND)
            tracks.setEvery(ticks)
            assertEquals(925 * RATE, repeat.every)
        }
        tracks.setEvery(Long.MIN_VALUE)
        assertEquals(RATE, repeat.every)
    }

    // The end of the time line

    @Test
    fun theCopiesStopAtTheEndOfTheTimeLine() {
        engine.numFrames = 1850 * RATE
        open()
        select(0, 4)
        openRepeat()
        assertEquals(RepeatState(seconds(0, 4), 1, 4 * RATE, most = 2), repeat)
        tracks.setCopies(99)
        assertEquals(2, repeat.copies)
        assertEquals(1858 * RATE, current.numFrames)
    }

    @Test
    fun oneEveryStopsWhereTheCopiesStillFit() {
        engine.numFrames = 1850 * RATE
        open()
        select(0, 4)
        openRepeat()
        tracks.setCopies(2)
        tracks.setEvery(100 * SECOND)
        assertEquals(5 * RATE, repeat.every)
        assertEquals(2, repeat.copies)
        assertEquals(TimeLine.LONGEST, current.end)
    }

    @Test
    fun theStartOfTheTrackCountsToo() {
        val id = open()
        tracks.moveTo(id, TimeLine.LONGEST - 15 * SECOND)
        select(0, 2)
        openRepeat()
        assertEquals(2, repeat.most)
        tracks.setCopies(99)
        assertEquals(TimeLine.LONGEST - SECOND, current.end)
    }

    @Test
    fun withoutRoomItOpensWithNoCopyAndNoStep() {
        engine.numFrames = 1000 * RATE
        open()
        openRepeat()
        assertEquals(RepeatState(seconds(0, 1000), 0, 1000 * RATE, most = 0), repeat)
        assertEquals(Tool.Repeat, state.tool)
        assertEquals(seconds(0, 1000), state.selection)
        assertFalse(state.undoable)
        assertTrue("Undo closes the tool", state.canUndo)
        tracks.setCopies(1)
        tracks.setEvery(1500 * SECOND)
        assertEquals(1000 * RATE, repeat.every)
        assertEquals(emptyList<Edit>(), current.edits)
        undo()
        assertClosed()
        assertNull("there was no selection", state.selection)
        assertFalse(state.canUndo)
    }

    // What is in view and heard

    @Test
    fun theViewMovesNoFurtherThanItMustAndWidensWhenTheCopiesDoNotFit() {
        open()
        tracks.show(view(0, 4))
        select(3, 4)
        openRepeat()
        assertEquals(view(1, 5), state.view)
        tracks.setCopies(6)
        assertEquals(view(3, 10), state.view)
    }

    @Test
    fun fewerCopiesAfterTheViewWidenedKeepItInTheTimeLine() {
        open()
        tracks.show(view(0, 4))
        select(3, 4)
        openRepeat()
        tracks.setCopies(9)
        assertEquals(view(3, 13), state.view)
        tracks.setCopies(1)
        assertEquals("as long as before, within the 11 s", view(1, 11), state.view)
    }

    @Test
    fun playPlaysThePartAndAllItsCopies() {
        openOnASecond()
        tracks.setCopies(3)
        play()
        assertTrue(state.playing)
        val program = engine.writes.last().program
        assertEquals(listOf(RATE, 5 * RATE), listOf(program.first, program.end))
        assertEquals(current.edits, program.parts.single().edits)
    }

    @Test
    fun aChangeOfTheCopiesPausesPlayback() {
        openOnASecond()
        play()
        tracks.setCopies(2)
        assertFalse(state.playing)
    }

    @Test
    fun openingPausesPlayback() {
        open()
        play()
        openRepeat()
        assertFalse(state.playing)
    }

    // One step of Undo

    @Test
    fun oneUseIsOneStepAndUndoGivesBackTheSoundAndTheSelection() {
        open()
        apply(EditKind.FadeIn, 0, 1)
        val before = current
        select(1, 2)
        openRepeat()
        tracks.setCopies(5)
        tracks.setEvery(2 * SECOND)
        tracks.setCopies(7)
        val reads = engine.reads.size
        undo()
        assertClosed()
        assertEquals(before, current)
        assertEquals(seconds(1, 2), state.selection)
        assertEquals("the exact shape is read", reads + 1, engine.reads.size)
        undo()
        assertEquals(emptyList<Edit>(), current.edits)
        assertFalse(state.canUndo)
    }

    @Test
    fun undoWhileItIsOpenPutsTheCursorAtTheStartOfThePart() {
        openOnASecond()
        tracks.tap(5 * SECOND / 2)
        undo()
        assertEquals(SECOND, cursor)
    }

    @Test
    fun undoAfterDoneTakesTheWholeUseBack() {
        open()
        openRepeat()
        tracks.setCopies(4)
        tracks.closeTool()
        undo()
        assertEquals(emptyList<Edit>(), current.edits)
        assertNull("the whole sound was repeated", state.selection)
        assertFalse(state.canUndo)
    }

    @Test
    fun twoOpeningsAreTwoSteps() {
        open()
        openRepeat()
        tracks.closeTool()
        openRepeat()
        tracks.closeTool()
        assertEquals(2, current.edits.size)
        undo()
        assertEquals(1, current.edits.size)
        undo()
        assertEquals(0, current.edits.size)
    }

    @Test
    fun backAtNoCopyThereIsNoStepAndUndoOnlyCloses() {
        open()
        apply(EditKind.FadeIn, 0, 1)
        select(1, 2)
        openRepeat()
        tracks.setCopies(0)
        undo()
        assertClosed()
        assertEquals("the selection comes back", seconds(1, 2), state.selection)
        assertEquals("the fade is still there", 1, current.edits.size)
        undo()
        assertEquals(emptyList<Edit>(), current.edits)
        assertFalse(state.canUndo)
    }

    @Test
    fun aStepMadeAgainAfterNoCopyHasTheSelectionOfTheOpening() {
        openOnASecond()
        tracks.setCopies(0)
        assertFalse(state.undoable)
        tracks.setCopies(2)
        assertTrue(state.undoable)
        undo()
        assertEquals(emptyList<Edit>(), current.edits)
        assertEquals(seconds(1, 2), state.selection)
        assertFalse(state.canUndo)
    }

    // Done, and the commands that end the tool

    @Test
    fun doneRemovesTheSelectionAndPutsTheCursorAtTheStartOfThePart() {
        openOnASecond()
        tracks.tap(3 * SECOND / 2)
        play()
        tracks.closeTool()
        assertClosed()
        assertNull(state.selection)
        assertEquals(SECOND, cursor)
        assertFalse(state.playing)
        assertEquals(1, current.edits.size)
    }

    @Test
    fun oneCopyCanThenBeCutAndFadedWithoutChangingTheOthers() {
        openOnASecond()
        tracks.setCopies(3)
        tracks.closeTool()
        apply(EditKind.FadeOut, 3, 4)
        apply(EditKind.Cut, 2, 3)
        assertEquals(
            listOf(
                repeatEdit(1, 2, 3),
                Edit(EditKind.FadeOut, seconds(3, 4)),
                Edit(EditKind.Cut, seconds(2, 3)),
            ),
            current.edits,
        )
        assertEquals(12 * RATE, current.numFrames)
    }

    private fun endsTheTool(command: () -> Unit) {
        openOnASecond()
        command()
        run()
        assertClosed()
    }

    @Test
    fun aMoveEndsTheTool() = endsTheTool {
        tracks.moveTo(current.id, 2 * SECOND)
        assertNull(state.selection)
        assertEquals(1, current.edits.size)
        assertEquals(2 * SECOND, current.start)
    }

    @Test
    fun aNudgeEndsTheTool() = endsTheTool { tracks.nudge(current.id, SECOND, goesOn = false) }

    @Test
    fun startHereTakesTheCursorThatWasThere() = endsTheTool {
        tracks.tap(3 * SECOND / 2)
        tracks.startHere()
        assertEquals(3 * SECOND / 2, current.start)
    }

    @Test
    fun theLevelEndsTheToolAndPlaybackGoesOn() = endsTheTool {
        play()
        tracks.setLevel(current.id, -6)
        assertTrue(state.playing)
        assertEquals(-6, current.levelDb)
    }

    @Test
    fun muteEndsTheTool() = endsTheTool { tracks.setMuted(current.id, true) }

    @Test
    fun aSelectionEndsTheTool() = endsTheTool {
        select(5, 6)
        assertEquals(seconds(5, 6), state.selection)
        assertEquals(5 * SECOND, cursor)
    }

    @Test
    fun unselectEndsTheTool() = endsTheTool {
        tracks.tap(5 * SECOND / 2)
        tracks.removeSelection()
        assertNull(state.selection)
        assertEquals(SECOND, cursor)
    }

    @Test
    fun aTapOnTheCopiesLeavesTheToolOpen() {
        openOnASecond()
        tracks.tap(5 * SECOND / 2)
        assertEquals(Tool.Repeat, state.tool)
        assertEquals(seconds(1, 3), state.selection)
        assertEquals(5 * SECOND / 2, cursor)
    }

    @Test
    fun aTapOutsideTheCopiesEndsTheToolAndPlaysOnFromThere() = endsTheTool {
        play()
        tracks.tap(5 * SECOND)
        run()
        assertNull(state.selection)
        assertEquals(5 * SECOND, cursor)
        assertTrue(state.playing)
        assertEquals("no longer the copies only", Long.MAX_VALUE, engine.writes.last().program.end)
    }

    @Test
    fun aTrimEndsTheToolAndDoesItsWork() = endsTheTool {
        tracks.apply(EditKind.Trim)
        run()
        assertEquals(listOf(EditKind.Repeat, EditKind.Trim), current.edits.map { it.kind })
        assertEquals(2 * RATE, current.numFrames)
    }

    @Test
    fun aCutEndsTheToolAndDoesItsWork() = endsTheTool {
        tracks.apply(EditKind.Cut)
        run()
        assertEquals(listOf(EditKind.Repeat, EditKind.Cut), current.edits.map { it.kind })
        assertEquals(9 * RATE, current.numFrames)
    }

    @Test
    fun aFadeEndsTheToolAndDoesItsWork() = endsTheTool {
        tracks.apply(EditKind.FadeIn)
        run()
        assertEquals(listOf(EditKind.Repeat, EditKind.FadeIn), current.edits.map { it.kind })
    }

    @Test
    fun anotherTrackEndsTheTool() {
        val first = open()
        val other = add(sax)
        tracks.choose(first)
        select(1, 2)
        openRepeat()
        tracks.choose(first)
        assertEquals("the same track", Tool.Repeat, state.tool)
        tracks.choose(other)
        assertClosed()
        assertEquals(other, state.currentId)
        assertNull(state.selection)
        assertEquals(1, track(first).edits.size)
    }

    @Test
    fun aTrackAddedEndsTheToolButThePickerDoesNot() {
        openOnASecond()
        tracks.openPicker()
        tracks.toggle(sax)
        assertEquals(Tool.Repeat, state.tool)
        tracks.addPicked()
        run()
        assertClosed()
        assertEquals(2, state.tracks.size)
        assertNull(state.selection)
    }

    @Test
    fun aTrackRemovedEndsTheTool() {
        val first = open()
        val other = add(sax)
        tracks.choose(first)
        openRepeat()
        tracks.remove(other)
        run()
        assertClosed()
        assertEquals(listOf(first), state.tracks.map { it.id })
    }

    @Test
    fun theWindowClosedHasNoTool() {
        openOnASecond()
        tracks.leave()
        tracks.answer(Answer.Close)
        run()
        assertEquals(TracksState(hasProjects = true), state)
    }

    // One tool at a time

    @Test
    fun autotuneAndRepeatTakeEachOthersPlace() {
        open()
        tracks.openAutotune(440f)
        run()
        openRepeat()
        assertEquals(Tool.Repeat, state.tool)
        assertNotEquals(Tool.Autotune, state.tool)
        tracks.openAutotune(440f)
        run()
        assertEquals(Tool.Autotune, state.tool)
        assertNull(state.repeat)
        assertNull(state.selection)
    }

    @Test
    fun theSwitchOfTheAutotuneEndsTheTool() {
        open()
        tracks.openAutotune(440f)
        run()
        openRepeat()
        tracks.setAutotune(false, 440f)
        assertClosed()
    }

    @Test
    fun closeAutotuneLeavesRepeatOpenAndCloseToolClosesEither() {
        openOnASecond()
        tracks.closeAutotune()
        assertEquals(Tool.Repeat, state.tool)
        tracks.closeTool()
        assertClosed()
        tracks.openAutotune(440f)
        run()
        tracks.closeTool()
        assertClosed()
    }

    // What leaves it open

    @Test
    fun whatIsHeardShownOrExportedLeavesItOpen() {
        openOnASecond()
        add(sax)
        tracks.choose(state.tracks.first().id)
        openRepeat()
        val opened = repeat
        tracks.setOnly(true)
        play()
        tracks.pause()
        tracks.show(view(0, 5))
        tracks.export(tracks.proposedName(false), false)
        run()
        assertEquals(Tool.Repeat, state.tool)
        assertEquals(opened, repeat)
    }

    @Test
    fun aTakeKeepsItDisabled() {
        openOnASecond()
        record.record()
        scope.advanceTimeBy(500)
        run()
        recorder.hear(1000)
        record.pollOnce(0)
        run()
        assertTrue(state.blocked)
        tracks.setCopies(5)
        tracks.setEvery(3 * SECOND)
        assertEquals(1, repeat.copies)
        assertEquals(RATE, repeat.every)
        record.stop()
        run()
        assertFalse(state.blocked)
        tracks.setCopies(5)
        assertEquals(5, repeat.copies)
    }

    @Test
    fun aSaveLeavesItOpenAndItGoesOnWithTheCopiesOfTheSounds() {
        openOnASecond()
        save("Jam")
        assertEquals("Jam", state.project)
        assertEquals(Tool.Repeat, state.tool)
        val copy = current.recording.file
        assertEquals(File(projects, "Jam"), copy.parentFile)
        tracks.setCopies(3)
        assertEquals(copy, current.recording.file)
        assertTrue(state.unsaved)
        undo()
        assertEquals(emptyList<Edit>(), current.edits)
        assertEquals(copy, current.recording.file)
    }

    @Test
    fun backAtNoCopyAfterASaveThereIsNoStepAndTheProjectIsNotSaved() {
        openOnASecond()
        save("Jam")
        val copy = current.recording.file
        tracks.setCopies(0)
        assertEquals(emptyList<Edit>(), current.edits)
        assertEquals(copy, current.recording.file)
        assertFalse(state.undoable)
        assertTrue(state.unsaved)
    }

    @Test
    fun closeToolClosesItDuringATake() {
        openOnASecond()
        record.record()
        scope.advanceTimeBy(500)
        run()
        recorder.hear(1000)
        record.pollOnce(0)
        run()
        assertTrue(state.blocked)
        tracks.closeTool()
        assertClosed()
        assertNull(state.selection)
        assertEquals(1, current.edits.size)
    }

    @Test
    fun saveThisSoundEndsItOnceDone() {
        open()
        save("Jam")
        select(1, 2)
        openRepeat()
        tracks.tap(5 * SECOND / 2)
        tracks.saveSound(replace = true, copyName = "")
        assertEquals("open until it is done", Tool.Repeat, state.tool)
        run()
        assertClosed()
        assertNull(state.selection)
        assertEquals(SECOND, cursor)
        assertEquals(emptyList<Edit>(), current.edits)
        assertEquals(11 * RATE, current.recordedFrames)
    }

    // When it is not offered

    @Test
    fun itNeedsATrackWhoseSoundAndListTakeOneMoreEdit() {
        assertFalse(TracksState().canRepeat)
        openRepeat()
        assertClosed()

        val track = Track(1, guitar, 48_000, 10 * RATE, 2_400, 1f)
        val state = TracksState(tracks = listOf(track), currentId = 1, shapes = mapOf(1 to FloatArray(7_500)))
        assertTrue(state.canRepeat)
        val full = track.copy(edits = List(MAX_EDITS) { Edit(EditKind.FadeIn, seconds(0, 1)) })
        assertFalse(state.copy(tracks = listOf(full)).canRepeat)
        assertFalse(state.copy(unopened = setOf(guitar.file)).canRepeat)
        assertFalse(state.copy(blocked = true).canRepeat)
        assertFalse(state.copy(tool = Tool.Repeat).canRepeat)
        assertTrue(state.copy(tool = Tool.Autotune).canRepeat)
    }

    @Test
    fun aSoundOfTheProjectThatIsMissingCannotBeRepeated() {
        open()
        save("Jam")
        val copy = current.recording.file
        tracks.leave()
        run()
        assertTrue(copy.delete())
        tracks.openProject("Jam")
        run()
        assertFalse(state.canRepeat)
        openRepeat()
        assertClosed()
        assertEquals(emptyList<Edit>(), current.edits)
    }
}

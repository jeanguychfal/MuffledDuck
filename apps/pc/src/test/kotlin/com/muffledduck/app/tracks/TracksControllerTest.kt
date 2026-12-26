package com.muffledduck.app.tracks

import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.createRecordController
import com.muffledduck.app.edit.EditKind
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.fakes.FakeBeatEngine
import com.muffledduck.app.fakes.FakeCallMonitor
import com.muffledduck.app.fakes.FakeFilePlayer
import com.muffledduck.app.fakes.FakeImportEngine
import com.muffledduck.app.fakes.FakePickedSound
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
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
 * The window with fakes (ADR 0012, "What happens"). The audio-control thread is a test dispatcher: what is asked of
 * it happens at [run]. Every recording is 10 s at 48 kHz.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TracksControllerTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val engine = FakeTrackEngine()
    private val player = FakeFilePlayer()
    private val importing = FakeImportEngine()
    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private val audio = AudioController(FakeTunerEngine(), FakeToneEngine(), scope, autoPoll = false)
    private val lines = mutableListOf<String>()

    /** Outcomes posted to the main thread wait here while [holdPosts] is set. */
    private val posted = mutableListOf<() -> Unit>()
    private var holdPosts = false

    private lateinit var folder: File
    private lateinit var preview: File
    private lateinit var record: RecordController
    private lateinit var tracks: TracksController
    private lateinit var guitar: Recording
    private lateinit var sax: Recording
    private lateinit var drums: Recording

    private val state: TracksState get() = tracks.state.value
    private val cursor: Long get() = tracks.cursor.value
    private val current: Track get() = checkNotNull(state.current) { "no track" }

    @Before
    fun setUp() {
        folder = temporary.newFolder("recordings")
        preview = File(temporary.newFolder("cache"), "preview.wav")
        listOf(GUITAR, SAX, DRUMS).forEachIndexed { age, name ->
            val file = File(folder, "$name.wav")
            FakeRecorderEngine.writeWav(file, 10_000)
            assertTrue(file.setLastModified(1_700_000_000_000L - age * 100_000L))
        }
        record = createRecordController(
            audio, FakeRecorderEngine(), folder, FakeCallMonitor(), player, FakeRecordingSharer(), scope, dispatcher,
            postToMain = { work -> if (holdPosts) posted.add(work) else work() }, log = lines::add,
            previewFile = preview, importEngine = importing, importCopies = temporary.newFolder("copies"),
            importDispatcher = dispatcher, trackEngine = engine,
        )
        tracks = record.tracks
        player.durationMs = 60_000
        audio.setForeground(true)
        record.start()
        run()
        guitar = recording(GUITAR)
        sax = recording(SAX)
        drums = recording(DRUMS)
        lines.clear()
    }

    private fun run() = scope.runCurrent()

    private fun pass(ms: Long) {
        scope.advanceTimeBy(ms)
        run()
    }

    private fun recording(name: String): Recording = record.recordings.value!!.single { it.name == name }

    private fun names(): List<String> = record.recordings.value!!.map { it.name }

    private fun open(recording: Recording = guitar): Int {
        tracks.open(recording)
        run()
        return current.id
    }

    private fun add(vararg recordings: Recording): List<Int> {
        tracks.openPicker()
        recordings.forEach { tracks.toggle(it) }
        tracks.addPicked()
        run()
        return state.tracks.takeLast(recordings.size).map { it.id }
    }

    private fun track(id: Int): Track = state.tracks.single { it.id == id }

    private fun seconds(from: Long, to: Long) = FrameRange(from * RATE, to * RATE)

    private fun select(from: Long, to: Long) {
        tracks.select(seconds(from, to))
    }

    private fun apply(kind: EditKind, from: Long, to: Long) {
        select(from, to)
        tracks.apply(kind)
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

    /** Without a [name], with the one that is proposed. */
    private fun export(name: String = tracks.proposedName(false), only: Boolean = false) {
        tracks.export(name, only)
        run()
    }

    private fun show(from: Long, to: Long) = tracks.show(FrameRange(from * SECOND, to * SECOND))

    private fun view(from: Long, to: Long) = FrameRange(from * SECOND, to * SECOND)

    private fun assertPlayingThePreview() {
        assertTrue(state.playing)
        assertTrue(player.playing)
        assertEquals(preview, player.file)
    }

    private fun assertEmpty() {
        assertEquals(TracksState(), state)
        assertEquals(0, cursor)
        assertTrue(tracks.used.value.isEmpty())
    }

    private fun deliverPosts() {
        holdPosts = false
        while (posted.isNotEmpty()) {
            posted.removeAt(0).invoke()
        }
        run()
    }

    @Test
    fun nothingOffersRepeatAsACommandOfTheSelection() {
        open()
        apply(EditKind.Repeat, 1, 2)
        assertEquals(emptyList<Edit>(), current.edits)
        assertFalse(state.canUndo)
    }

    // A second finger scrolls or zooms while the first holds the view (008-18).
    @Test
    fun aViewMovedWhileItIsHeldStaysAtTheRelease() {
        open()
        show(0, 4)
        play()
        tracks.holdView(true)
        show(6, 10)
        tracks.holdView(false)
        assertEquals(view(6, 10), state.view)
        player.positionMs = 1_000
        pass(33)
        assertEquals("as after any scroll", view(6, 10), state.view)
    }

    @Test
    fun followingGoesOnAfterADragThatIsGivenUp() {
        open()
        show(0, 4)
        play()
        tracks.holdView(true)
        player.positionMs = 5_000
        pass(33)
        assertEquals(view(0, 4), state.view)
        tracks.holdView(false)
        assertEquals(view(4, 8), state.view)
    }

    @Test
    fun withoutASearchAutotuneSaysThatTheSoundCannotBeRead() {
        open()
        tracks.openAutotune(440f)
        run()
        assertEquals(TracksProblem.SoundGone(GUITAR), state.problem)
        assertNull(current.autotune)
        assertEquals(listOf("tracks: the notes cannot be searched"), lines)
    }

    // Opening

    @Test
    fun aRecordingOpensAsOneTrackWithEverythingVisible() {
        tracks.open(guitar)
        assertTrue(state.opening)
        assertEquals(setOf(guitar.file), tracks.used.value)
        run()
        assertFalse(state.opening)
        val track = current
        assertEquals(guitar, track.recording)
        assertEquals(listOf(RATE, 10 * RATE, 2_400L), listOf(track.sampleRate.toLong(), track.numFrames, track.minFrames))
        assertEquals(2f, track.scale, 0f)
        assertEquals(listOf(0L, 0L), listOf(track.start, track.levelDb.toLong()))
        assertArrayEquals(FloatArray(7_500) { 0.5f }, state.shapes[track.id], 0f)
        assertEquals(view(0, 10), state.view)
        assertFalse("no step", state.undoable)
        assertEquals(setOf(guitar.file), tracks.used.value)
        play()
        assertEquals("the recording itself", guitar.file, player.file)
        assertTrue(engine.writes.isEmpty())
    }

    @Test
    fun aQuietSoundIsMagnified20TimesAtMostAndSilenceTooAndTheScaleStays() {
        engine.loudest = 0.01f
        open()
        assertEquals(20f, current.scale, 0f)
        engine.loudest = 0.5f
        apply(EditKind.FadeIn, 1, 3)
        assertEquals(20f, current.scale, 0f)
        tracks.leave()
        tracks.answer(Answer.Close)
        run()
        engine.loudest = 0f
        open()
        assertEquals(20f, current.scale, 0f)
    }

    @Test
    fun openingLeavesThePlaybackOfTheList() {
        record.playback.play(sax)
        run()
        open()
        assertTrue(player.playing)
        assertEquals(sax.file, player.file)
    }

    @Test
    fun whatCannotBeOpenedSaysSoAndLeavesTheList() {
        engine.unreadable.add(guitar.file)
        tracks.open(guitar)
        run()
        assertFalse(state.opening)
        assertTrue(state.tracks.isEmpty())
        assertEquals(listOf(GUITAR), state.cannotOpen)
        assertTrue(tracks.used.value.isEmpty())
        assertEquals(listOf("tracks: a recording cannot be opened"), lines)
        open(sax)
        assertTrue(state.cannotOpen.isEmpty())
    }

    @Test
    fun nothingOpensDuringATakeAnExportOrAnEdit() {
        tracks.setBlocked(true)
        tracks.open(guitar)
        run()
        assertTrue(state.tracks.isEmpty())
        tracks.setBlocked(false)
        open()
        select(1, 3)
        tracks.apply(EditKind.FadeIn)
        tracks.open(sax)
        assertNull(state.question)
        run()
        tracks.export("Mix", false)
        tracks.open(sax)
        assertNull(state.question)
        run()
        assertEquals(1, state.tracks.size)
    }

    @Test
    fun aRecordingThatIsATrackBecomesTheCurrentOne() {
        open()
        val (second) = add(sax)
        val first = state.tracks.first().id
        assertEquals(second, state.currentId)
        tracks.open(guitar)
        assertEquals(first, state.currentId)
        assertNull(state.question)
        assertEquals(2, state.tracks.size)
    }

    // Opening one sound while tracks are open (AC15)

    @Test
    fun oneTrackWithNothingToUndoIsReplaced() {
        val first = open()
        play()
        open(sax)
        assertEquals(listOf(SAX), state.tracks.map { it.recording.name })
        assertNotEquals(first, state.currentId)
        assertFalse(state.playing)
        assertEquals(setOf(sax.file), tracks.used.value)
    }

    @Test
    fun oneTrackWithAllItsEditsUndoneIsReplacedToo() {
        open()
        apply(EditKind.FadeIn, 1, 3)
        undo()
        open(sax)
        assertEquals(SAX, current.recording.name)
    }

    @Test
    fun oneTrackExportedSinceItsLastChangeIsReplacedUntilItChangesAgain() {
        open()
        apply(EditKind.FadeIn, 1, 3)
        export("first")
        open(sax)
        assertEquals(SAX, current.recording.name)
        assertFalse(state.undoable)

        apply(EditKind.FadeIn, 1, 3)
        export("second")
        tracks.setLevel(current.id, -3)
        tracks.open(guitar)
        assertEquals(Question.OpenAnother(guitar, canAdd = true), state.question)
    }

    @Test
    fun aQuestionIsAskedOtherwiseAndCancelChangesNothing() {
        open()
        add(sax)
        export()
        play()
        val before = state
        tracks.open(drums)
        assertEquals(Question.OpenAnother(drums, canAdd = true), state.question)
        assertFalse(state.playing)
        assertFalse(state.ready)
        tracks.answer(Answer.Cancel)
        assertEquals(before.copy(playing = false), state)
    }

    @Test
    fun addPutsTheSoundLastAndCloseThemOpensItAlone() {
        open()
        apply(EditKind.FadeIn, 1, 3)
        tracks.open(sax)
        tracks.answer(Answer.Add)
        assertNull(state.question)
        assertTrue(state.busy)
        run()
        assertEquals(listOf(GUITAR, SAX), state.tracks.map { it.recording.name })
        assertEquals(SAX, current.recording.name)
        assertEquals(1, state.tracks.first().edits.size)
        undo()
        assertEquals(listOf(GUITAR), state.tracks.map { it.recording.name })

        tracks.open(drums)
        tracks.answer(Answer.Close)
        run()
        assertEquals(listOf(DRUMS), state.tracks.map { it.recording.name })
        assertFalse(state.undoable)
        assertNull(state.question)
    }

    @Test
    fun withEightTracksNothingCanBeAdded() {
        open()
        repeat(7) { add(sax) }
        assertEquals(8, state.tracks.size)
        tracks.open(drums)
        assertEquals(Question.OpenAnother(drums, canAdd = false), state.question)
        tracks.answer(Answer.Add)
        run()
        assertEquals(8, state.tracks.size)
        assertNotNull(state.question)
        tracks.answer(Answer.Cancel)
        tracks.openPicker()
        assertNull(state.picked)
    }

    // Leaving and removing

    @Test
    fun leavingClosesAtOnceWhenNothingIsToBeLost() {
        open()
        play()
        tracks.leave()
        run()
        assertEmpty()
        assertFalse(player.playing)
        assertNull("the preview's player too", player.file)
    }

    @Test
    fun leavingAsksWhenSomethingWouldBeLost() {
        open()
        apply(EditKind.FadeIn, 1, 3)
        play()
        assertPlayingThePreview()
        tracks.leave()
        assertEquals(Question.Leave(), state.question)
        tracks.answer(Answer.Cancel)
        assertNull(state.question)
        assertEquals(1, state.tracks.size)
        tracks.leave()
        tracks.answer(Answer.Close)
        run()
        assertEmpty()
        assertNull(player.file)
        assertFalse(preview.exists())
    }

    @Test
    fun leavingWhileAnEditIsWorkedOutAsks() {
        open()
        select(1, 3)
        tracks.apply(EditKind.FadeIn)
        assertTrue(state.busy)
        tracks.leave()
        assertEquals(Question.Leave(), state.question)
    }

    @Test
    fun severalTracksAlwaysAsk() {
        open()
        add(sax)
        export()
        tracks.leave()
        assertEquals(Question.Leave(), state.question)
    }

    @Test
    fun removingTheLastTrackIsLeaving() {
        open()
        tracks.remove(current.id)
        run()
        assertEmpty()

        open()
        add(sax)
        tracks.remove(state.tracks.last().id)
        tracks.remove(state.tracks.single().id)
        assertEquals(Question.Leave(), state.question)
        assertEquals(1, state.tracks.size)
        tracks.answer(Answer.Close)
        run()
        assertEmpty()
    }

    @Test
    fun removingChoosesTheTrackBeforeAndRemovingAnotherKeepsTheCurrentOne() {
        val first = open()
        val (second, third) = add(sax, drums)
        select(1, 3)
        tracks.remove(first)
        assertEquals(third, state.currentId)
        assertEquals(seconds(1, 3), state.selection)
        tracks.remove(third)
        assertEquals(second, state.currentId)
        assertNull(state.selection)
        assertNull(state.shapes[third])
        tracks.remove(99)
        assertEquals(1, state.tracks.size)
    }

    // The picker

    @Test
    fun severalRecordingsAreAddedAtOnceLastAtZeroInOneStep() {
        val first = open()
        tracks.moveTo(first, 30 * SECOND)
        show(31, 33)
        play()
        tracks.openPicker()
        assertEquals(emptyList<Recording>(), state.picked)
        assertFalse(state.playing)
        tracks.toggle(sax)
        tracks.toggle(drums)
        tracks.toggle(sax)
        tracks.toggle(sax)
        assertEquals(listOf(drums, sax), state.picked)
        tracks.addPicked()
        assertNull(state.picked)
        assertTrue(state.busy)
        assertEquals(setOf(guitar.file, sax.file, drums.file), tracks.used.value)
        run()
        assertFalse(state.busy)
        assertEquals(listOf(GUITAR, DRUMS, SAX), state.tracks.map { it.recording.name })
        assertEquals(listOf(30 * SECOND, 0, 0), state.tracks.map { it.start })
        assertEquals(listOf(0, 0, 0), state.tracks.map { it.levelDb })
        assertEquals(SAX, current.recording.name)
        assertEquals("everything", FrameRange(0, state.whole), state.view)
        undo()
        assertEquals(listOf(GUITAR), state.tracks.map { it.recording.name })
        assertEquals(first, state.currentId)
    }

    @Test
    fun oneThatCannotBeReadIsNamedAndTheOthersAreAdded() {
        open()
        engine.unreadable.add(sax.file)
        add(sax, drums)
        assertEquals(listOf(GUITAR, DRUMS), state.tracks.map { it.recording.name })
        assertEquals(listOf(SAX), state.cannotOpen)
        assertEquals(setOf(guitar.file, drums.file), tracks.used.value)
        undo()
        assertFalse(state.undoable)
        assertTrue(state.cannotOpen.isEmpty())
        add(sax)
        assertEquals(1, state.tracks.size)
        assertFalse("no step", state.undoable)
        assertEquals(listOf(SAX), state.cannotOpen)
    }

    @Test
    fun atMostEightWithThoseOpenCanBeTicked() {
        open()
        tracks.openPicker()
        val many = List(9) { Recording("r$it", File(folder, "r$it.wav"), 1, 1) }
        many.forEach { tracks.toggle(it) }
        assertEquals(7, state.picked!!.size)
        tracks.closePicker()
        assertNull(state.picked)
        assertEquals(1, state.tracks.size)
        tracks.openPicker()
        tracks.addPicked()
        assertEquals("nothing ticked", emptyList<Recording>(), state.picked)
    }

    // The import (AC22, AC23)

    @Test
    fun anImportIsTickedInThePickerOpensWithNothingOpenAndOtherwiseOnlyAppears() {
        tracks.imported(guitar)
        run()
        assertEquals(GUITAR, current.recording.name)
        tracks.imported(sax)
        run()
        assertEquals(1, state.tracks.size)
        assertNull(state.question)
        tracks.openPicker()
        tracks.imported(sax)
        tracks.imported(sax)
        assertEquals(listOf(sax), state.picked)
        repeat(7) { tracks.imported(Recording("r$it", File(folder, "r$it.wav"), 1, 1)) }
        assertEquals("if there is room", 7, state.picked!!.size)
    }

    @Test
    fun closingThePickerStopsAnImportInProgress() {
        open()
        tracks.openPicker()
        record.importer.start(FakePickedSound("song.mp3"))
        tracks.closePicker()
        run()
        assertNull(state.picked)
        assertEquals(1, state.tracks.size)
        assertEquals(listOf(GUITAR, SAX, DRUMS), names())
        assertTrue(folder.list()!!.none { it.endsWith(".saving") })
    }

    @Test
    fun thePickerClosesDuringATakeToo() {
        open()
        tracks.openPicker()
        tracks.toggle(sax)
        record.record()
        run()
        assertTrue(state.blocked)
        tracks.closePicker()
        assertNull(state.picked)
        assertEquals(setOf(guitar.file), tracks.used.value)
    }

    @Test
    fun closingTheWindowStopsAnImportInProgress() {
        open()
        tracks.openPicker()
        record.importer.start(FakePickedSound("song.mp3"))
        tracks.leave()
        run()
        assertEmpty()
        assertEquals(listOf(GUITAR, SAX, DRUMS), names())
    }

    @Test
    fun whatIsTickedInThePickerKeepsItsFile() {
        open()
        tracks.openPicker()
        tracks.toggle(sax)
        tracks.imported(drums)
        assertEquals(setOf(guitar.file, sax.file, drums.file), tracks.used.value)
        record.delete(sax)
        record.rename(drums, "other")
        run()
        assertTrue(sax.file.exists())
        assertTrue(drums.file.exists())
        tracks.toggle(drums)
        assertEquals(setOf(guitar.file, sax.file), tracks.used.value)
        tracks.closePicker()
        assertEquals(setOf(guitar.file), tracks.used.value)
        record.delete(sax)
        run()
        assertFalse(sax.file.exists())
    }

    // choose

    @Test
    fun choosingRemovesTheSelectionAndShowsATrackThatIsOutOfView() {
        val first = open()
        val (second) = add(sax)
        tracks.moveTo(second, 30 * SECOND)
        tracks.choose(first)
        show(0, 5)
        select(1, 3)
        tracks.choose(second)
        assertNull(state.selection)
        assertEquals(view(30, 35), state.view)
        tracks.choose(first)
        assertEquals(view(0, 5), state.view)
        show(7, 12)
        tracks.choose(second)
        assertEquals(view(30, 35), state.view)
        tracks.choose(first)
        show(28, 33)
        tracks.choose(second)
        assertEquals("partly visible", view(28, 33), state.view)
        tracks.choose(99)
        assertEquals(second, state.currentId)
    }

    // Placing and levels

    @Test
    fun startsAndLevelsStayWithinTheirLimits() {
        val id = open()
        tracks.moveTo(id, -10)
        assertFalse("no change", state.undoable)
        tracks.moveTo(id, TimeLine.ofMs(12_350))
        tracks.nudge(id, TimeLine.ofMs(10), goesOn = false)
        assertEquals(TimeLine.ofMs(12_360), track(id).start)
        tracks.moveTo(id, TimeLine.LONGEST)
        assertEquals(TimeLine.LONGEST - 10 * SECOND, track(id).start)
        tracks.setLevel(id, -100)
        assertEquals(-30, track(id).levelDb)
        tracks.setLevel(id, 100)
        assertEquals(12, track(id).levelDb)
        tracks.setMuted(id, true)
        assertTrue(track(id).muted)
    }

    @Test
    fun aValueThatDoesNotDifferIsNotAStep() {
        val id = open()
        export()
        tracks.moveTo(id, 0)
        tracks.nudge(id, -1, goesOn = false)
        tracks.setLevel(id, 0)
        tracks.setMuted(id, false)
        tracks.startHere()
        tracks.moveTo(99, SECOND)
        assertFalse(state.undoable)
        assertEquals("$GUITAR edited", state.exportedAs)
    }

    @Test
    fun startHereStartsTheCurrentTrackAtTheCursor() {
        val id = open()
        tracks.tap(7 * SECOND + 5)
        tracks.startHere()
        assertEquals(7 * SECOND + 5, track(id).start)
        undo()
        assertEquals(0, track(id).start)
    }

    @Test
    fun everyStepForgetsTheExportAndTheProblem() {
        val id = open()
        add(sax)
        engine.turnedDownDb = 3.2f
        val changes = listOf<() -> Unit>(
            { tracks.moveTo(id, SECOND) }, { tracks.nudge(id, 1, false) }, { tracks.setLevel(id, -1) },
            { tracks.setMuted(id, true) }, { add(drums) }, { tracks.remove(state.tracks.last().id) },
            { apply(EditKind.FadeIn, 1, 3) },
        )
        for (change in changes) {
            export()
            assertNotNull(state.exportedAs)
            assertEquals(4, state.turnedDownDb)
            change()
            assertNull(state.exportedAs)
            assertEquals(0, state.turnedDownDb)
        }
        engine.writeSucceeds = false
        export()
        assertEquals(TracksProblem.NotSaved, state.problem)
        tracks.setLevel(id, 2)
        assertNull(state.problem)
    }

    @Test
    fun aHeldButtonIsOneStep() {
        val id = open()
        tracks.nudge(id, 10, goesOn = false)
        repeat(5) { tracks.nudge(id, 10, goesOn = true) }
        tracks.nudge(id, 10, goesOn = false)
        assertEquals(70, track(id).start)
        undo()
        assertEquals(60, track(id).start)
        undo()
        assertEquals(0, track(id).start)
        assertFalse(state.undoable)
    }

    @Test
    fun theViewKeepsItsZoomAfterAMove() {
        val id = open()
        add(sax)
        show(2, 7)
        tracks.moveTo(id, 30 * SECOND)
        assertEquals(view(2, 7), state.view)
        tracks.moveTo(id, 0)
        assertEquals(view(2, 7), state.view)
    }

    // Edits

    @Test
    fun aSelectionPutsTheCursorAtItsStartInTheTimeOfTheMix() {
        val id = open()
        tracks.moveTo(id, 20 * SECOND)
        select(2, 5)
        assertEquals(seconds(2, 5), state.selection)
        assertEquals(22 * SECOND, cursor)
        tracks.removeSelection()
        assertNull(state.selection)
        assertEquals(22 * SECOND, cursor)
        tracks.select(FrameRange(0, 2_399))
        tracks.select(FrameRange(0, 10 * RATE + 1))
        tracks.select(FrameRange(-1, RATE))
        assertNull(state.selection)
    }

    @Test
    fun aTapInsideTheSelectionKeepsItAndATapOutsideRemovesIt() {
        val id = open()
        tracks.moveTo(id, 10 * SECOND)
        select(2, 5)
        tracks.tap(14 * SECOND)
        assertEquals(seconds(2, 5), state.selection)
        assertEquals(14 * SECOND, cursor)
        tracks.tap(15 * SECOND)
        assertNull(state.selection)
        select(2, 5)
        tracks.tap(SECOND)
        assertNull(state.selection)
        tracks.tap(100 * SECOND)
        assertEquals(state.whole, cursor)
        tracks.tap(-SECOND)
        assertEquals(0, cursor)
    }

    @Test
    fun theShownViewStaysWithinTheWholeAndIsAtLeastASecond() {
        open()
        show(-3, 2)
        assertEquals(view(0, 5), state.view)
        show(8, 13)
        assertEquals(view(5, 10), state.view)
        tracks.show(FrameRange(SECOND, SECOND + 1))
        assertEquals(view(1, 2), state.view)
        show(0, 100)
        assertEquals(view(0, 10), state.view)
    }

    @Test
    fun whileAnEditIsWorkedOutNothingElseHappens() {
        val id = open()
        add(sax)
        tracks.choose(id)
        select(1, 3)
        tracks.apply(EditKind.FadeIn)
        assertTrue(state.busy)
        val before = state
        allCommands(id)
        assertEquals(before, state)
        run()
        assertFalse(state.busy)
        assertEquals(1, track(id).edits.size)
    }

    @Test
    fun aDisabledEditDoesNothing() {
        open()
        tracks.apply(EditKind.FadeIn)
        select(0, 10)
        tracks.apply(EditKind.Trim)
        tracks.apply(EditKind.Cut)
        run()
        assertEquals(1, engine.reads.size)
        assertFalse(state.undoable)
    }

    @Test
    fun trimKeepsWhatWasSelectedWhereItWas() {
        val id = open()
        tracks.moveTo(id, 3 * SECOND)
        play()
        select(2, 6)
        tracks.apply(EditKind.Trim)
        assertFalse(state.playing)
        run()
        val track = track(id)
        assertEquals(listOf(4 * RATE, 5 * SECOND), listOf(track.numFrames, track.start))
        assertEquals(listOf(Edit(EditKind.Trim, seconds(2, 6))), track.edits)
        assertNull(state.selection)
        assertEquals(5 * SECOND, cursor)
        assertEquals("the whole view stays whole", view(0, 9), state.view)
        assertEquals(3_000, state.shapes[id]!!.size)
    }

    @Test
    fun cutPutsTheCursorOneSecondBeforeTheJoint() {
        val id = open()
        tracks.moveTo(id, 3 * SECOND)
        apply(EditKind.Cut, 4, 6)
        assertEquals(6 * SECOND, cursor)
        assertEquals(3 * SECOND, track(id).start)
        assertNull(state.selection)
        apply(EditKind.Cut, 0, 2)
        assertEquals("at the start: the track starts later", 5 * SECOND, track(id).start)
        assertEquals(5 * SECOND, cursor)
    }

    @Test
    fun aFadeKeepsItsSelectionWithTheCursorAtItsStart() {
        open()
        apply(EditKind.FadeOut, 4, 6)
        assertEquals(seconds(4, 6), state.selection)
        assertEquals(4 * SECOND, cursor)
        assertEquals(10 * RATE, current.numFrames)
    }

    @Test
    fun anEditKeepsTheZoomAndMovesTheViewOnlyToTheCursor() {
        open()
        show(5, 7)
        apply(EditKind.FadeIn, 6, 9)
        assertEquals(view(5, 7), state.view)
        apply(EditKind.FadeIn, 1, 2)
        assertEquals("centered on the cursor", view(0, 2), state.view)
        show(1, 3)
        undo()
        assertEquals(view(1, 3), state.view)
        show(0, 2)
        undo()
        assertEquals(view(5, 7), state.view)
    }

    @Test
    fun tenUndosGiveBackEveryStepWithItsSelection() {
        val id = open()
        val tracksBefore = mutableListOf<List<Track>>()
        for (i in 0 until 10) {
            tracksBefore.add(state.tracks)
            apply(if (i % 2 == 0) EditKind.Cut else EditKind.FadeIn, 0, 1)
            if (i % 2 == 0) {
                assertNull(state.selection)
            }
        }
        for (i in 9 downTo 0) {
            tracks.removeSelection()
            undo()
            assertEquals(tracksBefore[i], state.tracks)
            assertEquals(seconds(0, 1), state.selection)
            assertEquals(track(id).start, cursor)
            assertEquals(((track(id).numFrames + 63) / 64).toInt(), state.shapes[id]!!.size)
        }
        assertFalse(state.undoable)
    }

    @Test
    fun anEditThatFailsChangesNothing() {
        open()
        engine.editSucceeds = false
        apply(EditKind.FadeIn, 1, 3)
        assertFalse(state.busy)
        assertFalse(state.undoable)
        assertNull(state.problem)
        assertTrue(current.edits.isEmpty())
        assertEquals(listOf("tracks: an edit failed"), lines)
    }

    @Test
    fun anEditOfASoundThatIsGoneOrHasChangedSaysSo() {
        open()
        guitar.file.delete()
        apply(EditKind.FadeIn, 1, 3)
        assertEquals(TracksProblem.SoundGone(GUITAR), state.problem)
        assertFalse(state.undoable)

        add(sax)
        engine.numFrames = 5 * RATE
        apply(EditKind.FadeIn, 1, 3)
        assertEquals(TracksProblem.SoundGone(SAX), state.problem)
        assertTrue(current.edits.isEmpty())
    }

    // Undo (AC13, AC14)

    @Test
    fun aMixedSeriesOnThreeTracksIsUndoneToTheFirstTrackAsOpened() {
        val first = open()
        val opened = state.tracks
        val seen = mutableListOf(opened)
        fun step(change: () -> Unit) {
            change()
            run()
            assertNotEquals(seen.last(), state.tracks)
            seen.add(state.tracks)
        }
        step { add(sax) }
        val second = state.currentId!!
        step { add(drums) }
        val third = state.currentId!!
        step { tracks.moveTo(second, 4 * SECOND) }
        step { tracks.choose(first); apply(EditKind.Cut, 1, 3) }
        step { tracks.setLevel(third, -6) }
        step { tracks.setMuted(second, true) }
        step { tracks.choose(third); apply(EditKind.Trim, 2, 8) }
        step { tracks.remove(third) }
        step { tracks.nudge(second, 100, goesOn = false) }
        step { tracks.remove(first) }
        for (i in seen.size - 2 downTo 0) {
            undo()
            assertEquals("step $i", seen[i], state.tracks)
            assertEquals(state.tracks.map { it.id }.toSet(), state.shapes.keys)
            for (track in state.tracks) {
                assertEquals(((track.numFrames + 63) / 64).toInt(), state.shapes[track.id]!!.size)
            }
        }
        assertEquals(opened, state.tracks)
        assertFalse(state.undoable)
    }

    @Test
    fun aRemovedTrackComesBackWithItsEditsCurrentAndInView() {
        open()
        val (second) = add(sax)
        apply(EditKind.FadeIn, 1, 3)
        tracks.moveTo(second, 30 * SECOND)
        val removed = track(second)
        tracks.remove(second)
        show(0, 5)
        assertEquals(setOf(guitar.file, sax.file), tracks.used.value)
        val reads = engine.reads.size
        tracks.undo()
        assertTrue("its shape is read again", state.busy)
        assertEquals(setOf(guitar.file, sax.file), tracks.used.value)
        run()
        assertFalse(state.busy)
        assertEquals(removed, track(second))
        assertEquals(second, state.currentId)
        assertEquals(view(30, 35), state.view)
        assertEquals(listOf(removed.edits), engine.reads.drop(reads).map { it.edits })
    }

    @Test
    fun anUndoOfAMoveReadsNothing() {
        val id = open()
        tracks.moveTo(id, SECOND)
        val reads = engine.reads.size
        tracks.undo()
        assertFalse(state.busy)
        assertEquals(0, track(id).start)
        run()
        assertEquals(reads, engine.reads.size)
    }

    @Test
    fun anUndoWhoseFileIsGoneIsDoneAllTheSame() {
        open()
        val (second) = add(sax)
        apply(EditKind.Cut, 1, 3)
        sax.file.delete()
        undo()
        assertTrue(track(second).edits.isEmpty())
        assertArrayEquals(FloatArray(7_500), state.shapes[second], 0f)
        assertEquals(TracksProblem.SoundGone(SAX), state.problem)
        assertFalse(state.busy)
        assertTrue(lines.contains("tracks: a shape cannot be read"))
        undo()
        assertEquals(1, state.tracks.size)
    }

    @Test
    fun anUndoPauses() {
        val id = open()
        tracks.moveTo(id, SECOND)
        play()
        undo()
        assertFalse(state.playing)
        assertFalse(player.playing)
    }

    // Playing (AC17)

    @Test
    fun playStartsAtTheCursorAndTheEndGoesBackToTheStartOfTheSound() {
        val id = open()
        tracks.moveTo(id, 5 * SECOND)
        tracks.tap(8 * SECOND)
        play()
        assertEquals(3_000, player.positionMs)
        assertEquals(8 * SECOND, cursor)
        player.positionMs = 4_000
        pass(33)
        assertEquals(9 * SECOND, cursor)
        player.finish()
        run()
        assertFalse(state.playing)
        assertEquals(5 * SECOND, cursor)
    }

    @Test
    fun aCursorBeforeTheSoundOrAtItsEndStartsAtItsStart() {
        val id = open()
        tracks.moveTo(id, 5 * SECOND)
        for (at in listOf(SECOND, 15 * SECOND)) {
            tracks.tap(at)
            play()
            assertEquals(0, player.positionMs)
            assertEquals(5 * SECOND, cursor)
            tracks.pause()
        }
    }

    @Test
    fun aSelectionPlaysThatStretchAloneFromItsStartOrFromTheCursorInIt() {
        val id = open()
        tracks.moveTo(id, 2 * SECOND)
        select(1, 4)
        play()
        assertPlayingThePreview()
        val program = engine.writes.single().program
        assertEquals(3 * RATE, program.first)
        assertEquals(6 * RATE, program.end)
        assertEquals(0, player.positionMs)
        player.finish()
        run()
        assertEquals(3 * SECOND, cursor)
        tracks.tap(4 * SECOND)
        play()
        assertEquals(1_000, player.positionMs)
        assertEquals(1, engine.writes.size)
    }

    @Test
    fun theCursorFollowsThePlayerAtLeast25TimesASecondAndPauseKeepsIt() {
        open()
        play()
        var updates = 0
        var last = cursor
        repeat(1_000) {
            player.positionMs += 1
            pass(1)
            if (cursor != last) {
                updates++
                last = cursor
            }
        }
        assertTrue("$updates", updates >= 25)
        player.positionMs = 2_000
        tracks.pause()
        assertEquals(2 * SECOND, cursor)
        play()
        assertEquals(2_000, player.positionMs)
        play()
        assertEquals("playing what plays", 0, engine.writes.size)
    }

    @Test
    fun theViewFollowsTheCursorOneScreenAtATimeUnlessScrolledAway() {
        open()
        show(0, 2)
        play()
        player.positionMs = 2_500
        pass(33)
        assertEquals(view(2, 4), state.view)
        show(6, 8)
        player.positionMs = 3_000
        pass(33)
        assertEquals(view(6, 8), state.view)
        player.finish()
        run()
        play()
        assertEquals("play shows the cursor again", view(0, 2), state.view)
    }

    @Test
    fun selectingEditingAndAddingPause() {
        open()
        for (command in listOf<() -> Unit>(
            { select(1, 3) }, { tracks.apply(EditKind.FadeIn) }, { tracks.removeSelection() },
            { tracks.openPicker(); tracks.closePicker() },
        )) {
            run()
            play()
            assertTrue(state.playing)
            command()
            assertFalse(state.playing)
            assertFalse(player.playing)
        }
    }

    @Test
    fun aTapWhilePlayingSeeksAlsoAtTheVeryEnd() {
        open()
        play()
        tracks.tap(4 * SECOND)
        assertEquals(4_000, player.positionMs)
        tracks.tap(10 * SECOND)
        assertEquals(10_000, player.positionMs)
        assertTrue(state.playing)
    }

    @Test
    fun aTapOutsideThePlayingSelectionGoesOnWithTheWholeSound() {
        open()
        select(2, 4)
        play()
        tracks.tap(3 * SECOND)
        assertEquals(1_000, player.positionMs)
        assertEquals(1, engine.writes.size)
        tracks.tap(7 * SECOND)
        run()
        assertTrue(state.playing)
        assertEquals("the recording itself", guitar.file, player.file)
        assertEquals(7_000, player.positionMs)
    }

    @Test
    fun aLostFocusOrHeadphonesPauseAndItDoesNotRestart() {
        open()
        play()
        player.positionMs = 2_000
        player.stopByItself()
        run()
        assertFalse(state.playing)
        assertEquals(2 * SECOND, cursor)
        pass(1_000)
        assertFalse(state.playing)
        assertNull(state.problem)
    }

    @Test
    fun duringACallItCannotBePlayedButCanBeEditedAndExported() {
        open()
        apply(EditKind.FadeIn, 1, 3)
        tracks.removeSelection()
        player.focusGranted = false
        play()
        assertFalse(state.playing)
        assertEquals(TracksProblem.CannotPlay, state.problem)
        apply(EditKind.FadeOut, 4, 6)
        assertNull(state.problem)
        export()
        assertEquals("$GUITAR edited", state.exportedAs)
    }

    // This track only (AC18)

    @Test
    fun thisTrackOnlyHearsTheCurrentTrackEvenMutedAndFollowsIt() {
        val first = open()
        val (second) = add(sax)
        tracks.setMuted(second, true)
        tracks.setLevel(second, -1)
        tracks.setLevel(first, -2)
        tracks.setOnly(true)
        assertTrue(state.only)
        play()
        assertEquals(listOf(sax.file), engine.writes.last().program.parts.map { it.file })
        player.positionMs = 2_000
        pass(33)
        tracks.choose(first)
        pass(300)
        assertEquals(listOf(guitar.file), engine.writes.last().program.parts.map { it.file })
        assertPlayingThePreview()
        assertEquals(2_000, player.positionMs)
        tracks.setOnly(false)
        pass(300)
        assertPlayingThePreview()
        assertEquals("unchanged: the sax is muted", 2_000, player.positionMs)
    }

    // Changes while playing (AC19)

    @Test
    fun fiveStepsCloseTogetherRestartOnceFromTheSameTime() {
        val id = open()
        tracks.setLevel(id, -3)
        play()
        player.positionMs = 2_000
        repeat(5) {
            tracks.nudge(id, TimeLine.ofMs(10), goesOn = false)
            pass(200)
        }
        assertEquals(1, engine.writes.size)
        pass(100)
        assertEquals(2, engine.writes.size)
        assertPlayingThePreview()
        assertEquals("the same time of the mix, in a preview that starts 50 ms later", 1_950, player.positionMs)
        assertEquals(2 * SECOND, cursor)
    }

    @Test
    fun aChangeThatIsNotHeardRestartsNothing() {
        open()
        val (second) = add(sax)
        tracks.setMuted(second, true)
        play()
        val closes = player.closes
        tracks.moveTo(second, 3 * SECOND)
        tracks.setLevel(second, 4)
        pass(1_000)
        assertEquals(closes, player.closes)
        assertTrue(player.playing)
        assertEquals(guitar.file, player.file)
        assertTrue(engine.writes.isEmpty())
    }

    @Test
    fun nothingLeftToHearPauses() {
        val id = open()
        play()
        tracks.setMuted(id, true)
        assertFalse(state.playing)
        assertFalse(player.playing)
        assertFalse(state.canPlay)
        assertFalse(state.canExport)
        play()
        assertFalse(state.playing)
    }

    @Test
    fun aPreparationThatEndsTooLateIsNotPlayed() {
        val id = open()
        tracks.setLevel(id, -3)
        holdPosts = true
        play()
        tracks.pause()
        deliverPosts()
        assertFalse(state.playing)
        assertNull(player.file)
    }

    @Test
    fun aTapOutsideASelectionBeforeItsPreviewIsReadyPlaysTheRecordingItself() {
        open()
        select(2, 4)
        tracks.play()
        tracks.tap(6 * SECOND)
        run()
        assertEquals(guitar.file, player.file)
        assertTrue(player.playing)
        assertEquals(6_000, player.positionMs)
    }

    @Test
    fun thisTrackOnlyUntouchedGivesUpTheSameWay() {
        open()
        add(sax)
        tracks.setOnly(true)
        select(2, 4)
        tracks.play()
        tracks.tap(6 * SECOND)
        run()
        assertEquals(sax.file, player.file)
        assertEquals(6_000, player.positionMs)
    }

    @Test
    fun aChangeDuringAPreparationStartsItAgainFromTheTimeWanted() {
        val id = open()
        tracks.setLevel(id, -1)
        tracks.tap(4 * SECOND)
        tracks.play()
        tracks.setLevel(id, -3)
        tracks.tap(5 * SECOND)
        run()
        assertEquals(0, engine.stepsTaken)
        assertNull(player.file)
        assertTrue(state.playing)
        pass(300)
        assertPlayingThePreview()
        assertEquals(5_000, player.positionMs)
    }

    @Test
    fun theEndBeforeTheRestartEndsTheSound() {
        val id = open()
        tracks.setLevel(id, -1)
        play()
        tracks.setLevel(id, -3)
        player.finish()
        pass(300)
        assertFalse(state.playing)
        assertEquals(1, engine.writes.size)
        assertEquals(0, cursor)
    }

    @Test
    fun theEndBeforeTheRestartDoesNotStopASoundThatGoesOn() {
        val id = open()
        tracks.setLevel(id, -1)
        play()
        tracks.moveTo(id, 3 * SECOND)
        player.finish()
        pass(300)
        assertPlayingThePreview()
        assertEquals(2, engine.writes.size)
        assertEquals("from where the old sound ended", 10 * SECOND, cursor)
        assertEquals("in a preview that starts at 3 s", 7_000, player.positionMs)
    }

    /** The end is noticed by the restart itself, when nothing has told of it. */
    @Test
    fun anEndThatOnlyTheRestartSeesDoesNotStopItEither() {
        val id = open()
        tracks.setLevel(id, -1)
        play()
        tracks.moveTo(id, 3 * SECOND)
        scope.advanceTimeBy(299)
        run()
        player.finish()
        pass(1)
        assertPlayingThePreview()
        assertEquals(10 * SECOND, cursor)
    }

    @Test
    fun aCallThatStartsDuringThePreparationStopsIt() {
        val id = open()
        tracks.setLevel(id, -1)
        engine.onStep = { player.focusGranted = false }
        play()
        assertFalse(state.playing)
        assertEquals(TracksProblem.CannotPlay, state.problem)
    }

    @Test
    fun anExportDuringThePreparationGivesItUp() {
        val id = open()
        tracks.setLevel(id, -1)
        engine.steps = 5
        engine.onStep = { taken ->
            if (taken == 1) {
                tracks.export("Mix", false)
            }
        }
        play()
        run()
        assertEquals("2 of the preview, 5 of the export", 7, engine.stepsTaken)
        assertEquals("Mix", state.exportedAs)
        assertFalse(state.playing)
        assertFalse(preview.exists())
        assertNull(player.file)
    }

    // The player is still opening the sound: its outcome waits in [posted].

    /** Up to where the player has the file, and the controller of the playback does not know yet. */
    private fun playUpToTheOpening() {
        holdPosts = true
        play()
        posted.removeAt(0).invoke()
        run()
        assertEquals(1, posted.size)
    }

    @Test
    fun aPauseWhileThePlayerOpensKeepsTheCursorAndNothingPlays() {
        val id = open()
        tracks.setLevel(id, -1)
        tracks.tap(4 * SECOND)
        playUpToTheOpening()
        tracks.pause()
        deliverPosts()
        assertFalse(state.playing)
        assertFalse(player.playing)
        assertEquals(4 * SECOND, cursor)
    }

    @Test
    fun aChangeWhileThePlayerOpensOrJustAfterRestartsFromTheSameTime() {
        val id = open()
        tracks.setLevel(id, -1)
        tracks.tap(4 * SECOND)
        playUpToTheOpening()
        tracks.setLevel(id, -3)
        pass(300)
        deliverPosts()
        pass(33)
        assertEquals(2, engine.writes.size)
        assertPlayingThePreview()
        assertEquals(4_000, player.positionMs)
        assertEquals(4 * SECOND, cursor)

        tracks.pause()
        tracks.setLevel(id, -4)
        playUpToTheOpening()
        tracks.setLevel(id, -5)
        deliverPosts()
        pass(300)
        assertEquals(4, engine.writes.size)
        assertPlayingThePreview()
    }

    // Export (AC27, AC28)

    @Test
    fun whatIsPlayedAfterAnExportDoesNotChangeTheFigureOfTheFile() {
        val first = open()
        add(sax)
        tracks.moveTo(first, 2 * SECOND)
        select(1, 3)
        for ((ofTheFile, ofThePart) in listOf(4 to 0, 0 to 4)) {
            engine.turnedDownDb = ofTheFile.toFloat()
            tracks.export(tracks.proposedName(false), false)
            run()
            engine.turnedDownDb = ofThePart.toFloat()
            play()
            assertNotNull(state.exportedAs)
            assertEquals("the figure of the exported file", ofTheFile, state.turnedDownDb)
            tracks.pause()
        }
    }

    @Test
    fun exportWritesEverythingWithoutTheSelectionAndAddsTheRecordingFirst() {
        val first = open()
        add(sax)
        tracks.moveTo(first, 2 * SECOND)
        select(1, 3)
        play()
        val before = state.tracks
        tracks.export("Mix", false)
        assertTrue(state.exporting)
        assertFalse(state.playing)
        assertFalse(state.ready)
        run()
        assertFalse(state.exporting)
        assertEquals("Mix", state.exportedAs)
        assertEquals("Mix", names().first())
        val write = engine.writes.last()
        assertTrue(write.durable)
        assertEquals("Mix.wav.saving", write.target.name)
        assertEquals(listOf(Long.MAX_VALUE, 0L), listOf(write.program.end, write.program.first))
        assertEquals("the window is unchanged", before, state.tracks)
        assertNotNull(state.selection)
        assertTrue(state.undoable)
        assertTrue(lines.last().startsWith("tracks: exported in "))
        assertTrue(lines.last().endsWith(" ms, tracks: 2, edits: 0, turned down: 0 dB"))
    }

    @Test
    fun exportOfThisTrackOnlyHasThatTrackAlone() {
        open()
        add(sax)
        export("alone", only = true)
        assertEquals(listOf(sax.file), engine.writes.last().program.parts.map { it.file })
    }

    @Test
    fun theProposedNameIsFreeAndFollowsTheTracks() {
        open()
        assertEquals("$GUITAR edited", tracks.proposedName(false))
        add(sax)
        assertEquals("Mix", tracks.proposedName(false))
        assertEquals("$SAX edited", tracks.proposedName(true))
        export("Mix")
        assertEquals("Mix (2)", tracks.proposedName(false))
    }

    @Test
    fun aNameIsCleanedAndOneThatIsForbiddenOrUsedIsRefused() {
        open()
        for (name in listOf("", "  ", "a/b", ".hidden", GUITAR, "SAX SOLO.wav")) {
            tracks.export(name, false)
            assertFalse(name, state.exporting)
        }
        run()
        assertTrue(engine.writes.isEmpty())
        export(" x.wav ")
        assertEquals("x", state.exportedAs)
        assertTrue(File(folder, "x.wav").isFile)
    }

    @Test
    fun anExportIsNeverGivenUp() {
        open()
        engine.steps = 5
        tracks.export("Mix", false)
        tracks.pause()
        tracks.leave()
        tracks.remove(current.id)
        tracks.export("other", false)
        tracks.open(sax)
        tracks.setBlocked(true)
        run()
        assertEquals("Mix", state.exportedAs)
        assertEquals(5, engine.stepsTaken)
        assertEquals(1, state.tracks.size)
        assertNull(state.question)
    }

    @Test
    fun aFailedExportLosesNothingLeavesNoFileAndCanBeTriedAgain() {
        open()
        apply(EditKind.FadeIn, 1, 3)
        engine.writeSucceeds = false
        export()
        assertEquals(TracksProblem.NotSaved, state.problem)
        assertNull(state.exportedAs)
        assertEquals(listOf(GUITAR, SAX, DRUMS), names())
        assertEquals(3, folder.list()!!.size)
        assertTrue(lines.last().startsWith("tracks: not exported, free: "))
        engine.writeSucceeds = true
        engine.onClose = { it.delete() }
        export()
        assertEquals("a rename that fails", TracksProblem.NotSaved, state.problem)
        engine.onClose = {}
        engine.canWrite = false
        export()
        assertEquals(TracksProblem.NotSaved, state.problem)
        engine.canWrite = true
        export()
        assertEquals("$GUITAR edited", state.exportedAs)
        assertNull(state.problem)
    }

    @Test
    fun anExportWithASoundThatIsGoneNamesIt() {
        open()
        add(sax)
        sax.file.delete()
        export()
        assertEquals(TracksProblem.SoundGone(SAX), state.problem)
        assertEquals(2, folder.list()!!.size)
    }

    // Closing and what arrives late

    @Test
    fun whatArrivesAfterTheWindowIsClosedIsIgnored() {
        holdPosts = true
        tracks.open(guitar)
        run()
        tracks.leave()
        deliverPosts()
        assertEmpty()

        holdPosts = true
        engine.unreadable.add(sax.file)
        tracks.open(sax)
        run()
        tracks.leave()
        tracks.open(drums)
        run()
        deliverPosts()
        assertEquals(DRUMS, current.recording.name)
        assertTrue(state.cannotOpen.isEmpty())

        holdPosts = true
        select(1, 3)
        tracks.apply(EditKind.FadeIn)
        run()
        tracks.leave()
        assertEquals("an edit being worked out also asks", Question.Leave(), state.question)
        tracks.answer(Answer.Close)
        deliverPosts()
        assertEmpty()
    }

    // used and the log (AC29, AC33)

    @Test
    fun aTracksFileIsKeptWhileUndoCanBringItBack() {
        open()
        add(sax)
        tracks.remove(state.tracks.last().id)
        record.delete(sax)
        record.rename(guitar, "other")
        run()
        assertTrue(sax.file.exists())
        assertTrue(guitar.file.exists())
        tracks.leave()
        tracks.answer(Answer.Close)
        run()
        record.delete(sax)
        run()
        assertFalse(sax.file.exists())
    }

    @Test
    fun noLineOfTheLogHoldsANameOrAPath() {
        engine.unreadable.add(drums.file)
        open()
        add(drums)
        engine.editSucceeds = false
        apply(EditKind.FadeIn, 1, 3)
        engine.editSucceeds = true
        apply(EditKind.FadeIn, 1, 3)
        play()
        tracks.pause()
        export()
        guitar.file.delete()
        export("again")
        play()
        assertTrue(lines.size >= 4)
        for (line in lines) {
            assertFalse(line, line.contains(GUITAR) || line.contains(DRUMS) || line.contains(folder.path))
        }
    }

    /** Every command of the window but [TracksController.leave], [TracksController.pause] and the answers. */
    private fun allCommands(id: Int) {
        tracks.open(drums)
        tracks.openPicker()
        tracks.toggle(drums)
        tracks.addPicked()
        tracks.closePicker()
        tracks.choose(state.tracks.last().id)
        tracks.remove(id)
        tracks.moveTo(id, SECOND)
        tracks.startHere()
        tracks.nudge(id, 1, false)
        tracks.setLevel(id, -3)
        tracks.setMuted(id, true)
        tracks.select(seconds(5, 6))
        tracks.removeSelection()
        tracks.tap(8 * SECOND)
        tracks.show(view(2, 4))
        tracks.apply(EditKind.Trim)
        tracks.undo()
        tracks.setOnly(true)
        tracks.play()
        tracks.export("Mix", false)
    }

    // Splices prepared ahead (ADR 0018)

    private fun thread(): ExecutorService = Executors.newSingleThreadExecutor().also { threads.add(it) }

    /**
     * Real threads, no real wait. While [search] is in a step of a file, [then] must leave audio-control free: what
     * is asked of it next is done before the step ends. A take must never wait for a search, nor ▶ nor an export.
     */
    private fun freeDuringAStep(beats: Boolean, then: () -> Unit) = duringAStepOfASearch(beats, waits = false, then)

    /** With [waits], the opposite: what is asked of audio-control after [then] comes once the step has ended. */
    private fun duringAStepOfASearch(beats: Boolean, waits: Boolean, then: () -> Unit, before: () -> Unit = {}) {
        withProjects()
        open()
        before()
        val inStep = CountDownLatch(1)
        val mayEnd = CountDownLatch(1)
        val hold = {
            inStep.countDown()
            assertTrue(mayEnd.await(10, TimeUnit.SECONDS))
        }
        var runningThread: Thread? = null
        val audioThread = thread().also { it.submit { runningThread = Thread.currentThread() }.get() }
        if (beats) {
            beatEngine.onStep = { if (it == 0) hold() }
            worker.to = thread().asCoroutineDispatcher()
            control.to = audioThread.asCoroutineDispatcher()
            tracks.openTempo()
            run()
        } else {
            atTempo(9_000)
            engine.onPlanStep = { hold() }
            worker.to = thread().asCoroutineDispatcher()
            control.to = audioThread.asCoroutineDispatcher()
            pass(300)
        }
        assertTrue("the search is in a step", inStep.await(10, TimeUnit.SECONDS))
        holdPosts = true
        then()
        run()
        try {
            val next = audioThread.submit {}
            if (!waits) {
                next.get(5, TimeUnit.SECONDS)
                return
            }
            val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
            while (runningThread!!.state != Thread.State.BLOCKED && !next.isDone && System.nanoTime() < end) {
                Thread.yield()
            }
            assertFalse("it does not wait for the step", next.isDone)
            mayEnd.countDown()
            next.get(10, TimeUnit.SECONDS)
        } finally {
            mayEnd.countDown()
        }
    }

    /** So that the file of the search can be replaced, on Windows too. */
    @Test
    fun aSaveWaitsForTheBeatSearchToLetGoOfItsFile() =
        duringAStepOfASearch(beats = true, waits = true, then = { tracks.save() }) {
            tracks.save()
            run()
            tracks.saveNamed("Jam")
            run()
            tracks.setMuted(checkNotNull(state.currentId), true)
        }

    /** So that the file of the search can be deleted, on Windows too. */
    @Test
    fun closingWaitsForTheBeatSearchToLetGoOfItsFile() =
        duringAStepOfASearch(beats = true, waits = true, then = {
            tracks.leave()
            assertTrue(state.tracks.isEmpty())
        })

    @Test
    fun aTakeDoesNotWaitForTheSplicesSearch() = freeDuringAStep(beats = false) { tracks.setBlocked(true) }

    @Test
    fun playDoesNotWaitForTheSplicesSearch() = freeDuringAStep(beats = false) { tracks.play() }

    @Test
    fun anExportDoesNotWaitForTheSplicesSearch() =
        freeDuringAStep(beats = false) { tracks.export("Mix", false) }

    @Test
    fun aTakeDoesNotWaitForTheBeatSearch() = freeDuringAStep(beats = true) { tracks.setBlocked(true) }

    @Test
    fun playDoesNotWaitForTheBeatSearch() = freeDuringAStep(beats = true) { tracks.play() }

    @Test
    fun anExportDoesNotWaitForTheBeatSearch() = freeDuringAStep(beats = true) { tracks.export("Mix", false) }

    @Test
    fun withThisTrackOnlyWhatPlayWouldPlayIsPreparedAMutedTrackToo() {
        val first = open()
        val (second) = add(sax)
        for (id in listOf(first, second)) {
            tracks.choose(id)
            atTempo(9_000)
        }
        tracks.setMuted(second, true)
        tracks.setOnly(true)
        tracks.choose(second)
        engine.plannings.clear()
        pass(1_000)
        assertEquals(listOf(state.current!!.recording.file), prepared())

        // ▶ would play the chosen one alone, at no tempo: nothing of the other.
        tracks.openTempo()
        tracks.setTempo(10_000)
        tracks.closeTool()
        engine.plannings.clear()
        pass(1_000)
        assertTrue(engine.plannings.isEmpty())
    }

    /** A safety copy that is written where it is asked. */
    private class Direct : AbstractExecutorService() {
        override fun execute(command: Runnable) = command.run()

        override fun shutdown() {}

        override fun shutdownNow(): List<Runnable> = emptyList()

        override fun isShutdown() = false

        override fun isTerminated() = false

        override fun awaitTermination(timeout: Long, unit: TimeUnit) = true
    }

    /** A dispatcher that a test can change from virtual time to a thread of its own. */
    private class Switch(var to: CoroutineDispatcher) : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) = to.dispatch(context, block)
    }

    private val control = Switch(dispatcher)
    private val worker = Switch(dispatcher)
    private val pitch = FakePitchEngine()
    private val beatEngine = FakeBeatEngine()
    private val threads = mutableListOf<ExecutorService>()

    @After
    fun stopTheThreads() {
        threads.forEach { it.shutdownNow() }
    }

    /** The window again, with projects, a search for notes and threads of its own. */
    private fun withProjects() {
        record = createRecordController(
            audio, FakeRecorderEngine(), folder, FakeCallMonitor(), player, FakeRecordingSharer(), scope, control,
            postToMain = { work -> if (holdPosts) posted.add(work) else work() }, log = lines::add,
            previewFile = preview, importEngine = importing, importCopies = temporary.newFolder(),
            importDispatcher = worker, trackEngine = engine, pitchEngine = pitch,
            projectsFolder = File(folder, "Projects"),
            safetyFile = File(temporary.newFolder(), "unsaved.muffledduck"), safetyThread = Direct(),
            beatEngine = beatEngine,
        )
        tracks = record.tracks
        record.start()
        run()
    }

    private fun atTempo(tempo: Int) {
        tracks.openTempo()
        tracks.setTempo(tempo)
        tracks.closeTool()
        run()
    }

    private fun prepared(): List<File> = engine.plannings.map { it.file }

    /** Does [then] during the first step of the next search, of three steps. Gives the steps taken. */
    private fun duringAStep(then: () -> Unit): () -> Int {
        var steps = 0
        engine.planSteps = 3
        engine.onPlanStep = {
            if (++steps == 1) {
                then()
            }
        }
        pass(300)
        return { steps }
    }

    /** Opens the guitar, at 90%, and lets [then] end the idle state during the first step of its search. */
    private fun givenUp(then: () -> Unit) {
        open()
        atTempo(9_000)
        val steps = duringAStep(then)
        assertEquals("it stops at the end of its step", 1, steps())
        assertEquals(1, engine.planCloses)
    }

    private fun startsAgain() {
        val before = engine.plannings.size
        engine.onPlanStep = {}
        pass(299)
        assertEquals(before, engine.plannings.size)
        pass(1)
        assertEquals(before + 1, engine.plannings.size)
    }

    @Test
    fun aTempoIsPreparedAThirdOfASecondAfterItsRelease() {
        open()
        tracks.openTempo()
        tracks.setTempo(9_800, goesOn = false)
        pass(200)
        tracks.setTempo(9_600, goesOn = true)
        pass(299)
        assertTrue(engine.plannings.isEmpty())
        pass(1)
        assertEquals(listOf(9_600), engine.plannings.map { it.tempo })
        assertEquals(1, engine.planCloses)
        assertTrue("nothing is heard or written", engine.writes.isEmpty())
    }

    @Test
    fun theTracksHeardAtATempoArePreparedTheChosenOneFirst() {
        val first = open()
        val (second, third) = add(sax, drums)
        for (id in listOf(first, second, third)) {
            tracks.choose(id)
            atTempo(9_000)
        }
        tracks.choose(second)
        pass(300)
        assertEquals(listOf(sax.file, guitar.file, drums.file), prepared())
        engine.plannings.clear()
        tracks.setMuted(third, true)
        tracks.choose(third)
        pass(300)
        assertEquals("a muted track is left alone", listOf(guitar.file, sax.file), prepared())
    }

    @Test
    fun aTrackAtOneIsLeftAlone() {
        open()
        add(sax)
        atTempo(10_500)
        pass(1_000)
        assertEquals(listOf(sax.file), prepared())
    }

    /** Only what a plan depends on counts: not where the track starts, nor what is looked at. */
    @Test
    fun whatNoPlanDependsOnStartsNoNewSearch() {
        open()
        atTempo(9_000)
        pass(300)
        val id = current.id
        tracks.moveTo(id, SECOND)
        tracks.setLevel(id, -6)
        tracks.tap(2 * SECOND)
        tracks.show(view(1, 3))
        pass(1_000)
        assertEquals(1, engine.plannings.size)
    }

    @Test
    fun anEditIsAnotherSearch() {
        open()
        atTempo(9_000)
        pass(300)
        apply(EditKind.FadeIn, 1, 3)
        pass(300)
        assertEquals(listOf(0, 1), engine.plannings.map { it.edits.size })
    }

    @Test
    fun aTakeGivesItUpAndItStartsAgainAfterTheTake() {
        givenUp { record.record() }
        pass(1_000)
        assertEquals(1, engine.plannings.size)
        tracks.setBlocked(false)
        startsAgain()
    }

    @Test
    fun playGivesItUpAndGoesOnAfterAPause() {
        givenUp { play() }
        assertTrue(state.playing)
        assertEquals("play does not wait for the search", 1, engine.writes.size)
        pass(1_000)
        assertEquals(1, engine.plannings.size)
        tracks.pause()
        startsAgain()
    }

    @Test
    fun anExportGivesItUp() {
        holdPosts = false
        givenUp {
            holdPosts = true
            export()
        }
        assertTrue(state.exporting)
        pass(1_000)
        assertEquals(1, engine.plannings.size)
        deliverPosts()
        startsAgain()
    }

    @Test
    fun aSaveGivesItUp() {
        withProjects()
        open()
        tracks.save()
        run()
        tracks.saveNamed("set")
        run()
        atTempo(9_000)
        val steps = duringAStep {
            holdPosts = true
            tracks.save()
            run()
        }
        assertTrue(state.saving)
        assertEquals(1, steps())
        assertEquals(1, engine.planCloses)
        deliverPosts()
        assertFalse(state.saving)
        startsAgain()
    }

    @Test
    fun closingTheWindowGivesItUp() {
        givenUp {
            tracks.leave()
            tracks.answer(Answer.Close)
        }
        assertEmpty()
        pass(1_000)
        assertEquals(1, engine.plannings.size)
    }

    @Test
    fun nothingIsPreparedWhileAnEditIsWorkedOut() {
        open()
        atTempo(9_000)
        holdPosts = true
        apply(EditKind.FadeIn, 1, 3)
        assertTrue(state.busy)
        pass(1_000)
        assertTrue(engine.plannings.isEmpty())
        deliverPosts()
        pass(300)
        assertEquals(1, engine.plannings.size)
    }

    @Test
    fun itNeverRunsOnTheAudioControlThread() {
        withProjects()
        open()
        atTempo(9_000)
        val waiting = mutableListOf<Runnable>()
        control.to = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                waiting.add(block)
            }
        }
        pass(300)
        assertEquals(1, engine.planCloses)
        assertTrue(waiting.isEmpty())
    }

    @Test
    fun aProjectThatOpensIsPreparedOnceItsNotesAreFoundAndNotWithoutThem() {
        withProjects()
        open()
        atTempo(9_000)
        tracks.setAutotune(true, 440f)
        run()
        tracks.save()
        run()
        tracks.saveNamed("set")
        run()
        for (found in listOf(true, false)) {
            tracks.leave()
            run()
            if (!found) {
                pitch.failing.add(state.projectSounds.firstOrNull()?.file ?: File(folder, "Projects/set/$GUITAR.wav"))
            }
            engine.plannings.clear()
            holdPosts = true
            tracks.openProject("set")
            run()
            pass(1_000)
            assertTrue("not while it opens", engine.plannings.isEmpty())
            deliverPosts()
            pass(1_000)
            if (found) {
                assertNotNull(engine.plannings.single().tuning)
            } else {
                assertTrue("without its notes it cannot be heard", engine.plannings.isEmpty())
            }
        }
    }

    @Test
    fun nothingIsPreparedWhileAnotherRecordingOpensInItsPlace() {
        open()
        atTempo(9_000)
        export()
        holdPosts = true
        tracks.open(sax)
        run()
        assertTrue(state.opening)
        pass(1_000)
        assertTrue(engine.plannings.isEmpty())
        deliverPosts()
    }

    @Test
    fun nothingIsPreparedWhileTheSoundsOfTheVolumeToolAreFound() {
        open()
        atTempo(9_000)
        holdPosts = true
        tracks.openVolume()
        run()
        assertEquals(true, state.volume?.finding)
        pass(1_000)
        assertTrue(engine.plannings.isEmpty())
        deliverPosts()
        pass(300)
        assertEquals(1, engine.plannings.size)
    }

    @Test
    fun nothingIsPreparedWhileTheNotesAreSearched() {
        withProjects()
        open()
        atTempo(9_000)
        holdPosts = true
        tracks.openAutotune(440f)
        run()
        assertNotNull(state.finding)
        pass(1_000)
        assertTrue(engine.plannings.isEmpty())
        deliverPosts()
        pass(300)
        assertNotNull("with its autotune", engine.plannings.single().tuning)
    }

    @Test
    fun aSoundThatDidNotOpenIsNotPrepared() {
        withProjects()
        open()
        atTempo(9_000)
        tracks.save()
        run()
        tracks.saveNamed("set")
        run()
        engine.unreadable.add(current.recording.file)
        tracks.leave()
        run()
        lines.clear()
        tracks.openProject("set")
        run()
        assertEquals(1, state.unopened.size)
        pass(1_000)
        assertTrue(engine.plannings.isEmpty())
    }

    /** Runs the next search on a thread of its own, in a step that lasts until the latch opens. */
    private fun heldStep(): CountDownLatch {
        val inStep = CountDownLatch(1)
        val mayEnd = CountDownLatch(1)
        engine.onPlanStep = {
            inStep.countDown()
            assertTrue(mayEnd.await(10, TimeUnit.SECONDS))
        }
        worker.to = Executors.newSingleThreadExecutor().also { threads.add(it) }.asCoroutineDispatcher()
        pass(300)
        assertTrue(inStep.await(10, TimeUnit.SECONDS))
        return mayEnd
    }

    /**
     * Audio-control gets a thread of its own, [asked] puts work on it, and it waits for the step under way before doing
     * it: nothing there replaces or deletes a file that the search holds. No real wait.
     */
    private fun waitsForTheStep(asked: () -> Unit, meanwhile: () -> Unit) {
        val mayEnd = heldStep()
        var audioThread: Thread? = null
        val audioControl = Executors.newSingleThreadExecutor().also { threads.add(it) }
        audioControl.submit { audioThread = Thread.currentThread() }.get()
        control.to = audioControl.asCoroutineDispatcher()
        asked()
        val last = audioControl.submit {}
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (audioThread!!.state != Thread.State.BLOCKED && !last.isDone && System.nanoTime() < end) {
            Thread.yield()
        }
        assertFalse("audio-control does not wait for the step", last.isDone)
        meanwhile()
        mayEnd.countDown()
        last.get(10, TimeUnit.SECONDS)
        assertEquals(1, engine.planCloses)
    }

    @Test
    fun aDeleteRightAfterClosingComesOnceTheFileIsClosed() {
        withProjects()
        open()
        atTempo(9_000)
        waitsForTheStep(
            asked = {
                tracks.leave()
                tracks.answer(Answer.Close)
                record.delete(guitar)
            },
            meanwhile = { assertTrue(guitar.file.exists()) },
        )
        assertFalse(guitar.file.exists())
    }

    @Test
    fun aSaveRightAfterAChangeComesOnceTheFileIsClosed() {
        withProjects()
        open()
        tracks.save()
        run()
        tracks.saveNamed("set")
        run()
        atTempo(9_000)
        waitsForTheStep(asked = { tracks.save() }, meanwhile = { assertTrue(state.saving) })
        assertFalse(state.saving)
        assertEquals("set", state.savedAs)
    }
}

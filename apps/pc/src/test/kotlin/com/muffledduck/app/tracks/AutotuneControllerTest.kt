package com.muffledduck.app.tracks

import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.createRecordController
import com.muffledduck.app.edit.EditKind
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.fakes.FakeCallMonitor
import com.muffledduck.app.fakes.FakeFilePlayer
import com.muffledduck.app.fakes.FakePitchEngine
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.fakes.FakeToneEngine
import com.muffledduck.app.fakes.FakeTrackEngine
import com.muffledduck.app.fakes.FakeTunerEngine
import com.muffledduck.app.fakes.pitchMap
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.record.Recording
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val GUITAR = "guitar_E2"
private const val SAX = "sax solo"
private const val RATE = 48_000L
private const val SECOND = TICKS_PER_SECOND.toLong()

/**
 * The autotune in the window, with fakes (ADR 0014, "What happens"). The audio-control thread and that of the search
 * are test dispatchers: what is asked of them happens at [run].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AutotuneControllerTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val engine = FakeTrackEngine()
    private val pitch = FakePitchEngine()
    private val player = FakeFilePlayer()
    private val recorder = FakeRecorderEngine()
    private val scope = TestScope(StandardTestDispatcher())
    private val dispatcher = StandardTestDispatcher(scope.testScheduler)
    private val work = StandardTestDispatcher(scope.testScheduler)
    private val audio = AudioController(FakeTunerEngine(), FakeToneEngine(), scope, autoPoll = false)
    private val lines = mutableListOf<String>()

    /** Outcomes posted to the main thread wait here while [holdPosts] is set. */
    private val posted = mutableListOf<() -> Unit>()
    private var holdPosts = false

    private lateinit var record: RecordController
    private lateinit var tracks: TracksController
    private lateinit var guitar: Recording
    private lateinit var sax: Recording

    private val state: TracksState get() = tracks.state.value
    private val current: Track get() = checkNotNull(state.current) { "no track" }
    private val autotune: Autotune? get() = current.autotune

    @Before
    fun setUp() {
        val folder = temporary.newFolder("recordings")
        for (name in listOf(GUITAR, SAX)) {
            FakeRecorderEngine.writeWav(File(folder, "$name.wav"), 10_000)
        }
        record = createRecordController(
            audio, recorder, folder, FakeCallMonitor(), player, FakeRecordingSharer(), scope, dispatcher,
            postToMain = { post -> if (holdPosts) posted.add(post) else post() }, log = lines::add,
            previewFile = File(temporary.newFolder("cache"), "preview.wav"), importDispatcher = work,
            trackEngine = engine, pitchEngine = pitch,
        )
        tracks = record.tracks
        player.durationMs = 60_000
        audio.setForeground(true)
        record.start()
        run()
        guitar = recording(GUITAR)
        sax = recording(SAX)
        lines.clear()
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

    private fun openAutotune(a4Hz: Float = 440f) {
        tracks.openAutotune(a4Hz)
        run()
    }

    private fun open() {
        open(guitar)
        openAutotune()
    }

    private fun undo() {
        tracks.undo()
        run()
    }

    private fun play() {
        tracks.play()
        run()
    }

    private fun export() {
        tracks.export(tracks.proposedName(false), false)
        run()
    }

    private fun deliverPosts() {
        holdPosts = false
        while (posted.isNotEmpty()) {
            posted.removeAt(0).invoke()
        }
        run()
    }

    private fun noClearNote(recording: Recording = guitar) {
        pitch.maps[recording.file] = pitchMap(midis = emptyList())
    }

    /** The number of steps of Undo, all taken back. */
    private fun steps(): Int {
        var count = 0
        while (state.canUndo) {
            undo()
            count++
        }
        return count
    }

    // Turning on for the first time

    @Test
    fun autotuneIsTheOpenToolUntilItIsClosed() {
        open()
        assertEquals(Tool.Autotune, state.tool)
        assertNull(state.repeat)
        tracks.closeTool()
        assertNull(state.tool)
        assertNotEquals(Tool.Autotune, state.tool)
    }

    @Test
    fun theFirstOpeningSearchesThenTurnsItOnWithTheDefaultsInOneStep() {
        open(guitar)
        tracks.openAutotune(442f)
        assertEquals(Tool.Autotune, state.tool)
        assertEquals(0, state.finding)
        assertFalse(state.ready)
        assertNull(autotune)
        assertNull(state.clarity)
        run()
        assertNull(state.finding)
        assertTrue(state.ready)
        assertEquals(Autotune(on = true, key = null, strength = 50, a4Hz = 442f), autotune)
        assertEquals(Clarity.Good, state.clarity)
        assertEquals(listOf(guitar.file), pitch.opens)
        assertEquals(1, steps())
        assertNull(autotune)
        assertEquals("an Undo leaves the panel", Tool.Autotune, state.tool)
    }

    @Test
    fun howFarTheSearchIsShows() {
        open(guitar)
        val seen = mutableListOf<Int?>()
        pitch.onStep = { seen.add(state.finding) }
        openAutotune()
        assertEquals(listOf<Int?>(0, 25, 50, 75), seen)
    }

    @Test
    fun laterOpeningsChangeNothingAndShowTheLastSettings() {
        open()
        tracks.setStrength(80)
        tracks.setKey(MusicalKey(0, minor = false), 440f)
        val before = current
        tracks.closeAutotune()
        assertNotEquals(Tool.Autotune, state.tool)
        openAutotune(442f)
        assertEquals(Tool.Autotune, state.tool)
        assertNull(state.finding)
        assertEquals(before, current)
        assertEquals(1, pitch.opens.size)
        assertEquals(3, steps())
    }

    @Test
    fun openingRemovesTheSelectionWithOrWithoutAnAutotune() {
        open(guitar)
        tracks.select(FrameRange(RATE, 3 * RATE))
        openAutotune()
        assertNull(state.selection)
        tracks.closeAutotune()
        tracks.select(FrameRange(RATE, 3 * RATE))
        openAutotune()
        assertNull(state.selection)
        assertEquals("not a step", 1, steps())
    }

    @Test
    fun nothingOpensWithoutATrackOrWhileNotReady() {
        openAutotune()
        assertNotEquals(Tool.Autotune, state.tool)
        tracks.open(guitar)
        openAutotune()
        assertNotEquals(Tool.Autotune, state.tool)
        assertTrue(pitch.opens.isEmpty())
    }

    @Test
    fun aRecordingWithoutAClearNoteMakesNoStepAndIsSearchedOnce() {
        noClearNote()
        open()
        assertEquals(Clarity.None, state.clarity)
        assertNull(autotune)
        assertNull(state.finding)
        assertFalse(state.undoable)
        openAutotune()
        tracks.setAutotune(true, 440f)
        run()
        assertNull(autotune)
        assertFalse(state.undoable)
        assertEquals(1, pitch.opens.size)
    }

    @Test
    fun fewClearNotesAreTunedAndSaidSo() {
        pitch.maps[guitar.file] = pitchMap(clearSeconds = 4.0)
        open()
        assertEquals(Clarity.Few, state.clarity)
        assertNotNull(autotune)
    }

    @Test
    fun aSearchThatFailsSaysThatTheSoundIsGoneAndMakesNoStep() {
        pitch.failing.add(guitar.file)
        open()
        assertEquals(TracksProblem.SoundGone(GUITAR), state.problem)
        assertNull(state.finding)
        assertEquals(Tool.Autotune, state.tool)
        assertNull(autotune)
        assertNull(state.clarity)
        assertFalse(state.undoable)
        assertEquals(listOf("tracks: the notes cannot be searched"), lines)
        pitch.failing.clear()
        tracks.setAutotune(true, 440f)
        run()
        assertNull(state.problem)
        assertNotNull(autotune)
    }

    @Test
    fun aRecordingThatIsRefusedSaysSoTooAndNoLineHasItsName() {
        pitch.maps[guitar.file] = pitchMap(recordedFrames = 1)
        open()
        assertEquals(TracksProblem.SoundGone(GUITAR), state.problem)
        assertEquals(listOf("tracks: the notes cannot be searched"), lines)
    }

    // The messages that an opening clears

    private fun assertOpeningClearsTheExportAndTooLoud(prepare: () -> Unit) {
        open(guitar)
        prepare()
        engine.turnedDownDb = 3f
        export()
        assertNotNull(state.exportedAs)
        assertEquals(3, state.turnedDownDb)
        openAutotune()
        assertNull("after an export", state.exportedAs)
        assertEquals("after an export", 0, state.turnedDownDb)
    }

    private fun assertOpeningClearsTooLoudAlone(prepare: () -> Unit) {
        open(guitar)
        // A second track, so that a preview is written.
        add(sax)
        tracks.choose(state.tracks.first().id)
        prepare()
        engine.turnedDownDb = 3f
        play()
        tracks.pause()
        assertNull(state.exportedAs)
        assertEquals(3, state.turnedDownDb)
        openAutotune()
        assertEquals("too loud", 0, state.turnedDownDb)
    }

    private val mapWithNotes = {
        openAutotune()
        undo()
        tracks.closeAutotune()
    }
    private val mapWithout = {
        noClearNote()
        openAutotune()
        tracks.closeAutotune()
    }
    private val noMap = {}
    private val autotuneThere = {
        openAutotune()
        tracks.closeAutotune()
    }

    @Test
    fun openingClearsTheMessagesForAMapWithNotes() = assertOpeningClearsTheExportAndTooLoud(mapWithNotes)

    @Test
    fun openingClearsTheMessagesForAMapWithoutNotes() = assertOpeningClearsTheExportAndTooLoud(mapWithout)

    @Test
    fun openingClearsTheMessagesWithoutAMap() = assertOpeningClearsTheExportAndTooLoud(noMap)

    @Test
    fun openingClearsTheMessagesWithAnAutotuneThere() = assertOpeningClearsTheExportAndTooLoud(autotuneThere)

    @Test
    fun openingClearsTooLoudForAMapWithNotes() = assertOpeningClearsTooLoudAlone(mapWithNotes)

    @Test
    fun openingClearsTooLoudForAMapWithoutNotes() = assertOpeningClearsTooLoudAlone(mapWithout)

    @Test
    fun openingClearsTooLoudWithoutAMap() = assertOpeningClearsTooLoudAlone(noMap)

    @Test
    fun openingClearsTooLoudWithAnAutotuneThere() = assertOpeningClearsTooLoudAlone(autotuneThere)

    // During a search

    @Test
    fun duringASearchNothingElseWorks() {
        open(guitar)
        add(sax)
        tracks.openAutotune(440f)
        val before = state
        tracks.openAutotune(440f)
        tracks.setAutotune(true, 440f)
        tracks.setKey(MusicalKey(2, minor = true), 440f)
        tracks.setStrength(100)
        tracks.choose(state.tracks.first().id)
        tracks.remove(state.currentId!!)
        tracks.open(recording(GUITAR))
        tracks.openPicker()
        tracks.undo()
        tracks.play()
        tracks.export("Mix", false)
        tracks.leave()
        assertEquals(before, state)
        assertFalse(record.canEdit())
        run()
        assertTrue(record.canEdit())
        assertEquals(1, pitch.opens.size)
        assertNotNull(autotune)
    }

    @Test
    fun aLoneTrackCannotBeLeftDuringASearch() {
        open(guitar)
        tracks.openAutotune(440f)
        tracks.leave()
        assertEquals(1, state.tracks.size)
        assertNull(state.question)
    }

    @Test
    fun playbackPausesForASearch() {
        open(guitar)
        play()
        tracks.openAutotune(440f)
        assertFalse(state.playing)
        assertFalse(player.playing)
        run()
        assertFalse("never by itself", state.playing)
    }

    @Test
    fun doneDuringASearchGivesItUpAndLeavesTheTrack() {
        open(guitar)
        val before = current
        tracks.openAutotune(440f)
        tracks.closeAutotune()
        assertNotEquals(Tool.Autotune, state.tool)
        assertNull(state.finding)
        assertTrue(state.ready)
        run()
        assertEquals(before, current)
        assertFalse(state.undoable)
        assertEquals(0, pitch.stepsTaken)
        assertEquals(listOf("tracks: the search for notes is given up"), lines)
    }

    @Test
    fun theOutcomeOfASearchGivenUpThatArrivesDuringTheNextOneIsIgnored() {
        pitch.failing.add(guitar.file)
        open(guitar)
        holdPosts = true
        openAutotune()
        tracks.closeAutotune()
        pitch.failing.clear()
        tracks.openAutotune(442f)
        val old = posted.toList()
        posted.clear()
        old.forEach { it() }
        assertEquals(0, state.finding)
        assertNull(state.problem)
        assertNull(autotune)
        run()
        deliverPosts()
        assertEquals(442f, autotune?.a4Hz)
        assertEquals(1, steps())
    }

    @Test
    fun aLateOutcomeAfterTheWindowWasClosedAndOpenedAgainIsIgnored() {
        open(guitar)
        holdPosts = true
        openAutotune()
        tracks.closeAutotune()
        tracks.leave()
        holdPosts = false
        val old = posted.toList()
        posted.clear()
        open(guitar)
        tracks.openAutotune(442f)
        old.forEach { it() }
        assertNull(autotune)
        assertTrue(state.pitchMaps.isEmpty())
        assertEquals(0, state.finding)
    }

    @Test
    fun aTakeGivesTheSearchUpAndKeepsThePanel() {
        open(guitar)
        val before = current
        tracks.openAutotune(440f)
        record.record()
        assertNull(state.finding)
        assertEquals(Tool.Autotune, state.tool)
        run()
        assertEquals(before, current)
        assertFalse(state.undoable)
        assertEquals(0, pitch.stepsTaken)
        assertTrue(lines.contains("tracks: the search for notes is given up"))
    }

    @Test
    fun anotherTabAndLeavingTheAppLeaveTheSearchGoing() {
        open(guitar)
        record.setTabVisible(true)
        tracks.openAutotune(440f)
        record.setTabVisible(false)
        record.setForeground(false)
        assertEquals(0, state.finding)
        run()
        assertNotNull(autotune)
    }

    // The switch, the key, the strength

    @Test
    fun theSwitchOnATrackThatNeverHadOneTurnsItOn() {
        open(guitar)
        tracks.setAutotune(false, 440f)
        run()
        assertNull(autotune)
        assertTrue(pitch.opens.isEmpty())
        tracks.setAutotune(true, 442f)
        run()
        assertEquals(Autotune(a4Hz = 442f), autotune)
        assertNotEquals("the panel is not opened", Tool.Autotune, state.tool)
        assertEquals(1, steps())
    }

    @Test
    fun aMapThatIsThereTurnsItOnWithoutASearch() {
        open()
        undo()
        tracks.setAutotune(true, 440f)
        assertNotNull(autotune)
        assertNull(state.finding)
        assertEquals(1, pitch.opens.size)
    }

    @Test
    fun severalSwitchesAreOneStepOrNoneIfItEndsAsItBegan() {
        open()
        tracks.setAutotune(false, 440f)
        tracks.setAutotune(true, 440f)
        assertEquals("only the turning on", 1, steps())
        openAutotune()
        tracks.setAutotune(false, 440f)
        tracks.setAutotune(true, 440f)
        tracks.setAutotune(false, 440f)
        undo()
        assertEquals(true, autotune?.on)
        assertEquals("the turning on", 1, steps())
    }

    @Test
    fun aSwitchThatChangesNothingIsNotAStep() {
        open()
        tracks.setAutotune(true, 440f)
        assertEquals(1, steps())
        openAutotune()
        tracks.setAutotune(false, 440f)
        tracks.setAutotune(false, 440f)
        assertEquals(2, steps())
    }

    @Test
    fun switchesWithOnlyAnUndoBetweenThemAreJoined() {
        open()
        tracks.setAutotune(false, 440f)
        tracks.setLevel(current.id, -3)
        undo()
        tracks.setAutotune(true, 440f)
        assertFalse("as it was before the first switch: its step is removed", state.tracks.single().levelDb != 0)
        assertEquals("the turning on", 1, steps())
    }

    @Test
    fun keyAndStrengthAreAStepWhenTheyDiffer() {
        open()
        tracks.setStrength(50)
        tracks.setStrength(52)
        tracks.setKey(null, 440f)
        assertEquals(50, autotune?.strength)
        tracks.setStrength(53)
        assertEquals(55, autotune?.strength)
        tracks.setStrength(130)
        assertEquals(100, autotune?.strength)
        tracks.setStrength(-7)
        assertEquals(0, autotune?.strength)
        tracks.setKey(MusicalKey(0, minor = false), 440f)
        assertEquals(MusicalKey(0, minor = false), autotune?.key)
        assertEquals("on, 55, 100, 0, C", 5, steps())
    }

    @Test
    fun a4ChangesOnlyWithTheKeyDialog() {
        open(guitar)
        openAutotune(442f)
        tracks.setStrength(60)
        tracks.setAutotune(false, 440f)
        tracks.setAutotune(true, 440f)
        openAutotune(440f)
        assertEquals(442f, autotune?.a4Hz)
        tracks.setKey(null, 440f)
        assertEquals(440f, autotune?.a4Hz)
        undo()
        assertEquals(442f, autotune?.a4Hz)
    }

    @Test
    fun withoutAnAutotuneKeyAndStrengthDoNothing() {
        open(guitar)
        tracks.setKey(MusicalKey(0, minor = false), 440f)
        tracks.setStrength(100)
        assertNull(autotune)
        assertFalse(state.undoable)
    }

    @Test
    fun aStepForgetsTheExportAndKeepsTheSelection() {
        open()
        export()
        tracks.select(FrameRange(RATE, 3 * RATE))
        tracks.setStrength(75)
        assertNull(state.exportedAs)
        assertEquals(FrameRange(RATE, 3 * RATE), state.selection)
        export()
        tracks.setAutotune(false, 440f)
        assertNull(state.exportedAs)
        assertEquals(FrameRange(RATE, 3 * RATE), state.selection)
    }

    @Test
    fun allIsUndoneInReverseOrderAmongEditsAndMoves() {
        open(guitar)
        val history = mutableListOf(current)
        fun step(change: () -> Unit) {
            change()
            run()
            history.add(current)
        }
        step { tracks.openAutotune(440f) }
        step { tracks.setStrength(100) }
        step { tracks.moveTo(current.id, SECOND) }
        step { tracks.setAutotune(false, 440f) }
        step {
            tracks.select(FrameRange(RATE, 3 * RATE))
            tracks.apply(EditKind.Trim)
        }
        step { tracks.setKey(MusicalKey(7, minor = true), 440f) }
        step { tracks.setAutotune(true, 440f) }
        for (i in history.size - 2 downTo 0) {
            undo()
            assertEquals(history[i], current)
        }
        assertFalse(state.undoable)
    }

    // Several tracks, and the life of the maps

    @Test
    fun twoTracksOfOneRecordingHaveTheirOwnAutotuneAndOneSearch() {
        open()
        val first = current.id
        val second = add(guitar)
        assertEquals("choosing and adding keep the panel", Tool.Autotune, state.tool)
        assertNull("not turned on by itself", autotune)
        tracks.setAutotune(true, 440f)
        tracks.setStrength(100)
        tracks.choose(first)
        assertEquals(50, autotune?.strength)
        tracks.choose(second)
        assertEquals(100, autotune?.strength)
        assertEquals(1, pitch.opens.size)
    }

    @Test
    fun choosingATrackWithoutAMapSearchesNothing() {
        open()
        val second = add(sax)
        assertEquals(second, current.id)
        assertNull(autotune)
        assertNull(state.clarity)
        assertNull(state.finding)
        assertEquals(listOf(guitar.file), pitch.opens)
    }

    /** The guitar, searched, then its file holds another sound and is added again: the new track. */
    private fun addOverwritten(sampleRate: Int = 44_100, numFrames: Long = 441_000): Int {
        engine.formats[guitar.file] = FakeTrackEngine.Format(sampleRate, numFrames)
        // The fake refuses a map of another rate or length: what the file holds now is searched.
        pitch.maps.remove(guitar.file)
        return add(guitar)
    }

    @Test
    fun aFileOverwrittenOutsideTheAppAndAddedAgainIsSearchedAgain() {
        open()
        val first = current.id
        val second = addOverwritten()
        assertNull("the map is of what the file held before", state.clarity)
        tracks.setAutotune(true, 440f)
        run()
        assertEquals(second, current.id)
        assertEquals(2, pitch.opens.size)
        assertNotNull(autotune)
        assertEquals(Clarity.Good, state.clarity)
        val map = state.pitchMaps.getValue(guitar.file)
        assertEquals(44_100, map.sampleRate)
        assertEquals(441_000L, map.recordedFrames)
        // The new map is not used for the track of the old sound.
        tracks.choose(first)
        assertNull(state.clarity)
    }

    @Test
    fun aMapOfAnotherLengthDoesNotKeepTheSwitchOfTheNewTrackOff() {
        noClearNote()
        open()
        addOverwritten(48_000, 479_999)
        assertNull(state.clarity)
        openAutotune()
        assertEquals(2, pitch.opens.size)
        assertNotNull(autotune)
    }

    @Test
    fun aMapStaysWhileItsFileIsUsed() {
        open(guitar)
        val second = add(sax)
        openAutotune()
        tracks.remove(second)
        assertEquals("the history holds it", setOf(sax.file), state.pitchMaps.keys)
        undo()
        openAutotune()
        assertEquals(1, pitch.opens.size)
        // Back to before the addition: the file is not used any more.
        assertEquals(2, steps())
        assertTrue(state.pitchMaps.isEmpty())
    }

    @Test
    fun closingTheWindowEmptiesTheMapsAndThePanel() {
        noClearNote()
        open()
        tracks.leave()
        assertEquals(TracksState(), state)
        open()
        assertEquals(2, pitch.opens.size)
    }

    @Test
    fun aLoneTrackReplacedClosesThePanel() {
        noClearNote()
        open()
        open(sax)
        assertEquals(SAX, current.recording.name)
        assertNotEquals(Tool.Autotune, state.tool)
        assertTrue(state.pitchMaps.isEmpty())
    }

    @Test
    fun aLoneTrackStaysWithItsPanelIfTheNewOneCannotBeRead() {
        noClearNote()
        open()
        engine.unreadable.add(sax.file)
        open(sax)
        assertEquals(GUITAR, current.recording.name)
        assertEquals(Tool.Autotune, state.tool)
        assertEquals(Clarity.None, state.clarity)
    }

    @Test
    fun aRecordingThatIsAlreadyATrackKeepsThePanel() {
        open()
        open(guitar)
        assertEquals(Tool.Autotune, state.tool)
        assertNotNull(autotune)
    }

    // Corrections by hand

    /** The guitar with four notes, tuned, the panel open. Note i is at i * 120_000 + 60_000, played 60.3 to 67. */
    private fun fourNotes() {
        pitch.maps[guitar.file] = pitchMap(midis = listOf(60.3, 62.0, 63.8, 67.0))
        open()
    }

    private fun choose(first: Int, last: Int = first) =
        tracks.select(FrameRange(first * 120_000L + 30_000, last * 120_000L + 90_001))

    private fun fix(note: Int, midi: Int?) = NoteFix(note * 120_000L + 60_000, midi)

    private val fixes: List<NoteFix>? get() = autotune?.fixes

    @Test
    fun theChosenNotesAreMovedAndStayChosen() {
        fourNotes()
        choose(1, 2)
        tracks.moveNotes(2)
        assertEquals(listOf(fix(1, 64), fix(2, 66)), fixes)
        assertEquals(FrameRange(150_000, 330_001), state.selection)
        tracks.moveNotes(-1)
        assertEquals(listOf(fix(1, 63), fix(2, 65)), fixes)
    }

    @Test
    fun theChosenNotesAreLeftAsTheOriginalOrGivenBackToTheAutomaticCorrection() {
        fourNotes()
        choose(0)
        tracks.moveNotes(1)
        choose(1, 2)
        tracks.originalNotes()
        assertEquals(listOf(fix(0, 61), fix(1, null), fix(2, null)), fixes)
        assertEquals(FrameRange(150_000, 330_001), state.selection)
        choose(0, 1)
        tracks.automaticNotes()
        assertEquals(listOf(fix(2, null)), fixes)
        assertEquals(FrameRange(30_000, 210_001), state.selection)
    }

    @Test
    fun eachCommandIsOneStepOfUndoThatChoosesTheNotesAgain() {
        fourNotes()
        val before = mutableListOf<Pair<Autotune?, FrameRange?>>()
        fun step(first: Int, last: Int, command: () -> Unit) {
            choose(first, last)
            before.add(autotune to state.selection)
            command()
            run()
        }
        step(0, 1) { tracks.moveNotes(1) }
        step(0, 1) { tracks.moveNotes(1) }
        step(2, 3) { tracks.originalNotes() }
        step(1, 2) { tracks.automaticNotes() }
        for ((settings, selection) in before.reversed()) {
            tracks.removeSelection()
            undo()
            assertEquals(settings, autotune)
            assertEquals(selection, state.selection)
        }
        assertEquals("the turning on", 1, steps())
    }

    private fun assertNothingChanges() {
        val before = state
        tracks.moveNotes(1)
        tracks.originalNotes()
        tracks.automaticNotes()
        assertEquals(before, state)
    }

    @Test
    fun aCommandThatChangesNothingIsNotAStep() {
        fourNotes()
        export()
        // No note chosen, then a selection without the middle of one.
        assertNothingChanges()
        tracks.select(FrameRange(90_000, 150_000))
        assertNothingChanges()
        choose(0)
        tracks.moveNotes(0)
        tracks.automaticNotes()
        assertEquals("the turning on", 1, steps())
        openAutotune()
        choose(0)
        tracks.originalNotes()
        val original = state
        tracks.originalNotes()
        assertEquals(original, state)
        tracks.moveNotes(9)
        val farthest = state
        tracks.moveNotes(1)
        assertEquals(farthest, state)
        assertEquals("the turning on, original, the move", 3, steps())
    }

    /** A note with a fix, chosen: all three commands would change something. */
    private fun aNoteByHand() {
        fourNotes()
        choose(0)
        tracks.moveNotes(1)
    }

    @Test
    fun withTheSwitchOffTheNotesDoNotChange() {
        aNoteByHand()
        tracks.setAutotune(false, 440f)
        assertNotNull(state.selection)
        assertNothingChanges()
    }

    @Test
    fun withThePanelClosedTheNotesDoNotChange() {
        aNoteByHand()
        tracks.closeAutotune()
        assertNothingChanges()
    }

    @Test
    fun withoutAnAutotuneTheCommandsDoNothing() {
        fourNotes()
        undo()
        choose(0)
        assertNull(autotune)
        assertNothingChanges()
        assertFalse(state.undoable)
    }

    @Test
    fun duringASearchTheCommandsDoNothing() {
        open(guitar)
        tracks.openAutotune(440f)
        assertEquals(0, state.finding)
        assertNothingChanges()
        run()
        assertEquals("the turning on", 1, steps())
    }

    @Test
    fun whileAnEditIsWorkedOutTheNotesDoNotChange() {
        aNoteByHand()
        tracks.apply(EditKind.FadeIn)
        assertNothingChanges()
    }

    @Test
    fun theNotesAreChosenWhereTheyAreInTheEditedSound() {
        fourNotes()
        tracks.select(FrameRange(0, 120_000))
        tracks.apply(EditKind.Cut)
        run()
        // Where note 2 is now; note 1 was there before the cut.
        tracks.select(FrameRange(150_000, 210_001))
        tracks.moveNotes(1)
        assertEquals(listOf(fix(2, 65)), fixes)
    }

    @Test
    fun aCommandWhilePlayingIsHeard() {
        fourNotes()
        choose(0)
        play()
        tracks.moveNotes(3)
        pass(300)
        assertTrue(state.playing)
        assertEquals(2.7f, engine.writes.last().program.parts.single().tuning!!.moves.first().semitones, 1e-5f)
        tracks.originalNotes()
        pass(300)
        assertEquals(0f, engine.writes.last().program.parts.single().tuning!!.moves.first().semitones)
        tracks.automaticNotes()
        pass(300)
        assertEquals(-0.3f, engine.writes.last().program.parts.single().tuning!!.moves.first().semitones, 1e-5f)
    }

    // What is heard and exported

    @Test
    fun whatIsHeardAndExportedIsTunedAndTheFileIsNotChanged() {
        val bytes = guitar.file.readBytes()
        open()
        play()
        val played = engine.writes.last().program
        assertEquals(NoteRules.tuning(autotune, state.pitchMaps[guitar.file]), played.parts.single().tuning)
        assertNotNull(played.parts.single().tuning)
        export()
        assertEquals(played, engine.writes.last().program)
        assertArrayEquals(bytes, guitar.file.readBytes())
    }

    @Test
    fun aChangeWhilePlayingIsHeardFromTheSamePlace() {
        open()
        play()
        player.positionMs = 2_000
        tracks.setStrength(100)
        pass(300)
        assertTrue(state.playing)
        assertEquals(2 * SECOND, tracks.cursor.value)
        assertEquals(2_000L, player.positionMs)
        assertEquals(1f, engine.writes.last().program.parts.single().tuning?.moves?.single()?.flatten)
    }

    @Test
    fun switchedOffTheTrackIsItsRecordingAgain() {
        open()
        tracks.setAutotune(false, 440f)
        play()
        assertEquals(guitar.file, player.file)
        assertTrue(engine.writes.isEmpty())
    }

    @Test
    fun openingWhilePlayingASelectionGoesOnWithTheWholeSound() {
        open()
        tracks.closeAutotune()
        tracks.select(FrameRange(RATE, 3 * RATE))
        play()
        openAutotune()
        pass(300)
        assertTrue(state.playing)
        assertEquals(Long.MAX_VALUE, engine.writes.last().program.end)
    }

    @Test
    fun aTrackAfterTheUndoOfItsRemovalHasItsMap() {
        open(guitar)
        add(sax)
        openAutotune()
        val map = state.pitchMaps.getValue(sax.file)
        tracks.remove(current.id)
        undo()
        assertSame(map, state.pitchMaps[sax.file])
        play()
        assertNotNull(engine.writes.last().program.parts.last().tuning)
    }
}

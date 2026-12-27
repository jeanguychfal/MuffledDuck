package com.muffledduck.app.tracks

import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.audio.AudioNeed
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
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.TakePhase
import java.io.File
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
private const val SECOND = TICKS_PER_SECOND.toLong()

/** The window beside the takes and the list, with fakes. */
@OptIn(ExperimentalCoroutinesApi::class)
class TracksAndTakesTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val engine = FakeTrackEngine()
    private val player = FakeFilePlayer()
    private val recorder = FakeRecorderEngine()
    private val pitch = FakePitchEngine()
    private val scope = TestScope(StandardTestDispatcher())
    private val dispatcher = StandardTestDispatcher(scope.testScheduler)
    private val audio =
        AudioController(FakeTunerEngine(), FakeToneEngine(), scope, autoPoll = false, engineDispatcher = dispatcher)

    private lateinit var folder: File
    private lateinit var preview: File
    private lateinit var record: RecordController
    private lateinit var tracks: TracksController
    private lateinit var guitar: Recording
    private lateinit var sax: Recording

    private val state: TracksState get() = tracks.state.value

    @Before
    fun setUp() {
        folder = temporary.newFolder("recordings")
        preview = File(temporary.newFolder("cache"), "preview.wav")
        for (name in listOf(GUITAR, SAX)) {
            FakeRecorderEngine.writeWav(File(folder, "$name.wav"), 10_000)
        }
        preview.writeText("left by the last run")
        record = createRecordController(
            audio, recorder, folder, FakeCallMonitor(), player, FakeRecordingSharer(), scope, dispatcher,
            postToMain = { it() }, previewFile = preview, importDispatcher = dispatcher, trackEngine = engine,
            pitchEngine = pitch,
        )
        tracks = record.tracks
        player.durationMs = 20_000
        audio.setForeground(true)
        audio.setMicPermission(true)
        audio.setNeeds(setOf(AudioNeed.InputLevel))
        record.start()
        run()
        guitar = recording(GUITAR)
        sax = recording(SAX)
    }

    private fun run() = scope.runCurrent()

    private fun recording(name: String): Recording = record.recordings.value!!.single { it.name == name }

    private fun names(): List<String> = record.recordings.value!!.map { it.name }

    /** A track with one edit and a selection. */
    private fun openWithAnEdit() {
        tracks.open(guitar)
        run()
        tracks.select(FrameRange(48_000, 3 * 48_000))
        tracks.apply(EditKind.FadeIn)
        run()
        tracks.show(FrameRange(0, 5 * SECOND))
    }

    private fun play() {
        tracks.play()
        run()
    }

    /** From Starting to Recording, with 1 s of sound. */
    private fun hear() {
        scope.advanceTimeBy(500)
        run()
        recorder.hear(1000)
        record.pollOnce(0)
        run()
        assertEquals(TakePhase.Recording, record.state.value.phase)
    }

    private fun stopTake() {
        record.stop()
        run()
        assertEquals(TakePhase.Idle, record.state.value.phase)
    }

    @Test
    fun theStartDeletesThePreviewLeftByTheLastRun() {
        assertFalse(preview.exists())
    }

    @Test
    fun aTakeKeepsEverythingAsItWasAndNoCommandWorks() {
        openWithAnEdit()
        play()
        player.positionMs = 2_000
        record.record()
        assertTrue(state.blocked)
        assertFalse(state.playing)
        assertFalse(player.playing)
        val cursor = tracks.cursor.value
        assertEquals("2 s into the selection", 3 * SECOND, cursor)
        val before = state
        fun commands() {
            tracks.open(sax)
            tracks.openPicker()
            tracks.leave()
            tracks.remove(state.currentId!!)
            tracks.moveTo(state.currentId!!, SECOND)
            tracks.setMuted(state.currentId!!, true)
            tracks.select(FrameRange(0, 48_000))
            tracks.tap(SECOND)
            tracks.apply(EditKind.FadeOut)
            tracks.undo()
            tracks.play()
            tracks.export("Mix", false)
        }
        commands()
        hear()
        commands()
        record.stop()
        assertTrue(state.blocked)
        run()
        assertFalse(state.blocked)
        assertEquals(before.copy(blocked = false), state)
        assertEquals(cursor, tracks.cursor.value)
        assertEquals(3, names().size)
    }

    @Test
    fun recordClosesTheQuestionAndForgetsWhatWasAskedFor() {
        openWithAnEdit()
        tracks.open(sax)
        record.record()
        assertNull(state.question)
        hear()
        stopTake()
        tracks.answer(Answer.Close)
        run()
        assertEquals(listOf(GUITAR), state.tracks.map { it.recording.name })
    }

    @Test
    fun anOpeningAnEditAndAnUndoAskedForBeforeATakeAreKept() {
        tracks.open(guitar)
        record.record()
        run()
        assertEquals(1, state.tracks.size)
        assertTrue(state.blocked)
        hear()
        stopTake()
        tracks.select(FrameRange(0, 48_000))
        tracks.apply(EditKind.FadeIn)
        record.record()
        run()
        assertEquals(1, state.tracks.single().edits.size)
        hear()
        stopTake()
        tracks.undo()
        record.record()
        run()
        assertTrue(state.tracks.single().edits.isEmpty())
    }

    @Test
    fun aTakeDuringAPreparationStartsAfterOneStep() {
        openWithAnEdit()
        engine.steps = 100
        engine.onStep = { taken ->
            if (taken == 0) {
                record.record()
            }
        }
        play()
        assertEquals(1, engine.stepsTaken)
        assertFalse(state.playing)
        assertFalse(preview.exists())
        hear()
        assertEquals(1, recorder.starts)
    }

    @Test
    fun aTakeDuringASearchForNotesLeavesTheTrackUnchanged() {
        openWithAnEdit()
        val before = state.current
        pitch.steps = 100
        pitch.onStep = { taken ->
            if (taken == 0) {
                record.record()
            }
        }
        tracks.openAutotune(440f)
        run()
        assertEquals(1, pitch.stepsTaken)
        assertEquals(1, pitch.closes)
        assertNull(state.finding)
        hear()
        stopTake()
        assertEquals(before, state.current)
        assertEquals(Tool.Autotune, state.tool)
    }

    @Test
    fun aTakeDuringAnExportGivesBoth() {
        openWithAnEdit()
        engine.steps = 5
        tracks.export("Mix", false)
        record.record()
        run()
        assertEquals("Mix", state.exportedAs)
        assertEquals(5, engine.stepsTaken)
        hear()
        stopTake()
        assertEquals(4, names().size)
    }

    @Test
    fun aTakeThatDoesNotStartOrThatLeavingTheAppEndsGivesTheWindowBack() {
        openWithAnEdit()
        recorder.startSucceeds = false
        record.record()
        run()
        assertFalse(state.blocked)
        recorder.startSucceeds = true
        record.record()
        hear()
        record.setForeground(false)
        run()
        assertFalse(state.blocked)
    }

    @Test
    fun leavingTheAppPausesAndAnExportGoesOn() {
        openWithAnEdit()
        play()
        record.setForeground(false)
        assertFalse(state.playing)
        assertFalse(player.playing)
        record.setForeground(true)
        run()
        assertFalse("never by itself", state.playing)
        tracks.export("Mix", false)
        record.setForeground(false)
        run()
        assertEquals("Mix", state.exportedAs)
    }

    @Test
    fun whatTheListPlaysIsLeftByTheWindow() {
        openWithAnEdit()
        play()
        record.playback.play(sax)
        run()
        assertFalse(state.playing)
        tracks.export("Mix", false)
        run()
        tracks.leave()
        tracks.answer(Answer.Close)
        run()
        assertTrue(player.playing)
        assertEquals(sax.file, player.file)
    }

    // RecordController.edit and canEdit, the doors of the Record tab into the window.

    @Test
    fun editOpensARecordingInTheWindow() {
        assertTrue(record.canEdit())
        record.edit(guitar)
        run()
        assertEquals(listOf(GUITAR), state.tracks.map { it.recording.name })
    }

    @Test
    fun nothingCanBeEditedFromTheTapOnRecordUntilTheTakeIsSaved() {
        record.record()
        assertFalse(record.canEdit())
        record.edit(guitar)
        run()
        assertTrue(state.tracks.isEmpty())
        hear()
        assertFalse(record.canEdit())
        stopTake()
        assertTrue(record.canEdit())
    }

    @Test
    fun nothingCanBeEditedWhileASoundIsOpenedAnEditWorkedOutOrTheTracksExported() {
        tracks.open(guitar)
        assertFalse("opening", record.canEdit())
        run()
        assertTrue(record.canEdit())
        tracks.select(FrameRange(48_000, 3 * 48_000))
        tracks.apply(EditKind.FadeIn)
        assertFalse("an edit", record.canEdit())
        run()
        tracks.export("Mix", false)
        assertFalse("an export", record.canEdit())
        record.edit(sax)
        assertNull(state.question)
        run()
        assertTrue(record.canEdit())
        assertEquals(1, state.tracks.size)
    }

    @Test
    fun nothingCanBeEditedWhileTheNotesAreSearched() {
        tracks.open(guitar)
        run()
        tracks.openAutotune(440f)
        assertFalse(record.canEdit())
        record.edit(sax)
        assertNull(state.question)
        run()
        assertTrue(record.canEdit())
    }

    @Test
    fun aTrackKeepsItsFileUntilTheWindowIsClosed() {
        tracks.open(guitar)
        run()
        record.rename(guitar, "other")
        record.delete(guitar)
        run()
        assertTrue(guitar.file.exists())
        tracks.leave()
        record.delete(guitar)
        run()
        assertFalse(guitar.file.exists())
    }
}

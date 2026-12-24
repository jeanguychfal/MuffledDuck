package com.muffledduck.app.edit

import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.audio.AudioNeed
import com.muffledduck.app.createRecordController
import com.muffledduck.app.fakes.FakeCallMonitor
import com.muffledduck.app.fakes.FakeEditEngine
import com.muffledduck.app.fakes.FakeFilePlayer
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.fakes.FakeToneEngine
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val SECOND = 48_000L
private const val NAME = "guitar_E2"
private const val OTHER = "sax solo"

/**
 * The editor beside the takes and the list, and "Edit" on a recording (ADR 0010), with fakes. The audio-control thread
 * is a test dispatcher: what is asked of it happens at [run].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EditorAndTakesTest {
    /** A folder whose free space the test sets. */
    private class Folder(path: String) : File(path) {
        var usableBytes = 1_000_000_000L
        override fun getUsableSpace(): Long = usableBytes
    }

    @get:Rule
    val temporary = TemporaryFolder()

    private val engine = FakeEditEngine()
    private val player = FakeFilePlayer()
    private val tuner = FakeTunerEngine()
    private val recorder = FakeRecorderEngine()
    private val calls = FakeCallMonitor()
    private val scope = TestScope(StandardTestDispatcher())
    private val dispatcher = StandardTestDispatcher(scope.testScheduler)
    private val audio = AudioController(tuner, FakeToneEngine(), scope, autoPoll = false, engineDispatcher = dispatcher)

    /** Outcomes posted to the main thread wait here while [holdPosts] is set. */
    private val posted = mutableListOf<() -> Unit>()
    private var holdPosts = false

    private lateinit var folder: Folder
    private lateinit var preview: File
    private lateinit var record: RecordController
    private lateinit var editor: EditController
    private lateinit var original: Recording
    private lateinit var other: Recording

    private val state: EditState get() = checkNotNull(editor.state.value) { "the editor is closed" }

    @Before
    fun setUp() {
        folder = Folder(temporary.newFolder("recordings").path)
        preview = File(temporary.newFolder("cache"), "preview.wav")
        for ((name, ageSeconds) in listOf(NAME to 0, OTHER to 100)) {
            val file = File(folder, "$name.wav")
            FakeRecorderEngine.writeWav(file, 10_000)
            assertTrue(file.setLastModified(1_700_000_000_000L - ageSeconds * 1000L))
        }
        record = createRecordController(
            audio, recorder, folder, calls, player, FakeRecordingSharer(), scope, dispatcher,
            postToMain = { work -> if (holdPosts) posted.add(work) else work() }, editEngine = engine,
            previewFile = preview,
        )
        editor = record.editor
        player.durationMs = 10_000
        audio.setForeground(true)
        audio.setMicPermission(true)
        audio.setNeeds(setOf(AudioNeed.InputLevel))
        record.start()
        run()
        original = recording(NAME)
        other = recording(OTHER)
    }

    private fun run() = scope.runCurrent()

    private fun recording(name: String): Recording = record.recordings.value!!.single { it.name == name }

    private fun names(): List<String> = record.recordings.value!!.map { it.name }

    private fun open() {
        editor.open(original)
        run()
        assertEquals(EditPhase.Ready, state.phase)
    }

    private fun seconds(from: Long, to: Long) = FrameRange(from * SECOND, to * SECOND)

    private fun select(from: Long, to: Long) {
        editor.select(seconds(from, to))
        run()
    }

    private fun apply(kind: EditKind, from: Long, to: Long) {
        select(from, to)
        editor.apply(kind)
        run()
    }

    private fun play() {
        editor.play()
        run()
    }

    private fun playInList(recording: Recording) {
        record.playback.play(recording)
        run()
        assertTrue(player.playing)
    }

    private fun assertListPlays(recording: Recording) {
        assertTrue(player.playing)
        assertEquals(recording.file, player.file)
        assertEquals(recording.file, record.playback.state.value.recording?.file)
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

    private fun startTake() {
        record.record()
        hear()
    }

    private fun stopTake() {
        record.stop()
        run()
        assertEquals(TakePhase.Idle, record.state.value.phase)
    }

    /** An open sound with one edit, a selection and a zoom. */
    private fun openWithAnEdit() {
        open()
        apply(EditKind.FadeIn, 1, 3)
        editor.show(seconds(0, 5))
    }

    /** Every command of the screen but those of the question. */
    private fun commands() {
        editor.tap(8 * SECOND)
        editor.select(seconds(5, 6))
        editor.removeSelection()
        editor.show(seconds(2, 4))
        editor.play()
        editor.apply(EditKind.Trim)
        editor.apply(EditKind.Cut)
        editor.apply(EditKind.FadeOut)
        editor.undo()
        editor.save()
        editor.open(other)
    }

    // A take while the editor is open

    @Test
    fun aTakeWithUnsavedEditsKeepsThemAsTheyWere() {
        openWithAnEdit()
        val before = state
        startTake()
        stopTake()
        assertEquals(before, state)
        assertEquals(3, names().size)
        editor.undo()
        run()
        assertEquals(0, state.edits)
    }

    @Test
    fun noCommandWorksFromTheTapOnRecordUntilTheTakeIsSaved() {
        openWithAnEdit()
        val before = state
        val writes = engine.writes.size
        fun tryAll() {
            val shown = state
            commands()
            editor.leave()
            editor.discard()
            run()
            assertEquals(shown, state)
            assertTrue(state.blocked)
            assertEquals(listOf(false, false, false, false, false),
                with(state) { listOf(canTrim, canCut, canFade, canUndo, canSave) })
        }
        record.record()
        tryAll()
        hear()
        tryAll()
        record.stop()
        assertEquals(TakePhase.Saving, record.state.value.phase)
        commands()
        editor.leave()
        assertEquals(before.copy(blocked = true), state)
        run()
        assertEquals(before, state)
        assertEquals("nothing was written", writes, engine.writes.size)
        assertEquals(1, engine.applied.size)
    }

    @Test
    fun aSoundWithoutEditsIsNotLeftDuringATake() {
        open()
        startTake()
        editor.leave()
        assertNotNull(editor.state.value)
        editor.open(other)
        assertEquals(original.file, editor.recording.value?.file)
        stopTake()
        editor.leave()
        assertNull(editor.state.value)
    }

    @Test
    fun recordPausesTheEditorAndTheTakeHasTheMicrophone() {
        open()
        play()
        player.positionMs = 2000
        record.record()
        assertFalse(state.playing)
        assertFalse(player.playing)
        assertEquals(2 * SECOND, state.cursor)
        run()
        assertTrue("the hold of the take", tuner.running)
        assertEquals("not before the speaker is quiet", 0, recorder.starts)
        hear()
        assertTrue(tuner.running)
    }

    @Test
    fun recordCancelsAPlaybackBeingPrepared() {
        open()
        select(2, 4)
        editor.play()
        record.record()
        assertFalse(state.playing)
        hear()
        assertFalse(state.playing)
        assertFalse(player.playing)
        assertEquals(0, player.opens)
    }

    @Test
    fun recordClosesTheQuestionAndForgetsWhatWasAskedFor() {
        openWithAnEdit()
        editor.open(other)
        assertTrue(state.askingToDiscard)
        record.record()
        assertFalse(state.askingToDiscard)
        hear()
        stopTake()
        assertFalse(state.askingToDiscard)
        editor.discard()
        run()
        assertNull(editor.state.value)
    }

    @Test
    fun aSoundStillOpeningAtTheTapIsBlockedOnceItIsThere() {
        holdPosts = true
        editor.open(original)
        run()
        holdPosts = false
        startTake()
        posted.removeAt(0).invoke()
        assertEquals(EditPhase.Ready, state.phase)
        assertTrue(state.blocked)
        stopTake()
        assertFalse(state.blocked)
    }

    @Test
    fun anEditOrAnUndoThatEndsDuringTheTakeIsApplied() {
        open()
        select(1, 2)
        for ((change, edits) in listOf({ editor.apply(EditKind.Cut) } to 1, { editor.undo() } to 0)) {
            holdPosts = true
            change()
            record.record()
            run()
            holdPosts = false
            hear()
            assertTrue(state.busy)
            posted.removeAt(0).invoke()
            assertFalse(state.busy)
            assertEquals(edits, state.edits)
            assertTrue(state.blocked)
            stopTake()
            assertFalse(state.blocked)
        }
    }

    @Test
    fun recordDuringASaveGivesBothRecordings() {
        openWithAnEdit()
        var finishedSaving = false
        recorder.onStartTake = { finishedSaving = File(folder, "$NAME edited.wav").exists() }
        editor.save()
        record.record()
        assertEquals(TakePhase.Starting, record.state.value.phase)
        hear()
        assertTrue("the save comes first", finishedSaving)
        assertNull("saved during the take", editor.state.value)
        assertTrue("the take keeps the microphone", tuner.running)
        editor.open(original)
        assertNull("still blocked, with nothing open", editor.state.value)
        stopTake()
        assertEquals(4, names().size)
        assertTrue("$NAME edited" in names())
        open()
        assertFalse(state.blocked)
    }

    @Test
    fun aSaveThatFailsDuringTheTakeKeepsTheEdits() {
        openWithAnEdit()
        engine.writeSucceeds = false
        editor.save()
        record.record()
        hear()
        assertEquals(EditProblem.NotSaved, state.problem)
        assertEquals(1, state.edits)
        assertTrue(state.blocked)
        stopTake()
        assertTrue(state.canSave)
    }

    @Test
    fun aTakeThatDoesNotStartGivesTheEditorBack() {
        openWithAnEdit()
        val before = state
        val refusals = listOf<Pair<String, (Boolean) -> Unit>>(
            "a call" to { calls.active = it },
            "no free space" to { folder.usableBytes = if (it) 0 else 1_000_000_000L },
            "the engine" to { recorder.startSucceeds = !it },
        )
        for ((case, refuse) in refusals) {
            refuse(true)
            record.record()
            assertTrue(case, state.blocked)
            run()
            assertEquals(case, TakePhase.Idle, record.state.value.phase)
            assertEquals(case, before, state)
            refuse(false)
        }
        assertEquals(0, recorder.starts)
        editor.undo()
        run()
        assertEquals(0, state.edits)
    }

    @Test
    fun aTakeEndedByLeavingTheAppGivesTheEditorBack() {
        openWithAnEdit()
        val before = state
        for (heard in listOf(true, false)) {
            record.record()
            if (heard) {
                hear()
            }
            record.setForeground(false)
            run()
            assertEquals(TakePhase.Idle, record.state.value.phase)
            assertEquals(before, state)
        }
        editor.undo()
        run()
        assertEquals(0, state.edits)
    }

    // The list beside the editor

    @Test
    fun playingInTheListChangesNothingInTheEditor() {
        openWithAnEdit()
        val before = state
        playInList(other)
        player.positionMs = 2000
        scope.advanceTimeBy(500)
        run()
        record.playback.pause()
        playInList(original)
        record.playback.close()
        run()
        assertEquals(before, state)
        editor.undo()
        run()
        assertEquals(0, state.edits)
    }

    @Test
    fun leavingTheEditorLeavesWhatTheListPlays() {
        for (playedByTheEditor in listOf(false, true)) {
            open()
            if (playedByTheEditor) {
                play()
                editor.pause()
            }
            playInList(other)
            editor.leave()
            run()
            assertNull(editor.state.value)
            assertListPlays(other)
            record.playback.close()
        }
    }

    @Test
    fun leavingTheEditorClosesWhatItPlayed() {
        for (part in listOf(null, seconds(2, 4))) {
            for (focus in listOf(true, false)) {
                open()
                part?.let { editor.select(it) }
                player.focusGranted = focus
                play()
                assertEquals(!focus, state.problem == EditProblem.CannotPlay)
                editor.pause()
                assertNotNull(record.playback.state.value.recording)
                editor.leave()
                run()
                assertNull(record.playback.state.value.recording)
                player.focusGranted = true
            }
        }
    }

    @Test
    fun aSaveLeavesWhatTheListPlays() {
        openWithAnEdit()
        playInList(other)
        editor.save()
        assertListPlays(other)
        run()
        assertNull(editor.state.value)
        assertListPlays(other)
    }

    @Test
    fun aSaveThatEndsDoesNotStopTheRecordingItselfPlayedInTheList() {
        open()
        play()
        editor.pause()
        apply(EditKind.FadeIn, 1, 3)
        editor.save()
        playInList(original)
        run()
        assertNull(editor.state.value)
        assertListPlays(original)
    }

    @Test
    fun playAfterTheListWritesThePreviewAgain() {
        open()
        select(2, 4)
        play()
        editor.pause()
        playInList(other)
        play()
        assertEquals(2, engine.writes.size)
        assertEquals(preview, player.file)
        assertTrue(player.playing)
    }

    // Rename and delete

    @Test
    fun theOpenRecordingIsNeitherRenamedNorDeleted() {
        open()
        record.rename(original, "new")
        record.delete(original)
        run()
        assertTrue(original.file.exists())
        record.rename(other, "new")
        run()
        assertTrue("new" in names())
        editor.leave()
        record.delete(original)
        run()
        assertFalse(original.file.exists())
    }

    // Edit on a recording

    @Test
    fun editOpensARecordingWhenNothingIsOpen() {
        assertTrue(record.canEdit())
        record.edit(original)
        run()
        assertEquals(EditPhase.Ready, state.phase)
        assertEquals(original.file, editor.recording.value?.file)
    }

    @Test
    fun editOfTheOpenRecordingChangesNothing() {
        openWithAnEdit()
        editor.tap(2 * SECOND)
        val before = state
        record.edit(recording(NAME))
        run()
        assertEquals(before, state)
        assertEquals(1, engine.opened.size)
        assertEquals(0, engine.closes)
        editor.undo()
        run()
        assertEquals(0, state.edits)
    }

    @Test
    fun editOfAnotherReplacesASoundWithoutEdits() {
        for (undone in listOf(false, true)) {
            open()
            if (undone) {
                apply(EditKind.Cut, 1, 2)
                editor.undo()
                run()
            }
            select(2, 4)
            record.edit(other)
            assertEquals(OTHER, state.name)
            assertEquals(other.file, editor.recording.value?.file)
            assertFalse(state.askingToDiscard)
            run()
            assertEquals(EditPhase.Ready, state.phase)
            assertNull(state.selection)
            assertEquals(other.file, engine.opened.last())
            editor.leave()
        }
    }

    @Test
    fun editOfAnotherAsksBeforeTheEditsAreLostAndDiscardOpensIt() {
        openWithAnEdit()
        record.edit(other)
        assertTrue(state.askingToDiscard)
        assertEquals("the question names the open sound", NAME, state.name)
        // Another tab and back.
        record.setTabVisible(true)
        record.setTabVisible(false)
        assertTrue(state.askingToDiscard)
        editor.discard()
        run()
        assertEquals(OTHER, state.name)
        assertEquals(EditPhase.Ready, state.phase)
        assertEquals(0, state.edits)
        assertFalse(state.askingToDiscard)
        assertEquals(1, engine.closes)
        // What was asked for is asked for once.
        editor.discard()
        run()
        assertNull(editor.state.value)
    }

    @Test
    fun cancelForgetsWhatWasAskedFor() {
        openWithAnEdit()
        val before = state
        record.edit(other)
        editor.cancelLeaving()
        assertEquals(before, state)
        editor.discard()
        run()
        assertNull(editor.state.value)
        assertEquals(1, engine.opened.size)
    }

    @Test
    fun leavingForgetsWhatWasAskedFor() {
        openWithAnEdit()
        record.edit(other)
        editor.leave()
        assertTrue(state.askingToDiscard)
        editor.discard()
        run()
        assertNull(editor.state.value)
    }

    @Test
    fun editOfAnotherAsksWhileTheFirstEditIsWorkedOut() {
        open()
        select(1, 2)
        editor.apply(EditKind.FadeIn)
        record.edit(other)
        assertTrue(state.askingToDiscard)
        assertEquals(NAME, state.name)
        // Its outcome arrives after the other one is open, and does not show in it.
        holdPosts = true
        run()
        holdPosts = false
        editor.discard()
        posted.removeAt(0).invoke()
        run()
        assertEquals(OTHER, state.name)
        assertEquals(EditPhase.Ready, state.phase)
        assertEquals(0, state.edits)
        assertNull(state.selection)
    }

    @Test
    fun nothingCanBeEditedFromTheTapOnRecordUntilTheTakeIsSaved() {
        record.record()
        assertFalse(record.canEdit())
        record.edit(original)
        hear()
        assertFalse(record.canEdit())
        record.stop()
        assertFalse(record.canEdit())
        record.edit(original)
        assertNull(editor.state.value)
        run()
        assertTrue(record.canEdit())
    }

    @Test
    fun nothingCanBeOpenedDuringASave() {
        openWithAnEdit()
        editor.save()
        assertFalse(record.canEdit())
        record.edit(other)
        // As the end of an import does.
        editor.open(other)
        assertFalse(state.askingToDiscard)
        assertEquals(NAME, state.name)
        run()
        assertNull(editor.state.value)
        assertTrue(record.canEdit())
    }

    @Test
    fun aFailedSaveAllowsEditAgain() {
        openWithAnEdit()
        engine.writeSucceeds = false
        editor.save()
        run()
        assertTrue(record.canEdit())
        record.edit(other)
        assertTrue(state.askingToDiscard)
    }
}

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
import com.muffledduck.app.record.FilePlayer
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

/**
 * The editor as the app wires it, with fakes. The audio-control thread is a test dispatcher: what is asked of it
 * happens at [run]. The recording opened is 10 s long, at 48 kHz.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EditControllerTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val engine = FakeEditEngine()
    private val fake = FakeFilePlayer()

    /** The fake, with the length of each file it opens. */
    private val player = object : FilePlayer by fake {
        override var positionMs: Long
            get() = fake.positionMs
            set(value) {
                fake.positionMs = value
            }
        override val durationMs: Long get() = fake.durationMs

        override fun open(file: File, onStopped: (failed: Boolean) -> Unit): Boolean {
            fake.durationMs = file.readText().toLong()
            return fake.open(file, onStopped)
        }
    }
    private val tuner = FakeTunerEngine()
    private val recorder = FakeRecorderEngine()
    private val lines = mutableListOf<String>()
    private val scope = TestScope(StandardTestDispatcher())
    private val dispatcher = StandardTestDispatcher(scope.testScheduler)
    private val audio = AudioController(tuner, FakeToneEngine(), scope, autoPoll = false, engineDispatcher = dispatcher)

    /** Outcomes posted to the main thread wait here while [holdPosts] is set. */
    private val posted = mutableListOf<() -> Unit>()
    private var holdPosts = false

    private lateinit var folder: File
    private lateinit var preview: File
    private lateinit var record: RecordController
    private lateinit var editor: EditController
    private lateinit var original: Recording

    private val state: EditState get() = checkNotNull(editor.state.value) { "the editor is closed" }

    @Before
    fun setUp() {
        folder = temporary.newFolder("recordings")
        preview = File(temporary.newFolder("cache"), "preview.wav")
        preview.writeText("left by the last start")
        val file = File(folder, "$NAME.wav")
        FakeRecorderEngine.writeWav(file, 10_000)
        assertTrue(file.setLastModified(1_700_000_000_000L))
        record = createRecordController(
            audio, recorder, folder, FakeCallMonitor(), player, FakeRecordingSharer(), scope, dispatcher,
            postToMain = { work -> if (holdPosts) posted.add(work) else work() }, log = lines::add, editEngine = engine, previewFile = preview,
        )
        editor = record.editor
        audio.setForeground(true)
        audio.setMicPermission(true)
        audio.setNeeds(setOf(AudioNeed.InputLevel))
        record.start()
        run()
        original = record.recordings.value!!.single()
    }

    private fun run() = scope.runCurrent()

    private fun advance(ms: Long) {
        scope.advanceTimeBy(ms)
        run()
    }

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

    private fun tap(second: Long) {
        editor.tap(second * SECOND)
        run()
    }

    private fun buttons() = with(state) { listOf(canTrim, canCut, canFade, canUndo, canSave) }

    private fun files(): List<String> = folder.list().orEmpty().sorted()

    // Opening and leaving

    @Test
    fun aRecordingOpensWithTheWholeWaveform() {
        assertNull(editor.state.value)
        assertNull(editor.recording.value)
        editor.open(original)
        assertEquals(EditPhase.Opening, state.phase)
        assertEquals(NAME, state.name)
        assertEquals(original, editor.recording.value)
        run()
        assertEquals(EditPhase.Ready, state.phase)
        assertEquals(10 * SECOND, state.numFrames)
        assertEquals(seconds(0, 10), state.view)
        assertEquals(0, state.cursor)
        assertNull(state.selection)
        assertEquals(2f, state.scale)
        assertEquals(List(5) { false }, buttons())
    }

    @Test
    fun aQuietTakeIsMagnified20TimesAtMostAndSilenceToo() {
        engine.loudest = 0.001f
        open()
        assertEquals(20f, state.scale)
        editor.leave()
        engine.loudest = 0f
        open()
        assertEquals(20f, state.scale)
    }

    @Test
    fun theScaleStaysAfterAnEdit() {
        open()
        engine.loudest = 0.1f
        apply(EditKind.Cut, 1, 2)
        assertEquals(2f, state.scale)
        assertEquals(0.1f, state.peaks.first())
    }

    @Test
    fun openingLeavesThePlaybackOfTheList() {
        record.playback.play(original)
        run()
        editor.open(original)
        run()
        assertTrue(fake.playing)
        assertEquals(original.file, record.playback.state.value.recording?.file)
    }

    @Test
    fun whatCannotBeOpenedSaysSoAndOnlyLetsLeave() {
        for (broken in listOf({ engine.canOpen = false }, { engine.canRead = false })) {
            engine.canOpen = true
            engine.canRead = true
            broken()
            editor.open(original)
            run()
            assertEquals(EditPhase.Unavailable, state.phase)
            assertEquals(List(5) { false }, buttons())
            play()
            assertFalse(state.playing)
            editor.leave()
            run()
            assertNull(editor.state.value)
        }
        assertEquals(1, engine.closes)
        assertTrue(lines.any { "cannot be opened" in it })
    }

    @Test
    fun nothingOpensDuringATake() {
        record.record()
        advance(600)
        editor.open(original)
        assertNull(editor.state.value)
    }

    @Test
    fun aTakeStartsWhileTheEditorIsOpen() {
        open()
        record.record()
        run()
        assertEquals(TakePhase.Starting, record.state.value.phase)
        assertEquals(1, recorder.starts)
        assertTrue(state.blocked)
    }

    @Test
    fun leavingWithoutEditsIsAtOnce() {
        open()
        select(1, 2)
        editor.leave()
        run()
        assertNull(editor.state.value)
        assertNull(editor.recording.value)
        assertEquals(1, engine.closes)
        assertFalse(preview.exists())
    }

    @Test
    fun leavingWithAllEditsUndoneIsAtOnce() {
        open()
        apply(EditKind.Cut, 1, 2)
        editor.undo()
        run()
        editor.leave()
        assertNull(editor.state.value)
    }

    @Test
    fun leavingWithEditsAsksFirst() {
        open()
        apply(EditKind.Cut, 1, 2)
        val before = state
        editor.leave()
        assertTrue(state.askingToDiscard)
        editor.cancelLeaving()
        assertEquals(before, state)
        editor.leave()
        editor.discard()
        run()
        assertNull(editor.state.value)
        assertEquals(listOf("$NAME.wav"), files())
        assertEquals(1, engine.closes)
    }

    @Test
    fun whileSavingLeavingDoesNothing() {
        open()
        apply(EditKind.Cut, 1, 2)
        editor.save()
        editor.leave()
        editor.discard()
        assertEquals(EditPhase.Saving, state.phase)
        assertFalse(state.askingToDiscard)
        run()
        assertNull(editor.state.value)
    }

    @Test
    fun whatArrivesAfterTheEditorIsClosedIsIgnored() {
        editor.open(original)
        editor.leave()
        run()
        assertNull(editor.state.value)
        assertEquals("the session opened late is closed", 1, engine.closes)

        open()
        select(1, 2)
        editor.apply(EditKind.Trim)
        editor.leave()
        editor.discard()
        run()
        assertNull(editor.state.value)

        open()
        select(1, 2)
        editor.play()
        editor.leave()
        run()
        assertNull(editor.state.value)
        assertFalse(fake.playing)
        assertNull(record.playback.state.value.recording)
        assertFalse(preview.exists())
    }

    /** Opens, lets the engine finish while the main thread is busy, then closes and opens again. */
    private fun openAgainBeforeTheFirstOutcomeArrives() {
        holdPosts = true
        editor.open(original)
        run()
        editor.leave()
        engine.canOpen = true
        editor.open(original)
        holdPosts = false
        posted.removeAt(0).invoke()
    }

    @Test
    fun anOpeningThatSucceededTooLateDoesNotShowInTheNext() {
        openAgainBeforeTheFirstOutcomeArrives()
        assertEquals(EditPhase.Opening, state.phase)
        run()
        assertEquals(EditPhase.Ready, state.phase)
    }

    @Test
    fun anOpeningThatFailedTooLateDoesNotShowInTheNext() {
        engine.canOpen = false
        openAgainBeforeTheFirstOutcomeArrives()
        assertEquals(EditPhase.Opening, state.phase)
        run()
        assertEquals(EditPhase.Ready, state.phase)
    }

    @Test
    fun anEditThatEndsTooLateDoesNotShowInTheNext() {
        open()
        select(1, 2)
        editor.apply(EditKind.FadeIn)
        editor.leave()
        editor.discard()
        editor.open(original)
        run()
        assertNull(state.selection)
        assertEquals(0, state.edits)
    }

    @Test
    fun leavingWhileAnEditIsWorkedOutAsksFirst() {
        open()
        select(1, 2)
        editor.apply(EditKind.FadeIn)
        editor.leave()
        assertTrue(state.askingToDiscard)
        run()
        assertTrue("still asked once the edit is there", state.askingToDiscard)
        assertEquals(1, state.edits)
    }

    @Test
    fun thePreviewIsDeletedWhenTheAppStarts() {
        // record.start() ran in setUp.
        assertFalse(preview.exists())
    }

    // Selecting and the view

    @Test
    fun aSelectionPutsTheCursorAtItsStart() {
        open()
        tap(7)
        assertEquals(7 * SECOND, state.cursor)
        select(2, 3)
        assertEquals(seconds(2, 3), state.selection)
        assertEquals(2 * SECOND, state.cursor)
    }

    @Test
    fun aTapInsideMovesTheCursorAndATapOutsideAlsoRemovesTheSelection() {
        open()
        select(2, 4)
        tap(3)
        assertEquals(seconds(2, 4), state.selection)
        assertEquals(3 * SECOND, state.cursor)
        tap(8)
        assertNull(state.selection)
        assertEquals(8 * SECOND, state.cursor)
        tap(99)
        assertEquals(10 * SECOND, state.cursor)
    }

    @Test
    fun aSelectionOutsideTheRulesIsIgnored() {
        open()
        editor.select(FrameRange(0, state.minFrames - 1))
        editor.select(FrameRange(-1, SECOND))
        editor.select(FrameRange(0, 10 * SECOND + 1))
        assertNull(state.selection)
    }

    @Test
    fun theSelectionCanBeRemoved() {
        open()
        select(2, 4)
        editor.removeSelection()
        assertNull(state.selection)
        assertEquals(2 * SECOND, state.cursor)
    }

    @Test
    fun theShownViewStaysWithinTheRecording() {
        open()
        editor.show(seconds(2, 5))
        assertEquals(seconds(2, 5), state.view)
        editor.show(seconds(9, 12))
        assertEquals(seconds(7, 10), state.view)
        editor.show(FrameRange(SECOND, SECOND + 10))
        assertEquals(seconds(1, 2), state.view)
    }

    // The buttons and the edits

    @Test
    fun theButtonsFollowTheSelectionAndTheHistory() {
        open()
        select(0, 10)
        assertEquals("everything selected", listOf(false, false, true, false, false), buttons())
        select(1, 2)
        assertEquals(listOf(true, true, true, false, false), buttons())
        editor.select(FrameRange(0, 10 * SECOND - state.minFrames + 1))
        assertEquals("too little would remain", listOf(true, false, true, false, false), buttons())
        editor.select(FrameRange(0, 10 * SECOND - state.minFrames))
        assertEquals(listOf(true, true, true, false, false), buttons())
        editor.apply(EditKind.FadeIn)
        run()
        assertEquals(listOf(true, true, true, true, true), buttons())
    }

    @Test
    fun aDisabledEditDoesNothing() {
        open()
        editor.apply(EditKind.FadeIn)
        select(0, 10)
        editor.apply(EditKind.Trim)
        editor.apply(EditKind.Cut)
        editor.undo()
        editor.save()
        run()
        assertTrue(engine.applied.isEmpty())
        assertEquals(EditPhase.Ready, state.phase)
    }

    @Test
    fun whileAnEditIsWorkedOutNothingElseHappens() {
        open()
        select(1, 2)
        editor.apply(EditKind.Cut)
        assertTrue(state.busy)
        assertEquals(List(5) { false }, buttons())
        val before = state
        editor.tap(5 * SECOND)
        editor.select(seconds(3, 4))
        editor.removeSelection()
        editor.show(seconds(0, 2))
        editor.play()
        editor.apply(EditKind.Trim)
        assertEquals(before, state)
        run()
        assertFalse(state.busy)
        assertEquals(1, engine.applied.size)
    }

    @Test
    fun trimKeepsTheSelectionAndShowsTheWholeRecording() {
        open()
        editor.show(seconds(1, 5))
        apply(EditKind.Trim, 2, 6)
        assertEquals(4 * SECOND, state.numFrames)
        assertNull(state.selection)
        assertEquals(0, state.cursor)
        assertEquals(seconds(0, 4), state.view)
        assertEquals(1, state.edits)
        assertEquals(listOf(EditKind.Trim to seconds(2, 6)), engine.applied)
    }

    @Test
    fun cutPutsTheCursorOneSecondBeforeTheJoint() {
        open()
        apply(EditKind.Cut, 4, 6)
        assertEquals(8 * SECOND, state.numFrames)
        assertNull(state.selection)
        assertEquals(3 * SECOND, state.cursor)
        assertEquals("a whole view stays whole", seconds(0, 8), state.view)
        apply(EditKind.Cut, 0, 1)
        assertEquals(0, state.cursor)
    }

    @Test
    fun cutKeepsTheZoomAndMovesTheViewOnlyToTheCursor() {
        open()
        editor.show(seconds(3, 6))
        apply(EditKind.Cut, 4, 5)
        assertEquals("the cursor is in the view", seconds(3, 6), state.view)
        editor.show(seconds(7, 9))
        apply(EditKind.Cut, 4, 5)
        assertEquals("the view is moved to the cursor", seconds(2, 4), state.view)
        editor.show(seconds(5, 8))
        apply(EditKind.Cut, 7, 8)
        assertEquals("the view keeps within the new length", seconds(4, 7), state.view)
    }

    @Test
    fun aFadeKeepsItsSelectionWithTheCursorAtItsStart() {
        for (kind in listOf(EditKind.FadeIn, EditKind.FadeOut)) {
            open()
            editor.show(seconds(1, 3))
            select(2, 6)
            tap(5)
            editor.apply(kind)
            run()
            assertEquals(seconds(2, 6), state.selection)
            assertEquals(2 * SECOND, state.cursor)
            assertEquals(10 * SECOND, state.numFrames)
            assertEquals(seconds(1, 3), state.view)
            editor.discard()
        }
    }

    @Test
    fun tenUndosGiveBackEveryStepWithItsSelection() {
        open()
        val kinds = listOf(EditKind.Cut, EditKind.FadeIn, EditKind.Trim, EditKind.FadeOut, EditKind.Cut)
        val steps = mutableListOf<Pair<Long, FrameRange>>()
        repeat(10) {
            val selection = FrameRange(it * 100L, it * 100L + 5 * state.minFrames)
            if (kinds[it % 5] == EditKind.Trim) {
                selection.let { range -> editor.select(FrameRange(range.first, state.numFrames - 100)) }
            } else {
                editor.select(selection)
            }
            steps.add(state.numFrames to state.selection!!)
            editor.apply(kinds[it % 5])
            run()
        }
        assertEquals(10, state.edits)
        for ((numFrames, selection) in steps.asReversed()) {
            editor.undo()
            run()
            assertEquals(numFrames, state.numFrames)
            assertEquals(selection, state.selection)
            assertEquals(selection.first, state.cursor)
        }
        assertEquals(0, state.edits)
        assertFalse(state.canUndo)
        assertFalse(state.canSave)
    }

    @Test
    fun aFailedEditOrUndoChangesNothing() {
        open()
        select(1, 2)
        val before = state
        engine.editSucceeds = false
        editor.apply(EditKind.Cut)
        run()
        assertEquals(before, state)
        engine.editSucceeds = true
        editor.apply(EditKind.Cut)
        run()
        val edited = state
        engine.editSucceeds = false
        editor.undo()
        run()
        assertEquals(edited, state)
        assertEquals(2, lines.count { "an edit or an undo failed" in it })
    }

    // Listening

    @Test
    fun theUneditedRecordingIsPlayedItselfFromTheCursorAndEndsAtItsStart() {
        open()
        tap(4)
        editor.play()
        assertTrue(state.playing)
        run()
        assertEquals(original.file, fake.file)
        assertEquals(4000, fake.positionMs)
        assertTrue(fake.playing)
        assertTrue(engine.writes.isEmpty())
        assertFalse(tuner.running)
        fake.positionMs = 4500
        advance(34)
        assertEquals((4.5 * SECOND).toLong(), state.cursor)
        fake.finish()
        run()
        assertFalse(state.playing)
        assertEquals(0, state.cursor)
    }

    @Test
    fun theCursorIsUpdatedAtLeast25TimesASecond() {
        open()
        play()
        val updates = updatesInASecond()
        assertTrue("$updates", updates >= 25)
        // Resumed: the same file, still open in the player.
        editor.pause()
        play()
        val resumed = updatesInASecond()
        assertTrue("$resumed", resumed >= 25)
    }

    /** How often the cursor moves in a second of a sound that moves every millisecond. */
    private fun updatesInASecond(): Int {
        var updates = 0
        var last = state.cursor
        val from = fake.positionMs
        for (ms in 1..1000) {
            fake.positionMs = from + ms
            advance(1)
            if (state.cursor != last) {
                updates++
                last = state.cursor
            }
        }
        return updates
    }

    @Test
    fun aSelectionPlaysAloneFromItsStartOrFromTheCursorInIt() {
        open()
        select(2, 6)
        play()
        assertEquals(listOf(FakeEditEngine.Write(seconds(2, 6), preview, durable = false)), engine.writes)
        assertEquals(preview, fake.file)
        assertEquals(4000, fake.durationMs)
        assertEquals(0, fake.positionMs)
        editor.pause()
        tap(3)
        play()
        assertEquals("the same part is not written again", 1, engine.writes.size)
        assertEquals(1000, fake.positionMs)
        assertTrue(fake.playing)
        fake.finish()
        run()
        assertEquals("at its end, its start", 2 * SECOND, state.cursor)
        assertFalse(state.playing)
    }

    @Test
    fun afterAnEditTheWholeEditedSoundIsPlayedAndWrittenAnew() {
        open()
        apply(EditKind.Cut, 4, 6)
        play()
        assertEquals(seconds(0, 8), engine.writes.single().range)
        assertEquals(preview, fake.file)
        assertEquals(3000, fake.positionMs)
        editor.pause()
        apply(EditKind.FadeOut, 7, 8)
        editor.removeSelection()
        play()
        assertEquals(2, engine.writes.size)
    }

    @Test
    fun theCursorAtTheEndPlaysFromTheStart() {
        open()
        tap(10)
        play()
        assertEquals(0, fake.positionMs)
        assertTrue(fake.playing)
    }

    @Test
    fun pauseKeepsTheCursorAndPlayGoesOn() {
        open()
        play()
        fake.positionMs = 2000
        editor.pause()
        run()
        assertFalse(state.playing)
        assertFalse(fake.playing)
        assertTrue(tuner.running)
        assertEquals(2 * SECOND, state.cursor)
        play()
        assertEquals(1, fake.opens)
        assertEquals(2000, fake.positionMs)
        assertTrue(fake.playing)
    }

    @Test
    fun selectingEditingAndUndoingPause() {
        open()
        apply(EditKind.Cut, 9, 10)
        for (action in listOf<() -> Unit>(
            { editor.select(seconds(1, 2)) },
            { editor.removeSelection() },
            {
                editor.select(seconds(1, 2))
                play()
                editor.apply(EditKind.FadeIn)
            },
            { editor.undo() },
        )) {
            play()
            assertTrue(fake.playing)
            action()
            run()
            assertFalse(state.playing)
            assertFalse(fake.playing)
        }
    }

    @Test
    fun aTapWhilePlayingGoesOnFromThere() {
        open()
        play()
        tap(6)
        assertEquals(6000, fake.positionMs)
        assertEquals(6 * SECOND, state.cursor)
        assertTrue(state.playing)
        assertEquals(1, fake.opens)
    }

    @Test
    fun aTapInsideThePlayingSelectionSeeks() {
        open()
        select(2, 6)
        play()
        tap(5)
        assertEquals(3000, fake.positionMs)
        assertEquals(seconds(2, 6), state.selection)
        assertEquals(1, fake.opens)
    }

    @Test
    fun aTapOutsideThePlayingSelectionGoesOnWithTheWholeSound() {
        open()
        select(2, 4)
        play()
        tap(8)
        assertNull(state.selection)
        assertEquals("the recording itself, not edited", original.file, fake.file)
        assertEquals(8000, fake.positionMs)
        assertTrue(fake.playing)
        assertTrue(state.playing)

        editor.pause()
        apply(EditKind.FadeIn, 0, 1)
        play()
        tap(8)
        assertEquals(seconds(0, 10), engine.writes.last().range)
        assertEquals(8000, fake.positionMs)
        assertTrue(fake.playing)
    }

    @Test
    fun aPauseDuringThePreparationCancelsIt() {
        open()
        select(2, 4)
        for (cancel in listOf<() -> Unit>(
            { editor.pause() },
            { record.setTabVisible(true).also { record.setTabVisible(false) } },
            { record.setForeground(false) },
            { editor.select(seconds(5, 6)) },
            { editor.apply(EditKind.FadeIn) },
        )) {
            editor.play()
            assertTrue(state.playing)
            cancel()
            assertFalse(state.playing)
            run()
            assertFalse(state.playing)
            assertFalse(fake.playing)
            assertEquals(0, fake.opens)
        }
    }

    @Test
    fun aTapDuringThePreparationIsHeard() {
        open()
        select(2, 6)
        editor.play()
        editor.tap(5 * SECOND)
        run()
        assertEquals(1, engine.writes.size)
        assertEquals(3000, fake.positionMs)
        editor.pause()

        select(1, 3)
        editor.play()
        editor.tap(8 * SECOND)
        run()
        assertEquals(original.file, fake.file)
        assertEquals(8000, fake.positionMs)
        assertTrue(fake.playing)
    }

    @Test
    fun playingWhatPlaysChangesNothing() {
        open()
        select(1, 3)
        editor.play()
        editor.play()
        run()
        assertEquals(1, engine.writes.size)
    }

    @Test
    fun aTabChangeAndLeavingTheAppPauseAndKeepEverything() {
        open()
        apply(EditKind.FadeIn, 1, 3)
        editor.show(seconds(0, 5))
        for (interrupt in listOf<() -> Unit>(
            { record.setTabVisible(true).also { record.setTabVisible(false) } },
            { record.setForeground(false) },
        )) {
            play()
            fake.positionMs = 500
            interrupt()
            run()
            assertFalse(state.playing)
            assertFalse(fake.playing)
            assertEquals(seconds(1, 3), state.selection)
            assertEquals((1.5 * SECOND).toLong(), state.cursor)
            assertEquals(seconds(0, 5), state.view)
            assertEquals(1, state.edits)
        }
    }

    @Test
    fun aLostFocusOrHeadphonesPauseAndItDoesNotRestart() {
        open()
        play()
        fake.positionMs = 1000
        fake.stopByItself()
        run()
        advance(5000)
        assertFalse(state.playing)
        assertFalse(fake.playing)
        assertEquals(SECOND, state.cursor)
        assertNull(state.problem)
    }

    @Test
    fun duringACallItCannotBePlayedButCanBeEditedAndSaved() {
        open()
        select(2, 4)
        fake.focusGranted = false
        play()
        assertEquals(EditProblem.CannotPlay, state.problem)
        assertFalse(state.playing)
        assertEquals(2 * SECOND, state.cursor)
        select(1, 3)
        assertNull("until the next selection", state.problem)
        play()
        assertEquals(EditProblem.CannotPlay, state.problem)
        fake.focusGranted = true
        play()
        assertNull("or the next tap on play", state.problem)
        assertTrue(fake.playing)
        fake.stopByItself(failed = true)
        run()
        assertEquals(EditProblem.CannotPlay, state.problem)
        editor.apply(EditKind.Cut)
        run()
        editor.save()
        run()
        assertNull(editor.state.value)
    }

    @Test
    fun aPreviewThatCannotBeWrittenSaysSo() {
        open()
        select(2, 4)
        engine.writeSucceeds = false
        play()
        assertEquals(EditProblem.CannotPlay, state.problem)
        assertFalse(state.playing)
        assertEquals(0, fake.opens)
        assertTrue(lines.any { "cannot be played" in it })
        engine.writeSucceeds = true
        play()
        assertTrue(fake.playing)
    }

    @Test
    fun theViewMovesOnWhenTheCursorLeavesItOnly() {
        open()
        editor.show(seconds(0, 2))
        play()
        fake.positionMs = 2100
        advance(34)
        assertEquals(seconds(2, 4), state.view)
        editor.show(seconds(6, 8))
        fake.positionMs = 2200
        advance(34)
        assertEquals("the user scrolled away", seconds(6, 8), state.view)
    }

    @Test
    fun afterTheEndPlayShowsTheCursorAgain() {
        open()
        editor.show(seconds(0, 2))
        play()
        fake.positionMs = 9500
        advance(34)
        fake.finish()
        run()
        assertEquals(0, state.cursor)
        assertFalse("the view stayed at the end", state.cursor in state.view.first..state.view.end)
        play()
        assertTrue("${state.view}", state.cursor in state.view.first..state.view.end)
        assertEquals(2 * SECOND, state.view.end - state.view.first)
    }

    @Test
    fun afterTheEndOfASelectionLongerThanTheViewPlayShowsItsStart() {
        open()
        select(2, 8)
        editor.show(seconds(2, 4))
        play()
        fake.positionMs = 5900
        advance(34)
        fake.finish()
        run()
        assertEquals(2 * SECOND, state.cursor)
        assertFalse(state.cursor in state.view.first..state.view.end)
        play()
        assertTrue("${state.view}", state.cursor in state.view.first..state.view.end)
    }

    @Test
    fun aTapAtTheVeryEndWhilePlayingSeeksThere() {
        open()
        play()
        tap(10)
        assertEquals(10 * SECOND, state.cursor)
        assertEquals(10_000, fake.positionMs)
        assertTrue(state.playing)
        assertEquals(1, fake.opens)
        fake.finish()
        run()
        assertEquals(0, state.cursor)
        assertFalse(state.playing)
    }

    @Test
    fun aCallThatStartsDuringThePreparationStopsIt() {
        open()
        select(2, 4)
        editor.play()
        fake.focusGranted = false
        run()
        assertFalse(state.playing)
        assertFalse(fake.playing)
        assertEquals(EditProblem.CannotPlay, state.problem)
        assertEquals(2 * SECOND, state.cursor)
    }

    @Test
    fun anUndoKeepsTheZoomAndMovesTheViewOnlyToTheCursor() {
        open()
        apply(EditKind.Cut, 4, 5)
        editor.undo()
        run()
        assertEquals("a whole view stays whole", seconds(0, 10), state.view)
        apply(EditKind.Cut, 4, 5)
        editor.show(seconds(3, 6))
        editor.undo()
        run()
        assertEquals("the cursor is in the view", seconds(3, 6), state.view)
        apply(EditKind.Cut, 4, 5)
        editor.show(seconds(7, 9))
        editor.undo()
        run()
        assertEquals("the view is moved to the cursor", seconds(3, 5), state.view)
    }

    // Saving

    @Test
    fun saveAddsTheEditedRecordingFirstAndClosesTheEditor() {
        open()
        apply(EditKind.Cut, 1, 2)
        val bytes = original.file.readBytes()
        play()
        editor.save()
        assertEquals(EditPhase.Saving, state.phase)
        assertTrue(state.busy)
        assertFalse(state.playing)
        assertFalse(fake.playing)
        assertEquals(List(5) { false }, buttons())
        run()
        assertNull(editor.state.value)
        assertEquals(listOf("$NAME edited", NAME), record.recordings.value!!.map { it.name })
        assertEquals(listOf("$NAME edited.wav", "$NAME.wav"), files())
        assertEquals(9000L, record.recordings.value!!.first().durationMs)
        assertTrue(bytes.contentEquals(original.file.readBytes()))
        val write = engine.writes.last()
        assertEquals(seconds(0, 9), write.range)
        assertEquals("$NAME edited.wav.saving", write.file.name)
        assertTrue(write.durable)
        assertEquals(1, engine.closes)
        assertFalse(preview.exists())
        assertTrue(lines.any { it.startsWith("editor: saved in ") && it.endsWith("edits: 1") })
    }

    @Test
    fun aFailedSaveKeepsTheEditsAndCanBeDoneAgain() {
        open()
        apply(EditKind.Cut, 1, 2)
        engine.writeSucceeds = false
        editor.save()
        run()
        assertEquals(EditPhase.Ready, state.phase)
        assertEquals(EditProblem.NotSaved, state.problem)
        assertEquals(1, state.edits)
        assertTrue(state.canSave)
        assertEquals(listOf("$NAME.wav"), files())
        assertEquals(1, record.recordings.value!!.size)
        assertTrue(lines.any { "not saved" in it })
        engine.writeSucceeds = true
        editor.save()
        assertNull(state.problem)
        run()
        assertNull(editor.state.value)
        assertNotNull(record.recordings.value!!.single { it.name == "$NAME edited" })
    }

    @Test
    fun aSaveWhoseRenameFailsKeepsTheEdits() {
        open()
        apply(EditKind.Cut, 1, 2)
        // Written, and then gone: it cannot be renamed.
        engine.onWrite = { assertTrue(it.file.delete()) }
        editor.save()
        run()
        assertEquals(EditPhase.Ready, state.phase)
        assertEquals(EditProblem.NotSaved, state.problem)
        assertEquals(1, state.edits)
        assertEquals(listOf("$NAME.wav"), files())
        assertEquals(1, record.recordings.value!!.size)
        assertTrue(lines.any { "rename of a finished take failed" in it })
    }

    // Log

    @Test
    fun noLineOfTheLogHoldsANameOrAPath() {
        engine.canOpen = false
        editor.open(original)
        run()
        editor.leave()
        engine.canOpen = true
        open()
        select(2, 4)
        engine.writeSucceeds = false
        play()
        engine.editSucceeds = false
        editor.apply(EditKind.Cut)
        run()
        engine.editSucceeds = true
        editor.apply(EditKind.Cut)
        run()
        editor.save()
        run()
        engine.writeSucceeds = true
        editor.save()
        run()
        assertTrue(lines.size >= 5)
        for (line in lines) {
            assertFalse(line, NAME in line || temporary.root.path in line)
        }
    }
}

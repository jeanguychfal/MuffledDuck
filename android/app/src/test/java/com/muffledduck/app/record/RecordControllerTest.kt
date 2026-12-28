package com.muffledduck.app.record

import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.audio.AudioNeed
import com.muffledduck.app.audio.InputSource
import com.muffledduck.app.fakes.FakeCallMonitor
import com.muffledduck.app.fakes.FakeFilePlayer
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.fakes.FakeToneEngine
import com.muffledduck.app.fakes.FakeTunerEngine
import com.muffledduck.app.wiring.createRecordController
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.pow
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The audio-control thread is a test dispatcher shared by the three controllers: what is asked of it happens at
 * [run]. The main thread is the test itself.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RecordControllerTest {
    /** A folder whose free space the test sets. */
    private class Folder(path: String) : File(path) {
        var usableBytes = 1_000_000_000L
        override fun getUsableSpace(): Long = usableBytes
    }

    @get:Rule
    val temporary = TemporaryFolder()

    private val engine = FakeRecorderEngine()
    private val calls = FakeCallMonitor()
    private val tuner = FakeTunerEngine()
    private val player = FakeFilePlayer()
    private val sharer = FakeRecordingSharer()
    private val lines = mutableListOf<String>()
    private val scope = TestScope(StandardTestDispatcher())
    private val dispatcher = StandardTestDispatcher(scope.testScheduler)
    private val audio =
        AudioController(tuner, FakeToneEngine(), scope, autoPoll = false, engineDispatcher = dispatcher)
    private val playback = PlaybackController(player, audio, scope, dispatcher) { it() }
    private val clock = Clock.fixed(Instant.parse("2026-12-22T14:30:05Z"), ZoneOffset.UTC)
    private val startName = "2026-12-22 14.30.05"

    /** Outcomes posted to the main thread wait here while [holdPosts] is set. */
    private val posted = mutableListOf<() -> Unit>()
    private var holdPosts = false

    private lateinit var folder: Folder
    private lateinit var record: RecordController

    @Before
    fun setUp() {
        folder = Folder(File(temporary.root, "recordings").path)
        record = RecordController(
            engine, RecordingStore(folder, engine::wavDurationMs, lines::add), calls, audio, scope, dispatcher,
            postToMain = { work -> if (holdPosts) posted.add(work) else work() },
            clock = clock, log = lines::add, playback = playback, sharer = sharer,
        )
        audio.setForeground(true)
        audio.setMicPermission(true)
        audio.setNeeds(setOf(AudioNeed.InputLevel))
        run()
    }

    private fun run() = scope.runCurrent()

    private fun advance(ms: Long) {
        scope.advanceTimeBy(ms)
        run()
    }

    private fun poll(atMs: Long = 0) {
        record.pollOnce(atMs * 1_000_000)
        run()
    }

    private fun file(name: String, durationMs: Long?, ageSeconds: Int = 0): File {
        folder.mkdirs()
        val file = File(folder, name)
        FakeRecorderEngine.writeWav(file, durationMs)
        assertTrue(file.setLastModified(1_700_000_000_000L - ageSeconds * 1000L))
        return file
    }

    private fun content(): List<String> = folder.list().orEmpty().sorted()

    private fun names(): List<String> = record.recordings.value.orEmpty().map { it.name }

    private fun recording(name: String): Recording = record.recordings.value.orEmpty().single { it.name == name }

    /** Record, then [soundMs] of sound, so that the take is in the Recording phase. */
    private fun startRecording(soundMs: Long = 1000) {
        record.record()
        advance(500) // the longest wait before the engine starts
        engine.hear(soundMs)
        poll()
        assertEquals(TakePhase.Recording, record.state.value.phase)
    }

    private fun assertIdle(notice: RecordNotice?) {
        assertEquals(RecordState(notice = notice), record.state.value)
    }

    private fun playSomething(): Recording {
        file("old.wav", 3000, ageSeconds = 100)
        record.start()
        run()
        playback.play(recording("old"))
        run()
        assertTrue(player.playing)
        assertFalse(tuner.running)
        return recording("old")
    }

    // The list and the recovery at start.

    @Test
    fun theListIsNullUntilItIsReadAtStart() {
        file("old.wav", 3000, ageSeconds = 100)
        file("new.wav", 1000)
        assertNull(record.recordings.value)
        record.start()
        assertNull("read on the audio-control thread", record.recordings.value)
        run()
        assertEquals(listOf("new", "old"), names())
        assertIdle(notice = null)
    }

    @Test
    fun anInterruptedTakeIsRecoveredWithTheNotice() {
        file("older.wav.part", 1000, ageSeconds = 100)
        file("newer.wav.part", 2000, ageSeconds = 50)
        file("unreadable.wav.part", null, ageSeconds = 1)
        record.start()
        run()
        assertEquals(listOf("unreadable", "newer", "older"), names())
        assertIdle(RecordNotice.StoppedEarly("newer"))
    }

    @Test
    fun anUnreadableOrSilentInterruptedTakeGetsNoNotice() {
        file("unreadable.wav.part", null)
        file("silent.wav.part", 0)
        record.start()
        run()
        assertEquals(listOf("unreadable"), names())
        assertEquals(listOf("unreadable.wav"), content())
        assertIdle(notice = null)
    }

    @Test
    fun theRecoveryComesBeforeTheFirstTake() {
        file("$startName.wav.part", 2000)
        var atStartTake: List<String> = emptyList()
        engine.onStartTake = { atStartTake = content() }
        record.start()
        record.record()
        run()
        assertEquals(listOf("$startName.wav"), atStartTake)
        assertEquals("$startName (2).wav.part", engine.file?.name)
    }

    @Test
    fun aRecoveryNoticeAfterATapOnRecordIsShownWhenTheTakeIsOver() {
        file("cut.wav.part", 2000)
        record.start()
        record.record()
        run()
        assertEquals("the strip keeps its place during the take", RecordState(TakePhase.Starting), record.state.value)
        engine.hear(1000)
        poll()
        record.stop()
        run()
        assertIdle(RecordNotice.StoppedEarly("cut"))
        record.dismissNotice()
        assertIdle(notice = null)

        startRecording()
        record.stop()
        run()
        assertIdle(notice = null)
    }

    @Test
    fun aRecoveryNoticeWaitsForTheNoticeOfTheTake() {
        file("cut.wav.part", 2000)
        calls.active = true
        record.start()
        record.record()
        run()
        assertIdle(RecordNotice.CouldNotStart)
        record.dismissNotice()
        assertIdle(RecordNotice.StoppedEarly("cut"))
        record.dismissNotice()
        assertIdle(notice = null)
    }

    @Test
    fun aRecoveryNoticeBehindAnotherSurvivesATryAgain() {
        file("cut.wav.part", 2000)
        calls.active = true
        record.start()
        record.record()
        run()
        calls.active = false
        startRecording() // without OK on the notice
        record.stop()
        run()
        assertIdle(RecordNotice.StoppedEarly("cut"))
    }

    // The take table.

    @Test
    fun recordIsStartingUntilTheFirstSoundThenRecording() {
        record.record()
        assertEquals(RecordState(TakePhase.Starting), record.state.value)
        assertEquals("the file is created on the audio-control thread", 0, engine.starts)
        run()
        assertEquals(1, engine.starts)
        assertEquals(File(folder, "$startName.wav.part"), engine.file)
        assertEquals(1800.0, engine.maxSeconds, 0.0)
        poll()
        assertEquals(RecordState(TakePhase.Starting), record.state.value)
        engine.hear(1)
        poll()
        assertEquals(RecordState(TakePhase.Recording, elapsedSeconds = 0), record.state.value)
        engine.hear(42_999)
        poll()
        assertEquals(RecordState(TakePhase.Recording, elapsedSeconds = 42), record.state.value)
    }

    @Test
    fun aPollBeforeTheEngineRunsTheTakeDoesNotEndIt() {
        record.record()
        record.pollOnce(0)
        assertEquals(TakePhase.Starting, record.state.value.phase)
        run()
        assertEquals(1, engine.starts)
        assertEquals(0, engine.finishes)
    }

    @Test
    fun recordIsIgnoredUnlessIdle() {
        record.record()
        record.record()
        run()
        record.record()
        run()
        engine.hear(1000)
        poll()
        record.record()
        run()
        assertEquals(TakePhase.Recording, record.state.value.phase)
        record.stop()
        record.record()
        assertEquals(TakePhase.Saving, record.state.value.phase)
        run()
        assertEquals(1, engine.starts)
        assertEquals(1, engine.finishes)
        assertIdle(notice = null)
    }

    @Test
    fun stopSavesTheTakeAtTheTopOfTheList() {
        file("old.wav", 3000, ageSeconds = 100)
        startRecording(soundMs = 42_000)
        var listWhenIdle: List<String>? = null
        val watch = scope.launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
            record.state.collect {
                if (it.phase == TakePhase.Idle) {
                    listWhenIdle = names()
                }
            }
        }
        record.stop()
        assertEquals(RecordState(TakePhase.Saving, elapsedSeconds = 42), record.state.value)
        assertEquals(0, engine.finishes)
        run()
        watch.cancel()
        assertIdle(notice = null)
        assertEquals(listOf(startName, "old"), names())
        assertEquals("the list is there when the phase is Idle again", names(), listWhenIdle)
        assertEquals(42_000L, recording(startName).durationMs)
        assertEquals(listOf("$startName.wav", "old.wav"), content())
    }

    @Test
    fun aSleepOfTheComputerSavesTheTakeWithTheNotice() {
        startRecording(soundMs = 5000)
        record.interrupt()
        assertEquals(TakePhase.Saving, record.state.value.phase)
        run()
        assertIdle(RecordNotice.StoppedEarly(startName))
        assertEquals(5000L, recording(startName).durationMs)
        assertTrue(lines.any { "take ended: computer slept" in it })
    }

    @Test
    fun aSleepWithoutATakeChangesNothing() {
        playSomething()
        record.interrupt()
        run()
        assertIdle(notice = null)
        assertEquals(0, engine.finishes)
        assertTrue(player.playing)
    }

    @Test
    fun stopIsIgnoredUnlessRecording() {
        record.stop()
        record.record()
        run()
        record.stop()
        run()
        assertEquals(TakePhase.Starting, record.state.value.phase)
        assertEquals(0, engine.finishes)
    }

    @Test
    fun theTakeKeepsTheMicOpenOnEveryTabUntilItIsSaved() {
        audio.setNeeds(emptySet())
        run()
        assertFalse(tuner.running)
        var micAtStart = false
        var micAtFinish = false
        engine.onStartTake = { micAtStart = tuner.running }
        engine.onFinishTake = { micAtFinish = tuner.running }
        startRecording()
        assertTrue("the microphone opens before the take starts", micAtStart)
        record.stop()
        run()
        assertTrue("the take is finished before the microphone closes", micAtFinish)
        assertFalse("the hold is released", tuner.running)
    }

    @Test
    fun leavingTheAppFinishesTheTakeBeforeTheMicCloses() {
        startRecording()
        var micAtFinish = false
        engine.onFinishTake = { micAtFinish = tuner.running }
        record.setForeground(false)
        audio.setForeground(false)
        assertEquals(TakePhase.Saving, record.state.value.phase)
        run()
        assertTrue(micAtFinish)
        assertFalse(tuner.running)
        assertIdle(notice = null)
        assertEquals(listOf(startName), names())
    }

    @Test
    fun comingBackToTheForegroundLeavesTheTakeAlone() {
        startRecording()
        record.setForeground(true)
        run()
        assertEquals(TakePhase.Recording, record.state.value.phase)
        assertEquals(0, engine.finishes)
    }

    @Test
    fun recordClosesPlaybackAndWaitsForTheSpeaker() {
        playSomething()
        record.record()
        assertEquals(PlaybackState(), playback.state.value)
        assertNull(player.file)
        advance(499)
        assertTrue(tuner.running)
        assertEquals(0, engine.starts)
        advance(1)
        assertEquals(1, engine.starts)
        audio.setNeeds(emptySet())
        run()
        assertTrue("closing the playback did not give up the take's hold", tuner.running)
    }

    @Test
    fun aPausedRecordingAlsoWaitsAndAFailedOneDoesNot() {
        val old = playSomething()
        playback.pause()
        record.record()
        run()
        assertEquals(0, engine.starts)
        advance(500)
        assertEquals(1, engine.starts)
        engine.hear(10)
        poll()
        record.stop()
        run()

        player.canOpen = false
        playback.play(old)
        run()
        assertTrue(playback.state.value.failed)
        record.record()
        run()
        assertEquals(2, engine.starts)
    }

    @Test
    fun aCallInProgressRefusesTheTake() {
        calls.active = true
        record.record()
        run()
        assertIdle(RecordNotice.CouldNotStart)
        assertEquals(0, engine.starts)
        assertEquals(emptyList<String>(), content())
    }

    @Test
    fun lessThan50MegabytesFreeRefusesTheTake() {
        folder.usableBytes = 49_999_999
        record.record()
        run()
        assertIdle(RecordNotice.CouldNotStart)
        assertEquals(0, engine.starts)

        folder.usableBytes = 50_000_000
        record.record()
        run()
        assertEquals(1, engine.starts)
        assertEquals(RecordState(TakePhase.Starting), record.state.value)
    }

    @Test
    fun aTakeTheEngineRefusesLeavesNothingAndCanBeTriedAgain() {
        audio.setNeeds(emptySet())
        run()
        engine.startSucceeds = false
        engine.onStartTake = { file("$startName.wav.part", 0) } // what a failed start could leave
        record.record()
        run()
        assertIdle(RecordNotice.CouldNotStart)
        assertEquals(1, engine.finishes)
        assertEquals(emptyList<String>(), content())
        assertFalse(tuner.running)

        engine.startSucceeds = true
        engine.onStartTake = {}
        record.record()
        run()
        assertEquals(1, engine.starts)
        assertEquals(RecordState(TakePhase.Starting), record.state.value)
    }

    @Test
    fun noSoundWithinTheTimeOfTheEngineIsCouldNotStart() {
        record.record()
        run()
        engine.endByItself() // the recorder gives up after 2 s without sound
        poll()
        assertIdle(RecordNotice.CouldNotStart)
        assertEquals(1, engine.finishes)
        assertNull(record.recordings.value?.firstOrNull())
        assertEquals(emptyList<String>(), content())
    }

    @Test
    fun aTakeTheEngineEndsIsSavedWithTheNotice() {
        startRecording(soundMs = 5000)
        engine.endByItself()
        holdPosts = true
        record.pollOnce(0)
        posted.removeAt(0).invoke()
        assertEquals(TakePhase.Saving, record.state.value.phase)
        holdPosts = false
        run()
        assertIdle(RecordNotice.StoppedEarly(startName))
        assertEquals(listOf(startName), names())
    }

    @Test
    fun aTakeThatEndedBeforeItWasSeenRecordingIsSavedWithTheNotice() {
        record.record()
        run()
        engine.hear(100)
        engine.endByItself()
        poll()
        assertIdle(RecordNotice.StoppedEarly(startName))
        assertEquals(listOf(startName), names())
    }

    @Test
    fun aCallEndsTheTakeWithinAQuarterOfASecond() {
        record.record()
        run()
        engine.hear(1000)
        val readsBefore = calls.reads
        poll(atMs = 1000)
        assertEquals("checked at the first poll of the take", readsBefore + 1, calls.reads)
        calls.active = true
        poll(atMs = 1249)
        assertEquals(TakePhase.Recording, record.state.value.phase)
        assertEquals(readsBefore + 1, calls.reads)
        poll(atMs = 1250)
        assertIdle(RecordNotice.StoppedEarly(startName))
        assertEquals(listOf(startName), names())
    }

    @Test
    fun theCallCheckGoesOnEveryQuarterOfASecond() {
        startRecording()
        val readsBefore = calls.reads
        for (atMs in 1L..1000L) {
            record.pollOnce(atMs * 1_000_000)
        }
        assertEquals(readsBefore + 4, calls.reads)
    }

    @Test
    fun callsAreNotCheckedWithoutATake() {
        poll(atMs = 0)
        poll(atMs = 1000)
        assertEquals(0, calls.reads)
    }

    @Test
    fun aCallWhileStartingIsCouldNotStart() {
        record.record()
        run()
        calls.active = true
        poll()
        assertIdle(RecordNotice.CouldNotStart)
        assertEquals(emptyList<String>(), content())
    }

    @Test
    fun aCallDuringTheWaitAfterPlaybackStartsNothing() {
        playSomething()
        record.record()
        run()
        calls.active = true
        poll()
        assertIdle(RecordNotice.CouldNotStart)
        advance(1000)
        assertEquals(0, engine.starts)
        assertEquals(listOf("old.wav"), content())
    }

    @Test
    fun leavingTheAppDuringTheWaitAfterPlaybackStartsNothing() {
        playSomething()
        record.record()
        run()
        record.setForeground(false)
        run()
        assertIdle(notice = null)
        advance(1000)
        assertEquals(0, engine.starts)
        assertEquals(listOf("old.wav"), content())
    }

    @Test
    fun aTakeAskedAgainDuringAnOldWaitIsStartedOnce() {
        playSomething()
        record.record()
        run()
        record.setForeground(false)
        run()
        record.record()
        run()
        assertEquals(1, engine.starts)
        advance(1000)
        assertEquals(1, engine.starts)
        assertEquals(RecordState(TakePhase.Starting), record.state.value)
    }

    @Test
    fun leavingTheAppWhileStartingGivesNoNotice() {
        record.record()
        run()
        record.setForeground(false)
        run()
        assertIdle(notice = null)
        assertEquals(1, engine.finishes)
        assertEquals(emptyList<String>(), content())
    }

    @Test
    fun leavingTheAppSavesASoundThatWasNotSeenYet() {
        record.record()
        run()
        engine.hear(100)
        record.setForeground(false)
        run()
        assertIdle(notice = null)
        assertEquals(listOf(startName), names())
    }

    @Test
    fun aRefusalAfterTheUserLeftGivesNoNotice() {
        engine.startSucceeds = false
        engine.onStartTake = { record.setForeground(false) }
        record.record()
        run()
        assertIdle(notice = null)
        assertEquals(1, engine.finishes)
    }

    @Test
    fun leavingTheAppAfterACallEndedTheTakeKeepsItsNotice() {
        record.record()
        run()
        calls.active = true
        record.pollOnce(0) // the call ends the take, whose save has not run yet
        record.setForeground(false) // the call screen covers the app
        run()
        assertIdle(RecordNotice.CouldNotStart)
    }

    @Test
    fun leavingTheAppWhileAStoppedTakeIsSavedKeepsItsNotice() {
        startRecording()
        engine.hear(0) // the first write failed
        record.stop()
        record.setForeground(false)
        run()
        assertIdle(RecordNotice.CouldNotStart)
    }

    @Test
    fun aFailedLastWriteGivesTheNoticeAfterStopOnly() {
        engine.failLastWrite = true
        startRecording()
        record.stop()
        run()
        assertIdle(RecordNotice.StoppedEarly(startName))
        record.dismissNotice()
        lines.clear()

        startRecording()
        record.setForeground(false)
        run()
        assertIdle(notice = null)
        assertLine("take ended: left the app, result EndedEarly, saved: true, free: 1000 MB")
    }

    @Test
    fun aSavedTakeThatCannotBeReadGivesNoNotice() {
        startRecording()
        engine.onFinishTake = { FakeRecorderEngine.writeWav(checkNotNull(engine.file), null) }
        calls.active = true
        poll(atMs = 1000)
        assertIdle(notice = null)
        assertEquals(listOf(startName), names())
    }

    @Test
    fun aTakeThatCannotBeRenamedGivesNoNotice() {
        startRecording()
        engine.onFinishTake = { assertTrue(checkNotNull(engine.file).delete()) }
        engine.endByItself()
        poll()
        assertIdle(notice = null)
        assertEquals(emptyList<String>(), names())
    }

    @Test
    fun aRecordedTakeThatKeptNoSoundIsDiscarded() {
        startRecording()
        engine.hear(0) // the first write failed
        record.stop()
        run()
        assertIdle(RecordNotice.CouldNotStart)
        assertEquals(emptyList<String>(), content())
    }

    @Test
    fun aTakeEndsOnlyOnce() {
        startRecording()
        record.stop()
        record.stop()
        calls.active = true
        record.pollOnce(1_000_000_000)
        record.setForeground(false)
        run()
        assertEquals(1, engine.finishes)
        assertIdle(notice = null)
    }

    @Test
    fun whatWasPolledDuringOneTakeDoesNotTouchTheNext() {
        startRecording(soundMs = 9000)
        calls.active = true
        holdPosts = true
        record.pollOnce(1_000_000_000)
        holdPosts = false
        record.stop()
        run()
        calls.active = false
        record.record()
        run()
        posted.removeAt(0).invoke()
        run()
        assertEquals(RecordState(TakePhase.Starting), record.state.value)
        assertEquals(1, engine.finishes)
    }

    @Test
    fun whatWasPolledBeforeTheStopDoesNotUndoIt() {
        startRecording()
        holdPosts = true
        record.pollOnce(1_000_000_000)
        holdPosts = false
        record.stop()
        posted.removeAt(0).invoke()
        assertEquals(RecordState(TakePhase.Saving, elapsedSeconds = 1), record.state.value)
    }

    @Test
    fun aTakeThatIsBeingSavedIsNotPolledAnyMore() {
        startRecording()
        record.stop()
        val reads = calls.reads
        record.pollOnce(10_000_000_000)
        assertEquals(reads, calls.reads)
    }

    @Test
    fun aTakeGivenUpWhileStartingIsNeverShownAsSaving() {
        record.record()
        run()
        record.setForeground(false)
        assertEquals(RecordState(TakePhase.Starting), record.state.value)
    }

    @Test
    fun theNoticeStaysUntilDismissedOrTheNextRecord() {
        calls.active = true
        record.record()
        run()
        assertIdle(RecordNotice.CouldNotStart)
        poll(atMs = 5000)
        assertIdle(RecordNotice.CouldNotStart)
        record.dismissNotice()
        assertIdle(notice = null)
        record.record()
        run()
        calls.active = false
        record.record()
        assertEquals(RecordState(TakePhase.Starting), record.state.value)
    }

    // The log: one line for every take, with no name in it.

    private fun assertLine(expected: String) {
        assertEquals(listOf(expected), lines)
        assertTrue(lines.none { it.contains(startName) || it.contains(temporary.root.path) })
        lines.clear()
    }

    @Test
    fun aStoppedTakeWritesOneLine() {
        startRecording()
        assertEquals(emptyList<String>(), lines)
        record.stop()
        record.setForeground(false) // too late to be the reason
        run()
        assertLine("take ended: stop, result Saved, saved: true, free: 1000 MB")
    }

    @Test
    fun aTakeEndedByTheUserLeavingACallOrTheEngineSaysSo() {
        startRecording()
        record.setForeground(false)
        run()
        assertLine("take ended: left the app, result Saved, saved: true, free: 1000 MB")

        startRecording()
        calls.active = true
        poll(atMs = 1000)
        assertLine("take ended: call, result Saved, saved: true, free: 1000 MB")
        calls.active = false

        startRecording()
        engine.endByItself()
        poll()
        assertLine("take ended: engine, result EndedEarly, saved: true, free: 1000 MB")
    }

    @Test
    fun aRefusedTakeSaysWhatRefusedIt() {
        calls.active = true
        record.record()
        run()
        assertLine("take ended: refused: call, result NoSound, saved: false, free: 1000 MB")
        calls.active = false

        folder.usableBytes = 49_999_999
        record.record()
        run()
        assertLine("take ended: refused: free space, result NoSound, saved: false, free: 49 MB")
        folder.usableBytes = 1_000_000_000

        engine.startSucceeds = false
        record.record()
        run()
        assertLine("take ended: refused: engine, result NoSound, saved: false, free: 1000 MB")
    }

    @Test
    fun aTakeThatCouldNotBeRenamedIsLoggedAsNotSaved() {
        startRecording()
        engine.onFinishTake = { assertTrue(checkNotNull(engine.file).delete()) }
        record.stop()
        run()
        assertEquals(
            listOf(
                "rename of a finished take failed: file exists: false, folder writable: true",
                "take ended: stop, result Saved, saved: false, free: 1000 MB",
            ),
            lines,
        )
    }

    @Test
    fun theAppGivesTheStoreAndTheTakesTheSameLog() {
        val both = createRecordController(
            audio, engine, folder, calls, player, sharer, scope, dispatcher, { it() }, log = lines::add,
        )
        file("$startName.wav.part", 2000)
        both.start()
        calls.active = true
        both.record()
        run()
        assertEquals("recovery: 1 kept, 0 without sound", lines.first())
        assertTrue("$lines", lines.last().startsWith("take ended: refused: call, "))
        assertEquals(2, lines.size)
    }

    // The meter.

    private fun peakOf(db: Float): Float = 10f.pow(db / 20)

    private fun levelAt(atMs: Long, peak: Float): Float {
        engine.peak = peak
        poll(atMs)
        return checkNotNull(record.level.value.levelDb)
    }

    @Test
    fun aSteadyPeakShowsItsLevel() {
        for (frame in 0L..100L) {
            // A block of sound arrives for one frame in two.
            val level = levelAt(frame * 16, if (frame % 2 == 0L) peakOf(-18f) else 0f)
            assertEquals(-18f, level, 1f)
        }
    }

    @Test
    fun theLevelRisesAtOnceAndFalls20DecibelsASecond() {
        assertEquals(-60f, levelAt(0, 0f), 0f)
        assertEquals(-6f, levelAt(16, peakOf(-6f)), 0.01f)
        assertEquals(-16f, levelAt(516, 0f), 0.01f)
        assertEquals(-26f, levelAt(1016, peakOf(-50f)), 0.01f)
        assertEquals(-3f, levelAt(1032, peakOf(-3f)), 0.01f)
        assertEquals(0f, levelAt(1048, 1.5f), 0f)
        assertEquals(-60f, levelAt(60_000, 0f), 0f)
        assertEquals(-60f, levelAt(60_016, peakOf(-80f)), 0f)
    }

    @Test
    fun thereIsNoLevelWhileTheMicIsOff() {
        assertNull(record.level.value.levelDb)
        assertEquals(0f, levelAt(0, 1f), 0f)
        audio.setNeeds(emptySet())
        run()
        engine.peak = 1f
        poll(16)
        assertNull(record.level.value.levelDb)
        assertEquals("the peak was read, not kept for later", 0f, engine.takePeak(), 0f)
        audio.setNeeds(setOf(AudioNeed.InputLevel))
        run()
        assertEquals("the old level is forgotten", -60f, levelAt(32, 0f), 0f)
    }

    private fun tooLoudAt(atMs: Long, peak: Float = 0f): Boolean {
        engine.peak = peak
        poll(atMs)
        return record.level.value.tooLoud
    }

    @Test
    fun tooLoudGoesAwayAfter3SecondsWithoutATake() {
        assertFalse(tooLoudAt(0, 0.998f))
        assertTrue(tooLoudAt(16, 0.999f))
        assertTrue(tooLoudAt(3015))
        assertFalse(tooLoudAt(3016))
        assertTrue(tooLoudAt(4000, 1f))
        assertTrue(tooLoudAt(5000, 1f))
        assertTrue("3 s after the last one", tooLoudAt(7999))
        assertFalse(tooLoudAt(8000))
    }

    @Test
    fun tooLoudInATakeStaysUntilTheNextTake() {
        startRecording()
        assertTrue(tooLoudAt(100, 1f))
        assertTrue(tooLoudAt(10_000))
        record.stop()
        run()
        assertTrue("seen after playing", tooLoudAt(60_000))
        record.record()
        assertFalse(record.level.value.tooLoud)
        run()
        assertFalse(tooLoudAt(60_016))
    }

    @Test
    fun afterATakeTooLoudGoesAwayAfter3SecondsAgain() {
        startRecording()
        record.stop()
        run()
        assertTrue(tooLoudAt(1000, 1f))
        assertFalse(tooLoudAt(4000))
    }

    @Test
    fun tooLoudDuringTheWaitAfterPlaybackGoesAwayAfter3Seconds() {
        playSomething()
        record.record()
        run()
        assertEquals("still waiting for the speaker", 0, engine.starts)
        assertTrue(tooLoudAt(0, 1f))
        advance(500)
        assertEquals(1, engine.starts)
        assertTrue(tooLoudAt(2999))
        assertFalse(tooLoudAt(3000))
    }

    @Test
    fun aNewTakeClearsATooLoudMessageFromBeforeIt() {
        assertTrue(tooLoudAt(0, 1f))
        record.record()
        assertFalse(record.level.value.tooLoud)
        run()
        assertFalse(tooLoudAt(100))
    }

    // Rename, delete, share.

    @Test
    fun renameAndDeleteReadTheListAgain() {
        file("one.wav", 1000, ageSeconds = 1)
        file("two.wav", 2000, ageSeconds = 2)
        record.start()
        run()
        record.rename(recording("one"), "first")
        run()
        assertEquals(listOf("first", "two"), names())
        record.delete(recording("two"))
        assertEquals("on the audio-control thread", listOf("first.wav", "two.wav"), content())
        run()
        assertEquals(listOf("first"), names())
        assertEquals(listOf("first.wav"), content())
    }

    @Test
    fun renameAndDeleteCloseOnlyThePlaybackOfThatRecording() {
        file("other.wav", 1000, ageSeconds = 1)
        file("third.wav", 1000, ageSeconds = 2)
        val old = playSomething()
        record.delete(recording("other"))
        run()
        record.rename(recording("third"), "3")
        run()
        assertTrue(player.playing)

        record.rename(old, "kept")
        assertEquals(PlaybackState(), playback.state.value)
        assertNull(player.file)
        run()
        playback.play(recording("kept"))
        run()
        record.delete(recording("kept"))
        assertEquals(PlaybackState(), playback.state.value)
        assertNull(player.file)
    }

    @Test
    fun renameAndDeleteAreIgnoredUnlessIdle() {
        file("old.wav", 3000, ageSeconds = 100)
        record.start()
        run()
        val old = recording("old")
        fun tryBoth() {
            record.rename(old, "new")
            record.delete(old)
            run()
        }
        record.record()
        tryBoth()
        engine.hear(10)
        poll()
        tryBoth()
        record.stop()
        record.rename(old, "new")
        record.delete(old)
        run()
        assertEquals(listOf("$startName.wav", "old.wav"), content())
    }

    @Test
    fun theSharerAndThePlaybackAreThoseGiven() {
        assertSame(sharer, record.sharer)
        assertSame(playback, record.playback)
    }

    // The tab and the app.

    @Test
    fun theRecordTabUsesTheMicrophone() {
        audio.setInput(InputSource.TestTone(220f))
        run()
        record.setTabVisible(true)
        run()
        assertEquals(InputSource.Microphone, audio.inputSource.value)
        assertNull(tuner.usingTestTone)
        audio.setInput(InputSource.TestTone(220f))
        record.setTabVisible(true) // a rotation
        assertEquals(InputSource.TestTone(220f), audio.inputSource.value)
        record.setTabVisible(false)
        assertEquals(InputSource.TestTone(220f), audio.inputSource.value)
    }

    @Test
    fun leavingTheTabPausesPlaybackButNotATake() {
        record.setTabVisible(true)
        playSomething()
        record.setTabVisible(true)
        assertTrue(player.playing)
        record.setTabVisible(false)
        assertFalse(player.playing)
        record.setTabVisible(true)
        assertFalse("nothing resumes", player.playing)

        startRecording()
        record.setTabVisible(false)
        run()
        assertEquals(TakePhase.Recording, record.state.value.phase)
    }

    @Test
    fun leavingTheAppPausesPlayback() {
        playSomething()
        record.setForeground(false)
        assertFalse(player.playing)
        assertFalse(playback.state.value.playing)
        record.setForeground(true)
        assertFalse(player.playing)
    }

    @Test
    fun byDefaultNothingCanBeOpenedInTheWindowAndATakeStartsBesideIt() {
        file("old.wav", 3000)
        record.start()
        run()
        record.tracks.open(recording("old"))
        run()
        assertEquals(listOf("old"), record.tracks.state.value.cannotOpen)
        assertTrue(record.tracks.state.value.tracks.isEmpty())
        record.record()
        assertEquals(TakePhase.Starting, record.state.value.phase)
        assertTrue(record.tracks.state.value.blocked)
        advance(500)
        engine.hear(1000)
        poll()
        record.stop()
        run()
        assertFalse(record.tracks.state.value.blocked)
    }

    @Test
    fun theWindowOpensNothingDuringATake() {
        file("old.wav", 3000)
        record.start()
        run()
        startRecording()
        record.tracks.open(recording("old"))
        run()
        assertTrue(record.tracks.state.value.tracks.isEmpty())
        assertFalse(record.tracks.state.value.opening)
        assertTrue(record.tracks.state.value.cannotOpen.isEmpty())
    }
}

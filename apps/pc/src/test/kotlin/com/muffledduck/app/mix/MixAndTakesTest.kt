package com.muffledduck.app.mix

import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.createRecordController
import com.muffledduck.app.fakes.FakeCallMonitor
import com.muffledduck.app.fakes.FakeEditEngine
import com.muffledduck.app.fakes.FakeFilePlayer
import com.muffledduck.app.fakes.FakeImportEngine
import com.muffledduck.app.fakes.FakeMixEngine
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.fakes.FakeToneEngine
import com.muffledduck.app.fakes.FakeTunerEngine
import com.muffledduck.app.fakes.FakePickedSound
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

private const val FIRST = "guitar_E2"
private const val SECOND = "sax solo"

/** The mix beside the takes, the list, the editor and the import, with fakes. */
@OptIn(ExperimentalCoroutinesApi::class)
class MixAndTakesTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val mixing = FakeMixEngine()
    private val player = FakeFilePlayer()
    private val tuner = FakeTunerEngine()
    private val recorder = FakeRecorderEngine()
    private val importing = FakeImportEngine()
    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private val audio = AudioController(tuner, FakeToneEngine(), scope, autoPoll = false)

    private lateinit var folder: File
    private lateinit var preview: File
    private lateinit var record: RecordController
    private lateinit var mixer: MixController
    private lateinit var first: Recording

    private val state: MixState get() = mixer.state.value

    @Before
    fun setUp() {
        folder = temporary.newFolder("recordings")
        preview = File(temporary.newFolder("cache"), "preview.wav")
        for (name in listOf(FIRST, SECOND)) {
            FakeRecorderEngine.writeWav(File(folder, "$name.wav"), 10_000)
        }
        record = createRecordController(
            audio, recorder, folder, FakeCallMonitor(), player, FakeRecordingSharer(), scope, dispatcher,
            postToMain = { it() }, editEngine = FakeEditEngine(), previewFile = preview, importEngine = importing,
            importCopies = temporary.newFolder("copies"), importDispatcher = dispatcher, mixEngine = mixing,
        )
        mixer = record.mixer
        player.durationMs = 10_000
        audio.setForeground(true)
        audio.setMicPermission(true)
        record.start()
        run()
        first = recording(FIRST)
        mixer.show()
        mixer.add(first)
        run()
    }

    private val mixFile: File get() = preview.resolveSibling("mix.wav")

    private fun run() = scope.runCurrent()

    private fun recording(name: String): Recording = record.recordings.value!!.single { it.name == name }

    private fun names(): List<String> = record.recordings.value!!.map { it.name }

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
    fun theMixIsBlockedFromTheTapOnRecordUntilTheTakeIsSaved() {
        mixer.play()
        run()
        player.positionMs = 2000
        record.record()
        assertTrue(state.blocked)
        assertFalse(state.playing)
        assertFalse(player.playing)
        assertEquals(2000, mixer.positionMs.value)
        hear()
        assertTrue(state.blocked)
        record.stop()
        assertTrue(state.blocked)
        run()
        assertFalse(state.blocked)
        assertEquals(1, state.sounds.size)
        assertEquals(2000, mixer.positionMs.value)
        assertEquals(3, names().size)
    }

    @Test
    fun aTakeDuringAPreparationStartsAfterOneStep() {
        mixing.steps = 100
        mixing.onStep = { taken ->
            if (taken == 0) {
                record.record()
            }
        }
        mixer.play()
        run()
        assertEquals(1, mixing.stepsTaken)
        assertFalse(state.playing)
        assertFalse(mixFile.exists())
        hear()
        assertEquals(1, recorder.starts)
    }

    @Test
    fun aTakeDuringASaveGivesBoth() {
        mixing.steps = 5
        mixer.save()
        record.record()
        assertTrue(state.blocked)
        assertTrue(state.saving)
        run()
        assertEquals("Mix", state.savedAs)
        assertEquals(5, mixing.stepsTaken)
        assertFalse(state.saving)
        hear()
        stopTake()
        assertEquals(4, names().size)
    }

    @Test
    fun leavingTheAppPausesTheMixAndASaveGoesOn() {
        mixer.play()
        run()
        record.setForeground(false)
        assertFalse(state.playing)
        assertFalse(player.playing)
        record.setForeground(true)
        run()
        assertFalse("never by itself", state.playing)
        mixer.save()
        record.setForeground(false)
        run()
        assertEquals("Mix", state.savedAs)
    }

    @Test
    fun leavingTheAppDuringAPreparationGivesItUp() {
        mixing.steps = 100
        mixing.onStep = { taken ->
            if (taken == 0) {
                record.setForeground(false)
            }
        }
        mixer.play()
        run()
        assertEquals(1, mixing.stepsTaken)
        assertEquals(1, mixing.closes)
        assertFalse(state.playing)
        assertFalse(mixFile.exists())
        assertNull(player.file)
    }

    @Test
    fun editLeavesTheMixWhichStays() {
        mixer.play()
        run()
        record.edit(first)
        assertFalse(mixer.shown.value)
        assertFalse(state.playing)
        run()
        assertNotNull(record.editor.state.value)
        record.editor.leave()
        run()
        assertNull(record.editor.state.value)
        assertEquals(1, state.sounds.size)
        mixer.show()
        mixer.play()
        run()
        assertEquals(mixFile, player.file)
        assertTrue(player.playing)
    }

    @Test
    fun anImportThatOpensItsCopyLeavesTheMix() {
        record.importer.start(FakePickedSound("song.mp3"))
        run()
        assertNotNull(record.editor.recording.value)
        assertFalse(mixer.shown.value)
        assertEquals(1, state.sounds.size)
    }

    @Test
    fun aRecordingOfTheMixKeepsItsFileUntilItIsRemoved() {
        record.rename(first, "other")
        record.delete(first)
        run()
        assertTrue(first.file.exists())
        record.rename(recording(SECOND), "other")
        run()
        assertEquals(setOf(FIRST, "other"), names().toSet())
        mixer.remove(state.sounds.single().id)
        record.delete(first)
        run()
        assertFalse(first.file.exists())
    }
}

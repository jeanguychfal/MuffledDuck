package com.muffledduck.app

import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.fakes.FakeCallMonitor
import com.muffledduck.app.fakes.FakeFilePlayer
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.fakes.FakeToneEngine
import com.muffledduck.app.fakes.FakeTunerEngine
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.record.TakePhase
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The shared controllers, compiled by the PC's build: a take through the fakes. */
class SharedLogicTest {
    private val folder: File = Files.createTempDirectory("recordings").toFile()
    private val tuner = FakeTunerEngine()
    private val recorder = FakeRecorderEngine()
    private val audio =
        AudioController(tuner, FakeToneEngine(), CoroutineScope(Dispatchers.Unconfined), autoPoll = false)
    private val record: RecordController = createRecordController(
        audio, recorder, folder, FakeCallMonitor(), FakeFilePlayer(), FakeRecordingSharer(),
        CoroutineScope(Dispatchers.Unconfined),
        engineDispatcher = Dispatchers.Unconfined, postToMain = { it() },
    )

    @Before
    fun openApp() {
        record.start()
        audio.setForeground(true)
        audio.setMicPermission(true)
    }

    @After
    fun deleteFolder() {
        folder.deleteRecursively()
    }

    @Test
    fun aTakeIsSavedAsAWavInTheFolder() {
        record.record()
        assertTrue(tuner.running)
        recorder.hear(2000)
        record.pollOnce(0)
        assertEquals(TakePhase.Recording, record.state.value.phase)
        assertEquals(2, record.state.value.elapsedSeconds)

        record.stop()

        assertEquals(TakePhase.Idle, record.state.value.phase)
        assertNull(record.state.value.notice)
        val saved = checkNotNull(record.recordings.value).single()
        assertEquals(2000L, saved.durationMs)
        assertEquals(listOf(saved.name + ".wav"), folder.list()?.toList())
    }

    @Test
    fun leavingTheAppSavesTheTake() {
        record.record()
        recorder.hear(1000)
        record.pollOnce(0)

        record.setForeground(false)
        audio.setForeground(false)

        assertEquals(TakePhase.Idle, record.state.value.phase)
        assertEquals(1000L, checkNotNull(record.recordings.value).single().durationMs)
    }
}

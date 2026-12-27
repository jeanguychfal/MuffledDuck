package com.muffledduck.app

import com.muffledduck.app.record.RecordController
import com.muffledduck.app.record.TakePhase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The shared controllers, compiled by the PC's build: a take through the fakes. */
class SharedLogicTest {
    private val rig = TestRig()
    private val folder = rig.folder
    private val tuner = rig.tuner
    private val recorder = rig.recorder
    private val audio = rig.audio
    private val record: RecordController = rig.create()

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

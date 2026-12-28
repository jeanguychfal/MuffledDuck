package com.muffledduck.app.wiring

import com.muffledduck.app.TestRig
import com.muffledduck.app.audio.AudioNeed
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.projects.ProjectEntry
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

/**
 * What one controller does to another, with the engines that the app has when it gives none. The audio-control thread
 * is a test dispatcher: what is asked of it happens at [run]. The main thread is the test itself.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AppControllersTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val scope = TestScope(StandardTestDispatcher())
    private val dispatcher = StandardTestDispatcher(scope.testScheduler)
    private val rig = TestRig(scope, dispatcher) { temporary.newFolder(it) }
    private val engine = rig.recorder
    private val lines = mutableListOf<String>()

    private lateinit var controllers: AppControllers

    @Before
    fun setUp() {
        controllers = AppControllers(
            rig.audio, engine, rig.folder, rig.calls, rig.player, rig.sharer, scope, dispatcher, { it() },
            log = lines::add,
        )
        rig.audio.setForeground(true)
        rig.audio.setMicPermission(true)
        rig.audio.setNeeds(setOf(AudioNeed.InputLevel))
        run()
    }

    private fun run() = scope.runCurrent()

    private fun advance(ms: Long) {
        scope.advanceTimeBy(ms)
        run()
    }

    private fun poll() {
        controllers.record.pollOnce(0)
        run()
    }

    private fun file(name: String, durationMs: Long) {
        FakeRecorderEngine.writeWav(File(rig.folder, name), durationMs)
    }

    private fun recording(name: String): Recording =
        controllers.record.recordings.value.orEmpty().single { it.name == name }

    /** Record, then a second of sound, so that the take is in the Recording phase. */
    private fun startRecording() {
        controllers.record.record()
        advance(500) // the longest wait before the engine starts
        engine.hear(1000)
        poll()
        assertEquals(TakePhase.Recording, controllers.record.state.value.phase)
    }

    @Test
    fun theAppGivesTheStoreAndTheTakesTheSameLog() {
        file("2026-12-22 14.30.05.wav.part", 2000)
        controllers.start()
        rig.calls.active = true
        controllers.record.record()
        run()
        assertEquals("recovery: 1 kept, 0 without sound", lines.first())
        assertTrue("$lines", lines.last().startsWith("take ended: refused: call, "))
        assertEquals(2, lines.size)
    }

    @Test
    fun byDefaultNothingCanBeOpenedInTheWindowAndATakeStartsBesideIt() {
        file("old.wav", 3000)
        controllers.start()
        run()
        controllers.tracks.open(recording("old"))
        run()
        assertEquals(listOf("old"), controllers.tracks.state.value.cannotOpen)
        assertTrue(controllers.tracks.state.value.tracks.isEmpty())
        controllers.record.record()
        assertEquals(TakePhase.Starting, controllers.record.state.value.phase)
        assertTrue(controllers.tracks.state.value.blocked)
        advance(500)
        engine.hear(1000)
        poll()
        controllers.record.stop()
        run()
        assertFalse(controllers.tracks.state.value.blocked)
    }

    @Test
    fun theWindowOpensNothingDuringATake() {
        file("old.wav", 3000)
        controllers.start()
        run()
        startRecording()
        controllers.tracks.open(recording("old"))
        run()
        assertTrue(controllers.tracks.state.value.tracks.isEmpty())
        assertFalse(controllers.tracks.state.value.opening)
        assertTrue(controllers.tracks.state.value.cannotOpen.isEmpty())
    }

    @Test
    fun bothListsAreShownInOnePostAtStart() {
        file("old.wav", 3000)
        val posted = mutableListOf<() -> Unit>()
        val other = rig.create(engineDispatcher = dispatcher, postToMain = { posted.add(it) }, withProjects = true)
        other.start()
        run()
        assertNull(other.record.recordings.value)
        assertNull(other.projects.state.value.projects)
        posted.single().invoke()
        assertEquals(listOf("old"), other.record.recordings.value?.map { it.name })
        assertEquals(emptyList<ProjectEntry>(), other.projects.state.value.projects)
    }
}

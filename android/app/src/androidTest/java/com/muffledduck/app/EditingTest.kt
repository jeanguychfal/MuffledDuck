package com.muffledduck.app

import android.Manifest
import android.content.pm.ActivityInfo
import android.util.Log
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.UiDevice
import com.muffledduck.app.audio.InputSource
import com.muffledduck.app.edit.EditPhase
import com.muffledduck.app.edit.EditState
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.TakePhase
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The editor through the whole app, on a device: the real library, files and player. The takes are of the built-in
 * test tone, so that their sound does not depend on the emulator's microphone.
 */
@RunWith(AndroidJUnit4::class)
class EditingTest {
    @get:Rule
    val permission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    @get:Rule
    val compose = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app: MuffledDuckApplication = ApplicationProvider.getApplicationContext()
    private val audio get() = app.toolContext.audio
    private val record get() = app.toolContext.record
    private val editor get() = record.editor
    private val device: UiDevice = UiDevice.getInstance(instrumentation)
    private val folder = File(app.filesDir, "recordings")
    private val preview = File(app.cacheDir, "preview.wav")

    /** What was in the folder before the test: the app is one for all the tests, and so are its files. */
    private var filesBefore = emptySet<String>()

    private fun onMain(work: () -> Unit) = instrumentation.runOnMainSync(work)

    private fun files(): Set<String> = folder.list().orEmpty().toSet()

    @Before
    fun setUp() {
        onMain { record.dismissNotice() }
        folder.mkdirs()
        filesBefore = files()
    }

    @After
    fun tearDown() {
        onMain {
            editor.discard()
            record.stop()
        }
        // After a failure the test tone may still be the input: no waiting for Compose here.
        poll("the take is over") { record.state.value.phase == TakePhase.Idle }
        onMain {
            audio.setInput(InputSource.Microphone)
            record.recordings.value.orEmpty().filter { it.file.name !in filesBefore }.forEach { record.delete(it) }
            record.dismissNotice()
        }
    }

    /** As in RecordingLifecycleTest: the Compose test clock must run for a click to be followed by anything. */
    private fun waitUntil(what: String, timeoutMs: Long = 10_000, condition: () -> Boolean) {
        poll(what, timeoutMs) {
            compose.waitForIdle()
            condition()
        }
    }

    /**
     * Without waiting for Compose: while the editor plays, a slow emulator redraws the cursor without a pause, and
     * Compose is idle only once the sound has ended.
     */
    private fun poll(what: String, timeoutMs: Long = 10_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) {
                "timed out waiting for: $what (editor ${editor.state.value}, playback ${record.playback.state.value}, " +
                    "audio ${audio.status.value}, in front ${device.currentPackageName})"
            }
            Thread.sleep(50)
        }
    }

    /** False too while the screen is being recreated. */
    private fun exists(tag: String): Boolean =
        compose.onAllNodesWithTag(tag).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()

    private fun tap(tag: String, what: String, done: () -> Boolean) {
        compose.onNodeWithTag(tag).performClick()
        waitUntil("$what, after a tap on $tag", condition = done)
    }

    private fun state(): EditState = editor.state.value!!

    private fun openRecordTab(): ActivityScenario<MainActivity> {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        waitUntil("the window in front") {
            var focused = false
            scenario.onActivity { focused = it.hasWindowFocus() }
            focused
        }
        waitUntil("the input") { audio.status.value.inputRunning }
        tap("nav_record", "the Record tab") { exists("tool_record") }
        return scenario
    }

    /**
     * A take of the test tone, of at least [seconds], made by the app. The tone moves the level meter at every frame,
     * so that Compose is never idle while it is the input of the Record tab: the take is made without the screen, and
     * the microphone, silent on the emulator, is the input again before Compose is asked anything.
     */
    private fun recordTheTestTone(seconds: Int): Recording {
        val startsBefore = audio.status.value.startCount
        onMain { audio.setInput(InputSource.TestTone(440f)) }
        poll("the test tone") { audio.status.value.inputRunning && audio.status.value.startCount > startsBefore }
        onMain { record.record() }
        poll("$seconds s of sound", timeoutMs = seconds * 1000L + 20_000) {
            record.state.value.elapsedSeconds >= seconds
        }
        onMain { record.stop() }
        poll("the take saved") { record.state.value.phase == TakePhase.Idle }
        onMain { audio.setInput(InputSource.Microphone) }
        val added = files() - filesBefore
        assertEquals("one new file: $added", 1, added.size)
        return record.recordings.value!!.first { it.file.name == added.single() }
    }

    private fun openEditor(recording: Recording) {
        waitUntil("the recording in the list") { exists("menu_${recording.name}") }
        tap("menu_${recording.name}", "the menu") { exists("menu_edit") }
        tap("menu_edit", "the Edit tab with the editor and its waveform") {
            exists("tool_edit") && editor.state.value?.phase == EditPhase.Ready && exists("waveform")
        }
    }

    /** A drag with a finger across the middle of the waveform, from one quarter of its width to three. */
    private fun selectByDragging() {
        compose.onNodeWithTag("waveform").performTouchInput {
            swipe(Offset(width * 0.25f, height / 2f), Offset(width * 0.75f, height / 2f), 300)
        }
        waitUntil("a selection") { editor.state.value?.selection != null }
    }

    private fun rotate(scenario: ActivityScenario<MainActivity>, orientation: Int, layout: String) {
        scenario.onActivity { it.requestedOrientation = orientation }
        waitUntil("$layout with the editor") { exists(layout) && exists("editor") }
    }

    /** The frames of a mono 24-bit file written by the app. */
    private fun framesOf(file: File): Long = (file.length() - 44) / 3

    @Test
    fun aTakeIsEditedHeardAndSavedAsANewRecording() {
        openRecordTab().use { scenario ->
            val take = recordTheTestTone(seconds = 4)
            val original = take.file.readBytes()

            openEditor(take)
            waitUntil("the microphone off in the editor") { !audio.status.value.inputRunning }
            val length = state().numFrames
            val rate = state().sampleRate

            selectByDragging()
            val dragged = state().selection!!
            val selected = dragged.end - dragged.first
            assertTrue("$selected of $length frames", selected > length / 4 && selected < length * 3 / 4)
            tap("edit_trim", "the trim") { state().edits == 1 && !state().busy }
            assertEquals(selected, state().numFrames)

            // Back asks, and the question and the edits survive a rotation.
            device.pressBack()
            waitUntil("the question") { exists("discard_dialog") }
            val asking = state()
            rotate(scenario, ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, "layout_landscape")
            waitUntil("the question in landscape") { exists("discard_dialog") }
            assertEquals(asking, state())
            tap("discard_cancel", "no question") { !exists("discard_dialog") }
            rotate(scenario, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, "layout_portrait")

            onMain { editor.select(FrameRange(0, state().numFrames / 4)) }
            tap("edit_fade_in", "the fade") { state().edits == 2 && !state().busy }
            tap("edit_undo", "the undo") { state().edits == 1 && !state().busy }

            // Only the selection is heard, the cursor follows, and it ends where it started.
            val part = FrameRange(selected / 4, selected)
            onMain { editor.select(part) }
            // What happens while it plays is collected, as it may be over when Compose lets the test go on.
            val cursors = Collections.synchronizedSet(mutableSetOf<Long>())
            val heardMs = AtomicLong()
            val watching = CoroutineScope(Dispatchers.Unconfined)
            watching.launch { editor.state.collect { state -> state?.let { cursors.add(it.cursor) } } }
            watching.launch { record.playback.state.collect { if (it.playing) heardMs.set(it.durationMs) } }
            compose.onNodeWithTag("play_${take.name}").performClick()
            poll("the selection heard to its end") { heardMs.get() > 0 && !state().playing }
            watching.cancel()
            val expectedMs = (part.end - part.first) * 1000 / rate
            assertEquals(expectedMs.toDouble(), heardMs.get().toDouble(), 50.0)
            assertNull(state().problem)
            assertEquals(part.first, state().cursor)
            Log.i("MuffledDuck", "${cursors.size} positions of the cursor in $expectedMs ms")
            assertTrue("the cursor did not follow: $cursors", cursors.size > 3)

            tap("editor_save", "the first screen") { editor.state.value == null && exists("edit_list") }
            val saved = record.recordings.value!!.first()
            assertEquals("${take.name} edited", saved.name)
            assertEquals(File(folder, "${take.name} edited.wav"), saved.file)
            assertEquals(selected, framesOf(saved.file))
            assertArrayEquals("the original has changed", original, take.file.readBytes())
            waitUntil("the preview deleted") { !preview.exists() }
            assertTrue(files().toString(), files().none { it.endsWith(".saving") })
            waitUntil("the saved recording on the first screen") { exists("edit_row_${saved.name}") }
            tap("nav_record", "the Record tab") { exists("tool_record") }
            waitUntil("the saved recording in the list") { exists("recording_${saved.name}") }
            waitUntil("the meter's microphone") { audio.status.value.inputRunning }
        }
    }

    /** A mono 24-bit file of [frames] of silence, with the header that the library writes. */
    private fun silence(file: File, frames: Long) {
        val dataSize = (frames * 3).toInt()
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVE".toByteArray())
        header.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(48_000)
        header.putInt(48_000 * 3).putShort(3).putShort(24)
        header.put("data".toByteArray()).putInt(dataSize)
        RandomAccessFile(file, "rw").use {
            it.write(header.array())
            it.setLength(44L + dataSize)
        }
    }

    @Test
    fun leavingTheAppDuringTheSaveOfTwoMinutesLeavesACompleteRecording() {
        val frames = 120L * 48_000
        silence(File(folder, "two minutes.wav"), frames)
        openRecordTab().use {
            // The list is read again, as at the start of the app.
            onMain { record.start() }
            waitUntil("the file in the list") { record.recordings.value.orEmpty().any { it.name == "two minutes" } }
            openEditor(record.recordings.value!!.first { it.name == "two minutes" })
            onMain { editor.select(FrameRange(0, frames)) }
            tap("edit_fade_out", "the fade") { state().edits == 1 && !state().busy }

            compose.onNodeWithTag("editor_save").performClick()
            device.pressHome()
            poll("the app left") { device.currentPackageName != app.packageName }
            waitUntil("the save over", timeoutMs = 30_000) { editor.state.value == null }

            val saved = File(folder, "two minutes edited.wav")
            assertEquals(frames, framesOf(saved))
            assertNotNull(record.recordings.value!!.firstOrNull { it.file == saved })
            assertTrue(files().toString(), files().none { it.endsWith(".saving") })

            device.executeShellCommand(
                "am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n ${app.packageName}/.MainActivity",
            )
            // The Edit tab, where the save was made, uses no microphone.
            waitUntil("the app in front again") {
                device.currentPackageName == app.packageName && exists("edit_list")
            }
            waitUntil("the saved recording on screen") { exists("edit_row_two minutes edited") }
            assertFalse("the microphone runs on the Edit tab", audio.status.value.inputRunning)
            tap("nav_record", "the Record tab, with its microphone") {
                exists("recording_two minutes edited") && audio.status.value.inputRunning
            }
        }
    }
}

package com.muffledduck.app

import android.Manifest
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.util.Log
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.UiDevice
import com.muffledduck.app.record.RecordNotice
import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.TakePhase
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Recording through the whole app, on a device: its own microphone, files, player and share sheet. A take belongs
 * to the app: rotating and changing tab do not touch it, leaving the app and a call end it.
 */
@RunWith(AndroidJUnit4::class)
class RecordingLifecycleTest {
    @get:Rule
    val permission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    @get:Rule
    val compose = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app: MuffledDuckApplication = ApplicationProvider.getApplicationContext()
    private val audio get() = app.toolContext.audio
    private val record get() = app.toolContext.record
    private val device: UiDevice = UiDevice.getInstance(instrumentation)
    private val phone: AudioManager = app.getSystemService(AudioManager::class.java)
    private val folder = File(app.filesDir, "recordings")

    /** What was in the folder before the test: the app is one for all the tests, and so are its files. */
    private var filesBefore = emptySet<String>()

    private fun onMain(work: () -> Unit) = instrumentation.runOnMainSync(work)

    private fun files(): Set<String> = folder.list().orEmpty().toSet()

    private fun newFiles(): Set<String> = files() - filesBefore

    @Before
    fun setUp() {
        onMain { record.dismissNotice() }
        filesBefore = files()
    }

    @After
    fun tearDown() {
        phone.mode = AudioManager.MODE_NORMAL
        onMain { record.stop() }
        waitUntil("the take is over") { record.state.value.phase == TakePhase.Idle }
        onMain {
            record.recordings.value.orEmpty().filter { it.file.name !in filesBefore }.forEach { record.delete(it) }
            record.dismissNotice()
        }
    }

    /**
     * Waits for the app to reach a state. Compose tests drive the UI with a test clock: let it run
     * (waitForIdle) on every check, or a click's recomposition would never happen while we wait.
     */
    private fun waitUntil(what: String, timeoutMs: Long = 10_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            compose.waitForIdle()
            if (condition()) {
                return
            }
            check(System.currentTimeMillis() < deadline) {
                "timed out waiting for: $what (audio ${audio.status.value}, take ${record.state.value}, " +
                    "playback ${record.playback.state.value}, in front ${device.currentPackageName})"
            }
            Thread.sleep(50)
        }
    }

    /** False too while the screen is being recreated. */
    private fun exists(tag: String): Boolean =
        compose.onAllNodesWithTag(tag).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()

    /** Taps, and waits until the tap has worked: [done] tells what it should change. */
    private fun tap(tag: String, what: String, done: () -> Boolean) {
        compose.onNodeWithTag(tag).performClick()
        waitUntil("$what, after a tap on $tag", condition = done)
    }

    /** Starts the app and opens the Record tab, once its window can be touched and its microphone runs. */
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

    private fun startTake(forSeconds: Int) {
        tap("record_button", "a take") { record.state.value.phase != TakePhase.Idle }
        waitUntil("$forSeconds s of sound", timeoutMs = forSeconds * 1000L + 10_000) {
            val state = record.state.value
            state.phase == TakePhase.Recording && state.elapsedSeconds >= forSeconds
        }
    }

    /** The one take that the test made: in the folder, and in the list. */
    private fun theNewTake(): Recording {
        val added = newFiles()
        assertEquals("one new file: $added", 1, added.size)
        assertTrue("a finished file: $added", added.single().endsWith(".wav"))
        val take = record.recordings.value!!.first()
        assertEquals("first in the list", added.single(), take.file.name)
        return take
    }

    private fun rotate(scenario: ActivityScenario<MainActivity>, orientation: Int, layout: String) {
        scenario.onActivity { it.requestedOrientation = orientation }
        waitUntil("$layout on the Record tab") { exists(layout) && exists("tool_record") }
    }

    @Test
    fun aTakeGoesThroughRotationAndEveryTabThenIsPlayedAndShared() {
        openRecordTab().use { scenario ->
            val starts = audio.status.value.startCount
            var shownSeconds = 0
            val watching = CoroutineScope(Dispatchers.Unconfined)
            watching.launch { record.state.collect { shownSeconds = maxOf(shownSeconds, it.elapsedSeconds) } }
            startTake(forSeconds = 1)

            rotate(scenario, ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, "layout_landscape")
            rotate(scenario, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, "layout_portrait")
            for (tool in listOf("tuner", "spectrum", "piano", "settings")) {
                tap("nav_$tool", "the $tool tab, with the strip") { exists("tool_$tool") && exists("record_strip") }
                assertEquals("the take on the $tool tab", TakePhase.Recording, record.state.value.phase)
            }
            val before = record.state.value.elapsedSeconds
            waitUntil("the time still counting") { record.state.value.elapsedSeconds > before + 1 }
            assertEquals("the microphone was restarted during the take", starts, audio.status.value.startCount)

            tap("record_strip_stop", "the take saved") { record.state.value.phase == TakePhase.Idle }
            watching.cancel()
            assertNull(record.state.value.notice)
            val take = theNewTake()
            val seconds = take.durationMs!! / 1000.0
            Log.i("MuffledDuck", "take: $seconds s, $shownSeconds s shown, ${take.sizeBytes} bytes")
            assertTrue("$seconds s in the file, $shownSeconds s shown", abs(seconds - shownSeconds) <= 1.0)

            tap("nav_record", "the take in the list") { exists("recording_${take.name}") }
            waitUntil("the meter's microphone") { audio.status.value.inputRunning }

            val play = "play_${take.name}"
            tap(play, "playback") { record.playback.state.value.playing }
            waitUntil("the microphone off while playing") { !audio.status.value.inputRunning }
            waitUntil("the position moving") { record.playback.state.value.positionMs > 500 }
            tap(play, "the pause") { !record.playback.state.value.playing }
            assertFalse(record.playback.state.value.failed)
            waitUntil("the microphone on again") { audio.status.value.inputRunning }

            compose.onNodeWithTag("menu_${take.name}").performClick()
            tap("menu_share", "the share sheet in front") {
                val front = device.currentPackageName // null between two windows
                front != null && front != app.packageName
            }
            Log.i("MuffledDuck", "shared to ${device.currentPackageName}")
            device.pressBack()
            waitUntil("the app in front again") { device.currentPackageName == app.packageName }
            assertEquals(take.name, theNewTake().name)
        }
    }

    @Test
    fun homeEndsATakeWhichIsInTheListOnReturn() {
        openRecordTab().use {
            startTake(forSeconds = 2)
            device.pressHome()
            waitUntil("the take saved") { record.state.value.phase == TakePhase.Idle }
            val take = theNewTake()
            assertTrue("${take.durationMs} ms", take.durationMs!! >= 2000)
            assertNull("the user left: no notice", record.state.value.notice)
            waitUntil("the microphone off") { !audio.status.value.inputRunning }

            // Back to the app as from its icon: the same screen, not a second one.
            device.executeShellCommand(
                "am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n ${app.packageName}/.MainActivity",
            )
            // The screen of a stopped app can still be found: first the app is in front, with its microphone.
            waitUntil("the app in front again") {
                device.currentPackageName == app.packageName && audio.status.value.inputRunning
            }
            waitUntil("the take on screen") { exists("recording_${take.name}") }
            assertFalse(exists("record_notice"))
        }
    }

    /** MODIFY_AUDIO_SETTINGS, for setting the mode as a call does, is in the debug manifest only. */
    private fun startACall() {
        phone.mode = AudioManager.MODE_IN_COMMUNICATION
        waitUntil("the call") { phone.mode == AudioManager.MODE_IN_COMMUNICATION }
    }

    @Test
    fun aCallEndsATakeAndRefusesANewOne() {
        openRecordTab().use {
            startTake(forSeconds = 1)
            startACall()
            waitUntil("the take ended by the call") { record.state.value.phase == TakePhase.Idle }
            val take = theNewTake()
            assertEquals(RecordNotice.StoppedEarly(take.name), record.state.value.notice)
            waitUntil("the notice") { exists("record_notice") }
            tap("record_notice_ok", "no notice") { !exists("record_notice") }

            // Android gives the mode up by itself after a few seconds without a call's sound.
            startACall()
            tap("record_button", "the refusal") { record.state.value.notice == RecordNotice.CouldNotStart }
            waitUntil("the notice") { exists("record_notice") }
            assertEquals(TakePhase.Idle, record.state.value.phase)
            assertEquals("nothing more in the folder", take.name, theNewTake().name)
        }
    }
}

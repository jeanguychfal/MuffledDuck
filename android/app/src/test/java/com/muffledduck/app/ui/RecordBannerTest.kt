package com.muffledduck.app.ui

import android.app.Application
import androidx.compose.material3.Text
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
import com.muffledduck.app.AppForeground
import com.muffledduck.app.R
import com.muffledduck.app.audio.AudioNeed
import com.muffledduck.app.audio.InputSource
import com.muffledduck.app.createRecordController
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.record.TakePhase
import java.io.File
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.TimeZone
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What the recording adds around the tools (strip, notices, screen on, banner text, Input disabled) and how the
 * app wires it. The Record tab is stood in for by a tool that needs the input level.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = AppShellTest.PORTRAIT)
class RecordBannerTest {
    /** Frames that come when the test says so. */
    private class ManualFrames : MonotonicFrameClock {
        private var waiting: ((Long) -> Unit)? = null
        val isWaitedFor: Boolean get() = waiting != null

        override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R =
            suspendCancellableCoroutine { continuation ->
                waiting = { nanos -> continuation.resume(onFrame(nanos)) }
                continuation.invokeOnCancellation { waiting = null }
            }

        fun frame(nanos: Long = 0) {
            val current = checkNotNull(waiting) { "nothing waits for a frame" }
            waiting = null
            current(nanos)
        }
    }

    @get:Rule
    val compose = createComposeRule()

    private val app = TestApp()
    private val keepOn = mutableListOf<Boolean>()

    private val levelTool = Tool(
        id = "level",
        title = R.string.tool_tuner,
        icon = R.drawable.ic_tool_tuner,
        needs = setOf(AudioNeed.InputLevel),
        hasSettingsSheet = false,
        portrait = { Text("the level") },
        landscape = { Text("the level") },
    )

    private fun show() {
        compose.setContent {
            MuffledDuckApp(
                app.context,
                onRequestMicPermission = {},
                tools = ToolRegistry.tools + levelTool,
                onKeepScreenOn = { keepOn.add(it) },
            )
        }
        compose.waitForIdle()
    }

    private fun openTab(id: String) {
        compose.onNodeWithTag("nav_$id").performClick()
        compose.waitForIdle()
    }

    private fun hear(totalMs: Long) {
        app.recorder.hear(totalMs)
        app.record.pollOnce(0)
        compose.waitForIdle()
    }

    private fun addRecording(name: String) {
        FakeRecorderEngine.writeWav(File(app.folder, name), 3000)
    }

    private fun play() {
        app.record.playback.play(app.record.recordings.value!!.first())
        compose.waitForIdle()
    }

    private val couldNotStart =
        "Recording could not start. Check that no call is using the microphone and that the phone has free space."

    private fun failToRecord() {
        app.calls.active = true
        app.record.record()
        compose.waitForIdle()
    }

    // The strip.

    @Test
    fun theOtherTabsShowTheTimeOfTheTake() {
        show()
        compose.onNodeWithTag("record_strip").assertDoesNotExist()
        app.record.record()
        hear(42_500)
        for (id in listOf("tuner", "spectrum", "piano", "settings")) {
            openTab(id)
            compose.onNodeWithText("Recording 0:42").assertIsDisplayed()
        }
        openTab("level")
        compose.onNodeWithTag("record_strip").assertDoesNotExist()
        openTab("tuner")
        hear(605_000)
        compose.onNodeWithText("Recording 10:05").assertIsDisplayed()
    }

    @Test
    fun theStripStopSavesTheTake() {
        show()
        app.record.record()
        hear(1000)
        compose.onNodeWithTag("record_strip_stop").performClick()
        compose.waitForIdle()
        assertEquals(TakePhase.Idle, app.record.state.value.phase)
        assertEquals(1, app.recorder.finishes)
        assertEquals(1, app.record.recordings.value!!.size)
        compose.onNodeWithTag("record_strip").assertDoesNotExist()
    }

    @Test
    fun theStripStopWaitsForTheFirstSound() {
        show()
        app.record.record()
        compose.waitForIdle()
        compose.onNodeWithText("Recording 0:00").assertIsDisplayed()
        compose.onNodeWithTag("record_strip_stop").assertIsNotEnabled()
        hear(10)
        compose.onNodeWithTag("record_strip_stop").assertIsEnabled()
    }

    @Test
    fun theStripTakesThePlaceOfTheMicrophoneBanner() {
        show()
        app.record.record()
        hear(10)
        app.audio.setMicPermission(false)
        compose.waitForIdle()
        compose.onNodeWithTag("record_strip").assertIsDisplayed()
        compose.onNodeWithTag("mic_banner").assertDoesNotExist()
        openTab("level")
        compose.onNodeWithTag("mic_banner").assertIsDisplayed()
    }

    // The notices.

    @Test
    fun aTakeThatEndedEarlyIsToldOnAnyTabUntilOk() {
        show()
        app.record.record()
        hear(1000)
        app.recorder.endByItself()
        app.record.pollOnce(0)
        compose.waitForIdle()
        val name = app.record.recordings.value!!.single().name
        val text = "Recording stopped early. Saved as $name."
        for (id in listOf("tuner", "level", "settings")) {
            openTab(id)
            compose.onNodeWithText(text).assertIsDisplayed()
        }
        compose.onNodeWithText("OK").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("record_notice").assertDoesNotExist()
    }

    @Test
    fun aTakeThatCouldNotStartIsToldInPlaceOfTheMicrophoneBanner() {
        app.audio.setMicPermission(false)
        show()
        failToRecord()
        compose.onNodeWithText(couldNotStart).assertIsDisplayed()
        compose.onNodeWithTag("mic_banner").assertDoesNotExist()
        compose.onNodeWithTag("record_notice_ok").performClick()
        compose.waitForIdle()
        compose.onNodeWithText(couldNotStart).assertDoesNotExist()
        compose.onNodeWithTag("mic_banner").assertIsDisplayed()
    }

    // The banner text, the Input choice, the screen.

    @Test
    fun theRecordTabSaysThatRecordingNeedsTheMicrophone() {
        app.audio.setMicPermission(false)
        show()
        compose.onNodeWithText("The tuner needs the microphone.").assertIsDisplayed()
        openTab("level")
        compose.onNodeWithText("Recording needs the microphone.").assertIsDisplayed()
        compose.onNodeWithTag("mic_allow").assertIsDisplayed()
    }

    @Test
    fun theInputCannotBeChangedDuringATake() {
        app.audio.setInput(InputSource.TestTone(440f))
        show()
        openTab("settings")
        fun inputs() = listOf("input_microphone", "input_test_tone", "test_tone_slider").map { compose.onNodeWithTag(it) }
        inputs().forEach { it.assertIsEnabled() }
        app.record.record()
        compose.waitForIdle()
        inputs().forEach { it.assertIsNotEnabled() }
        hear(10)
        inputs().forEach { it.assertIsNotEnabled() }
        compose.onNodeWithTag("record_strip_stop").performClick()
        compose.waitForIdle()
        inputs().forEach { it.performScrollTo().assertIsEnabled() }
    }

    @Test
    fun theScreenStaysOnDuringATake() {
        show()
        assertEquals(listOf(false), keepOn)
        app.record.record()
        compose.waitForIdle()
        assertEquals(listOf(false, true), keepOn)
        hear(2000)
        app.record.stop()
        compose.waitForIdle()
        assertEquals(listOf(false, true, false), keepOn)
    }

    @Test
    fun theScreenStaysOnWhilePlaying() {
        addRecording("old.wav")
        app.record.start()
        show()
        play()
        assertEquals(listOf(false, true), keepOn)
        app.record.playback.pause()
        compose.waitForIdle()
        assertEquals(listOf(false, true, false), keepOn)
    }

    // The tab.

    @Test
    fun theRecordTabOpensTheMicrophoneOnceInPlaceOfTheTestTone() {
        app.audio.setInput(InputSource.TestTone(440f))
        show()
        openTab("settings")
        val starts = app.tuner.startCount
        openTab("level")
        assertEquals(InputSource.Microphone, app.audio.inputSource.value)
        assertNull(app.tuner.usingTestTone)
        assertEquals(starts + 1, app.tuner.startCount)
    }

    @Test
    fun leavingTheRecordTabPausesPlaybackWithoutOpeningTheMicrophone() {
        addRecording("old.wav")
        app.record.start()
        show()
        openTab("level")
        play()
        assertTrue(app.player.playing)
        val starts = app.tuner.startCount
        openTab("settings")
        assertFalse(app.player.playing)
        assertFalse(app.tuner.running)
        assertEquals(starts, app.tuner.startCount)
    }

    // The wiring of the application.

    private val frames = ManualFrames()

    private fun foreground() =
        AppForeground(app.audio, app.record, CoroutineScope(Dispatchers.Unconfined), frames, Dispatchers.Unconfined)

    @Test
    fun theAppRecoversTheInterruptedTakesWhenItStarts() {
        addRecording("cut.wav.part")
        foreground()
        assertEquals(listOf("cut"), app.record.recordings.value?.map { it.name })
    }

    @Test
    fun theRecordingIsPolledOncePerFrameInTheForeground() {
        val wiring = foreground()
        assertFalse(frames.isWaitedFor)
        wiring.onEvent(Lifecycle.Event.ON_START)
        app.audio.setNeeds(setOf(AudioNeed.InputLevel))
        app.recorder.peak = 1f
        frames.frame()
        assertEquals(0f, app.record.level.value.levelDb!!, 0f)
        frames.frame(1_000_000_000)
        assertEquals(-20f, app.record.level.value.levelDb!!, 0.01f)
        wiring.onEvent(Lifecycle.Event.ON_STOP)
        assertFalse(frames.isWaitedFor)
        wiring.onEvent(Lifecycle.Event.ON_START)
        assertTrue(frames.isWaitedFor)
    }

    @Test
    fun leavingTheAppFinishesTheTakeBeforeTheMicrophoneCloses() {
        val wiring = foreground()
        app.audio.setForeground(false)
        app.audio.setNeeds(setOf(AudioNeed.InputLevel))
        assertFalse(app.tuner.running)
        wiring.onEvent(Lifecycle.Event.ON_START)
        assertTrue("the microphone follows the app", app.tuner.running)
        app.record.record()
        app.recorder.hear(1000)
        assertTrue(app.tuner.running)
        var micAtFinish = false
        app.recorder.onFinishTake = { micAtFinish = app.tuner.running }
        wiring.onEvent(Lifecycle.Event.ON_STOP)
        assertEquals(1, app.recorder.finishes)
        assertTrue(micAtFinish)
        assertFalse(app.tuner.running)
    }

    @Test
    fun theRecordingWorksOnTheGivenThread() {
        val engineThread = TestCoroutineScheduler()
        addRecording("old.wav")
        val record = createRecordController(
            app.audio, app.recorder, app.folder, app.calls, app.player, FakeRecordingSharer(),
            CoroutineScope(Dispatchers.Unconfined), StandardTestDispatcher(engineThread), postToMain = { it() },
        )
        record.start()
        assertNull(record.recordings.value)
        engineThread.runCurrent()
        record.playback.play(record.recordings.value!!.single())
        assertEquals("the file is opened on that thread too", 0, app.player.opens)
        engineThread.runCurrent()
        assertEquals(1, app.player.opens)
        record.playback.pause()
    }

    @Test
    fun aTakeIsNamedInTheTimeZoneOfItsStart() {
        val before = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Etc/GMT+12"))
            val changed = TestApp() // created in the first zone
            for (zone in listOf("Etc/GMT-14", "Etc/GMT+12")) {
                TimeZone.setDefault(TimeZone.getTimeZone(zone))
                changed.record.record()
                changed.recorder.hear(1000)
                changed.record.pollOnce(0)
                changed.record.stop()
                val starts = changed.record.recordings.value!!
                    .map { LocalDateTime.parse(it.name.take(19), DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm.ss")) }
                val now = LocalDateTime.now(ZoneId.of(zone))
                assertTrue("$zone: $starts", starts.any { Duration.between(it, now).abs() < Duration.ofMinutes(1) })
            }
        } finally {
            TimeZone.setDefault(before)
        }
    }
}

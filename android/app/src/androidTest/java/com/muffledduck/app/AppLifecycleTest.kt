package com.muffledduck.app

import android.Manifest
import android.content.pm.ActivityInfo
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
import com.muffledduck.app.audio.AudioController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The whole app on a device: the microphone follows the app, not the screens.
 * Switching tools and rotating must not restart it; background stops it; foreground restarts it.
 */
@RunWith(AndroidJUnit4::class)
class AppLifecycleTest {
    @get:Rule
    val permission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    @get:Rule
    val compose = createEmptyComposeRule()

    private val audio: AudioController
        get() = ApplicationProvider.getApplicationContext<MuffledDuckApplication>().toolContext.audio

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
            check(System.currentTimeMillis() < deadline) { "timed out waiting for: $what (status ${audio.status.value})" }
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

    /** Starts the app, and waits until its window can be touched and its microphone runs. */
    private fun launchApp(): ActivityScenario<MainActivity> {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        waitUntil("the window in front") {
            var focused = false
            scenario.onActivity { focused = it.hasWindowFocus() }
            focused
        }
        waitUntil("input running") { audio.status.value.inputRunning }
        return scenario
    }

    @Test
    fun microphoneSurvivesTabSwitchesAndRotationAndFollowsTheForeground() {
        launchApp().use { scenario ->
            val starts = audio.status.value.startCount

            // Tuner → Spectrum → Tuner: same stream.
            tap("nav_spectrum", "the Spectrum tab") { exists("tool_spectrum") }
            tap("nav_tuner", "the Tuner tab") { exists("tool_tuner") }
            assertEquals(starts, audio.status.value.startCount)

            // Rotate: the Activity is recreated, the audio is not.
            scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            compose.waitForIdle()
            Thread.sleep(1500)
            compose.onNodeWithTag("layout_landscape").assertExists()
            scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
            compose.waitForIdle()
            Thread.sleep(1500)
            compose.onNodeWithTag("layout_portrait").assertExists()
            assertEquals("rotation restarted the microphone", starts, audio.status.value.startCount)
            assertTrue(audio.status.value.inputRunning)

            // Background: stops (ProcessLifecycleOwner reports it about 0.7 s later). Foreground: restarts.
            val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            device.pressHome()
            waitUntil("input stopped in background") { !audio.status.value.inputRunning }
            // Back to the app as a user would (ActivityScenario cannot resume after Home on recent Android).
            device.executeShellCommand("am start -n com.muffledduck.app/.MainActivity")
            waitUntil("input running again") { audio.status.value.inputRunning }
            assertEquals(starts + 1, audio.status.value.startCount)
        }
    }

    @Test
    fun settingsToolStopsTheMicrophoneAndTunerRestartsIt() {
        launchApp().use {
            tap("nav_settings", "input stopped on Settings") { !audio.status.value.inputRunning }
            tap("nav_tuner", "input running on Tuner") { audio.status.value.inputRunning }
        }
    }
}

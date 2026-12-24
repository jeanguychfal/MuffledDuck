package com.muffledduck.app

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher

/**
 * The Compose rule of every test that runs the real app.
 *
 * With the rule's own dispatcher, a value that the app emits from another thread, as each reading of the microphone
 * is, redraws the screen on that thread, at the same time as the main one: now and then the screen then stays as it
 * was after a tap, or the test crashes. This one queues that work until the clock of the rule moves, and then it runs on
 * the main thread, as in the app: a test that waits must call [drawFrame], [settle] or [letRun].
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
fun deviceComposeRule(): ComposeTestRule = createEmptyComposeRule(StandardTestDispatcher())

/** One frame: the screen follows what the app did since the last one. Does not wait for the screen to be at rest. */
fun ComposeTestRule.drawFrame() = mainClock.advanceTimeByFrame()

/** As [drawFrame], then waits until the screen is at rest. To call before each look at the screen. */
fun ComposeTestRule.settle() {
    drawFrame()
    waitForIdle()
}

/** Goes on drawing for [ms] of real time, so that what must not happen has the time to happen. */
fun ComposeTestRule.letRun(ms: Long) {
    val end = System.currentTimeMillis() + ms
    while (System.currentTimeMillis() < end) {
        settle()
        Thread.sleep(50)
    }
}

/** One tap, on the screen as it is now: a button that the last change enabled is enabled. Never repeated if lost. */
fun ComposeTestRule.tapOn(tag: String) {
    settle()
    onNodeWithTag(tag).performClick()
}

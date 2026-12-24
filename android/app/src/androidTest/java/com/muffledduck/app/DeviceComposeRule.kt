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
 * was after a tap, or the test crashes. This one queues that work; [settle] runs it, on the main thread as in the app.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
fun deviceComposeRule(): ComposeTestRule = createEmptyComposeRule(StandardTestDispatcher())

/** Lets the screen follow what the app did since the last time. To call before each look at the screen. */
fun ComposeTestRule.settle() {
    mainClock.advanceTimeByFrame()
    waitForIdle()
}

/** One tap, on the screen as it is now: a button that the last change enabled is enabled. Never repeated if lost. */
fun ComposeTestRule.tapOn(tag: String) {
    settle()
    onNodeWithTag(tag).performClick()
}

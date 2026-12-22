package com.muffledduck.app

import android.Manifest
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** TEMPORARY: how often is a tap right after the launch lost, and with which injection? Always fails, to print. */
@RunWith(AndroidJUnit4::class)
class DiagTapTest {
    @get:Rule
    val permission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    @get:Rule
    val compose = createEmptyComposeRule()

    private val audio
        get() = ApplicationProvider.getApplicationContext<MuffledDuckApplication>().toolContext.audio

    private fun exists(tag: String): Boolean =
        compose.onAllNodesWithTag(tag).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()

    private fun within(ms: Long, condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + ms
        while (true) {
            compose.waitForIdle()
            if (condition()) return true
            if (System.currentTimeMillis() >= deadline) return false
            Thread.sleep(20)
        }
    }

    @Test
    fun diagnoseTaps() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val tried = IntArray(3)
        val lost = IntArray(3)
        val details = StringBuilder()
        var unfocused = 0
        for (i in 0 until 90) {
            // 0: as the old test. 1: as the new one (focus first). 2: a real touch, through the system, after focus.
            val mode = i % 3
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                within(10_000) { audio.status.value.inputRunning }
                fun focused(): Boolean {
                    var f = false
                    scenario.onActivity { f = it.hasWindowFocus() }
                    return f
                }
                if (mode != 0) within(10_000) { focused() }
                val focusAtTap = focused()
                if (!focusAtTap) unfocused++
                val before = compose.onNodeWithTag("nav_spectrum").fetchSemanticsNode().boundsInWindow
                if (mode == 2) {
                    device.click(before.center.x.toInt(), before.center.y.toInt())
                } else {
                    compose.onNodeWithTag("nav_spectrum").performClick()
                }
                tried[mode]++
                if (!within(5_000) { exists("tool_spectrum") }) {
                    lost[mode]++
                    val after = compose.onNodeWithTag("nav_spectrum").fetchSemanticsNode().boundsInWindow
                    compose.onNodeWithTag("nav_spectrum").performClick()
                    val second = within(5_000) { exists("tool_spectrum") }
                    details.append("[i=$i mode=$mode focus=$focusAtTap before=$before after=$after secondTapWorked=$second]")
                }
            }
        }
        val report = "DIAG tried=${tried.toList()} lost=${lost.toList()} unfocusedAtTap=$unfocused $details"
        Log.i("MuffledDuck", report)
        throw AssertionError(report)
    }
}

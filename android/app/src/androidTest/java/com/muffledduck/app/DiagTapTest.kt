package com.muffledduck.app

import android.Manifest
import android.content.pm.ActivityInfo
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** TEMPORARY: how often is a tap on a tab lost during a take? Always fails, to print. */
@RunWith(AndroidJUnit4::class)
class DiagTapTest {
    @get:Rule
    val permission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    @get:Rule
    val compose = createEmptyComposeRule()

    private val context get() = ApplicationProvider.getApplicationContext<MuffledDuckApplication>().toolContext

    private fun exists(tag: String): Boolean =
        compose.onAllNodesWithTag(tag).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()

    private fun within(ms: Long, condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + ms
        while (true) {
            compose.waitForIdle()
            if (condition()) return true
            if (System.currentTimeMillis() >= deadline) return false
            Thread.sleep(50)
        }
    }

    @Test
    fun diagnoseTaps() {
        var tried = 0
        val lost = StringBuilder()
        var losses = 0
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            within(10_000) { context.audio.status.value.inputRunning }
            fun tap(tab: String, i: Int) {
                tried++
                Log.i("MuffledDuck", "DIAG $i tap $tab")
                val before = compose.onNodeWithTag("nav_$tab").fetchSemanticsNode().boundsInWindow
                compose.onNodeWithTag("nav_$tab").performClick()
                if (!within(5_000) { exists("tool_$tab") }) {
                    losses++
                    val after = compose.onNodeWithTag("nav_$tab").fetchSemanticsNode().boundsInWindow
                    Log.i("MuffledDuck", "DIAG $i LOST $tab before=$before after=$after")
                    compose.onNodeWithTag("nav_$tab").performClick()
                    lost.append("[$i $tab second=${within(5_000) { exists("tool_$tab") }}]")
                }
            }
            tap("record", -1)
            compose.onNodeWithTag("record_button").performClick()
            within(10_000) { context.record.state.value.elapsedSeconds >= 1 }
            val end = System.currentTimeMillis() + 8 * 60_000
            var i = 0
            while (System.currentTimeMillis() < end) {
                scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
                within(10_000) { exists("layout_landscape") && exists("tool_record") }
                scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
                within(10_000) { exists("layout_portrait") && exists("tool_record") }
                for (tab in listOf("tuner", "spectrum", "piano", "settings", "record")) tap(tab, i)
                i++
            }
            InstrumentationRegistry.getInstrumentation().runOnMainSync { context.record.stop() }
        }
        throw AssertionError("DIAG tried=$tried lost=$losses $lost")
    }
}

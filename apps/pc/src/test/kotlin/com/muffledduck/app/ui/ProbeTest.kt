package com.muffledduck.app.ui

import androidx.compose.ui.test.ExperimentalTestApi
import org.junit.Test
import kotlin.concurrent.thread

/** Temporary: where a take during a held search waits. */
@OptIn(ExperimentalTestApi::class)
class ProbeTest {
    @Test
    fun probe() {
        thread(isDaemon = true) {
            Thread.sleep(40_000)
            println("PROBE stuck")
            for ((t, stack) in Thread.getAllStackTraces()) {
                println("PROBE thread ${t.name} ${t.state}")
                stack.take(30).forEach { println("PROBE   $it") }
            }
            Runtime.getRuntime().halt(1)
        }
        val window = TracksApp()
        window.run {
            window.engine.held = true
            window.tracks.openVolume()
            waitForIdle()
            println("PROBE opened")
            try {
                with(window) { takeStarts() }
                println("PROBE take started")
            } catch (e: Throwable) {
                println("PROBE thrown $e")
                throw e
            } finally {
                println("PROBE leaving")
            }
        }
    }
}

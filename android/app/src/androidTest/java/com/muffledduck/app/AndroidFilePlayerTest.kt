package com.muffledduck.app

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.muffledduck.app.audio.NativeTunerEngine
import com.muffledduck.app.record.AndroidFilePlayer
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Android's player on a 24-bit file written by the recorder (only 8 and 16-bit are documented). */
@RunWith(AndroidJUnit4::class)
class AndroidFilePlayerTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val folder = File(context.cacheDir, "player-test")
    private val file = File(folder, "take #1?.wav")
    private val player = AndroidFilePlayer(context)

    /** Two seconds of the test tone, through the real recorder. */
    @Before
    fun recordAFile() {
        folder.deleteRecursively()
        assertTrue(folder.mkdirs())
        NativeTunerEngine().use { engine ->
            assertTrue(engine.startTestTone(440f))
            assertTrue(engine.startTake(file, 2.0))
            val deadline = System.currentTimeMillis() + 10_000
            while (engine.takeElapsedMs() != null) {
                check(System.currentTimeMillis() < deadline) { "the take did not end" }
                Thread.sleep(20)
            }
            engine.finishTake()
            engine.stop()
        }
    }

    @After
    fun tearDown() {
        onMain { player.close() }
        folder.deleteRecursively()
    }

    private fun onMain(work: () -> Unit) = instrumentation.runOnMainSync(work)

    private fun position(): Long {
        var position = 0L
        onMain { position = player.positionMs }
        return position
    }

    private fun waitFor(what: String, timeoutMs: Long = 10_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "timed out waiting for: $what (at ${position()} ms)" }
            Thread.sleep(20)
        }
    }

    @Test
    fun opensAndSeeksInA24BitFile() {
        assertTrue(player.open(file) {})
        assertEquals(2000.0, player.durationMs.toDouble(), 50.0)
        assertEquals(0L, position())

        onMain { player.seekTo(1500) }
        waitFor("the seek") { position() in 1450..1550 }
        onMain { player.seekTo(500) }
        waitFor("the seek back") { position() in 450..550 }
    }

    @Test
    fun playsPausesAndReturnsToTheStartAtTheEnd() {
        val stopped = CountDownLatch(1)
        var failed = true
        assertTrue(
            player.open(file) {
                failed = it
                stopped.countDown()
            },
        )
        onMain { assertTrue("audio focus refused", player.play()) }
        waitFor("playing") { position() > 200 }
        onMain { player.pause() }
        val paused = position()
        Thread.sleep(300)
        assertEquals("still playing after pause", paused.toDouble(), position().toDouble(), 50.0)

        onMain {
            player.seekTo(1800)
            assertTrue(player.play())
        }
        assertTrue("never reached the end", stopped.await(10, TimeUnit.SECONDS))
        assertFalse(failed)
        waitFor("back at the start") { position() == 0L }
    }

    @Test
    fun aFileThatIsNotSoundCannotBeOpened() {
        val text = File(folder, "text.wav").apply { writeText("not a sound file") }
        assertFalse(player.open(text) {})
        assertFalse(player.open(File(folder, "missing.wav")) {})
        assertEquals(0L, player.durationMs)
        onMain { assertFalse(player.play()) }
    }
}

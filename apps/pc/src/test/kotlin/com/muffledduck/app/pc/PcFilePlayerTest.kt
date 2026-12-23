package com.muffledduck.app.pc

import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val LENGTH_MS = 3000L

@OptIn(ExperimentalCoroutinesApi::class)
class PcFilePlayerTest {
    private class Clip {
        var positionMs = 0L
        var state = 0
        var closed = false
    }

    /** Speakers that play nothing: the test moves the clips. A closed clip may not be called again. */
    private class FakeClips : Clips {
        val opened = mutableListOf<Clip>()
        var canOpen = true
        var canPlay = true
        var onOpen: () -> Unit = {}
        val calls = mutableListOf<String>()

        private fun clip(handle: Long): Clip = opened[(handle - 1).toInt()].also { check(!it.closed) { "closed" } }

        override fun open(path: ByteArray): Long {
            onOpen()
            if (!canOpen) {
                return 0
            }
            opened.add(Clip())
            return opened.size.toLong()
        }

        override fun play(clip: Long): Boolean {
            calls.add("play at ${clip(clip).positionMs}")
            if (canPlay) {
                clip(clip).state = 1
            }
            return canPlay
        }

        override fun pause(clip: Long) {
            clip(clip).state = 0
        }

        override fun seekMs(clip: Long, ms: Long) {
            val it = clip(clip)
            it.positionMs = ms.coerceIn(0, LENGTH_MS)
            it.state = if (it.positionMs == LENGTH_MS) 2 else if (it.state == 2) 0 else it.state
        }

        override fun positionMs(clip: Long): Long = clip(clip).positionMs
        override fun durationMs(clip: Long): Long = LENGTH_MS
        override fun state(clip: Long): Int = clip(clip).state
        override fun close(clip: Long) {
            clip(clip).closed = true
        }

        val open get() = opened.count { !it.closed }
    }

    private val scope = TestScope()
    private val clips = FakeClips()
    private val lines = mutableListOf<String>()
    private val player = PcFilePlayer(scope, lines::add, clips)
    private val stopped = mutableListOf<Boolean>()
    private val file = File("Répétition.wav")

    private fun openAndPlay() {
        assertTrue(player.open(file) { stopped.add(it) })
        assertTrue(player.play())
    }

    private fun advance(ms: Long) {
        scope.advanceTimeBy(ms)
        scope.runCurrent()
    }

    @Test
    fun atTheEndItIsBackAt0AndTheOutputIsClosed() {
        openAndPlay()
        clips.opened[0].positionMs = LENGTH_MS
        clips.opened[0].state = 2
        advance(99)
        assertTrue(stopped.isEmpty())
        advance(1)
        assertEquals(listOf(false), stopped)
        assertEquals(0L, player.positionMs)
        assertEquals(LENGTH_MS, player.durationMs)
        assertEquals(0, clips.open)

        assertTrue(player.play())
        assertEquals("play at 0", clips.calls.last())
        assertEquals(1, clips.open)
    }

    @Test
    fun playingFromTheVeryEndStartsAt0() {
        assertTrue(player.open(file) {})
        player.seekTo(LENGTH_MS)
        assertTrue(player.play())
        assertEquals("play at 0", clips.calls.last())
    }

    @Test
    fun aLostOutputPausesWhereItIsAndPlaysAgain() {
        openAndPlay()
        clips.opened[0].positionMs = 1200
        clips.opened[0].state = 3
        advance(100)
        assertEquals(listOf(false), stopped)
        assertEquals(1200L, player.positionMs)
        assertTrue(player.play())
        assertEquals("play at 1200", clips.calls.last())
        advance(1000)
        assertEquals("a playing clip is never closed", 1, clips.open)
    }

    @Test
    fun movedToTheEndAndBackWhilePlayingItGoesOnFromThere() {
        openAndPlay()
        // The native side pauses a clip that is moved away from its end.
        player.seekTo(LENGTH_MS)
        player.seekTo(1000)
        advance(100)
        assertEquals(1, clips.opened[0].state)
        assertEquals("play at 1000", clips.calls.last())
        assertTrue(stopped.isEmpty())
        // Still watched: its end is seen.
        clips.opened[0].state = 2
        advance(100)
        assertEquals(listOf(false), stopped)
    }

    @Test
    fun ifItCannotGoOnAfterTheEndAndBackItPausesThere() {
        openAndPlay()
        player.seekTo(LENGTH_MS)
        player.seekTo(1000)
        clips.canPlay = false
        advance(100)
        assertEquals(listOf(false), stopped)
        assertEquals(1000L, player.positionMs)
        advance(30_000)
        assertEquals(0, clips.open)
    }

    @Test
    fun aLongPauseClosesTheOutputAndKeepsThePlace() {
        openAndPlay()
        clips.opened[0].positionMs = 1500
        player.pause()
        advance(29_999)
        assertEquals(1, clips.open)
        advance(1)
        assertEquals(0, clips.open)
        assertEquals(1500L, player.positionMs)
        assertEquals(LENGTH_MS, player.durationMs)
        player.seekTo(2000)
        assertEquals(2000L, player.positionMs)
        assertTrue(player.play())
        assertEquals("play at 2000", clips.calls.last())
        assertTrue(stopped.isEmpty())
    }

    @Test
    fun aShortPauseKeepsTheClip() {
        openAndPlay()
        player.pause()
        advance(10_000)
        assertTrue(player.play())
        advance(60_000)
        assertEquals(1, clips.opened.size)
        assertEquals(1, clips.open)
    }

    @Test
    fun aFileOrAnOutputThatCannotBeOpenedSaysSo() {
        clips.canOpen = false
        assertFalse(player.open(file) {})
        assertFalse(player.play())

        clips.canOpen = true
        clips.canPlay = false
        assertTrue(player.open(file) {})
        assertFalse(player.play())
        advance(1000)
        assertTrue(stopped.isEmpty())
    }

    @Test
    fun aFileThatIsGoneWhenPlayedAgainSaysSoWithoutItsName() {
        openAndPlay()
        player.pause()
        advance(30_000)
        clips.canOpen = false
        assertFalse(player.play())
        assertEquals(listOf("playback: the file cannot be opened again"), lines)
    }

    @Test
    fun aCloseWhileAFileIsOpenedDoesNotWaitAndLeaksNothing() {
        assertTrue(player.open(file) {})
        val loading = CountDownLatch(1)
        val closed = CountDownLatch(1)
        clips.onOpen = {
            loading.countDown()
            check(closed.await(5, TimeUnit.SECONDS)) { "close waited for the load" }
        }
        var opened = false
        val engine = thread { opened = player.open(File("other.wav")) {} }
        assertTrue(loading.await(5, TimeUnit.SECONDS))
        player.close()
        assertEquals(0, clips.open)
        closed.countDown()
        engine.join()
        assertTrue(opened)
        // PlaybackController closes what arrives after its close.
        player.close()
        assertEquals(0, clips.open)
        assertEquals(0L, player.durationMs)
    }

    @Test
    fun openingAnotherFileClosesTheFirstAndItsWatch() {
        openAndPlay()
        assertTrue(player.open(File("other.wav")) {})
        assertEquals(1, clips.open)
        advance(1000)
        assertTrue(stopped.isEmpty())
        player.close()
        player.close()
        assertEquals(0, clips.open)
    }
}

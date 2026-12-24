package com.muffledduck.app

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.muffledduck.app.audio.NativeTunerEngine
import com.muffledduck.app.tracks.MixPart
import com.muffledduck.app.tracks.MixStep
import com.muffledduck.app.tracks.NativeTrackEngine
import com.muffledduck.app.tracks.Program
import com.muffledduck.app.record.AndroidFilePlayer
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    /** Two seconds of the test tone. */
    @Before
    fun recordAFile() {
        folder.deleteRecursively()
        assertTrue(folder.mkdirs())
        recordTone(file, 2.0)
    }

    /** [seconds] of the test tone, through the real recorder. */
    private fun recordTone(target: File, seconds: Double) {
        NativeTunerEngine().use { engine ->
            assertTrue(engine.startTestTone(440f))
            assertTrue(engine.startTake(target, seconds))
            val deadline = System.currentTimeMillis() + (seconds * 1000).toLong() + 10_000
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
    fun losingAudioFocusToASecondRequestPausesPlaybackForGood() {
        // Longer than the wait for the loss, so that reaching the end cannot pass for a pause.
        val long = File(folder, "long.wav")
        recordTone(long, 8.0)
        val stopped = CountDownLatch(1)
        var failed = true
        assertTrue(
            player.open(long) {
                failed = it
                stopped.countDown()
            },
        )
        var playing = false
        onMain { playing = player.play() }
        assertTrue("audio focus refused", playing)
        waitFor("playing") { position() > 200 }

        // A second request, as another app's would be. (Between two requests of one app Android never lowers the
        // sound by itself, so this says nothing about setWillPauseWhenDucked.)
        val audio = context.getSystemService(AudioManager::class.java)
        val other = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setOnAudioFocusChangeListener({}, Handler(Looper.getMainLooper()))
            .build()
        assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, audio.requestAudioFocus(other))
        val paused: Long
        try {
            assertTrue("not told", stopped.await(5, TimeUnit.SECONDS))
            assertFalse(failed)
            paused = position()
            assertTrue("not paused where it was: $paused ms", paused > 0 && paused < player.durationMs - 1000)
            Thread.sleep(300)
            assertEquals("still playing", paused.toDouble(), position().toDouble(), 50.0)
        } finally {
            audio.abandonAudioFocusRequest(other)
        }
        Thread.sleep(500)
        assertEquals("resumed by itself", paused.toDouble(), position().toDouble(), 50.0)
    }

    /**
     * The end of the sound reaches the app as a message of the MediaPlayer, which then posts it on to
     * AndroidFilePlayer. Playing again right after that message is handled comes between the two.
     */
    @Test
    fun theEndOfAPlayerThatIsPlayingAgainIsIgnored() {
        val stops = AtomicInteger()
        assertTrue(player.open(file) { stops.incrementAndGet() })
        val restarted = CountDownLatch(1)
        var again = false
        var ending = false
        try {
            onMain {
                Looper.getMainLooper().setMessageLogging { line ->
                    if (line.startsWith(">>>>>") && line.contains("MediaPlayer\$EventHandler") && line.endsWith(": 2")) {
                        ending = true // 2: MEDIA_PLAYBACK_COMPLETE
                    } else if (ending && line.startsWith("<<<<<") && restarted.count > 0) {
                        player.seekTo(0)
                        again = player.play()
                        restarted.countDown()
                    }
                }
            }
            var playing = false
            onMain {
                player.seekTo(1800)
                playing = player.play()
            }
            assertTrue("audio focus refused", playing)
            assertTrue("the end was not reached", restarted.await(10, TimeUnit.SECONDS))
        } finally {
            onMain { Looper.getMainLooper().setMessageLogging(null) }
        }
        assertTrue(again)

        waitFor("playing again, from the start") { position() in 300..1500 }
        assertEquals("told that it stopped", 0, stops.get())
    }

    @Test
    fun aFileThatIsNotSoundCannotBeOpened() {
        val text = File(folder, "text.wav").apply { writeText("not a sound file") }
        assertFalse(player.open(text) {})
        assertFalse(player.open(File(folder, "missing.wav")) {})
        assertEquals(0L, player.durationMs)
        onMain { assertFalse(player.play()) }
    }

    /** What the tracks play: a part of a recording, down to the shortest selection. */
    @Test
    fun filesOf50MsAndOf1sWrittenForTheTracksPlayToTheirEndAndSaySo() {
        val engine = NativeTrackEngine()
        val shape = checkNotNull(engine.read(file, emptyList())) { "the recording cannot be read" }
        for (lengthMs in listOf(50L, 1000L)) {
            val part = File(folder, "part of $lengthMs ms.wav")
            val frames = shape.sampleRate * lengthMs / 1000
            val sound = MixPart(file, shape.sampleRate, shape.recordedFrames, emptyList(), 0, 0)
            val writing = checkNotNull(engine.write(Program(listOf(sound), shape.sampleRate, 0, frames), part, false))
            try {
                var step = MixStep.More
                while (step == MixStep.More) {
                    step = writing.step()
                }
                assertEquals(MixStep.Done, step)
            } finally {
                writing.close()
            }
            val stopped = CountDownLatch(1)
            var failed = true
            assertTrue(
                player.open(part) {
                    failed = it
                    stopped.countDown()
                },
            )
            assertEquals(lengthMs.toDouble(), player.durationMs.toDouble(), 10.0)
            onMain { assertTrue("audio focus refused", player.play()) }
            assertTrue("$lengthMs ms: never reached the end", stopped.await(5, TimeUnit.SECONDS))
            assertFalse(failed)
            waitFor("back at the start") { position() == 0L }
        }
    }

    /** The app's own error lines in logcat. */
    private fun errorLines(): List<String> =
        UiDevice.getInstance(instrumentation).executeShellCommand("logcat -d -s MuffledDuck:E")
            .lines().filter { "MuffledDuck" in it }

    /** A file that is no sound, under a name that must not reach a log. */
    private fun damagedFile(): File = File(folder, "secret #1?.wav").apply { writeText("not a sound file") }

    @Test
    fun aDamagedOrMissingFileThatCannotBePlayedIsLoggedWithoutItsName() {
        val damaged = damagedFile()
        val lines = mutableListOf<String>()
        val logging = AndroidFilePlayer(context, lines::add)

        assertFalse(logging.open(damaged) {})
        assertFalse(logging.open(File(folder, "secret missing?.wav")) {})

        assertEquals("$lines", 2, lines.size)
        assertTrue("$lines", lines.all { it.startsWith("cannot open for playback: java.io.") })
        assertTrue("the cause of the missing file: $lines", "<file>" in lines[1] && "ENOENT" in lines[1])
        assertTrue("a name or a path: $lines", lines.none { "secret" in it || folder.path in it })
    }

    /** The length is read in C++, which writes to logcat itself. */
    @Test
    fun aDamagedFileWhoseLengthIsNotReadIsLoggedWithoutItsName() {
        val damaged = damagedFile()
        val before = errorLines().toSet()
        NativeTunerEngine().use { assertNull(it.wavDurationMs(damaged)) }
        var written = emptyList<String>()
        waitFor("the line of the length") {
            written = errorLines().filter { it !in before }
            written.isNotEmpty()
        }
        assertTrue("$written", written.single().endsWith("length not read: not a RIFF/WAVE file: <file>"))
    }
}

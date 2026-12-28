package com.muffledduck.app

import android.Manifest
import android.content.pm.ActivityInfo
import android.util.Log
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasTextExactly
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.UiDevice
import com.muffledduck.app.audio.InputSource
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.TakePhase
import com.muffledduck.app.tracks.Answer
import com.muffledduck.app.tracks.Tool
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.tracks.heardMarks
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val RATE = 48_000

/** What is played by a melody of the autotune, as MIDI numbers: each 30 to 40 cents off a note. */
private val PLAYED = listOf(57.35, 59.70, 62.30, 63.70)

/** The frames from one note of a melody to the next, of which the last tenth of a second is silent. */
private const val NOTE_FRAMES = RATE * 6 / 10

/** The rows of the notes of the melody as they are first drawn: two more than the notes on each side. */
private val ROWS = 55..66

/** 4 minutes of the melody: its search is still running a while after it has started. */
private const val LONG_MELODIES = 100

/**
 * The sounds of the test of Volume: where each begins, in ms, its highest sample, in dB under the maximum, and its
 * pitch. No two are alike, so that a change made on another one than asked for is seen. Each lasts [SOUND_MS].
 */
private val SOUNDS = listOf(
    PlayedSound(300, -8.5, 220.0),
    PlayedSound(1_200, -20.0, 277.0),
    PlayedSound(2_100, -14.0, 349.0),
    PlayedSound(3_000, -11.0, 440.0),
)

private const val SOUND_MS = 500

private const val PHRASES_FRAMES = RATE * 38 / 10

private class PlayedSound(val ms: Int, val peakDb: Double, val hertz: Double) {
    /** Its frames. */
    val frames: IntRange get() = ms * RATE / 1000 until (ms + SOUND_MS) * RATE / 1000
}

/** Where the marks of the sound "beats" of the test of Tempo are, in ms: unevenly, so that none is another. */
private val MARKS = listOf(400, 1_100, 2_000, 3_300)

private const val BEATS_FRAMES = 4 * RATE

private const val BEATS_HERTZ = 440.0

private const val OTHER_FRAMES = 3 * RATE

/** A beat of the reference and of the other track of the tests of Match: 100 and 107 a minute. */
private const val BEAT = 0.6
private const val FASTER_BEAT = 60.0 / 107
private const val FIRST_BEAT = 0.5
private const val OTHER_FIRST_BEAT = 0.3

/** Where the first beat of the reference is heard, and the other track's before it is matched: 80 ms beside it. */
private const val REFERENCE_AT_MS = 2_000
private const val OTHER_AT_MS = 2_280

/**
 * The window of the tracks through the whole app, on a device: the real library, files, player and microphone. The
 * takes are of the built-in test tone, so that their sound does not depend on the emulator's microphone; the other
 * sounds are files written by the test.
 */
@RunWith(AndroidJUnit4::class)
class TracksTest {
    @get:Rule
    val permission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    @get:Rule
    val compose = deviceComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app: MuffledDuckApplication = ApplicationProvider.getApplicationContext()
    private val audio get() = app.toolContext.audio
    private val controllers get() = app.toolContext.controllers
    private val record get() = app.toolContext.record
    private val tracks get() = controllers.tracks
    private val device: UiDevice = UiDevice.getInstance(instrumentation)
    private val folder = File(app.filesDir, "recordings")

    /** What is heard. */
    private val preview = File(app.cacheDir, "preview.wav")

    /** What was in the folder before the test: the app is one for all the tests, and so are its files. */
    private var filesBefore = emptySet<String>()

    private fun onMain(work: () -> Unit) = instrumentation.runOnMainSync(work)

    private fun files(): Set<String> = folder.list().orEmpty().toSet()

    private fun newFiles(): Set<String> = files() - filesBefore

    @Before
    fun setUp() {
        onMain { record.dismissNotice() }
        closeTheWindow()
        folder.mkdirs()
        filesBefore = files()
    }

    @After
    fun tearDown() {
        onMain {
            record.stop()
            audio.setInput(InputSource.Microphone)
        }
        // After a failure the test tone may still be the input: no waiting for Compose here.
        poll("the take is over") { record.state.value.phase == TakePhase.Idle }
        closeTheWindow()
        onMain {
            record.recordings.value.orEmpty().filter { it.file.name !in filesBefore }.forEach { record.delete(it) }
            record.dismissNotice()
        }
        poll("the added recordings deleted") { newFiles().none { it.endsWith(".wav") } }
    }

    /** The window lasts as long as the app, which is one for all the tests. */
    private fun closeTheWindow() {
        poll("the window at rest") { !state().exporting && !state().busy && !state().opening }
        onMain {
            tracks.closePicker()
            tracks.pause()
            // A search for notes, left by a test that failed, keeps the window open.
            tracks.closeAutotune()
            tracks.leave()
            tracks.answer(Answer.Close)
        }
        // Deleted off the main thread: a test that reads the lists again must not find it.
        poll("no safety copy") { !File(app.filesDir, "unsaved.muffledduck").exists() }
    }

    /** Without waiting for Compose: while the sound plays, the cursor moves and a slow emulator is never idle. */
    private fun poll(what: String, timeoutMs: Long = 20_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) {
                "timed out waiting for: $what (window ${state()} at ${tracks.cursor.value}, " +
                    "take ${record.state.value}, playback ${record.playback.state.value}, " +
                    "audio ${audio.status.value}, files ${newFiles()}, in front ${device.currentPackageName})"
            }
            compose.drawFrame()
            Thread.sleep(50)
        }
    }

    /** As [poll], with the screen at rest before each look. */
    private fun waitUntil(what: String, timeoutMs: Long = 20_000, condition: () -> Boolean) {
        poll(what, timeoutMs) {
            compose.settle()
            condition()
        }
    }

    private fun state(): TracksState = tracks.state.value

    private fun current(): Track = state().current!!

    private fun edits(): Int = state().current?.edits?.size ?: 0

    /** False too while the screen is being recreated. */
    private fun exists(tag: String): Boolean =
        compose.onAllNodesWithTag(tag).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()

    /** Waits for the line under the top bar to say [text]: the screen can be a frame behind the state. */
    private fun secondLine(text: String) {
        val says = hasTestTag("tracks_info") and hasTextExactly(text)
        waitUntil("the second line says \"$text\"") {
            compose.onAllNodes(says).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
    }

    private fun tap(tag: String, what: String, done: () -> Boolean) {
        compose.tapOn(tag)
        waitUntil("$what, after a tap on $tag", condition = done)
    }

    /** Tools, then Autotune. */
    private fun openAutotune() {
        tap("tracks_tools", "the menu of the tools") { exists("tools_autotune") }
        compose.tapOn("tools_autotune")
    }

    /** A mono 24-bit recording of a square wave of about 200 Hz, or of silence, with the header of the library. */
    private fun recording(name: String, frames: Int, level: Int) {
        val dataSize = frames * 3
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVE".toByteArray())
        header.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(RATE)
        header.putInt(RATE * 3).putShort(3).putShort(24)
        header.put("data".toByteArray()).putInt(dataSize)
        RandomAccessFile(File(folder, "$name.wav"), "rw").use {
            it.write(header.array())
            if (level == 0) {
                it.setLength(44L + dataSize)
            } else {
                val samples = ByteArray(dataSize)
                for (i in 0 until frames) {
                    val value = if (i / 120 % 2 == 0) level else -level
                    samples[3 * i] = value.toByte()
                    samples[3 * i + 1] = (value shr 8).toByte()
                    samples[3 * i + 2] = (value shr 16).toByte()
                }
                it.write(samples)
            }
        }
    }

    /**
     * A mono 24-bit recording whose pitch rises from 200 to 1200 Hz: no two parts of it are alike, so that a copy of
     * another part than the one asked for is seen.
     */
    private fun chirp(name: String, frames: Int) {
        val dataSize = frames * 3
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVE".toByteArray())
        header.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(RATE)
        header.putInt(RATE * 3).putShort(3).putShort(24)
        header.put("data".toByteArray()).putInt(dataSize)
        val samples = ByteArray(dataSize)
        var phase = 0.0
        for (i in 0 until frames) {
            val value = (1_000_000 * sin(phase)).roundToInt()
            samples[3 * i] = value.toByte()
            samples[3 * i + 1] = (value shr 8).toByte()
            samples[3 * i + 2] = (value shr 16).toByte()
            phase += 2 * PI * (200 + 1000.0 * i / frames) / RATE
        }
        File(folder, "$name.wav").writeBytes(header.array() + samples)
    }

    /** A mono 24-bit recording of [times] the four notes of [PLAYED], each of 0.5 s with two harmonics. */
    private fun melody(name: String, times: Int) {
        val once = ByteArray(PLAYED.size * NOTE_FRAMES * 3)
        val length = RATE / 2
        val ramp = RATE / 100
        PLAYED.forEachIndexed { note, midi ->
            val step = 2 * PI * 440.0 * 2.0.pow((midi - 69) / 12) / RATE
            for (i in 0 until length) {
                val level = minOf(1.0, i.toDouble() / ramp, (length - i).toDouble() / ramp)
                val sample = sin(step * i) + 0.5 * sin(2 * step * i) + 0.25 * sin(3 * step * i)
                val value = (1_500_000 * level * sample).roundToInt()
                val at = 3 * (note * NOTE_FRAMES + i)
                once[at] = value.toByte()
                once[at + 1] = (value shr 8).toByte()
                once[at + 2] = (value shr 16).toByte()
            }
        }
        val dataSize = times * once.size
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVE".toByteArray())
        header.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(RATE)
        header.putInt(RATE * 3).putShort(3).putShort(24)
        header.put("data".toByteArray()).putInt(dataSize)
        File(folder, "$name.wav").outputStream().use { out ->
            out.write(header.array())
            repeat(times) { out.write(once) }
        }
    }

    /** A mono 24-bit recording of [SOUNDS], with a noise 60 dB under the maximum, also in their pauses. */
    private fun phrases(name: String) {
        val random = Random(8)
        val samples = DoubleArray(PHRASES_FRAMES) { 8_388.0 * (2 * random.nextDouble() - 1) }
        val ramp = RATE / 100
        SOUNDS.forEach { sound ->
            val length = sound.frames.count()
            val scale = 8_388_607 * 10.0.pow(sound.peakDb / 20)
            for (i in 0 until length) {
                val level = minOf(1.0, i.toDouble() / ramp, (length - i).toDouble() / ramp)
                samples[sound.frames.first + i] = scale * level * sin(2 * PI * sound.hertz * i / RATE)
            }
        }
        val dataSize = PHRASES_FRAMES * 3
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVE".toByteArray())
        header.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(RATE)
        header.putInt(RATE * 3).putShort(3).putShort(24)
        header.put("data".toByteArray()).putInt(dataSize)
        val bytes = ByteArray(dataSize)
        samples.forEachIndexed { i, sample ->
            val value = sample.roundToInt()
            bytes[3 * i] = value.toByte()
            bytes[3 * i + 1] = (value shr 8).toByte()
            bytes[3 * i + 2] = (value shr 16).toByte()
        }
        File(folder, "$name.wav").writeBytes(header.array() + bytes)
    }

    /** The samples of a mono 24-bit file of the library: 44 bytes of header, then 3 bytes a frame. */
    private fun samplesOf(bytes: ByteArray): IntArray = IntArray((bytes.size - 44) / 3) { i ->
        val at = 44 + 3 * i
        (bytes[at].toInt() and 0xff) or ((bytes[at + 1].toInt() and 0xff) shl 8) or (bytes[at + 2].toInt() shl 16)
    }

    /** One of the actions that a screen reader offers on the waveform. */
    private fun act(label: String) {
        compose.settle()
        val actions = compose.onNodeWithTag("waveform").fetchSemanticsNode().config[SemanticsActions.CustomActions]
        onMain { actions.single { it.label == label }.action() }
        compose.settle()
    }

    private fun gains(): List<Int> = current().edits.lastOrNull()?.gains.orEmpty().map { it.centibels }

    /** A tone of [hertz] at a tenth of the maximum, with a mark of 10 ms at 0.6 of it at each of [marks], in ms. */
    private fun marked(name: String, frames: Int, hertz: Double, marks: List<Int>) {
        val starts = marks.map { it * RATE / 1000 }
        val samples = DoubleArray(frames) { i ->
            val mark = starts.any { i >= it && i < it + RATE / 100 }
            // Highest at its first frame.
            0.1 * sin(2 * PI * hertz * i / RATE) + if (mark) 0.6 * cos(2 * PI * 3_000 * i / RATE) else 0.0
        }
        recording24(name, samples)
    }

    /** A mono 24-bit recording of [samples], from -1 to 1, with the header of the library. */
    private fun recording24(name: String, samples: DoubleArray) {
        val dataSize = samples.size * 3
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVE".toByteArray())
        header.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(RATE)
        header.putInt(RATE * 3).putShort(3).putShort(24)
        header.put("data".toByteArray()).putInt(dataSize)
        val bytes = ByteArray(dataSize)
        samples.forEachIndexed { i, sample ->
            val value = (8_388_607 * sample).roundToInt()
            bytes[3 * i] = value.toByte()
            bytes[3 * i + 1] = (value shr 8).toByte()
            bytes[3 * i + 2] = (value shr 16).toByte()
        }
        File(folder, "$name.wav").writeBytes(header.array() + bytes)
    }

    /** [samples] is the sound "beats" at [tempo]: its length, each mark at its moment, and its pitch. */
    private fun assertStretched(samples: IntArray, tempo: Int) {
        val speed = tempo / 10_000.0
        assertEquals("$tempo", (BEATS_FRAMES / speed).roundToInt(), samples.size)
        // Where each mark begins: above a fifth of the maximum, then nothing so high for a tenth of a second.
        val marks = mutableListOf<Int>()
        var last = -RATE
        samples.forEachIndexed { at, sample ->
            if (abs(sample) > 8_388_608 / 5) {
                if (at - last > RATE / 10) {
                    marks.add(at)
                }
                last = at
            }
        }
        assertEquals("$tempo: $marks", MARKS.size, marks.size)
        MARKS.zip(marks).forEach { (ms, mark) ->
            assertEquals("$tempo: $marks", ms * RATE / 1000 / speed, mark.toDouble(), RATE / 50.0)
        }
        // Between the first two marks, the tone alone: its pitch, from where it crosses zero upwards.
        val tone = (RATE / 2 / speed).toInt() until (RATE / speed).toInt()
        val crossings = tone.drop(1).filter { samples[it - 1] < 0 && samples[it] >= 0 }
            .map { it - samples[it].toDouble() / (samples[it] - samples[it - 1]) }
        val hertz = (crossings.size - 1) * RATE / (crossings.last() - crossings.first())
        assertEquals("$tempo: the pitch", 0.0, 1_200 * log2(hertz / BEATS_HERTZ), 5.0)
    }

    /** The samples of the export of the track [id] alone. The current track stays. */
    private fun alone(id: Int): IntArray {
        val current = current().id
        onMain {
            tracks.choose(id)
            tracks.setOnly(true)
        }
        var name = ""
        onMain {
            name = tracks.proposedName(true)
            tracks.export(name, true)
        }
        waitUntil("the track alone exported") { !state().exporting && state().exportedAs == name }
        onMain {
            tracks.setOnly(false)
            tracks.choose(current)
        }
        return samplesOf(record.recordings.value!!.single { it.name == name }.file.readBytes())
    }

    /** ▶ to the end, then the export: what was heard is what is exported. Its bytes. */
    private fun heardAndExported(): ByteArray {
        onMain { tracks.tap(0) }
        val positions = Collections.synchronizedSet(mutableSetOf<Long>())
        val watching = CoroutineScope(Dispatchers.Unconfined)
        watching.launch { tracks.cursor.collect { positions.add(it) } }
        compose.tapOn("play_Mix")
        poll("the tracks heard to their end") { positions.any { it > 0 } && !state().playing }
        watching.cancel()
        assertNull(state().problem)
        val heard = preview.readBytes()
        val before = state().exportedAs
        export()
        waitUntil("the new recording") { state().exportedAs != null && state().exportedAs != before }
        val exported = record.recordings.value!!.single { it.name == state().exportedAs }.file.readBytes()
        assertArrayEquals("what was heard is what is exported", heard, exported)
        return exported
    }

    private fun undoTempo(tempo: Int) {
        assertTrue(current().tempo != tempo)
        tap("tracks_undo", "the tempo back at $tempo") { current().tempo == tempo && !state().busy }
    }

    /** Hits of [seconds] of sound: a low one on each beat of [beat] s from [first] on, a soft high one halfway. */
    private fun hits(name: String, beat: Double, first: Double, seconds: Int) {
        val samples = DoubleArray(seconds * RATE)
        fun hit(at: Double, level: Double, hz: Double, dies: Double) {
            val from = (at * RATE).roundToInt()
            for (i in 0 until minOf((8 * dies * RATE).toInt(), samples.size - from)) {
                samples[from + i] += level * cos(2 * PI * hz * i / RATE) * exp(-i / (dies * RATE))
            }
        }
        var at = first
        while (at < seconds - 0.5) {
            hit(at, 0.42, 150.0, 0.02)
            hit(at + beat / 2, 0.27, 3_000.0, 0.008)
            at += beat
        }
        recording24(name, samples)
    }

    /**
     * In [samples], of a track at [start], every loud hit is within 10 ms of a beat of the reference, and every soft
     * one of a half beat.
     */
    private fun assertOnTheGrid(samples: IntArray, start: Long) {
        val first = REFERENCE_AT_MS / 1_000.0 + FIRST_BEAT
        var last = -RATE
        val off = mutableListOf<Double>()
        samples.forEachIndexed { at, sample ->
            if (abs(sample) > 8_388_608 / 5) {
                if (at - last > RATE / 10) {
                    val heard = start.toDouble() / TICKS_PER_SECOND + at.toDouble() / RATE
                    val loud = (at until at + RATE / 100).maxOf { abs(samples[it]) } > 0.35 * 8_388_608
                    val beats = (heard - first) / BEAT - if (loud) 0.0 else 0.5
                    off.add((beats - round(beats)) * BEAT)
                }
                last = at
            }
        }
        assertTrue("too few hits: ${off.size}", off.size > 20)
        assertTrue("off by up to ${off.maxOf { abs(it) }} s", off.all { abs(it) < 0.01 })
    }

    /** One tap on **Match**, to what it says. */
    private fun tapMatch() {
        compose.settle()
        tap("tempo_match", "the match") { state().match?.let { it.percent == null && it.said != null } == true }
        assertNull(state().problem)
    }

    /**
     * The track [id], whose sound has no beat, is marked on two beats a little slower than the reference's, then matched:
     * both marks are on its beats. Three times Undo take it all back.
     */
    private fun markAndMatch(id: Int) {
        val before = state().tracks
        val chosen = current().id
        onMain { tracks.choose(id) }
        waitUntil("the track without a beat chosen") { state().currentId == id }
        for ((count, ms) in listOf(3_150, 4_400).withIndex()) {
            onMain { tracks.tap(ms.toLong() * TICKS_PER_SECOND / 1000) }
            tap("tempo_mark", "a mark") { current().marks.size == count + 1 }
        }
        tapMatch()
        // 1.25 s are two beats: they become two of the reference's.
        assertEquals(1.25 / (2 * BEAT) * 10_000, current().tempo.toDouble(), 30.0)
        val first = REFERENCE_AT_MS / 1_000.0 + FIRST_BEAT
        val off = current().heardMarks().map {
            val beats = (it.ticks.toDouble() / TICKS_PER_SECOND - first) / BEAT
            abs(beats - round(beats)) * BEAT
        }
        assertEquals(2, off.size)
        assertTrue("marks off by $off s", off.all { it < 0.02 })
        tap("tracks_undo", "the match back") { !state().busy && current().tempo == 10_000 }
        tap("tracks_undo", "a mark back") { current().marks.size == 1 }
        tap("tracks_undo", "no mark") { current().marks.isEmpty() && !state().busy }
        assertEquals(before, state().tracks)
        onMain { tracks.choose(chosen) }
        waitUntil("the track of before chosen") { state().currentId == chosen }
    }

    private fun openTempoTool() {
        tap("tracks_tools", "the menu of the tools") { exists("tools_tempo") }
        tap("tools_tempo", "the tool") { exists("tempo_match") }
    }

    private fun openRecordTab(): ActivityScenario<MainActivity> {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        waitUntil("the window in front") {
            var focused = false
            scenario.onActivity { focused = it.hasWindowFocus() }
            focused
        }
        waitUntil("the input") { audio.status.value.inputRunning }
        tap("nav_record", "the Record tab") { exists("tool_record") }
        return scenario
    }

    /**
     * A take of the test tone, of at least [seconds], made by the app. The tone moves the level meter at every frame,
     * so that Compose is never idle while it is the input of the Record tab: the take is made without the screen, and
     * the microphone, silent on the emulator, is the input again before Compose is asked anything.
     */
    private fun recordTheTestTone(seconds: Int): Recording {
        val startsBefore = audio.status.value.startCount
        onMain { audio.setInput(InputSource.TestTone(440f)) }
        poll("the test tone") { audio.status.value.inputRunning && audio.status.value.startCount > startsBefore }
        onMain { record.record() }
        poll("$seconds s of sound", timeoutMs = seconds * 1000L + 20_000) {
            record.state.value.elapsedSeconds >= seconds
        }
        onMain { record.stop() }
        poll("the take saved") { record.state.value.phase == TakePhase.Idle }
        onMain { audio.setInput(InputSource.Microphone) }
        val added = files() - filesBefore
        assertEquals("one new file: $added", 1, added.size)
        return record.recordings.value!!.first { it.file.name == added.single() }
    }

    private fun openEditTab(): ActivityScenario<MainActivity> {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        waitUntil("the window in front") {
            var focused = false
            scenario.onActivity { focused = it.hasWindowFocus() }
            focused
        }
        // The list is read again, with the files of the test, as at the start of the app.
        onMain { controllers.start() }
        waitUntil("the files in the list") {
            val names = record.recordings.value.orEmpty().map { it.file.name }
            (files() - filesBefore).all { it in names }
        }
        tap("nav_edit", "the Edit tab") { exists("edit_home") }
        return scenario
    }

    /** From the menu of the Record tab. */
    private fun openWindow(recording: Recording) {
        waitUntil("the recording in the list") { exists("menu_${recording.name}") }
        tap("menu_${recording.name}", "the menu") { exists("menu_edit") }
        tap("menu_edit", "the Edit tab with the window and its waveform") {
            exists("tool_edit") && state().current?.recording?.name == recording.name && exists("waveform")
        }
    }

    /** A drag with a finger across the middle of the waveform, from one quarter of its width to three. */
    private fun selectByDragging() {
        compose.onNodeWithTag("waveform").performTouchInput {
            swipe(Offset(width * 0.25f, height / 2f), Offset(width * 0.75f, height / 2f), 300)
        }
        waitUntil("a selection") { state().selection != null }
    }

    private fun rotate(scenario: ActivityScenario<MainActivity>, orientation: Int, layout: String) {
        scenario.onActivity { it.requestedOrientation = orientation }
        waitUntil("$layout with the window") { exists(layout) && exists("tracks") }
    }

    private fun export() {
        tap("tracks_more", "the menu of the window") { exists("more_export") }
        tap("more_export", "the export dialog") { exists("export_dialog") }
        compose.tapOn("export_confirm")
    }

    /** On the drawing of the notes: the middle of the note [index] of the melody, at the pitch [midi]. */
    private fun TouchInjectionScope.onNote(index: Int, midi: Int): Offset {
        val across = (index * NOTE_FRAMES + RATE / 4f) / (PLAYED.size * NOTE_FRAMES)
        return Offset(width * across, height * (ROWS.last - midi + 0.5f) / ROWS.count())
    }

    /** A finger on the note [index], shown at [midi], dragged one semitone up. */
    private fun dragNoteUp(index: Int, midi: Int) {
        compose.settle()
        compose.onNodeWithTag("notes_drawing").performTouchInput {
            val from = onNote(index, midi)
            // One row, and never less than 16 dp, past the slop.
            val semitone = maxOf(height.toFloat() / ROWS.count(), 16.dp.toPx())
            swipe(from, from - Offset(0f, semitone + viewConfiguration.touchSlop), 300)
        }
    }

    private fun fixes(): List<Int?> = current().autotune!!.fixes.map { it.midi }

    /** The frames of a mono 24-bit file written by the app. */
    private fun framesOf(file: File): Long = (file.length() - 44) / 3

    @Test
    fun aTakeIsEditedHeardAndExportedAsANewRecording() {
        openRecordTab().use { scenario ->
            val take = recordTheTestTone(seconds = 4)
            val original = take.file.readBytes()

            openWindow(take)
            waitUntil("the microphone off in the window") { !audio.status.value.inputRunning }
            val length = current().numFrames
            val rate = current().sampleRate

            selectByDragging()
            val dragged = state().selection!!
            val selected = dragged.end - dragged.first
            assertTrue("$selected of $length frames", selected > length / 4 && selected < length * 3 / 4)
            tap("tracks_trim", "the trim") { edits() == 1 && !state().busy }
            assertEquals(selected, current().numFrames)

            // Back asks, and the question and the edits survive a rotation.
            device.pressBack()
            waitUntil("the question") { exists("question_leave") }
            val asking = state()
            rotate(scenario, ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, "layout_landscape")
            waitUntil("the question in landscape") { exists("question_leave") }
            assertEquals(asking, state())
            tap("question_cancel", "no question") { !exists("question_leave") }
            rotate(scenario, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, "layout_portrait")

            onMain { tracks.select(FrameRange(0, current().numFrames / 4)) }
            tap("tracks_fade_in", "the fade") { edits() == 2 && !state().busy }
            tap("tracks_undo", "the undo") { edits() == 1 && !state().busy }

            // Only the selection is heard, the cursor follows, and it ends where it started.
            val part = FrameRange(selected / 4, selected)
            onMain { tracks.select(part) }
            val from = tracks.cursor.value
            // What happens while it plays is collected, as it may be over when Compose lets the test go on.
            val cursors = Collections.synchronizedSet(mutableSetOf<Long>())
            val heardMs = AtomicLong()
            val watching = CoroutineScope(Dispatchers.Unconfined)
            watching.launch { tracks.cursor.collect { cursors.add(it) } }
            watching.launch { record.playback.state.collect { if (it.playing) heardMs.set(it.durationMs) } }
            compose.tapOn("play_${take.name}")
            poll("the selection heard to its end") { heardMs.get() > 0 && !state().playing }
            watching.cancel()
            val expectedMs = (part.end - part.first) * 1000 / rate
            assertEquals(expectedMs.toDouble(), heardMs.get().toDouble(), 50.0)
            assertNull(state().problem)
            assertEquals(from, tracks.cursor.value)
            Log.i("MuffledDuck", "${cursors.size} positions of the cursor in $expectedMs ms")
            assertTrue("the cursor did not follow: $cursors", cursors.size > 3)

            onMain { tracks.removeSelection() }
            export()
            waitUntil("the new recording") { state().exportedAs != null }
            val saved = record.recordings.value!!.first()
            assertEquals("${take.name} edited", saved.name)
            assertEquals(File(folder, "${take.name} edited.wav"), saved.file)
            assertEquals(selected, framesOf(saved.file))
            assertArrayEquals("the original has changed", original, take.file.readBytes())
            assertTrue(files().toString(), files().none { it.endsWith(".saving") })

            // Nothing would be lost: the window closes at once, and takes what it played with it.
            tap("tracks_back", "the first screen") { exists("edit_list") }
            waitUntil("the preview deleted") { !preview.exists() }
            waitUntil("the saved recording on the first screen") { exists("edit_row_${saved.name}") }
            tap("nav_record", "the Record tab") { exists("tool_record") }
            waitUntil("the saved recording in the list") { exists("recording_${saved.name}") }
            waitUntil("the meter's microphone") { audio.status.value.inputRunning }
        }
    }

    @Test
    fun leavingTheAppDuringTheExportOfTwoMinutesLeavesACompleteRecording() {
        val frames = 120 * RATE
        recording("two minutes", frames, 0)
        openRecordTab().use {
            // The list is read again, as at the start of the app.
            onMain { controllers.start() }
            waitUntil("the file in the list") { record.recordings.value.orEmpty().any { it.name == "two minutes" } }
            openWindow(record.recordings.value!!.first { it.name == "two minutes" })
            onMain { tracks.select(FrameRange(0, frames.toLong())) }
            tap("tracks_fade_out", "the fade") { edits() == 1 && !state().busy }

            export()
            device.pressHome()
            poll("the app left") { device.currentPackageName != app.packageName }
            waitUntil("the export over", timeoutMs = 30_000) { state().exportedAs != null }

            val saved = File(folder, "two minutes edited.wav")
            assertEquals(frames.toLong(), framesOf(saved))
            assertNotNull(record.recordings.value!!.firstOrNull { it.file == saved })
            assertTrue(files().toString(), files().none { it.endsWith(".saving") })

            device.executeShellCommand(
                "am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n ${app.packageName}/.MainActivity",
            )
            // The Edit tab, where the export was made, uses no microphone.
            waitUntil("the app in front again") {
                device.currentPackageName == app.packageName && exists("tracks")
            }
            assertFalse("the microphone runs on the Edit tab", audio.status.value.inputRunning)
            tap("nav_record", "the Record tab, with its microphone") {
                exists("recording_two minutes edited") && audio.status.value.inputRunning
            }
        }
    }

    @Test
    fun tracksAreAddedHeardAndExportedAndStayAcrossARotationTheTabsAndATake() {
        recording("mix low", 3 * RATE, 1_000_000)
        recording("mix high", RATE, 2_000_000)
        val sources = listOf("mix low", "mix high").map { File(folder, "$it.wav") }
        val originals = sources.map { it.readBytes() }
        filesBefore = files() - sources.map { it.name }.toSet()

        openEditTab().use { scenario ->
            tap("edit_row_mix low", "the window") { state().tracks.size == 1 && exists("waveform") }
            tap("tracks_add", "the picker") { exists("pick_mix high") }
            tap("pick_mix high", "a tick") { state().picked?.size == 1 }
            tap("picker_add", "the second track") { state().tracks.size == 2 && !state().busy && exists("tracks") }
            tap("tracks_start_plus", "a start 0.01 s later") { current().start == TICKS_PER_SECOND / 100L }
            onMain { tracks.setLevel(current().id, -6) }

            val made = state()
            rotate(scenario, ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, "layout_landscape")
            assertEquals(made, state())
            rotate(scenario, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, "layout_portrait")
            tap("nav_record", "the Record tab") { exists("tool_record") }
            tap("nav_edit", "the window in its tab") { exists("tracks") }
            assertEquals(made, state())

            // What happens while it plays is collected, as it may be over when Compose lets the test go on.
            onMain { tracks.tap(0) }
            val positions = Collections.synchronizedSet(mutableSetOf<Long>())
            val watching = CoroutineScope(Dispatchers.Unconfined)
            watching.launch { tracks.cursor.collect { positions.add(it) } }
            compose.tapOn("play_Mix")
            poll("the tracks heard to their end") { positions.any { it > 0 } && !state().playing }
            watching.cancel()
            assertNull(state().problem)
            assertEquals(0L, tracks.cursor.value)
            assertTrue("the cursor did not follow: $positions", positions.size > 3)
            val heard = preview.readBytes()

            export()
            waitUntil("the new recording") { state().exportedAs != null }
            val saved = record.recordings.value!!.first()
            assertEquals(state().exportedAs, saved.name)
            assertArrayEquals("what was heard is what is exported", heard, saved.file.readBytes())
            sources.zip(originals).forEach { (file, bytes) -> assertArrayEquals(bytes, file.readBytes()) }

            // The exported recording plays in the Record tab, and the tracks are as they were.
            tap("nav_record", "the Record tab") { exists("play_${saved.name}") }
            val playedMs = AtomicLong()
            val following = CoroutineScope(Dispatchers.Unconfined)
            following.launch {
                record.playback.state.collect {
                    if (it.playing && it.recording?.file == saved.file) {
                        playedMs.set(it.durationMs)
                    }
                }
            }
            compose.tapOn("play_${saved.name}")
            poll("the exported recording heard to its end") {
                playedMs.get() > 0 && !record.playback.state.value.playing
            }
            following.cancel()
            assertEquals(3_000.0, playedMs.get().toDouble(), 50.0)
            tap("nav_edit", "the window in its tab") { exists("tracks") }

            // Home with the tracks open, and back: everything is there.
            val left = state()
            device.pressHome()
            poll("the app left") { device.currentPackageName != app.packageName }
            device.executeShellCommand(
                "am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n ${app.packageName}/.MainActivity",
            )
            waitUntil("the window in front again") { device.currentPackageName == app.packageName && exists("tracks") }
            assertEquals(left, state())

            onMain { tracks.tap(TICKS_PER_SECOND.toLong()) }
            val before = state()
            onMain { record.record() }
            poll("1 s of the take") {
                record.state.value.phase == TakePhase.Recording && record.state.value.elapsedSeconds >= 1
            }
            waitUntil("the strip of the take") { exists("record_strip") }
            secondLine("Stop recording to edit.")
            assertEquals(before.copy(blocked = true), state())
            tap("record_strip_stop", "the take saved") { record.state.value.phase == TakePhase.Idle }

            assertEquals(before, state())
            assertEquals(TICKS_PER_SECOND.toLong(), tracks.cursor.value)
            assertEquals("the export and the take: ${newFiles()}", 4, newFiles().size)
        }
    }

    @Test
    fun leavingTheAppPausesTheTracksAndRecordDuringAnExportGivesBoth() {
        recording("mix long", 120 * RATE, 0)
        filesBefore = files() - "mix long.wav"

        openEditTab().use {
            tap("edit_row_mix long", "the window") { state().tracks.size == 1 && exists("waveform") }
            onMain {
                tracks.setLevel(current().id, -3)
                tracks.play()
            }
            poll("the sound playing", timeoutMs = 60_000) {
                state().playing && tracks.cursor.value > TICKS_PER_SECOND / 2
            }
            device.pressHome()
            poll("the pause") { device.currentPackageName != app.packageName && !state().playing }
            val position = tracks.cursor.value

            device.executeShellCommand(
                "am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n ${app.packageName}/.MainActivity",
            )
            waitUntil("the window in front again") {
                device.currentPackageName == app.packageName && exists("tracks")
            }
            compose.letRun(1000)
            assertFalse("playing again by itself", state().playing)
            assertEquals(position, tracks.cursor.value)

            onMain {
                tracks.export("mix exported", only = false)
                record.record()
            }
            poll("the export and 1 s of the take", timeoutMs = 60_000) {
                !state().exporting && record.state.value.elapsedSeconds >= 1
            }
            assertNull(state().problem)
            assertEquals("mix exported", state().exportedAs)
            tap("record_strip_stop", "the take saved") { record.state.value.phase == TakePhase.Idle }

            assertEquals("the sound, the export and the take: ${newFiles()}", 3, newFiles().size)
            assertTrue(newFiles().toString(), newFiles().all { it.endsWith(".wav") })
            assertEquals(44 + 120L * RATE * 3, File(folder, "mix exported.wav").length())
        }
    }

    @Test
    fun aMelodyIsTunedHeardCutUndoneAndExported() {
        melody("melody", 1)
        val source = File(folder, "melody.wav")
        val original = source.readBytes()
        filesBefore = files() - "melody.wav"

        openEditTab().use {
            tap("edit_row_melody", "the window") { state().tracks.size == 1 && exists("waveform") }
            tap("tracks_tools", "the menu of the tools") { exists("tools_autotune") }
            tap("tools_autotune", "the notes found and the autotune on") {
                current().autotune?.on == true && exists("autotune_switch")
            }
            assertEquals(PLAYED.size, state().pitchMaps.values.single().notes.size)

            // What happens while it plays is collected, as it may be over when Compose lets the test go on.
            val positions = Collections.synchronizedSet(mutableSetOf<Long>())
            val watching = CoroutineScope(Dispatchers.Unconfined)
            watching.launch { tracks.cursor.collect { positions.add(it) } }
            compose.tapOn("play_melody")
            poll("the tuned melody heard to its end") { positions.any { it > 0 } && !state().playing }
            watching.cancel()
            assertNull(state().problem)
            val heard = preview.readBytes()
            assertFalse("the sound as recorded", heard.contentEquals(original))

            tap("autotune_done", "the usual panel") { state().tool != Tool.Autotune && !exists("autotune_switch") }
            onMain { tracks.select(FrameRange(NOTE_FRAMES.toLong(), 2L * NOTE_FRAMES)) }
            tap("tracks_cut", "the cut") { edits() == 1 && !state().busy }
            assertEquals((PLAYED.size - 1L) * NOTE_FRAMES, current().numFrames)
            tap("tracks_undo", "the undo of the cut") { edits() == 0 && !state().busy }
            assertTrue(current().autotune?.on == true)

            export()
            waitUntil("the new recording") { state().exportedAs != null }
            val saved = record.recordings.value!!.first()
            assertArrayEquals("what was heard is what is exported", heard, saved.file.readBytes())
            assertArrayEquals("the original has changed", original, source.readBytes())
        }
    }

    /** Repeat (008): from the menu and from a selection, heard, exported, and the same from a saved project. */
    @Test
    fun aPartIsRepeatedHeardExportedAndSavedInAProject() {
        // 5 s, so that what is heard, 3 s, is as long as neither the sound, the sound from the part on, nor the part.
        chirp("loop", 5 * RATE)
        val source = File(folder, "loop.wav")
        val original = source.readBytes()
        filesBefore = files() - "loop.wav"
        val project = File(app.filesDir, "projects/Repeated")

        try {
            openEditTab().use { scenario ->
                tap("edit_row_loop", "the window") { state().tracks.size == 1 && exists("waveform") }

                // Without a selection, from the menu: the whole sound. Undo takes it back.
                tap("tracks_tools", "the menu of the tools") { exists("tools_repeat") }
                tap("tools_repeat", "a copy of the whole sound") { exists("repeat_done") && edits() == 1 }
                assertEquals(10L * RATE, current().numFrames)
                tap("tracks_undo", "the undo") { edits() == 0 && !exists("repeat_done") }

                // The second second, twice more.
                onMain { tracks.select(FrameRange(RATE.toLong(), 2L * RATE)) }
                tap("tracks_repeat", "a copy of the part") { exists("repeat_done") && edits() == 1 }
                tap("repeat_copies_plus", "a second copy") { state().repeat?.copies == 2 }
                assertEquals(7L * RATE, current().numFrames)
                assertEquals(FrameRange(RATE.toLong(), 4L * RATE), state().selection)

                // The open tool survives a rotation.
                val made = state()
                rotate(scenario, ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, "layout_landscape")
                waitUntil("the tool in landscape") { exists("repeat_done") }
                assertEquals(made, state())
                rotate(scenario, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, "layout_portrait")

                // The part and its copies are what is heard.
                val heardMs = AtomicLong()
                val watching = CoroutineScope(Dispatchers.Unconfined)
                watching.launch { record.playback.state.collect { if (it.playing) heardMs.set(it.durationMs) } }
                compose.tapOn("play_loop")
                poll("the copies heard to their end") { heardMs.get() > 0 && !state().playing }
                watching.cancel()
                assertNull(state().problem)
                assertEquals(3_000.0, heardMs.get().toDouble(), 50.0)

                tap("repeat_done", "the usual panel") { state().tool == null && !exists("repeat_done") }
                assertNull(state().selection)
                export()
                waitUntil("the new recording") { state().exportedAs != null }
                val saved = record.recordings.value!!.single { it.name == state().exportedAs }
                assertEquals(7L * RATE, framesOf(saved.file))
                val exported = saved.file.readBytes()
                assertCopiesOfTheSecondSecond(original, exported)
                assertArrayEquals("the original has changed", original, source.readBytes())

                val edits = current().edits
                onMain { tracks.save() }
                waitUntil("the dialog of the name") { state().naming != null }
                onMain { tracks.saveNamed("Repeated") }
                waitUntil("the project saved") { !state().saving && state().savedAs == "Repeated" }
                closeTheWindow()
                onMain { tracks.openProject("Repeated") }
                waitUntil("the project opened") { state().project == "Repeated" && exists("waveform") }
                assertEquals(edits, current().edits)

                export()
                waitUntil("the second recording") { state().exportedAs != null }
                val again = record.recordings.value!!.single { it.name == state().exportedAs }
                assertArrayEquals("not the same file from the project", exported, again.file.readBytes())
            }
        } finally {
            closeTheWindow()
            project.deleteRecursively()
        }
    }

    /**
     * The sound of [exported] is that of [original] with its second second twice more after it, but for 5 ms at each
     * joint. Both are files of the library: 44 bytes of header, then 3 bytes a frame.
     */
    private fun assertCopiesOfTheSecondSecond(original: ByteArray, exported: ByteArray) {
        val joint = RATE / 200
        fun ByteArray.frames(first: Int, end: Int) = copyOfRange(44 + 3 * first, 44 + 3 * end)
        assertArrayEquals("before the copies", original.frames(0, 2 * RATE - joint), exported.frames(0, 2 * RATE - joint))
        for (copy in 1..2) {
            assertArrayEquals(
                "copy $copy",
                original.frames(RATE + joint, 2 * RATE - joint),
                exported.frames((1 + copy) * RATE + joint, (2 + copy) * RATE - joint),
            )
        }
        assertArrayEquals(
            "after the copies",
            original.frames(2 * RATE + joint, 5 * RATE),
            exported.frames(4 * RATE + joint, 7 * RATE),
        )
    }

    /** Volume (008): chosen and changed with the buttons and a drag, evened out, heard, exported and saved. */
    @Test
    fun theSoundsAreChangedEvenedOutHeardExportedAndSavedInAProject() {
        phrases("phrases")
        val source = File(folder, "phrases.wav")
        val original = source.readBytes()
        filesBefore = files() - "phrases.wav"
        val project = File(app.filesDir, "projects/Evened")

        try {
            openEditTab().use { scenario ->
                tap("edit_row_phrases", "the window") { state().tracks.size == 1 && exists("waveform") }
                tap("tracks_tools", "the menu of the tools") { exists("tools_volume") }
                tap("tools_volume", "the sounds found") {
                    exists("volume_done") && state().volume?.finding == false
                }
                val found = checkNotNull(state().volume)
                assertEquals(found.sounds.toString(), SOUNDS.size, found.sounds.size)
                found.sounds.zip(SOUNDS).forEach { (range, sound) ->
                    assertEquals("$range", sound.frames.first.toDouble(), range.first.toDouble(), RATE / 20.0)
                    assertEquals("$range", sound.frames.last + 1.0, range.end.toDouble(), RATE / 20.0)
                }

                // The second sound, without dragging.
                act("Choose the next sound")
                act("Choose the next sound")
                waitUntil("the second sound chosen") { state().selection == found.sounds[1] }
                tap("volume_plus", "1 dB louder") { gains() == listOf(100) }
                tap("volume_plus", "2 dB louder") { gains() == listOf(200) }
                compose.onNodeWithTag("volume_value").assertTextEquals("+2 dB")

                // Then a finger that goes 36 dp up inside it: 6 dB more, in the same step.
                compose.settle()
                compose.onNodeWithTag("waveform").performTouchInput {
                    val middle = (found.sounds[1].first + found.sounds[1].end) / 2f
                    val from = Offset(width * middle / PHRASES_FRAMES, height / 2f)
                    swipe(from, from - Offset(0f, 36.dp.toPx()), 300)
                }
                waitUntil("8 dB louder after the drag") { gains() == listOf(800) }
                assertEquals(1, edits())
                assertEquals(found.sounds[1], state().selection)

                // The open tool survives a rotation.
                val made = state()
                rotate(scenario, ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, "layout_landscape")
                waitUntil("the tool in landscape") { exists("volume_done") }
                assertEquals(made, state())
                rotate(scenario, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, "layout_portrait")

                tap("tracks_unselect", "no selection") { state().selection == null }
                tap("volume_even_out_all", "all sounds at the shared volume") { edits() == 2 }
                val even = checkNotNull(state().volume)
                even.volumes.forEach { assertEquals("$even", found.shared!!, it, 0.05f) }
                tap("volume_done", "the usual panel") { state().tool == null && !exists("volume_done") }

                // What is heard, and exported.
                onMain { tracks.tap(0) }
                val positions = Collections.synchronizedSet(mutableSetOf<Long>())
                val watching = CoroutineScope(Dispatchers.Unconfined)
                watching.launch { tracks.cursor.collect { positions.add(it) } }
                compose.tapOn("play_phrases")
                poll("the sounds heard to their end") { positions.any { it > 0 } && !state().playing }
                watching.cancel()
                assertNull(state().problem)
                val heard = preview.readBytes()

                export()
                waitUntil("the new recording") { state().exportedAs != null }
                val saved = record.recordings.value!!.single { it.name == state().exportedAs }
                val exported = saved.file.readBytes()
                assertArrayEquals("what was heard is what is exported", heard, exported)
                assertArrayEquals("the original has changed", original, source.readBytes())
                // Each sound, up or down as one piece, by what its volume was from the shared one.
                val before = samplesOf(original)
                val after = samplesOf(exported)
                assertEquals(before.size, after.size)
                SOUNDS.forEachIndexed { index, sound ->
                    val factor = 10.0.pow((found.shared!! - found.volumes[index]) / 20.0)
                    val worst = sound.frames.maxOf { abs(after[it] - factor * before[it]) }
                    val largest = sound.frames.maxOf { abs(before[it]) }
                    assertTrue("sound $index off by $worst steps", worst <= 2 + factor * largest * 0.001)
                }

                val edits = current().edits
                onMain { tracks.save() }
                waitUntil("the dialog of the name") { state().naming != null }
                onMain { tracks.saveNamed("Evened") }
                waitUntil("the project saved") { !state().saving && state().savedAs == "Evened" }
                tap("tracks_undo", "the undo of Even out all") { edits() == 1 && !state().busy }
                tap("tracks_undo", "the undo of the buttons and the drag") { edits() == 0 && !state().busy }
                closeTheWindow()
                onMain { tracks.openProject("Evened") }
                waitUntil("the project opened") { state().project == "Evened" && exists("waveform") }
                assertEquals(edits, current().edits)

                export()
                waitUntil("the second recording") { state().exportedAs != null }
                val again = record.recordings.value!!.single { it.name == state().exportedAs }
                assertArrayEquals("not the same file from the project", exported, again.file.readBytes())
            }
        } finally {
            closeTheWindow()
            project.deleteRecursively()
        }
    }

    /**
     * Tempo (008): set with the buttons and typed, heard, exported, undone, saved in a project,
     * and built in by Save this sound.
     */
    @Test
    fun aTempoIsSetHeardExportedUndoneAndSaved() {
        marked("beats", BEATS_FRAMES, BEATS_HERTZ, MARKS)
        marked("other", OTHER_FRAMES, 660.0, listOf(700, 1_700))
        val sources = listOf("beats", "other").map { File(folder, "$it.wav") }
        val originals = sources.map { it.readBytes() }
        filesBefore = files() - sources.map { it.name }.toSet()
        val project = File(app.filesDir, "projects/Faster")

        try {
            openEditTab().use { scenario ->
                tap("edit_row_beats", "the window") { state().tracks.size == 1 && exists("waveform") }
                tap("tracks_add", "the picker") { exists("pick_other") }
                tap("pick_other", "a tick") { state().picked?.size == 1 }
                tap("picker_add", "the second track") { state().tracks.size == 2 && !state().busy && exists("tracks") }
                val (beats, other) = state().tracks
                onMain { tracks.choose(beats.id) }
                waitUntil("the first track chosen") { state().currentId == beats.id }
                val second = alone(other.id)

                tap("tracks_tools", "the menu of the tools") { exists("tools_tempo") }
                tap("tools_tempo", "the tool") { exists("tempo_done") }

                // Plus and two typed numbers.
                tap("tempo_plus", "0.1 % faster") { current().tempo == 10_010 }
                for (percent in listOf(90, 125)) {
                    compose.settle()
                    tap("tempo_value", "the dialog") { exists("tempo_dialog") }
                    compose.onNodeWithTag("tempo_field").performTextReplacement("$percent")
                    tap("tempo_ok", "$percent % typed") { current().tempo == percent * 100 && !exists("tempo_dialog") }
                }
                assertNull(state().selection)

                // The open tool survives a rotation.
                val made = state()
                rotate(scenario, ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, "layout_landscape")
                waitUntil("the tool in landscape") { exists("repeat_done") }
                assertEquals(made, state())
                rotate(scenario, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, "layout_portrait")

                // The part and its copies are what is heard.
                val heardMs = AtomicLong()
                val watching = CoroutineScope(Dispatchers.Unconfined)
                watching.launch { record.playback.state.collect { if (it.playing) heardMs.set(it.durationMs) } }
                compose.tapOn("play_loop")
                poll("the copies heard to their end") { heardMs.get() > 0 && !state().playing }
                watching.cancel()
                assertNull(state().problem)
                assertEquals(3_000.0, heardMs.get().toDouble(), 50.0)

                tap("repeat_done", "the usual panel") { state().tool == null && !exists("repeat_done") }
                assertNull(state().selection)
                export()
                waitUntil("the new recording") { state().exportedAs != null }
                val saved = record.recordings.value!!.single { it.name == state().exportedAs }
                assertEquals(7L * RATE, framesOf(saved.file))
                val exported = saved.file.readBytes()
                assertCopiesOfTheSecondSecond(original, exported)
                assertArrayEquals("the original has changed", original, source.readBytes())

                val edits = current().edits
                onMain { tracks.save() }
                waitUntil("the dialog of the name") { state().naming != null }
                onMain { tracks.saveNamed("Repeated") }
                waitUntil("the project saved") { !state().saving && state().savedAs == "Repeated" }
                closeTheWindow()
                onMain { tracks.openProject("Repeated") }
                waitUntil("the project opened") { state().project == "Repeated" && exists("waveform") }
                assertEquals(edits, current().edits)

                export()
                waitUntil("the second recording") { state().exportedAs != null }
                val again = record.recordings.value!!.single { it.name == state().exportedAs }
                assertArrayEquals("not the same file from the project", exported, again.file.readBytes())
            }
        } finally {
            closeTheWindow()
            project.deleteRecursively()
        }
    }

    /**
     * The sound of [exported] is that of [original] with its second second twice more after it, but for 5 ms at each
     * joint. Both are files of the library: 44 bytes of header, then 3 bytes a frame.
     */
    private fun assertCopiesOfTheSecondSecond(original: ByteArray, exported: ByteArray) {
        val joint = RATE / 200
        fun ByteArray.frames(first: Int, end: Int) = copyOfRange(44 + 3 * first, 44 + 3 * end)
        assertArrayEquals("before the copies", original.frames(0, 2 * RATE - joint), exported.frames(0, 2 * RATE - joint))
        for (copy in 1..2) {
            assertArrayEquals(
                "copy $copy",
                original.frames(RATE + joint, 2 * RATE - joint),
                exported.frames((1 + copy) * RATE + joint, (2 + copy) * RATE - joint),
            )
        }
        assertArrayEquals(
            "after the copies",
            original.frames(2 * RATE + joint, 5 * RATE),
            exported.frames(4 * RATE + joint, 7 * RATE),
        )
    }

    /** Volume (008): chosen and changed with the buttons and a drag, evened out, heard, exported and saved. */
    @Test
    fun theSoundsAreChangedEvenedOutHeardExportedAndSavedInAProject() {
        phrases("phrases")
        val source = File(folder, "phrases.wav")
        val original = source.readBytes()
        filesBefore = files() - "phrases.wav"
        val project = File(app.filesDir, "projects/Evened")

        try {
            openEditTab().use { scenario ->
                tap("edit_row_phrases", "the window") { state().tracks.size == 1 && exists("waveform") }
                tap("tracks_tools", "the menu of the tools") { exists("tools_volume") }
                tap("tools_volume", "the sounds found") {
                    exists("volume_done") && state().volume?.finding == false
                }
                val found = checkNotNull(state().volume)
                assertEquals(found.sounds.toString(), SOUNDS.size, found.sounds.size)
                found.sounds.zip(SOUNDS).forEach { (range, sound) ->
                    assertEquals("$range", sound.frames.first.toDouble(), range.first.toDouble(), RATE / 20.0)
                    assertEquals("$range", sound.frames.last + 1.0, range.end.toDouble(), RATE / 20.0)
                }

                // The second sound, without dragging.
                act("Choose the next sound")
                act("Choose the next sound")
                waitUntil("the second sound chosen") { state().selection == found.sounds[1] }
                tap("volume_plus", "1 dB louder") { gains() == listOf(100) }
                tap("volume_plus", "2 dB louder") { gains() == listOf(200) }
                compose.onNodeWithTag("volume_value").assertTextEquals("+2 dB")

                // Then a finger that goes 36 dp up inside it: 6 dB more, in the same step.
                compose.settle()
                compose.onNodeWithTag("waveform").performTouchInput {
                    val middle = (found.sounds[1].first + found.sounds[1].end) / 2f
                    val from = Offset(width * middle / PHRASES_FRAMES, height / 2f)
                    swipe(from, from - Offset(0f, 36.dp.toPx()), 300)
                }
                waitUntil("8 dB louder after the drag") { gains() == listOf(800) }
                assertEquals(1, edits())
                assertEquals(found.sounds[1], state().selection)

                // The open tool survives a rotation.
                val made = state()
                rotate(scenario, ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, "layout_landscape")
                waitUntil("the tool in landscape") { exists("volume_done") }
                assertEquals(made, state())
                rotate(scenario, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, "layout_portrait")

                tap("tracks_unselect", "no selection") { state().selection == null }
                tap("volume_even_out_all", "all sounds at the shared volume") { edits() == 2 }
                val even = checkNotNull(state().volume)
                even.volumes.forEach { assertEquals("$even", found.shared!!, it, 0.05f) }
                tap("volume_done", "the usual panel") { state().tool == null && !exists("volume_done") }

                // What is heard, and exported.
                onMain { tracks.tap(0) }
                val positions = Collections.synchronizedSet(mutableSetOf<Long>())
                val watching = CoroutineScope(Dispatchers.Unconfined)
                watching.launch { tracks.cursor.collect { positions.add(it) } }
                compose.tapOn("play_phrases")
                poll("the sounds heard to their end") { positions.any { it > 0 } && !state().playing }
                watching.cancel()
                assertNull(state().problem)
                val heard = preview.readBytes()

                export()
                waitUntil("the new recording") { state().exportedAs != null }
                val saved = record.recordings.value!!.single { it.name == state().exportedAs }
                val exported = saved.file.readBytes()
                assertArrayEquals("what was heard is what is exported", heard, exported)
                assertArrayEquals("the original has changed", original, source.readBytes())
                // Each sound, up or down as one piece, by what its volume was from the shared one.
                val before = samplesOf(original)
                val after = samplesOf(exported)
                assertEquals(before.size, after.size)
                SOUNDS.forEachIndexed { index, sound ->
                    val factor = 10.0.pow((found.shared!! - found.volumes[index]) / 20.0)
                    val worst = sound.frames.maxOf { abs(after[it] - factor * before[it]) }
                    val largest = sound.frames.maxOf { abs(before[it]) }
                    assertTrue("sound $index off by $worst steps", worst <= 2 + factor * largest * 0.001)
                }

                val edits = current().edits
                onMain { tracks.save() }
                waitUntil("the dialog of the name") { state().naming != null }
                onMain { tracks.saveNamed("Evened") }
                waitUntil("the project saved") { !state().saving && state().savedAs == "Evened" }
                tap("tracks_undo", "the undo of Even out all") { edits() == 1 && !state().busy }
                tap("tracks_undo", "the undo of the buttons and the drag") { edits() == 0 && !state().busy }
                closeTheWindow()
                onMain { tracks.openProject("Evened") }
                waitUntil("the project opened") { state().project == "Evened" && exists("waveform") }
                assertEquals(edits, current().edits)

                export()
                waitUntil("the second recording") { state().exportedAs != null }
                val again = record.recordings.value!!.single { it.name == state().exportedAs }
                assertArrayEquals("not the same file from the project", exported, again.file.readBytes())
            }
        } finally {
            closeTheWindow()
            project.deleteRecursively()
        }
    }

    /**
     * Tempo (008): set with the buttons and typed, heard, exported, undone, saved in a project,
     * and built in by Save this sound.
     */
    @Test
    fun aTempoIsSetHeardExportedUndoneAndSaved() {
        marked("beats", BEATS_FRAMES, BEATS_HERTZ, MARKS)
        marked("other", OTHER_FRAMES, 660.0, listOf(700, 1_700))
        val sources = listOf("beats", "other").map { File(folder, "$it.wav") }
        val originals = sources.map { it.readBytes() }
        filesBefore = files() - sources.map { it.name }.toSet()
        val project = File(app.filesDir, "projects/Faster")

        try {
            openEditTab().use { scenario ->
                tap("edit_row_beats", "the window") { state().tracks.size == 1 && exists("waveform") }
                tap("tracks_add", "the picker") { exists("pick_other") }
                tap("pick_other", "a tick") { state().picked?.size == 1 }
                tap("picker_add", "the second track") { state().tracks.size == 2 && !state().busy && exists("tracks") }
                val (beats, other) = state().tracks
                onMain { tracks.choose(beats.id) }
                waitUntil("the first track chosen") { state().currentId == beats.id }
                val second = alone(other.id)

                tap("tracks_tools", "the menu of the tools") { exists("tools_tempo") }
                tap("tools_tempo", "the tool") { exists("tempo_done") }

                // Without dragging: plus, the slider and a typed number.
                tap("tempo_plus", "0.1 % faster") { current().tempo == 10_010 }
                compose.settle()
                compose.onNodeWithTag("tempo_slider").performSemanticsAction(SemanticsActions.SetProgress) { it(90f) }
                waitUntil("90 % with the slider") { current().tempo == 9_000 }
                tap("tempo_value", "the dialog") { exists("tempo_dialog") }
                compose.onNodeWithTag("tempo_field").performTextReplacement("125")
                tap("tempo_ok", "125 % typed") { current().tempo == 12_500 && !exists("tempo_dialog") }

                // A finger on the middle of the sound, taken half as far again: about two thirds of the tempo.
                compose.settle()
                compose.onNodeWithTag("waveform").performTouchInput {
                    swipe(Offset(width * 0.5f, height / 2f), Offset(width * 0.75f, height / 2f), 300)
                }
                waitUntil("slower by the drag") { current().tempo != 12_500 }
                assertTrue("${current().tempo}", current().tempo in 7_800..8_900)
                assertNull(state().selection)
                undoTempo(12_500)

                // The open tool survives a rotation.
                val made = state()
                rotate(scenario, ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, "layout_landscape")
                waitUntil("the tool in landscape") { exists("tempo_done") }
                assertEquals(made, state())
                rotate(scenario, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, "layout_portrait")

                val mix = heardAndExported()
                val alone = alone(beats.id)
                assertStretched(alone, 12_500)
                assertArrayEquals("the other track has moved", second, alone(other.id))
                assertEquals(other, state().tracks[1])
                assertEquals(maxOf(alone.size, second.size), samplesOf(mix).size)

                undoTempo(9_000)
                assertStretched(alone(beats.id), 9_000)
                undoTempo(10_010)
                undoTempo(10_000)
                assertStretched(alone(beats.id), 10_000)

                onMain { tracks.setTempo(8_000) }
                waitUntil("80 %") { current().tempo == 8_000 }
                val slower = alone(beats.id)
                assertStretched(slower, 8_000)
                tap("tempo_done", "the usual panel") { state().tool == null && !exists("tempo_done") }

                onMain { tracks.save() }
                waitUntil("the dialog of the name") { state().naming != null }
                onMain { tracks.saveNamed("Faster") }
                waitUntil("the project saved") { !state().saving && state().savedAs == "Faster" }
                val saved = heardAndExported()
                closeTheWindow()
                onMain { tracks.openProject("Faster") }
                waitUntil("the project opened") { state().project == "Faster" && exists("waveform") }
                assertEquals(listOf(8_000, 10_000), state().tracks.map { it.tempo })
                assertArrayEquals("not the same file from the project", saved, heardAndExported())

                // Save this sound builds the tempo in: the same is heard.
                onMain { tracks.choose(state().tracks[0].id) }
                tap("tracks_more", "the menu of the window") { exists("more_save_sound") }
                tap("more_save_sound", "the dialog of the sound") { exists("sound_dialog") }
                tap("sound_replace", "replace") { exists("sound_confirm") }
                tap("sound_confirm", "the sound saved") { current().tempo == 10_000 && !state().saving }
                assertNull(state().problem)
                assertStretched(samplesOf(current().recording.file.readBytes()), 8_000)
                val built = alone(current().id)
                assertEquals(slower.size, built.size)
                assertTrue("more than 4 steps apart", slower.indices.all { abs(slower[it] - built[it]) <= 4 })
                undoTempo(8_000)
                assertArrayEquals(slower, alone(current().id))
                sources.zip(originals).forEach { (file, bytes) -> assertArrayEquals(bytes, file.readBytes()) }
            }
        } finally {
            closeTheWindow()
            project.deleteRecursively()
        }
    }

    /**
     * Automatic tempo (008 and 010): one tap on Match puts the beats on those of the reference, one Undo takes it back,
     * a track without a beat is marked and matched, a tempo corrected by hand is saved in a project, and a take during
     * the search gives the match up.
     */
    @Test
    fun matchPutsTheBeatsOnTheReference() {
        hits("one", BEAT, FIRST_BEAT, 9)
        // Short: the mix is heard twice to its end, in real time.
        hits("two", FASTER_BEAT, OTHER_FIRST_BEAT, 9)
        // A held note: no beat.
        marked("three", 9 * RATE, 523.0, emptyList())
        val sources = listOf("one", "two", "three").map { File(folder, "$it.wav") }
        val originals = sources.map { it.readBytes() }
        filesBefore = files() - sources.map { it.name }.toSet()
        val project = File(app.filesDir, "projects/Beats")

        try {
            openEditTab().use {
                tap("edit_row_one", "the window") { state().tracks.size == 1 && exists("waveform") }
                for ((count, name) in listOf("two", "three").withIndex()) {
                    tap("tracks_add", "the picker") { exists("pick_$name") }
                    tap("pick_$name", "a tick") { state().picked?.size == 1 }
                    tap("picker_add", "one more track") {
                        state().tracks.size == count + 2 && !state().busy && exists("tracks")
                    }
                }
                onMain {
                    val (one, two, three) = tracks.state.value.tracks
                    tracks.moveTo(one.id, REFERENCE_AT_MS.toLong() * TICKS_PER_SECOND / 1000)
                    tracks.moveTo(two.id, OTHER_AT_MS.toLong() * TICKS_PER_SECOND / 1000)
                    tracks.moveTo(three.id, TICKS_PER_SECOND.toLong())
                    tracks.choose(two.id)
                }
                waitUntil("the second track chosen") { state().currentId == state().tracks[1].id }
                val before = state().tracks
                val (one, two, three) = before

                openTempoTool()
                tapMatch()
                val matched = state().tracks
                assertEquals("the reference", one, matched[0])
                assertEquals("without a beat", three, matched[2])
                assertEquals(BEAT, FASTER_BEAT * 10_000 / matched[1].tempo, 0.000_6)
                assertTrue("not moved", two.start != matched[1].start)
                secondLine("two matched. No clear beat in three.")

                // In the written files, each beat and half beat of the track is on one of the reference.
                heardAndExported()
                assertOnTheGrid(alone(one.id), one.start)
                assertOnTheGrid(alone(two.id), matched[1].start)

                tap("tracks_undo", "all of the match back") { state().tracks == before && !state().busy }
                tapMatch()
                assertEquals(matched, state().tracks)

                markAndMatch(three.id)

                // Corrected by hand, from the matched value.
                tap("tempo_plus", "0.1 % faster") { current().tempo == matched[1].tempo + 10 }
                val corrected = state().tracks
                onMain { tracks.choose(one.id) }
                waitUntil("the first track chosen") { state().currentId == one.id }
                tapMatch()
                assertEquals("the corrected track is left alone", corrected, state().tracks)
                secondLine("No clear beat in three. two was set by hand.")

                onMain { tracks.save() }
                waitUntil("the dialog of the name") { state().naming != null }
                onMain { tracks.saveNamed("Beats") }
                waitUntil("the project saved") { !state().saving && state().savedAs == "Beats" }
                val saved = heardAndExported()
                closeTheWindow()
                onMain { tracks.openProject("Beats") }
                waitUntil("the project opened") { state().project == "Beats" && exists("waveform") }
                assertEquals(corrected.map { it.tempo to it.start }, state().tracks.map { it.tempo to it.start })
                assertArrayEquals("not the same file from the project", saved, heardAndExported())

                // Tracks of another tempo again, then a take while the beats are being found.
                onMain { tracks.choose(tracks.state.value.tracks[1].id) }
                openTempoTool()
                onMain { tracks.setTempo(10_000) }
                waitUntil("100 %") { current().tempo == 10_000 }
                val unmatched = state().tracks
                onMain {
                    tracks.match()
                    // In the same turn of the main thread: the search cannot have ended.
                    assertNotNull(tracks.state.value.match?.percent)
                    record.record()
                }
                poll("1 s of the take") { record.state.value.elapsedSeconds >= 1 }
                assertNull(state().match?.percent)
                tap("record_strip_stop", "the take saved") { record.state.value.phase == TakePhase.Idle }
                assertEquals("nothing has changed", unmatched, state().tracks)
                assertNull(state().match?.said)

                tapMatch()
                assertTrue("not matched", current().tempo != 10_000)
                sources.zip(originals).forEach { (file, bytes) -> assertArrayEquals(bytes, file.readBytes()) }
            }
        } finally {
            closeTheWindow()
            project.deleteRecursively()
        }
    }

    /** Part 2: the drawing and the buttons of the notes, with the real library. */
    @Test
    fun aNoteIsCorrectedByHandHeardAndExported() {
        melody("notes", 1)
        val source = File(folder, "notes.wav")
        val original = source.readBytes()
        filesBefore = files() - "notes.wav"

        openEditTab().use {
            tap("edit_row_notes", "the window") { state().tracks.size == 1 && exists("waveform") }
            tap("tracks_tools", "the menu of the tools") { exists("tools_autotune") }
            tap("tools_autotune", "the notes in the place of the waveform") {
                current().autotune?.on == true && exists("notes_drawing")
            }

            // The second note, which goes to C4: a tap chooses it, + and a drag move it.
            compose.onNodeWithTag("notes_drawing").performTouchInput { click(onNote(1, 60)) }
            waitUntil("the note chosen") { exists("notes_name") }
            compose.onNodeWithTag("notes_name").assertTextEquals("C4")
            tap("notes_higher", "a semitone up") { fixes() == listOf(61) }
            compose.onNodeWithTag("notes_name").assertTextEquals("C♯4")
            dragNoteUp(1, 61)
            waitUntil("another semitone up, by a drag") { fixes() == listOf(62) }
            compose.onNodeWithTag("notes_name").assertTextEquals("D4")
            tap("notes_original", "the note as played") { fixes() == listOf<Int?>(null) }
            tap("notes_automatic", "the note automatic again") { fixes().isEmpty() }
            tap("tracks_undo", "the undo") { fixes() == listOf<Int?>(null) }
            tap("tracks_undo", "the second undo") { fixes() == listOf(62) }

            // From the start, so that every position that is seen after it is one of the playback.
            onMain {
                tracks.removeSelection()
                tracks.tap(0)
            }
            val positions = Collections.synchronizedSet(mutableSetOf<Long>())
            val watching = CoroutineScope(Dispatchers.Unconfined)
            watching.launch { tracks.cursor.collect { positions.add(it) } }
            compose.tapOn("play_notes")
            poll("the corrected melody heard to its end") { positions.any { it > 0 } && !state().playing }
            watching.cancel()
            assertNull(state().problem)
            val heard = preview.readBytes()

            export()
            waitUntil("the new recording") { state().exportedAs != null }
            val saved = record.recordings.value!!.first()
            assertArrayEquals("what was heard is what is exported", heard, saved.file.readBytes())
            assertArrayEquals("the original has changed", original, source.readBytes())
        }
    }

    @Test
    fun backAndATakeDuringASearchLeaveTheTrackAsItWas() {
        melody("long melody", LONG_MELODIES)
        filesBefore = files() - "long melody.wav"

        openEditTab().use {
            tap("edit_row_long melody", "the window") { state().tracks.size == 1 && exists("waveform") }
            val before = current()

            openAutotune()
            poll("the search under way") { (state().finding ?: 0) > 0 }
            // The handler of the back button is that of the composition that shows the search.
            compose.drawFrame()
            device.pressBack()
            waitUntil("the usual panel, the search given up") { state().tool != Tool.Autotune && state().finding == null }
            assertEquals(before, current())
            assertTrue(state().pitchMaps.isEmpty())

            openAutotune()
            poll("the search under way again") { (state().finding ?: 0) > 0 }
            onMain { record.record() }
            poll("1 s of the take") {
                record.state.value.phase == TakePhase.Recording && record.state.value.elapsedSeconds >= 1
            }
            assertNull(state().finding)
            assertEquals(before, current())
            assertTrue(state().pitchMaps.isEmpty())
            tap("record_strip_stop", "the take saved") { record.state.value.phase == TakePhase.Idle }
            assertNull(state().problem)

            // The panel is still there, and its switch searches anew.
            compose.tapOn("autotune_switch")
            waitUntil("the notes found and the autotune on", timeoutMs = 60_000) { current().autotune?.on == true }
            assertEquals(PLAYED.size * LONG_MELODIES, state().pitchMaps.values.single().notes.size)
        }
    }
}

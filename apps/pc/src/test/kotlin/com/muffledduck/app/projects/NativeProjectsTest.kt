package com.muffledduck.app.projects

import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.audio.NativeTunerEngine
import com.muffledduck.app.createRecordController
import com.muffledduck.app.edit.EditKind
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.fakes.FakeCallMonitor
import com.muffledduck.app.fakes.FakeFilePlayer
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.fakes.FakeToneEngine
import com.muffledduck.app.fakes.FakeTunerEngine
import com.muffledduck.app.record.Recording
import com.muffledduck.app.tracks.NativeTrackEngine
import com.muffledduck.app.tracks.TICKS_PER_SECOND
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksController
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A name that only survives if paths cross JNI as UTF-8 and reach the system as such. */
private const val ODD_NAME = "Répétition 🎷 #2"

/** A project with the real library: the window saves it, closes, opens it and exports (ADR 0015, AC3). */
@OptIn(ExperimentalCoroutinesApi::class)
class NativeProjectsTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private lateinit var folder: File
    private lateinit var projects: File
    private lateinit var tracks: TracksController
    private lateinit var recordings: () -> List<Recording>

    @Before
    fun setUp() {
        folder = temporary.newFolder(ODD_NAME)
        projects = File(folder, "Projects")
    }

    /** Once the recordings are there. */
    private fun start() {
        val record = createRecordController(
            AudioController(FakeTunerEngine(), FakeToneEngine(), scope, autoPoll = false),
            NativeTunerEngine(), folder, FakeCallMonitor(), FakeFilePlayer(), FakeRecordingSharer(), scope, dispatcher,
            postToMain = { it() }, previewFile = File(temporary.root, "preview.wav"),
            trackEngine = NativeTrackEngine(), projectsFolder = projects,
            safetyFile = File(temporary.root, "unsaved.muffledduck"),
        )
        record.start()
        run()
        tracks = record.tracks
        recordings = { record.recordings.value.orEmpty() }
    }

    private fun run() = scope.runCurrent()

    private fun sound(name: String) = recordings().single { it.name == name }

    private fun add(names: List<String>) {
        tracks.open(sound(names.first()))
        run()
        if (names.size > 1) {
            tracks.openPicker()
            names.drop(1).forEach { tracks.toggle(sound(it)) }
            tracks.addPicked()
            run()
        }
    }

    private fun export(name: String): ByteArray {
        tracks.export(name, false)
        run()
        assertEquals(name, tracks.state.value.exportedAs)
        return File(folder, "$name.wav").readBytes()
    }

    private fun edit(track: Track, kind: EditKind, first: Long, end: Long) {
        tracks.choose(track.id)
        tracks.select(FrameRange(first, end))
        tracks.apply(kind)
        run()
    }

    @Test
    fun theExportOfAProjectOpenedAgainIsTheSameFileByteForByte() {
        recording(ODD_NAME, 48_000, 3 * 48_000, 3_000_000)
        recording("sax", 44_100, 2 * 44_100, 5_000_000)
        recording("drums", 48_000, 48_000, 2_000_000)
        start()
        add(listOf(ODD_NAME, "sax", "drums"))
        val (first, second, third) = tracks.state.value.tracks
        edit(first, EditKind.Trim, 4_800, 120_000)
        edit(first, EditKind.FadeIn, 0, 9_600)
        edit(second, EditKind.Cut, 22_050, 44_100)
        edit(second, EditKind.FadeOut, 30_000, 60_000)
        tracks.moveTo(second.id, TICKS_PER_SECOND / 2L + 7)
        tracks.setLevel(second.id, -5)
        tracks.setMuted(third.id, true)
        run()
        val before = export("before")
        val shown = tracks.state.value.tracks

        tracks.save()
        run()
        tracks.saveNamed(ODD_NAME)
        run()
        assertEquals(ODD_NAME, tracks.state.value.savedAs)
        tracks.leave()
        run()
        assertTrue(tracks.state.value.tracks.isEmpty())
        tracks.openProject(ODD_NAME)
        run()

        val opened = tracks.state.value
        assertNull(opened.problem)
        assertTrue(opened.cannotOpen.isEmpty())
        assertEquals(shown.map { listOf(it.edits, it.start, it.levelDb, it.muted, it.numFrames) },
            opened.tracks.map { listOf(it.edits, it.start, it.levelDb, it.muted, it.numFrames) })
        assertTrue(opened.tracks.all { it.recording.file.parentFile == File(projects, ODD_NAME) })
        assertArrayEquals(before, export("after"))
    }

    /** The times are read in the log of the tests; the limit is that of ADR 0015. */
    @Test
    fun eightTracksOfTwoMinutesAreSavedAndOpenedEachInUnder3Seconds() {
        val names = (1..8).map { "take $it" }
        names.forEachIndexed { index, name -> recording(name, 48_000, 120 * 48_000, 100_000 + index) }
        start()
        add(names)
        assertEquals(8, tracks.state.value.tracks.size)

        tracks.save()
        run()
        var at = System.nanoTime()
        tracks.saveNamed("Long")
        run()
        val saveMs = (System.nanoTime() - at) / 1_000_000
        assertEquals("Long", tracks.state.value.savedAs)
        tracks.leave()
        run()
        at = System.nanoTime()
        tracks.openProject("Long")
        run()
        val openMs = (System.nanoTime() - at) / 1_000_000
        assertEquals(8, tracks.state.value.tracks.size)
        assertTrue(tracks.state.value.cannotOpen.isEmpty())

        println("8 tracks of 2 minutes: saved in $saveMs ms, opened in $openMs ms")
        assertTrue("save: $saveMs ms", saveMs < 3_000)
        assertTrue("open: $openMs ms", openMs < 3_000)
    }

    /** A mono 24-bit WAV of [frames] frames, all different enough that two copies cannot be mistaken. */
    private fun recording(name: String, sampleRate: Int, frames: Int, step: Int) {
        val data = frames * 3
        val bytes = ByteBuffer.allocate(44 + data + data % 2).order(ByteOrder.LITTLE_ENDIAN)
        bytes.put("RIFF".toByteArray()).putInt(36 + data + data % 2).put("WAVE".toByteArray())
        bytes.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(sampleRate)
        bytes.putInt(sampleRate * 3).putShort(3).putShort(24)
        bytes.put("data".toByteArray()).putInt(data)
        for (frame in 0 until frames) {
            // Within a quarter of full scale.
            val sample = ((frame.toLong() * step) % 4_000_000).toInt() - 2_000_000
            bytes.put(sample.toByte()).put((sample shr 8).toByte()).put((sample shr 16).toByte())
        }
        File(folder, "$name.wav").writeBytes(bytes.array())
    }
}

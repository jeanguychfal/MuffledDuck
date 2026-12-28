package com.muffledduck.app.projects

import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.audio.NativeTunerEngine
import com.muffledduck.app.fakes.FakeCallMonitor
import com.muffledduck.app.fakes.FakeFilePlayer
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.fakes.FakeToneEngine
import com.muffledduck.app.fakes.FakeTunerEngine
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.MusicalKey
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.tracks.Shapes
import com.muffledduck.app.tracks.NativePitchEngine
import com.muffledduck.app.record.Recording
import com.muffledduck.app.tracks.NativeTrackEngine
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksController
import com.muffledduck.app.tracks.TracksProblem
import com.muffledduck.app.wiring.AppControllers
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
        val controllers = AppControllers(
            AudioController(FakeTunerEngine(), FakeToneEngine(), scope, autoPoll = false),
            NativeTunerEngine(), folder, FakeCallMonitor(), FakeFilePlayer(), FakeRecordingSharer(), scope, dispatcher,
            postToMain = { it() }, previewFile = File(temporary.root, "preview.wav"), importDispatcher = dispatcher,
            pitchEngine = NativePitchEngine(),
            trackEngine = NativeTrackEngine(), projectsFolder = projects,
            safetyFile = File(temporary.root, "unsaved.muffledduck"),
        )
        val record = controllers.record
        controllers.start()
        run()
        tracks = controllers.tracks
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

    /** 008, AC11: the copies are the same after the project is closed and opened. */
    @Test
    fun theExportOfARepeatedProjectOpenedAgainIsTheSameFileByteForByte() {
        recording(ODD_NAME, 48_000, 3 * 48_000, 3_000_000)
        recording("sax", 44_100, 2 * 44_100, 5_000_000)
        start()
        add(listOf(ODD_NAME, "sax"))
        val (first, second) = tracks.state.value.tracks
        // With silence between the copies, then a cut across one of them.
        repeatPart(first, FrameRange(24_000, 72_000), 3, TICKS_PER_SECOND * 5L / 4)
        edit(first, EditKind.Cut, 90_000, 130_000)
        // The whole of the other one, at its own rate, with no gap.
        repeatPart(second, FrameRange(0, 2 * 44_100), 2, TICKS_PER_SECOND * 2L)
        val before = export("before")
        val shown = tracks.state.value.tracks
        assertEquals(
            listOf(listOf(EditKind.Repeat, EditKind.Cut), listOf(EditKind.Repeat)),
            shown.map { track -> track.edits.map { it.kind } },
        )

        saveFirst("Jam")
        tracks.leave()
        run()
        tracks.openProject("Jam")
        run()

        assertNull(tracks.state.value.problem)
        assertEquals(shown.map { it.edits to it.numFrames }, tracks.state.value.tracks.map { it.edits to it.numFrames })
        assertArrayEquals(before, export("after"))
    }

    /** As in the window: the part is selected, the tool is opened, set and closed. [every] is in ticks. */
    private fun repeatPart(track: Track, part: FrameRange, copies: Int, every: Long) {
        tracks.choose(track.id)
        tracks.select(part)
        tracks.openRepeat()
        tracks.setCopies(copies)
        tracks.setEvery(every)
        tracks.closeTool()
        run()
    }

    /** Notes 40 cents high, with harmonics, so that the autotune has what to correct. */
    private fun melody(name: String) {
        val rate = 48_000
        val bytes = ByteBuffer.allocate(44 + 3 * 2 * rate).order(ByteOrder.LITTLE_ENDIAN)
        bytes.put("RIFF".toByteArray()).putInt(36 + 6 * rate).put("WAVE".toByteArray())
        bytes.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate)
        bytes.putInt(rate * 3).putShort(3).putShort(24).put("data".toByteArray()).putInt(6 * rate)
        var phase = 0.0
        for (frame in 0 until 2 * rate) {
            val midi = (if (frame < rate) 57 else 60) + 0.4
            phase += 2 * Math.PI * 440.0 * Math.pow(2.0, (midi - 69) / 12) / rate
            val value = 0.2 * kotlin.math.sin(phase) + 0.1 * kotlin.math.sin(2 * phase) + 0.05 * kotlin.math.sin(3 * phase)
            val sample = (value * 8_388_607).toInt()
            bytes.put(sample.toByte()).put((sample shr 8).toByte()).put((sample shr 16).toByte())
        }
        File(folder, "$name.wav").writeBytes(bytes.array())
    }

    /** 007 with 006: the correction is the same after the project is closed and opened, and once written. */
    @Test
    fun theExportOfATunedProjectOpenedAgainIsTheSameFileByteForByte() {
        melody(ODD_NAME)
        start()
        add(listOf(ODD_NAME))
        val plain = export("plain")
        tracks.openAutotune(440f)
        run()
        tracks.setKey(MusicalKey(0, minor = false), 442f)
        tracks.setStrength(80)
        // The second note goes a semitone up, by hand.
        val rate = 48_000L
        tracks.select(FrameRange(rate, 2 * rate))
        tracks.moveNotes(1)
        tracks.removeSelection()
        tracks.closeAutotune()
        run()
        val before = export("before")
        assertTrue("corrected", !before.contentEquals(plain))
        val autotune = tracks.state.value.current!!.autotune
        assertTrue("a note corrected by hand", autotune!!.fixes.isNotEmpty())

        saveFirst("Jam")
        tracks.leave()
        run()
        tracks.openProject("Jam")
        run()

        assertNull(tracks.state.value.problem)
        assertEquals(autotune, tracks.state.value.current!!.autotune)
        assertArrayEquals(before, export("after"))

        tracks.saveSound(true, "")
        run()
        assertNull(tracks.state.value.problem)
        assertNull(tracks.state.value.current!!.autotune)
        assertArrayEquals(before, export("written"))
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

    /** The samples of a 24-bit mono WAV. */
    private fun samples(wav: ByteArray): IntArray {
        val bytes = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        var at = 12
        while (String(wav, at, 4) != "data") {
            at += 8 + bytes.getInt(at + 4) + bytes.getInt(at + 4) % 2
        }
        val first = at + 8
        return IntArray(bytes.getInt(at + 4) / 3) {
            val i = first + 3 * it
            (wav[i].toInt() and 0xFF) or ((wav[i + 1].toInt() and 0xFF) shl 8) or (wav[i + 2].toInt() shl 16)
        }
    }

    private fun saveFirst(name: String) {
        tracks.save()
        run()
        tracks.saveNamed(name)
        run()
    }

    private fun saveSound(replace: Boolean) {
        tracks.saveSound(replace, tracks.proposedCopyName())
        run()
        assertNull(tracks.state.value.problem)
        assertTrue(tracks.state.value.current!!.edits.isEmpty())
    }

    /** The most that two 24-bit WAVs of one length differ by, in steps. */
    private fun apart(first: ByteArray, second: ByteArray): Int {
        val a = samples(first)
        val b = samples(second)
        assertEquals(a.size, b.size)
        return a.indices.maxOf { kotlin.math.abs(a[it] - b[it]) }
    }

    /** Two tracks at 0 dB and one rate, with edits; [second] starts at it, in ticks. */
    private fun savedPair(second: Long) {
        recording("guitar", 48_000, 3 * 48_000, 3_000_000)
        recording("sax", 48_000, 2 * 48_000, 5_000_000)
        start()
        add(listOf("guitar", "sax"))
        saveFirst("Jam")
        val (first, other) = tracks.state.value.tracks
        edit(first, EditKind.Trim, 4_800, 120_000)
        edit(first, EditKind.FadeIn, 0, 9_600)
        edit(other, EditKind.Cut, 22_050, 44_100)
        edit(other, EditKind.FadeOut, 30_000, 70_000)
        tracks.moveTo(other.id, second)
        run()
    }

    /** AC17: at 0 dB and at the rate of the mix, the export is the same, sample for sample. */
    @Test
    fun aSoundSavedWithItsEditsAt0DbAndTheMixsRateExportsTheSameSamples() {
        savedPair(5L * TICKS_PER_SECOND + 7)
        val before = export("before")

        tracks.choose(tracks.state.value.tracks[0].id)
        saveSound(replace = true)
        assertArrayEquals(before, export("replaced"))
        tracks.choose(tracks.state.value.tracks[1].id)
        saveSound(replace = false)
        assertArrayEquals(before, export("copied"))
    }

    /**
     * Where another track is heard at the same time, a fade is added to it before the save, and rounded to 24 bits
     * before the addition after it: 1 step at most.
     */
    @Test
    fun aSoundSavedUnderAnotherTrackExportsWithin1Step() {
        savedPair(TICKS_PER_SECOND / 2L + 7)
        val before = export("before")
        for ((number, track) in tracks.state.value.tracks.withIndex()) {
            tracks.choose(track.id)
            saveSound(replace = true)
            val most = apart(before, export("after $number"))
            assertTrue("$most steps", most <= 1)
        }
    }

    /** AC17: with a level or a conversion, 4 steps of 24 bits at most, and the same length. */
    @Test
    fun aSoundSavedWithItsEditsAndALevelOrAnotherRateExportsWithin4Steps() {
        recording("guitar", 48_000, 3 * 48_000, 3_000_000)
        recording("sax", 44_100, 2 * 44_100, 5_000_000)
        start()
        add(listOf("guitar", "sax"))
        saveFirst("Jam")
        val (first, second) = tracks.state.value.tracks
        edit(first, EditKind.FadeOut, 40_000, 100_000)
        edit(second, EditKind.Cut, 22_050, 44_100)
        edit(second, EditKind.FadeIn, 0, 4_410)
        tracks.setLevel(first.id, -5)
        tracks.setLevel(second.id, 6)
        tracks.moveTo(second.id, TICKS_PER_SECOND / 3L + 11)
        run()
        val before = export("before")

        for ((number, track) in listOf(first, second).withIndex()) {
            tracks.choose(track.id)
            saveSound(replace = true)
            val most = apart(before, export("after $number"))
            println("save this sound ${number + 1}: $most steps of 24 bits")
            assertTrue("$most steps", most <= 4)
        }
    }

    @Test
    fun aFloatSoundAboveTheMaximumWhoseLevelCannotFollowIsRefused() {
        floatRecording("loud", 48_000, 48_000, 1.5f)
        start()
        add(listOf("loud"))
        saveFirst("Jam")
        val track = tracks.state.value.tracks.single()
        edit(track, EditKind.FadeIn, 0, 9_600)
        // 1.5 is 3.5 dB above the maximum: the level would have to go up by 4, past 12.
        tracks.setLevel(track.id, 9)
        scope.runCurrent()
        val files = File(projects, "Jam").list()!!.sorted()
        val project = File(projects, "Jam/project.muffledduck").readBytes()

        tracks.saveSound(true, "")
        run()

        assertEquals(TracksProblem.TooLoud, tracks.state.value.problem)
        assertEquals(1, tracks.state.value.current!!.edits.size)
        assertEquals(files, File(projects, "Jam").list()!!.sorted())
        assertArrayEquals(project, File(projects, "Jam/project.muffledduck").readBytes())
    }

    /** AC21: what is heard keeps the 4 steps of AC17 of 006, and Undo gives back the sound and the level. */
    @Test
    fun aFloatSoundAboveTheMaximumIsSavedTurnedDownAndSoundsAsBefore() {
        floatRecording("loud", 48_000, 48_000, 1.5f)
        start()
        add(listOf("loud"))
        saveFirst("Jam")
        val track = tracks.state.value.tracks.single()
        edit(track, EditKind.FadeIn, 0, 9_600)
        tracks.setLevel(track.id, -5)
        scope.runCurrent()
        val before = export("before")

        tracks.saveSound(true, "")
        scope.runCurrent()

        val saved = tracks.state.value
        assertNull(saved.problem)
        assertEquals(4, saved.raisedByDb)
        assertEquals(-1, saved.current!!.levelDb)
        val written = samples(saved.current!!.recording.file.readBytes())
        val highest = written.maxOf { kotlin.math.abs(it) } / 8_388_608.0
        assertTrue("$highest", highest < 0.99 && highest > 0.85)
        val most = apart(before, export("after"))
        assertTrue("$most steps", most <= 4)

        tracks.undo()
        scope.runCurrent()
        assertEquals(-5, tracks.state.value.current!!.levelDb)
        assertEquals(1, tracks.state.value.current!!.edits.size)
        assertArrayEquals(before, export("undone"))
    }

    /** 008, AC34: the tempo is built into the written sound; what is heard stays, and Undo gives the sound back. */
    @Test
    fun aSoundSavedAtATempoAndTurnedDownSoundsAsBeforeAndComesBack() {
        floatRecording("loud", 48_000, 3 * 48_000, 1.5f, hertz = 220.0)
        start()
        add(listOf("loud"))
        saveFirst("Jam")
        tracks.setLevel(tracks.state.value.tracks.single().id, -5)
        tracks.openTempo()
        tracks.setTempo(9_000)
        tracks.closeTool()
        run()
        assertEquals(9_000, tracks.state.value.current!!.tempo)
        val before = export("before")

        tracks.saveSound(true, "")
        run()

        val saved = tracks.state.value
        assertNull(saved.problem)
        assertTrue("${saved.raisedByDb}", saved.raisedByDb > 0)
        assertEquals(SAME_TEMPO, saved.current!!.tempo)
        val most = apart(before, export("after")) // also the same length
        assertTrue("$most steps", most <= 4)

        tracks.undo()
        run()
        assertEquals(9_000, tracks.state.value.current!!.tempo)
        assertEquals(-5, tracks.state.value.current!!.levelDb)
        assertArrayEquals(before, export("undone"))
    }

    @Test
    fun theWaveformAfterASaveTurnedDownIsThatOfTheProjectOpenedAgain() {
        floatRecording("loud", 48_000, 48_000, 3.0f)
        start()
        add(listOf("loud"))
        saveFirst("Jam")
        edit(tracks.state.value.tracks.single(), EditKind.FadeIn, 0, 9_600)
        tracks.saveSound(true, "")
        scope.runCurrent()
        assertNull(tracks.state.value.problem)
        assertEquals(10, tracks.state.value.raisedByDb)
        fun shown(): Pair<FloatArray, Float> = tracks.state.value.let {
            val shape = it.shapes.getValue(it.current!!.id)
            shape to Shapes.scale(it.current!!, shape)
        }
        val (shape, scale) = shown()

        start()
        tracks.openProject("Jam")
        scope.runCurrent()
        val (again, scaleAgain) = shown()
        assertArrayEquals(again, shape, 0f)
        // The project file has the scale to a thousandth.
        assertEquals(scaleAgain, scale, 0.001f)
    }

    /** A mono 32-bit float WAV that holds [level] throughout, or with [hertz] a tone that peaks at it. */
    private fun floatRecording(name: String, sampleRate: Int, frames: Int, level: Float, hertz: Double? = null) {
        val data = frames * 4
        val bytes = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
        bytes.put("RIFF".toByteArray()).putInt(36 + data)
        bytes.put("WAVE".toByteArray())
        bytes.put("fmt ".toByteArray()).putInt(16).putShort(3).putShort(1).putInt(sampleRate)
        bytes.putInt(sampleRate * 4).putShort(4).putShort(32)
        bytes.put("data".toByteArray()).putInt(data)
        repeat(frames) {
            val wave = hertz?.let { tone -> kotlin.math.sin(2 * Math.PI * tone * it / sampleRate).toFloat() } ?: 1f
            bytes.putFloat(level * wave)
        }
        File(folder, "$name.wav").writeBytes(bytes.array())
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

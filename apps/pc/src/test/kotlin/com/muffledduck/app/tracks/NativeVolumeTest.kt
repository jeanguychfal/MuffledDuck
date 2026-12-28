package com.muffledduck.app.tracks

import com.muffledduck.app.model.Autotune
import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.Gain
import com.muffledduck.app.pc.PcNative
import com.muffledduck.app.record.Recording
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A name that only survives if paths cross JNI as UTF-8 and reach the system as such. */
private const val ODD_NAME = "Répétition 🎷 #2"

private const val RATE = 48_000

private const val VOLUME = 5L

/**
 * The volume of sounds with the real library, on files: sounds whose levels are known are written, measured through
 * NativeTrackEngine, evened out by one Volume edit and measured again (ADR 0017, "Tests").
 */
class NativeVolumeTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val engine = NativeTrackEngine()
    private lateinit var folder: File
    private var ids = 0

    @Before
    fun setUp() {
        folder = temporary.newFolder(ODD_NAME)
        // Loads the library, then forgets what other tests have logged.
        assertNull(engine.read(File(folder, "none"), emptyList()))
        PcNative.drainLog()
    }

    // ---- Loudness ----

    @Test
    fun theEnergyOfEach10msComesWithTheRateOfTheFile() {
        for (rate in listOf(48_000, 44_100, 22_050, 8_000)) {
            val block = (rate + 50) / 100
            val sound = recording("$ODD_NAME $rate", rate, tone(2 * rate + 1, 997.0, 1.0, rate))
            val bytes = sound.file.readBytes()

            val loudness = loudness(sound.file)

            assertEquals(rate, loudness.sampleRate)
            assertEquals((2 * rate + block) / block, loudness.powers.size)
            val middle = loudness.powers.copyOfRange(50, 150).average()
            assertEquals("$rate Hz", -3.01, -0.691 + 10 * log10(middle), if (rate == 8_000) 0.2 else 0.05)
            assertArrayEquals(bytes, sound.file.readBytes())
            assertNotOpen(sound.file)
        }
        assertEquals(emptyList<String>(), log())
    }

    @Test
    fun theEnergiesAreThoseOfTheEditedSound() {
        val samples = tone(RATE, 997.0, 0.5, RATE) + FloatArray(RATE)
        val sound = recording("sound", RATE, samples)
        val whole = loudness(sound.file)

        val trimmed = loudness(sound.file, Edit(EditKind.Trim, FrameRange(RATE.toLong(), 2L * RATE)))
        val repeated = loudness(sound.file, Edit(EditKind.Repeat, FrameRange(0, RATE.toLong()), 1, 3L * RATE))
        val raised = loudness(sound.file, volume(Gain(FrameRange(0, RATE.toLong()), 600)))

        assertEquals(200, whole.powers.size)
        assertEquals(100, trimmed.powers.size)
        assertEquals(500, repeated.powers.size)
        assertEquals(whole.powers[50], repeated.powers[350], 1e-4f * whole.powers[50])
        assertEquals(10f.pow(0.6f), raised.powers[50] / whole.powers[50], 1e-3f)
    }

    // ---- Finding and evening out ----

    /** AC14, AC15 and AC19: five sounds, then one volume, measured again in the file that is exported. */
    @Test
    fun fiveSoundsAreFoundAndEvenedOutToWithin1Db() {
        val random = Random(14)
        val levels = listOf(0, -12, -6, -18, -3)
        val starts = List(5) { 0.5 + 1.1 * it }
        val samples = FloatArray(6 * RATE)
        val under = 0.5 / 2.0.pow(0.5) * 10.0.pow(-40 / 20.0)
        for (i in samples.indices) {
            samples[i] = (under * random.nextGaussian()).toFloat()
        }
        starts.forEachIndexed { sound, start ->
            val level = 0.5 * 10.0.pow(levels[sound] / 20.0)
            for (i in 0 until RATE / 2) {
                // Tones and noises in turn.
                val wave = if (sound % 2 == 0) sin(2 * PI * 330 * i / RATE) else 0.4 * random.nextGaussian()
                samples[(start * RATE).roundToInt() + i] += (level * wave).toFloat()
            }
        }
        val only = track(recording(ODD_NAME, RATE, samples))
        val bytes = only.recording.file.readBytes()

        val loudness = loudness(only.recording.file)
        val sounds = SoundFinder.sounds(loudness, only.numFrames)

        assertEquals(sounds.toString(), 5, sounds.size)
        sounds.forEachIndexed { i, found ->
            // 20 ms are added at both ends, and the average over 3 blocks finds 10 ms more.
            assertEquals("start $i", starts[i] - 0.025, found.first.toDouble() / RATE, 0.016)
            assertEquals("end $i", starts[i] + 0.525, found.end.toDouble() / RATE, 0.016)
        }
        val gains = evenOut(loudness, sounds)
        val edit = volume(*gains.toTypedArray())
        val evened = edited(only, edit)
        assertEquals(only.numFrames, evened.numFrames)

        val before = export(only)
        val after = export(evened)

        val measured = volumes(loudness(recording("export", RATE, after).file), sounds)
        assertTrue("$measured", measured.max() - measured.min() <= 1f)
        // What is drawn from memory is what the file gives.
        val drawn = volumes(SoundFinder.changed(loudness, gains), sounds)
        drawn.indices.forEach { assertEquals("sound $it", drawn[it], measured[it], 0.3f) }
        // AC19: outside the gains, every sample is as it was.
        var at = 0L
        for (gain in gains) {
            assertArrayEquals(
                before.copyOfRange(at.toInt(), gain.range.first.toInt()),
                after.copyOfRange(at.toInt(), gain.range.first.toInt()),
                0f,
            )
            at = gain.range.end
        }
        assertArrayEquals(before.copyOfRange(at.toInt(), before.size), after.copyOfRange(at.toInt(), after.size), 0f)
        assertArrayEquals(bytes, only.recording.file.readBytes())
        assertEquals(emptyList<String>(), log())
    }

    /** AC15 with an autotune that moves the notes: the volumes are measured without it (ADR 0017). */
    @Test
    fun soundsEvenedOutStayWithin2Point5DbWithAnAutotuneThatMovesTheirNotes() {
        val samples = FloatArray(3 * RATE)
        for ((start, level) in listOf(0.3 to 0.4, 1.6 to 0.08)) {
            val note = harmonics(RATE * 4 / 5, 220.0, level)
            note.copyInto(samples, (start * RATE).roundToInt())
        }
        val only = track(recording("notes", RATE, samples))
        val loudness = loudness(only.recording.file)
        val sounds = SoundFinder.sounds(loudness, only.numFrames)
        assertEquals(2, sounds.size)
        val pitch = NativePitchEngine()
        val search = pitch.open(only.recording.file, RATE, only.recordedFrames)!!
        while (search.step()!! < 1_000) {
            // Each step searches a part.
        }
        val map = search.result().also { search.close() }
        assertEquals(2, map.notes.size)
        val evened = edited(only, volume(*evenOut(loudness, sounds).toTypedArray()))
        val tuned = evened.copy(autotune = Autotune())
        val up = tuned.copy(autotune = NoteBars.moved(setOf(0), 5, tuned, map))
        val moved = up.copy(autotune = NoteBars.moved(setOf(1), -5, up, map))

        val out = export(moved, mapOf(only.recording.file to map))

        val measured = volumes(loudness(recording("export", RATE, out).file), sounds)
        assertTrue("$measured", abs(measured[0] - measured[1]) <= 2.5f)
    }

    /** ADR 0017: a soft sound between exact silences is not taken for the noise, nor a click for a sound. */
    @Test
    fun aSoftSoundIsFoundAndAClickInThePauseIsNone() {
        val samples = tone(RATE, 440.0, level(-12), RATE) + FloatArray(RATE / 2) + tone(RATE, 440.0, level(-36), RATE)
        val clicked = samples.copyOf()
        for (i in 0 until RATE / 500) {
            clicked[RATE + RATE / 4 + i] = level(-6).toFloat() * if (i % 2 == 0) 1 else -1
        }

        for (sound in listOf(recording("soft", RATE, samples), recording("click", RATE, clicked))) {
            val found = SoundFinder.sounds(loudness(sound.file), samples.size.toLong())

            assertEquals("${sound.name}: $found", 2, found.size)
        }
    }

    /** ADR 0017: the end of a fade is not taken for the noise. */
    @Test
    fun aSoundFadedOutAndRaisedLosesNoOtherSound() {
        val gap = FloatArray(RATE / 2)
        val samples = gap + tone(RATE, 440.0, level(-12), RATE) + gap + tone(2 * RATE, 440.0, level(-14), RATE) +
            gap + tone(RATE, 440.0, level(-30), RATE) + gap
        val second = FrameRange(2L * RATE, 4L * RATE)
        val fade = Edit(EditKind.FadeOut, FrameRange(second.end - RATE, second.end))
        val sound = recording("faded", RATE, samples)

        val loudness = loudness(sound.file, fade, volume(Gain(second, 1800)))
        val found = SoundFinder.sounds(loudness, samples.size.toLong())

        assertEquals("$found", 3, found.size)
    }

    /** ADR 0017: in room noise, a take trimmed close to its phrases keeps the softer one. */
    @Test
    fun aTakeTrimmedCloseToItsPhrasesKeepsBoth() {
        val random = Random(45)
        val outside = RATE / 10
        val phrases = FloatArray(outside) + tone(RATE, 440.0, level(-12), RATE) + FloatArray(RATE / 2) +
            tone(RATE, 440.0, level(-27), RATE) + FloatArray(outside)
        // White noise, 45 dB under a sine of full scale.
        val noise = level(-45) / 2.0.pow(0.5)
        val samples = FloatArray(phrases.size) { phrases[it] + (noise * random.nextGaussian()).toFloat() }
        val sound = recording("trimmed", RATE, samples)

        val found = SoundFinder.sounds(loudness(sound.file), samples.size.toLong())

        assertEquals("$found", 2, found.size)
    }

    /** AC22. */
    @Test
    fun silenceAndQuietNoiseHaveNoSoundAndLoudNoiseIsOne() {
        val random = Random(22)
        fun noise(db: Int) = FloatArray(2 * RATE) { (level(db) * random.nextGaussian()).toFloat() }
        fun found(name: String, samples: FloatArray): List<FrameRange> {
            val loudness = loudness(recording(name, RATE, samples).file)
            return SoundFinder.sounds(loudness, samples.size.toLong())
        }

        assertEquals(emptyList<FrameRange>(), found("silence", FloatArray(2 * RATE)))
        assertEquals(emptyList<FrameRange>(), found("quiet", noise(-60)))
        assertEquals(listOf(FrameRange(0, 2L * RATE)), found("loud", noise(-30)))
        assertNull(SoundFinder.volume(loudness(recording("empty", RATE, FloatArray(RATE)).file), FrameRange(0, 4_800)))
        assertEquals("no error", emptyList<String>(), log())
    }

    // ---- Mix and export (AC21) ----

    @Test
    fun aVolumeIsHeardInTheMixAndTheExportAndTheRecordingsKeepTheirBytes() {
        val first = track(recording("$ODD_NAME first", RATE, tone(RATE, 440.0, 0.1, RATE)))
        val second = track(recording("second", RATE, tone(RATE, 700.0, 0.1, RATE)))
        val bytes = listOf(first, second).map { it.recording.file.readBytes() }
        val half = FrameRange(0, RATE / 2L)
        val raised = edited(first, volume(Gain(half, 1_200)))
        val preview = File(folder, "preview")
        val exported = File(folder, "$ODD_NAME.wav.saving")

        write(programOf(listOf(raised, second))!!, preview, durable = false)
        write(programOf(listOf(raised, second))!!, exported, durable = true)

        assertArrayEquals(preview.readBytes(), exported.readBytes())
        val mixed = samplesOf(exported)
        val one = samplesOf(first.recording.file)
        val other = samplesOf(second.recording.file)
        val gain = 10.0.pow(12 / 20.0).toFloat()
        for (i in mixed.indices) {
            // Away from the 10 ms that the change takes at the end of its range.
            if (i < half.end - RATE / 100) {
                assertEquals("frame $i", gain * one[i] + other[i], mixed[i], 1e-6f)
            } else if (i >= half.end) {
                assertEquals("frame $i", one[i] + other[i], mixed[i], 1e-6f)
            }
        }
        assertArrayEquals(bytes[0], first.recording.file.readBytes())
        assertArrayEquals(bytes[1], second.recording.file.readBytes())
    }

    /** Two on the same frames, and one after a Cut and after a Repeat: each counts its frames in what is before it. */
    @Test
    fun volumesComeInTheOrderTheyWereMade() {
        val only = track(recording("order", RATE, FloatArray(2 * RATE) { 0.01f }))
        var changed = edited(only, volume(Gain(FrameRange(0, RATE.toLong()), 600)))
        changed = edited(changed, volume(Gain(FrameRange(RATE / 2L, RATE.toLong()), -1_200)))
        changed = edited(changed, Edit(EditKind.Cut, FrameRange(0, RATE / 4L)))
        changed = edited(changed, Edit(EditKind.Repeat, FrameRange(0, RATE / 2L), 1, RATE / 2L))
        // In the copy and in what follows it.
        changed = edited(changed, volume(Gain(FrameRange(RATE / 2L, 2L * RATE), 1_800)))

        val out = export(changed)

        fun at(seconds: Double) = out[(seconds * RATE).toInt()] / 0.01f
        fun db(value: Int) = 10f.pow(value / 2_000f)
        assertEquals(db(600), at(0.1), 1e-4f)
        assertEquals(db(-600), at(0.4), 1e-4f)
        // The copy of 0 to 0.5 s of what the cut left, raised by 18 dB.
        assertEquals(db(600 + 1_800), at(0.6), 1e-3f)
        assertEquals(db(-600 + 1_800), at(0.9), 1e-3f)
        assertEquals(db(1_800), at(1.9), 1e-3f)
    }

    // ---- What is refused ----

    @Test
    fun whatCannotBeReadGivesNullWithOneLogLineWithoutItsName() {
        val sound = recording(ODD_NAME, RATE, FloatArray(RATE))
        val bytes = sound.file.readBytes()
        val damaged = File(folder, "$ODD_NAME damaged.wav").apply { writeText("not a sound") }
        // On Windows the message of the error cannot hold such a path, and another class is thrown.
        val unread = listOf("WavError", "std::system_error")
        val edited = listOf("std::invalid_argument")
        val refused = listOf(
            Triple(File(folder, "$ODD_NAME missing.wav"), emptyList<Edit>(), unread),
            Triple(damaged, emptyList(), unread),
            Triple(sound.file, listOf(volume(Gain(FrameRange(0, RATE + 1L), 100))), edited),
            Triple(sound.file, listOf(volume(Gain(FrameRange(-1, 100), 100))), edited),
            Triple(sound.file, listOf(volume(Gain(FrameRange(0, 100), 1_801))), edited),
        )

        for ((file, edits, classes) in refused) {
            assertNull("$edits", engine.loudness(file, edits))

            val lines = log()
            assertEquals("$edits: $lines", 1, lines.size)
            assertTrue(lines[0], lines[0] in classes.map { "error: loudness cannot be read: $it" })
            assertTrue(lines[0], ODD_NAME !in lines[0] && temporary.root.path !in lines[0])
        }
        assertArrayEquals(bytes, sound.file.readBytes())
        assertNotOpen(sound.file)
    }

    /** The engine never sends these: the private functions are called as they are. */
    @Test
    fun numbersOfAWrongOrHugeSizeAreRefused() {
        val sound = recording("sound", RATE, FloatArray(RATE))
        val path = sound.file.absolutePath.toByteArray()
        fun loudness(numbers: LongArray, facts: IntArray = IntArray(1)) =
            native("nativeLoudness").invoke(null, path, numbers, facts) as FloatArray?
        fun read(numbers: LongArray) = native("nativeRead").invoke(null, path, numbers, LongArray(4))
        /** A Volume from [first] to [end] whose count says [count], then [gains]. */
        fun numbers(first: Long, end: Long, count: Long, vararg gains: Long) =
            longArrayOf(VOLUME, first, end, count) + gains
        fun many(gains: Int) = LongArray(4 + 3 * gains).also {
            longArrayOf(VOLUME, 0, 2L * gains - 1, 3L * gains).copyInto(it)
            for (i in 0 until gains) {
                longArrayOf(2L * i, 2L * i + 1, 100).copyInto(it, 4 + 3 * i)
            }
        }

        val refused = listOf(
            numbers(0, 100, 0), // no gain
            numbers(0, 100, 1, 0), numbers(0, 100, 2, 0, 100), // not three for each
            numbers(0, 100, 4, 0, 100, 600, 0),
            numbers(0, 100, 3, 0, 100), // fewer than it says
            numbers(0, 100, 6, 0, 100, 600),
            numbers(0, 100, 3, 0, 100, 600, 0), // one left over
            numbers(0, 100, -3, 0, 100, 600), numbers(0, 100, Long.MAX_VALUE, 0, 100, 600),
            numbers(0, 100, Long.MIN_VALUE, 0, 100, 600),
            numbers(0, 100, (1L shl 32) + 3, 0, 100, 600), // 3 once cut to 32 bits
            numbers(0, 100, 3, -1, 100, 600), numbers(0, 100, 3, 0, -1, 600),
            numbers(0, 100, 3, 0, 101, 600), // not the range of the edit
            numbers(0, 100, 3, 0, 100, 0), numbers(0, 100, 3, 0, 100, 1_801), numbers(0, 100, 3, 0, 100, -3_001),
            numbers(0, 100, 3, 0, 100, (1L shl 32) + 600), // 600 once cut to 32 bits
            numbers(0, 100, 3, 0, 100, Long.MAX_VALUE), numbers(0, 100, 3, 0, 100, Long.MIN_VALUE),
            longArrayOf(6, 0, 100, 0), // no such kind
            many(8_001),
            many(8_000).also { it[3] = 3_000_000 },
            LongArray(3_000_004).also { longArrayOf(VOLUME, 0, 100, 3_000_000).copyInto(it) },
        )

        refused.forEachIndexed { i, numbers ->
            assertNull("case $i", loudness(numbers))
            assertNull("case $i", read(numbers))
            // Refused as it should be, not by a failure further on.
            assertEquals(
                "case $i",
                listOf("loudness", "track").map { "error: $it cannot be read: std::invalid_argument" },
                log(),
            )
        }
        assertNull("no room for the rate", loudness(LongArray(0), IntArray(0)))
        assertEquals(1, log().size)
        // At the limits, as they are accepted.
        val facts = IntArray(1)
        assertNotNull(loudness(numbers(0, 100, 3, 0, 100, 1_800), facts))
        assertEquals(RATE, facts[0])
        assertNotNull(loudness(numbers(0, 100, 3, 0, 100, -3_000)))
        assertNotNull(loudness(many(8_000)))
        assertNotNull(read(many(8_000)))
        assertEquals(emptyList<String>(), log())
    }

    // ---- Helpers ----

    private fun native(name: String) =
        NativeTrackEngine::class.java.declaredMethods.single { it.name == name }.apply { isAccessible = true }

    private fun log(): List<String> =
        PcNative.drainLog()?.toString(Charsets.UTF_8)?.lines()?.filter { it.isNotEmpty() }.orEmpty()

    private fun loudness(file: File, vararg edits: Edit): Loudness = checkNotNull(engine.loudness(file, edits.toList()))

    private fun volume(vararg gains: Gain) = Edit(
        EditKind.Volume,
        FrameRange(gains.first().range.first, gains.last().range.end),
        gains = gains.toList(),
    )

    private fun volumes(loudness: Loudness, sounds: List<FrameRange>): List<Float> =
        sounds.map { checkNotNull(SoundFinder.volume(loudness, it)) }

    /** A gain for each sound, to their shared volume. */
    private fun evenOut(loudness: Loudness, sounds: List<FrameRange>): List<Gain> {
        val volumes = volumes(loudness, sounds)
        val shared = checkNotNull(SoundFinder.shared(volumes))
        return sounds.indices.mapNotNull {
            val centibels = ((shared - volumes[it]) * 100).roundToInt()
            if (abs(centibels) <= 25) null else Gain(sounds[it], centibels)
        }
    }

    private fun track(recording: Recording): Track {
        val shape = engine.read(recording.file, emptyList())!!
        return Track(++ids, recording, shape.sampleRate, shape.recordedFrames, shape.minFrames, 1f)
    }

    private fun edited(track: Track, edit: Edit): Track {
        val shape = checkNotNull(engine.read(track.recording.file, track.edits + edit)) { "$edit: ${log()}" }
        return Placing.edited(track, edit, shape.numFrames)
    }

    private fun programOf(tracks: List<Track>, maps: Map<File, PitchMap> = emptyMap()): Program? =
        programOf(tracks, tracks.first(), only = false, selection = null, pitchMaps = maps)

    private fun write(program: Program, target: File, durable: Boolean) {
        val writing = engine.write(program, target, durable)!!
        var step = writing.step()
        while (step == MixStep.More) {
            step = writing.step()
        }
        assertEquals(MixStep.Done, step)
        assertEquals(0f, writing.turnedDownDb)
        writing.close()
    }

    /** The samples of the export of [track] alone. */
    private fun export(track: Track, maps: Map<File, PitchMap> = emptyMap()): FloatArray {
        val target = File(folder, "export")
        write(programOf(listOf(track), maps)!!, target, durable = false)
        return samplesOf(target)
    }

    private fun samplesOf(file: File): FloatArray {
        val bytes = file.readBytes()
        val size = ByteBuffer.wrap(bytes, 40, 4).order(ByteOrder.LITTLE_ENDIAN).getInt() / 3
        return FloatArray(size) {
            val at = 44 + 3 * it
            val value = (bytes[at].toInt() and 0xff) or ((bytes[at + 1].toInt() and 0xff) shl 8) or
                (bytes[at + 2].toInt() shl 16)
            value / 8_388_608f
        }
    }

    private fun assertNotOpen(file: File) {
        // Only Linux can tell; Windows refuses to delete an open file instead.
        val open = File("/proc/self/fd").listFiles().orEmpty().map { runCatching { it.canonicalPath }.getOrNull() }
        assertFalse("$file is open", file.canonicalPath in open)
    }

    private fun level(db: Int): Double = 10.0.pow(db / 20.0)

    private fun tone(frames: Int, hertz: Double, level: Double, rate: Int) =
        FloatArray(frames) { (level * sin(2 * PI * hertz * it / rate)).toFloat() }

    /** A note with a clear pitch, with a ramp of 10 ms at both ends. */
    private fun harmonics(frames: Int, hertz: Double, level: Double) = FloatArray(frames) {
        val ramp = minOf(1.0, it / (0.01 * RATE), (frames - 1 - it) / (0.01 * RATE))
        (ramp * level / 2 * (1..5).sumOf { k -> sin(2 * PI * k * hertz * it / RATE) / k }).toFloat()
    }

    /** A mono 24-bit WAV with the header that the library writes. */
    private fun recording(name: String, sampleRate: Int, samples: FloatArray): Recording {
        val data = samples.size * 3
        val bytes = ByteBuffer.allocate(44 + data + data % 2).order(ByteOrder.LITTLE_ENDIAN)
        bytes.put("RIFF".toByteArray()).putInt(36 + data + data % 2).put("WAVE".toByteArray())
        bytes.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(sampleRate)
        bytes.putInt(sampleRate * 3).putShort(3).putShort(24)
        bytes.put("data".toByteArray()).putInt(data)
        for (sample in samples) {
            val value = (sample * 8_388_608).roundToInt().coerceIn(-8_388_608, 8_388_607)
            bytes.put(value.toByte()).put((value shr 8).toByte()).put((value shr 16).toByte())
        }
        val file = File(folder, "$name.wav").apply { writeBytes(bytes.array()) }
        return Recording(name, file, file.length(), samples.size * 1_000L / sampleRate)
    }
}

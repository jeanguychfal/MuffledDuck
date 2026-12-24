package com.muffledduck.app.edit

import com.muffledduck.app.pc.PcNative
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val RATE = 48_000
private const val SECOND = 48_000L

/** A name that only survives if paths cross JNI as UTF-8 and reach the system as such. */
private const val ODD_NAME = "Répétition 🎷 #2"

/** The editor's engine with the real library, built beforehand (ADR 0007, "Tests"). */
class NativeEditingTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val sessions = mutableListOf<EditSession>()

    /** An open file cannot be deleted on Windows. */
    @After
    fun tearDown() {
        sessions.forEach { it.close() }
    }

    @Test
    fun aPreviewAndASaveOfTheSameSoundHaveTheSameBytes() {
        val original = tone(temporary.newFile("$ODD_NAME.wav"), 3 * SECOND)
        val before = original.readBytes()
        val session = open(original)
        assertEquals(RATE, session.sampleRate)
        assertEquals(2400L, session.minFrames)
        assertEquals(3 * SECOND, session.numFrames)

        assertEquals(1500, session.apply(EditKind.Cut, FrameRange(SECOND, 2 * SECOND))!!.size)
        session.apply(EditKind.FadeIn, FrameRange(0, SECOND))!!
        session.apply(EditKind.FadeOut, FrameRange(SECOND, 2 * SECOND))!!
        session.apply(EditKind.Trim, FrameRange(4800, SECOND + 4800))!!
        assertEquals(SECOND, session.numFrames)
        val preview = File(temporary.root, "preview.wav")
        val saved = File(temporary.root, "$ODD_NAME edited.wav.saving")
        assertTrue(session.write(FrameRange(0, session.numFrames), preview, durable = false))
        assertTrue(session.write(FrameRange(0, session.numFrames), saved, durable = true))

        assertArrayEquals(preview.readBytes(), saved.readBytes())
        assertEquals(44 + SECOND * 3, saved.length())
        assertArrayEquals(before, original.readBytes())
    }

    @Test
    fun eachKindOfEditDoesWhatItsNameSays() {
        val session = open(constant(temporary.newFile("constant.wav"), SECOND))
        val whole = session.peaks()!!
        val last = whole.size - 1
        val level = whole[0]

        val fadedIn = session.apply(EditKind.FadeIn, FrameRange(0, SECOND))!!
        assertTrue(fadedIn[0] < 0.01f * level && fadedIn[last] > 0.99f * level)
        assertArrayEquals(whole, session.undo(), 0f)

        val fadedOut = session.apply(EditKind.FadeOut, FrameRange(0, SECOND))!!
        assertTrue(fadedOut[0] > 0.99f * level && fadedOut[last] < 0.01f * level)
        session.undo()!!

        session.apply(EditKind.Trim, FrameRange(0, SECOND / 4))!!
        assertEquals(SECOND / 4, session.numFrames)
        session.undo()!!

        session.apply(EditKind.Cut, FrameRange(0, SECOND / 4))!!
        assertEquals(SECOND * 3 / 4, session.numFrames)
        session.undo()!!
        assertEquals(SECOND, session.numFrames)
    }

    @Test
    fun thePreviewOfASelectionHasExactlyItsFrames() {
        val original = tone(temporary.newFile("tone.wav"), 25 * SECOND)
        val session = open(original)
        val preview = File(temporary.root, "preview.wav")

        assertTrue(session.write(FrameRange(12_345, 12 * SECOND + 1), preview, durable = false))

        val frames = 12 * SECOND + 1 - 12_345
        assertEquals(44 + frames * 3 + (frames * 3) % 2, preview.length())
        val expected = original.readBytes().copyOfRange(44 + 12_345 * 3, 44 + (12 * SECOND.toInt() + 1) * 3)
        assertArrayEquals(expected, preview.readBytes().copyOfRange(44, 44 + expected.size))
    }

    @Test
    fun whatIsRefusedOrFailsChangesNothing() {
        val session = open(tone(temporary.newFile("tone.wav"), SECOND))
        val peaks = session.peaks()!!

        assertNull(session.undo())
        assertNull(session.apply(EditKind.Trim, FrameRange(0, SECOND)))
        assertNull(session.apply(EditKind.Cut, FrameRange(-1, SECOND / 2)))
        assertFalse(session.write(FrameRange(0, SECOND + 1), File(temporary.root, "out.wav"), durable = false))
        val notAFolder = File(temporary.newFile("plain"), "out.wav")
        assertFalse(session.write(FrameRange(0, SECOND), notAFolder, durable = true))

        assertEquals(SECOND, session.numFrames)
        assertArrayEquals(peaks, session.peaks(), 0f)
    }

    @Test
    fun aReadOnlyFolderGivesFalse() {
        val session = open(tone(temporary.newFile("tone.wav"), SECOND))
        val folder = temporary.newFolder("read only")
        val canBeMadeReadOnly = folder.setWritable(false) && !canCreateIn(folder)
        try {
            // Not for root, nor on Windows.
            assumeTrue(canBeMadeReadOnly)
            assertFalse(session.write(FrameRange(0, SECOND), File(folder, "out.wav"), durable = true))
        } finally {
            folder.setWritable(true)
        }
    }

    @Test
    fun aClosedSessionDoesNothing() {
        val session = open(tone(temporary.newFile("tone.wav"), SECOND))

        session.close()
        session.close()

        assertEquals(0L, session.numFrames)
        assertNull(session.peaks())
        assertNull(session.apply(EditKind.Trim, FrameRange(0, SECOND / 2)))
        assertNull(session.undo())
        assertFalse(session.write(FrameRange(0, SECOND), File(temporary.root, "out.wav"), durable = false))
    }

    @Test
    fun whatCannotBeOpenedOrWrittenIsLoggedWithoutNameOrPath() {
        val damaged = temporary.newFile("$ODD_NAME damaged.wav").apply { writeText("not a sound") }
        val missing = File(temporary.root, "$ODD_NAME missing.wav")
        val session = open(tone(temporary.newFile("$ODD_NAME.wav"), SECOND))
        PcNative.drainLog()

        assertNull(NativeEditEngine().open(damaged))
        assertNull(NativeEditEngine().open(missing))
        assertFalse(session.write(FrameRange(0, SECOND), File(missing, "$ODD_NAME.wav"), durable = false))

        val lines = PcNative.drainLog()!!.toString(Charsets.UTF_8).lines().filter { it.isNotEmpty() }
        assertEquals(lines.toString(), 3, lines.size)
        assertTrue(lines.toString(), lines.take(2).all { it.startsWith("error: file cannot be edited: ") })
        assertTrue(lines.toString(), lines[2].startsWith("error: edited sound not written: "))
        assertTrue(lines.toString(), lines.none { "Répétition" in it || temporary.root.path in it })
    }

    @Test
    fun twoMinutesOpenAreEditedAndPreviewedInUnderASecondEach() {
        val original = tone(temporary.newFile("long.wav"), 120 * SECOND)
        var session: EditSession? = null

        val openMs = millisOf {
            session = open(original)
            session!!.peaks()!!
        }
        val editMs = millisOf { session!!.apply(EditKind.Cut, FrameRange(SECOND, 2 * SECOND))!! }
        val preview = File(temporary.root, "preview.wav")
        val previewMs = millisOf {
            assertTrue(session!!.write(FrameRange(0, session!!.numFrames), preview, durable = false))
        }

        println("2 minutes: opened in $openMs ms, cut in $editMs ms, preview in $previewMs ms")
        assertTrue("$openMs ms", openMs < 1000)
        assertTrue("$editMs ms", editMs < 1000)
        assertTrue("$previewMs ms", previewMs < 1000)
    }

    private fun open(file: File): EditSession = NativeEditEngine().open(file)!!.also { sessions.add(it) }

    private fun canCreateIn(folder: File): Boolean {
        val probe = File(folder, "probe")
        return runCatching { probe.createNewFile() }.getOrDefault(false).also { probe.delete() }
    }

    private fun millisOf(work: () -> Unit): Long {
        val start = System.nanoTime()
        work()
        return (System.nanoTime() - start) / 1_000_000
    }

    private fun tone(file: File, frames: Long): File = wav(file, frames) { i -> (i * 7919 % 8_000_000) - 4_000_000 }

    private fun constant(file: File, frames: Long): File = wav(file, frames) { 4_000_000 }

    /** A mono 24-bit file, with the header that the library writes. */
    private fun wav(file: File, frames: Long, sample: (Int) -> Int): File {
        val dataSize = frames.toInt() * 3
        val bytes = ByteBuffer.allocate(44 + dataSize + dataSize % 2).order(ByteOrder.LITTLE_ENDIAN)
        bytes.put("RIFF".toByteArray()).putInt(36 + dataSize + dataSize % 2).put("WAVE".toByteArray())
        bytes.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(RATE)
        bytes.putInt(RATE * 3).putShort(3).putShort(24)
        bytes.put("data".toByteArray()).putInt(dataSize)
        for (i in 0 until frames.toInt()) {
            val value = sample(i)
            bytes.put(value.toByte()).put((value shr 8).toByte()).put((value shr 16).toByte())
        }
        file.writeBytes(bytes.array())
        return file
    }
}

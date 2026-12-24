package com.muffledduck.app.pc

import com.muffledduck.app.edit.PickedSound
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The PC's picker without its window, which is checked by hand (docs/TESTING_ON_PC.md). */
class SoundFileDialogTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val posted = ArrayDeque<() -> Unit>()
    private val started = mutableListOf<PickedSound>()
    private val lines = mutableListOf<String>()
    private var asked = 0
    private var answer: () -> File? = { null }

    private val pick = soundPicker({ asked++; answer() }, started::add, lines::add, post = { posted.add(it) })

    private fun runPosted() {
        while (posted.isNotEmpty()) {
            posted.removeFirst()()
        }
    }

    @Test
    fun aChosenFileIsReadInPlace() {
        val file = temporary.newFile("Répétition 🎷.flac").apply { writeText("a sound") }

        val sound = FileSound(file)
        sound.cancel()

        assertEquals(file, sound.file)
        assertEquals("Répétition 🎷.flac", sound.name())
        assertEquals("a sound", sound.open().use { it.readBytes().decodeToString() })
    }

    @Test
    fun theWindowListsTheThreeFormatsWhateverTheCase() {
        for (name in listOf("a.wav", "b.MP3", "c.Flac", "two.dots.wav")) {
            assertTrue(name, isListedSound(name))
        }
        for (name in listOf("a.ogg", "b.m4a", "wav", "c.wav.txt", "mp3.pdf")) {
            assertTrue(name, !isListedSound(name))
        }
        assertEquals("*.wav;*.mp3;*.flac", SOUND_PATTERN)
    }

    @Test
    fun theChosenFileIsGivenToTheImportAndClosingWithoutAChoiceGivesNothing() {
        pick()
        runPosted()
        assertEquals(1, asked)
        assertTrue(started.isEmpty())

        val file = File("sax.mp3")
        answer = { file }
        pick()
        runPosted()

        assertEquals(listOf(file), started.map { it.file })
    }

    @Test
    fun aWindowAcceptedWithoutAChoiceGivesNothing() {
        val folder = temporary.root

        assertNull(chosenFile(emptyArray()))
        assertNull(chosenFile(arrayOf(File(folder, SOUND_PATTERN))))
        assertEquals(File(folder, "sax.mp3"), chosenFile(arrayOf(File(folder, "sax.mp3"))))
    }

    @Test
    fun aClickWhileTheWindowIsOpeningOrOpenDoesNothing() {
        answer = {
            // The window is modal and Swing goes on: a click can arrive while it is up.
            pick()
            File("sax.mp3")
        }

        pick()
        pick()
        assertEquals(1, posted.size)
        runPosted()

        assertEquals(1, asked)
        assertEquals(1, started.size)
        // Closed: the next click opens it again.
        pick()
        runPosted()
        assertEquals(2, asked)
    }

    @Test
    fun aWindowThatFailsIsLoggedWithoutItsMessageAndTheNextClickWorks() {
        answer = { throw IllegalStateException("cannot open C:\\Users\\someone") }
        pick()
        runPosted()

        assertEquals(listOf("import: no file window: IllegalStateException"), lines)
        assertTrue(started.isEmpty())
        answer = { File("sax.mp3") }
        pick()
        runPosted()
        assertEquals(1, started.size)
    }

    @Test
    fun byDefaultTheWindowOpensAfterTheClickOnTheMainThread() {
        val opened = CountDownLatch(1)
        var onMain = false
        val pickOnMain = soundPicker(
            {
                onMain = SwingUtilities.isEventDispatchThread()
                opened.countDown()
                null
            },
            started::add,
            lines::add,
        )

        SwingUtilities.invokeAndWait {
            pickOnMain()
            assertEquals("not within the click", 1L, opened.count)
        }

        assertTrue(opened.await(5, TimeUnit.SECONDS))
        assertTrue(onMain)
    }
}

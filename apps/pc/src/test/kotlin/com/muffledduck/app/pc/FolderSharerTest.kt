package com.muffledduck.app.pc

import com.muffledduck.app.record.Recording
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class FolderSharerTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val scope = TestScope()
    private val shown = mutableListOf<File>()
    private val opened = mutableListOf<File>()
    private val lines = mutableListOf<String>()
    private var canShow = true
    private var canOpen = true

    private val sharer = FolderSharer(
        show = { shown.add(it); canShow },
        openFolder = { opened.add(it); canOpen },
        scope = scope,
        log = lines::add,
        dispatcher = StandardTestDispatcher(scope.testScheduler),
    )

    private fun share(file: File) {
        sharer.share(Recording(file.nameWithoutExtension, file, 0, null))
        assertTrue("off the main thread", shown.isEmpty() && opened.isEmpty())
        scope.runCurrent()
    }

    private fun take(): File = temporary.newFile("Répétition #2, take.wav")

    @Test
    fun aFileIsShownSelected() {
        val file = take()
        share(file)
        assertEquals(listOf(file), shown)
        assertTrue(opened.isEmpty())
    }

    @Test
    fun theFolderIsOpenedIfTheFileIsGone() {
        share(File(temporary.root, "gone.wav"))
        assertTrue(shown.isEmpty())
        assertEquals(listOf(temporary.root), opened)
        assertTrue(lines.isEmpty())
    }

    @Test
    fun theFolderIsOpenedIfTheFileCannotBeSelected() {
        canShow = false
        share(take())
        assertEquals(listOf(temporary.root), opened)
        assertTrue(lines.isEmpty())
    }

    @Test
    fun ifNothingOpensALineIsLoggedWithoutNameOrPath() {
        canShow = false
        canOpen = false
        share(take())
        assertEquals(1, lines.size)
        assertFalse(lines.single(), "Répétition" in lines.single() || temporary.root.path in lines.single())
    }

    @Test
    fun aFolderThatIsNotThereIsNotOpened() {
        assertFalse(openInFileManager(File(temporary.root, "nothing")))
    }
}

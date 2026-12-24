package com.muffledduck.app.projects

import com.muffledduck.app.fakes.FakeDisk
import com.muffledduck.app.fakes.Stopped
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.WritableByteChannel
import java.nio.file.AccessDeniedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.NoSuchFileException
import kotlin.random.Random

class DiskTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val disk = SystemDisk()
    private val content = Random(1).nextBytes(100_000)

    private fun file(name: String, bytes: ByteArray = content): File =
        File(folder.root, name).apply { writeBytes(bytes) }

    private fun missing(name: String) = File(folder.root, name)

    private fun names(): List<String> = folder.root.list()!!.sorted()

    @Test
    fun aFolderIsMadeAndMayBeThere() {
        val made = File(folder.root, "a/b")
        disk.makeFolder(made)
        disk.makeFolder(made)
        assertTrue(made.isDirectory)
        assertThrows(IOException::class.java) { disk.makeFolder(file("f")) }
    }

    @Test
    fun aCopyHasEveryByte() {
        val from = file("a")
        var copied = 0L
        disk.copy(from, missing("b")) { copied += it }
        assertArrayEquals(content, missing("b").readBytes())
        assertArrayEquals(content, from.readBytes())
        assertEquals(content.size.toLong(), copied)
        disk.copy(file("empty", ByteArray(0)), missing("c")) {}
        assertEquals(0, missing("c").length())
    }

    @Test
    fun aCopyIsMadeInPieces() {
        val source = FileInputStream(file("a")).channel
        val sizes = mutableListOf<Long>()
        missing("b").outputStream().channel.use { target ->
            source.use { SystemDisk.transfer(it, target, 30_000) { bytes -> sizes.add(bytes) } }
        }
        assertEquals(listOf(30_000L, 30_000L, 30_000L, 10_000L), sizes)
        assertArrayEquals(content, missing("b").readBytes())
    }

    @Test
    fun copyAndRenameRefuseAnExistingTarget() {
        val from = file("a")
        val to = file("b", byteArrayOf(1))
        val copied = assertThrows(FileAlreadyExistsException::class.java) { disk.copy(from, to) {} }
        assertFalse((copied as IOException) is SourceUnreadable)
        assertThrows(FileAlreadyExistsException::class.java) { disk.rename(from, to) }
        assertArrayEquals(byteArrayOf(1), to.readBytes())
        assertArrayEquals(content, from.readBytes())
    }

    @Test
    fun aSourceThatCannotBeReadIsToldApartFromAFullDisk() {
        assertThrows(SourceUnreadable::class.java) { disk.copy(missing("none"), missing("b")) {} }
        val directory = folder.newFolder("directory")
        assertThrows(SourceUnreadable::class.java) { disk.copy(directory, missing("c")) {} }

        val full = object : WritableByteChannel {
            override fun write(source: ByteBuffer): Int = throw IOException("No space left on device")
            override fun isOpen() = true
            override fun close() = Unit
        }
        val failed = assertThrows(IOException::class.java) {
            FileInputStream(file("a")).channel.use { SystemDisk.transfer(it, full, 1000) {} }
        }
        assertEquals("No space left on device", failed.message)
        assertFalse(failed is SourceUnreadable)
        // A source that opens and then fails at the reading; Windows does not open a folder at all.
        if (!System.getProperty("os.name").startsWith("Windows")) {
            FileChannel.open(directory.toPath()).use { source ->
                File(folder.root, "d").outputStream().channel.use { target ->
                    assertThrows(SourceUnreadable::class.java) { SystemDisk.transfer(source, target, 1000) {} }
                }
            }
        }
        // A target that cannot be made is not the source's fault either.
        val noFolder = assertThrows(IOException::class.java) { disk.copy(file("a"), missing("no/b")) {} }
        assertFalse(noFolder is SourceUnreadable)
    }

    @Test
    fun replaceTakesThePlaceOfTheTarget() {
        val from = file("new")
        val to = file("old", byteArrayOf(1))
        disk.replace(from, to)
        assertEquals(listOf("old"), names())
        assertArrayEquals(content, to.readBytes())
        disk.replace(to, missing("free"))
        assertEquals(listOf("free"), names())
        assertThrows(NoSuchFileException::class.java) { disk.replace(missing("none"), missing("free")) }
    }

    @Test
    fun windowsTriesAReplacementFiveTimes() {
        val pauses = mutableListOf<Long>()
        var tries = 0
        fun windowsDisk(refusals: Int, windows: Boolean = true) = SystemDisk(windows, { _, _ ->
            tries++
            if (tries <= refusals) {
                throw AccessDeniedException("held")
            }
        }, { pauses.add(it) })

        windowsDisk(4).replace(missing("a"), missing("b"))
        assertEquals(5, tries)
        assertEquals(List(4) { 100L }, pauses)

        tries = 0
        pauses.clear()
        assertThrows(AccessDeniedException::class.java) { windowsDisk(5).replace(missing("a"), missing("b")) }
        assertEquals(5, tries)
        assertEquals(List(4) { 100L }, pauses)

        tries = 0
        assertThrows(AccessDeniedException::class.java) { windowsDisk(1, windows = false).replace(missing("a"), missing("b")) }
        assertEquals(1, tries)

        tries = 0
        val gone = SystemDisk(true, { _, _ -> tries++; throw NoSuchFileException("a") }, { pauses.add(it) })
        assertThrows(NoSuchFileException::class.java) { gone.replace(missing("a"), missing("b")) }
        assertEquals(1, tries)
    }

    @Test
    fun renameMovesAFileOrAFolderAlsoToAnotherCase() {
        disk.rename(file("a"), missing("b"))
        assertEquals(listOf("b"), names())
        disk.rename(missing("b"), missing("B"))
        assertEquals(listOf("B"), names())
        val jam = folder.newFolder("jam")
        File(jam, "x").writeText("x")
        disk.rename(jam, missing("Jam"))
        assertEquals(listOf("B", "Jam"), names())
        assertEquals("x", File(missing("Jam"), "x").readText())
        val empty = folder.newFolder("empty")
        assertThrows(FileAlreadyExistsException::class.java) { disk.rename(missing("Jam"), empty) }
        assertThrows(NoSuchFileException::class.java) { disk.rename(missing("none"), missing("c")) }
    }

    @Test
    fun deleteTakesAFileOrAnEmptyFolder() {
        val full = folder.newFolder("full")
        File(full, "x").writeText("x")
        assertThrows(IOException::class.java) { disk.delete(full) }
        disk.delete(File(full, "x"))
        disk.delete(full)
        assertEquals(emptyList<String>(), names())
        assertThrows(NoSuchFileException::class.java) { disk.delete(full) }
    }

    @Test
    fun writeAndSync() {
        val to = file("a", ByteArray(500))
        disk.write(to, byteArrayOf(1, 2, 3))
        assertArrayEquals(byteArrayOf(1, 2, 3), to.readBytes())
        disk.sync(to)
        disk.syncFolder(folder.root)
        assertThrows(IOException::class.java) { disk.sync(missing("none")) }
        assertFalse(missing("none").exists())
        // Windows cannot sync a folder: nothing is done there, not even a look at it.
        SystemDisk(true, { _, _ -> }, {}).syncFolder(missing("none"))
    }

    /** One of each operation; the files it works on are made first. */
    private fun allOperations(fake: FakeDisk) {
        val sub = missing("sub")
        fake.makeFolder(sub)
        fake.copy(missing("source"), File(sub, "copy")) {}
        fake.write(File(sub, "text"), content)
        fake.sync(File(sub, "text"))
        fake.syncFolder(sub)
        fake.replace(File(sub, "text"), File(sub, "copy"))
        fake.rename(File(sub, "copy"), File(sub, "renamed"))
        fake.delete(File(sub, "renamed"))
    }

    private val listed = listOf(
        "makeFolder sub", "copy source copy", "write text", "sync text", "syncFolder sub", "replace text copy",
        "rename copy renamed", "delete renamed",
    )

    /** What is in the folder "sub": names and lengths. */
    private fun state(): Map<String, Long> =
        missing("sub").listFiles().orEmpty().associate { it.name to it.length() }

    /** The state after the first [count] operations. */
    private fun stateAfter(count: Int): Map<String, Long> {
        val size = content.size.toLong()
        return when (count) {
            0, 1 -> emptyMap()
            2 -> mapOf("copy" to size)
            3, 4, 5 -> mapOf("copy" to size, "text" to size)
            6 -> mapOf("copy" to size)
            7 -> mapOf("renamed" to size)
            else -> emptyMap()
        }
    }

    private fun fresh(): FakeDisk {
        missing("sub").deleteRecursively()
        file("source")
        return FakeDisk(disk)
    }

    @Test
    fun theFakeListsItsOperations() {
        val fake = fresh()
        allOperations(fake)
        assertEquals(listed, fake.operations)
        assertEquals(stateAfter(8), state())
    }

    @Test
    fun theFakeStopsBeforeOrAfterEachOperation() {
        for (at in listed.indices) {
            for (after in listOf(false, true)) {
                val fake = fresh()
                if (after) {
                    fake.stopAfter = at
                } else {
                    fake.stopBefore = at
                }
                assertThrows(Stopped::class.java) { allOperations(fake) }
                assertEquals("$at $after", stateAfter(if (after) at + 1 else at), state())
                // The app is gone: nothing more is done.
                assertThrows(Stopped::class.java) { fake.delete(missing("source")) }
                assertTrue(missing("source").exists())
            }
        }
    }

    @Test
    fun theFakeStopsInTheMiddleOfACopyOrAWriting() {
        val half = content.size / 2L
        var fake = fresh()
        fake.stopDuring = 1
        assertThrows(Stopped::class.java) { allOperations(fake) }
        assertEquals(mapOf("copy" to half), state())
        fake = fresh()
        fake.stopDuring = 2
        assertThrows(Stopped::class.java) { allOperations(fake) }
        assertEquals(mapOf("copy" to content.size.toLong(), "text" to half), state())
        assertThrows(Stopped::class.java) { fake.sync(missing("source")) }
    }

    @Test
    fun theFakeFailsOnceAtEachOperation() {
        for (at in listed.indices) {
            val fake = fresh()
            fake.failAt = at
            val failed = assertThrows(IOException::class.java) { allOperations(fake) }
            assertEquals("No space left on device", failed.message)
            assertEquals(at + 1, fake.operations.size)
            // Then everything works again.
            missing("sub").deleteRecursively()
            allOperations(fake)
            assertEquals(stateAfter(8), state())
        }
    }

    @Test
    fun aFullDiskLeavesPartOfAFile() {
        val fake = fresh()
        fake.failAt = 1
        assertThrows(IOException::class.java) { allOperations(fake) }
        assertEquals(mapOf("copy" to content.size / 2L), state())
        val gone = fresh()
        gone.failAt = 1
        gone.failure = { SourceUnreadable("read") }
        assertThrows(SourceUnreadable::class.java) { allOperations(gone) }
    }
}

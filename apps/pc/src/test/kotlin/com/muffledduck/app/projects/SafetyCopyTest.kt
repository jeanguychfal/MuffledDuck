package com.muffledduck.app.projects

import com.muffledduck.app.fakes.FakeDisk
import com.muffledduck.app.fakes.Stopped
import java.io.File
import java.io.IOException
import java.nio.file.FileSystemException
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** In virtual time. The safety-copy thread is a queue that the test runs, but where a test needs a real one. */
@OptIn(ExperimentalCoroutinesApi::class)
class SafetyCopyTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val scope = TestScope(StandardTestDispatcher())
    private val queue = Queue()
    private val lines = mutableListOf<String>()
    private val file by lazy { File(temporary.root, "data of Zoé/unsaved.muffledduck") }
    private val saving by lazy { File(file.path + ".saving") }
    private val disk = FakeDisk(SystemDisk())
    private val hook = Hook(disk)
    private val threads = mutableListOf<ExecutorService>()
    private val release = CountDownLatch(1)

    @After
    fun stopTheThreads() {
        release.countDown()
        for (executor in threads) {
            executor.shutdown()
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS))
        }
    }

    /** Runs nothing until asked, on the thread of the test. */
    private class Queue : AbstractExecutorService() {
        private val tasks = ArrayDeque<Runnable>()

        val size: Int get() = tasks.size

        override fun execute(command: Runnable) {
            tasks.add(command)
        }

        fun runNext() = tasks.removeFirst().run()

        fun runAll() {
            while (tasks.isNotEmpty()) {
                runNext()
            }
        }

        override fun shutdown() {}
        override fun shutdownNow(): List<Runnable> = emptyList()
        override fun isShutdown() = false
        override fun isTerminated() = false
        override fun awaitTermination(timeout: Long, unit: TimeUnit) = true
    }

    /** [real], which calls [before] with the kind of each operation: what happens while the thread is at it. */
    private class Hook(private val real: Disk) : Disk {
        var before: (String) -> Unit = {}

        override fun makeFolder(folder: File) = real.makeFolder(folder).also { before("makeFolder") }
        override fun copy(from: File, to: File, onBytes: (Long) -> Unit) = real.copy(from, to, onBytes)
        override fun write(file: File, bytes: ByteArray) {
            before("write")
            real.write(file, bytes)
        }

        override fun sync(file: File) {
            before("sync")
            real.sync(file)
        }

        override fun syncFolder(folder: File) = real.syncFolder(folder)
        override fun replace(from: File, to: File) {
            before("replace")
            real.replace(from, to)
        }

        override fun rename(from: File, to: File) = real.rename(from, to)
        override fun delete(file: File) {
            before("delete")
            real.delete(file)
        }
    }

    private fun safety(executor: ExecutorService = queue, on: Disk = hook) =
        SafetyCopy(file, on, scope, executor) { lines.add(it) }

    private fun realThread(): ExecutorService = Executors.newSingleThreadExecutor().also { threads.add(it) }

    private fun document(revision: Long, name: String = "sax solo") = ProjectDocument(
        work = "9f3c2a7b51d04e68",
        revision = revision,
        savedAtMs = 1_798_135_445_000,
        sounds = listOf(
            SoundRef(name, "sax solo.wav", Place.Recordings),
            SoundRef("drums", "drums (2).wav", Place.Project("Jam")),
        ),
        tracks = listOf(SavedTrack(0, 48_000, 96_000, 1000, emptyList(), 0, -3, false)),
        project = "Jam",
    )

    /** What the next start of the app reads, with a disk that works. */
    private fun atNextStart(): ProjectDocument? = safety(Queue(), SystemDisk()).readAtStart()

    private fun onDisk(): ProjectDocument? =
        if (file.exists()) (ProjectText.read(file.readBytes(), TextKind.Unsaved) as ReadText.Read).document else null

    private fun pass(ms: Long) {
        scope.advanceTimeBy(ms)
        scope.runCurrent()
        queue.runAll()
    }

    private fun writings(): Int = disk.operations.count { it.startsWith("replace ") }

    @Test
    fun theLatestIsWrittenOneSecondAfterTheFirstChange() {
        val safety = safety()
        safety.changed(document(1))
        pass(500)
        safety.changed(document(2))
        pass(499)
        safety.changed(document(3))
        assertFalse(file.exists())
        pass(1)
        assertEquals(document(3), onDisk())
        assertEquals(1, writings())
        assertFalse(saving.exists())
        pass(60_000)
        assertEquals(1, writings())
        assertEquals(emptyList<String>(), lines)
    }

    @Test
    fun itIsWrittenBesideThenRenamedThenSynced() {
        safety().changed(document(1))
        pass(1000)
        assertEquals(
            listOf(
                "makeFolder data of Zoé",
                "write unsaved.muffledduck.saving",
                "replace unsaved.muffledduck.saving unsaved.muffledduck",
                "sync unsaved.muffledduck",
                "syncFolder data of Zoé",
            ),
            disk.operations,
        )
    }

    @Test
    fun aChangeHeldForTenSecondsMakesTenWritings() {
        val safety = safety()
        for (revision in 1L..100L) {
            safety.changed(document(revision))
            pass(100)
        }
        assertEquals(10, writings())
        assertEquals(document(100), onDisk())
    }

    @Test
    fun aChangeDuringAWritingIsWrittenASecondLater() {
        val safety = safety()
        hook.before = {
            if (it == "replace") {
                hook.before = {}
                safety.changed(document(2))
            }
        }
        safety.changed(document(1))
        pass(1000)
        assertEquals(document(1), onDisk())
        pass(999)
        assertEquals(document(1), onDisk())
        pass(1)
        assertEquals(document(2), onDisk())
    }

    @Test
    fun flushWritesAtOnceAndDoesNotWait() {
        val safety = safety()
        safety.changed(document(1))
        safety.flush()
        assertFalse("on the caller's thread", file.exists())
        queue.runAll()
        assertEquals(document(1), onDisk())
        pass(5000)
        safety.flush()
        queue.runAll()
        assertEquals(1, writings())
    }

    @Test
    fun nothingIsDoneWithoutAChange() {
        val safety = safety()
        safety.flush()
        pass(5000)
        assertEquals(emptyList<String>(), disk.operations)
    }

    @Test
    fun nothingToLoseDeletesAtOnce() {
        val safety = safety()
        safety.changed(document(1))
        pass(1000)
        safety.changed(null)
        queue.runAll()
        assertFalse(file.exists())
        assertNull(atNextStart())
        assertEquals(emptyList<String>(), lines)
    }

    @Test
    fun nothingToLoseBeforeTheSecondIsOverWritesNothing() {
        val safety = safety()
        safety.changed(document(1))
        safety.changed(null)
        pass(5000)
        assertFalse(file.exists())
        assertEquals(0, writings())
        assertEquals(emptyList<String>(), lines)
    }

    @Test
    fun nothingToLoseWhileAWritingWaitsLeavesNoFile() {
        val safety = safety()
        safety.changed(document(1))
        safety.flush()
        safety.changed(null)
        queue.runAll()
        assertFalse(file.exists())
        assertEquals(0, writings())
    }

    @Test
    fun nothingToLoseDuringAWritingLeavesNoFile() {
        for (at in listOf("write", "replace", "sync")) {
            val safety = safety()
            hook.before = {
                if (it == at) {
                    hook.before = {}
                    safety.changed(null)
                }
            }
            safety.changed(document(1))
            pass(1000)
            assertFalse(at, file.exists())
            assertNull(at, atNextStart())
        }
    }

    @Test
    fun whatWasGivenUpGoesAlsoIfTheNextWorkCannotBeWritten() {
        val safety = safety()
        safety.changed(document(1))
        pass(1000)
        safety.changed(null)
        safety.changed(document(2))
        // The delete, then the writing of the new work.
        disk.failAt = disk.operations.size + 3
        queue.runAll()
        assertTrue(disk.operations.toString(), disk.failAt == null)
        assertNull(atNextStart())
        pass(1000)
        assertEquals(document(2), onDisk())
    }

    @Test
    fun aDeletionOwedDoesNotTakeTheNextWork() {
        val safety = safety()
        safety.changed(document(1))
        pass(1000)
        safety.changed(null)
        safety.changed(document(2))
        pass(1000)
        safety.flush()
        queue.runAll()
        assertEquals(document(2), onDisk())
    }

    @Test
    fun aNewCopyThatCouldNotBeSyncedIsNotDeletedForWhatWasGivenUp() {
        val safety = safety()
        safety.changed(document(1))
        pass(1000)
        safety.changed(null)
        safety.changed(document(2))
        // The delete and its sync of the folder, then makeFolder, write, replace, and the sync that fails.
        disk.failAt = disk.operations.size + 5
        queue.runAll()
        assertNull(disk.failAt)
        assertEquals(document(2), atNextStart())
        val done = disk.operations.size
        safety.flush()
        queue.runAll()
        val again = disk.operations.drop(done)
        assertTrue(again.toString(), again.isNotEmpty() && "delete unsaved.muffledduck" !in again)
        assertEquals(document(2), atNextStart())
    }

    /** The copy that was given up is replaced, not deleted: what is there then is the new work. */
    @Test
    fun aCopyThatReplacedTheGivenUpOneStaysThoughNeitherDeletedNorSynced() {
        val failing = object : Disk by disk {
            var fails = false

            override fun write(file: File, bytes: ByteArray) {
                if (fails && bytes.isEmpty()) {
                    throw IOException("held")
                }
                disk.write(file, bytes)
            }

            override fun delete(file: File) {
                if (fails) {
                    throw IOException("held")
                }
                disk.delete(file)
            }

            override fun sync(file: File) {
                if (fails) {
                    throw IOException("not synced")
                }
                disk.sync(file)
            }
        }
        val safety = safety(on = failing)
        safety.changed(document(1))
        pass(1000)
        failing.fails = true
        safety.changed(null)
        safety.changed(document(2))
        queue.runAll()
        assertEquals(document(2), atNextStart())
        failing.fails = false
        val done = disk.operations.size
        safety.flush()
        queue.runAll()
        val again = disk.operations.drop(done)
        assertTrue(again.toString(), again.isNotEmpty() && "delete unsaved.muffledduck" !in again)
        assertEquals(document(2), atNextStart())
    }

    /** Without it, a power cut could bring a copy that was given up back. */
    @Test
    fun theFolderIsSyncedAfterTheDeletion() {
        val safety = safety()
        safety.changed(document(1))
        pass(1000)
        val done = disk.operations.size
        safety.changed(null)
        queue.runAll()
        assertEquals(listOf("delete unsaved.muffledduck", "syncFolder data of Zoé"), disk.operations.drop(done))
    }

    @Test
    fun aFailedWritingIsLoggedAndTheNextChangeTriesAgain() {
        val safety = safety()
        safety.changed(document(1))
        pass(1000)
        val first = disk.operations.size
        // Each operation of a writing in turn: the former copy or the new one is read.
        for (step in 0 until first) {
            lines.clear()
            val revision = 10L + step
            disk.failAt = disk.operations.size + step
            disk.failure = { FileSystemException(file.path, null, "No space left on device") }
            val former = atNextStart()
            safety.changed(document(revision))
            pass(1000)
            assertNull("operation $step was not reached", disk.failAt)
            assertEquals(lines.toString(), 1, lines.size)
            assertTrue(lines.single(), "No space left on device" in lines.single())
            assertFalse("a name in the log", "Zoé" in lines.single() || "Jam" in lines.single())
            val read = atNextStart()
            assertTrue("$step: $read", read == former || read == document(revision))
            // Silence: no new try by itself.
            val done = disk.operations.size
            pass(60_000)
            assertEquals(done, disk.operations.size)
            safety.changed(document(revision + 100))
            pass(1000)
            assertEquals(document(revision + 100), onDisk())
            assertFalse(saving.exists())
        }
    }

    @Test
    fun aFailedWritingFollowedBySilenceIsTriedAgainByFlush() {
        val safety = safety()
        disk.failAt = 1
        safety.changed(document(1))
        pass(1000)
        assertFalse(file.exists())
        safety.flush()
        queue.runAll()
        assertEquals(document(1), onDisk())
    }

    @Test
    fun aCopyThatCannotBeDeletedIsEmptied() {
        val safety = safety()
        safety.changed(document(1))
        pass(1000)
        disk.failAt = disk.operations.size
        safety.changed(null)
        queue.runAll()
        assertNull(disk.failAt)
        assertEquals(lines.toString(), 1, lines.size)
        assertNull(atNextStart())
    }

    @Test
    fun aCopyThatCannotBeDeletedNorEmptiedIsDeletedByFlush() {
        val failing = object : Disk by disk {
            var fails = true

            override fun write(file: File, bytes: ByteArray) {
                if (fails && bytes.isEmpty()) {
                    throw IOException("held")
                }
                disk.write(file, bytes)
            }

            override fun delete(file: File) {
                if (fails) {
                    throw IOException("held")
                }
                disk.delete(file)
            }
        }
        val safety = safety(on = failing)
        safety.changed(document(1))
        pass(1000)
        safety.changed(null)
        queue.runAll()
        assertTrue(file.exists())
        assertTrue(lines.isNotEmpty())
        failing.fails = false
        safety.flush()
        queue.runAll()
        assertFalse(file.exists())
    }

    /** AC12: the app ends at each operation of the disk, before, during and after it. */
    @Test
    fun stoppedAtEachOperationTheFormerCopyOrTheNewOneIsRead() {
        fun run(fake: FakeDisk): Int {
            val tasks = Queue()
            val safety = SafetyCopy(file, fake, scope, tasks) { lines.add(it) }
            safety.changed(document(1))
            safety.flush()
            tasks.runAll()
            val former = fake.operations.size
            safety.changed(document(2))
            safety.flush()
            tasks.runAll()
            return former
        }
        val counting = FakeDisk(SystemDisk())
        val former = run(counting)
        val all = counting.operations.size
        for (at in 0 until all) {
            for (how in 0..2) {
                temporary.root.deleteRecursively()
                temporary.root.mkdirs()
                val fake = FakeDisk(SystemDisk())
                when (how) {
                    0 -> fake.stopBefore = at
                    1 -> fake.stopDuring = at
                    else -> fake.stopAfter = at
                }
                try {
                    run(fake)
                    throw AssertionError("not stopped at $at")
                } catch (e: Stopped) {
                    // The app has ended.
                }
                val read = atNextStart()
                val allowed = if (at < former) listOf(null, document(1)) else listOf(document(1), document(2))
                assertTrue("$at, $how: $read", read in allowed)
                assertFalse("$at, $how", saving.exists())
            }
        }
        assertTrue(all > former && former > 0)
    }

    @Test
    fun stoppedWhileItIsDeletedTheCopyIsWholeOrGone() {
        for (how in 0..1) {
            val fake = FakeDisk(SystemDisk())
            val safety = safety(on = fake)
            safety.changed(document(1))
            pass(1000)
            if (how == 0) {
                fake.stopBefore = fake.operations.size
            } else {
                fake.stopAfter = fake.operations.size
            }
            safety.changed(null)
            try {
                queue.runAll()
                throw AssertionError("not stopped")
            } catch (e: Stopped) {
                // The app has ended.
            }
            assertEquals(if (how == 0) document(1) else null, atNextStart())
        }
    }

    @Test
    fun aTruncatedCopyIsIgnoredAndDeleted() {
        val bytes = ProjectText.write(document(1), TextKind.Unsaved)
        file.parentFile.mkdirs()
        for (length in listOf(0, 1, bytes.size / 2, bytes.size - 1)) {
            lines.clear()
            file.writeBytes(bytes.copyOf(length))
            assertNull("cut after $length", safety().readAtStart())
            assertFalse(file.exists())
            assertEquals(lines.toString(), 1, lines.size)
        }
    }

    @Test
    fun aCopyTooLargeIsIgnoredAndDeleted() {
        file.parentFile.mkdirs()
        file.writeBytes(ByteArray(ProjectText.MAX_BYTES + 1))
        assertNull(safety().readAtStart())
        assertFalse(file.exists())
    }

    @Test
    fun aCopyOfANewerVersionIsNotOfferedAndStays() {
        val newer = ProjectText.write(document(1), TextKind.Unsaved).decodeToString().replace("version=1", "version=99")
        file.parentFile.mkdirs()
        file.writeText(newer)
        assertNull(safety().readAtStart())
        assertEquals(newer, file.readText())
        assertEquals(1, lines.size)
    }

    /** A copy of a newer version, after the start has read it. */
    private fun leftAtStart(safety: SafetyCopy): String {
        val newer = ProjectText.write(document(1), TextKind.Unsaved).decodeToString().replace("version=1", "version=99")
        file.parentFile.mkdirs()
        file.writeText(newer)
        assertNull(safety.readAtStart())
        return newer
    }

    @Test
    fun aCopyThatTheStartLeftIsNotDeletedOrEmptiedBeforeAWritingHasReplacedIt() {
        var failing = "delete "
        val safety = safety(on = Failing({ it.startsWith(failing) }))
        val newer = leftAtStart(safety)
        safety.changed(null)
        queue.runAll()
        assertEquals(newer, file.readText())

        // A writing that starts and fails replaces nothing.
        failing = "replace "
        safety.changed(document(2))
        pass(1000)
        safety.changed(null)
        queue.runAll()
        assertEquals(newer, file.readText())

        failing = "nothing"
        safety.changed(document(3))
        pass(1000)
        assertEquals(document(3), onDisk())
        safety.changed(null)
        queue.runAll()
        assertFalse(file.exists())
    }

    @Test
    fun aCopyThatCouldNotBeReadAtStartIsNotDeleted() {
        file.parentFile.mkdirs()
        file.writeText("kept")
        // Is there, but cannot be opened. Permissions would stop neither root nor Windows.
        var readable = true
        val closing = object : File(file.path) {
            override fun getPath(): String = super.getPath() + if (readable) "" else ".closed"
        }
        val safety = SafetyCopy(closing, hook, scope, queue) { lines.add(it) }
        readable = false
        assertNull(safety.readAtStart())
        readable = true
        assertTrue(lines.toString(), lines.any { it.startsWith("safety copy not read") })
        safety.changed(null)
        queue.runAll()
        assertEquals("kept", file.readText())
    }

    /** The real disk, but for the operations that [fails] refuses. */
    private class Failing(private val fails: (String) -> Boolean, private val real: Disk = SystemDisk()) : Disk by real {
        private fun check(operation: String) {
            if (fails(operation)) {
                throw IOException("No space left on device")
            }
        }

        override fun write(file: File, bytes: ByteArray) = check("write ${file.name}").also { real.write(file, bytes) }
        override fun replace(from: File, to: File) = check("replace ${from.name}").also { real.replace(from, to) }
        override fun delete(file: File) = check("delete ${file.name}").also { real.delete(file) }
    }

    @Test
    fun withoutACopyThereIsNothingAndWhatWasBeingWrittenGoes() {
        assertNull(safety().readAtStart())
        file.parentFile.mkdirs()
        // Stopped between the writing and the rename, at the first writing: it is not the copy.
        saving.writeBytes(ProjectText.write(document(1), TextKind.Unsaved))
        assertNull(safety().readAtStart())
        assertFalse(saving.exists())
        assertEquals(emptyList<String>(), lines)
    }

    @Test
    fun aControlCharacterInAShownNameIsWrittenAsADash() {
        val safety = safety()
        safety.changed(document(1, name = "sax\tsolo\n"))
        pass(1000)
        assertEquals(document(1, name = "sax-solo-"), atNextStart())
    }

    /** A recording put in the folder by hand: the window that uses it has a safety copy all the same (AC12). */
    @Test
    fun aRecordingWithANameThatTheAppWouldNotGiveIsKeptAsItIs() {
        val safety = safety()
        safety.changed(document(1))
        pass(1000)
        for ((file, shown) in listOf(".beat.wav" to ".beat", "a\u0085b.wav" to "a-b", ".wav" to "sound")) {
            val work = document(2)
            val name = file.removeSuffix(".wav")
            safety.changed(work.copy(sounds = listOf(SoundRef(name, file, Place.Recordings), work.sounds[1])))
            pass(1000)
            val expected = work.copy(sounds = listOf(SoundRef(shown, file, Place.Recordings), work.sounds[1]))
            assertEquals(expected, atNextStart())
        }
        assertEquals(emptyList<String>(), lines)
    }

    @Test
    fun aDocumentThatWouldNotBeReadDoesNotReplaceTheFormerCopy() {
        val safety = safety()
        safety.changed(document(1))
        pass(1000)
        safety.changed(document(2).copy(work = ""))
        pass(1000)
        assertEquals(document(1), atNextStart())
        assertEquals(1, lines.size)
    }

    @Test
    fun itDoesNotWaitForTheAudioThread() {
        // "audio-control" busy with an export: nothing that is queued on it runs.
        val audio = realThread()
        audio.execute { release.await() }
        val thread = realThread()
        val safety = safety(thread)
        safety.changed(document(1))
        scope.advanceTimeBy(1000)
        scope.runCurrent()
        thread.submit {}.get(10, TimeUnit.SECONDS)
        assertEquals(document(1), onDisk())
        safety.changed(null)
        thread.submit {}.get(10, TimeUnit.SECONDS)
        assertFalse(file.exists())
    }

    @Test
    fun awaitWrittenWritesWithoutTheSecondAndSaysWhenItIsOnTheDisk() {
        val safety = safety(realThread())
        safety.changed(document(1))
        assertTrue(safety.awaitWritten(10_000))
        assertEquals(document(1), onDisk())
        safety.changed(null)
        assertTrue(safety.awaitWritten(10_000))
        assertFalse(file.exists())
        assertTrue(safety.awaitWritten(10_000))
    }

    @Test
    fun awaitWrittenGivesUpOnADiskThatHangsAndTheWritingGoesOn() {
        val writing = CountDownLatch(1)
        hook.before = {
            if (it == "write") {
                writing.countDown()
                release.await()
            }
        }
        val thread = realThread()
        val safety = safety(thread)
        safety.changed(document(1))
        safety.flush()
        assertTrue(writing.await(10, TimeUnit.SECONDS))
        assertFalse(safety.awaitWritten(1))
        release.countDown()
        assertTrue(safety.awaitWritten(10_000))
        assertEquals(document(1), onDisk())
        assertEquals(1, writings())
    }

    @Test
    fun flushAndAwaitWrittenAtTheSameMomentWriteOnce() {
        val writing = CountDownLatch(1)
        val go = CountDownLatch(1)
        hook.before = {
            if (it == "write") {
                writing.countDown()
                go.await()
            }
        }
        val safety = safety(realThread())
        safety.changed(document(1))
        var written = false
        val closing = thread { written = safety.awaitWritten(10_000) }
        assertTrue(writing.await(10, TimeUnit.SECONDS))
        safety.flush()
        go.countDown()
        closing.join(10_000)
        assertTrue(written)
        assertTrue(safety.awaitWritten(10_000))
        assertEquals(1, writings())
    }

    @Test
    fun awaitWrittenSaysNoWhenTheDiskFails() {
        disk.failAt = 1
        val safety = safety(realThread())
        safety.changed(document(1))
        assertFalse(safety.awaitWritten(10_000))
        assertTrue(safety.awaitWritten(10_000))
        assertEquals(document(1), onDisk())
    }

    @Test
    fun awaitWrittenSaysNoWhenTheThreadIsShutDown() {
        val thread = realThread()
        val safety = safety(thread)
        safety.changed(document(1))
        thread.shutdown()
        assertFalse(safety.awaitWritten(10_000))
    }

    @Test
    fun aWaitingCopyIsReadAsItWasWritten() {
        safety().changed(document(7))
        pass(1000)
        assertEquals(document(7), safety().readAtStart())
        assertEquals("reading keeps it", document(7), onDisk())
    }
}

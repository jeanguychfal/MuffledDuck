package com.muffledduck.app.record

import com.muffledduck.app.fakes.FakeRecorderEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDateTime

class RecordingStoreTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val engine = FakeRecorderEngine()
    private val start = LocalDateTime.of(2026, 12, 22, 14, 30, 5)
    private val startName = "2026-12-22 14.30.05"
    private lateinit var folder: File
    private lateinit var store: RecordingStore

    @Before
    fun setUp() {
        folder = File(temporary.root, "recordings") // does not exist yet, as at the first start
        store = RecordingStore(folder, engine::wavDurationMs)
    }

    /** A file of the folder; [ageSeconds] sets its place in the list. */
    private fun file(name: String, durationMs: Long?, ageSeconds: Int = 0): File {
        folder.mkdirs()
        val file = File(folder, name)
        FakeRecorderEngine.writeWav(file, durationMs)
        assertTrue(file.setLastModified(1_700_000_000_000L - ageSeconds * 1000L))
        return file
    }

    private fun content(): List<String> = folder.list().orEmpty().sorted()

    private fun recording(name: String): Recording = store.list().single { it.name == name }

    @Test
    fun aMissingFolderIsEmptyAndHasFreeSpace() {
        assertEquals(emptyList<Recording>(), store.recover())
        assertEquals(emptyList<Recording>(), store.list())
        assertTrue(store.freeBytes() > 0)
    }

    @Test
    fun theListDescribesEachRecordingNewestFirst() {
        file("old.wav", 3000, ageSeconds = 100)
        file("newest.wav", 42_000, ageSeconds = 1)
        file("middle.wav", 1500, ageSeconds = 50)
        file("running.wav.part", 10)
        file("notes.txt", 10)

        val list = store.list()

        assertEquals(listOf("newest", "middle", "old"), list.map { it.name })
        assertEquals(Recording("newest", File(folder, "newest.wav"), 5, 42_000), list.first())
    }

    @Test
    fun anUnreadableFileIsListedWithoutALengthAndDoesNotAffectTheOthers() {
        file("good.wav", 3000)
        file("damaged.wav", null, ageSeconds = 1)
        val throwing = RecordingStore(folder) { if (it.name == "damaged.wav") error("bad file") else 3000 }

        assertEquals(listOf(3000L, null), store.list().map { it.durationMs })
        assertEquals(listOf(3000L, null), throwing.list().map { it.durationMs })
    }

    @Test
    fun aNewTakeIsAPartFileThatCommitRenames() {
        val take = store.newTake(start)
        assertEquals(startName, take.name)
        assertEquals(File(folder, "$startName.wav.part"), take.partFile)
        assertTrue(folder.isDirectory)
        assertFalse(take.partFile.exists())

        FakeRecorderEngine.writeWav(take.partFile, 2000)
        val recording = store.commit(take)

        assertEquals(Recording(startName, File(folder, "$startName.wav"), 4, 2000), recording)
        assertEquals(listOf("$startName.wav"), content())
    }

    @Test
    fun takesOfTheSameSecondNeverOverwriteEachOther() {
        file("$startName.wav", 1000)
        file("$startName (2).wav.part", 2000)

        val take = store.newTake(start)
        FakeRecorderEngine.writeWav(take.partFile, 3000)
        store.commit(take)

        assertEquals("$startName (3)", take.name)
        assertEquals(listOf("$startName (2).wav.part", "$startName (3).wav", "$startName.wav"), content())
        assertEquals(1000L, recording(startName).durationMs)
        assertEquals("2000", File(folder, "$startName (2).wav.part").readText())
    }

    @Test
    fun commitTakesAnotherNameIfTheNameWasTakenDuringTheTake() {
        val take = store.newTake(start)
        FakeRecorderEngine.writeWav(take.partFile, 2000)
        file("$startName.wav", 1000)

        assertEquals("$startName (2)", store.commit(take)?.name)
        assertEquals(1000L, recording(startName).durationMs)
    }

    @Test
    fun commitGivesNullWhenTheFileCannotBeRenamed() {
        assertNull(store.commit(store.newTake(start)))
        assertEquals(emptyList<String>(), content())
    }

    @Test
    fun discardDeletesTheTake() {
        file("other.wav", 1000)
        val take = store.newTake(start)
        FakeRecorderEngine.writeWav(take.partFile, 0)

        store.discard(take)

        assertEquals(listOf("other.wav"), content())
    }

    @Test
    fun recoveryKeepsAnInterruptedTakeThatHasSound() {
        file("$startName.wav.part", 4000)

        val recovered = store.recover()

        assertEquals(listOf(Recording(startName, File(folder, "$startName.wav"), 4, 4000)), recovered)
        assertEquals(recovered, store.list())
        assertEquals(listOf("$startName.wav"), content())
    }

    @Test
    fun recoveryDeletesAnInterruptedTakeWithoutSound() {
        file("$startName.wav.part", 0)

        assertEquals(emptyList<Recording>(), store.recover())
        assertEquals(emptyList<String>(), content())
    }

    @Test
    fun recoveryListsAnUnreadableTakeWithoutALength() {
        file("$startName.wav.part", null)

        val recovered = store.recover()

        assertEquals(1, recovered.size)
        assertNull(recovered.single().durationMs)
        assertEquals(listOf("$startName.wav"), content())
    }

    @Test
    fun recoveryNeverOverwritesAndReturnsNewestFirst() {
        file("a.wav", 1000, ageSeconds = 100)
        // The newer one is second by file name, the order in which they are recovered.
        file("a.wav.part", 2000, ageSeconds = 10)
        file("a (2).wav.part", 3000, ageSeconds = 50)

        val recovered = store.recover()

        assertEquals(listOf(2000L, 3000L), recovered.map { it.durationMs })
        assertEquals(1000L, recording("a").durationMs)
        assertEquals(3, store.list().size)
        assertTrue(content().none { it.endsWith(".part") })
    }

    @Test
    fun renameMovesTheFileAndCleansTheName() {
        file("take.wav", 1000)

        store.rename(recording("take"), "  guitar_F#2.wav ")

        assertEquals(listOf("guitar_F#2.wav"), content())
        // A new store reads the same folder, as after a restart.
        assertEquals("guitar_F#2", RecordingStore(folder, engine::wavDurationMs).list().single().name)
    }

    @Test
    fun renameCanChangeOnlyTheCase() {
        file("sax.wav", 1000)

        store.rename(recording("sax"), "Sax")

        assertEquals(listOf("Sax.wav"), content())
    }

    @Test
    fun renameDoesNothingWithANameInUseOrNotAllowed() {
        file("one.wav", 1000)
        file("Two.wav", 2000)
        file("three.wav.part", 3000)
        val one = recording("one")

        for (name in listOf("Two", "two", "THREE", "", "a/b", "../escape", ".hidden")) {
            store.rename(one, name)
        }

        assertEquals(listOf("Two.wav", "one.wav", "three.wav.part"), content())
        assertEquals(2000L, recording("Two").durationMs)
    }

    @Test
    fun deleteRemovesOnlyThatRecording() {
        file("one.wav", 1000)
        file("two.wav", 2000)

        store.delete(recording("one"))

        assertEquals(listOf("two.wav"), content())
    }

    @Test
    fun nothingThrowsForAFileThatIsGone() {
        file("gone.wav", 1000)
        val gone = recording("gone")
        assertTrue(gone.file.delete())

        store.rename(gone, "other")
        store.delete(gone)

        assertEquals(emptyList<String>(), content())
    }

    @Test
    fun aTakeThroughTheFakeEngineEndsUpInTheList() {
        val take = store.newTake(start)
        assertTrue(engine.startTake(take.partFile, 1800.0))
        engine.hear(2500)
        assertEquals(TakeResult.Saved, engine.finishTake())

        assertNotNull(store.commit(take))

        assertEquals(2500L, store.list().single().durationMs)
    }
}

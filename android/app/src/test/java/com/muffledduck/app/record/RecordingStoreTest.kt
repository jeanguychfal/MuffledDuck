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
import java.io.IOException
import java.time.LocalDateTime

class RecordingStoreTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val engine = FakeRecorderEngine()
    private val lines = mutableListOf<String>()
    private val start = LocalDateTime.of(2026, 12, 22, 14, 30, 5)
    private val startName = "2026-12-22 14.30.05"
    private lateinit var folder: File
    private lateinit var store: RecordingStore

    @Before
    fun setUp() {
        folder = File(temporary.root, "recordings") // does not exist yet, as at the first start
        store = RecordingStore(folder, engine::wavDurationMs, lines::add)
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
        val throwing = RecordingStore(folder, durationMs = { if (it.name == "damaged.wav") error("bad file") else 3000 })

        assertEquals(listOf(3000L, null), store.list().map { it.durationMs })
        assertEquals(listOf(3000L, null), throwing.list().map { it.durationMs })
    }

    @Test
    fun eachImportIsWrittenAsSavingInAFileOfItsOwnAndCommitFindsTheFreeName() {
        file("Sax.wav", 1000)
        file("sax (2).wav.part", 1000)

        val first = store.newImport("sax")
        val second = store.newImport("sax")
        assertEquals("sax", first.name)
        assertEquals(listOf("import-1.wav.saving", "import-2.wav.saving"), listOf(first, second).map { it.partFile.name })
        FakeRecorderEngine.writeWav(first.partFile, 2000)
        FakeRecorderEngine.writeWav(second.partFile, 2000)
        assertEquals(listOf("Sax"), store.list().map { it.name })

        assertEquals("sax (3)", store.commit(first)?.name)
        assertEquals("sax (4)", store.commit(second)?.name)
    }

    @Test
    fun aDiscardedImportAndOneInterruptedByTheEndOfTheAppLeaveNothing() {
        val discarded = store.newImport("one")
        FakeRecorderEngine.writeWav(discarded.partFile, 2000)
        store.discard(discarded)
        assertEquals(emptyList<String>(), content())

        FakeRecorderEngine.writeWav(store.newImport("two").partFile, 2000)
        assertEquals(emptyList<Recording>(), store.recover())
        assertEquals(emptyList<String>(), content())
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

    // The log. No line holds a name or a path: names are the user's words.

    private val secret = "my secret song"

    private fun assertLines(vararg expected: String) {
        assertEquals(expected.toList(), lines)
        assertTrue("a name or a path in $lines", lines.none { it.contains(secret) || it.contains(temporary.root.path) })
        lines.clear()
    }

    /** A directory that is not empty, in the place of a file: it cannot be deleted, even by root. */
    private fun undeletable(name: String): File {
        val directory = File(folder, name)
        assertTrue(File(directory, "inside").mkdirs())
        return directory
    }

    @Test
    fun whatWorksWritesNothing() {
        store.list()
        store.recover()
        store.freeBytes()
        val take = store.newTake(start)
        FakeRecorderEngine.writeWav(take.partFile, 2000)
        store.rename(store.commit(take)!!, secret)
        store.delete(recording(secret))
        store.discard(store.newTake(start)) // no file yet, as after a refused take
        store.delete(Recording(secret, File(folder, "$secret.wav"), 0, null)) // gone already

        assertLines()
    }

    @Test
    fun aRefusedRenameIsLoggedWithItsProblem() {
        file("$secret.wav", 1000)
        file("other.wav", 1000)

        store.rename(recording("other"), secret)
        store.rename(recording("other"), "$secret/")
        store.rename(recording("other"), " ")

        assertLines("rename refused: AlreadyUsed", "rename refused: Forbidden", "rename refused: Empty")
    }

    @Test
    fun aFailedRenameIsLogged() {
        file("$secret.wav", 1000)

        store.rename(recording(secret), secret + "x".repeat(300)) // longer than a file name can be

        assertLines("rename failed: file exists: true, folder writable: true")
    }

    @Test
    fun aFailedDeleteOrDiscardIsLogged() {
        val directory = undeletable("$secret.wav")
        val part = undeletable("$secret.wav.part")

        store.delete(Recording(secret, directory, 0, null))
        store.discard(RecordingStore.PendingTake(secret, part))

        assertLines(
            "delete failed: file exists: true, folder writable: true",
            "discard of a take failed: file exists: true, folder writable: true",
        )
    }

    @Test
    fun aTakeThatCannotBeRenamedIsLogged() {
        assertNull(store.commit(RecordingStore.PendingTake(secret, File(folder, "$secret.wav.part"))))

        assertLines("rename of a finished take failed: file exists: false, folder writable: false")
    }

    @Test
    fun aFolderThatCannotBeCreatedOrReadIsLogged() {
        folder.writeText("a file where the folder should be")

        store.freeBytes()
        assertLines("recordings folder cannot be created: something else is there: true, parent writable: true")

        assertEquals(emptyList<Recording>(), store.list())
        assertLines("recordings folder cannot be read: directory: false, readable: true")
    }

    @Test
    fun anExceptionWhileReadingALengthIsLoggedWithoutThePath() {
        val file = file("$secret.wav", 1000)
        val throwing = RecordingStore(
            folder,
            durationMs = { throw IOException("${it.absolutePath}: open failed: EACCES") },
            log = lines::add,
        )

        assertNull(throwing.list().single().durationMs)

        assertTrue(file.exists())
        assertLines("length not read: java.io.IOException: <file>: open failed: EACCES")
    }

    @Test
    fun recoverySaysHowManyItKeptAndHowManyHadNoSound() {
        file("$secret.wav.part", 4000)
        file("$secret 2.wav.part", null)
        file("$secret 3.wav.part", 0)

        store.recover()
        assertLines("recovery: 2 kept, 1 without sound")

        store.recover()
        assertLines()
    }

    @Test
    fun anEditedCopyIsWrittenAsSavingUntilItIsCommitted() {
        file("sax.wav", 3000)
        val edit = store.newEdit("sax")
        assertEquals("sax edited", edit.name)
        assertEquals("sax edited.wav.saving", edit.partFile.name)
        FakeRecorderEngine.writeWav(edit.partFile, 2000)
        assertEquals(listOf("sax"), store.list().map { it.name })
        assertEquals("sax edited (2)", store.newEdit("sax").name)
        val saved = store.commit(edit)
        assertEquals("sax edited", saved?.name)
        assertEquals(listOf("sax edited.wav", "sax.wav"), content())
    }

    @Test
    fun aDiscardedEditLeavesNothing() {
        val edit = store.newEdit("sax")
        FakeRecorderEngine.writeWav(edit.partFile, 2000)
        store.discard(edit)
        assertEquals(emptyList<String>(), content())
    }

    @Test
    fun unfinishedSavesAreDeletedWithoutBeingRecovered() {
        file("a edited.wav.saving", 2000)
        file("b edited.wav.saving", null)
        file("take.wav.part", 1000)
        assertEquals(listOf("take"), store.recover().map { it.name })
        assertEquals(listOf("take.wav"), content())
        assertEquals("recovery: 2 unfinished saves", lines.first())
    }

    @Test
    fun aMixIsWrittenAsMixThenMix2() {
        val mix = store.newMix()
        assertEquals("Mix", mix.name)
        assertEquals("Mix.wav.saving", mix.partFile.name)
        FakeRecorderEngine.writeWav(mix.partFile, 2000)
        assertEquals("an unfinished one takes its name", "Mix (2)", store.newMix().name)
        assertEquals("Mix", store.commit(mix)?.name)
        file("mix (2).wav", 1000)
        assertEquals("ignoring case", "Mix (3)", store.newMix().name)
    }

    @Test
    fun anUnfinishedMixIsDeletedAtTheStartWithoutANotice() {
        file("Mix.wav.saving", 2000)
        assertEquals(emptyList<Recording>(), store.recover())
        assertEquals(emptyList<String>(), content())
    }

    @Test
    fun anExportIsWrittenAsSavingUntilItIsCommitted() {
        val export = store.newExport("My song")
        assertEquals("My song", export.name)
        assertEquals("My song.wav.saving", export.partFile.name)
        FakeRecorderEngine.writeWav(export.partFile, 2000)
        assertEquals(emptyList<Recording>(), store.list())
        assertEquals("My song", store.commit(export)?.name)
        assertEquals(listOf("My song.wav"), content())
    }

    @Test
    fun anExportNeverOverwritesANameTakenMeanwhile() {
        val export = store.newExport("Mix")
        FakeRecorderEngine.writeWav(export.partFile, 2000)
        file("mix.wav", 1000)
        assertEquals("Mix (2)", store.commit(export)?.name)
        assertEquals(listOf("Mix (2).wav", "mix.wav"), content())
    }

    @Test
    fun anUnfinishedExportIsDeletedAtTheStartWithoutANotice() {
        FakeRecorderEngine.writeWav(store.newExport("Mix").partFile, 2000)
        assertEquals(emptyList<Recording>(), store.recover())
        assertEquals(emptyList<String>(), content())
    }
}

package com.muffledduck.app.wiring

import com.muffledduck.app.edit.ImportPhase
import com.muffledduck.app.edit.ImportProblem
import com.muffledduck.app.edit.ImportScene
import com.muffledduck.app.edit.ImportState
import com.muffledduck.app.edit.ImportStep
import com.muffledduck.app.edit.PartlyRead
import com.muffledduck.app.edit.PickedSound
import com.muffledduck.app.fakes.FakePickedSound
import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.TakePhase
import com.muffledduck.app.wiring.AppControllers
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import kotlin.concurrent.thread
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val OLD = "guitar_E2"
private const val PICKED = "sax solo"

/** What the import, a take and the window do to each other: with all the controllers. */
@OptIn(ExperimentalCoroutinesApi::class)
class ImportAndTakesTest : ImportScene() {
    private lateinit var controllers: AppControllers
    private val record get() = controllers.record
    override val recordings: List<Recording> get() = record.recordings.value!!

    override fun create() {
        controllers = rig.create(
            engineDispatcher = dispatcher, importDispatcher = io, postToMain = postToMain, log = lines::add,
        )
        importer = controllers.importer
        controllers.start()
    }

    override fun opened(): Recording? = controllers.tracks.state.value.current?.recording

    private fun assertNothingAddedButTheTake() {
        assertEquals(2, files().size)
        assertTrue(files().none { it.endsWith(".saving") })
        assertEquals(emptyList<String>(), copied())
    }

    @Test
    fun theImportGoesThroughItsStepsAndTheWindowOpensOnTheCopy() {
        val sound = FakePickedSound(content = "the bytes")
        engine.onStep = { assertEquals(ImportPhase.Importing, state.phase) }
        importer.start(sound)
        assertEquals(ImportState(ImportPhase.Importing), state)
        assertEquals("the name is asked on the import thread", listOf("$OLD.wav"), files())
        io.runNext()
        assertEquals(ImportState(ImportPhase.Importing, name = PICKED), state)
        scope.runCurrent()
        io.runNext()
        assertEquals(ImportState(ImportPhase.Adding, name = PICKED, progress = 1f), state)
        assertEquals("import-1.wav.saving", engine.targets.single().name)
        assertFalse(controllers.canEdit())
        scope.runCurrent()
        assertEquals(ImportState(), state)
        assertEquals(listOf(PICKED, OLD), names())
        assertEquals(3000L, recording(PICKED).durationMs)
        assertEquals(listOf("$OLD.wav", "$PICKED.wav"), files())
        assertEquals(recording(PICKED).file, opened()?.file)
        assertEquals(listOf("the bytes"), engine.sources)
        assertEquals(copies, engine.sourceFiles.single().parentFile)
        assertEquals("the copy is deleted", emptyList<String>(), copied())
        assertEquals(1, engine.closes)
        assertTrue(lines.any { it.startsWith("import: done in ") && it.endsWith("3.0 s of sound") })
    }

    @Test
    fun nothingStartsWhileOneRunsOrDuringATakeButDoesWithASoundOpen() {
        val second = FakePickedSound("other.mp3")
        importer.start(FakePickedSound())
        importer.start(second)
        settle()
        assertEquals(listOf(PICKED, OLD), names())
        assertEquals(PICKED, opened()?.name)
        importer.start(second)
        settle()
        assertEquals("imported with a sound open, which stays", PICKED, opened()?.name)
        assertEquals(3, names().size)
        lines.clear()
        record.record()
        val third = FakePickedSound("third.mp3")
        importer.start(third)
        assertEquals(ImportState(), state)
        settle()
        assertEquals(0, third.opens)
        assertEquals(2, engine.sources.size)
        // Said in the log, without the name of the file.
        assertTrue("import: not started: a take is running" in lines)
    }

    @Test
    fun theMessageStaysUntilTheNextImportOrTheOpeningOfARecording() {
        engine.end = ImportStep.TooLong
        import()
        record.setTabVisible(true)
        record.setTabVisible(false)
        assertEquals(ImportProblem.TooLong, state.problem)
        importer.start(FakePickedSound())
        assertEquals(ImportState(ImportPhase.Importing), state)
        settle()
        assertEquals(ImportProblem.TooLong, state.problem)
        controllers.edit(recording(OLD))
        assertEquals(ImportState(), state)
    }

    @Test
    fun aPartlyReadSoundIsKeptAndNothingOpens() {
        val partly = PartlyRead(framesRead = 95, framesStated = 100, sampleRate = 48_000)
        engine.partlyRead = partly
        import()
        assertEquals(ImportState(partlyRead = partly), state)
        assertEquals(listOf(PICKED, OLD), names())
        assertNull(opened())
        assertTrue(lines.any { it.startsWith("import: done in ") && it.endsWith("a part is missing") })
        // Gone with the next import, or with the opening of a recording.
        importer.start(FakePickedSound())
        assertNull(state.partlyRead)
        settle()
        assertEquals(partly, state.partlyRead)
        controllers.edit(recording(PICKED))
        settle()
        assertNull(state.partlyRead)
        assertEquals(recording(PICKED).file, opened()?.file)
    }

    @Test
    fun whatAGivenUpImportPostsLateChangesNothingInTheNextOne() {
        for (end in listOf(ImportStep.Done, ImportStep.TooLong)) {
            engine.end = end
            // The first one has run to its end, but the main thread has not heard of it.
            holdPosts = true
            importer.start(FakePickedSound("first.mp3"))
            settle()
            holdPosts = false
            assertTrue(posted.size > 2)
            importer.cancel()
            importer.start(FakePickedSound("second.mp3"))
            release()
            // settle() has also run the second one to its end.
            assertEquals(ImportProblem.TooLong.takeIf { end == ImportStep.TooLong }, state.problem)
            val expected = if (end == ImportStep.Done) listOf("second", OLD) else listOf(OLD)
            assertEquals(expected, names())
            assertEquals(expected.map { "$it.wav" }.sorted(), files())
            controllers.tracks.leave()
            names().filter { it != OLD }.forEach { record.delete(recording(it)) }
            settle()
        }
    }

    @Test
    fun aCancelThatThrowsStillGivesTheImportUpAndTheTakeStarts() {
        val sound = FakePickedSound().apply { onCancel = { throw IllegalStateException("$PICKED cannot stop") } }
        engine.onStep = {
            if (it == 2) {
                record.record()
            }
        }
        import(sound)
        assertEquals(ImportState(problem = ImportProblem.RecordingStarted), state)
        assertEquals(1, recorder.starts)
        assertNothingAddedButTheTake()
        assertTrue("import: the file cannot be cancelled: IllegalStateException" in lines)
    }

    @Test
    fun aChosenFileThatCannotBeClosedIsStillImported() {
        for (failure in listOf(IOException("$PICKED is gone"), IllegalStateException("$PICKED was closed"))) {
            lines.clear()
            val sound = object : PickedSound by FakePickedSound() {
                override fun open(): InputStream = object : FilterInputStream("a sound".byteInputStream()) {
                    override fun close() = throw failure
                }
            }
            importer.start(sound)
            settle()
            assertEquals(ImportState(), state)
            assertEquals(PICKED, opened()?.name)
            assertEquals(emptyList<String>(), copied())
            assertTrue("import: the file cannot be closed: ${failure.javaClass.simpleName}" in lines)
            controllers.tracks.leave()
            record.delete(recording(PICKED))
            settle()
        }
    }

    @Test
    fun recordStopsTheImportAndTheTakeStarts() {
        engine.onStep = {
            if (it == 2) {
                record.record()
            }
        }
        val sound = FakePickedSound()
        import(sound)
        assertEquals(ImportState(problem = ImportProblem.RecordingStarted), state)
        assertEquals(1, sound.cancels)
        assertEquals(1, recorder.starts)
        assertNothingAddedButTheTake()
        recorder.hear(1000)
        record.pollOnce(0)
        record.stop()
        settle()
        assertEquals(2, names().size)
        assertEquals("the message stays", ImportProblem.RecordingStarted, state.problem)
    }

    @Test
    fun recordDuringTheRenameKeepsTheImportAndTheTakeStarts() {
        var keptBeforeTheTake = false
        recorder.onStartTake = { keptBeforeTheTake = File(folder, "$PICKED.wav").exists() }
        importer.start(FakePickedSound())
        io.runNext()
        scope.runCurrent()
        io.runNext()
        assertEquals(ImportPhase.Adding, state.phase)
        record.record()
        settle()
        assertTrue(keptBeforeTheTake)
        assertEquals(ImportState(), state)
        assertEquals(listOf(PICKED, OLD), names())
        assertNull("not opened during the take", opened())
        assertEquals(TakePhase.Starting, record.state.value.phase)
        recorder.hear(1000)
        record.pollOnce(0)
        record.stop()
        settle()
        assertEquals(3, names().size)
    }

    @Test
    fun aTakeKeepsTheMessageOfAFailedImport() {
        engine.end = ImportStep.TooLong
        import()
        record.record()
        settle()
        assertEquals(ImportProblem.TooLong, state.problem)
    }

    @Test
    fun editIsRefusedDuringAnImport() {
        importer.start(FakePickedSound())
        assertFalse(controllers.canEdit())
        controllers.edit(recording(OLD))
        assertNull(opened())
        settle()
        assertTrue(controllers.canEdit())
    }

    @Test
    fun anImportGoesOnWhenTheTabChangesAndTheAppIsLeft() {
        importer.start(FakePickedSound())
        record.setTabVisible(true)
        record.setTabVisible(false)
        controllers.setForeground(false)
        settle()
        scope.advanceTimeBy(1000)
        assertEquals(listOf(PICKED, OLD), names())
    }

    @Test
    fun theNameOfTheRecordingFollowsTheRules() {
        // Taken ignoring case, without a name, and with a name that cannot be asked.
        val failing = FakePickedSound().apply { onName = { throw SecurityException("$PICKED is gone") } }
        val cases = listOf(
            FakePickedSound("GUITAR_e2.flac") to "GUITAR_e2 (2)",
            FakePickedSound(fileName = null) to "Imported sound",
            failing to "Imported sound (2)",
        )
        for ((sound, name) in cases) {
            import(sound)
            assertEquals(name, opened()?.name)
            controllers.tracks.leave()
        }
        assertTrue("import: name not known: SecurityException" in lines)
    }

    @Test
    fun theCopiesLeftByAnEarlierRunAreDeletedAtTheStart() {
        copies.mkdirs()
        File(copies, "import-1").writeText("left")
        controllers.start()
        settle()
        assertEquals(emptyList<String>(), copied())
    }
}

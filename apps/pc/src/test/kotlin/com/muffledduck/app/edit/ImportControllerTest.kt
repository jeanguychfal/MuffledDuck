package com.muffledduck.app.edit

import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.createRecordController
import com.muffledduck.app.fakes.FakeCallMonitor
import com.muffledduck.app.fakes.FakeFilePlayer
import com.muffledduck.app.fakes.FakeImportEngine
import com.muffledduck.app.fakes.FakePickedSound
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.fakes.FakeToneEngine
import com.muffledduck.app.fakes.FakeTrackEngine
import com.muffledduck.app.fakes.FakeTunerEngine
import com.muffledduck.app.fakes.HandDispatcher
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.RecordingStore
import com.muffledduck.app.record.TakePhase
import java.io.File
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val OLD = "guitar_E2"
private const val PICKED = "sax solo"

/**
 * The import, from the chosen file to the list (ADR 0010), with fakes. The audio-control thread is a test dispatcher and
 * the import thread one advanced by hand: nothing happens before [settle] or a single step of one of them.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ImportControllerTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val engine = FakeImportEngine()
    private val recorder = FakeRecorderEngine()
    private val scope = TestScope(StandardTestDispatcher())
    private val dispatcher = StandardTestDispatcher(scope.testScheduler)
    private val io = HandDispatcher()
    private val audio =
        AudioController(FakeTunerEngine(), FakeToneEngine(), scope, autoPoll = false, engineDispatcher = dispatcher)
    private val lines = mutableListOf<String>()

    /** Outcomes posted to the main thread wait here while [holdPosts] is set. */
    private val posted = mutableListOf<() -> Unit>()
    private var holdPosts = false
    private val postToMain: (() -> Unit) -> Unit = { work -> if (holdPosts) posted.add(work) else work() }

    private lateinit var folder: File
    private lateinit var copies: File
    private lateinit var record: RecordController
    private lateinit var importer: ImportController

    private val state: ImportState get() = importer.state.value

    @Before
    fun setUp() {
        folder = temporary.newFolder("recordings")
        copies = File(temporary.newFolder("cache"), "import")
        val old = File(folder, "$OLD.wav")
        FakeRecorderEngine.writeWav(old, 10_000)
        assertTrue(old.setLastModified(1_700_000_000_000L))
        record = createRecordController(
            audio, recorder, folder, FakeCallMonitor(), FakeFilePlayer(), FakeRecordingSharer(), scope, dispatcher,
            postToMain, log = lines::add, trackEngine = FakeTrackEngine(), importEngine = engine, importCopies = copies,
            importDispatcher = io,
        )
        importer = record.importer
        record.start()
        settle()
    }

    @After
    fun noNameAndNoPathInTheLog() {
        for (line in lines) {
            assertFalse(line, PICKED in line || OLD in line || temporary.root.path in line)
        }
    }

    /** An importer of its own, with what RecordController does not pass on. */
    private fun direct(
        usableBytes: (File) -> Long = File::getUsableSpace,
        createCopy: (File) -> OutputStream = File::outputStream,
    ) = ImportController(
        engine, RecordingStore(folder, recorder::wavDurationMs, lines::add), copies, scope, dispatcher, io,
        postToMain, lines::add, blocked = { false }, usableBytes, createCopy,
    ) { _, _ -> }

    /** Until neither thread has anything to do. */
    private fun settle() {
        do {
            scope.runCurrent()
        } while (io.runNext())
    }

    private fun import(sound: FakePickedSound = FakePickedSound()) {
        importer.start(sound)
        settle()
    }

    private fun recording(name: String): Recording = record.recordings.value!!.single { it.name == name }

    private fun names(): List<String> = record.recordings.value!!.map { it.name }

    private fun files(): List<String> = folder.list().orEmpty().sorted()

    private fun copied(): List<String> = copies.list().orEmpty().toList()

    private fun assertNothingAdded() {
        assertEquals(listOf("$OLD.wav"), files())
        assertEquals(emptyList<String>(), copied())
        assertEquals(listOf(OLD), names())
        assertNull(opened())
    }

    /** The recording in the window. */
    private fun opened(): Recording? = record.tracks.state.value.current?.recording

    private fun release(number: Int = posted.size) {
        repeat(number) { posted.removeAt(0).invoke() }
        settle()
    }

    // The table "One import"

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
        assertFalse(record.canEdit())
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
    fun aLocalFileIsReadInPlaceAndNotChanged() {
        val source = temporary.newFile("$PICKED.wav").apply { writeText("local bytes") }
        val sound = FakePickedSound(file = source)
        import(sound)
        assertEquals(source, engine.sourceFiles.single())
        assertEquals(0, sound.opens)
        assertEquals("local bytes", source.readText())
        assertEquals(listOf(PICKED, OLD), names())
    }

    @Test
    fun theProgressIsPublishedWhenTheWholePercentChanges() {
        engine.steps = 1000
        val seen = mutableListOf<Float>()
        CoroutineScope(Dispatchers.Unconfined).launch {
            importer.state.map { it.progress }.distinctUntilChanged().collect { it?.let(seen::add) }
        }
        import()
        assertEquals(101, seen.size)
        assertEquals(1f, seen.last())
    }

    @Test
    fun withoutAKnownLengthThereIsNoProgress() {
        engine.progressKnown = false
        engine.onStep = { assertNull(state.progress) }
        importer.start(FakePickedSound())
        io.runNext()
        scope.runCurrent()
        io.runNext()
        assertEquals(ImportPhase.Adding, state.phase)
        assertNull(state.progress)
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
        assertTrue("import: not started: a take is running or a sound is open" in lines)
    }

    // Problems

    /** A sound whose decoding ends with [end]. */
    private fun picked(end: ImportStep): FakePickedSound {
        engine.end = end
        return FakePickedSound()
    }

    @Test
    fun eachProblemShowsAddsNothingAndLetsAnotherImportWork() {
        val unreadable = FakePickedSound().apply { onOpen = { throw SecurityException("$PICKED is gone") } }
        val cases: List<Triple<String, ImportProblem, () -> FakePickedSound>> = listOf(
            Triple("not opened", ImportProblem.NotASound, { FakePickedSound().also { engine.isSound = false } }),
            Triple("not a sound", ImportProblem.NotASound, { picked(ImportStep.NotASound) }),
            Triple("too long", ImportProblem.TooLong, { picked(ImportStep.TooLong) }),
            Triple("not saved", ImportProblem.NotSaved, { picked(ImportStep.NotSaved) }),
            Triple("no open", ImportProblem.NotASound, { unreadable }),
            Triple("no read", ImportProblem.NotASound, { FakePickedSound().apply { readFails = true } }),
        )
        for ((case, problem, sound) in cases) {
            lines.clear()
            import(sound())
            assertEquals(case, ImportState(problem = problem), state)
            assertNothingAdded()
            assertTrue(case, "import: failed: $problem" in lines)
            engine.isSound = true
            engine.end = ImportStep.Done
        }
        import()
        assertEquals(ImportState(), state)
        assertEquals(listOf(PICKED, OLD), names())
    }

    @Test
    fun aCopyThatCannotBeCreatedIsNotSaved() {
        copies.parentFile.mkdirs()
        copies.writeText("in the way")
        import()
        assertEquals(ImportProblem.NotSaved, state.problem)
        assertEquals(listOf("$OLD.wav"), files())
        assertEquals(emptyList<File>(), engine.sourceFiles)
    }

    @Test
    fun aRenameThatFailsIsNotSaved() {
        importer.start(FakePickedSound())
        io.runNext()
        scope.runCurrent()
        io.runNext()
        assertTrue(engine.targets.single().delete())
        settle()
        assertEquals(ImportState(problem = ImportProblem.NotSaved), state)
        assertNothingAdded()
    }

    @Test
    fun theCopyStopsWhenLessThan50MegabytesWouldStayFree() {
        val content = "a sound"
        for (spare in listOf(content.length - 1, content.length)) {
            val direct = direct(usableBytes = { 50_000_000L + spare })
            direct.start(FakePickedSound(content = content))
            settle()
            assertEquals(if (spare < content.length) ImportProblem.NotSaved else null, direct.state.value.problem)
            assertEquals(emptyList<String>(), copied())
        }
        assertEquals(listOf(content), engine.sources)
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
        record.edit(recording(OLD))
        assertEquals(ImportState(), state)
    }

    // A part is missing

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
        record.edit(recording(PICKED))
        settle()
        assertNull(state.partlyRead)
        assertEquals(recording(PICKED).file, opened()?.file)
    }

    // Cancel

    @Test
    fun cancelBeforeTheCopyInItOrBetweenTwoStepsAddsNothing() {
        for (case in listOf("before the name", "in the name", "in open", "between steps")) {
            val sound = FakePickedSound()
            val stepped = engine.stepped
            val opened = engine.sources.size
            var cancelled = false
            fun cancel() {
                importer.cancel()
                cancelled = true
                assertEquals(case, ImportState(), state)
            }
            when (case) {
                "in the name" -> sound.onName = ::cancel
                "in open" -> sound.onOpen = ::cancel
                "between steps" -> engine.onStep = { if (it == 2) cancel() }
            }
            importer.start(sound)
            if (case == "before the name") {
                cancel()
            }
            settle()
            assertTrue(case, cancelled)
            assertEquals(case, ImportState(), state)
            assertEquals(case, 1, sound.cancels)
            assertEquals(case, if (case.endsWith("the name")) 0 else 1, sound.opens)
            assertNothingAdded()
            assertEquals(case, if (case == "between steps") 2 else 0, engine.stepped - stepped)
            assertEquals(case, if (case == "between steps") 1 else 0, engine.sources.size - opened)
        }
        assertEquals("every session is closed", 1, engine.closes)
    }

    @Test
    fun cancelDoesNothingWhileAddingOrWithoutAnImport() {
        engine.end = ImportStep.TooLong
        import()
        importer.cancel()
        assertEquals(ImportProblem.TooLong, state.problem)
        engine.end = ImportStep.Done
        val sound = FakePickedSound()
        importer.start(sound)
        io.runNext()
        scope.runCurrent()
        io.runNext()
        assertEquals(ImportPhase.Adding, state.phase)
        importer.cancel()
        assertEquals(ImportPhase.Adding, state.phase)
        assertEquals(0, sound.cancels)
        settle()
        assertEquals(listOf(PICKED, OLD), names())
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
            record.tracks.leave()
            names().filter { it != OLD }.forEach { record.delete(recording(it)) }
            settle()
        }
    }

    @Test
    fun aCancelledImportStillOpeningInTheEngineLeavesTheNextOneOfTheSameNameAlone() {
        val inOpen = CountDownLatch(1)
        val answer = CountDownLatch(1)
        engine.onOpen = {
            if (engine.sources.size == 1) {
                inOpen.countDown()
                assertTrue(answer.await(10, TimeUnit.SECONDS))
            }
        }
        importer.start(FakePickedSound())
        io.runNext()
        scope.runCurrent()
        val worker = thread { io.runNext() }
        assertTrue(inOpen.await(10, TimeUnit.SECONDS))
        importer.cancel()

        // The same file again, at once. The first one ends while the second one is writing.
        engine.onStep = {
            if (it == 2) {
                answer.countDown()
                worker.join(10_000)
                assertFalse(worker.isAlive)
                scope.runCurrent()
            }
        }
        import()
        assertEquals(ImportState(), state)
        assertEquals("not \"sax solo (2)\"", listOf(PICKED, OLD), names())
        assertEquals(listOf("$OLD.wav", "$PICKED.wav"), files())
        assertEquals(emptyList<String>(), copied())
    }

    @Test
    fun theLateNameProgressAndEndDoNotShowInTheNextOne() {
        holdPosts = true
        importer.start(FakePickedSound("first.mp3"))
        settle()
        holdPosts = false
        importer.cancel()
        importer.start(FakePickedSound(fileName = null))
        repeat(posted.size) {
            posted.removeAt(0).invoke()
            assertEquals(ImportState(ImportPhase.Importing), state)
        }
    }

    @Test
    fun anOpenThatNeverReturnsHoldsNothingUpAndItsLateEndSparesTheNextImportOfTheSameName() {
        val inOpen = CountDownLatch(1)
        val answer = CountDownLatch(1)
        val stuck = FakePickedSound().apply {
            onOpen = {
                inOpen.countDown()
                assertTrue(answer.await(10, TimeUnit.SECONDS))
            }
        }
        importer.start(stuck)
        io.runNext()
        scope.runCurrent()
        val worker = thread { io.runNext() }
        assertTrue(inOpen.await(10, TimeUnit.SECONDS))
        importer.cancel()
        assertEquals(ImportState(), state)
        assertEquals(1, stuck.cancels)
        assertEquals("no partial file while it is stuck", listOf("$OLD.wav"), files())

        // The same file again. The first one answers while the second one is writing.
        engine.onStep = {
            if (it == 2) {
                answer.countDown()
                worker.join(10_000)
                assertFalse(worker.isAlive)
                scope.runCurrent()
            }
        }
        import()
        assertEquals(ImportState(), state)
        assertEquals(listOf(PICKED, OLD), names())
        assertEquals(listOf("$OLD.wav", "$PICKED.wav"), files())
        assertEquals(emptyList<String>(), copied())
        assertEquals(1, engine.sources.size)
    }

    @Test
    fun cancelDuringTheCopyEndsItWithoutAFailureInTheLog() {
        for (readThrows in listOf(false, true)) {
            lines.clear()
            // More than one block.
            val sound = FakePickedSound(content = "x".repeat(200_000))
            sound.onRead = {
                importer.cancel()
                if (readThrows) {
                    throw IOException("$PICKED was closed")
                }
            }
            import(sound)
            assertEquals(ImportState(), state)
            assertEquals("no further read", 1, sound.reads)
            assertNothingAdded()
            assertEquals(listOf("import: cancelled"), lines)
        }
        assertEquals(emptyList<File>(), engine.sourceFiles)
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

    // Failures of the engine and of the files

    @Test
    fun anExceptionFromTheEngineEndsTheImport() {
        val boom = { throw IllegalStateException("${folder.path}/$PICKED") }
        val cases = listOf<Pair<String, () -> Unit>>(
            "open" to { engine.onOpen = { boom() } },
            "step" to { engine.onStep = { boom() } },
            "close" to { engine.onClose = { boom() } },
        )
        for ((case, breakIt) in cases) {
            lines.clear()
            engine.onOpen = {}
            engine.onStep = {}
            engine.onClose = {}
            breakIt()
            import()
            assertEquals(case, ImportState(problem = ImportProblem.NotASound), state)
            assertNothingAdded()
            assertTrue(case, "import: the engine failed: IllegalStateException" in lines)
        }
        engine.onClose = {}
        import()
        assertEquals(listOf(PICKED, OLD), names())
    }

    @Test
    fun aCopyThatCannotBeClosedIsNotSaved() {
        val direct = direct(createCopy = { file ->
            object : FilterOutputStream(file.outputStream()) {
                override fun close() {
                    super.close()
                    throw IOException("${file.path} is full")
                }
            }
        })
        direct.start(FakePickedSound())
        settle()
        assertEquals(ImportProblem.NotSaved, direct.state.value.problem)
        assertEquals(emptyList<String>(), copied())
        assertEquals(emptyList<File>(), engine.sourceFiles)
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
            record.tracks.leave()
            record.delete(recording(PICKED))
            settle()
        }
    }

    @Test
    fun thePartialFileIsDiscardedAfterARenameThatFails() {
        importer.start(FakePickedSound())
        io.runNext()
        scope.runCurrent()
        io.runNext()
        // The partial file can be neither renamed nor deleted. Windows: because it is open; a folder cannot be made
        // read-only there. Elsewhere: because its folder is read-only.
        val windows = System.getProperty("os.name").startsWith("Windows")
        val held = if (windows) engine.targets.single().inputStream() else null
        if (!windows) {
            assertTrue(folder.setWritable(false))
        }
        try {
            // Root writes all the same: run under setpriv, see docs/devlog/003-04.md.
            assumeFalse(!windows && folder.canWrite())
            settle()
            assertEquals(ImportProblem.NotSaved, state.problem)
            assertTrue(lines.any { it.startsWith("discard of a take failed") })
        } finally {
            held?.close()
            folder.setWritable(true)
        }
    }

    // A take during an import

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

    private fun assertNothingAddedButTheTake() {
        assertEquals(2, files().size)
        assertTrue(files().none { it.endsWith(".saving") })
        assertEquals(emptyList<String>(), copied())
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

    // The rest of the app

    @Test
    fun editIsRefusedDuringAnImport() {
        importer.start(FakePickedSound())
        assertFalse(record.canEdit())
        record.edit(recording(OLD))
        assertNull(opened())
        settle()
        assertTrue(record.canEdit())
    }

    @Test
    fun anImportGoesOnWhenTheTabChangesAndTheAppIsLeft() {
        importer.start(FakePickedSound())
        record.setTabVisible(true)
        record.setTabVisible(false)
        record.setForeground(false)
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
            record.tracks.leave()
        }
        assertTrue("import: name not known: SecurityException" in lines)
    }

    @Test
    fun theCopiesLeftByAnEarlierRunAreDeletedAtTheStart() {
        copies.mkdirs()
        File(copies, "import-1").writeText("left")
        record.start()
        settle()
        assertEquals(emptyList<String>(), copied())
    }
}

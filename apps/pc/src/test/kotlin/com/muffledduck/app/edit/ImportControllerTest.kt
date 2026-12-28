package com.muffledduck.app.edit

import com.muffledduck.app.TestRig
import com.muffledduck.app.fakes.FakePickedSound
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.HandDispatcher
import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.RecordingStore
import java.io.File
import java.io.FilterOutputStream
import java.io.IOException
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
import kotlinx.coroutines.test.runCurrent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val OLD = "guitar_E2"
private const val PICKED = "sax solo"

/** What the tests of the import start from, with the import alone or among the other controllers. */
@OptIn(ExperimentalCoroutinesApi::class)
abstract class ImportScene {
    @get:Rule
    val temporary = TemporaryFolder()

    protected val scope = TestScope(StandardTestDispatcher())
    protected val dispatcher = StandardTestDispatcher(scope.testScheduler)
    protected val io = HandDispatcher()

    /** The folder of the copies is not there before an import makes it. */
    protected val rig = TestRig(scope, dispatcher) { name ->
        if (name == "import") {
            File(temporary.root, "cache").apply { mkdirs() }.resolve(name)
        } else {
            temporary.newFolder(name)
        }
    }
    protected val engine = rig.importing
    protected val recorder = rig.recorder
    protected val audio = rig.audio
    protected val lines = mutableListOf<String>()

    /** Outcomes posted to the main thread wait here while [holdPosts] is set. */
    protected val posted = mutableListOf<() -> Unit>()
    protected var holdPosts = false
    protected val postToMain: (() -> Unit) -> Unit = { work -> if (holdPosts) posted.add(work) else work() }

    protected val folder: File get() = rig.folder
    protected val copies: File get() = rig.importCopies
    protected lateinit var importer: ImportController

    protected val state: ImportState get() = importer.state.value

    /** Creates [importer] on the files that are there, and starts it. */
    protected abstract fun create()

    /** The list of recordings as last shown. */
    protected abstract val recordings: List<Recording>

    /** The recording that was to be opened in the window. */
    protected abstract fun opened(): Recording?

    @Before
    fun setUp() {
        val old = File(folder, "$OLD.wav")
        FakeRecorderEngine.writeWav(old, 10_000)
        assertTrue(old.setLastModified(1_700_000_000_000L))
        create()
        settle()
    }

    @After
    fun noNameAndNoPathInTheLog() {
        for (line in lines) {
            assertFalse(line, PICKED in line || OLD in line || temporary.root.path in line)
        }
    }

    /** Until neither thread has anything to do. */
    protected fun settle() {
        do {
            scope.runCurrent()
        } while (io.runNext())
    }

    protected fun import(sound: FakePickedSound = FakePickedSound()) {
        importer.start(sound)
        settle()
    }

    protected fun recording(name: String): Recording = recordings.single { it.name == name }

    protected fun names(): List<String> = recordings.map { it.name }

    protected fun files(): List<String> = folder.list().orEmpty().sorted()

    protected fun copied(): List<String> = copies.list().orEmpty().toList()

    protected fun assertNothingAdded() {
        assertEquals(listOf("$OLD.wav"), files())
        assertEquals(emptyList<String>(), copied())
        assertEquals(listOf(OLD), names())
        assertNull(opened())
    }

    protected fun release(number: Int = posted.size) {
        repeat(number) { posted.removeAt(0).invoke() }
        settle()
    }
}

/**
 * The import, from the chosen file to the list (ADR 0010), with fakes. The audio-control thread is a test dispatcher and
 * the import thread one advanced by hand: nothing happens before [settle] or a single step of one of them.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ImportControllerTest : ImportScene() {
    override var recordings = emptyList<Recording>()
    private var toOpen: Recording? = null

    override fun create() {
        recordings = RecordingStore(folder, recorder::wavDurationMs, lines::add).list()
        importer = direct(onImported = { list, recording ->
            recordings = list
            recording?.let { toOpen = it }
        })
    }

    override fun opened(): Recording? = toOpen

    /** With what AppControllers does not pass on. */
    private fun direct(
        usableBytes: (File) -> Long = File::getUsableSpace,
        createCopy: (File) -> OutputStream = File::outputStream,
        onImported: (List<Recording>, Recording?) -> Unit = { _, _ -> },
    ) = ImportController(
        engine, RecordingStore(folder, recorder::wavDurationMs, lines::add), copies, scope, dispatcher, io,
        postToMain, lines::add, blocked = { false }, usableBytes, createCopy, onImported,
    )

    // The table "One import"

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

    // A part is missing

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

    // The rest of the app
}

package com.muffledduck.app.tracks

import com.muffledduck.app.fakes.FakeBeatEngine
import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val NAME = "my secret song"

/** The search for the beats (ADR 0019), on virtual time, with the fake engine. */
@OptIn(ExperimentalCoroutinesApi::class)
class BeatSearchTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val engine = FakeBeatEngine()
    private val scope = TestScope(StandardTestDispatcher())
    private val work = StandardTestDispatcher(scope.testScheduler)
    private val audioControl = StandardTestDispatcher(scope.testScheduler)
    private val lines = mutableListOf<String>()
    private val search = BeatSearch(engine, scope, work, audioControl, { it() }, lines::add)
    private val threads = mutableListOf<ExecutorService>()

    private lateinit var first: Recorded
    private lateinit var second: Recorded
    private lateinit var third: Recorded

    @Before
    fun setUp() {
        first = recorded("$NAME 1")
        second = recorded("$NAME 2")
        third = recorded("$NAME 3")
    }

    @After
    fun tearDown() {
        threads.forEach { it.shutdownNow() }
    }

    private fun recorded(name: String) = Recorded(temporary.newFile("$name.wav"), 48_000, 480_000)

    private fun run() = scope.runCurrent()

    @Test
    fun theFilesAreSearchedOneAtATimeInTheirOrderAndKept() {
        var told = 0
        search.onSearched = { told++ }
        search.follow(listOf(second, first))
        assertTrue(search.busy)
        run()
        assertEquals(listOf(second.file, first.file), engine.opens)
        assertEquals(2, engine.closes)
        assertFalse(search.busy)
        assertNotNull(search.risesOf(first.file))
        assertEquals(1000, search.reached(first.file))
        assertEquals(0, search.reached(third.file))
        assertTrue(told >= 2)
        search.follow(listOf(first, second))
        run()
        assertEquals("kept", 2, engine.opens.size)
        assertTrue(lines.none { NAME in it })
    }

    @Test
    fun theFileBeingSearchedGoesOnIfItIsStillWantedAndIsGivenUpIfNot() {
        engine.onStep = { if (it == 1) search.follow(listOf(second, first)) }
        search.follow(listOf(first, second))
        run()
        assertEquals("it is not begun again", listOf(first.file, second.file), engine.opens)

        engine.opens.clear()
        engine.onStep = { if (it == 1 && engine.opens.size == 1) search.follow(listOf(third)) }
        search.clear()
        search.follow(listOf(first))
        run()
        assertEquals(listOf(first.file, third.file), engine.opens)
        assertNull(search.risesOf(first.file))
        assertNotNull(search.risesOf(third.file))
    }

    @Test
    fun givenUpItStopsAtTheEndOfItsStepAndClosesAndGoesOnLater() {
        engine.onStep = { if (it == 1) search.follow(emptyList()) }
        search.follow(listOf(first, second))
        run()
        assertEquals(2, engine.stepsTaken)
        assertEquals(1, engine.closes)
        assertFalse(search.busy)
        assertNull(search.risesOf(first.file))
        assertFalse("given up is not a failure", search.failed(first.file))
        assertTrue(lines.isEmpty())
        engine.onStep = {}
        search.follow(listOf(first, second))
        run()
        assertNotNull(search.risesOf(second.file))
    }

    @Test
    fun aFileThatCannotBeSearchedIsSaidOnceAndTriedAgainWhenAsked() {
        engine.failing.add(first.file)
        search.follow(listOf(first, second))
        run()
        assertTrue(search.failed(first.file))
        assertNotNull(search.risesOf(second.file))
        search.follow(listOf(first, second))
        run()
        assertEquals(2, engine.opens.size)
        assertEquals(1, lines.count { "cannot" in it })
        assertTrue(lines.none { NAME in it })
        engine.failing.clear()
        search.retry()
        search.follow(listOf(first, second))
        run()
        assertNotNull(search.risesOf(first.file))
    }

    @Test
    fun theRisesFollowTheCopiesOfASaveAndThoseOfARewrittenSoundAreForgotten() {
        search.follow(listOf(first, second))
        run()
        val copy = File(first.file.path + " copy")
        val rises = search.risesOf(first.file)
        search.moved(mapOf(first.file to copy), rewritten = first.file)
        assertTrue(search.risesOf(copy) === rises)
        assertNull(search.risesOf(first.file))
        assertNotNull(search.risesOf(second.file))
    }

    /** The file being searched may be the one that a save writes: its search says nothing, and begins anew. */
    @Test
    fun aSaveDuringASearchDropsItAndTheNextOneBeginsAnew() {
        engine.onStep = { if (it == 1) search.moved(emptyMap(), rewritten = first.file) }
        search.follow(listOf(first))
        run()
        assertNull(search.risesOf(first.file))
        assertFalse(search.busy)
        engine.onStep = {}
        search.follow(listOf(first))
        run()
        assertEquals(2, engine.opens.size)
        assertNotNull(search.risesOf(first.file))
    }

    @Test
    fun oneWorkAtATimeAndGivenUpItSaysNothing() {
        val said = mutableListOf<String?>()
        search.work({ "one" }, said::add)
        search.work({ "two" }, said::add)
        run()
        search.work({ "three" }, said::add)
        search.giveUpWork()
        run()
        search.work<String>({ throw IllegalStateException(NAME) }, said::add)
        run()
        assertEquals(listOf("two", null), said)
        assertEquals(1, lines.size)
        assertTrue(NAME !in lines.single())
    }

    @Test
    fun theBeatsOfASoundFollowTheRisesOfItsFileAndItsEditsAndASave() {
        val edited = first.copy(edits = listOf(Edit(EditKind.Cut, FrameRange(0, 48_000))))
        search.follow(listOf(first, edited, second))
        engine.beatsFailing.add(second.file)
        run()
        assertNotNull(search.foundOf(first.file, emptyList()))
        assertNotNull(search.foundOf(first.file, edited.edits))
        assertEquals("one search for the two sounds of a file", listOf(first.file, second.file), engine.opens)
        assertEquals("failed: no clear beat, and not asked again", 0, search.foundOf(second.file, emptyList())
            ?.strongest?.frames?.size)
        assertEquals(3, engine.beatsCalls.size)
        val copy = File(first.file.path + " copy")
        val beats = search.foundOf(first.file, emptyList())
        search.moved(mapOf(first.file to copy), rewritten = first.file)
        assertTrue(search.foundOf(copy, emptyList()) === beats)
        assertNull(search.foundOf(first.file, emptyList()))
    }

    private fun thread(): ExecutorService = Executors.newSingleThreadExecutor().also { threads.add(it) }

    private fun await(latch: CountDownLatch) = assertTrue(latch.await(10, TimeUnit.SECONDS))

    /**
     * Real threads, no real wait: what is asked of audio-control after [BeatSearch.release] comes once the file of a
     * search given up is closed, so that it can be replaced or deleted on Windows too.
     */
    @Test
    fun afterAReleaseAudioControlWaitsForTheStepUnderWayAndTheFileIsClosed() {
        val inStep = CountDownLatch(1)
        val mayEnd = CountDownLatch(1)
        engine.onStep = {
            inStep.countDown()
            await(mayEnd)
        }
        var audioThread: Thread? = null
        val audio = thread().also { it.submit { audioThread = Thread.currentThread() }.get() }
        val search = BeatSearch(
            engine, scope, thread().asCoroutineDispatcher(), audio.asCoroutineDispatcher(), {}, lines::add,
        )
        search.follow(listOf(first, second))
        run()
        await(inStep)

        search.follow(emptyList())
        search.release()
        run()
        var closes = -1
        val after = audio.submit { closes = engine.closes }
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (audioThread!!.state != Thread.State.BLOCKED && !after.isDone && System.nanoTime() < end) {
            Thread.yield()
        }
        assertFalse("it does not wait for the step", after.isDone)
        mayEnd.countDown()
        after.get(10, TimeUnit.SECONDS)
        assertEquals("closed before what comes next", 1, closes)
        assertEquals(listOf(first.file), engine.opens)
    }

    @Test
    fun aReleaseAsksNothingOfAudioControlUnlessAFileMayBeHeld() {
        var asked = 0
        val counting = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                asked++
                block.run()
            }
        }
        val search = BeatSearch(engine, scope, work, counting, { it() }, lines::add)
        search.release()
        assertEquals(0, asked)
        search.follow(listOf(first))
        run()
        search.follow(emptyList())
        assertEquals("a give-up alone asks nothing: a take needs that thread", 0, asked)
        search.release()
        run()
        search.release()
        run()
        assertEquals(1, asked)
    }
}

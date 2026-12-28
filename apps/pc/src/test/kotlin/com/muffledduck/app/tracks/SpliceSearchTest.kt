package com.muffledduck.app.tracks

import com.muffledduck.app.fakes.FakeTrackEngine
import com.muffledduck.app.fakes.pitchMap
import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.SAME_TEMPO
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
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val NAME = "my secret song"

/** The splices prepared ahead (ADR 0018), on virtual time, with the fake engine. */
@OptIn(ExperimentalCoroutinesApi::class)
class SpliceSearchTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val engine = FakeTrackEngine()
    private val scope = TestScope(StandardTestDispatcher())
    private val work = StandardTestDispatcher(scope.testScheduler)
    private val audioControl = StandardTestDispatcher(scope.testScheduler)
    private val lines = mutableListOf<String>()
    private val search = SpliceSearch(engine, scope, work, audioControl, log = lines::add)
    private val threads = mutableListOf<ExecutorService>()

    private lateinit var first: MixPart
    private lateinit var second: MixPart

    @Before
    fun setUp() {
        engine.planSteps = 3
        first = part("$NAME 1", 9_000)
        second = part("$NAME 2", 11_000)
    }

    @After
    fun tearDown() {
        threads.forEach { it.shutdownNow() }
    }

    private fun part(name: String, tempo: Int): MixPart =
        MixPart(temporary.newFile("$name.wav"), 48_000, 480_000, emptyList(), 0, 0, tempo = tempo)

    private fun program(vararg parts: MixPart) = Program(parts.toList(), 48_000, 0, Long.MAX_VALUE)

    private fun pass(ms: Long) {
        scope.advanceTimeBy(ms)
        scope.runCurrent()
    }

    /** What the steps were of, in order. */
    private fun recordSteps(): MutableList<MixPart> {
        val steps = mutableListOf<MixPart>()
        engine.onPlanStep = { steps.add(it) }
        return steps
    }

    @Test
    fun itStartsAfterAThirdOfASecond() {
        search.follow(program(first))
        pass(299)
        assertTrue(engine.plannings.isEmpty())
        pass(1)
        assertEquals(listOf(first), engine.plannings)
    }

    @Test
    fun fiveChangesWithinAThirdOfASecondGiveOneSearch() {
        for (tempo in 9_000..9_004) {
            search.follow(program(first.copy(tempo = tempo)))
            pass(100)
        }
        pass(300)
        assertEquals(listOf(first.copy(tempo = 9_004)), engine.plannings)
    }

    @Test
    fun eachSoundAtATempoIsPlannedToItsEndInTheGivenOrderAndClosed() {
        val steps = recordSteps()
        val plain = part("plain", SAME_TEMPO)
        search.follow(program(second, plain, first))
        pass(300)
        assertEquals(listOf(second, first), engine.plannings)
        assertEquals(listOf(second, second, second, first, first, first), steps)
        assertEquals(2, engine.planCloses)
        assertTrue(lines.isEmpty())
    }

    @Test
    fun theSameProgramAgainDoesNothing() {
        search.follow(program(first))
        pass(200)
        search.follow(program(first))
        pass(100)
        assertEquals("the wait does not start again", 1, engine.plannings.size)
        search.follow(program(first))
        pass(1_000)
        assertEquals("nor is it searched again", 1, engine.plannings.size)
    }

    /** A plan depends on neither: a track that is moved or levelled is not opened again. */
    @Test
    fun aSoundMovedOrLevelledIsTheSameSearch() {
        search.follow(program(first))
        pass(300)
        search.follow(program(first.copy(startFrame = 480, levelDb = -6)))
        pass(300)
        assertEquals(1, engine.plannings.size)
    }

    @Test
    fun nothingAtATempoIsNoSearch() {
        search.follow(program(part("plain", SAME_TEMPO)))
        pass(1_000)
        search.follow(null)
        assertTrue(engine.plannings.isEmpty())
    }

    @Test
    fun givenUpBeforeItStartsItOpensNothing() {
        search.follow(program(first))
        pass(200)
        search.follow(null)
        pass(1_000)
        assertTrue(engine.plannings.isEmpty())
    }

    @Test
    fun givenUpItStopsAtTheEndOfItsStepClosesAndPlansNoMore() {
        val steps = mutableListOf<MixPart>()
        engine.onPlanStep = {
            steps.add(it)
            search.follow(null)
        }
        search.follow(program(first, second))
        pass(1_000)
        assertEquals(listOf(first), steps)
        assertEquals(listOf(first), engine.plannings)
        assertEquals(1, engine.planCloses)
        assertTrue("given up is not a failure", lines.isEmpty())
    }

    @Test
    fun givenUpItStartsAgainWhenTheWindowIsIdle() {
        search.follow(program(first))
        pass(300)
        search.follow(null)
        search.follow(program(first))
        pass(299)
        assertEquals(1, engine.plannings.size)
        pass(1)
        assertEquals(2, engine.plannings.size)
    }

    /** Another tempo, edit or autotune: what was planned is out of date. */
    @Test
    fun outOfDateItIsGivenUpAndTheNewOneStartsAThirdOfASecondLater() {
        val changed = first.copy(tempo = 9_500)
        val steps = mutableListOf<MixPart>()
        engine.onPlanStep = {
            steps.add(it)
            if (it == first) {
                search.follow(program(changed))
            }
        }
        search.follow(program(first))
        pass(300)
        assertEquals(listOf(first), steps)
        assertEquals(1, engine.planCloses)
        pass(300)
        assertEquals(listOf(first, changed, changed, changed), steps)
        assertEquals(2, engine.planCloses)
    }

    @Test
    fun anotherEditOrAutotuneIsOutOfDate() {
        search.follow(program(first))
        pass(300)
        search.follow(program(first.copy(edits = listOf(Edit(EditKind.FadeIn, FrameRange(0, 4_800))))))
        pass(300)
        search.follow(program(first.copy(tuning = Tuning(pitchMap(), emptyList()))))
        pass(300)
        assertEquals(3, engine.plannings.size)
    }

    // Failure

    private fun assertOneLine(pattern: String) {
        assertEquals(lines.toString(), 1, lines.size)
        assertTrue(lines.single(), Regex(pattern).matches(lines.single()))
        assertFalse(lines.single(), lines.single().contains(NAME))
    }

    @Test
    fun aStepThatFailsIsOneLineWithoutANameAndTheOthersArePlanned() {
        assertTrue(first.file.delete())
        val third = part("$NAME 3", 8_000)
        engine.unreadable.add(third.file)
        search.follow(program(first, second, third))
        pass(1_000)
        assertEquals(3, engine.planCloses)
        assertEquals(listOf(first, second, third), engine.plannings)
        assertOneLine("tracks: a tempo cannot be prepared")
    }

    @Test
    fun aPlanningThatIsRefusedIsOneLine() {
        // The fake refuses a tempo outside the limits, as the real one.
        search.follow(program(first.copy(tempo = 1_000), second))
        pass(1_000)
        assertEquals(listOf(second), engine.plannings)
        assertOneLine("tracks: a tempo cannot be prepared")
    }

    @Test
    fun whatIsThrownGivesItsClassNeverItsMessageAndThePlanningIsClosed() {
        for (failure in listOf(IllegalStateException(NAME), OutOfMemoryError(NAME))) {
            lines.clear()
            val closes = engine.planCloses
            engine.onPlanStep = { throw failure }
            search.follow(null)
            search.follow(program(first))
            pass(1_000)
            assertEquals(closes + 1, engine.planCloses)
            assertEquals(listOf("tracks: a tempo cannot be prepared (${failure.javaClass.simpleName})"), lines)
        }
    }

    // The file

    private fun thread(): ExecutorService = Executors.newSingleThreadExecutor().also { threads.add(it) }

    private fun await(latch: CountDownLatch) = assertTrue(latch.await(10, TimeUnit.SECONDS))

    /**
     * Real threads, no real wait: what is asked of audio-control after [SpliceSearch.release] comes once the file of a
     * search given up is closed, so that it can be replaced or deleted on Windows too.
     */
    @Test
    fun afterAReleaseAudioControlWaitsForTheStepUnderWayAndTheFileIsClosed() {
        val inStep = CountDownLatch(1)
        val mayEnd = CountDownLatch(1)
        engine.onPlanStep = {
            inStep.countDown()
            await(mayEnd)
        }
        var audioThread: Thread? = null
        val audio = thread().also { it.submit { audioThread = Thread.currentThread() }.get() }
        val search = SpliceSearch(
            engine, scope, thread().asCoroutineDispatcher(), audio.asCoroutineDispatcher(), log = lines::add,
        )
        search.follow(program(first, second))
        pass(300)
        await(inStep)

        search.follow(null)
        search.release()
        pass(0)
        var closes = -1
        val after = audio.submit { closes = engine.planCloses }
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (audioThread!!.state != Thread.State.BLOCKED && !after.isDone && System.nanoTime() < end) {
            Thread.yield()
        }
        assertFalse("it does not wait for the step", after.isDone)
        mayEnd.countDown()
        after.get(10, TimeUnit.SECONDS)
        assertEquals("closed before what comes next", 1, closes)
        assertEquals(listOf(first), engine.plannings)
    }

    @Test
    fun aReleaseAsksNothingOfAudioControlUnlessASoundMayBeHeld() {
        var asked = 0
        val counting = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                asked++
                block.run()
            }
        }
        val search = SpliceSearch(engine, scope, work, counting, log = lines::add)
        search.release()
        assertEquals(0, asked)
        search.follow(program(first))
        pass(300)
        search.follow(null)
        assertEquals("a give-up alone asks nothing: a take needs that thread", 0, asked)
        search.release()
        pass(0)
        search.release()
        pass(0)
        assertEquals(1, asked)
    }
}

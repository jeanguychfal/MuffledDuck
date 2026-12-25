package com.muffledduck.app.tracks

import com.muffledduck.app.fakes.FakePitchEngine
import com.muffledduck.app.fakes.pitchMap
import com.muffledduck.app.record.Recording
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val NAME = "my secret song"

/** The search on a test dispatcher, its outcomes posted to a queue. */
@OptIn(ExperimentalCoroutinesApi::class)
class NoteSearchTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val engine = FakePitchEngine()
    private val scope = TestScope(StandardTestDispatcher())
    private val posted = mutableListOf<() -> Unit>()
    private val lines = mutableListOf<String>()
    private val progress = mutableListOf<Int>()
    private val done = mutableListOf<PitchMap?>()
    private val search = NoteSearch(
        engine, scope, StandardTestDispatcher(scope.testScheduler), postToMain = { posted.add(it) }, log = lines::add,
    )

    private lateinit var track: Track

    @Before
    fun setUp() {
        val file = temporary.newFile("$NAME.wav")
        track = Track(1, Recording(NAME, file, 1, 10_000), 48_000, 480_000, 2_400, 1f)
    }

    private fun start() = search.start(track, onProgress = { progress.add(it) }, onDone = { done.add(it) })

    private fun work() = scope.runCurrent()

    private fun deliver() {
        while (posted.isNotEmpty()) {
            posted.removeAt(0).invoke()
        }
    }

    private fun run() {
        start()
        work()
        deliver()
    }

    private fun assertOneLine(pattern: String) {
        assertEquals(lines.toString(), 1, lines.size)
        assertTrue(lines.single(), Regex(pattern).matches(lines.single()))
    }

    @Test
    fun theMapComesAfterTheProgressAndTheSearchIsClosed() {
        val map = pitchMap(midis = listOf(60.0, 62.0), clearSeconds = 5.0)
        engine.maps[track.recording.file] = map
        run()
        assertEquals(listOf(25, 50, 75), progress)
        assertSame(map, done.single())
        assertEquals(1, engine.closes)
        assertOneLine("tracks: notes found in \\d+ ms, notes: 2, clear: 50%")
    }

    @Test
    fun progressIsOnlyGivenWhenThePercentageChanges() {
        engine.steps = 1000
        run()
        assertEquals((1..99).toList(), progress)
    }

    @Test
    fun aRecordingWithoutSoundHasAClarityOfZero() {
        engine.maps[track.recording.file] = pitchMap(midis = emptyList(), soundSeconds = 0.0)
        run()
        assertOneLine("tracks: notes found in \\d+ ms, notes: 0, clear: 0%")
    }

    @Test
    fun aFileThatIsRefusedGivesNullAndALineWithoutItsName() {
        assertTrue(track.recording.file.delete())
        run()
        assertEquals(listOf<PitchMap?>(null), done)
        assertOneLine("tracks: the notes cannot be searched")
    }

    @Test
    fun aSearchThatFailsGivesNullIsClosedAndLogged() {
        engine.failing.add(track.recording.file)
        run()
        assertEquals(listOf<PitchMap?>(null), done)
        assertEquals(1, engine.closes)
        assertOneLine("tracks: the notes cannot be searched")
    }

    /** As the native search with no memory left: the notes cannot be given. */
    @Test
    fun aResultThatThrowsIsAFailedSearchWithItsCauseInTheLog() {
        for (failure in listOf(IllegalStateException(NAME), OutOfMemoryError(NAME))) {
            val throwing = object : PitchEngine {
                override fun open(file: File, sampleRate: Int, recordedFrames: Long): PitchSearch? {
                    val search = engine.open(file, sampleRate, recordedFrames) ?: return null
                    return object : PitchSearch by search {
                        override fun result(): PitchMap = throw failure
                    }
                }
            }
            val failing = NoteSearch(
                throwing, scope, StandardTestDispatcher(scope.testScheduler),
                postToMain = { posted.add(it) }, log = lines::add,
            )
            done.clear()
            lines.clear()
            val closes = engine.closes

            failing.start(track, onProgress = {}, onDone = { done.add(it) })
            work()
            deliver()

            assertEquals(listOf<PitchMap?>(null), done)
            assertEquals(closes + 1, engine.closes)
            // The class of what was thrown, never its message.
            assertEquals(
                listOf("tracks: the notes cannot be searched (${failure.javaClass.simpleName})"), lines,
            )
        }
    }

    @Test
    fun aSearchGivenUpDuringAStepStopsThereAndCallsNothing() {
        engine.onStep = { taken ->
            if (taken == 1) {
                search.cancel()
            }
        }
        run()
        assertEquals(2, engine.stepsTaken)
        assertEquals(1, engine.closes)
        assertTrue(progress.isEmpty())
        assertTrue(done.isEmpty())
        assertOneLine("tracks: the search for notes is given up")
    }

    @Test
    fun anOutcomeAlreadyPostedIsIgnoredAfterACancel() {
        start()
        work()
        search.cancel()
        deliver()
        assertTrue(progress.isEmpty())
        assertTrue(done.isEmpty())
        assertOneLine("tracks: the search for notes is given up")
    }

    @Test
    fun anOutcomeOfASearchGivenUpThatArrivesDuringTheNextOneIsIgnored() {
        start()
        work()
        search.cancel()
        val old = posted.toList()
        posted.clear()
        val map = pitchMap()
        engine.maps[track.recording.file] = map
        start()
        old.forEach { it() }
        assertTrue(progress.isEmpty())
        assertTrue(done.isEmpty())
        work()
        deliver()
        assertSame(map, done.single())
    }

    @Test
    fun aSearchGivenUpBeforeItStartsOpensNothing() {
        start()
        search.cancel()
        work()
        assertTrue(engine.opens.isEmpty())
    }

    @Test
    fun aCancelWithNothingSearchedLogsNothing() {
        search.cancel()
        run()
        lines.clear()
        search.cancel()
        assertTrue(lines.isEmpty())
    }
}

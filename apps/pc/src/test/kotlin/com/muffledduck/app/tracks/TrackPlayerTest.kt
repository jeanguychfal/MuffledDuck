package com.muffledduck.app.tracks

import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.fakes.FakeFilePlayer
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeToneEngine
import com.muffledduck.app.fakes.FakeTrackEngine
import com.muffledduck.app.fakes.FakeTunerEngine
import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.record.PlaybackController
import com.muffledduck.app.record.Recording
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val RATE = 48_000
private const val SECOND = TICKS_PER_SECOND.toLong()

/** The sound of the window, alone: the preview, following the player and changes while it plays. */
@OptIn(ExperimentalCoroutinesApi::class)
class TrackPlayerTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val engine = FakeTrackEngine()
    private val player = FakeFilePlayer()
    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private val audio = AudioController(FakeTunerEngine(), FakeToneEngine(), scope, autoPoll = false)
    private val lines = mutableListOf<String>()

    /** What the listener was told. */
    private val told = mutableListOf<String>()
    private var position = -1L
    private var problem: TracksProblem? = null

    private lateinit var preview: File
    private lateinit var guitar: File
    private lateinit var sax: File
    private lateinit var playback: PlaybackController
    private lateinit var tracks: TrackPlayer

    private val listener = object : TrackPlayer.Listener {
        override fun onPosition(ticks: Long) {
            position = ticks
        }

        override fun onEnded() {
            told.add("ended")
        }

        override fun onStopped(problem: TracksProblem?) {
            told.add("stopped")
            this@TrackPlayerTest.problem = problem
        }

        override fun onTurnedDown(db: Int) {
            told.add("turned down $db")
        }
    }

    @Before
    fun setUp() {
        val folder = temporary.newFolder("recordings")
        preview = File(temporary.newFolder("cache"), "preview.wav")
        guitar = File(folder, "guitar.wav").apply { FakeRecorderEngine.writeWav(this, 10_000) }
        sax = File(folder, "sax solo.wav").apply { FakeRecorderEngine.writeWav(this, 10_000) }
        playback = PlaybackController(player, audio, scope, dispatcher) { it() }
        tracks = TrackPlayer(engine, preview, playback, scope, dispatcher, { it() }, lines::add, listener)
        player.durationMs = 20_000
        audio.setForeground(true)
    }

    private fun run() = scope.runCurrent()

    private fun pass(ms: Long) {
        scope.advanceTimeBy(ms)
        run()
    }

    private fun part(file: File, start: Long = 0, levelDb: Int = 0, edits: List<Edit> = emptyList()) =
        MixPart(file, RATE, 10L * RATE, edits, start * RATE, levelDb)

    /** The guitar, turned down, so that it has to be written; from [start] seconds. */
    private fun program(level: Int = -3, start: Long = 0) =
        Program(listOf(part(guitar, start, level)), RATE, start * RATE, Long.MAX_VALUE)

    private fun play(program: Program, from: Long = 0) {
        tracks.play(program, from)
        run()
    }

    private fun assertPlayingThePreview() {
        assertTrue(player.playing)
        assertEquals(preview, player.file)
    }

    @Test
    fun aTrackAloneAndUntouchedIsTheRecordingItselfAtOnce() {
        val alone = Program(listOf(part(guitar, start = 2)), RATE, 2L * RATE, Long.MAX_VALUE)
        play(alone, from = 5 * SECOND)
        assertEquals(guitar, player.file)
        assertTrue(player.playing)
        assertEquals("from the time of the mix", 3_000, player.positionMs)
        assertTrue(engine.writes.isEmpty())
        assertFalse(preview.exists())
        assertEquals(listOf("turned down 0"), told)
    }

    @Test
    fun anythingElseIsWrittenToThePreviewFirst() {
        val others = listOf(
            program(level = 1),
            Program(listOf(part(guitar, edits = listOf(Edit(EditKind.FadeIn, FrameRange(0, 4_800))))), RATE, 0, Long.MAX_VALUE),
            Program(listOf(part(guitar)), RATE, 0, 3L * RATE),
            Program(listOf(part(guitar), part(sax)), RATE, 0, Long.MAX_VALUE),
        )
        for (program in others) {
            play(program)
            assertPlayingThePreview()
            assertEquals(program, engine.writes.last().program)
            assertFalse(engine.writes.last().durable)
            tracks.pause()
        }
        assertEquals(others.size, engine.writes.size)
        assertEquals(others.size, engine.closes)
    }

    @Test
    fun aTrackAloneThatIsTunedIsWrittenToThePreview() {
        val note = FoundNote(0, 1, 60.4, false)
        val map = PitchMap(RATE, 10L * RATE, doubleArrayOf(0.0), floatArrayOf(60.4f), listOf(note), 1.0, 1.0)
        val tuned = part(guitar).copy(tuning = Tuning(map, listOf(NoteMove(-0.4f, 0f))))
        val program = Program(listOf(tuned), RATE, 0, Long.MAX_VALUE)
        play(program)
        assertPlayingThePreview()
        assertEquals(program, engine.writes.single().program)
    }

    @Test
    fun thePreviewStartsAtTheRangeAndTheTimeIsThatOfTheMix() {
        engine.turnedDownDb = 3.2f
        play(program(start = 4), from = 6 * SECOND)
        assertEquals(2_000, player.positionMs)
        assertEquals(listOf("turned down 4"), told)
        player.positionMs = 2_500
        pass(33)
        assertEquals(6 * SECOND + SECOND / 2, position)
    }

    @Test
    fun whatIsHeardNowIsAskedOfThePlayerAndNothingWhileAChangeIsOnItsWay() {
        assertNull(tracks.heardNow())
        play(program(start = 4), from = 6 * SECOND)
        player.positionMs = 2_500
        assertEquals(6 * SECOND + SECOND / 2, tracks.heardNow())
        tracks.changeTo(program(level = -6, start = 4))
        assertNull("the sound still heard is that of before", tracks.heardNow())
        pass(300)
        assertTrue(tracks.heardNow() != null)
        tracks.pause()
        assertNull(tracks.heardNow())
    }

    @Test
    fun nothingIsHeardWhileTheFileIsStillBeingOpened() {
        // The recording itself: nothing is written, and the player is asked at once to open it.
        tracks.play(Program(listOf(part(guitar)), RATE, 0, Long.MAX_VALUE), 6 * SECOND)
        assertNull(tracks.heardNow())
        run()
        assertEquals(6 * SECOND, tracks.heardNow())
    }

    @Test
    fun aTimeOutsideTheRangeStartsAtItsStart() {
        play(program(start = 4), from = SECOND)
        assertEquals(0, player.positionMs)
        assertEquals(4 * SECOND, position)
        tracks.pause()
        play(program(start = 4), from = 14 * SECOND)
        assertEquals(0, player.positionMs)
    }

    @Test
    fun theSamePreviewIsNotWrittenTwiceUnlessAFileHasAnotherSize() {
        play(program())
        tracks.pause()
        play(program())
        assertPlayingThePreview()
        assertEquals(1, engine.writes.size)
        tracks.pause()
        FakeRecorderEngine.writeWav(guitar, 100_000)
        play(program())
        assertEquals(2, engine.writes.size)
        tracks.pause()
        preview.delete()
        play(program())
        assertEquals(3, engine.writes.size)
        tracks.pause()
        play(program(level = -4))
        assertEquals(4, engine.writes.size)
    }

    @Test
    fun theLineIsUpdatedAbout30TimesASecondAndAPauseReportsWhereItStopped() {
        play(program())
        player.positionMs = 1_000
        pass(33)
        assertEquals(SECOND, position)
        player.positionMs = 1_500
        tracks.pause()
        assertFalse(player.playing)
        assertEquals(SECOND * 3 / 2, position)
    }

    @Test
    fun theEndAndAPauseOfTheSystemAreToldApart() {
        play(program())
        player.finish()
        run()
        assertEquals("ended", told.last())
        play(program())
        player.positionMs = 2_000
        player.stopByItself()
        run()
        assertEquals("stopped", told.last())
        assertNull(problem)
        assertEquals(2 * SECOND, position)
    }

    @Test
    fun aPlayerThatRefusesOrAFileThatCannotBeWrittenSaysSo() {
        player.focusGranted = false
        play(program())
        assertEquals(TracksProblem.CannotPlay, problem)
        player.focusGranted = true
        engine.writeSucceeds = false
        play(program(level = -4))
        assertEquals(TracksProblem.CannotPlay, problem)
        assertFalse(preview.exists())
        engine.writeSucceeds = true
        engine.canWrite = false
        play(program(level = -5))
        assertEquals(TracksProblem.CannotPlay, problem)
        assertEquals(List(3) { "tracks: cannot be played" }, lines)
    }

    @Test
    fun withoutAFileForThePreviewOnlyARecordingItselfPlays() {
        val none = TrackPlayer(engine, null, playback, scope, dispatcher, { it() }, lines::add, listener)
        none.play(program(), 0)
        run()
        assertEquals(TracksProblem.CannotPlay, problem)
        none.play(program(level = 0), 0)
        run()
        assertTrue(player.playing)
    }

    @Test
    fun aSoundThatIsGoneIsNamed() {
        sax.delete()
        play(Program(listOf(part(guitar), part(sax)), RATE, 0, Long.MAX_VALUE))
        assertEquals(TracksProblem.SoundGone("sax solo"), problem)
        assertFalse(preview.exists())
        assertEquals(listOf("tracks: a sound cannot be read"), lines)
        play(Program(listOf(part(sax)), RATE, 0, Long.MAX_VALUE))
        player.stopByItself(failed = true)
        run()
        assertEquals("the recording itself too", TracksProblem.SoundGone("sax solo"), problem)
    }

    @Test
    fun aPauseDuringThePreparationGivesItUpBetweenTwoSteps() {
        engine.steps = 10
        engine.onStep = { taken ->
            if (taken == 2) {
                tracks.pause()
            }
        }
        play(program())
        assertEquals(3, engine.stepsTaken)
        assertEquals(1, engine.closes)
        assertFalse(preview.exists())
        assertNull(player.file)
        assertTrue(told.isEmpty())
    }

    @Test
    fun aChangeIsHeardFromTheSameTimeAfter300Ms() {
        play(program())
        player.positionMs = 2_000
        tracks.changeTo(program(level = -6))
        pass(299)
        assertPlayingThePreview()
        assertEquals(1, engine.writes.size)
        player.positionMs = 2_300
        pass(1)
        assertEquals(2, engine.writes.size)
        assertPlayingThePreview()
        assertEquals(2_300, player.positionMs)
    }

    @Test
    fun changesCloseTogetherRestartOnceAndOneThatIsNotHeardNever() {
        play(program())
        tracks.changeTo(program())
        pass(1_000)
        assertEquals(1, engine.writes.size)
        for (level in 1..5) {
            tracks.changeTo(program(level))
            pass(200)
            tracks.changeTo(program(level))
        }
        assertEquals(1, engine.writes.size)
        pass(100)
        assertEquals(2, engine.writes.size)
        assertEquals(5, engine.writes.last().program.parts.single().levelDb)
    }

    @Test
    fun aSoundPlayedInPlaceOfAnotherSilencesItAtOnce() {
        play(program(level = 0))
        assertTrue(player.playing)
        var soundingWhileWritten = true
        engine.onStep = { soundingWhileWritten = player.playing }
        play(program())
        assertFalse(soundingWhileWritten)
        assertPlayingThePreview()
    }

    @Test
    fun aRecordingPlayedItselfGivesUpThePreparationUnderWayHoweverThatWouldHaveEnded() {
        val alone = program(level = 0)
        val endings = listOf<Pair<Program, () -> Unit>>(
            program() to {},
            program(level = -4) to { engine.writeSucceeds = false },
            Program(listOf(part(guitar), part(sax)), RATE, 0, Long.MAX_VALUE) to { sax.delete() },
        )
        for ((prepared, ending) in endings) {
            ending()
            told.clear()
            problem = null
            tracks.play(prepared, 0)
            tracks.play(alone, 2 * SECOND)
            run()
            assertEquals(guitar, player.file)
            assertTrue(player.playing)
            assertNull(problem)
            assertEquals(listOf("turned down 0"), told)
            tracks.pause()
        }
        assertFalse(preview.exists())
    }

    @Test
    fun aTimeOutsideThePreviewSetBeforeARestartIsWhereItStarts() {
        engine.formats[sax] = FakeTrackEngine.Format(RATE, 20L * RATE)
        for (at in listOf(SECOND, 16 * SECOND)) {
            // What the player says of the 10 s still heard.
            player.durationMs = 10_000
            play(program(start = 4), from = 5 * SECOND)
            // The same sound, with the sax from 0 to 20 s: it reaches further on both sides.
            val wider = Program(
                listOf(part(guitar, start = 4, levelDb = -3), MixPart(sax, RATE, 20L * RATE, emptyList(), 0, 0)),
                RATE, 0, Long.MAX_VALUE,
            )
            tracks.changeTo(wider)
            tracks.seekTo(at)
            // Of the preview that is written next.
            player.durationMs = 20_000
            pass(100)
            player.finish()
            run()
            pass(200)
            assertPlayingThePreview()
            assertEquals(at / TICKS_PER_SECOND * 1_000, player.positionMs)
            assertFalse("ended" in told)
            tracks.pause()
            assertEquals(at, position)
        }
    }

    @Test
    fun aRestartOutsideTheNewRangeStartsAtItsStart() {
        play(program())
        player.positionMs = 1_000
        tracks.changeTo(program(start = 5))
        pass(300)
        assertEquals(5 * SECOND, position)
        assertEquals(0, player.positionMs)
    }

    @Test
    fun seekSetsThePlayerAndATimeSetDuringThePreparationIsHeard() {
        tracks.play(program(), 0)
        tracks.seekTo(4 * SECOND)
        run()
        assertEquals(4_000, player.positionMs)
        tracks.seekTo(6 * SECOND)
        assertEquals(6_000, player.positionMs)
        tracks.pause()
        val seeks = player.seeks
        tracks.seekTo(SECOND)
        assertEquals(seeks, player.seeks)
    }

    @Test
    fun whatTheListPlaysIsNeitherFollowedNorClosed() {
        play(program())
        player.positionMs = 2_000
        pass(33)
        playback.play(Recording("sax solo", sax, 1, 10_000))
        run()
        assertEquals("stopped", told.last())
        assertNull(problem)
        assertEquals(2 * SECOND, position)
        val closes = player.closes
        tracks.pause()
        tracks.seekTo(SECOND)
        tracks.close()
        assertTrue(player.playing)
        assertEquals(sax, player.file)
        assertEquals(closes, player.closes)
    }

    @Test
    fun closingClosesWhatTheWindowPlaysAndTheRecordingItselfPlayedByTheListStays() {
        play(program())
        tracks.close()
        assertNull(player.file)

        play(program(level = 0))
        tracks.pause()
        playback.play(Recording("guitar", guitar, 1, 10_000))
        run()
        tracks.close()
        assertEquals(guitar, player.file)
        assertTrue(player.playing)
    }

    @Test
    fun deletingThePreviewForgetsIt() {
        play(program())
        tracks.close()
        tracks.deletePreview()
        assertFalse(preview.exists())
        play(program())
        assertEquals(2, engine.writes.size)
    }

    /** A copy of [file] in another folder, under another name. */
    private fun copyOf(file: File, name: String): Recording {
        val copy = file.copyTo(File(temporary.newFolder(), "$name.wav"))
        return Recording(name, copy, copy.length(), 10_000)
    }

    @Test
    fun afterASavePlayNeitherReadsNorWritesWithThePreviewReady() {
        play(Program(listOf(part(guitar, levelDb = -3), part(sax)), RATE, 0, Long.MAX_VALUE))
        tracks.pause()
        val newGuitar = copyOf(guitar, "guitar (2)")
        val newSax = copyOf(sax, "sax")
        tracks.moved(mapOf(guitar to newGuitar, sax to newSax))
        run()
        guitar.delete()
        sax.delete()
        val moved = listOf(
            part(newGuitar.file, levelDb = -3).copy(name = "guitar (2)"),
            part(newSax.file).copy(name = "sax"),
        )
        play(Program(moved, RATE, 0, Long.MAX_VALUE))
        assertPlayingThePreview()
        assertEquals(1, engine.writes.size)
        assertTrue(engine.reads.isEmpty())
    }

    @Test
    fun movedRightAfterAPauseThePreparationThatEndedStillCounts() {
        val moved = copyOf(guitar, "guitar")
        play(program())
        tracks.pause()
        // Posted, not run yet: the next play comes after it on the same thread.
        tracks.moved(mapOf(guitar to moved))
        play(Program(listOf(part(moved.file, levelDb = -3).copy(name = "guitar")), RATE, 0, Long.MAX_VALUE))
        assertEquals(1, engine.writes.size)
    }

    @Test
    fun movedGivesUpTheRecordingThatThePlayerHeld() {
        play(program(level = 0))
        tracks.pause()
        val moved = copyOf(guitar, "guitar")
        tracks.moved(mapOf(guitar to moved))
        run()
        assertNull("the recording is free", player.file)
        play(Program(listOf(part(moved.file)), RATE, 0, Long.MAX_VALUE))
        assertEquals(moved.file, player.file)
    }

    @Test
    fun movedLeavesWhatTheListPlays() {
        play(program(level = 0))
        tracks.pause()
        playback.play(Recording("guitar", guitar, 1, 10_000))
        run()
        tracks.moved(mapOf(guitar to copyOf(guitar, "guitar")))
        run()
        assertEquals(guitar, player.file)
        assertTrue(player.playing)
    }

    @Test
    fun nothingPlaysAfterMoved() {
        play(program())
        tracks.moved(mapOf(guitar to copyOf(guitar, "guitar")))
        run()
        assertFalse(player.playing)
        tracks.changeTo(program(level = -6))
        pass(1_000)
        assertEquals(1, engine.writes.size)
    }

    @Test
    fun aTrackAloneAtATempoIsWrittenAndNotPlayedItself() {
        val program = Program(listOf(part(guitar).copy(tempo = 12_500)), RATE, 0, Long.MAX_VALUE)
        play(program)
        assertEquals(1, engine.writes.size)
        assertEquals(preview, playback.state.value.recording?.file)
        // 10 s at 125% are 8 s.
        assertEquals(8_000L, playback.state.value.recording?.durationMs)
    }

    @Test
    fun aTrackAloneAtATempoOf1IsPlayedItself() {
        play(Program(listOf(part(guitar).copy(tempo = SAME_TEMPO)), RATE, 0, Long.MAX_VALUE))
        assertTrue(engine.writes.isEmpty())
        assertEquals(guitar, playback.state.value.recording?.file)
    }

    @Test
    fun anotherTempoWhilePlayingIsHeardAfterAShortSilence() {
        play(program())
        tracks.changeTo(Program(listOf(part(guitar, levelDb = -3).copy(tempo = 8_000)), RATE, 0, Long.MAX_VALUE))
        pass(300)
        assertEquals(2, engine.writes.size)
        assertEquals(12_500L, playback.state.value.recording?.durationMs)
    }
}

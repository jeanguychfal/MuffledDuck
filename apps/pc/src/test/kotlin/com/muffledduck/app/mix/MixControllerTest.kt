package com.muffledduck.app.mix

import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.createRecordController
import com.muffledduck.app.fakes.FakeCallMonitor
import com.muffledduck.app.fakes.FakeEditEngine
import com.muffledduck.app.fakes.FakeFilePlayer
import com.muffledduck.app.fakes.FakeMixEngine
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.fakes.FakeToneEngine
import com.muffledduck.app.fakes.FakeTunerEngine
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.record.Recording
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val FIRST = "guitar_E2"
private const val SECOND = "sax solo"
private const val SPEAKER_WAIT_MS = 300L

/**
 * The mix with fakes (ADR 0011). The audio-control thread is a test dispatcher: what is asked of it happens at [run].
 * Every recording is 10 s at 48 kHz.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MixControllerTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val editing = FakeEditEngine()
    private val mixing = FakeMixEngine()
    private val player = FakeFilePlayer()
    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private val audio = AudioController(FakeTunerEngine(), FakeToneEngine(), scope, autoPoll = false)
    private val lines = mutableListOf<String>()

    /** Outcomes posted to the main thread wait here while [holdPosts] is set. */
    private val posted = mutableListOf<() -> Unit>()
    private var holdPosts = false

    private lateinit var folder: File
    private lateinit var preview: File
    private lateinit var record: RecordController
    private lateinit var mixer: MixController
    private lateinit var first: Recording
    private lateinit var second: Recording

    private val state: MixState get() = mixer.state.value
    private val position: Long get() = mixer.positionMs.value

    @Before
    fun setUp() {
        folder = temporary.newFolder("recordings")
        preview = File(temporary.newFolder("cache"), "preview.wav")
        for ((name, ageSeconds) in listOf(FIRST to 0, SECOND to 100)) {
            val file = File(folder, "$name.wav")
            FakeRecorderEngine.writeWav(file, 10_000)
            assertTrue(file.setLastModified(1_700_000_000_000L - ageSeconds * 1000L))
        }
        record = createRecordController(
            audio, FakeRecorderEngine(), folder, FakeCallMonitor(), player, FakeRecordingSharer(), scope, dispatcher,
            postToMain = { work -> if (holdPosts) posted.add(work) else work() }, log = lines::add,
            editEngine = editing, previewFile = preview, mixEngine = mixing,
        )
        mixer = record.mixer
        player.durationMs = 10_000
        audio.setForeground(true)
        record.start()
        run()
        first = recording(FIRST)
        second = recording(SECOND)
        lines.clear()
    }

    private val mixFile: File get() = preview.resolveSibling("mix.wav")

    private fun run() = scope.runCurrent()

    private fun pass(ms: Long) {
        scope.advanceTimeBy(ms)
        run()
    }

    private fun recording(name: String): Recording = record.recordings.value!!.single { it.name == name }

    private fun names(): List<String> = record.recordings.value!!.map { it.name }

    private fun add(recording: Recording = first): Int {
        mixer.add(recording)
        run()
        return state.sounds.last().id
    }

    private fun play() {
        mixer.play()
        run()
    }

    private fun save() {
        mixer.save()
        run()
    }

    private fun assertPlayingTheMix() {
        assertTrue(state.playing)
        assertTrue(player.playing)
        assertEquals(mixFile, player.file)
    }

    @Test
    fun theStartDeletesTheMixLeftByTheLastRun() {
        mixFile.writeText("old")
        record.start()
        run()
        assertFalse(mixFile.exists())
    }

    // show, back, choose

    @Test
    fun anEmptyMixOpensOnTheList() {
        assertFalse(mixer.shown.value)
        mixer.show()
        assertTrue(mixer.shown.value)
        assertTrue(state.choosing)
        mixer.back()
        assertFalse(mixer.shown.value)
    }

    @Test
    fun backFromTheListGoesToTheMixAndTheMixStays() {
        mixer.show()
        add()
        assertFalse(state.choosing)
        mixer.choose()
        assertTrue(state.choosing)
        mixer.back()
        assertFalse(state.choosing)
        assertTrue(mixer.shown.value)
        play()
        player.positionMs = 2000
        mixer.back()
        assertFalse(mixer.shown.value)
        assertFalse(state.playing)
        assertFalse(player.playing)
        assertEquals(2000, position)
        assertEquals(1, state.sounds.size)
        mixer.show()
        assertFalse(state.choosing)
    }

    @Test
    fun chooseAndAddDoNothingWithFourSounds() {
        repeat(MAX_MIX_SOUNDS) { add() }
        assertFalse(state.canAdd)
        val opened = editing.opened.size
        mixer.choose()
        mixer.add(second)
        run()
        assertFalse(state.choosing)
        assertFalse(state.adding)
        assertEquals(4, state.sounds.size)
        assertEquals(opened, editing.opened.size)
    }

    // add

    @Test
    fun anAddedSoundIsTheLastLaneAtZeroAndChosen() {
        mixer.show()
        mixer.add(first)
        assertTrue(state.adding)
        assertFalse(state.ready)
        run()
        assertFalse(state.adding)
        assertFalse(state.choosing)
        val sound = state.sounds.single()
        assertEquals(first, sound.recording)
        assertEquals(48_000, sound.sampleRate)
        assertEquals(480_000, sound.numFrames)
        assertEquals(2f, sound.scale, 0f)
        assertArrayEquals(FloatArray(7500) { 0.5f }, sound.peaks, 0f)
        assertEquals(listOf(0, 0), listOf(sound.startCs.toInt(), sound.levelDb))
        assertFalse(sound.muted)
        assertEquals(sound.id, state.selectedId)
        assertEquals(1, editing.closes)
        assertEquals(setOf(first.file), mixer.used.value)
        assertTrue(state.canSave)
        assertEquals(10_000, state.lengthMs)

        val again = add(first)
        assertEquals(2, state.sounds.size)
        assertEquals(again, state.selectedId)
        assertTrue(again != sound.id)
        add(second)
        assertEquals(setOf(first.file, second.file), mixer.used.value)
    }

    @Test
    fun aRecordingThatCannotBeReadIsNotAdded() {
        mixer.show()
        editing.canOpen = false
        mixer.add(first)
        run()
        assertEquals(first, state.cannotAdd)
        assertTrue(state.choosing)
        assertTrue(state.sounds.isEmpty())
        assertFalse(state.unsaved)
        assertEquals(listOf("mix: a recording cannot be added"), lines)
        mixer.back()
        assertNull(state.cannotAdd)

        editing.canOpen = true
        editing.canRead = false
        mixer.show()
        mixer.add(first)
        run()
        assertEquals(first, state.cannotAdd)
        assertEquals("closed all the same", 1, editing.closes)
        mixer.show()
        assertNull(state.cannotAdd)
        mixer.add(first)
        run()
        editing.canRead = true
        mixer.add(first)
        assertNull(state.cannotAdd)
    }

    @Test
    fun aRecordingBeingAddedKeepsItsFile() {
        mixer.add(second)
        assertEquals(setOf(second.file), mixer.used.value)
        record.delete(second)
        record.rename(second, "other")
        run()
        assertTrue(second.file.exists())
        assertEquals(second, state.sounds.single().recording)
        assertEquals(setOf(second.file), mixer.used.value)
    }

    @Test
    fun aRecordingThatCouldNotBeAddedCanBeDeletedUnlessItIsInTheMixAlready() {
        add(first)
        editing.canOpen = false
        mixer.add(second)
        run()
        assertEquals(setOf(first.file), mixer.used.value)
        mixer.add(first)
        run()
        assertEquals(setOf(first.file), mixer.used.value)
        record.delete(first)
        record.delete(second)
        run()
        assertTrue(first.file.exists())
        assertFalse(second.file.exists())
    }

    // remove, select

    @Test
    fun removingChoosesTheLaneBeforeOrTheFirst() {
        val a = add()
        val b = add()
        val c = add(second)
        mixer.remove(c)
        assertEquals(b, state.selectedId)
        assertEquals(setOf(first.file), mixer.used.value)
        mixer.remove(a)
        assertEquals(b, state.selectedId)
        mixer.remove(99)
        assertEquals(1, state.sounds.size)
        assertFalse(state.choosing)
    }

    @Test
    fun removingTheLastSoundShowsTheListAndDeletesTheMixFile() {
        val id = add()
        play()
        player.positionMs = 4000
        pass(33)
        mixer.remove(id)
        assertFalse(state.playing)
        run()
        assertTrue(state.sounds.isEmpty())
        assertNull(state.selectedId)
        assertTrue(state.choosing)
        assertEquals(0, position)
        assertNull(player.file)
        assertFalse(mixFile.exists())
        assertTrue(mixer.used.value.isEmpty())
        assertFalse(state.canPlay)
        assertFalse(state.canSave)
    }

    @Test
    fun selectingIsNotAChange() {
        val a = add()
        add(second)
        save()
        mixer.select(a)
        mixer.select(99)
        assertEquals(a, state.selectedId)
        assertFalse(state.unsaved)
        assertEquals("Mix", state.savedAs)
    }

    // moveTo, nudge, setLevel, setMuted

    @Test
    fun startsAndLevelsStayWithinTheirLimits() {
        val id = add()
        mixer.moveTo(id, -10)
        assertEquals(0, state.sounds[0].startCs)
        mixer.moveTo(id, 1235)
        mixer.nudge(id, 1)
        assertEquals(1236, state.sounds[0].startCs)
        mixer.nudge(id, -100)
        assertEquals(1136, state.sounds[0].startCs)
        mixer.moveTo(id, 1_000_000)
        assertEquals(185_000, state.sounds[0].startCs)
        mixer.nudge(id, 1)
        assertEquals(185_000, state.sounds[0].startCs)
        mixer.setLevel(id, -100)
        assertEquals(-30, state.sounds[0].levelDb)
        mixer.setLevel(id, 100)
        assertEquals(12, state.sounds[0].levelDb)
    }

    @Test
    fun aValueThatDoesNotDifferIsNotAChange() {
        val id = add()
        save()
        mixer.moveTo(id, 0)
        mixer.nudge(id, -1)
        mixer.setLevel(id, 0)
        mixer.setMuted(id, false)
        mixer.moveTo(99, 100)
        assertFalse(state.unsaved)
        assertEquals("Mix", state.savedAs)
    }

    @Test
    fun everyChangeAllowsSavingAgain() {
        val id = add()
        mixing.turnedDownDb = 3.2f
        val changes = listOf<() -> Unit>(
            { mixer.moveTo(id, 100) }, { mixer.nudge(id, 1) }, { mixer.setLevel(id, -1) },
            { mixer.setMuted(id, true); mixer.setMuted(id, false) }, { add(second) },
            { mixer.remove(state.sounds.last().id) },
        )
        for (change in changes) {
            save()
            assertFalse(state.canSave)
            assertNotNull(state.savedAs)
            assertEquals(4, state.turnedDownDb)
            change()
            assertTrue(state.canSave)
            assertNull(state.savedAs)
            assertEquals(0, state.turnedDownDb)
        }
    }

    @Test
    fun aChangeClearsTheProblem() {
        val id = add()
        mixing.writeSucceeds = false
        play()
        assertEquals(MixProblem.CannotPlay, state.problem)
        mixer.setLevel(id, -1)
        assertNull(state.problem)
    }

    @Test
    fun aPositionPastTheNewEndGoesBackToZero() {
        val a = add()
        mixer.moveTo(a, 500)
        mixer.seekTo(14_000)
        mixer.moveTo(a, 400)
        assertEquals(14_000, position)
        mixer.moveTo(a, 300)
        assertEquals(0, position)
    }

    @Test
    fun withAllMutedThereIsNothingToPlayOrSave() {
        val id = add()
        play()
        player.positionMs = 3000
        mixer.setMuted(id, true)
        assertFalse(state.playing)
        assertFalse(player.playing)
        assertEquals(0, position)
        assertEquals(0, state.lengthMs)
        assertFalse(state.canPlay)
        assertFalse(state.canSave)
        val writes = mixing.opens.size
        play()
        save()
        pass(1000)
        assertFalse(state.playing)
        assertEquals(writes, mixing.opens.size)
    }

    // play, pause, seek, the end

    @Test
    fun playShowsThePauseAtOnceThenPlaysWhatWasWritten() {
        add()
        val id = add(second)
        add()
        mixer.moveTo(id, 150)
        mixer.setLevel(id, -6)
        mixer.setMuted(state.sounds[2].id, true)
        mixer.seekTo(2000)
        mixer.play()
        assertTrue(state.playing)
        assertFalse(player.playing)
        run()
        assertPlayingTheMix()
        assertEquals(2000, player.positionMs)
        val open = mixing.opens.single()
        assertEquals(48_000, open.sampleRate)
        assertEquals(mixFile, open.target)
        assertFalse(open.durable)
        assertEquals(listOf(first.file, second.file), open.parts.map { it.file })
        assertEquals(listOf(0L, 72_000L), open.parts.map { it.startFrame })
        assertEquals(listOf(0, -6), open.parts.map { it.levelDb })
        assertEquals(listOf(48_000, 48_000), open.parts.map { it.sampleRate })
        assertEquals(listOf(480_000L, 480_000L), open.parts.map { it.numFrames })
        assertEquals(1, mixing.closes)
        play()
        assertEquals("playing already", 1, mixing.opens.size)
    }

    @Test
    fun theMixHasTheHighestRateMutedSoundsIncluded() {
        editing.sampleRate = 44_100
        editing.numFrames = 441_000
        val low = add()
        editing.sampleRate = 48_000
        val high = add(second)
        mixer.setMuted(high, true)
        mixer.moveTo(low, 100)
        play()
        val open = mixing.opens.single()
        assertEquals(48_000, open.sampleRate)
        assertEquals(44_100, open.parts.single().sampleRate)
        assertEquals(48_000, open.parts.single().startFrame)
    }

    @Test
    fun theLineFollowsThePlayer() {
        add()
        play()
        player.positionMs = 1234
        pass(33)
        assertEquals(1234, position)
    }

    @Test
    fun theSoundAlreadyWrittenIsNotWrittenAgain() {
        add()
        mixing.turnedDownDb = 2f
        play()
        player.positionMs = 3000
        mixer.pause()
        assertEquals(3000, position)
        play()
        assertPlayingTheMix()
        assertEquals(3000, player.positionMs)
        assertEquals(1, mixing.opens.size)
        assertEquals(2, state.turnedDownDb)
    }

    @Test
    fun itIsWrittenAgainIfItOrOneOfItsFilesChanged() {
        add()
        play()
        mixer.pause()
        mixFile.delete()
        play()
        assertEquals(2, mixing.opens.size)
        mixer.pause()
        FakeRecorderEngine.writeWav(first.file, 100_000)
        play()
        assertEquals(3, mixing.opens.size)
        assertPlayingTheMix()
    }

    @Test
    fun pauseWhilePreparingGivesItUpAndKeepsThePosition() {
        add()
        mixer.seekTo(5000)
        mixer.play()
        mixer.pause()
        run()
        assertFalse(state.playing)
        assertNull(player.file)
        assertEquals(5000, position)
        assertEquals(0, mixing.stepsTaken)
    }

    @Test
    fun aPreparationStopsBetweenTwoStepsAndLeavesNoFile() {
        add()
        mixing.steps = 10
        mixing.onStep = { taken ->
            if (taken == 2) {
                mixer.pause()
            }
        }
        play()
        assertEquals(3, mixing.stepsTaken)
        assertEquals(1, mixing.closes)
        assertFalse(mixFile.exists())
        assertFalse(state.playing)
        assertNull(player.file)
    }

    @Test
    fun aPreparationThatEndsTooLateIsNotPlayed() {
        add()
        holdPosts = true
        play()
        mixer.pause()
        holdPosts = false
        posted.forEach { it() }
        run()
        assertFalse(state.playing)
        assertNull(player.file)
    }

    @Test
    fun seekSetsThePositionAndThatOfThePlayerIfTheMixPlays() {
        add()
        mixer.seekTo(20_000)
        assertEquals(10_000, position)
        mixer.seekTo(-1)
        assertEquals(0, position)
        play()
        mixer.seekTo(6000)
        assertEquals(6000, player.positionMs)
        mixer.pause()
        val seeks = player.seeks
        mixer.seekTo(1000)
        assertEquals(seeks, player.seeks)
        assertEquals(1000, position)
    }

    @Test
    fun atTheEndTheMixIsPausedAtZero() {
        add()
        play()
        player.finish()
        run()
        assertFalse(state.playing)
        assertEquals(0, position)
        assertNull(state.problem)
    }

    @Test
    fun aPauseOfTheSystemPausesTheMixWhereItWas() {
        add()
        play()
        player.positionMs = 2500
        player.stopByItself()
        run()
        assertFalse(state.playing)
        assertEquals(2500, position)
    }

    @Test
    fun aPlayerThatRefusesOrFailsSaysSo() {
        add()
        player.focusGranted = false
        play()
        assertFalse(state.playing)
        assertEquals(MixProblem.CannotPlay, state.problem)
        assertEquals(listOf("mix: cannot be played"), lines)
        player.focusGranted = true
        play()
        assertNull(state.problem)
        assertPlayingTheMix()
        player.stopByItself(failed = true)
        run()
        assertFalse(state.playing)
        assertEquals(MixProblem.CannotPlay, state.problem)
    }

    @Test
    fun aMixThatCannotBeWrittenIsNotPlayedAndItsFileIsDeleted() {
        add()
        mixing.writeSucceeds = false
        play()
        assertEquals(MixProblem.CannotPlay, state.problem)
        assertFalse(state.playing)
        assertFalse(mixFile.exists())
        assertEquals(1, mixing.closes)
        mixing.writeSucceeds = true
        mixing.canOpen = false
        play()
        assertEquals(MixProblem.CannotPlay, state.problem)
        assertEquals(List(2) { "mix: cannot be played" }, lines)
    }

    @Test
    fun aFileThatIsGoneIsNamedAndOnceRemovedBothWork() {
        add()
        val gone = add(second)
        play()
        mixer.pause()
        assertTrue(second.file.delete())
        play()
        assertEquals(MixProblem.SoundGone(SECOND), state.problem)
        assertFalse(state.playing)
        assertFalse(mixFile.exists())
        save()
        assertEquals(MixProblem.SoundGone(SECOND), state.problem)
        assertEquals(listOf(FIRST, SECOND), names())
        assertTrue(folder.list()!!.none { it.endsWith(".saving") })
        assertTrue(lines.contains("mix: a sound cannot be read"))
        assertTrue("no name in the log", lines.none { it.contains(SECOND) || it.contains(folder.path) })
        mixer.remove(gone)
        play()
        assertPlayingTheMix()
        save()
        assertEquals("Mix", state.savedAs)
    }

    @Test
    fun aMutedSoundThatIsGoneIsNotRead() {
        add()
        mixer.setMuted(add(second), true)
        assertTrue(second.file.delete())
        play()
        assertNull(state.problem)
        assertPlayingTheMix()
    }

    // Another file in the player

    @Test
    fun whatAnotherPlaysIsNeitherFollowedNorClosed() {
        add()
        play()
        player.positionMs = 2000
        pass(33)
        record.playback.play(second)
        run()
        assertFalse(state.playing)
        assertEquals(2000, position)
        val closes = player.closes
        mixer.pause()
        mixer.seekTo(1000)
        mixer.back()
        assertTrue(player.playing)
        assertEquals(second.file, player.file)
        assertEquals(closes, player.closes)
        play()
        assertPlayingTheMix()
        assertEquals(1000, player.positionMs)
    }

    @Test
    fun aSaveLeavesWhatAnotherPlays() {
        add()
        record.playback.play(second)
        run()
        save()
        assertTrue(player.playing)
        assertEquals(second.file, player.file)
    }

    // Changes while playing

    @Test
    fun aChangeWhilePlayingIsHeardFromTheSamePositionAfter300Ms() {
        val id = add()
        play()
        player.positionMs = 2000
        mixer.setLevel(id, -3)
        pass(SPEAKER_WAIT_MS - 1)
        assertPlayingTheMix()
        assertEquals("the old sound goes on", 1, mixing.opens.size)
        player.positionMs = 2300
        pass(1)
        assertEquals(2, mixing.opens.size)
        assertEquals(-3, mixing.opens.last().parts.single().levelDb)
        assertPlayingTheMix()
        assertEquals(2300, player.positionMs)
    }

    @Test
    fun fiveChangesCloseTogetherRestartOnce() {
        val id = add()
        play()
        repeat(5) {
            mixer.nudge(id, 1)
            pass(200)
        }
        assertEquals(1, mixing.opens.size)
        pass(100)
        assertEquals(2, mixing.opens.size)
        pass(1000)
        assertEquals(2, mixing.opens.size)
    }

    @Test
    fun aChangeDuringAPreparationGivesItUpAndStartsAgainFromThePositionWanted() {
        val id = add()
        mixer.seekTo(4000)
        mixer.play()
        mixer.setLevel(id, -3)
        mixer.seekTo(5000)
        run()
        assertEquals(0, mixing.stepsTaken)
        assertNull(player.file)
        assertTrue(state.playing)
        pass(SPEAKER_WAIT_MS)
        assertPlayingTheMix()
        assertEquals(5000, player.positionMs)
    }

    @Test
    fun aPauseCancelsTheRestart() {
        val id = add()
        play()
        player.positionMs = 2000
        mixer.setLevel(id, -3)
        mixer.pause()
        pass(1000)
        assertFalse(state.playing)
        assertEquals(1, mixing.opens.size)
        assertEquals(2000, position)
    }

    @Test
    fun theEndBeforeTheRestartEndsTheMix() {
        val id = add()
        play()
        mixer.setLevel(id, -3)
        player.finish()
        pass(SPEAKER_WAIT_MS)
        assertFalse(state.playing)
        assertEquals(1, mixing.opens.size)
        assertEquals(0, position)
    }

    @Test
    fun aRestartPastTheNewEndStartsFromZero() {
        val id = add()
        mixer.moveTo(id, 500)
        player.durationMs = 15_000
        play()
        player.positionMs = 12_000
        mixer.moveTo(id, 0)
        pass(SPEAKER_WAIT_MS)
        assertEquals(0, position)
        assertPlayingTheMix()
    }

    // save

    @Test
    fun saveAddsMixFirstInTheListAndTheMixStays() {
        val id = add()
        save()
        assertEquals("Mix", state.savedAs)
        assertEquals("Mix", names().first())
        assertFalse(state.saving)
        assertFalse(state.canSave)
        assertEquals(1, state.sounds.size)
        val open = mixing.opens.single()
        assertTrue(open.durable)
        assertEquals("Mix.wav.saving", open.target.name)
        assertEquals(1, mixing.closes)
        assertTrue(lines.single().startsWith("mix: saved in "))
        assertTrue(lines.single().endsWith(" ms, sounds: 1, turned down: 0 dB"))
        mixer.setLevel(id, 1)
        save()
        assertEquals("Mix (2)", state.savedAs)
    }

    @Test
    fun saveSaysByHowMuchTheMixWasTurnedDownRoundedUp() {
        add()
        mixing.turnedDownDb = 6.1f
        save()
        assertEquals(7, state.turnedDownDb)
    }

    @Test
    fun saveStopsTheMixAndIsNeverGivenUp() {
        add()
        play()
        player.positionMs = 2000
        mixing.steps = 5
        mixer.save()
        assertTrue(state.saving)
        assertFalse(state.playing)
        assertNull("forgotten", player.file)
        mixer.pause()
        mixer.back()
        mixer.play()
        mixer.save()
        assertFalse(state.playing)
        // The mix is no longer on screen: nothing of it keeps the Record tab from opening a sound.
        assertTrue(record.canEdit())
        run()
        assertEquals("Mix", state.savedAs)
        assertEquals(1 + 5, mixing.stepsTaken)
        assertEquals(2000, position)
    }

    @Test
    fun aFailedSaveKeepsTheMixAndLeavesNoFile() {
        add()
        mixing.writeSucceeds = false
        save()
        assertEquals(MixProblem.NotSaved, state.problem)
        assertNull(state.savedAs)
        assertTrue(state.canSave)
        assertEquals(1, state.sounds.size)
        assertEquals(listOf(FIRST, SECOND), names())
        assertEquals(2, folder.list()!!.size)
        assertTrue(lines.single().startsWith("mix: not saved, free: "))
        mixing.writeSucceeds = true
        save()
        assertEquals("Mix", state.savedAs)
        assertNull(state.problem)
    }

    @Test
    fun aSaveWhoseFileCannotBeRenamedSaysSo() {
        add()
        mixing.onClose = { it.delete() }
        save()
        assertEquals(MixProblem.NotSaved, state.problem)
        assertNull(state.savedAs)
        assertFalse(state.saving)
        assertTrue(state.canSave)
        assertEquals(listOf(FIRST, SECOND), names())
        assertEquals(2, folder.list()!!.size)
        assertTrue(lines.any { it.startsWith("mix: not saved, free: ") })
    }

    @Test
    fun aSaveWhileThePreviewIsPreparedGivesItUp() {
        add()
        mixing.steps = 5
        mixing.onStep = { taken ->
            if (taken == 1) {
                mixer.save()
            }
        }
        play()
        run()
        assertEquals("2 of the preview, 5 of the save", 7, mixing.stepsTaken)
        assertEquals(2, mixing.closes)
        assertEquals("Mix", state.savedAs)
        assertFalse(state.playing)
        assertFalse(mixFile.exists())
        assertNull(player.file)
    }

    // The player is still opening the mix: its outcome waits in [posted].

    /** Up to where the player has the file, and the controller of the playback does not know yet. */
    private fun playUpToTheOpening() {
        holdPosts = true
        play()
        posted.removeAt(0).invoke()
        run()
        assertEquals(1, posted.size)
    }

    private fun deliverPosts() {
        holdPosts = false
        while (posted.isNotEmpty()) {
            posted.removeAt(0).invoke()
        }
        run()
    }

    @Test
    fun aPauseWhileThePlayerOpensKeepsThePositionAndNothingPlays() {
        add()
        mixer.seekTo(4000)
        playUpToTheOpening()
        mixer.pause()
        deliverPosts()
        assertFalse(state.playing)
        assertFalse(player.playing)
        assertEquals(4000, position)
    }

    @Test
    fun aChangeWhileThePlayerOpensRestartsFromTheSamePosition() {
        val id = add()
        mixer.seekTo(4000)
        playUpToTheOpening()
        mixer.setLevel(id, -3)
        pass(SPEAKER_WAIT_MS)
        deliverPosts()
        pass(33)
        assertEquals(2, mixing.opens.size)
        assertPlayingTheMix()
        assertEquals(4000, player.positionMs)
        assertEquals(4000, position)
    }

    @Test
    fun aChangeHeardOnceThePlayerHasOpenedRestartsToo() {
        val id = add()
        playUpToTheOpening()
        mixer.setLevel(id, -3)
        deliverPosts()
        assertPlayingTheMix()
        pass(SPEAKER_WAIT_MS)
        assertEquals(2, mixing.opens.size)
        assertPlayingTheMix()
    }

    // Not ready

    @Test
    fun nothingWorksWhileASoundIsBeingAdded() {
        mixer.show()
        val id = add()
        mixer.choose()
        mixer.add(second)
        val before = state
        allCommands(id)
        assertEquals(before, state)
        assertTrue(mixer.shown.value)
    }

    @Test
    fun aBlockedMixChangesNothing() {
        mixer.show()
        val id = add()
        play()
        player.positionMs = 2000
        mixer.setBlocked(true)
        assertTrue(state.blocked)
        assertFalse(state.playing)
        assertFalse(player.playing)
        val before = state
        allCommands(id)
        run()
        assertEquals(before, state)
        assertTrue(mixer.shown.value)
        assertEquals(2000, position)
        mixer.setBlocked(false)
        assertTrue(state.ready)
    }

    @Test
    fun aSoundAddedWhileBlockedIsKept() {
        mixer.add(first)
        mixer.setBlocked(true)
        run()
        assertEquals(1, state.sounds.size)
        assertFalse(state.adding)
        assertTrue(state.blocked)
    }

    @Test
    fun hideLeavesEvenWhileNotReady() {
        mixer.show()
        mixer.add(first)
        mixer.hide()
        assertFalse(mixer.shown.value)
    }

    private fun allCommands(id: Int) {
        mixer.show()
        mixer.back()
        mixer.choose()
        mixer.add(second)
        mixer.remove(id)
        mixer.select(99)
        mixer.moveTo(id, 100)
        mixer.nudge(id, 1)
        mixer.setLevel(id, -3)
        mixer.setMuted(id, true)
        mixer.play()
        mixer.seekTo(1000)
        mixer.save()
    }
}

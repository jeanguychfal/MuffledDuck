package com.muffledduck.app.tracks

import com.muffledduck.app.audio.AudioController
import com.muffledduck.app.createRecordController
import com.muffledduck.app.edit.EditKind
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.fakes.FakeCallMonitor
import com.muffledduck.app.fakes.FakeFilePlayer
import com.muffledduck.app.fakes.FakeImportEngine
import com.muffledduck.app.fakes.FakePitchEngine
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.fakes.FakeToneEngine
import com.muffledduck.app.fakes.FakeTrackEngine
import com.muffledduck.app.fakes.FakeTunerEngine
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.record.Recording
import java.io.File
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit
import kotlin.math.pow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val GUITAR = "guitar_E2"
private const val SAX = "sax solo"
private const val RATE = 48_000L
private const val SECOND = TICKS_PER_SECOND.toLong()

/** Frames of a block of 10 ms at [RATE]. */
private const val BLOCK = 480L

/** Three sounds of one second, at -10, -16 and -22 dB, in exact silence. */
private val THREE = listOf(Sound(100, 200, -10.0), Sound(300, 400, -16.0), Sound(500, 600, -22.0))

/** A sound of the blocks from [first] up to [end], at [db]. */
private data class Sound(val first: Int, val end: Int, val db: Double)

/**
 * The Volume tool in the window, with fakes (ADR 0017, "The tool", and 0016, "Tools in the app"). Every recording is
 * 10 s at 48 kHz unless a test says otherwise, with the sounds of [sounds].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class VolumeToolTest {
    @get:Rule
    val temporary = TemporaryFolder()

    /** A safety copy that is written where it is asked. */
    private class Direct : AbstractExecutorService() {
        override fun execute(command: Runnable) = command.run()

        override fun shutdown() {}

        override fun shutdownNow(): List<Runnable> = emptyList()

        override fun isShutdown() = false

        override fun isTerminated() = false

        override fun awaitTermination(timeout: Long, unit: TimeUnit) = true
    }

    private val engine = FakeTrackEngine()
    private val recorder = FakeRecorderEngine()
    private val player = FakeFilePlayer()
    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private val audio = AudioController(FakeTunerEngine(), FakeToneEngine(), scope, autoPoll = false)
    private val logged = mutableListOf<String>()

    /** What the fake energies of every file are made of. */
    private var sounds = THREE

    private lateinit var folder: File
    private lateinit var projects: File
    private lateinit var safety: File
    private lateinit var record: RecordController
    private lateinit var tracks: TracksController
    private lateinit var guitar: Recording
    private lateinit var sax: Recording

    private val state: TracksState get() = tracks.state.value
    private val cursor: Long get() = tracks.cursor.value
    private val current: Track get() = checkNotNull(state.current) { "no track" }
    private val volume: VolumeState get() = checkNotNull(state.volume) { "the tool is not open" }

    private fun power(db: Double) = 10.0.pow((db + 0.691) / 10).toFloat()

    /** The energies of the sound with its edits: those of [sounds], and the volumes of the edits on them. */
    private fun energies(read: FakeTrackEngine.Read, length: Long): FloatArray {
        val powers = FloatArray(((length + BLOCK - 1) / BLOCK).toInt())
        for (sound in sounds) {
            for (block in sound.first until minOf(sound.end, powers.size)) {
                powers[block] = power(sound.db)
            }
        }
        val gains = read.edits.flatMap { it.gains }
        return SoundFinder.changed(Loudness(RATE.toInt(), powers), gains).powers
    }

    @Before
    fun setUp() {
        folder = temporary.newFolder("recordings")
        projects = File(folder, "Projects")
        safety = File(temporary.newFolder("files"), "unsaved.muffledduck")
        listOf(GUITAR, SAX).forEachIndexed { age, name ->
            val file = File(folder, "$name.wav")
            FakeRecorderEngine.writeWav(file, 10_000)
            assertTrue(file.setLastModified(1_700_000_000_000L - age * 100_000L))
        }
        engine.powers = ::energies
        launch()
        guitar = recording(GUITAR)
        sax = recording(SAX)
    }

    private fun launch() {
        record = createRecordController(
            audio, recorder, folder, FakeCallMonitor(), player, FakeRecordingSharer(), scope, dispatcher,
            postToMain = { it() }, log = { logged.add(it) }, previewFile = File(temporary.newFolder(), "preview.wav"),
            importEngine = FakeImportEngine(), importCopies = temporary.newFolder(), importDispatcher = dispatcher,
            trackEngine = engine, pitchEngine = FakePitchEngine(),
            projectsFolder = projects, safetyFile = safety, safetyThread = Direct(),
        )
        tracks = record.tracks
        player.durationMs = 60_000
        audio.setForeground(true)
        record.start()
        run()
    }

    private fun run() = scope.runCurrent()

    private fun recording(name: String): Recording = record.recordings.value!!.single { it.name == name }

    private fun open(recording: Recording = guitar): Int {
        tracks.open(recording)
        run()
        return current.id
    }

    private fun add(recording: Recording): Int {
        tracks.openPicker()
        tracks.toggle(recording)
        tracks.addPicked()
        run()
        return state.tracks.last().id
    }

    private fun track(id: Int): Track = state.tracks.single { it.id == id }

    private fun openVolume() {
        tracks.openVolume()
        run()
    }

    /** The tool open on the guitar, with its sounds found. */
    private fun openTool(): Int {
        val id = open()
        openVolume()
        return id
    }

    private fun blocks(first: Int, end: Int) = FrameRange(first * BLOCK, end * BLOCK)

    /** Where the sound of [sound] is found: 3 blocks more at each end. */
    private fun found(sound: Sound) = blocks(sound.first - 3, sound.end + 3)

    private fun select(range: FrameRange) = tracks.select(range)

    private fun undo() {
        tracks.undo()
        run()
    }

    private fun play() {
        tracks.play()
        run()
    }

    private fun save(name: String) {
        tracks.save()
        run()
        tracks.saveNamed(name)
        run()
    }

    private fun gain(range: FrameRange, centibels: Int) =
        Edit(EditKind.Volume, range, gains = listOf(Gain(range, centibels)))

    private fun assertClosed() {
        assertNull(state.tool)
        assertNull(state.volume)
    }

    private fun take() {
        record.record()
        scope.advanceTimeBy(500)
        run()
        recorder.hear(1000)
        record.pollOnce(0)
        run()
        assertTrue(state.blocked)
    }

    // Opening

    @Test
    fun whileItFindsTheSoundsTheRestIsDisabled() {
        open()
        tracks.openVolume()
        assertEquals(Tool.Volume, state.tool)
        assertEquals(VolumeState(true, emptyList(), emptyList(), null, 0, 0), volume)
        assertFalse(state.ready)
        assertFalse(state.canPlay)
        assertTrue("on the audio-control thread", engine.loudnessReads.isEmpty())
        tracks.moveTo(current.id, SECOND)
        assertEquals(0, current.start)
        run()
        assertTrue(state.ready)
        assertFalse(volume.finding)
    }

    @Test
    fun itFindsTheSoundsTheirVolumesAndTheSharedOne() {
        open()
        val reads = engine.reads.size
        openVolume()
        assertEquals(listOf(FakeTrackEngine.Read(guitar.file, emptyList())), engine.loudnessReads)
        assertEquals("no shape is read", reads, engine.reads.size)
        assertEquals(THREE.map(::found), volume.sounds)
        val loudness = Loudness(RATE.toInt(), energies(FakeTrackEngine.Read(guitar.file, emptyList()), 10 * RATE))
        val expected = volume.sounds.map { SoundFinder.volume(loudness, it)!! }
        assertEquals(expected, volume.volumes)
        assertEquals("the median", expected[1], volume.shared!!, 0f)
        assertEquals(0, volume.changedBy)
        assertEquals(0, volume.notAllTheWay)
        assertFalse("no step", state.undoable)
        assertTrue(current.edits.isEmpty())
    }

    @Test
    fun itKeepsTheSelectionPausesAndSaysNothingAnyMore() {
        open()
        tracks.export(tracks.proposedName(false), false)
        run()
        select(blocks(0, 50))
        play()
        openVolume()
        assertEquals(blocks(0, 50), state.selection)
        assertFalse(state.playing)
        assertNull(state.exportedAs)
    }

    @Test
    fun silenceHasNoSoundAndMinusAndPlusWorkOnASelection() {
        sounds = emptyList()
        openTool()
        assertEquals(VolumeState(false, emptyList(), emptyList(), null, 0, 0), volume)
        assertFalse(state.canEvenOutAll)
        select(blocks(10, 60))
        assertFalse(state.canEvenOut)
        assertTrue(state.canChangeVolume)
        tracks.evenOut()
        tracks.evenOutAll()
        assertTrue(current.edits.isEmpty())
        tracks.changeVolume(3)
        assertEquals(listOf(gain(blocks(10, 60), 300)), current.edits)
    }

    @Test
    fun oneSoundCannotBeEvenedOutWithOthers() {
        sounds = THREE.take(1)
        openTool()
        assertEquals(volume.volumes.single(), volume.shared!!, 0f)
        assertFalse(state.canEvenOutAll)
        select(found(sounds[0]))
        tracks.changeVolume(-3)
        tracks.evenOutAll()
        assertEquals(listOf(gain(found(sounds[0]), -300)), current.edits)
    }

    @Test
    fun itNeedsATrackWhoseSoundAndListTakeOneMoreEdit() {
        assertFalse(TracksState().canVolume)
        openVolume()
        assertClosed()

        val track = Track(1, guitar, 48_000, 10 * RATE, 2_400, 1f)
        val state = TracksState(tracks = listOf(track), currentId = 1, shapes = mapOf(1 to FloatArray(7_500)))
        assertTrue(state.canVolume)
        val full = track.copy(edits = List(MAX_EDITS) { Edit(EditKind.FadeIn, blocks(0, 10)) })
        assertFalse(state.copy(tracks = listOf(full)).canVolume)
        val gains = track.copy(edits = listOf(Edit(EditKind.Volume, blocks(0, 10), gains = List(MAX_GAINS) {
            Gain(FrameRange(it.toLong(), it + 1L), 100)
        })))
        assertFalse(state.copy(tracks = listOf(gains)).canVolume)
        assertFalse(state.copy(unopened = setOf(guitar.file)).canVolume)
        assertFalse(state.copy(shapes = emptyMap()).canVolume)
        assertFalse(state.copy(blocked = true).canVolume)
        assertFalse(state.copy(tool = Tool.Volume).canVolume)
        assertTrue(state.copy(tool = Tool.Repeat).canVolume)
    }

    @Test
    fun openedASecondTimeNothingChanges() {
        openTool()
        openVolume()
        assertEquals(1, engine.loudnessReads.size)
    }

    // A tap

    @Test
    fun aTapOnASoundSelectsItAndPutsTheCursorAtItsStart() {
        openTool()
        val second = found(THREE[1])
        tracks.tap(current.ticksAt(second.first + 40 * BLOCK))
        assertEquals(second, state.selection)
        assertEquals(current.ticksAt(second.first), cursor)
        tracks.tap(current.ticksAt(found(THREE[2]).first))
        assertEquals("its first frame is in it", found(THREE[2]), state.selection)
    }

    @Test
    fun aTapOutsideTheSoundsIsAsBefore() {
        openTool()
        select(blocks(10, 60))
        tracks.tap(current.ticksAt(20 * BLOCK))
        assertEquals("inside the selection, the cursor moves", blocks(10, 60), state.selection)
        assertEquals(current.ticksAt(20 * BLOCK), cursor)
        tracks.tap(current.ticksAt(found(THREE[0]).end))
        assertNull("the end of a sound is out of it", state.selection)
    }

    @Test
    fun aTapOnASoundSelectsNothingWithoutTheTool() {
        open()
        tracks.tap(2 * SECOND - SECOND / 2)
        assertNull(state.selection)
        openVolume()
        tracks.closeTool()
        tracks.tap(2 * SECOND - SECOND / 2)
        assertNull(state.selection)
    }

    @Test
    fun aTapFindsTheSoundOfATrackThatStartsLater() {
        val id = openTool()
        tracks.moveTo(id, 3 * SECOND)
        tracks.tap(3 * SECOND + current.ticks(found(THREE[0]).first + BLOCK))
        assertEquals(found(THREE[0]), state.selection)
    }

    // What the second line compares with the shared volume

    @Test
    fun theVolumeOfTheSelectionFollowsEveryChangeAndItsUndo() {
        openTool()
        assertNull("no selection", volume.selected)
        val range = found(THREE[0])
        select(range)
        val before = volume.volumes[0]
        assertEquals(before, volume.selected!!, 0.01f)
        tracks.changeVolume(-4)
        assertEquals(before - 4, volume.selected!!, 0.01f)
        tracks.evenOut()
        assertEquals(volume.shared!!, volume.selected!!, 0.1f)
        undo()
        assertEquals(before - 4, volume.selected!!, 0.01f)
        undo()
        assertEquals(before, volume.selected!!, 0.01f)
        tracks.removeSelection()
        assertNull(volume.selected)
    }

    @Test
    fun aPartChosenByHandHasTheVolumeItHasAsOneSound() {
        openTool()
        // Across the first two sounds, and the silence between them.
        val range = blocks(150, 350)
        select(range)
        val loudness = Loudness(RATE.toInt(), energies(FakeTrackEngine.Read(guitar.file, emptyList()), 10 * RATE))
        assertEquals(SoundFinder.volume(loudness, range)!!, volume.selected!!, 0f)
    }

    @Test
    fun aPartThatCannotBeMeasuredOrWithoutASharedVolumeHasNone() {
        openTool()
        select(blocks(700, 800))
        assertNull("silence", volume.selected)
        tracks.closeTool()
        sounds = emptyList()
        tracks.removeSelection()
        openVolume()
        select(blocks(10, 60))
        assertNull("no sound found", volume.selected)
    }

    // The preview of a drag is what the release gives

    /** Drags by [db] on [range] of the tool as it is, and checks that the release changes nothing more. */
    private fun previewThenRelease(range: FrameRange, db: Int) {
        select(range)
        val preview = checkNotNull(tracks.previewVolume(db))
        tracks.changeVolume(db)
        assertEquals(volume, preview.volume)
        assertArrayEquals(state.shapes[current.id], preview.shape, 0f)
    }

    @Test
    fun aSoundThatTheSelectionCoversInPartIsPreviewedAsItWillBe() {
        openTool()
        val middle = found(THREE[1])
        // All of it but its first 10 ms, then its second half.
        previewThenRelease(FrameRange(middle.first + 3 * BLOCK, middle.end), 10)
        assertTrue("its line moves", volume.volumes[1] > -15f)
        previewThenRelease(FrameRange((middle.first + middle.end) / 2, middle.end), 10)
    }

    @Test
    fun aPreviewFollowsTheChangesBeforeItToTheLimitsAndBackToNone() {
        openTool()
        val range = blocks(150, 350)
        previewThenRelease(range, 4)
        previewThenRelease(range, -4)
        previewThenRelease(range, 30)
        previewThenRelease(range, -60)
        tracks.evenOutAll()
        previewThenRelease(found(THREE[0]), -3)
    }

    @Test
    fun aSecondPreviewOfOnePartDoesNotCountTheFirstChangeTwice() {
        openTool()
        val range = found(THREE[1])
        previewThenRelease(range, 5)
        val preview = checkNotNull(tracks.previewVolume(3))
        tracks.changeVolume(3)
        assertEquals(volume, preview.volume)
        assertArrayEquals(state.shapes[current.id], preview.shape, 0f)
        assertEquals(listOf(gain(range, 800)), current.edits)
    }

    @Test
    fun aPreviewChangesNothingAndThereIsNoneForNoChange() {
        openTool()
        assertNull("no selection", tracks.previewVolume(1))
        select(found(THREE[1]))
        val before = state
        tracks.previewVolume(5)
        assertEquals(before, state)
        assertNull(tracks.previewVolume(0))
        tracks.closeTool()
        assertNull("closed", tracks.previewVolume(5))
    }

    @Test
    fun aSoundTooSoftToHaveAVolumeIsPreviewedWithoutOne() {
        sounds = listOf(Sound(100, 200, -10.0), Sound(300, 400, -40.0))
        openTool()
        val soft = found(sounds[1])
        select(soft)
        tracks.changeVolume(-30)
        tracks.removeSelection()
        previewThenRelease(soft, -10)
        assertEquals(-200f, volume.volumes[1], 0f)
    }

    @Test
    fun aPartWithoutAVolumeIsSilent() {
        openTool()
        select(blocks(700, 800))
        assertTrue(volume.silent)
        select(found(THREE[0]))
        assertFalse(volume.silent)
        sounds = listOf(Sound(100, 200, -60.0))
        tracks.closeTool()
        openVolume()
        select(blocks(100, 200))
        assertFalse("no shared volume, but a volume", volume.silent)
        tracks.changeVolume(-30)
        assertTrue("lowered out of hearing", volume.silent)
    }

    @Test
    fun aPartLoweredUnderSilenceAndSelectedAnewCanBeRaisedBack() {
        sounds = listOf(Sound(100, 200, -10.0), Sound(300, 400, -40.0))
        openTool()
        val soft = found(sounds[1])
        for (db in listOf(-30, -10)) {
            select(soft)
            tracks.changeVolume(db)
            tracks.removeSelection()
        }
        select(soft)
        assertTrue(volume.silent)
        previewThenRelease(soft, 18)
        assertFalse(volume.silent)
        assertTrue("heard again: ${volume.volumes[1]}", volume.volumes[1] > -75f)
    }

    // Minus, plus and a drag

    @Test
    fun aChangeIsOneEditWithOneGainOnTheSelection() {
        val id = openTool()
        val peaks = checkNotNull(state.shapes[id])
        val before = volume
        val range = found(THREE[1])
        select(range)
        val reads = engine.reads.size
        tracks.changeVolume(4)
        assertEquals(listOf(gain(range, 400)), current.edits)
        assertEquals(4, volume.changedBy)
        assertEquals(before.volumes[1] + 4, volume.volumes[1], 0.01f)
        assertEquals(before.volumes[0], volume.volumes[0], 0f)
        assertEquals(before.volumes[2], volume.volumes[2], 0f)
        assertEquals("the sounds stay", before.sounds, volume.sounds)
        assertArrayEquals(Shapes.louder(peaks, listOf(Gain(range, 400))), state.shapes[id], 0f)
        assertEquals(range, state.selection)
        assertTrue(state.undoable)
        assertEquals("no file is read", reads, engine.reads.size)
        assertEquals(1, engine.loudnessReads.size)
    }

    @Test
    fun theNextChangeOfTheSamePartReplacesTheEdit() {
        val id = openTool()
        val peaks = checkNotNull(state.shapes[id])
        val range = found(THREE[1])
        select(range)
        tracks.changeVolume(4)
        tracks.changeVolume(1)
        tracks.changeVolume(-7)
        assertEquals(listOf(gain(range, -200)), current.edits)
        assertEquals(-2, volume.changedBy)
        assertArrayEquals("from the shape before", Shapes.louder(peaks, listOf(Gain(range, -200))), state.shapes[id], 0f)
        undo()
        assertTrue("one step", current.edits.isEmpty())
        assertFalse(state.undoable)
    }

    @Test
    fun at0DbTheEditGoesWithItsStep() {
        val id = openTool()
        val peaks = checkNotNull(state.shapes[id])
        val volumes = volume.volumes
        select(found(THREE[1]))
        tracks.changeVolume(4)
        tracks.changeVolume(-4)
        assertTrue(current.edits.isEmpty())
        assertFalse(state.undoable)
        assertEquals(0, volume.changedBy)
        assertEquals(volumes, volume.volumes)
        assertArrayEquals(peaks, state.shapes[id], 0f)
        tracks.changeVolume(2)
        assertEquals(listOf(gain(found(THREE[1]), 200)), current.edits)
        assertTrue(state.undoable)
    }

    @Test
    fun aChangeOfNothingIsNoStep() {
        openTool()
        tracks.changeVolume(3)
        assertTrue("without a selection", current.edits.isEmpty())
        select(found(THREE[1]))
        tracks.changeVolume(0)
        assertTrue(current.edits.isEmpty())
        assertFalse(state.undoable)
    }

    @Test
    fun aHugeChangeStopsAtTheLimits() {
        openTool()
        select(found(THREE[1]))
        for (by in listOf(19, 1_000_000, Int.MAX_VALUE)) {
            tracks.changeVolume(by)
            assertEquals("$by", listOf(gain(found(THREE[1]), 1800)), current.edits)
            assertEquals(18, volume.changedBy)
        }
        for (by in listOf(-49, -1_000_000, Int.MIN_VALUE)) {
            tracks.changeVolume(by)
            assertEquals("$by", listOf(gain(found(THREE[1]), -3000)), current.edits)
            assertEquals(-30, volume.changedBy)
        }
        tracks.changeVolume(Int.MAX_VALUE)
        assertEquals("from one limit to the other", 18, volume.changedBy)
    }

    @Test
    fun aPartSelectedAnewStartsAt0AndGetsAnEditAndAStepOfItsOwn() {
        openTool()
        val first = found(THREE[0])
        val second = found(THREE[1])
        select(first)
        tracks.changeVolume(2)
        select(second)
        assertEquals(0, volume.changedBy)
        tracks.changeVolume(3)
        tracks.removeSelection()
        assertEquals(0, volume.changedBy)
        select(second)
        tracks.changeVolume(1)
        assertEquals(listOf(gain(first, 200), gain(second, 300), gain(second, 100)), current.edits)
        undo()
        assertEquals(listOf(gain(first, 200), gain(second, 300)), current.edits)
    }

    @Test
    fun aTapOutsideForgetsTheChangeSoFar() {
        openTool()
        select(blocks(10, 60))
        tracks.changeVolume(2)
        tracks.tap(current.ticksAt(80 * BLOCK))
        assertNull(state.selection)
        assertEquals(0, volume.changedBy)
        select(blocks(10, 60))
        tracks.changeVolume(1)
        assertEquals(listOf(gain(blocks(10, 60), 200), gain(blocks(10, 60), 100)), current.edits)
    }

    @Test
    fun aMoveBetweenTwoChangesKeepsTheEditButMakesTwoSteps() {
        val id = openTool()
        select(found(THREE[1]))
        tracks.changeVolume(2)
        tracks.moveTo(id, SECOND)
        tracks.changeVolume(1)
        assertEquals(listOf(gain(found(THREE[1]), 300)), current.edits)
        assertEquals(3, volume.changedBy)
        undo()
        assertEquals(listOf(gain(found(THREE[1]), 200)), current.edits)
        assertEquals(SECOND, current.start)
        undo()
        assertEquals(0, current.start)
        undo()
        assertTrue(current.edits.isEmpty())
    }

    // Even out

    @Test
    fun evenOutAllBringsEverySoundToTheSharedVolume() {
        val id = openTool()
        val peaks = checkNotNull(state.shapes[id])
        val shared = volume.shared!!
        val sounds = volume.sounds
        tracks.evenOutAll()
        val gains = listOf(Gain(sounds[0], -600), Gain(sounds[2], 600))
        val edit = Edit(EditKind.Volume, FrameRange(sounds[0].first, sounds[2].end), gains = gains)
        assertEquals("the second one is left out", listOf(edit), current.edits)
        for (measured in volume.volumes) {
            assertEquals(shared, measured, 0.25f)
        }
        assertEquals(shared, volume.shared!!, 0f)
        assertArrayEquals(Shapes.louder(peaks, gains), state.shapes[id], 0f)
        assertEquals(0, volume.notAllTheWay)
        assertNull("the selection is kept: none", state.selection)

        tracks.evenOutAll()
        assertEquals("a second tap changes nothing", listOf(edit), current.edits)
        undo()
        assertTrue("and adds no step", current.edits.isEmpty())
        assertFalse(state.undoable)
    }

    @Test
    fun aSoundWithinAQuarterOfADecibelIsLeft() {
        sounds = listOf(Sound(100, 200, -10.2), Sound(300, 400, -10.0), Sound(500, 600, -9.7))
        openTool()
        tracks.evenOutAll()
        val third = volume.sounds[2]
        assertEquals(listOf(Gain(third, -30)), current.edits.single().gains)
    }

    @Test
    fun evenOutChangesTheSoundsWhoseMiddleIsInTheSelectionIfThereAreTwo() {
        openTool()
        val (first, second, third) = volume.sounds
        val middle = (first.first + first.end) / 2
        val end = (third.first + third.end) / 2
        // The middle of the first is in it, that of the third is just out.
        select(FrameRange(middle, end))
        tracks.evenOut()
        assertEquals(listOf(Gain(first, -600)), current.edits.single().gains)
        assertEquals("the selection stays", FrameRange(middle, end), state.selection)
        undo()
        select(FrameRange(middle, end + 1))
        tracks.evenOut()
        assertEquals(listOf(Gain(first, -600), Gain(third, 600)), current.edits.single().gains)
        assertTrue(second.first >= first.end)
    }

    @Test
    fun evenOutOfOneSoundOrNoneChangesTheSelectionAsOneSound() {
        openTool()
        val first = volume.sounds[0]
        val part = FrameRange((first.first + first.end) / 2 + 1, first.end)
        select(part)
        val loudness = Loudness(RATE.toInt(), energies(engine.loudnessReads.single(), 10 * RATE))
        val gain = Math.round((volume.shared!! - SoundFinder.volume(loudness, part)!!) * 100)
        tracks.evenOut()
        assertEquals(listOf(gain(part, gain)), current.edits)
        undo()
        // Its middle is in this one too, and alone: the part is evened out, not the sound.
        val wider = FrameRange(0, first.end)
        select(wider)
        tracks.evenOut()
        assertEquals(wider, current.edits.single().gains.single().range)
        undo()
        select(first)
        tracks.evenOut()
        assertEquals(listOf(gain(first, -600)), current.edits)
    }

    @Test
    fun evenOutNeedsASelectionWithSomethingInIt() {
        openTool()
        tracks.evenOut()
        assertTrue(current.edits.isEmpty())
        select(blocks(0, 50))
        tracks.evenOut()
        assertTrue("silence has no volume", current.edits.isEmpty())
        assertFalse(state.undoable)
    }

    @Test
    fun theSilenceAfterASoundIsNotEvenedOut() {
        sounds = THREE + Sound(210, 280, -139.0)
        openTool()
        select(blocks(215, 275))
        tracks.evenOut()
        assertTrue(current.edits.isEmpty())
        assertEquals(0, volume.notAllTheWay)
    }

    @Test
    fun aSoundThatCannotGoAllTheWayIsCounted() {
        sounds = listOf(Sound(100, 200, -10.0), Sound(300, 400, -10.0), Sound(500, 600, -40.0))
        openTool()
        tracks.evenOutAll()
        assertEquals(listOf(Gain(volume.sounds[2], 1800)), current.edits.single().gains)
        assertEquals(1, volume.notAllTheWay)
        select(volume.sounds[0])
        assertEquals("said until something else is done", 0, volume.notAllTheWay)
        tracks.evenOutAll()
        assertEquals("tap again: 12 dB more", listOf(Gain(volume.sounds[2], 1200)), current.edits[1].gains)
        assertEquals(0, volume.notAllTheWay)
    }

    @Test
    fun theOtherLimitIsMinus30() {
        sounds = listOf(Sound(100, 200, -38.0), Sound(300, 400, -38.0), Sound(500, 600, -5.0))
        openTool()
        tracks.evenOutAll()
        assertEquals(listOf(Gain(volume.sounds[2], -3000)), current.edits.single().gains)
        assertEquals(1, volume.notAllTheWay)
        select(volume.sounds[2])
        tracks.changeVolume(1)
        assertEquals(0, volume.notAllTheWay)
    }

    @Test
    fun aChangeAfterEvenOutStartsAt0() {
        openTool()
        val first = volume.sounds[0]
        select(first)
        tracks.changeVolume(2)
        tracks.evenOut()
        assertEquals(0, volume.changedBy)
        tracks.changeVolume(1)
        assertEquals(listOf(gain(first, 200), gain(first, -800), gain(first, 100)), current.edits)
        undo()
        assertEquals(listOf(gain(first, 200), gain(first, -800)), current.edits)
    }

    @Test
    fun evenOutAndEvenOutAllAreAStepEach() {
        openTool()
        select(volume.sounds[0])
        tracks.evenOut()
        select(volume.sounds[2])
        tracks.evenOut()
        undo()
        assertEquals(listOf(gain(volume.sounds[0], -600)), current.edits)
        assertEquals("the selection comes back", volume.sounds[2], state.selection)
    }

    /** The whole track raised so far that its energies do not fit in a Float any more. */
    private fun raiseBeyondAnyNumber() {
        repeat(25) {
            select(blocks(0, 1000))
            tracks.changeVolume(HIGHEST_CHANGE_DB)
        }
    }

    @Test
    fun energiesBeyondAnyNumberAreLeftAsTheyAre() {
        openTool()
        val shared = volume.shared!!
        raiseBeyondAnyNumber()
        assertTrue("finite: ${volume.volumes}", volume.volumes.all { it.isFinite() })
        assertEquals(shared, volume.shared!!, 0f)
        tracks.evenOutAll()
        assertEquals(25, current.edits.size)
        tracks.evenOut()
        assertEquals(25, current.edits.size)
    }

    @Test
    fun openedOnEnergiesBeyondAnyNumberThereIsNoSharedVolume() {
        openTool()
        raiseBeyondAnyNumber()
        tracks.closeTool()
        openVolume()
        assertTrue("finite: ${volume.volumes}", volume.volumes.all { it.isFinite() })
        assertTrue("finite: ${volume.shared}", volume.shared?.isFinite() != false)
        tracks.evenOutAll()
        select(blocks(0, 1000))
        tracks.evenOut()
        assertEquals(25, current.edits.size)
    }

    @Test
    fun theLimitsOfAChangeAreThoseThatTheWindowReads() {
        assertEquals(-30, LOWEST_CHANGE_DB)
        assertEquals(18, HIGHEST_CHANGE_DB)
    }

    // The limits of the edits of a track

    @Test
    fun at1000EditsOnlyTheOwnOneCanStillChange() {
        openTool()
        val a = blocks(10, 60)
        val b = blocks(30, 90)
        for (i in 0 until MAX_EDITS) {
            select(if (i % 2 == 0) a else b)
            tracks.changeVolume(1)
        }
        assertEquals(MAX_EDITS, current.edits.size)
        assertTrue(state.canChangeVolume)
        tracks.changeVolume(1)
        assertEquals(gain(b, 200), current.edits.last())
        select(a)
        assertFalse(state.canChangeVolume)
        assertFalse(state.canEvenOut)
        assertFalse(state.canEvenOutAll)
        tracks.changeVolume(1)
        tracks.evenOut()
        tracks.evenOutAll()
        assertEquals(MAX_EDITS, current.edits.size)
    }

    /** Energies that the edits do not change: at each opening the sounds are as uneven as before. */
    private fun neverEven() {
        engine.powers = { read, length -> energies(read.copy(edits = emptyList()), length) }
    }

    @Test
    fun noMoreThan8000GainsAreMade() {
        engine.numFrames = 1_800 * RATE
        neverEven()
        // 3000 sounds, the middle one of which is at -15 dB: 2999 gains at each Even out all, or 2000.
        sounds = List(3_000) { Sound(35 * it + 10, 35 * it + 20, listOf(-10.0, -15.0, -20.0)[it % 3]) }
        openTool()
        assertEquals(3_000, volume.sounds.size)
        repeat(4) {
            tracks.closeTool()
            openVolume()
            tracks.evenOutAll()
        }
        assertEquals("exactly as many as a track takes", MAX_GAINS, current.edits.sumOf { it.gains.size })
        assertFalse(state.canVolume)
    }

    @Test
    fun anEvenOutThatDoesNotFitIsNotMade() {
        engine.numFrames = 1_800 * RATE
        neverEven()
        sounds = List(3_000) { Sound(35 * it + 10, 35 * it + 20, if (it % 2 == 0) -10.0 else -20.0) }
        openTool()
        for (i in 0 until 2) {
            tracks.evenOutAll()
            tracks.closeTool()
            openVolume()
        }
        assertEquals(6_000, current.edits.sumOf { it.gains.size })
        tracks.evenOutAll()
        assertEquals(2, current.edits.size)
        select(volume.sounds[0])
        tracks.changeVolume(1)
        assertEquals(3, current.edits.size)
    }

    // The shared volume (AC16)

    @Test
    fun theSharedVolumeDoesNotMoveWhileTheToolIsOpen() {
        val id = openTool()
        val shared = volume.shared!!
        select(volume.sounds[1])
        tracks.changeVolume(10)
        tracks.moveTo(id, SECOND)
        tracks.setLevel(id, -5)
        undo()
        undo()
        assertEquals(shared, volume.shared!!, 0f)
        tracks.changeVolume(10)
        assertEquals(shared, volume.shared!!, 0f)
        tracks.closeTool()
        openVolume()
        assertEquals("worked out again at an opening", volume.volumes.sorted()[1], volume.shared!!, 0f)
        assertTrue(volume.shared!! > shared + 5)
    }

    // What leaves the sounds as they are

    @Test
    fun aMovedLevelledOrMutedTrackChangesNeitherTheSoundsNorTheSharedVolume() {
        val first = open()
        val other = add(sax)
        tracks.choose(first)
        openVolume()
        select(volume.sounds[1])
        val before = volume
        tracks.moveTo(first, SECOND)
        tracks.nudge(first, SECOND, false)
        tracks.startHere()
        tracks.setLevel(first, -3)
        tracks.setMuted(first, true)
        tracks.setLevel(other, -3)
        tracks.moveTo(other, SECOND)
        run()
        assertEquals(Tool.Volume, state.tool)
        assertEquals(before, volume)
        assertEquals(1, engine.loudnessReads.size)
        assertEquals(volume.sounds[1], state.selection)
    }

    @Test
    fun whatIsHeardShownOrExportedLeavesItOpen() {
        openTool()
        val before = volume
        tracks.setOnly(true)
        play()
        tracks.pause()
        tracks.show(FrameRange(0, 5 * SECOND))
        tracks.openPicker()
        tracks.closePicker()
        tracks.export(tracks.proposedName(false), false)
        run()
        assertEquals(Tool.Volume, state.tool)
        assertEquals(before, volume)
    }

    @Test
    fun aChangeIsHeardWhilePlaying() {
        openTool()
        select(volume.sounds[0])
        play()
        val writes = engine.writes.size
        tracks.changeVolume(3)
        scope.advanceTimeBy(1000)
        run()
        assertTrue(state.playing)
        assertEquals(current.edits, engine.writes.drop(writes).last().program.parts.single().edits)
    }

    @Test
    fun aTapThatEvensOutNothingIsNotBetweenTwoChanges() {
        openTool()
        select(blocks(10, 60))
        tracks.changeVolume(2)
        // Silence has no volume: nothing is evened out.
        tracks.evenOut()
        assertEquals(2, volume.changedBy)
        tracks.changeVolume(1)
        assertEquals(listOf(gain(blocks(10, 60), 300)), current.edits)
    }

    @Test
    fun itTakesThePlaceOfRepeat() {
        open()
        tracks.openRepeat()
        openVolume()
        assertEquals(Tool.Volume, state.tool)
        assertNull(state.repeat)
    }

    @Test
    fun itOffersOnlyWhatCanBeDone() {
        openTool()
        assertFalse(state.canVolume)
        assertFalse(state.canChangeVolume)
        assertFalse(state.canEvenOut)
        assertTrue(state.canEvenOutAll)
        select(blocks(10, 60))
        assertTrue(state.canChangeVolume)
        assertTrue(state.canEvenOut)
        take()
        assertFalse(state.canChangeVolume)
        assertFalse(state.canEvenOut)
        assertFalse(state.canEvenOutAll)
    }

    // Another track

    @Test
    fun anotherTrackChosenIsAsAnOpening() {
        val first = open()
        val other = add(sax)
        tracks.choose(first)
        openVolume()
        select(volume.sounds[0])
        tracks.changeVolume(2)
        sounds = THREE.take(2)
        play()
        tracks.choose(other)
        assertTrue(volume.finding)
        assertFalse(state.playing)
        run()
        assertEquals(Tool.Volume, state.tool)
        assertEquals(sax.file, engine.loudnessReads.last().file)
        assertEquals(2, volume.sounds.size)
        assertEquals(0, volume.changedBy)
        assertNull(state.selection)
        assertEquals(1, track(first).edits.size)
        tracks.choose(other)
        assertEquals("the same track", 2, engine.loudnessReads.size)
    }

    @Test
    fun aTrackOpenedAgainFromTheFilesIsChosen() {
        val first = open()
        add(sax)
        tracks.choose(first)
        openVolume()
        tracks.open(sax)
        run()
        assertEquals(sax.file, engine.loudnessReads.last().file)
        assertEquals(Tool.Volume, state.tool)
    }

    @Test
    fun theSoundsOfAnEarlierTrackThatComeLateAreIgnored() {
        val first = open()
        add(sax)
        tracks.choose(first)
        engine.powers = { read, length ->
            if (read.file == guitar.file) {
                // The other track is chosen while the guitar is read.
                tracks.open(sax)
                FloatArray((length / BLOCK).toInt())
            } else {
                energies(read, length)
            }
        }
        openVolume()
        assertEquals(THREE.map(::found), volume.sounds)
        assertFalse(volume.finding)
    }

    // Undo

    @Test
    fun undoInsideTheOpeningReadsNoFile() {
        openTool()
        val volumes = volume.volumes
        select(volume.sounds[0])
        tracks.changeVolume(2)
        select(volume.sounds[1])
        tracks.changeVolume(3)
        undo()
        assertEquals(Tool.Volume, state.tool)
        assertEquals("the selection of the step", volume.sounds[1], state.selection)
        assertEquals(volumes[0] + 2, volume.volumes[0], 0.01f)
        assertEquals(volumes[1], volume.volumes[1], 0f)
        assertEquals(0, volume.changedBy)
        tracks.changeVolume(1)
        undo()
        assertEquals("a step of its own after Undo", listOf(gain(volume.sounds[0], 200)), current.edits)
        undo()
        assertEquals(volumes, volume.volumes)
        assertEquals(1, engine.loudnessReads.size)
    }

    @Test
    fun aChangeAfterAnUndoOfAnotherThingIsAnEditOfItsOwn() {
        val id = openTool()
        select(volume.sounds[0])
        tracks.changeVolume(2)
        tracks.setLevel(id, -3)
        undo()
        tracks.changeVolume(1)
        assertEquals(listOf(gain(volume.sounds[0], 200), gain(volume.sounds[0], 100)), current.edits)
        undo()
        assertEquals(listOf(gain(volume.sounds[0], 200)), current.edits)
    }

    @Test
    fun undoToBeforeTheOpeningIsAsAnOpening() {
        openTool()
        select(volume.sounds[0])
        tracks.changeVolume(-6)
        tracks.closeTool()
        openVolume()
        val shared = volume.shared!!
        undo()
        assertEquals(Tool.Volume, state.tool)
        assertTrue(current.edits.isEmpty())
        assertEquals(3, engine.loudnessReads.size)
        assertEquals(emptyList<Edit>(), engine.loudnessReads.last().edits)
        assertTrue(volume.shared!! < shared + 0.001f)
        val loudness = Loudness(RATE.toInt(), energies(engine.loudnessReads.last(), 10 * RATE))
        assertEquals(volume.sounds.map { SoundFinder.volume(loudness, it)!! }, volume.volumes)
    }

    @Test
    fun undoWhichTakesAnEarlierEditAwayFindsTheSoundsAgain() {
        open()
        select(blocks(800, 900))
        tracks.apply(EditKind.FadeIn)
        run()
        openVolume()
        undo()
        assertTrue(current.edits.isEmpty())
        assertEquals(2, engine.loudnessReads.size)
        assertFalse(volume.finding)
    }

    @Test
    fun undoOfAChangeOfAnotherTrackChoosesItAsAnOpening() {
        val first = open()
        val other = add(sax)
        tracks.setLevel(other, -4)
        tracks.choose(first)
        openVolume()
        undo()
        assertEquals(other, state.currentId)
        assertEquals(Tool.Volume, state.tool)
        assertEquals(sax.file, engine.loudnessReads.last().file)
        assertEquals(2, engine.loudnessReads.size)
    }

    @Test
    fun undoThatChoosesAnotherTrackOfTheSameSoundIsAsAnOpening() {
        val first = open()
        val other = add(guitar)
        tracks.setLevel(first, -4)
        tracks.choose(other)
        openVolume()
        undo()
        assertEquals(first, state.currentId)
        assertEquals(2, engine.loudnessReads.size)
    }

    // The file

    @Test
    fun aFileThatCannotBeReadLeavesTheToolEmpty() {
        val id = open()
        engine.unreadable.add(guitar.file)
        openVolume()
        assertEquals(Tool.Volume, state.tool)
        assertEquals(VolumeState(false, emptyList(), emptyList(), null, 0, 0, unreadable = true), volume)
        assertEquals(TracksProblem.SoundGone(GUITAR), state.problem)
        assertTrue(logged.any { it == "tracks: the sounds cannot be found" })
        select(blocks(10, 60))
        assertFalse(state.canChangeVolume)
        tracks.changeVolume(3)
        tracks.evenOut()
        tracks.evenOutAll()
        assertTrue(track(id).edits.isEmpty())
        assertFalse(state.undoable)
    }

    @Test
    fun aFileThatIsNotTheTracksAnyMoreCannotBeRead() {
        open()
        engine.formats[guitar.file] = FakeTrackEngine.Format(44_100, 441_000)
        openVolume()
        assertEquals(TracksProblem.SoundGone(GUITAR), state.problem)
        assertEquals(emptyList<FrameRange>(), volume.sounds)
    }

    @Test
    fun aFileOfAnotherLengthCannotBeRead() {
        for (frames in listOf(5 * RATE, 20 * RATE)) {
            open()
            engine.formats[guitar.file] = FakeTrackEngine.Format(48_000, frames)
            openVolume()
            assertEquals("$frames", TracksProblem.SoundGone(GUITAR), state.problem)
            assertTrue("$frames", volume.unreadable)
            assertEquals("$frames", emptyList<FrameRange>(), volume.sounds)
            engine.formats.clear()
            tracks.leave()
            tracks.answer(Answer.Close)
            run()
        }
    }

    @Test
    fun aMissingSoundChosenWithTheToolOpenIsNotRead() {
        open()
        add(sax)
        save("Jam")
        val gone = state.tracks[1].recording.file
        tracks.leave()
        run()
        assertTrue(gone.delete())
        tracks.openProject("Jam")
        run()
        tracks.choose(state.tracks[0].id)
        openVolume()
        val reads = engine.loudnessReads.size
        tracks.choose(state.tracks[1].id)
        run()
        assertEquals(reads, engine.loudnessReads.size)
        assertEquals(VolumeState(false, emptyList(), emptyList(), null, 0, 0, unreadable = true), volume)
        assertEquals(TracksProblem.SoundGone(state.tracks[1].recording.name), state.problem)
        assertFalse(state.canVolume)
    }

    // What closes it

    private fun assertClosesAndKeeps(command: () -> Unit) {
        openTool()
        select(volume.sounds[0])
        tracks.changeVolume(2)
        val own = current.edits.single()
        select(blocks(10, 60))
        command()
        run()
        assertClosed()
        assertEquals(own, state.tracks.first().edits.first())
    }

    @Test
    fun aCutEndsItAndKeepsTheVolumes() = assertClosesAndKeeps { tracks.apply(EditKind.Cut) }

    @Test
    fun aTrimEndsIt() = assertClosesAndKeeps { tracks.apply(EditKind.Trim) }

    @Test
    fun aFadeEndsIt() = assertClosesAndKeeps { tracks.apply(EditKind.FadeOut) }

    @Test
    fun aRepeatTakesItsPlaceAndKeepsTheVolumes() {
        openTool()
        select(volume.sounds[0])
        tracks.changeVolume(2)
        val own = current.edits.single()
        tracks.openRepeat()
        run()
        assertEquals(Tool.Repeat, state.tool)
        assertNull(state.volume)
        assertEquals(own, current.edits.first())
        assertEquals(EditKind.Repeat, current.edits.last().kind)
    }

    @Test
    fun theAutotuneTakesItsPlace() {
        openTool()
        tracks.openAutotune(440f)
        run()
        assertEquals(Tool.Autotune, state.tool)
        assertNull(state.volume)
    }

    @Test
    fun theSwitchOfTheAutotuneAndItsKeyEndIt() {
        open()
        tracks.openAutotune(440f)
        run()
        openVolume()
        tracks.setAutotune(false, 440f)
        assertClosed()
        tracks.openAutotune(440f)
        run()
        openVolume()
        tracks.setStrength(50)
        assertClosed()
    }

    @Test
    fun aTrackAddedOrRemovedEndsIt() {
        val first = open()
        openVolume()
        val other = add(sax)
        assertClosed()
        tracks.choose(first)
        openVolume()
        tracks.remove(other)
        run()
        assertClosed()
    }

    @Test
    fun doneKeepsWhatItDidAndTheSelectionAndTheSound() {
        openTool()
        select(volume.sounds[0])
        tracks.changeVolume(2)
        play()
        val selection = state.selection
        tracks.closeTool()
        assertClosed()
        assertEquals(selection, state.selection)
        assertTrue(state.playing)
        assertEquals(1, current.edits.size)
    }

    @Test
    fun closedWhileItFindsTheSoundsNothingComesLater() {
        open()
        tracks.openVolume()
        tracks.closeTool()
        assertClosed()
        run()
        assertClosed()
        assertTrue(engine.loudnessReads.isEmpty())
        engine.powers = { read, length ->
            tracks.closeTool()
            energies(read, length)
        }
        openVolume()
        assertClosed()
    }

    @Test
    fun theWindowCanBeLeftWhileItFindsTheSounds() {
        open()
        tracks.openVolume()
        tracks.leave()
        run()
        assertEquals(TracksState(hasProjects = true), state)
    }

    // A take

    @Test
    fun aTakeKeepsItDisabled() {
        openTool()
        select(volume.sounds[0])
        take()
        tracks.changeVolume(3)
        tracks.evenOutAll()
        assertTrue(current.edits.isEmpty())
        assertEquals(Tool.Volume, state.tool)
        record.stop()
        run()
        assertFalse(state.blocked)
        assertEquals("not read again", 1, engine.loudnessReads.size)
        tracks.changeVolume(3)
        assertEquals(1, current.edits.size)
    }

    @Test
    fun aTakeGivesTheSearchUpAndItIsMadeAfterwards() {
        open()
        tracks.openVolume()
        take()
        assertFalse(volume.finding)
        assertEquals(Tool.Volume, state.tool)
        assertTrue(engine.loudnessReads.isEmpty())
        assertFalse("it can be read", volume.unreadable)
        record.stop()
        run()
        assertEquals(THREE.map(::found), volume.sounds)
    }

    @Test
    fun anUndoThatEndsDuringATakeReadsTheSoundOnlyAfterIt() {
        open()
        select(blocks(800, 900))
        tracks.apply(EditKind.FadeIn)
        run()
        openVolume()
        tracks.undo()
        assertTrue("the shape is being read", state.busy)
        take()
        assertTrue(current.edits.isEmpty())
        assertEquals("not read during the take", 1, engine.loudnessReads.size)
        assertFalse(volume.finding)
        assertTrue(volume.givenUp)
        assertFalse(volume.unreadable)
        record.stop()
        run()
        assertEquals(2, engine.loudnessReads.size)
        assertFalse(volume.givenUp)
        assertEquals(THREE.map(::found), volume.sounds)
    }

    @Test
    fun saveThisSoundThatEndsDuringATakeReadsTheSoundOnlyAfterIt() {
        open()
        save("Jam")
        openVolume()
        select(volume.sounds[0])
        tracks.changeVolume(-6)
        tracks.saveSound(replace = true, copyName = "")
        take()
        assertTrue("the sound is written", current.edits.isEmpty())
        assertEquals("not read during the take", 1, engine.loudnessReads.size)
        assertTrue(volume.givenUp)
        record.stop()
        run()
        assertEquals(2, engine.loudnessReads.size)
        assertEquals(current.recording.file, engine.loudnessReads.last().file)
        assertFalse(volume.givenUp)
    }

    @Test
    fun givenUpByATakeIsNotTheSameAsNoSoundFound() {
        open()
        tracks.openVolume()
        take()
        assertEquals(VolumeState(false, emptyList(), emptyList(), null, 0, 0, givenUp = true), volume)
    }

    // The safety copy

    @Test
    fun theSafetyCopyHasTheVolumesAndGivesThemBack() {
        openTool()
        select(volume.sounds[0])
        tracks.changeVolume(2)
        val edits = current.edits
        scope.advanceTimeBy(5_000)
        run()
        assertTrue(safety.readText().contains("edit=volume "))
        launch()
        tracks.continueWork()
        run()
        assertEquals(edits, current.edits)
    }

    // With projects

    @Test
    fun aSaveLeavesItOpenAndUndoStillReadsNoFile() {
        openTool()
        val shared = volume.shared!!
        select(volume.sounds[0])
        tracks.changeVolume(2)
        save("Jam")
        assertEquals("Jam", state.project)
        assertEquals(Tool.Volume, state.tool)
        tracks.changeVolume(1)
        undo()
        undo()
        assertTrue(current.edits.isEmpty())
        assertEquals(shared, volume.shared!!, 0f)
        assertEquals(1, engine.loudnessReads.size)
    }

    @Test
    fun saveThisSoundIsAsAnOpening() {
        open()
        save("Jam")
        openVolume()
        select(volume.sounds[0])
        tracks.changeVolume(-6)
        tracks.saveSound(replace = true, copyName = "")
        assertEquals("open until it is done", Tool.Volume, state.tool)
        run()
        assertEquals(Tool.Volume, state.tool)
        assertEquals("Jam", state.savedAs)
        assertTrue(current.edits.isEmpty())
        assertEquals(2, engine.loudnessReads.size)
        assertEquals(current.recording.file, engine.loudnessReads.last().file)
        assertEquals(0, volume.changedBy)
        assertFalse(volume.finding)
        undo()
        assertEquals(1, current.edits.size)
        assertEquals("the sound of before is read again", 3, engine.loudnessReads.size)
    }
}

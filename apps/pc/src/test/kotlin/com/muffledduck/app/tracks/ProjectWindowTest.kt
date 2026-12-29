package com.muffledduck.app.tracks

import com.muffledduck.app.fakes.FakeBeatEngine
import com.muffledduck.app.fakes.FakeDisk
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeTrackEngine
import com.muffledduck.app.model.Autotune
import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.MusicalKey
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.model.TimeLine
import com.muffledduck.app.projects.Disk
import com.muffledduck.app.projects.OwnedFile
import com.muffledduck.app.projects.ProjectDocument
import com.muffledduck.app.projects.ProjectText
import com.muffledduck.app.projects.ProjectsProblem
import com.muffledduck.app.projects.ReadText
import com.muffledduck.app.projects.SavedPoint
import com.muffledduck.app.projects.SavedSection
import com.muffledduck.app.projects.SoundRef
import com.muffledduck.app.projects.SystemDisk
import com.muffledduck.app.projects.TextKind
import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.TakePhase
import com.muffledduck.app.ui.TestApp
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import java.util.Random
import kotlin.math.roundToLong
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val GUITAR = "guitar_E2"
private const val SAX = "sax solo"
private const val DRUMS = "drums"
private const val RATE = 48_000L
private const val SECOND = TICKS_PER_SECOND.toLong()
private const val FRAMES_OF_2_S = 2 * RATE

/**
 * The window and its projects (ADR 0015): save, open, leave and the safety copy, with the real store on real files and
 * fake engines. The audio-control thread is a test dispatcher; the safety copy's thread runs at once.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProjectWindowTest private constructor(private val window: TestAppWindow) : AppWindow by window {
    constructor() : this(TestAppWindow())

    @get:Rule
    override val temporary = window.temporary

    /** The real disk, with what a test makes fail or large. */
    private class Faults(private val real: Disk = SystemDisk()) : Disk {
        val operations = mutableListOf<String>()
        var failing: (String) -> Boolean = { false }

        /** A copy that only takes the length of its source, in two pieces. */
        var sparseCopies = false

        private fun step(operation: String) {
            operations.add(operation)
            if (failing(operation)) {
                throw IOException("No space left on device")
            }
        }

        override fun makeFolder(folder: File) = step("makeFolder ${folder.name}").also { real.makeFolder(folder) }

        override fun copy(from: File, to: File, onBytes: (Long) -> Unit) {
            step("copy ${from.name} ${to.name}")
            if (sparseCopies) {
                RandomAccessFile(to, "rw").use { it.setLength(from.length()) }
                onBytes(from.length() / 2)
                onBytes(from.length() - from.length() / 2)
            } else {
                real.copy(from, to, onBytes)
            }
        }

        override fun write(file: File, bytes: ByteArray) = step("write ${file.name}").also { real.write(file, bytes) }

        override fun sync(file: File) = step("sync ${file.name}").also { real.sync(file) }

        override fun syncFolder(folder: File) =
            step("syncFolder ${folder.name}").also { real.syncFolder(folder) }

        override fun replace(from: File, to: File) =
            step("replace ${from.name} ${to.name}").also { real.replace(from, to) }

        override fun rename(from: File, to: File) =
            step("rename ${from.name} ${to.name}").also { real.rename(from, to) }

        override fun delete(file: File) = step("delete ${file.name}").also { real.delete(file) }
    }

    private val disk = Faults()

    /** Null: the engine that finds nothing. */
    private var beats: BeatEngine? = null

    /** The percentages the window showed. */
    private val percentages = mutableListOf<Int?>()

    private lateinit var guitar: Recording
    private lateinit var sax: Recording
    private lateinit var drums: Recording

    @Before
    fun setUp() {
        writeRecordings(GUITAR, SAX, DRUMS)
        start()
    }

    /** A new start of the app, on the same files, some of which may be gone. */
    private fun startAgain() {
        launch()
        lines.clear()
    }

    /** A new start of the app, on the same files. */
    private fun start() {
        launch()
        guitar = recording(GUITAR)
        sax = recording(SAX)
        drums = recording(DRUMS)
        lines.clear()
    }

    private fun launch() {
        launchWithoutRunning()
        run()
    }

    /** The start is asked, and nothing of it has happened yet. */
    private fun launchWithoutRunning() {
        startApp(
            withProjects = true, beatEngine = beats, disk = disk,
            afterPost = { percentages.add(state.savingPercent) },
        )
    }

    private fun open(recording: Recording = guitar) {
        tracks.open(recording)
        run()
    }

    private fun add(vararg recordings: Recording) {
        addTracks(*recordings)
    }

    private fun change(db: Int = -3) {
        tracks.setLevel(current.id, db)
        run()
    }

    private fun leave() {
        tracks.leave()
        run()
    }

    private fun answer(answer: Answer) {
        tracks.answer(answer)
        run()
    }

    private fun save() {
        tracks.save()
        run()
    }

    private fun saveAs(name: String) {
        tracks.saveAs()
        run()
        tracks.saveNamed(name)
        run()
    }

    /** The first save of the window, under [name]. */
    private fun saveFirst(name: String = "Jam") {
        save()
        tracks.saveNamed(name)
        run()
    }

    private fun openProject(name: String = "Jam") {
        tracks.openProject(name)
        run()
    }

    private fun projectFile(name: String = "Jam") = File(File(projects, name), "project.muffledduck")

    private fun document(name: String = "Jam") =
        (ProjectText.read(projectFile(name).readBytes(), TextKind.Project) as ReadText.Read).document

    private fun copyDocument() =
        (ProjectText.read(safety.readBytes(), TextKind.Unsaved) as ReadText.Read).document

    private fun projectFiles(name: String = "Jam") = File(projects, name).list()!!.sorted()

    private fun names() = controllers.projects.state.value.projects.orEmpty().map { it.name }

    private fun assertClosed() {
        assertTrue(state.tracks.isEmpty())
        assertNull(state.question)
        assertNull(state.naming)
    }

    /** A project "Jam" of the guitar and the sax, and the window closed. */
    private fun savedJam() {
        open()
        add(sax)
        saveFirst()
        leave()
        assertClosed()
    }

    // The first save

    @Test
    fun aRecordingOpenedExportedAndClosedMakesNoProjectAndAsksNothing() {
        open()
        tracks.export("cut", false)
        run()
        leave()
        assertClosed()
        assertFalse(projects.exists())
        assertFalse(safety.exists())
    }

    @Test
    fun theFirstSaveAsksTheNameAndCopiesTheSounds() {
        open()
        add(sax)
        assertTrue(state.canSave)
        assertFalse(state.canSaveAs)
        save()
        val naming = checkNotNull(state.naming)
        assertEquals(GUITAR, naming.proposed)
        assertEquals(2, naming.soundCount)
        assertEquals(guitar.sizeBytes + sax.sizeBytes, naming.bytes)
        assertNull(naming.then)
        assertFalse("the dialog is open", state.ready)

        tracks.saveNamed("Jam")
        assertTrue(state.saving)
        assertFalse(state.ready)
        run()

        assertFalse(state.saving)
        assertNull(state.naming)
        assertEquals("Jam", state.project)
        assertEquals("Jam", state.savedAs)
        assertNull(state.problem)
        assertFalse(state.unsaved)
        assertFalse(state.canSave)
        assertTrue(state.canSaveAs)
        assertEquals(listOf(GUITAR, SAX), state.projectSounds.map { it.name })
        assertEquals(state.projectSounds, state.tracks.map { it.recording })
        assertTrue(state.tracks.all { it.recording.file.parentFile == File(projects, "Jam") })
        assertArrayEquals(guitar.file.readBytes(), state.tracks[0].recording.file.readBytes())
        assertEquals(listOf("Jam"), names())
        assertFalse("nothing left to lose", safety.exists())
        assertTrue("no percentage for a short save", percentages.all { it == null })
    }

    @Test
    fun aNameThatIsUsedReservedForbiddenOrKeptByTheUsersFilesIsRefused() {
        savedJam()
        File(projects, "Mine").mkdirs()
        File(projects, "Mine/notes.txt").writeText("mine")
        File(projects, "Empty").mkdirs()
        open(drums)
        save()
        val naming = checkNotNull(state.naming)
        assertTrue("$naming", naming.taken.containsAll(listOf("Jam", "Mine")))
        assertFalse("an empty folder is used", "Empty" in naming.taken)
        for (name in listOf("", "  ", "a/b", "nul", "jam", "MINE")) {
            tracks.saveNamed(name)
            run()
            assertNotNull(name, state.naming)
            assertFalse(name, state.saving)
        }
        assertEquals(listOf("Jam"), names())
        tracks.saveNamed("Empty")
        run()
        assertEquals("Empty", state.project)
    }

    @Test
    fun theProposedNameIsTheFirstTracksAndFreeAmongTheFolders() {
        open()
        saveFirst(GUITAR)
        leave()
        open()
        save()
        assertEquals("$GUITAR (2)", state.naming!!.proposed)
    }

    @Test
    fun aCancelledNameLeavesEverything() {
        open()
        change()
        save()
        tracks.cancelNaming()
        run()
        assertNull(state.naming)
        assertEquals(1, state.tracks.size)
        assertNull(state.project)
        assertFalse(projects.exists())
        assertEquals(-3, current.levelDb)
    }

    @Test
    fun aFolderMadeMeanwhileMakesTheSaveFail() {
        open()
        change()
        save()
        File(projects, "Jam").mkdirs()
        File(projects, "Jam/notes.txt").writeText("mine")
        tracks.saveNamed("Jam")
        run()
        assertEquals(TracksProblem.NotSaved, state.problem)
        assertNull(state.project)
        assertEquals(listOf("notes.txt"), projectFiles())
        assertTrue(safety.exists())
    }

    // Two taps

    @Test
    fun twoTapsMakeOneSave() {
        open()
        tracks.save()
        tracks.save()
        tracks.saveAs()
        run()
        tracks.saveNamed("Jam")
        tracks.saveNamed("Jam 2")
        tracks.save()
        run()
        change()
        tracks.save()
        tracks.save()
        run()
        assertEquals(listOf("Jam"), names())
        assertEquals(2, disk.operations.count { it == "write save.muffledduck" })
    }

    // Undo and the project's sounds

    @Test
    fun undoKeepsTheSoundsOfTheProject() {
        savedJam()
        openProject()
        tracks.remove(state.tracks[1].id)
        save()
        leave()
        openProject()
        assertEquals("unused, and kept", listOf(GUITAR, SAX), state.projectSounds.map { it.name })

        change()
        tracks.undo()
        run()
        assertEquals(listOf(GUITAR, SAX), state.projectSounds.map { it.name })
        change(-6)
        save()
        leave()

        assertEquals(listOf("$GUITAR.wav", "project.muffledduck", "$SAX.wav"), projectFiles())
        assertEquals(listOf(GUITAR, SAX), document().sounds.map { it.name })
        assertEquals(emptyList<OwnedFile>(), document().leftovers)
    }

    @Test
    fun undoGoesBackToTheFirstStepAfterASaveAndTheChangesShow() {
        open()
        add(sax)
        change()
        saveFirst()
        assertFalse(state.unsaved)
        tracks.undo()
        run()
        assertEquals(0, current.levelDb)
        assertTrue(state.unsaved)
        tracks.undo()
        run()
        assertEquals(1, state.tracks.size)
        assertEquals(File(projects, "Jam"), current.recording.file.parentFile)
        assertFalse(state.canUndo)
    }

    @Test
    fun saveIsPossibleExactlyWhenTheTracksDifferFromTheLastSave() {
        savedJam()
        openProject()
        assertFalse(state.canSave)
        change()
        assertTrue(state.canSave)
        tracks.undo()
        run()
        assertFalse(state.canSave)
        tracks.setMuted(current.id, true)
        run()
        assertTrue(state.canSave)
        save()
        assertFalse(state.canSave)
        assertTrue(document().tracks[0].muted)
    }

    // Recordings (AC5)

    @Test
    fun afterASaveTheRecordingsOfTheTracksAreFreeAndARemovedOneStaysLocked() {
        open()
        add(sax, drums)
        tracks.remove(state.tracks[2].id)
        assertEquals(setOf(guitar.file, sax.file, drums.file), tracks.used.value)
        saveFirst()
        assertTrue(drums.file in tracks.used.value)
        assertFalse(guitar.file in tracks.used.value)
        assertFalse(sax.file in tracks.used.value)
        record.delete(guitar)
        record.delete(drums)
        run()
        assertFalse(guitar.file.exists())
        assertTrue(drums.file.exists())
        tracks.play()
        run()
        assertTrue(state.playing)
        assertNull(state.problem)
    }

    // Save fails

    @Test
    fun aSaveThatFailsLeavesTheWindowTheLastSaveAndTheSafetyCopy() {
        savedJam()
        val before = projectFile().readBytes()
        openProject()
        change()
        pass(1_000)
        val tracksBefore = state.tracks
        disk.failing = { it == "replace project.muffledduck.saving project.muffledduck" }
        save()
        assertEquals(TracksProblem.NotSaved, state.problem)
        assertFalse(state.saving)
        assertNull(state.savedAs)
        assertEquals(tracksBefore, state.tracks)
        assertTrue(state.unsaved)
        assertArrayEquals(before, projectFile().readBytes())
        assertEquals(-3, copyDocument().tracks[0].levelDb)
        assertEquals(listOf("Jam"), names())
        disk.failing = { false }
        save()
        assertNull(state.problem)
        assertFalse(safety.exists())
    }

    @Test
    fun aFailedFirstSaveShowsNoProjectAndTheListIsReadAgain() {
        open()
        change()
        disk.failing = { it.startsWith("copy ") }
        saveFirst()
        assertEquals(TracksProblem.NotSaved, state.problem)
        assertNull(state.project)
        assertEquals(guitar, current.recording)
        assertEquals(emptyList<String>(), names())
        assertTrue(safety.exists())
    }

    @Test
    fun aSoundThatFailsWhileItIsCopiedIsNamed() {
        open()
        add(sax)
        sax.file.delete()
        sax.file.mkdirs()
        saveFirst()
        assertEquals(TracksProblem.SoundGone(SAX), state.problem)
        assertNull(state.project)
    }

    @Test
    fun aMissingSoundIsSavedAroundAndNamed() {
        open()
        add(sax)
        sax.file.delete()
        save()
        assertEquals("what is not there is not copied", 1, state.naming!!.soundCount)
        tracks.saveNamed("Jam")
        run()
        assertEquals("Jam", state.savedAs)
        assertEquals(TracksProblem.SoundGone(SAX), state.problem)
        assertEquals(2, document().tracks.size)
    }

    // The questions (AC10)

    @Test
    fun withoutAProjectAndSomethingToLoseSaveDontSaveOrCancel() {
        open()
        change()
        leave()
        assertEquals(Question.Leave(null, Target.Close), state.question)
        answer(Answer.Cancel)
        assertNull(state.question)
        assertEquals(1, state.tracks.size)

        leave()
        answer(Answer.DontSave)
        assertClosed()
        assertFalse(safety.exists())
        assertFalse(projects.exists())
    }

    @Test
    fun saveInTheQuestionAsksTheNameThenCloses() {
        open()
        change()
        leave()
        answer(Answer.Save)
        assertNull(state.question)
        assertEquals(Target.Close, state.naming!!.then)
        tracks.cancelNaming()
        run()
        assertEquals("a cancelled name leaves the window", 1, state.tracks.size)
        assertNull(state.naming)

        leave()
        answer(Answer.Save)
        tracks.saveNamed("Jam")
        run()
        assertClosed()
        assertEquals(listOf("Jam"), names())
        assertFalse(safety.exists())
    }

    @Test
    fun saveInTheQuestionThatFailsLeavesTheWindow() {
        open()
        change()
        leave()
        answer(Answer.Save)
        disk.failing = { it.startsWith("copy ") }
        tracks.saveNamed("Jam")
        run()
        assertEquals(TracksProblem.NotSaved, state.problem)
        assertEquals(1, state.tracks.size)
        assertNull(state.question)
        assertEquals(-3, current.levelDb)
        assertTrue(safety.exists())

        disk.failing = { false }
        save()
        tracks.saveNamed("Jam")
        run()
        assertEquals("what was to come is dropped", 1, state.tracks.size)
    }

    @Test
    fun aProjectWithoutChangesClosesAtOnceAndEditAsksToAddOrClose() {
        savedJam()
        openProject()
        leave()
        assertClosed()

        openProject()
        open(drums)
        assertEquals(Question.OpenAnother(drums, canAdd = true), state.question)
        answer(Answer.Close)
        assertNull(state.question)
        assertNull(state.project)
        assertEquals(listOf(DRUMS), state.tracks.map { it.recording.name })
    }

    @Test
    fun aProjectWithChangesAsksToSaveThem() {
        savedJam()
        openProject()
        change()
        leave()
        assertEquals(Question.Leave("Jam", Target.Close), state.question)
        answer(Answer.Cancel)
        assertEquals(2, state.tracks.size)

        leave()
        answer(Answer.DontSave)
        assertClosed()
        assertEquals(0, document().tracks[0].levelDb)
        assertFalse(safety.exists())

        openProject()
        change()
        leave()
        answer(Answer.Save)
        assertNull("the project has a name", state.naming)
        assertClosed()
        assertEquals(-3, document().tracks[0].levelDb)
    }

    @Test
    fun removingTheLastTrackOfAChangedProjectIsLeaving() {
        open()
        saveFirst()
        change()
        tracks.remove(current.id)
        assertEquals(Question.Leave("Jam", Target.Close), state.question)
        assertEquals(1, state.tracks.size)
    }

    @Test
    fun closeThemAsksWhenSomethingWouldBeLostAndThenOpens() {
        savedJam()
        openProject()
        change()
        open(drums)
        answer(Answer.Close)
        assertEquals(Question.Leave("Jam", Target.Sound(drums)), state.question)
        answer(Answer.Cancel)
        assertEquals("Jam", state.project)
        assertEquals(2, state.tracks.size)

        open(drums)
        answer(Answer.Close)
        answer(Answer.Save)
        assertEquals(listOf(DRUMS), state.tracks.map { it.recording.name })
        assertNull(state.project)
        assertEquals(-3, document().tracks[0].levelDb)

        change()
        open(guitar)
        answer(Answer.Close)
        answer(Answer.DontSave)
        assertEquals(listOf(GUITAR), state.tracks.map { it.recording.name })
    }

    @Test
    fun closeThemWithoutAProjectSavesUnderAProposedNameThenOpens() {
        open()
        change()
        open(sax)
        answer(Answer.Close)
        assertEquals(Question.Leave(null, Target.Sound(sax)), state.question)
        answer(Answer.Save)
        assertEquals(Target.Sound(sax), state.naming!!.then)
        tracks.saveNamed("Jam")
        run()
        assertEquals(listOf(SAX), state.tracks.map { it.recording.name })
        assertEquals(listOf("Jam"), names())
    }

    @Test
    fun anotherProjectAsksFirstWhenSomethingWouldBeLost() {
        savedJam()
        open(drums)
        change()
        openProject()
        assertEquals(Question.Leave(null, Target.Project("Jam")), state.question)
        answer(Answer.DontSave)
        assertEquals("Jam", state.project)
        assertEquals(2, state.tracks.size)
    }

    @Test
    fun aTakeDropsTheQuestionTheNameAndWhatWasToCome() {
        open()
        change()
        leave()
        record.record()
        assertNull(state.question)
        record.stop()
        run()
        assertEquals(1, state.tracks.size)

        leave()
        tracks.answer(Answer.Save)
        record.record()
        run()
        assertNull("asked before the take, answered during it", state.naming)
        record.stop()
        run()
        assertNull(state.naming)

        save()
        record.record()
        assertNull(state.naming)
        record.stop()
        run()
        assertEquals(1, state.tracks.size)
        assertNull(state.project)
    }

    // What a save uses

    @Test
    fun duringASaveNothingElseHappensAndRecordWaitsBehindIt() {
        open()
        add(sax)
        change()
        save()
        tracks.saveNamed("Jam")
        assertTrue(state.saving)
        assertFalse(controllers.canEdit())
        val shown = state.copy()

        // Without running the audio-control thread: the save waits there.
        tracks.leave()
        controllers.edit(drums)
        tracks.open(drums)
        tracks.openProject("x")
        tracks.openPicker()
        tracks.export("Mix", false)
        tracks.save()
        tracks.saveAs()
        tracks.remove(current.id)
        tracks.undo()
        tracks.setMuted(current.id, true)
        record.delete(guitar)
        record.rename(sax, "other")
        assertEquals(shown, state)

        record.record()
        assertEquals(TakePhase.Starting, record.state.value.phase)
        run()

        assertEquals("Jam", state.project)
        assertTrue(guitar.file.exists())
        assertTrue(sax.file.exists())
        assertEquals(2, document().tracks.size)
        assertEquals(1, recorder.starts)
        record.stop()
        run()
    }

    @Test
    fun anImportThatEndsDuringASaveOnlyAppearsInTheList() {
        open()
        save()
        tracks.saveNamed("Jam")
        tracks.imported(drums)
        run()
        assertEquals(1, state.tracks.size)
        assertEquals("Jam", state.project)
    }

    @Test
    fun aLongSaveShowsHowFarItIs() {
        disk.sparseCopies = true
        open()
        RandomAccessFile(guitar.file, "rw").use { it.setLength(400_000_000) }
        saveFirst()
        assertEquals("Jam", state.project)
        assertTrue("$percentages", percentages.containsAll(listOf(0, 50, 100)))
        assertNull(state.savingPercent)
    }

    // The safety copy

    @Test
    fun theSafetyCopyFollowsEachChangeWithinASecond() {
        open()
        add(sax)
        assertFalse("not yet", safety.exists())
        pass(1_000)
        assertEquals(2, copyDocument().tracks.size)
        change()
        pass(999)
        assertEquals(0, copyDocument().tracks[1].levelDb)
        pass(1)
        assertEquals(-3, copyDocument().tracks[1].levelDb)
        assertNull(copyDocument().project)
        tracks.undo()
        run()
        pass(1_000)
        assertEquals(0, copyDocument().tracks[1].levelDb)
        tracks.undo()
        run()
        assertFalse("nothing left to lose", safety.exists())
    }

    @Test
    fun theSafetyCopyNamesTheProjectAndTheAppInTheBackgroundWritesItAtOnce() {
        savedJam()
        openProject()
        pass(1_000)
        assertFalse(safety.exists())
        change()
        controllers.setForeground(false)
        assertEquals("Jam", copyDocument().project)
        assertTrue(controllers.awaitSafetyCopy(1_000))
        tracks.undo()
        run()
        assertFalse(safety.exists())
    }

    @Test
    fun exportedSinceTheLastChangeIsNothingToLose() {
        open()
        change()
        pass(1_000)
        assertTrue(safety.exists())
        tracks.export("cut", false)
        run()
        assertFalse(safety.exists())
    }

    @Test
    fun aSaveOfAChangeNotWrittenYetWritesTheCopyBeforeItBegins() {
        savedJam()
        openProject()
        change()
        disk.failing = { it.startsWith("write save") }
        save()
        assertEquals(-3, copyDocument().tracks[0].levelDb)
    }

    // A waiting copy at the start (06 answers it)

    @Test
    fun aWaitingCopyIsLeftAsItIsByTheStartAndByAskingAndItsProjectIsNotTidied() {
        savedJam()
        openProject()
        change()
        pass(1_000)
        val waiting = safety.readBytes()
        // A leftover of the project that the copy names, as a Replace would leave it.
        val leftover = File(File(projects, "Jam"), "old.wav").apply { writeText("made by the app") }
        val made = OwnedFile("old.wav", leftover.length(), leftover.lastModified())
        val written = document().copy(leftovers = listOf(made))
        projectFile().writeBytes(ProjectText.write(written, TextKind.Project))

        start()
        assertEquals("Jam", controllers.projects.state.value.waiting?.name)
        assertEquals(2, controllers.projects.state.value.waiting?.tracks)
        assertTrue(leftover.exists())
        openProject()
        assertTrue(state.tracks.isEmpty())
        answer(Answer.Cancel)
        open(drums)
        pass(2_000)
        controllers.setForeground(false)
        assertArrayEquals(waiting, safety.readBytes())
        assertTrue("not while the copy waits", leftover.exists())
    }

    /** No window, so no save, can take the name before the work is answered; after it, the window has no project. */
    @Test
    fun theNameThatTheWaitingWorkNeedsCannotBeTakenThoughItsFolderIsGone() {
        savedJam()
        openProject()
        change()
        pass(1_000)
        File(projects, "Jam").deleteRecursively()
        start()
        open(drums)
        save()
        assertNull(state.naming)
        assertTrue(state.tracks.isEmpty())
        assertFalse(projects.list().orEmpty().isNotEmpty())
    }

    /** It is not offered, and this run has no business with it before it has work of its own to keep. */
    @Test
    fun aCopyOfANewerVersionIsLeftUntilAChangeReplacesIt() {
        open()
        change()
        pass(1_000)
        val newer = safety.readText().replace("version=1", "version=99")
        safety.writeText(newer)

        start()
        assertNull(controllers.projects.state.value.waiting)
        open()
        leave()
        assertEquals(newer, safety.readText())
        open()
        change()
        tracks.undo()
        run()
        pass(2_000)
        assertEquals("undone before it was written", newer, safety.readText())

        change(-6)
        pass(1_000)
        assertEquals(-6, copyDocument().tracks[0].levelDb)
        leave()
        answer(Answer.DontSave)
        assertFalse(safety.exists())
    }

    // The name is asked

    @Test
    fun aTakeThatArrivesWhileTheNamesAreReadOpensNoDialog() {
        open()
        tracks.save()
        record.record()
        run()
        assertNull(state.naming)
        record.stop()
        run()
        assertNull(state.naming)
        assertFalse("${state}", state.busy)
    }

    @Test
    fun aQuestionThatArrivesWhileTheNamesAreReadStaysAlone() {
        open()
        change()
        tracks.save()
        tracks.leave()
        run()
        assertEquals(Question.Leave(null, Target.Close), state.question)
        assertNull(state.naming)
        answer(Answer.Cancel)
        assertTrue(state.ready)
    }

    @Test
    fun anotherSoundOpenedOverTheDialogOfTheNameClosesIt() {
        open()
        save()
        tracks.open(sax)
        assertNull(state.naming)
        tracks.saveNamed("Jam")
        run()
        assertEquals(sax.file, current.recording.file)
        assertNull(state.project)
        assertFalse(projects.exists())
    }

    // Undo and a sound that did not open

    @Test
    fun undoSaysNothingOfASoundThatTheStepDoesNotChange() {
        savedJam()
        File(File(projects, "Jam"), "$SAX.wav").delete()
        openProject()
        val flat = state.shapes.getValue(state.tracks[1].id)

        change()
        tracks.undo()
        run()
        assertNull(state.problem)
        assertEquals(0, current.levelDb)

        tracks.select(FrameRange(0, RATE / 10))
        tracks.apply(EditKind.FadeIn)
        run()
        tracks.undo()
        run()
        assertNull(state.problem)
        assertTrue(flat === state.shapes.getValue(state.tracks[1].id))

        // The step that brings it back does concern it.
        tracks.remove(state.tracks[1].id)
        run()
        tracks.undo()
        run()
        assertEquals(TracksProblem.SoundGone(SAX), state.problem)
        assertEquals(2, state.tracks.size)
    }

    @Test
    fun duringATakeNothingIsSavedOrOpened() {
        savedJam()
        openProject()
        change()
        record.record()
        run()
        tracks.save()
        tracks.saveAs()
        tracks.openProject("Jam")
        controllers.projects.delete(controllers.projects.state.value.projects!!.single())
        run()
        assertNull(state.naming)
        assertFalse(state.saving)
        assertFalse(state.opening)
        assertEquals(0, document().tracks[0].levelDb)
        record.stop()
        run()
    }

    /** The question is asked while an edit is worked out, which then changes nothing. */
    @Test
    fun saveWithNothingToSaveAfterAllGoesOn() {
        savedJam()
        openProject()
        tracks.select(FrameRange(0, RATE))
        engine.editSucceeds = false
        tracks.apply(EditKind.FadeIn)
        tracks.leave()
        assertEquals(Question.Leave("Jam", Target.Close), state.question)
        tracks.answer(Answer.Save)
        assertNotNull("not while the edit is worked out", state.question)
        run()
        answer(Answer.Save)
        assertClosed()
        assertEquals("only the save of savedJam", 1, disk.operations.count { it == "write save.muffledduck" })
    }

    @Test
    fun aCopyThatASaveHasAlreadyIsDeletedAtTheStart() {
        open()
        change()
        pass(1_000)
        val old = safety.readBytes()
        saveFirst()
        safety.writeBytes(old)
        start()
        assertFalse(safety.exists())
        assertNull(controllers.projects.state.value.waiting)
    }

    @Test
    fun theStartRecoversTheProjectsAndListsThem() {
        savedJam()
        File(File(projects, "Jam"), "new-1.wav.saving").writeText("cut")
        File(File(projects, "Jam"), "save.muffledduck").writeBytes(ProjectText.writeJournal(emptyList()))
        start()
        assertEquals(listOf("Jam"), names())
        assertEquals(listOf("$GUITAR.wav", "project.muffledduck", "$SAX.wav"), projectFiles())
    }

    // Closing tidies

    @Test
    fun closingTheWindowDeletesTheLeftoversOfTheProjectOnceTheCopyIsGone() {
        savedJam()
        val leftover = File(File(projects, "Jam"), "old.wav").apply { writeText("made by the app") }
        val made = OwnedFile("old.wav", leftover.length(), leftover.lastModified())
        val written = document().copy(leftovers = listOf(made))
        projectFile().writeBytes(ProjectText.write(written, TextKind.Project))
        openProject()
        change()
        save()
        assertTrue("Undo may need it", leftover.exists())

        change(-6)
        pass(1_000)
        disk.failing = { it.endsWith(" unsaved.muffledduck") }
        leave()
        answer(Answer.DontSave)
        assertTrue("the copy is not gone", leftover.exists())

        disk.failing = { false }
        openProject()
        change(-9)
        save()
        leave()
        assertFalse(leftover.exists())
        assertEquals(listOf("Jam"), names())
    }

    // Save as

    @Test
    fun saveAsMakesAProjectWithItsOwnCopiesAndLeavesTheFirst() {
        savedJam()
        val first = projectFile().readBytes()
        openProject()
        change()
        saveAs("Jam bis")
        assertEquals("Jam bis", state.project)
        assertArrayEquals(first, projectFile().readBytes())
        assertTrue(state.tracks.all { it.recording.file.parentFile == File(projects, "Jam bis") })
        assertEquals(listOf("Jam", "Jam bis"), names().sorted())
        assertFalse(safety.exists())
    }

    // Opening

    @Test
    fun aProjectOpensAsItWasSaved() {
        open()
        add(sax)
        tracks.select(FrameRange(RATE, 3 * RATE))
        tracks.apply(EditKind.FadeIn)
        run()
        change(-6)
        tracks.moveTo(current.id, 2 * SECOND)
        tracks.setMuted(state.tracks[0].id, true)
        saveFirst()
        val saved = state.tracks
        leave()

        tracks.openProject("Jam")
        assertTrue(state.opening)
        run()

        assertFalse(state.opening)
        assertEquals("Jam", state.project)
        assertEquals(saved.map { it.copy(id = 0) }, state.tracks.map { it.copy(id = 0) })
        assertEquals(state.tracks[0].id, state.currentId)
        assertEquals(0L, tracks.cursor.value)
        assertEquals(FrameRange(0, state.whole), state.view)
        assertFalse(state.canUndo)
        assertFalse(state.unsaved)
        assertTrue(state.cannotOpen.isEmpty())
        assertEquals(2, state.shapes.size)
    }

    @Test
    fun aSoundThatIsMissingOpensFlatIsKeptAndComesBack() {
        savedJam()
        val file = File(File(projects, "Jam"), "$SAX.wav")
        val bytes = file.readBytes()
        val modified = file.lastModified()
        file.delete()

        openProject()

        assertEquals(listOf(SAX), state.cannotOpen)
        val sound = state.tracks[1]
        assertEquals(10 * RATE, sound.numFrames)
        assertTrue(state.shapes.getValue(sound.id).all { it == 0f })
        tracks.play()
        run()
        assertEquals(TracksProblem.SoundGone(SAX), state.problem)
        assertFalse(state.playing)
        tracks.export("Mix", false)
        run()
        assertEquals(TracksProblem.SoundGone(SAX), state.problem)
        assertFalse(File(folder, "Mix.wav").exists())

        change()
        save()
        assertEquals("Jam", state.savedAs)
        assertEquals(TracksProblem.SoundGone(SAX), state.problem)
        assertEquals(2, document().tracks.size)
        leave()

        file.writeBytes(bytes)
        file.setLastModified(modified)
        openProject()
        assertTrue(state.cannotOpen.isEmpty())
    }

    @Test
    fun aSoundOfAnotherLengthOrRateIsNeitherPlayedNorExported() {
        savedJam()
        val file = File(File(projects, "Jam"), "$SAX.wav")
        engine.formats[file] = FakeTrackEngine.Format(48_000, 5 * RATE)
        openProject()
        assertEquals(listOf(SAX), state.cannotOpen)
        assertEquals(10 * RATE, state.tracks[1].numFrames)
        tracks.choose(state.tracks[1].id)
        tracks.setOnly(true)
        tracks.play()
        run()
        assertEquals(TracksProblem.SoundGone(SAX), state.problem)
        assertNull(player.file)

        leave()
        engine.formats[file] = FakeTrackEngine.Format(44_100, 10 * RATE)
        openProject()
        assertEquals(listOf(SAX), state.cannotOpen)
    }

    @Test
    fun aLinkIsNeverOpened() {
        savedJam()
        val file = File(File(projects, "Jam"), "$SAX.wav")
        val elsewhere = File(temporary.root, "elsewhere.wav")
        FakeRecorderEngine.writeWav(elsewhere, 10_000)
        file.delete()
        assumeTrue(runCatching { Files.createSymbolicLink(file.toPath(), elsewhere.toPath()) }.isSuccess)
        openProject()
        assertEquals(listOf(SAX), state.cannotOpen)
        engine.reads.clear()
        change()
        tracks.choose(state.tracks[1].id)
        tracks.select(FrameRange(0, RATE))
        tracks.apply(EditKind.FadeIn)
        run()
        tracks.undo()
        run()
        tracks.openPicker()
        tracks.toggle(state.projectSounds[1])
        tracks.addPicked()
        run()
        assertTrue("${engine.reads}", engine.reads.none { it.file == file })
    }

    /** A link or a missing sound that no track of the project uses is in the picker all the same. */
    @Test
    fun anUnusedSoundThatCannotBeOpenedIsNotOpenedFromThePicker() {
        savedJam()
        openProject()
        tracks.remove(state.tracks[1].id)
        save()
        leave()
        val file = File(File(projects, "Jam"), "$SAX.wav")
        file.delete()
        openProject()
        assertTrue("no track uses it", state.cannotOpen.isEmpty())
        engine.reads.clear()
        // Whatever is at its name by now is not opened: it was not looked at.
        FakeRecorderEngine.writeWav(file, 10_000)
        add(state.projectSounds[1])
        assertEquals(1, state.tracks.size)
        assertEquals(listOf(SAX), state.cannotOpen)
        assertTrue("${engine.reads}", engine.reads.none { it.file == file })
    }

    @Test
    fun aSoundThatCannotBeOpenedStaysSoAfterSaveAs() {
        savedJam()
        File(File(projects, "Jam"), "$SAX.wav").delete()
        openProject()
        saveAs("Jam bis")
        assertEquals("Jam bis", state.project)
        engine.reads.clear()
        tracks.choose(state.tracks[1].id)
        tracks.setOnly(true)
        tracks.play()
        run()
        assertEquals(TracksProblem.SoundGone(SAX), state.problem)
        assertFalse(state.playing)
    }

    @Test
    fun aTakeDuringASaveKeepsTheWindowThatWasToClose() {
        open()
        change()
        leave()
        answer(Answer.Save)
        tracks.saveNamed("Jam")
        record.record()
        run()
        record.stop()
        run()
        assertEquals("Jam", state.project)
        assertEquals(1, state.tracks.size)
    }

    /** Nothing that the store should not throw leaves the window waiting for ever. */
    @Test
    fun aReadingThatThrowsEndsTheOpening() {
        savedJam()
        engine.onRead = { error("broken") }
        openProject()
        assertFalse(state.opening)
        assertEquals(listOf("Jam"), state.cannotOpen)
    }

    @Test
    fun aProjectThatIsGoneNewerOrDamagedSaysSoAndTheListIsReadAgain() {
        savedJam()
        projectFile().writeText("MuffledDuck project\nversion=99\nend\n")
        openProject()
        assertEquals(TracksProblem.ProjectNewer("Jam"), state.problem)
        assertFalse(state.opening)
        assertTrue(state.tracks.isEmpty())
        assertNull(controllers.projects.state.value.projects!!.single().tracks)

        File(projects, "Jam").deleteRecursively()
        openProject()
        assertEquals(listOf("Jam"), state.cannotOpen)
        assertEquals(emptyList<String>(), names())
    }

    @Test
    fun whatArrivesAfterTheWindowIsClosedChangesNothing() {
        savedJam()
        holdPosts = true
        tracks.openProject("Jam")
        run()
        tracks.leave()
        deliverPosts()
        assertClosed()
        assertNull(state.project)

        open()
        change()
        holdPosts = true
        tracks.save()
        run()
        tracks.leave()
        tracks.answer(Answer.DontSave)
        tracks.open(drums)
        deliverPosts()
        assertNull("the facts of the closed window", state.naming)
        assertEquals(listOf(DRUMS), state.tracks.map { it.recording.name })
        assertFalse(state.busy)
    }

    @Test
    fun theListCannotChangeWhileAWindowIsOpen() {
        savedJam()
        openProject()
        controllers.projects.delete(controllers.projects.state.value.projects!!.single())
        run()
        assertTrue(projectFile().exists())
        leave()
        controllers.projects.rename(controllers.projects.state.value.projects!!.single(), "Blues")
        run()
        assertEquals(listOf("Blues"), names())
        assertNull(controllers.projects.state.value.problem)
        assertFalse(controllers.projects.state.value.problem == ProjectsProblem.NotChanged)
    }

    @Test
    fun noLineOfTheLogHoldsANameOrAPath() {
        savedJam()
        File(File(projects, "Jam"), "$SAX.wav").delete()
        openProject()
        tracks.play()
        change()
        disk.failing = { it.startsWith("write ") }
        save()
        disk.failing = { false }
        save()
        assertTrue(lines.isNotEmpty())
        for (line in lines) {
            assertFalse(line, listOf(GUITAR, SAX, "Jam", temporary.root.path).any { it in line })
        }
    }

    // Waiting work

    /** A project "Jam" whose guitar was turned down and not saved, and a new start of the app. */
    private fun waitingJam() {
        savedJam()
        openProject()
        change()
        pass(1_000)
        start()
    }

    /** Work without a project: the guitar, turned down and not saved, and a new start of the app. */
    private fun waitingGuitar() {
        open()
        change()
        pass(1_000)
        start()
    }

    private fun continueWork() {
        tracks.continueWork()
        run()
    }

    private fun discardWork() {
        tracks.discardWork()
        run()
    }

    private val waiting get() = controllers.projects.state.value.waiting

    private fun entry(name: String = "Jam") = controllers.projects.state.value.projects!!.single { it.name == name }

    @Test
    fun continueGivesTheWorkBackInItsProjectAsNotSaved() {
        waitingJam()
        assertTrue(controllers.projects.isLocked(entry()))

        tracks.continueWork()
        assertTrue(state.opening)
        assertNotNull("until the window has the work", waiting)
        run()

        assertFalse(state.opening)
        assertNull(waiting)
        assertEquals("Jam", state.project)
        assertEquals(listOf(GUITAR, SAX), state.tracks.map { it.recording.name })
        assertEquals(listOf(-3, 0), state.tracks.map { it.levelDb }.sorted())
        assertEquals(listOf(GUITAR, SAX), state.projectSounds.map { it.name })
        assertTrue(state.tracks.all { it.recording.file.parentFile == File(projects, "Jam") })
        assertTrue(state.unsaved)
        assertTrue(state.canSave)
        assertFalse(state.canUndo)
        leave()
        assertEquals(Question.Leave("Jam"), state.question)
    }

    @Test
    fun afterContinueTheSafetyCopyFollowsAgain() {
        waitingJam()
        val before = copyDocument()
        continueWork()
        pass(1_000)
        assertEquals(before.work, copyDocument().work)
        assertEquals(before.revision, copyDocument().revision)
        change(-6)
        pass(1_000)
        assertTrue(-6 in copyDocument().tracks.map { it.levelDb })
        assertTrue(copyDocument().revision > before.revision)
        save()
        assertFalse(safety.exists())
        leave()
        assertClosed()
        start()
        assertNull(waiting)
    }

    @Test
    fun continuedWorkWithoutAProjectIsNeverNothingToLoseBeforeItIsSaved() {
        open()
        add(sax)
        tracks.remove(state.tracks[1].id)
        run()
        pass(1_000)
        start()
        continueWork()
        assertNull(state.project)
        assertEquals(1, state.tracks.size)
        assertFalse(state.canUndo)

        leave()
        assertEquals(Question.Leave(), state.question)
        answer(Answer.Cancel)
        tracks.open(drums)
        run()
        assertTrue("${state.question}", state.question is Question.OpenAnother)
        answer(Answer.Close)
        assertEquals(Question.Leave(then = Target.Sound(drums)), state.question)
        answer(Answer.Cancel)
        tracks.export("cut", false)
        run()
        leave()
        assertEquals("an export is not a save", Question.Leave(), state.question)
        answer(Answer.Cancel)
        pass(2_000)
        assertTrue(safety.exists())

        saveFirst()
        leave()
        assertClosed()
        assertFalse(safety.exists())
    }

    @Test
    fun theAppEndedAtAnyMomentOfContinueOffersTheWorkAgain() {
        waitingJam()
        val bytes = safety.readBytes()
        holdPosts = true
        tracks.continueWork()
        run()
        // Ended before the window has the work.
        posted.clear()
        holdPosts = false
        assertArrayEquals(bytes, safety.readBytes())
        start()
        assertEquals("Jam", waiting?.name)
        continueWork()
        // Ended before the copy is written again.
        start()
        assertEquals("Jam", waiting?.name)
        continueWork()
        assertEquals(listOf(-3, 0), state.tracks.map { it.levelDb }.sorted())
    }

    @Test
    fun aContinueThatIsLeftKeepsTheWork() {
        waitingJam()
        val bytes = safety.readBytes()
        holdPosts = true
        tracks.continueWork()
        run()
        tracks.leave()
        deliverPosts()
        assertClosed()
        pass(2_000)
        assertNotNull(waiting)
        assertArrayEquals(bytes, safety.readBytes())
        continueWork()
        assertEquals("Jam", state.project)
    }

    @Test
    fun twoContinuesOpenOnceAndNothingElseHappensMeanwhile() {
        waitingJam()
        val bytes = safety.readBytes()
        engine.reads.clear()
        tracks.continueWork()
        tracks.continueWork()
        tracks.discardWork()
        tracks.open(drums)
        tracks.openProject("Jam")
        assertNull(state.question)
        assertArrayEquals(bytes, safety.readBytes())
        run()
        assertEquals(2, engine.reads.size)
        assertEquals("Jam", state.project)
        tracks.continueWork()
        tracks.discardWork()
        run()
        assertEquals(2, state.tracks.size)
        assertTrue(safety.exists())
    }

    @Test
    fun duringATakeTheWaitingWorkStays() {
        waitingJam()
        val bytes = safety.readBytes()
        record.record()
        run()
        continueWork()
        discardWork()
        assertTrue(state.tracks.isEmpty())
        assertNotNull(waiting)
        assertArrayEquals(bytes, safety.readBytes())
    }

    @Test
    fun aContinueThatCannotBeReadKeepsTheWork() {
        waitingJam()
        engine.onRead = { error("broken") }
        continueWork()
        assertFalse(state.opening)
        assertEquals(listOf("Jam"), state.cannotOpen)
        assertNotNull(waiting)
        assertTrue(safety.exists())
        engine.onRead = {}
        continueWork()
        assertEquals("Jam", state.project)
    }

    @Test
    fun discardDeletesTheCopyAndNothingElse() {
        waitingJam()
        val before = projectFile().readBytes()
        val files = projectFiles()
        discardWork()
        assertNull(waiting)
        assertFalse(safety.exists())
        assertFalse(controllers.projects.isLocked(entry()))
        assertArrayEquals(before, projectFile().readBytes())
        assertEquals(files, projectFiles())
        assertClosed()
        discardWork()
        start()
        assertNull(waiting)
    }

    @Test
    fun openingARecordingWhileWorkWaitsAsksAndOpensNothing() {
        waitingJam()
        val bytes = safety.readBytes()
        engine.reads.clear()
        controllers.edit(drums)
        run()
        assertEquals(Question.WorkWaits(DRUMS, Target.Sound(drums)), state.question)
        assertTrue(state.tracks.isEmpty())
        assertTrue(engine.reads.isEmpty())
        tracks.leave()
        assertNotNull("the back key leaves the question to its dialog", state.question)
        answer(Answer.Close)
        answer(Answer.DontSave)
        answer(Answer.Add)
        assertNotNull(state.question)
        answer(Answer.Cancel)
        assertNull(state.question)
        assertNotNull(waiting)
        assertArrayEquals(bytes, safety.readBytes())

        controllers.edit(drums)
        answer(Answer.Discard)
        assertNull(waiting)
        assertEquals(listOf(DRUMS), state.tracks.map { it.recording.name })
        change(-6)
        pass(1_000)
        assertEquals(1, copyDocument().tracks.size)
    }

    @Test
    fun openingAProjectWhileWorkWaitsAsksAndContinueContinuesInstead() {
        savedJam()
        open(drums)
        saveFirst("Blues")
        leave()
        openProject()
        change()
        pass(1_000)
        start()

        openProject("Blues")
        assertEquals(Question.WorkWaits("Blues", Target.Project("Blues")), state.question)
        assertTrue(state.tracks.isEmpty())
        answer(Answer.Continue)
        assertEquals("Jam", state.project)
        assertNull(state.question)

        start()
        openProject("Blues")
        answer(Answer.Discard)
        assertEquals("Blues", state.project)
        assertNull(waiting)
    }

    @Test
    fun anImportWhileWorkWaitsAsks() {
        waitingJam()
        tracks.imported(drums)
        run()
        assertEquals(Question.WorkWaits(DRUMS, Target.Sound(drums)), state.question)
        answer(Answer.Cancel)
        assertTrue(state.tracks.isEmpty())
        assertNotNull(waiting)
    }

    @Test
    fun aTakeClosesTheQuestionAndKeepsTheWork() {
        waitingJam()
        val bytes = safety.readBytes()
        tracks.open(drums)
        record.record()
        run()
        assertNull(state.question)
        answer(Answer.Discard)
        assertNotNull(waiting)
        assertArrayEquals(bytes, safety.readBytes())
    }

    @Test
    fun theRecordingsOfWaitingWorkStayUntilItIsAnswered() {
        waitingGuitar()
        assertTrue(guitar.file in tracks.used.value)
        record.rename(guitar, "other")
        record.delete(guitar)
        run()
        assertTrue(guitar.file.exists())
        continueWork()
        assertTrue(guitar.file in tracks.used.value)
        record.delete(guitar)
        run()
        assertTrue(guitar.file.exists())
        leave()
        answer(Answer.DontSave)
        assertFalse(guitar.file in tracks.used.value)
        record.delete(guitar)
        run()
        assertFalse(guitar.file.exists())
    }

    @Test
    fun discardingFreesTheRecordings() {
        waitingGuitar()
        discardWork()
        assertTrue(tracks.used.value.isEmpty())
        record.delete(guitar)
        run()
        assertFalse(guitar.file.exists())
    }

    @Test
    fun continueWithoutItsProjectReadsTheSoundsWhereTheyAre() {
        waitingJam()
        projectFile().writeText("broken")
        val damaged = snapshot()
        continueWork()
        assertNull(state.project)
        assertEquals("Jam", state.soundsFrom)
        assertEquals(listOf(GUITAR, SAX), state.projectSounds.map { it.name })
        assertEquals(2, state.tracks.size)
        assertTrue(state.cannotOpen.isEmpty())
        assertEquals(damaged, snapshot())
        save()
        assertEquals("Jam (2)", state.naming!!.proposed)
        tracks.saveNamed("Jam (2)")
        run()
        assertEquals("Jam (2)", state.project)
        assertNull(state.soundsFrom)
        assertEquals(listOf("$GUITAR.wav", "project.muffledduck", "$SAX.wav"), projectFiles("Jam (2)"))
        assertEquals(damaged, snapshot())
    }

    @Test
    fun continueWithItsProjectGoneOrNewerOpensFlatOrWithoutIt() {
        waitingJam()
        File(projects, "Jam").deleteRecursively()
        continueWork()
        assertNull(state.project)
        assertEquals(listOf(GUITAR, SAX), state.cannotOpen)
        assertEquals(listOf(-3, 0), state.tracks.map { it.levelDb }.sorted())
        assertEquals(emptyList<String>(), names())
        leave()
        assertEquals(Question.Leave(), state.question)
        answer(Answer.Cancel)
        saveFirst("Jam")
        assertEquals("Jam", state.project)
        assertEquals(2, document().tracks.size)
    }

    @Test
    fun continueWithAMissingRecordingKeepsItsTrackFlat() {
        open()
        add(sax)
        change()
        pass(1_000)
        assertTrue(sax.file.delete())
        startAgain()
        continueWork()
        assertEquals(listOf(SAX), state.cannotOpen)
        assertEquals(2, state.tracks.size)
        assertEquals(480_000L, state.tracks[1].numFrames)
        saveFirst()
        assertEquals(2, document().tracks.size)
        assertEquals(-3, document().tracks[1].levelDb)
    }

    // A damaged project

    /** "Jam" with ten sounds in its folder, one of them not one, and a project file that cannot be read. */
    private fun damagedJam(sounds: Int = 10) {
        savedJam()
        repeat(sounds - 2) { FakeRecorderEngine.writeWav(File(File(projects, "Jam"), "take $it.wav"), 10_000) }
        File(File(projects, "Jam"), "notes.txt").writeText("mine")
        projectFile().writeText("broken")
        start()
    }

    /** Every file of the folder of "Jam", with its bytes and time. */
    private fun snapshot(name: String = "Jam"): List<Triple<String, List<Byte>, Long>> =
        File(projects, name).listFiles()!!.sortedBy { it.name }
            .map { Triple(it.name, it.readBytes().toList(), it.lastModified()) }

    private fun openSounds() {
        openProject()
        answer(Answer.OpenSounds)
    }

    @Test
    fun aDamagedProjectIsAskedAboutWithNoWindow() {
        damagedJam()
        val before = snapshot()
        engine.reads.clear()
        openProject()
        assertEquals(Question.Damaged("Jam"), state.question)
        assertTrue(state.tracks.isEmpty())
        assertFalse(state.opening)
        assertTrue(engine.reads.isEmpty())
        answer(Answer.Cancel)
        assertClosed()
        assertEquals(before, snapshot())
    }

    @Test
    fun theSoundsOfADamagedProjectOpenAsWorkWithoutAProject() {
        damagedJam()
        val before = snapshot()
        openSounds()
        assertNull(state.question)
        assertNull(state.project)
        assertEquals("Jam", state.soundsFrom)
        assertEquals(8, state.tracks.size)
        assertEquals(10, state.projectSounds.size)
        assertEquals(state.projectSounds.take(8), state.tracks.map { it.recording })
        assertTrue(state.tracks.all { it.start == 0L && it.levelDb == 0 && !it.muted && it.edits.isEmpty() })
        assertTrue(state.cannotOpen.isEmpty())
        pass(2_000)
        assertFalse(safety.exists())
        leave()
        assertClosed()
        assertEquals(before, snapshot())
    }

    @Test
    fun theSoundsOfADamagedProjectUndoneToTheStartAreNothingToLose() {
        damagedJam()
        openSounds()
        change()
        leave()
        assertEquals(Question.Leave(), state.question)
        answer(Answer.Cancel)
        tracks.undo()
        run()
        leave()
        assertClosed()
    }

    @Test
    fun theFirstSaveOfADamagedProjectsSoundsCopiesThemAll() {
        damagedJam()
        val before = snapshot()
        openSounds()
        change()
        pass(1_000)
        assertNull(copyDocument().project)
        assertEquals(10, copyDocument().sounds.size)
        save()
        assertEquals("Jam (2)", state.naming!!.proposed)
        tracks.saveNamed("Jam (2)")
        run()
        assertEquals("Jam (2)", state.project)
        assertNull(state.soundsFrom)
        assertEquals(10, document("Jam (2)").sounds.size)
        assertEquals(11, projectFiles("Jam (2)").size)
        assertTrue(state.tracks.all { it.recording.file.parentFile == File(projects, "Jam (2)") })
        tracks.undo()
        run()
        assertTrue(state.tracks.all { it.recording.file.parentFile == File(projects, "Jam (2)") })
        leave()
        answer(Answer.DontSave)
        assertEquals(before, snapshot())
    }

    @Test
    fun theSoundsOfADamagedProjectWaitAndLockIt() {
        damagedJam()
        val before = snapshot()
        openSounds()
        change()
        pass(1_000)
        start()
        assertTrue(controllers.projects.isLocked(entry()))
        continueWork()
        assertNull(state.project)
        assertEquals("Jam", state.soundsFrom)
        assertEquals(10, state.projectSounds.size)
        saveFirst("Jam (2)")
        assertEquals(10, document("Jam (2)").sounds.size)
        assertEquals(before, snapshot())
    }

    @Test
    fun theSoundsThatCannotBeReadAreNamed() {
        damagedJam(sounds = 3)
        File(File(projects, "Jam"), "bad.wav").writeText("no sound")
        engine.unreadable.add(File(File(projects, "Jam"), "take 0.wav"))
        openSounds()
        assertEquals(listOf("bad", "take 0"), state.cannotOpen)
        assertEquals(listOf(GUITAR, SAX), state.tracks.map { it.recording.name })

        leave()
        engine.unreadable.addAll(File(projects, "Jam").listFiles()!!)
        openSounds()
        assertClosed()
        assertFalse(state.opening)
        assertTrue(state.cannotOpen.isNotEmpty())
    }

    @Test
    fun twoAnswersAndLateOnesOpenTheSoundsOnce() {
        damagedJam(sounds = 2)
        openProject()
        engine.reads.clear()
        tracks.answer(Answer.OpenSounds)
        tracks.answer(Answer.OpenSounds)
        run()
        assertEquals(2, engine.reads.size)
        leave()

        openProject()
        holdPosts = true
        tracks.answer(Answer.OpenSounds)
        run()
        tracks.leave()
        deliverPosts()
        assertClosed()
        assertTrue(state.cannotOpen.isEmpty())
    }

    // A project folder replaced by hand by another of the same name

    /** "Jam" gives way to another project "Jam" with [sounds], saved at another time, all made by the app. */
    private fun replaceJam(sounds: List<String>) {
        val folder = File(projects, "Jam")
        val former = document()
        folder.deleteRecursively()
        folder.mkdirs()
        val refs = sounds.map { name ->
            val file = File(folder, "$name.wav")
            FakeRecorderEngine.writeWav(file, 10_000)
            file.appendBytes(name.toByteArray())
            SoundRef(name, file.name, made = OwnedFile(file.name, file.length(), file.lastModified()))
        }
        val tracks = refs.indices.map { former.tracks[0].copy(sound = it, edits = emptyList(), levelDb = 1) }
        val other = ProjectDocument("other", 1, former.savedAtMs + 1_000, refs, tracks)
        projectFile().writeBytes(ProjectText.write(other, TextKind.Project))
    }

    private val otherNames = listOf("bass", "voice")
    private val moreSounds = listOf(GUITAR, SAX, DRUMS, "bass")
    private val fewerSounds = listOf(GUITAR)

    /** Continue does not attach, and nothing done with the work changes the other project. */
    private fun assertNotContinuedInto(sounds: List<String>) {
        waitingJam()
        replaceJam(sounds)
        val other = snapshot()
        start()
        continueWork()
        assertNull(state.project)
        assertEquals(2, state.tracks.size)
        pass(1_000)
        assertNull(copyDocument().project)
        assertEquals(0, copyDocument().savedAtMs)
        save()
        tracks.saveNamed("Mine")
        run()
        assertEquals("Mine", state.project)
        leave()
        start()
        assertEquals(other, snapshot())
    }

    /** Neither Save nor Save this sound writes into the other project; Save as does not need it. */
    private fun assertNotSavedInto(sounds: List<String>) {
        savedJam()
        openProject()
        // The window has saved it, so it is tidied at the closing.
        change(-1)
        save()
        assertNull(state.problem)
        tracks.select(FrameRange(0, 2 * RATE))
        tracks.apply(EditKind.FadeIn)
        run()
        replaceJam(sounds)
        val other = snapshot()

        change(-6)
        save()
        assertEquals(TracksProblem.NotSaved, state.problem)
        assertTrue(state.unsaved)
        assertEquals(other, snapshot())
        saveSound(replace = false)
        assertEquals(TracksProblem.NotSaved, state.problem)
        assertEquals(other, snapshot())

        saveAs("Mine")
        assertEquals("Mine", state.project)
        change(-9)
        save()
        // The sounds that went with the former folder are still named as missing.
        assertTrue(state.problem != TracksProblem.NotSaved)
        assertFalse(state.unsaved)
        leave()
        assertClosed()
        assertEquals(other, snapshot())
        start()
        assertEquals(other, snapshot())
    }

    @Test
    fun continueDoesNotAttachToAProjectWithOtherSounds() = assertNotContinuedInto(otherNames)

    @Test
    fun continueDoesNotAttachToAProjectWithMoreSounds() = assertNotContinuedInto(moreSounds)

    @Test
    fun continueDoesNotAttachToAProjectWithFewerSounds() = assertNotContinuedInto(fewerSounds)

    @Test
    fun aWindowDoesNotSaveIntoAProjectWithOtherSounds() = assertNotSavedInto(otherNames)

    @Test
    fun aWindowDoesNotSaveIntoAProjectWithMoreSounds() = assertNotSavedInto(moreSounds)

    @Test
    fun aWindowDoesNotSaveIntoAProjectWithFewerSounds() = assertNotSavedInto(fewerSounds)

    /** The app is ended, and Continue gives the work back in [name]. */
    private fun crashAndContinue(name: String = "Jam") {
        pass(1_000)
        assertEquals(document(name).savedAtMs, copyDocument().savedAtMs)
        start()
        continueWork()
        assertEquals(name, state.project)
    }

    private fun assertSaves() {
        save()
        assertNull(state.problem)
        assertFalse(state.unsaved)
    }

    /** The time of the last save must not stand in the way of any of these. */
    @Test
    fun aWindowsOwnSavesAreNeverTakenForAnotherProject() {
        savedJam()
        openProject()
        change(-1)
        assertSaves()
        change(-2)
        crashAndContinue()
        assertSaves()
        change(-3)
        assertSaves()

        // The last steps of a save fail, after the project file is replaced.
        disk.failing = { it == "delete save.muffledduck" }
        change(-4)
        assertSaves()
        disk.failing = { false }
        change(-5)
        assertSaves()
        change(-6)
        crashAndContinue()
        assertSaves()

        saveAs("Two")
        change(-7)
        crashAndContinue("Two")
        assertSaves()

        tracks.select(FrameRange(0, 2 * RATE))
        tracks.apply(EditKind.Trim)
        run()
        assertSaves()
        tracks.undo()
        run()
        tracks.select(FrameRange(0, 3 * RATE))
        tracks.apply(EditKind.FadeIn)
        run()
        saveSound(replace = false)
        assertNull(state.problem)
        tracks.undo()
        run()
        crashAndContinue("Two")
        assertSaves()
        leave()

        controllers.projects.rename(entry("Two"), "Three")
        run()
        controllers.projects.removeUnused(entry("Three"))
        run()
        openProject("Three")
        change(-8)
        crashAndContinue("Three")
        assertSaves()
    }

    // "Saved in Jam." stays only with the message of the same save

    private fun savedAndStillSaid() {
        open()
        add(sax)
        saveFirst()
        assertEquals("Jam", state.savedAs)
    }

    @Test
    fun aRefusedPlayIsNotSaidBesideTheSave() {
        savedAndStillSaid()
        player.focusGranted = false
        tracks.play()
        run()
        assertEquals(TracksProblem.CannotPlay, state.problem)
        assertNull(state.savedAs)
    }

    @Test
    fun aFailedEditIsNotSaidBesideTheSave() {
        open()
        add(sax)
        tracks.select(FrameRange(0, 2 * RATE))
        saveFirst()
        assertEquals("Jam", state.savedAs)
        assertTrue(current.recording.file.delete())
        tracks.apply(EditKind.FadeIn)
        run()
        assertEquals(TracksProblem.SoundGone(SAX), state.problem)
        assertNull(state.savedAs)
    }

    @Test
    fun aSoundThatWasNeverOpenedRefusesToPlayWithoutTheMessageOfTheSave() {
        jamWithoutTheSax()
        leave()
        answer(Answer.DontSave)
        openProject()
        change()
        save()
        assertSaidMissing()
        tracks.play()
        run()
        assertEquals(TracksProblem.SoundGone(SAX), state.problem)
        assertNull(state.savedAs)
    }

    // The message of a save with a missing sound, kept over what the question asked

    /** "Jam" open and changed, the file of the sax gone. */
    private fun jamWithoutTheSax() {
        savedJam()
        openProject()
        assertTrue(File(File(projects, "Jam"), "$SAX.wav").delete())
        change()
    }

    private fun assertSaidMissing() {
        assertEquals("Jam", state.savedAs)
        assertEquals(TracksProblem.SoundGone(SAX), state.problem)
    }

    private fun assertNothingSaid() {
        assertNull(state.savedAs)
        assertNull(state.problem)
    }

    @Test
    fun theMessageGoesWhenTheListDoesSomethingElse() {
        jamWithoutTheSax()
        tracks.leave()
        tracks.answer(Answer.Save)
        run()
        assertSaidMissing()
        tracks.clearMessage()
        assertNothingSaid()
    }

    @Test
    fun saveThenCloseStillSaysWhatIsMissing() {
        jamWithoutTheSax()
        leave()
        answer(Answer.Save)
        assertClosed()
        assertSaidMissing()
        open(drums)
        assertNothingSaid()
    }

    @Test
    fun saveThenAnotherRecordingStillSaysWhatIsMissing() {
        jamWithoutTheSax()
        open(drums)
        answer(Answer.Close)
        answer(Answer.Save)
        assertEquals(listOf(DRUMS), state.tracks.map { it.recording.name })
        assertSaidMissing()
        change()
        assertNothingSaid()
    }

    @Test
    fun saveThenAnotherProjectStillSaysWhatIsMissing() {
        open(drums)
        saveFirst("Blues")
        leave()
        jamWithoutTheSax()
        openProject("Blues")
        answer(Answer.Save)
        assertEquals("Blues", state.project)
        assertSaidMissing()
        change()
        assertNothingSaid()
    }

    @Test
    fun saveThenCloseSaysNothingWhenNothingIsMissing() {
        savedJam()
        openProject()
        change()
        leave()
        answer(Answer.Save)
        assertClosed()
        assertNothingSaid()
    }

    // Named by the review

    private fun linkSax() {
        val link = File(File(projects, "Jam"), "$SAX.wav")
        assertTrue(link.delete())
        try {
            Files.createSymbolicLink(link.toPath(), sax.file.toPath())
        } catch (e: IOException) {
            assumeTrue("no links here", false)
        }
    }

    @Test
    fun aLinkInAProjectIsNotReadAtContinue() {
        for (damaged in listOf(false, true)) {
            projects.deleteRecursively()
            safety.delete()
            start()
            waitingJam()
            linkSax()
            if (damaged) {
                projectFile().writeText("broken")
            }
            val link = File(File(projects, "Jam"), "$SAX.wav")
            engine.reads.clear()
            continueWork()
            assertEquals(listOf(SAX), state.cannotOpen)
            assertTrue(engine.reads.none { it.file == link })
            leave()
            answer(Answer.DontSave)
        }
    }

    @Test
    fun aDamagedProjectOpenedOverAWindowClosesItAndAsks() {
        damagedJam()
        open(drums)
        openProject()
        assertEquals(Question.Damaged("Jam"), state.question)
        assertTrue(state.tracks.isEmpty())
        assertTrue(tracks.used.value.isEmpty())
    }

    @Test
    fun aDamagedProjectWithoutASoundThatCanBeReadOpensNoWindow() {
        damagedJam(sounds = 2)
        File(projects, "Jam").listFiles()!!.filter { it.name.endsWith(".wav") }.forEach { it.writeText("no sound") }
        val before = snapshot()
        openSounds()
        assertClosed()
        assertFalse(state.opening)
        assertEquals(listOf(GUITAR, SAX), state.cannotOpen)
        assertEquals(before, snapshot())
    }

    /** A window that was asked for before the start had answered: what waits is not put in its place. */
    @Test
    fun continueWorkWithAWindowOpenDoesNothing() {
        savedJam()
        openProject()
        change()
        pass(1_000)
        val bytes = safety.readBytes()
        val recording = drums
        launchWithoutRunning()
        tracks.open(recording)
        run()
        assertNotNull(waiting)
        assertEquals(listOf(DRUMS), state.tracks.map { it.recording.name })
        continueWork()
        assertEquals(listOf(DRUMS), state.tracks.map { it.recording.name })
        assertNotNull(waiting)
        assertArrayEquals(bytes, safety.readBytes())
    }

    /** The app of the screens' tests can have projects too. */
    @Test
    fun theTestAppHasProjectsWhenAsked() {
        val plain = TestApp()
        plain.controllers.start()
        assertFalse(plain.controllers.tracks.state.value.hasProjects)
        val app = TestApp(withProjects = true)
        app.controllers.start()
        assertTrue(app.controllers.tracks.state.value.hasProjects)
        assertEquals(app.projects, File(app.folder, "Projects"))
    }

    // Save this sound

    /** The first 2 seconds of the current track are kept. */
    private fun trim(end: Long = 2 * RATE) {
        tracks.select(FrameRange(0, end))
        tracks.apply(EditKind.Trim)
        run()
    }

    private fun saveSound(replace: Boolean, name: String = tracks.proposedCopyName()) {
        tracks.saveSound(replace, name)
        run()
    }

    /** "Jam" of the guitar and the sax, open, with the guitar current and trimmed. */
    private fun trimmedJam() {
        savedJam()
        openProject()
        trim()
        tracks.setLevel(current.id, -3)
        tracks.moveTo(current.id, SECOND)
        run()
    }

    private fun sound(file: String) = File(File(projects, "Jam"), "$file.wav")

    @Test
    fun saveThisSoundNeedsAProjectAndEdits() {
        open()
        trim()
        assertFalse("before the first save", state.canSaveSound)
        saveSound(replace = false)
        assertFalse(projects.exists())
        saveFirst()
        assertTrue(state.canSaveSound)
        tracks.undo()
        run()
        assertFalse("without edits", state.canSaveSound)
        val writes = engine.writes.size
        saveSound(replace = true)
        assertEquals(writes, engine.writes.size)
    }

    @Test
    fun replaceMakesTheSoundOfTheProjectHaveTheEdits() {
        trimmedJam()
        val former = current
        val recording = guitar.file.readBytes()
        assertFalse(state.soundShared)
        tracks.saveSound(true, "")
        assertTrue(state.saving)
        run()

        val write = engine.writes.last()
        assertTrue(write.durable)
        assertEquals(0L, write.program.first)
        assertEquals(RATE.toInt(), write.program.sampleRate)
        val part = write.program.parts.single()
        assertEquals(listOf(0L, former.recording.file, former.edits), listOf(part.startFrame, part.file, part.edits))
        assertEquals(0, part.levelDb)

        assertFalse(state.saving)
        assertNull(state.problem)
        assertEquals("Jam", state.savedAs)
        assertFalse(state.unsaved)
        assertEquals(GUITAR, current.recording.name)
        assertEquals(sound("$GUITAR (2)"), current.recording.file)
        assertTrue(current.edits.isEmpty())
        assertEquals(2 * RATE, current.numFrames)
        assertEquals(2 * RATE, current.recordedFrames)
        assertEquals(listOf(former.id, SECOND, -3), listOf(current.id, current.start, current.levelDb))
        assertEquals(listOf(SAX, GUITAR).sorted(), state.projectSounds.map { it.name }.sorted())
        assertTrue("Undo may need it", former.recording.file.exists())
        assertArrayEquals(recording, guitar.file.readBytes())
        val saved = document()
        assertEquals("$GUITAR (2).wav", saved.sounds[saved.tracks[0].sound].file)
        assertEquals(2 * RATE, saved.tracks[0].recordedFrames)
        assertTrue(saved.tracks[0].edits.isEmpty())
        assertFalse(safety.exists())
        assertTrue(state.canUndo)

        leave()
        assertClosed()
        assertFalse("no longer takes space", former.recording.file.exists())
        assertTrue(sound("$GUITAR (2)").exists())
    }

    @Test
    fun undoBringsBackTheFormerSoundAlsoAfterAnotherSave() {
        trimmedJam()
        val before = current
        saveSound(replace = true)
        change(-6)
        save()
        tracks.undo()
        run()
        assertEquals(sound("$GUITAR (2)"), current.recording.file)
        tracks.undo()
        run()
        assertEquals(before.recording.file, current.recording.file)
        assertEquals(before.edits, current.edits)
        assertEquals(before.numFrames, current.numFrames)
        assertTrue(state.unsaved)
        assertEquals(listOf(GUITAR, SAX), state.projectSounds.map { it.name })
        save()
        assertNull(state.problem)
        val saved = document()
        assertEquals("$GUITAR.wav", saved.sounds[saved.tracks[0].sound].file)
        assertEquals(before.edits, saved.tracks[0].edits)
    }

    @Test
    fun aCopyLeavesTheFormerSoundAndTheOtherTracks() {
        savedJam()
        openProject()
        add(state.projectSounds[0])
        assertEquals(3, state.tracks.size)
        trim()
        val others = state.tracks.dropLast(1)
        assertEquals("$GUITAR edited", tracks.proposedCopyName())
        assertTrue(state.soundShared)
        saveSound(replace = false)

        assertNull(state.problem)
        assertEquals("$GUITAR edited", current.recording.name)
        assertEquals(sound("$GUITAR edited"), current.recording.file)
        assertTrue(current.edits.isEmpty())
        assertEquals(others, state.tracks.dropLast(1))
        assertEquals(listOf(GUITAR, SAX, "$GUITAR edited"), state.projectSounds.map { it.name })
        assertTrue(sound(GUITAR).exists())
        assertEquals("$GUITAR edited (2)", tracks.proposedCopyName())
        tracks.undo()
        run()
        assertEquals(sound(GUITAR), current.recording.file)
    }

    @Test
    fun aSharedSoundIsNotReplaced() {
        savedJam()
        openProject()
        add(state.projectSounds[0])
        trim()
        val writes = engine.writes.size
        val before = state.tracks
        saveSound(replace = true)
        assertEquals(writes, engine.writes.size)
        assertEquals(before, state.tracks)
    }

    @Test
    fun aNameThatIsUsedOrForbiddenIsNoNameForACopy() {
        trimmedJam()
        val writes = engine.writes.size
        for (name in listOf("", " ", "a/b", SAX.uppercase())) {
            saveSound(replace = false, name)
        }
        assertEquals(writes, engine.writes.size)
        saveSound(replace = false, " good ")
        assertEquals("good", current.recording.name)
    }

    @Test
    fun aSoundNotYetInTheProjectIsReplacedOrCopied() {
        savedJam()
        openProject()
        add(drums)
        trim()
        saveSound(replace = true)
        assertEquals(sound(DRUMS), current.recording.file)
        assertFalse(state.projectSounds.any { it.file == drums.file })
        assertTrue("Undo can bring it back", drums.file in tracks.used.value)
        tracks.undo()
        run()
        assertEquals(drums.file, current.recording.file)
    }

    /** What must be the same after a sound could not be saved. */
    private fun assertNothingSaved(problem: TracksProblem, break_: () -> Unit, repair: () -> Unit) {
        trimmedJam()
        pass(1_000)
        val tracksBefore = state.tracks
        val files = projectFiles()
        val project = projectFile().readBytes()
        break_()
        saveSound(replace = true)
        assertEquals(problem, state.problem)
        assertFalse(state.saving)
        assertEquals(tracksBefore, state.tracks)
        assertEquals(files, projectFiles())
        assertArrayEquals(project, projectFile().readBytes())
        pass(1_000)
        assertEquals(tracksBefore.size, copyDocument().tracks.size)
        tracks.undo()
        run()
        assertEquals("no step was added", 0L, current.start)
        repair()
        saveSound(replace = true)
        assertNull(state.problem)
        assertTrue(current.edits.isEmpty())
    }

    @Test
    fun aTooLoudSoundIsRefused() {
        assertNothingSaved(TracksProblem.TooLoud, { engine.turnedDownDb = 0.2f }, { engine.turnedDownDb = 0f })
    }

    /** The writing at 0 dB passes the maximum by [db], as long as the sound is not turned down. */
    private fun passesTheMaximumBy(db: Float) {
        engine.onStep = {
            engine.turnedDownDb = if (engine.writes.last().program.parts.first().levelDb == 0) db else 0f
        }
    }

    @Test
    fun aSoundThatPassesTheMaximumIsWrittenTurnedDownAndTheLevelRaised() {
        trimmedJam()
        val former = current
        passesTheMaximumBy(3.2f)
        val writes = engine.writes.size
        saveSound(replace = true)

        // Turned down by the whole number of dB above, in the same file.
        val (first, second) = engine.writes.drop(writes)
        assertEquals(listOf(0, -4), listOf(first, second).map { it.program.parts.single().levelDb })
        assertEquals(first.target, second.target)
        assertNull(state.problem)
        assertEquals("Jam", state.savedAs)
        assertEquals(4, state.raisedByDb)
        assertEquals(-3 + 4, current.levelDb)
        val read = ProjectText.read(projectFile().readBytes(), TextKind.Project) as ReadText.Read
        assertEquals(1, read.document.tracks.first().levelDb)
        assertFalse(state.unsaved)

        tracks.undo()
        run()
        assertEquals(former.levelDb, current.levelDb)
        assertEquals(former.edits, current.edits)
        assertEquals(former.recording.file, current.recording.file)
    }

    @Test
    fun aSoundThatIsNotTooLoudIsWrittenOnceAndKeepsItsLevel() {
        trimmedJam()
        val writes = engine.writes.size
        saveSound(replace = true)
        assertEquals(writes + 1, engine.writes.size)
        assertEquals(-3, current.levelDb)
        assertEquals(0, state.raisedByDb)
    }

    @Test
    fun aLaterSaveSaysNothingOfTheLevel() {
        trimmedJam()
        passesTheMaximumBy(0.5f)
        saveSound(replace = true)
        assertEquals(1, state.raisedByDb)
        tracks.setLevel(current.id, 0)
        tracks.save()
        run()
        assertEquals(0, state.raisedByDb)
    }

    @Test
    fun theLevelGoesUpTo12DbAndNoFurther() {
        trimmedJam()
        tracks.setLevel(current.id, 8)
        passesTheMaximumBy(3.2f)
        saveSound(replace = true)
        assertNull(state.problem)
        assertEquals(12, current.levelDb)
        tracks.undo()
        run()
        tracks.setLevel(current.id, 9)
        run()
        val before = current
        val files = projectFiles()
        val project = projectFile().readBytes()
        saveSound(replace = true)
        assertEquals(TracksProblem.TooLoud, state.problem)
        assertEquals(before, current)
        assertEquals(files, projectFiles())
        assertArrayEquals(project, projectFile().readBytes())
    }

    @Test
    fun aFailureOfTheSecondWritingChangesNothing() {
        assertNothingSaved(
            TracksProblem.NotSaved,
            {
                engine.onStep = {
                    val down = engine.writes.last().program.parts.first().levelDb != 0
                    engine.turnedDownDb = if (down) 0f else 3f
                    engine.writeSucceeds = !down
                }
            },
            {
                engine.onStep = {}
                engine.writeSucceeds = true
                engine.turnedDownDb = 0f
            },
        )
    }

    // The shape of a sound that was turned down

    /** Every sound has peaks at 0.9, and what *Save this sound* wrote at 0.25. */
    private fun whatIsWrittenIsLower() {
        engine.onRead = { engine.loudest = if (it.file.name.startsWith("$GUITAR ")) 0.25f else 0.9f }
    }

    private fun shape(): FloatArray = state.shapes.getValue(current.id)

    @Test
    fun theShapeAfterASaveTurnedDownIsThatOfTheProjectOpenedAgain() {
        whatIsWrittenIsLower()
        trimmedJam()
        engine.formats[sound("$GUITAR (2)")] = FakeTrackEngine.Format(48_000, current.numFrames)
        passesTheMaximumBy(3.2f)
        saveSound(replace = true)
        fun drawn(): Pair<FloatArray, Float> = state.tracks[0].let {
            val peaks = state.shapes.getValue(it.id)
            peaks to Shapes.scale(it, peaks)
        }
        val (shown, height) = drawn()
        leave()
        openProject()
        val (again, heightAgain) = drawn()
        assertArrayEquals(again, shown, 0f)
        // The project file has the scale to a thousandth.
        assertEquals(heightAgain, height, 0.001f)
    }

    @Test
    fun undoOfASaveTurnedDownDrawsTheFormerSound() {
        whatIsWrittenIsLower()
        trimmedJam()
        val former = shape()
        passesTheMaximumBy(3.2f)
        saveSound(replace = true)
        tracks.undo()
        run()
        assertArrayEquals(former, shape(), 0f)
    }

    /** The track has no edit before nor after: only its file tells the two sounds apart. */
    @Test
    fun undoOfASaveTurnedDownOfAnAutotuneAloneDrawsTheFormerSound() {
        whatIsWrittenIsLower()
        open()
        autotune()
        saveFirst()
        val former = shape()
        passesTheMaximumBy(3.2f)
        saveSound(replace = true)
        // Also after other steps, which leave the shape as that of the written sound.
        trim()
        tracks.undo()
        run()
        tracks.undo()
        run()
        assertArrayEquals(former, shape(), 0f)
    }

    @Test
    fun aSaveTurnedDownWithVolumeOpenShowsTheWrittenSound() {
        whatIsWrittenIsLower()
        trimmedJam()
        tracks.openVolume()
        run()
        passesTheMaximumBy(3.2f)
        saveSound(replace = true)
        assertEquals(0.25f, shape().max(), 0f)
        assertEquals(current.recording.file, engine.loudnessReads.last().file)
    }

    @Test
    fun aTempoBuiltInAndTurnedDownHasTheShapeOfTheWrittenSound() {
        whatIsWrittenIsLower()
        jamAt(8_000)
        // The fake writing does not keep the length of what it wrote under its final name.
        engine.formats[sound("$GUITAR (2)")] = FakeTrackEngine.Format(48_000, 600_000)
        passesTheMaximumBy(3.2f)
        saveSound(replace = true)
        assertEquals(((current.numFrames + 63) / 64).toInt(), shape().size)
        assertEquals(0.25f, shape().min(), 0f)
        assertEquals(0.25f, shape().max(), 0f)
    }

    @Test
    fun aWrittenSoundThatCannotBeReadHasTheFormerShapeTurnedDown() {
        trimmedJam()
        val former = shape()
        passesTheMaximumBy(3.2f)
        engine.onRead = { if (it.file.name.startsWith("$GUITAR ")) engine.unreadable.add(it.file) }
        saveSound(replace = true)
        assertArrayEquals(FloatArray(former.size) { former[it] * 0.6309573f }, shape(), 1e-6f)
    }

    @Test
    fun aCopyTurnedDownRaisesOnlyTheTrackThatWasSaved() {
        whatIsWrittenIsLower()
        open()
        add(guitar)
        trim()
        saveFirst()
        val (other, saved) = state.tracks
        val others = state.shapes.getValue(other.id)
        passesTheMaximumBy(3.2f)
        saveSound(replace = false)
        assertEquals(listOf(other.levelDb, saved.levelDb + 4), state.tracks.map { it.levelDb })
        assertEquals(other.recording.file.name, state.tracks[0].recording.file.name)
        assertArrayEquals(others, state.shapes.getValue(other.id), 0f)
        assertEquals(0.25f, state.shapes.getValue(saved.id).max(), 0f)
        assertEquals(listOf(other.levelDb, saved.levelDb + 4), document().tracks.map { it.levelDb })
    }

    @Test
    fun aMutedTrackTurnedDownStaysMutedAndItsLevelGoesUp() {
        trimmedJam()
        tracks.setMuted(current.id, true)
        run()
        passesTheMaximumBy(3.2f)
        saveSound(replace = true)
        assertNull(state.problem)
        assertTrue(current.muted)
        assertEquals(1, current.levelDb)
        assertEquals(listOf(true, 1), document().tracks.first().let { listOf(it.muted, it.levelDb) })
    }

    @Test
    fun aDiskWithoutSpaceSavesNoSound() {
        assertNothingSaved(
            TracksProblem.NotSaved,
            { disk.failing = { it.startsWith("sync new-") } },
            { disk.failing = { false } },
        )
    }

    @Test
    fun aSoundThatIsNotWrittenIsNotSaved() {
        assertNothingSaved(
            TracksProblem.NotSaved, { engine.writeSucceeds = false }, { engine.writeSucceeds = true },
        )
    }

    @Test
    fun aSoundThatIsGoneSaysItsName() {
        trimmedJam()
        assertTrue(current.recording.file.delete())
        saveSound(replace = false)
        assertEquals(TracksProblem.SoundGone(GUITAR), state.problem)
        assertFalse(state.saving)
        assertEquals(1, current.edits.size)
    }

    @Test
    fun twoTapsOnSaveThisSoundMakeOneSave() {
        trimmedJam()
        val writes = engine.writes.size
        tracks.saveSound(false, "one")
        tracks.saveSound(false, "two")
        tracks.saveSound(true, "")
        tracks.save()
        run()
        assertEquals(writes + 1, engine.writes.size)
        assertEquals("one", current.recording.name)
    }

    /**
     * The app can end at any moment of the save: before the project file is replaced, the safety copy has the edits;
     * after it, the copy is out of date. The store's crash tests cover the files.
     */
    @Test
    fun theSafetyCopyHasTheEditsUntilTheSaveOfThisSoundIsThere() {
        trimmedJam()
        tracks.saveSound(true, "")
        assertEquals(1, copyDocument().tracks[0].edits.size)
        holdPosts = true
        run()
        // Saved, and ended before the window hears of it: nothing is offered.
        assertTrue(safety.exists())
        posted.clear()
        holdPosts = false
        start()
        assertNull(waiting)
        openProject()
        assertTrue(state.tracks.all { it.edits.isEmpty() })
    }

    @Test
    fun aFailedSaveOfThisSoundKeepsTheCopyWithTheEdits() {
        trimmedJam()
        disk.failing = { it.startsWith("replace project") }
        saveSound(replace = true)
        assertEquals(TracksProblem.NotSaved, state.problem)
        start()
        assertEquals("Jam", waiting?.name)
        continueWork()
        assertEquals(1, state.tracks.single { it.recording.name == GUITAR }.edits.size)
    }

    // With autotune (007).

    private fun autotune() {
        tracks.openAutotune(440f)
        run()
        tracks.closeAutotune()
    }

    /** A project "Jam" of the guitar and the sax, both tuned, and the window closed. */
    private fun savedTunedJam(off: Boolean = false) {
        open()
        autotune()
        add(sax)
        autotune()
        if (off) {
            tracks.setAutotune(false, 440f)
            run()
        }
        saveFirst()
        leave()
        assertClosed()
    }

    private fun map(track: Track = current) = state.pitchMaps.of(track)

    /** The parts of what is written to be heard. */
    private fun heard(): List<MixPart> {
        tracks.play()
        run()
        val parts = engine.writes.last().program.parts
        tracks.pause()
        return parts
    }

    @Test
    fun anAutotuneIsAChangeThatSaveKeepsAndTheSafetyCopyHas() {
        savedJam()
        openProject()
        assertFalse(state.unsaved)
        autotune()
        assertTrue(state.unsaved)
        assertTrue(state.canSave)
        pass(1_000)
        assertEquals(Autotune(), copyDocument().tracks[0].autotune)
        save()
        assertFalse(state.unsaved)
        assertEquals(listOf(Autotune(), null), document().tracks.map { it.autotune })
        tracks.setStrength(80)
        assertTrue(state.unsaved)
        tracks.undo()
        run()
        assertFalse(state.unsaved)
        tracks.setAutotune(false, 440f)
        assertTrue("switched off is a change too", state.unsaved)
    }

    @Test
    fun aDisposableWindowWithAnAutotuneAsksBeforeItIsLost() {
        open()
        autotune()
        leave()
        assertEquals(Question.Leave(null, Target.Close), state.question)
    }

    @Test
    fun theNotesFollowTheCopiesOfASaveWithoutANewSearch() {
        open()
        autotune()
        saveFirst()
        val first = current.recording.file
        assertEquals(File(projects, "Jam"), first.parentFile)
        assertNotNull(map())
        saveAs("Jam 2")
        assertEquals(File(projects, "Jam 2"), current.recording.file.parentFile)
        assertNotNull(map())
        assertTrue(state.pitchMaps.keys.all { it in tracks.used.value })
        assertEquals("searched once", 1, pitch.opens.size)
        assertNotNull(heard().single().tuning)
    }

    @Test
    fun aProjectOpensWithItsNotesSearchedBeforeItCanBeHeard() {
        savedTunedJam()
        pitch.opens.clear()
        val seen = mutableListOf<Int?>()
        pitch.onStep = {
            seen.add(state.finding)
            assertFalse(state.ready)
            assertFalse(state.canPlay)
            tracks.play()
            assertFalse(state.playing)
        }
        openProject()
        assertEquals(2, pitch.opens.size)
        assertEquals("one percentage for all of them", seen.map { it!! }.sorted(), seen)
        assertTrue(seen.last()!! >= 50)
        assertNull(state.finding)
        assertTrue(state.ready)
        assertFalse(state.unsaved)
        assertFalse(state.canUndo)
        assertTrue(state.tracks.all { map(it) != null })
        assertEquals(2, heard().count { it.tuning != null })
    }

    @Test
    fun theNotesOfATrackThatIsSwitchedOffAreSearchedTooSoThatItCanBeSwitchedOn() {
        savedTunedJam(off = true)
        openProject()
        tracks.choose(state.tracks[1].id)
        assertNotNull(map())
        tracks.setAutotune(true, 440f)
        run()
        assertNotNull(heard()[1].tuning)
    }

    @Test
    fun continueSearchesTheNotesOfTheWaitingWork() {
        open()
        autotune()
        pass(1_000)
        startAgain()
        pitch.opens.clear()
        tracks.continueWork()
        run()
        assertEquals(1, pitch.opens.size)
        assertEquals(Autotune(), current.autotune)
        assertNotNull(map())
        assertNotNull(heard().single().tuning)
    }

    @Test
    fun aTakeDuringTheSearchOfAProjectOnlyPostponesIt() {
        savedTunedJam()
        var taken = false
        pitch.onStep = {
            if (!taken) {
                taken = true
                record.record()
            }
        }
        openProject()
        assertTrue(state.blocked)
        assertNull(state.finding)
        controllers.setForeground(false)
        run()
        assertFalse(state.blocked)
        assertTrue(state.tracks.all { map(it) != null })
        assertTrue(state.ready)
        assertFalse(state.unsaved)
    }

    @Test
    fun theWindowCanBeLeftWhileTheNotesOfAProjectAreSearched() {
        savedTunedJam()
        pitch.onStep = {
            assertTrue(state.searchingOpened)
            tracks.leave()
        }
        openProject()
        assertClosed()
        assertNull(state.finding)
        assertFalse(state.searchingOpened)
        assertEquals(2, document().tracks.count { it.autotune != null })
    }

    @Test
    fun nothingElseOpensWhileTheNotesOfATrackAreSearched() {
        savedJam()
        open()
        change()
        saveFirst("Other")
        pitch.onStep = {
            tracks.openProject("Jam")
            tracks.save()
            tracks.saveAs()
            tracks.saveSound(replace = false, copyName = "x")
        }
        autotune()
        assertEquals("Other", state.project)
        assertNull(state.naming)
        assertFalse(state.opening)
        assertEquals(Autotune(), current.autotune)
    }

    @Test
    fun aSoundThatIsMissingKeepsItsAutotuneAndBlocksNoOtherTrack() {
        savedTunedJam()
        assertTrue(File(File(projects, "Jam"), "$GUITAR.wav").delete())
        openProject()
        assertEquals(listOf(GUITAR), state.cannotOpen)
        assertNull(map(state.tracks[0]))
        assertNotNull(map(state.tracks[1]))
        tracks.choose(state.tracks[1].id)
        tracks.setLevel(current.id, -3)
        save()
        assertEquals(listOf(Autotune(), Autotune()), document().tracks.map { it.autotune })
    }

    @Test
    fun aTrackWhoseNotesCannotBeSearchedIsNotHeardWithoutItsCorrection() {
        savedTunedJam()
        val file = File(File(projects, "Jam"), "$GUITAR.wav")
        pitch.failing.add(file)
        openProject()
        assertEquals(TracksProblem.SoundGone(GUITAR), state.problem)
        assertNull(map(state.tracks[0]))
        assertNotNull("the other is searched", map(state.tracks[1]))
        assertEquals(Autotune(), state.tracks[0].autotune)
        val writes = engine.writes.size
        tracks.play()
        run()
        assertFalse(state.playing)
        tracks.export("mix", false)
        run()
        assertEquals("nothing was written without the correction", writes, engine.writes.size)
        assertEquals(TracksProblem.SoundGone(GUITAR), state.problem)
        // Its switch turned off and on again searches anew.
        tracks.setAutotune(false, 440f)
        pitch.failing.clear()
        tracks.setAutotune(true, 440f)
        run()
        assertNotNull(map(state.tracks[0]))
        assertEquals(2, heard().count { it.tuning != null })
    }

    @Test
    fun saveThisSoundWritesTheCorrectedSoundAndUndoBringsBackTheNotes() {
        for (replace in listOf(true, false)) {
            open()
            autotune()
            saveFirst(if (replace) "Replaced" else "Copied")
            val former = map()
            assertTrue("with an autotune and no edit", state.canSaveSound)
            pitch.opens.clear()
            tracks.saveSound(replace, "tuned")
            run()
            val written = engine.writes.last().program.parts.single()
            assertEquals(NoteRules.tuning(Autotune(), former), written.tuning)
            assertNull(current.autotune)
            assertNull("the new sound has other notes", map())
            assertNull(document(state.project!!).tracks.single().autotune)
            assertFalse(state.unsaved)
            assertFalse(state.canSaveSound)
            tracks.undo()
            run()
            assertEquals(Autotune(), current.autotune)
            assertTrue(map() === former)
            assertTrue(state.unsaved)
            assertNotNull(heard().single().tuning)
            assertEquals("no new search", 0, pitch.opens.size)
            save()
            leave()
        }
    }

    @Test
    fun aSharedSoundSavedAsACopyCorrectsOnlyItsOwnTrack() {
        open()
        add(guitar)
        tracks.choose(state.tracks[1].id)
        autotune()
        saveFirst()
        assertTrue(state.soundShared)
        tracks.saveSound(replace = false, copyName = "tuned")
        run()
        assertEquals(listOf(null, null), state.tracks.map { it.autotune })
        assertEquals("tuned", current.recording.name)
        assertEquals(GUITAR, state.tracks[0].recording.name)
        tracks.undo()
        run()
        assertEquals(listOf(null, Autotune()), state.tracks.map { it.autotune })
        assertNotNull(map(state.tracks[1]))
        assertEquals(1, pitch.opens.size)
    }

    @Test
    fun anAutotuneThatMovesNothingIsNotAloneASoundToSave() {
        open()
        autotune()
        saveFirst()
        tracks.setStrength(0)
        assertFalse(state.canSaveSound)
        tracks.setStrength(50)
        tracks.setAutotune(false, 440f)
        assertFalse(state.canSaveSound)
    }

    @Test
    fun workWithoutAProjectCanBeSavedOnLeavingWhileItsNotesAreSearched() {
        open()
        autotune()
        pass(1_000)
        startAgain()
        var done = false
        pitch.onStep = {
            if (!done) {
                done = true
                assertNotNull(state.finding)
                tracks.leave()
                tracks.answer(Answer.Save)
                run()
                tracks.saveNamed("Jam")
                run()
            }
        }
        tracks.continueWork()
        run()
        assertEquals(Autotune(), document().tracks.single().autotune)
        assertClosed()
        assertNull(state.finding)
    }

    /** A move of all the notes, which the fake map has in the middle of the sound. */
    private fun correctByHand(original: Boolean = false) {
        tracks.openAutotune(440f)
        run()
        tracks.select(FrameRange(0, current.numFrames))
        if (original) {
            tracks.originalNotes()
        } else {
            tracks.moveNotes(1)
        }
        tracks.removeSelection()
        tracks.closeAutotune()
        run()
        assertTrue(current.autotune!!.fixes.isNotEmpty())
    }

    private fun fadeIn() {
        tracks.select(FrameRange(0, RATE))
        tracks.apply(EditKind.FadeIn)
        run()
        tracks.removeSelection()
        assertEquals(1, current.edits.size)
    }

    private fun writeSound(replace: Boolean = true) {
        tracks.saveSound(replace, "copy")
        run()
        assertNull(state.problem)
        assertTrue(current.edits.isEmpty())
    }

    @Test
    fun aNoteCorrectedByHandIsThereAfterSaveAndOpen() {
        open()
        autotune()
        correctByHand()
        val corrected = current.autotune
        saveFirst()
        assertEquals(corrected, document().tracks.single().autotune)
        leave()
        openProject()
        assertEquals(corrected, current.autotune)
    }

    @Test
    fun anAutotuneThatIsSwitchedOffStaysWithTheSoundThatIsSavedButItsCorrectedNotes() {
        open()
        autotune()
        tracks.setKey(MusicalKey(2, minor = true), 442f)
        tracks.setStrength(80)
        correctByHand()
        tracks.setAutotune(false, 440f)
        fadeIn()
        saveFirst()
        val before = current.autotune
        pitch.opens.clear()
        val kept = Autotune(on = false, key = MusicalKey(2, minor = true), strength = 80, a4Hz = 442f)

        writeSound()

        assertNull(engine.writes.last().program.parts.single().tuning)
        assertEquals(kept, current.autotune)
        assertEquals(kept, document().tracks.single().autotune)
        assertFalse(state.unsaved)
        assertNull(map())
        assertEquals("the save searches nothing", 0, pitch.opens.size)

        tracks.undo()
        run()
        assertEquals(before, current.autotune)
        assertNotNull(map())
        assertTrue(state.unsaved)
        assertEquals(0, pitch.opens.size)

        // Done again, then switched on: the notes of the new sound are searched.
        writeSound(replace = false)
        assertEquals(kept, current.autotune)
        tracks.setAutotune(true, 440f)
        run()
        assertEquals(listOf(current.recording.file), pitch.opens)
        assertNotNull(map())
        assertTrue(state.unsaved)
    }

    @Test
    fun anAutotuneWithoutEffectIsKeptSwitchedOffAfterTheSoundIsSaved() {
        open()
        autotune()
        tracks.setKey(MusicalKey(0, minor = false), 440f)
        correctByHand(original = true)
        assertNull(NoteRules.tuning(current.autotune, map()))
        fadeIn()
        saveFirst()
        writeSound()
        assertEquals(Autotune(on = false, key = MusicalKey(0, minor = false)), current.autotune)
        assertEquals(current.autotune, document().tracks.single().autotune)
    }

    @Test
    fun noAutotuneIsKeptWhereOnlyTheDefaultsAreLeft() {
        open()
        autotune()
        tracks.setAutotune(false, 440f)
        fadeIn()
        saveFirst()
        writeSound()
        assertNull(current.autotune)
        assertNull(document().tracks.single().autotune)
        assertTrue(projectFile().readText().contains("\nversion=1\n"))
    }

    // Tempo

    /** "Jam" of the guitar and the sax, with the guitar at [tempo], open. No tool sets one yet: in the file. */
    private fun jamAt(tempo: Int) {
        savedJam()
        val saved = document()
        val tracks = saved.tracks.mapIndexed { i, track -> if (i == 0) track.copy(tempo = tempo) else track }
        projectFile().writeBytes(ProjectText.write(saved.copy(tracks = tracks), TextKind.Project))
        openProject()
        assertEquals(tempo, current.tempo)
    }

    @Test
    fun aProjectWithATempoOpensWithItAndKeepsIt() {
        jamAt(8_000)
        assertEquals(SECOND * 25 / 2, current.end)
        assertFalse(state.unsaved)
        change(-6)
        pass(1_000)
        assertEquals(8_000, copyDocument().tracks[0].tempo)
        save()
        assertEquals(listOf(8_000, SAME_TEMPO), document().tracks.map { it.tempo })
        leave()
        openProject()
        assertEquals(8_000, current.tempo)
    }

    @Test
    fun continueBringsBackTheTempo() {
        jamAt(8_000)
        change(-6)
        pass(1_000)
        start()
        continueWork()
        assertEquals(8_000, current.tempo)
    }

    @Test
    fun saveThisSoundBuildsTheTempoIn() {
        jamAt(8_000)
        assertTrue("a tempo alone", state.canSaveSound)
        val former = current
        tracks.select(FrameRange(RATE, 2 * RATE))
        run()
        saveSound(replace = true)

        assertEquals(8_000, engine.writes.last().program.parts.single().tempo)
        assertEquals(SAME_TEMPO, current.tempo)
        assertEquals(600_000L, current.numFrames)
        assertEquals(600_000L, current.recordedFrames)
        assertEquals("the same length", former.end, current.end)
        assertEquals("the same part, where it was heard", FrameRange(60_000, 120_000), state.selection)
        assertEquals((600_000 + 63) / 64, state.shapes.getValue(current.id).size)
        assertEquals(SAME_TEMPO, document().tracks[0].tempo)
        assertEquals(600_000L, document().tracks[0].recordedFrames)
    }

    @Test
    fun aShortSelectionIsStillOneAfterASoundIsMadeFaster() {
        jamAt(15_000)
        tracks.select(FrameRange(0, 2_400))
        run()
        saveSound(replace = true)
        assertEquals(FrameRange(0, 2_400), state.selection)
    }

    @Test
    fun undoOfSaveThisSoundBringsBackTheTempoAndTheShape() {
        jamAt(8_000)
        val former = current
        saveSound(replace = true)
        tracks.undo()
        run()
        assertEquals(former, current)
        assertEquals((480_000 + 63) / 64, state.shapes.getValue(current.id).size)
        assertEquals(former.recording.file, engine.reads.last().file)
    }

    @Test
    fun theShapeComesBackAlsoWhenUndoPassesAnEditMadeAfterTheSave() {
        jamAt(8_000)
        saveSound(replace = true)
        engine.formats[current.recording.file] = FakeTrackEngine.Format(48_000, 600_000)
        trim(FRAMES_OF_2_S)
        tracks.undo()
        run()
        tracks.undo()
        run()
        assertEquals(8_000, current.tempo)
        assertEquals((480_000 + 63) / 64, state.shapes.getValue(current.id).size)
    }

    @Test
    fun saveThisSoundWithRepeatOpenLeavesTheCursorWhereThePartIsHeard() {
        jamAt(8_000)
        tracks.select(FrameRange(RATE, 2 * RATE))
        run()
        tracks.openRepeat()
        run()
        saveSound(replace = true)
        assertNull(state.repeat)
        assertEquals(SECOND * 5 / 4, tracks.cursor.value)
    }

    /** At 90% the written file is half a frame shorter than the sound was heard: the time line shrinks. */
    private fun jamAt90WithTheCursorAtTheEnd(): Long {
        jamAt(9_000)
        val whole = state.whole
        tracks.tap(whole)
        run()
        assertEquals(FrameRange(0, whole), state.view)
        return whole
    }

    @Test
    fun aWholeViewStaysWholeAndTheCursorInsideAfterSaveThisSoundAtATempo() {
        val former = jamAt90WithTheCursorAtTheEnd()
        saveSound(replace = true)
        assertTrue("${state.whole}", state.whole < former)
        assertEquals(FrameRange(0, state.whole), state.view)
        assertEquals(state.whole, tracks.cursor.value)
        tracks.openRepeat()
        tracks.setCopies(5)
        run()
        assertEquals("still all of it", FrameRange(0, state.whole), state.view)
    }

    @Test
    fun aViewOfAPartStaysInsideAfterSaveThisSoundAtATempo() {
        val former = jamAt90WithTheCursorAtTheEnd()
        tracks.show(FrameRange(former - 2 * SECOND, former))
        run()
        saveSound(replace = true)
        assertEquals(FrameRange(state.whole - 2 * SECOND, state.whole), state.view)
    }

    @Test
    fun aWholeViewStaysWholeWhenUndoGivesTheTempoBack() {
        val former = jamAt90WithTheCursorAtTheEnd()
        saveSound(replace = true)
        tracks.undo()
        run()
        assertEquals(former, state.whole)
        assertEquals(FrameRange(0, former), state.view)
    }

    // Sections (ADR 0023)

    /** "Jam" of the guitar and the sax, open, the guitar split after 4 s and its second section at 80%. */
    private fun jamWithSections(): Track {
        savedJam()
        openProject()
        val wanted = current.split(4 * RATE).withTempo(1, 8_000)
        val saved = document()
        val tracks = saved.tracks.mapIndexed { i, track ->
            val sections = wanted.sections.map { SavedSection(it.start, it.tempo) }
            if (i == 0) track.copy(sections = sections) else track
        }
        leave()
        projectFile().writeBytes(ProjectText.write(saved.copy(tracks = tracks), TextKind.Project))
        openProject()
        assertEquals(wanted.sections, current.sections)
        return current
    }

    @Test
    fun sectionsAreFoundAgainInAProjectAndAfterACrash() {
        val former = jamWithSections()
        assertFalse(state.unsaved)
        assertTrue("set by hand", former.id in state.byHand)
        change(-6)
        pass(1_000)
        assertEquals(1, copyDocument().tracks[0].sections.size)
        start()
        continueWork()
        assertEquals(former.sections, current.sections)
        save()
        leave()
        openProject()
        assertEquals(former.sections, current.sections)
    }

    @Test
    fun saveThisSoundBuildsTheSectionsInAndKeepsThePlaces() {
        val former = jamWithSections()
        assertTrue("tempos alone", state.canSaveSound)
        // 4 s as recorded, then the rest, of 6 s, at 80%.
        tracks.select(FrameRange(2 * RATE, 6 * RATE))
        run()
        saveSound(replace = true)
        assertEquals(listOf(Section(4 * RATE, SAME_TEMPO)), current.sections)
        assertEquals("the same length", former.end, current.end)
        assertEquals("the same part, where it was heard", FrameRange(2 * RATE, 13 * RATE / 2), state.selection)
        assertEquals(((current.numFrames + 63) / 64).toInt(), state.shapes.getValue(current.id).size)
        tracks.undo()
        run()
        assertEquals(former, current)
    }

    /**
     * "Jam", open: the guitar, 20 minutes at 8 kHz, split at 10 minutes, at 70% and then 150%, with the second from
     * 10:00 heard again 11 minutes later. It lasts 28 minutes.
     */
    private fun longJam() {
        val second = 8_000L
        val format = FakeTrackEngine.Format(8_000, 1_200 * second)
        engine.formats[guitar.file] = format
        open()
        saveFirst()
        val saved = document()
        val repeat = Edit(EditKind.Repeat, FrameRange(600 * second, 601 * second), copies = 1, every = 660 * second)
        val track = saved.tracks.single().copy(
            tempo = 7_000, sections = listOf(SavedSection(600 * second, 15_000)), edits = listOf(repeat),
        )
        leave()
        projectFile().writeBytes(ProjectText.write(saved.copy(tracks = listOf(track)), TextKind.Project))
        engine.formats[sound(GUITAR)] = format
        openProject()
    }

    /** The silence between the copies is then of the section before: a cut slows it down, and **Cut** checks no end. */
    @Test
    fun saveThisSoundOfATrackOver31MinutesWritesNothing() {
        longJam()
        tracks.select(FrameRange(600 * 8_000L, 601 * 8_000L))
        tracks.apply(EditKind.Cut)
        run()
        assertEquals(17_588_571L, current.heardFrames)
        val former = current
        val file = projectFile().readText()
        val writes = engine.writes.size
        assertTrue("its dialog says so", state.soundTooLong)
        saveSound(replace = true)
        saveSound(replace = false)
        assertNull("never started", state.problem)
        assertEquals(writes, engine.writes.size)
        assertEquals(former, current)
        assertEquals(file, projectFile().readText())
        // Save works: the project reads back as it is.
        save()
        assertFalse(state.unsaved)
        leave()
        openProject()
        assertEquals(former.edits, current.edits)
        assertEquals(former.sections, current.sections)
        assertEquals(former.end, current.end)
    }

    // Even out (ADR 0022)

    /** "Jam" of the guitar and the sax, the guitar's first 4 s lasting a quarter longer, open. */
    private fun evenedJam() {
        savedJam()
        val saved = document()
        val points = listOf(EvenPoint(0, -9_600), EvenPoint(192_000, 230_400))
        val held = points.map { SavedPoint(it.frame, it.evened) }
        val tracks = saved.tracks.mapIndexed { i, track -> if (i == 0) track.copy(evening = held) else track }
        projectFile().writeBytes(ProjectText.write(saved.copy(tracks = tracks), TextKind.Project))
        openProject()
        assertEquals(points, current.evening)
    }

    @Test
    fun continueBringsBackTheEvening() {
        evenedJam()
        val points = current.evening
        assertFalse(state.unsaved)
        change(-6)
        pass(1_000)
        start()
        continueWork()
        assertEquals(points, current.evening)
    }

    @Test
    fun saveThisSoundWritesTheEvenedSound() {
        evenedJam()
        assertTrue("an evening alone", state.canSaveSound)
        val nodes = current.speedMap.nodes.asList()
        val former = current
        tracks.select(FrameRange(2 * RATE, 6 * RATE))
        run()
        saveSound(replace = true)

        assertEquals(nodes, engine.writes.last().program.parts.single().nodes)
        assertFalse(state.evened)
        // 10 s, of which 4 last 5.
        assertEquals(11 * RATE, current.recordedFrames)
        assertEquals(11 * RATE, current.numFrames)
        assertEquals("the same length", former.end, current.end)
        assertEquals("the same part, where it was heard", FrameRange(120_000, 336_000), state.selection)
        assertEquals((11 * RATE.toInt() + 63) / 64, state.shapes.getValue(current.id).size)
        assertTrue(document().tracks[0].evening.isEmpty())
        assertEquals(11L * RATE, document().tracks[0].recordedFrames)
    }

    /** The app with the lines of marks of the real library. */
    private fun startWithRealMarks() {
        val library = NativeBeatEngine()
        beats = object : BeatEngine by FakeBeatEngine() {
            override fun marked(
                marks: DoubleArray,
                found: FoundBeats?,
                likely: Double,
                soundSeconds: Double,
                sampleRate: Int,
                pieces: List<Piece>,
                neighbor: Boolean,
            ) = library.marked(marks, found, likely, soundSeconds, sampleRate, pieces, neighbor)
        }
        start()
        open()
        tracks.openTempo()
        run()
    }

    /** Marks at these seconds of the time line, of the current track. */
    private fun mark(vararg seconds: Double) {
        for (second in seconds) {
            tracks.tap((second * SECOND).roundToLong())
            tracks.markBeat(0)
            run()
        }
    }

    private fun program() = programOf(state.tracks, current, only = false, selection = null)

    private fun evenOut() {
        tracks.evenBeats()
        run()
        assertTrue(state.evened)
    }

    private fun asPlayed() {
        tracks.playAsPlayed()
        run()
    }

    @Test
    fun asPlayedIsExactAfterOpeningAgainAlsoWithAPointBeforeTheRecording() {
        startWithRealMarks()
        tracks.moveTo(current.id, 2 * SECOND)
        // The first mark, near 0:00 of the sound, is late for the others: their line has it earlier, before it.
        mark(2.01, 2.9, 3.9, 4.9, 5.9)
        saveFirst()
        // Of the project's copy of the sound.
        val before = program()
        evenOut()
        val points = current.evening
        assertTrue("before the recording: $points", points.first().evened < 0)
        val evened = program()
        save()
        leave()

        openProject()

        assertEquals(points, current.evening)
        assertEquals(evened, program())
        tracks.openTempo()
        run()
        asPlayed()
        assertEquals(before, program())
    }

    @Test
    fun asPlayedGivesBackExactlyTheStartAfterTwoEvenOutsAtATempo() {
        startWithRealMarks()
        tracks.moveTo(current.id, 3 * SECOND)
        tracks.setTempo(8_300)
        run()
        val random = Random(1)
        var evened = 0
        repeat(60) { set ->
            val start = current.start
            mark(*DoubleArray(4) { 4.0 + it * 0.9 + random.nextInt(100) / 1_000.0 })
            evenOut()
            mark(7.6 + random.nextInt(100) / 1_000.0)
            val once = current.evening
            evenOut()
            evened += if (current.evening != once) 1 else 0
            asPlayed()
            assertEquals("set $set", start, current.start)
            current.marks.forEach { tracks.removeMark(it) }
            run()
        }
        assertTrue(evened.toString(), evened > 50)
    }

    /**
     * "Jam" with 25 minutes of guitar evened to 80%, then slowed to 70%: it ends after 28.6 minutes, and would after
     * 35.7 as recorded.
     */
    private fun longEvenedJamSlowed() {
        savedJam()
        val saved = document()
        val frames = 25 * 60L * RATE
        val points = listOf(SavedPoint(0, 0), SavedPoint(frames - 5, (frames - 5) * 4 / 5))
        val long = saved.tracks.mapIndexed { i, track ->
            if (i == 0) track.copy(recordedFrames = frames, evening = points) else track
        }
        projectFile().writeBytes(ProjectText.write(saved.copy(tracks = long), TextKind.Project))
        engine.formats[sound(GUITAR)] = FakeTrackEngine.Format(RATE.toInt(), frames)
        openProject()
        tracks.openTempo()
        run()
        tracks.setTempo(7_000)
        run()
        assertEquals(7_000, current.tempo)
    }

    @Test
    fun anEvenedTrackSlowedPastItsRecordedLengthIsSavedAndOpensAgain() {
        longEvenedJamSlowed()
        val points = current.evening
        save()
        assertNull(state.problem)
        leave()
        openProject()
        assertEquals(7_000, current.tempo)
        assertEquals(points, current.evening)
    }

    @Test
    fun continueBringsBackAnEvenedTrackSlowedPastItsRecordedLength() {
        longEvenedJamSlowed()
        val points = current.evening
        pass(1_000)
        start()
        continueWork()
        assertEquals(2, state.tracks.size)
        assertEquals(7_000, current.tempo)
        assertEquals(points, current.evening)
    }

    @Test
    fun evenOutThatWouldEndAfter31MinutesChangesNothingAndSaysSo() {
        startWithRealMarks()
        val id = current.id
        // The 10 s end at the limit. The last beat is short: their line is longer than they are, and starts later.
        val start = TimeLine.LONGEST - 10 * SECOND
        tracks.moveTo(id, start)
        run()
        val at = start.toDouble() / SECOND
        mark(at + 1, at + 2, at + 3, at + 4, at + 4.8)
        val former = current

        tracks.evenBeats()
        run()

        assertEquals(former, current)
        assertEquals(EvenSaid.NoRoom(id), state.evenSaid)
        // With a second before the limit, it is evened.
        tracks.moveTo(id, start - SECOND)
        run()
        evenOut()
    }

    @Test
    fun asPlayedThatWouldEndAfter31MinutesChangesNothingAndTheWorkIsStillSaved() {
        longEvenedJamSlowed()
        val former = current

        asPlayed()

        assertEquals(former, current)
        assertEquals(EvenSaid.NoRoom(former.id), state.evenSaid)
        change(-6)
        pass(1_000)
        assertEquals(former.evening.size, copyDocument().tracks[0].evening.size)
        save()
        assertNull(state.problem)
        assertEquals(7_000, document().tracks[0].tempo)
        // At a higher BPM there is room.
        tracks.setTempo(9_000)
        run()
        asPlayed()
        assertFalse(state.evened)
    }
}

package com.muffledduck.app.projects

import com.muffledduck.app.fakes.FakeDisk
import com.muffledduck.app.record.NameProblem
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

/**
 * The list of projects (ADR 0015), on the real store and real files. The audio-control thread is a test dispatcher:
 * nothing is done before [settle].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProjectsControllerTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val scope = TestScope(StandardTestDispatcher())
    private val engine = StandardTestDispatcher(scope.testScheduler)

    /** Results posted to the main thread wait here while [holdPosts] is set. */
    private val posted = mutableListOf<() -> Unit>()
    private var holdPosts = false
    private val lines = mutableListOf<String>()
    private var canChange = true

    private lateinit var world: ProjectWorld
    private lateinit var disk: FakeDisk
    private lateinit var store: ProjectStore
    private lateinit var projects: ProjectsController

    private val state: ProjectsState get() = projects.state.value
    private val names: List<String> get() = state.projects.orEmpty().map { it.name }

    @Before
    fun setUp() {
        world = ProjectWorld(temporary.newFolder("music"))
        // Saved in this order: Lesson is the last one.
        save("Jam", listOf("guitar", "sax", "drums"), used = listOf(0))
        save("Blues", listOf("piano"))
        save("Lesson", listOf("voice"))
        open()
        projects.started(store.list(), null)
    }

    @After
    fun noNameAndNoPathInTheLog() {
        for (line in lines + world.log) {
            val secrets = listOf("Jam", "Blues", "Lesson", "Rock", "Folk", "Soul", "guitar", "sax", temporary.root.path)
            for (secret in secrets) {
                assertFalse(line, secret in line)
            }
        }
    }

    private fun open(privateFolder: Boolean = false) {
        disk = FakeDisk(SystemDisk())
        store = world.store(disk, privateFolder)
        projects = controller(store)
    }

    private fun controller(store: ProjectStore?, showFolder: ((File) -> Unit)? = null) = ProjectsController(
        store, scope, engine, { if (holdPosts) posted.add(it) else it() }, lines::add, { canChange }, showFolder,
    )

    private fun save(name: String, sounds: List<String>, used: List<Int> = sounds.indices.toList()) {
        world.save(world.store(), world.request(name, sounds.map { world.copy(it) }, used = used))
    }

    private fun settle() = scope.runCurrent()

    private fun runPosted() {
        while (posted.isNotEmpty()) {
            posted.removeAt(0)()
        }
    }

    private fun entry(name: String): ProjectEntry = state.projects!!.single { it.name == name }

    /** Work that waits: of [project] if any, with a sound in each of [soundsIn], else in the recordings. */
    private fun waiting(project: String? = null, soundsIn: List<String> = emptyList()): Waiting {
        val places = soundsIn.map { Place.Project(it) as Place }.ifEmpty { listOf(Place.Recordings) }
        val sounds = places.mapIndexed { index, place -> SoundRef("s$index", "s$index.wav", place) }
        val document = ProjectDocument("w", 2, 0, sounds, listOf(world.track(0)), project = project)
        return Waiting(project ?: "s0", 1, document)
    }

    private fun startedWith(waiting: Waiting) = projects.started(store.list(), waiting)

    /** The three actions, each of which would change "Jam". */
    private val actions: List<Pair<String, (ProjectEntry) -> Unit>> = listOf(
        "rename" to { entry -> projects.rename(entry, "Rock") },
        "delete" to { entry -> projects.delete(entry) },
        "remove unused" to { entry -> projects.removeUnused(entry) },
    )

    // The list

    @Test
    fun nothingBeforeTheStart() {
        val fresh = controller(store)

        assertEquals(ProjectsState(), fresh.state.value)
    }

    @Test
    fun listsTheLastSavedFirstWithTracksSizesAndUnusedSounds() {
        assertEquals(listOf("Lesson", "Blues", "Jam"), names)
        val jam = entry("Jam")
        assertEquals(1, jam.tracks)
        assertEquals(listOf("guitar", "sax", "drums"), jam.sounds)
        assertEquals(listOf("sax", "drums"), jam.unused.map { it.name })
        assertEquals(world.folder("Jam").listFiles()!!.sumOf { it.length() }, jam.sizeBytes)

        // What the user put there is not of the project's size.
        world.file("Jam", "notes.txt").writeText("mine")
        projects.changed(store.list())
        assertEquals(jam.sizeBytes, entry("Jam").sizeBytes)
    }

    @Test
    fun aDamagedOrNewerProjectShowsOnlyItsSize() {
        world.file("Jam", "project.muffledduck").writeText("broken")
        world.file("Blues", "project.muffledduck").writeText("MuffledDuck project\nversion=99\nend\n")

        projects.changed(store.list())

        for (name in listOf("Jam", "Blues")) {
            assertNull(entry(name).tracks)
            assertEquals(world.folder(name).listFiles()!!.sumOf { it.length() }, entry(name).sizeBytes)
            assertFalse(entry(name).canDelete)
        }
    }

    // Rename

    @Test
    fun renamesOnTheEngineThreadAndShowsTheListOnTheMainThread() {
        holdPosts = true
        val before = state

        projects.rename(entry("Jam"), "Rock")

        assertEquals(emptyList<String>(), disk.operations)
        assertEquals(before.copy(changing = true), state)
        settle()
        assertTrue(world.folder("Rock").isDirectory)
        assertEquals(before.copy(changing = true), state)
        runPosted()
        assertEquals(listOf("Lesson", "Blues", "Rock"), names)
        assertNull(state.problem)
    }

    @Test
    fun aRenameThatFailsSaysSoAndKeepsTheName() {
        disk.failAt = 0

        projects.rename(entry("Jam"), "Rock")
        settle()

        assertEquals(ProjectsProblem.NotChanged, state.problem)
        assertEquals(listOf("Lesson", "Blues", "Jam"), names)
        assertEquals(listOf("projects: rename: not done"), lines)
    }

    @Test
    fun aNameThatIsTakenIsNotUsed() {
        projects.rename(entry("Jam"), "blues")
        settle()

        assertEquals(ProjectsProblem.NotChanged, state.problem)
        assertEquals(listOf("Lesson", "Blues", "Jam"), names)
    }

    // Delete

    @Test
    fun deletesAProjectAndNoRecording() {
        projects.delete(entry("Jam"))
        settle()

        assertEquals(listOf("Lesson", "Blues"), names)
        assertFalse(world.folder("Jam").exists())
        assertTrue(File(world.recordings, "guitar.wav").isFile)
        assertNull(state.problem)
    }

    @Test
    fun aDeleteThatFailsKeepsTheProjectInTheList() {
        disk.failAt = 0

        projects.delete(entry("Jam"))
        settle()

        assertEquals(ProjectsProblem.NotChanged, state.problem)
        assertEquals(listOf("Lesson", "Blues", "Jam"), names)
        assertEquals(listOf("projects: delete: not done"), lines)
    }

    @Test
    fun aDeleteThatIsCutShortIsGoneFromTheList() {
        // After the rename of the project file and the sync of its folder.
        disk.failAt = 2

        projects.delete(entry("Jam"))
        settle()

        assertEquals(listOf("Lesson", "Blues"), names)
        assertNull(state.problem)
    }

    @Test
    fun aDamagedProjectIsNotDeletedInAFolderThatIsTheUsers() {
        world.file("Jam", "project.muffledduck").writeText("broken")
        projects.changed(store.list())

        projects.delete(entry("Jam"))
        settle()

        assertEquals(ProjectsProblem.NotChanged, state.problem)
        assertNotNull(entry("Jam"))
    }

    @Test
    fun aDamagedProjectIsDeletedInAPrivateFolder() {
        world.file("Jam", "project.muffledduck").writeText("broken")
        open(privateFolder = true)
        projects.started(store.list(), null)

        projects.delete(entry("Jam"))
        settle()

        assertEquals(listOf("Lesson", "Blues"), names)
    }

    // Remove unused sounds

    @Test
    fun removesTheUnusedSounds() {
        val size = entry("Jam").sizeBytes

        projects.removeUnused(entry("Jam"))
        settle()

        assertEquals(listOf("guitar"), entry("Jam").sounds)
        assertEquals(emptyList<String>(), entry("Jam").unused.map { it.name })
        assertTrue(entry("Jam").sizeBytes < size)
        assertNull(state.problem)
    }

    @Test
    fun aRemovalThatFailsSaysSoAndKeepsTheSounds() {
        disk.failAt = 0

        projects.removeUnused(entry("Jam"))
        settle()

        assertEquals(ProjectsProblem.NotChanged, state.problem)
        assertEquals(listOf("sax", "drums"), entry("Jam").unused.map { it.name })
        assertEquals(listOf("projects: remove unused: not done"), lines)
    }

    // Refusals

    private fun assertRefused(reason: String) {
        val before = state
        for ((what, act) in actions) {
            act(entry("Jam"))
            settle()

            assertEquals(what, emptyList<String>(), disk.operations)
            assertEquals(what, before, state)
            assertEquals("projects: $what refused: $reason", lines.removeAt(0))
        }
    }

    @Test
    fun nothingChangesWhileATakeRunsOrSomethingIsSaved() {
        canChange = false

        assertRefused("not now")

        canChange = true
        projects.delete(entry("Jam"))
        settle()
        assertEquals(listOf("Lesson", "Blues"), names)
    }

    @Test
    fun theProjectOfTheWaitingWorkIsLocked() {
        startedWith(waiting(project = "jam"))

        assertTrue(projects.isLocked(entry("Jam")))
        assertFalse(projects.isLocked(entry("Blues")))
        assertRefused("unsaved work needs it")
    }

    @Test
    fun aProjectWhoseSoundsTheWaitingWorkNeedsIsLocked() {
        startedWith(waiting(soundsIn = listOf("Blues", "JAM")))

        assertTrue(projects.isLocked(entry("Jam")))
        assertTrue(projects.isLocked(entry("Blues")))
        assertFalse(projects.isLocked(entry("Lesson")))
        assertRefused("unsaved work needs it")
    }

    @Test
    fun workOnRecordingsOnlyLocksNoProject() {
        startedWith(waiting())

        assertFalse(state.projects!!.any { projects.isLocked(it) })
        projects.delete(entry("Jam"))
        settle()
        assertEquals(listOf("Lesson", "Blues"), names)
    }

    @Test
    fun onceTheWorkIsAnsweredItsProjectIsFree() {
        startedWith(waiting(project = "Jam"))

        projects.answered()

        assertNull(state.waiting)
        assertFalse(projects.isLocked(entry("Jam")))
        projects.rename(entry("Jam"), "Rock")
        settle()
        assertEquals(listOf("Lesson", "Blues", "Rock"), names)
    }

    @Test
    fun theWaitingWorkStaysThroughAnotherProjectsChange() {
        val work = waiting(project = "Jam")
        startedWith(work)

        projects.delete(entry("Blues"))
        settle()

        assertEquals(work, state.waiting)
        assertEquals(listOf("Lesson", "Jam"), names)
    }

    @Test
    fun theWaitingWorkStaysWhenTheListComesAgain() {
        val work = waiting(project = "Jam")
        startedWith(work)

        projects.changed(store.list())

        assertEquals(work, state.waiting)
        assertTrue(projects.isLocked(entry("Jam")))
    }

    // The names that the waiting work needs

    @Test
    fun noProjectIsGivenTheNameThatTheWaitingWorkNeeds() {
        // The folders of the work's projects were removed outside the app.
        startedWith(waiting(project = "Rock", soundsIn = listOf("Folk")))

        for (name in listOf("Rock", " rock.wav ", "FOLK")) {
            projects.rename(entry("Blues"), name)
            settle()

            assertEquals(name, emptyList<String>(), disk.operations)
            assertEquals(name, "projects: rename refused: unsaved work needs the name", lines.removeAt(0))
        }
        assertFalse(state.changing)
        projects.rename(entry("Blues"), "Soul")
        settle()
        assertEquals(listOf("Lesson", "Soul", "Jam"), names)
    }

    @Test
    fun theTakenNamesAreThoseOfTheProjectsAndThoseThatTheWaitingWorkNeeds() {
        assertEquals(listOf("Lesson", "Blues", "Jam"), projects.takenNames())

        startedWith(waiting(project = "Rock", soundsIn = listOf("Folk", "Jam")))

        assertEquals(setOf("Lesson", "Blues", "Jam", "Rock", "Folk"), projects.takenNames().toSet())
        assertEquals(NameProblem.AlreadyUsed, FileNames.problem("rock", projects.takenNames()))
    }

    // Two taps

    @Test
    fun aSecondTapDoesNothingUntilTheFirstActionHasEnded() {
        holdPosts = true
        val jam = entry("Jam")
        val blues = entry("Blues")

        projects.removeUnused(jam)
        projects.removeUnused(jam)
        projects.delete(blues)
        settle()
        val done = disk.operations.toList()
        // Done on the engine thread, the list not yet on the screen.
        projects.delete(blues)
        settle()

        assertEquals(done, disk.operations)
        assertTrue(world.folder("Blues").isDirectory)
        val dropped = "refused: another action is running"
        assertEquals(
            listOf("projects: remove unused $dropped", "projects: delete $dropped", "projects: delete $dropped"),
            lines,
        )
        runPosted()
        holdPosts = false
        projects.delete(entry("Blues"))
        settle()
        assertEquals(listOf("Lesson", "Jam"), names)
    }

    @Test
    fun theStateSaysThatAnActionRunsUntilItsListIsShown() {
        holdPosts = true
        assertFalse(state.changing)

        projects.delete(entry("Blues"))

        assertTrue(state.changing)
        settle()
        assertTrue(state.changing)
        projects.changed(store.list())
        assertTrue(state.changing)
        runPosted()
        assertFalse(state.changing)
        assertEquals(listOf("Lesson", "Jam"), names)
    }

    @Test
    fun theListIsReadWithTheActionAndNotOnTheMainThread() {
        holdPosts = true
        projects.delete(entry("Blues"))
        settle()

        // What comes to the disk after the engine thread is done is not in the list it posted.
        save("Later", listOf("flute"))
        runPosted()

        assertEquals(listOf("Lesson", "Jam"), names)
    }

    // An unexpected exception

    @Test
    fun anActionThatThrowsEndsAndSaysSo() {
        val broken = object : Disk by SystemDisk() {
            override fun rename(from: File, to: File): Unit = throw IllegalStateException("${from.path} is odd")
        }
        projects = controller(world.store(broken))
        projects.started(store.list(), null)

        projects.rename(entry("Jam"), "Rock")
        settle()

        assertFalse(state.changing)
        assertEquals(ProjectsProblem.NotChanged, state.problem)
        assertEquals(listOf("Lesson", "Blues", "Jam"), names)
        assertEquals(listOf("projects: rename failed: IllegalStateException"), lines)
    }

    @Test
    fun aListThatThrowsEndsTheActionAndKeepsTheFormerList() {
        var broken = false
        val folder = object : File(world.projects.path) {
            override fun list(): Array<String>? = if (broken) throw SecurityException(path) else super.list()
        }
        val odd = object : Disk by SystemDisk() {
            override fun syncFolder(folder: File) {
                broken = true
            }
        }
        projects = controller(ProjectStore(folder, world.recordings, false, { 1 }, odd, { 0 }, world.log::add))
        projects.started(store.list(), null)

        projects.rename(entry("Jam"), "Rock")
        settle()

        assertFalse(state.changing)
        assertEquals(ProjectsProblem.NotChanged, state.problem)
        assertEquals(listOf("Lesson", "Blues", "Jam"), names)
        assertEquals(listOf("projects: rename: list failed: SecurityException"), lines)
    }

    // The message

    @Test
    fun theMessageGoesAtTheNextAction() {
        disk.failAt = 0
        projects.rename(entry("Jam"), "Rock")
        settle()

        projects.rename(entry("Jam"), "Rock")

        assertNull(state.problem)
        settle()
        assertNull(state.problem)
    }

    @Test
    fun theMessageGoesWhenTheListComesAgain() {
        disk.failAt = 0
        projects.rename(entry("Jam"), "Rock")
        settle()

        projects.changed(store.list())

        assertNull(state.problem)
    }

    // Without projects, and the PC's folders

    @Test
    fun withoutAStoreNothingHappens() {
        val jam = entry("Jam")
        val none = controller(null)

        none.rename(jam, "Rock")
        none.delete(jam)
        none.removeUnused(jam)
        settle()

        assertEquals(ProjectsState(), none.state.value)
        assertTrue(world.folder("Jam").isDirectory)
    }

    @Test
    fun showsAFolderOnlyWhereItCan() {
        val shown = mutableListOf<File>()

        controller(store, shown::add).showFolder!!(entry("Jam").folder)

        assertEquals(listOf(world.folder("Jam")), shown)
        assertNull(projects.showFolder)
    }
}

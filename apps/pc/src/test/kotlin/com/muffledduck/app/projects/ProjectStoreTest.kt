package com.muffledduck.app.projects

import com.muffledduck.app.fakes.FakeDisk
import com.muffledduck.app.fakes.Stopped
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.record.Recording
import com.muffledduck.app.tracks.Edit
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeNoException
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The folders of one test: the recordings, and the projects in them, as on the PC. */
class ProjectWorld(val root: File) {
    val recordings = File(root, "rec").apply { mkdirs() }
    val projects = File(recordings, "Projects")
    val log = mutableListOf<String>()
    private var time = 1_000_000L

    fun store(disk: Disk = SystemDisk(), private: Boolean = false) =
        ProjectStore(projects, recordings, private, ::duration, disk, { time++ }, { log.add(it) })

    /** A file that starts with "bad" cannot be read; another has its size as its length. */
    private fun duration(file: File): Long? =
        if (file.readBytes().decodeToString().startsWith("bad")) null else file.length()

    fun recording(name: String, content: String = "sound of $name"): Recording {
        val file = File(recordings, "$name.wav")
        file.writeText(content)
        return Recording(name, file, file.length(), file.length())
    }

    fun folder(name: String) = File(projects, name)

    fun file(project: String, name: String) = File(folder(project), name)

    fun copy(name: String, recording: Recording = recording(name)) = ProjectSound(recording, Make.Copy)

    /** A sound that the save works out: its file gets [content]. */
    fun write(name: String, content: String, made: Made = Made.Done, bytes: Long = content.length.toLong()) =
        ProjectSound(
            Recording(name, File(recordings, "nowhere.wav"), 0, null),
            Make.Write(bytes) { to ->
                to.writeText(content)
                made
            },
        )

    /** What a save answered for a sound, to be kept by the next one. */
    fun keep(recording: Recording) = ProjectSound(recording, Make.Keep)

    /** One track for each of [used], which are indexes of [sounds]. */
    fun request(
        name: String,
        sounds: List<ProjectSound>,
        isNew: Boolean = true,
        used: List<Int> = sounds.indices.toList(),
        revision: Long = 1,
        work: String = "work",
    ) = SaveRequest(name, isNew, sounds) { refs ->
        ProjectDocument(work, revision, 0, refs, used.map { track(it) })
    }

    fun track(sound: Int) = SavedTrack(
        sound,
        48_000,
        1000,
        1000,
        listOf(Edit(EditKind.Trim, FrameRange(1, 900))),
        sound.toLong(),
        -3,
        false,
    )

    fun save(store: ProjectStore, request: SaveRequest): SaveOutcome.Saved =
        store.save(request) {} as SaveOutcome.Saved

    fun read(project: String): ProjectDocument =
        (ProjectText.read(file(project, PROJECT).readBytes(), TextKind.Project) as ReadText.Read).document

    fun writeProject(project: String, document: ProjectDocument) {
        folder(project).mkdirs()
        file(project, PROJECT).writeBytes(ProjectText.write(document, TextKind.Project))
    }

    fun names(project: String): List<String> = folder(project).list().orEmpty().sorted()

    /** Every entry below [of], with its content and its time; a link is not followed. */
    fun snapshot(of: File): Map<String, String> =
        of.list().orEmpty().flatMap { name ->
            val file = File(of, name)
            when {
                Files.isSymbolicLink(file.toPath()) -> listOf(name to "link")
                file.isDirectory -> listOf(name to "folder") + snapshot(file).map { "$name/${it.key}" to it.value }
                else -> listOf(name to "${file.readBytes().decodeToString()} ${file.lastModified()}")
            }
        }.toMap()

    fun link(at: File, to: File): File {
        try {
            Files.createSymbolicLink(at.toPath(), to.toPath())
        } catch (e: IOException) {
            // Windows without the right to make links.
            assumeNoException(e)
        }
        return at
    }

    /** Where case tells files apart, a name of ours in another case is one more file of the user. */
    val otherCase = "Guitar.wav".takeUnless { System.getProperty("os.name").startsWith("Windows") }

    /** A .wav, a text and a folder that the user put into [project], and [otherCase]. */
    fun putUsersFiles(project: String) {
        file(project, "mine.wav").writeText("my own sound")
        file(project, "notes.txt").writeText("my own notes")
        file(project, "takes").mkdirs()
        file(project, "takes/one.wav").writeText("my own take")
        otherCase?.let { file(project, it).writeText("my own other case") }
    }

    fun usersFiles(project: String): Map<String, String> =
        snapshot(folder(project)).filterKeys {
            it == "mine.wav" || it == "notes.txt" || it.startsWith("takes") || it == otherCase
        }

    companion object {
        const val PROJECT = "project.muffledduck"
        const val JOURNAL = "save.muffledduck"
        const val DELETING = "project.muffledduck.deleting"
    }
}

class ProjectStoreTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val world by lazy { ProjectWorld(temporary.root) }
    private val store by lazy { world.store() }

    private val project = ProjectWorld.PROJECT
    private val journal = ProjectWorld.JOURNAL

    private fun saveJam(vararg sounds: String = arrayOf("guitar", "sax")): SaveOutcome.Saved =
        world.save(store, world.request("Jam", sounds.map { world.copy(it) }))

    private fun entry(name: String = "Jam") = store.list().single { it.name == name }

    // Saving

    @Test
    fun aFirstSaveMakesAProjectWithCopies() {
        val guitar = world.recording("guitar")
        val before = world.snapshot(world.recordings)
        val saved = world.save(store, world.request("Jam", listOf(world.copy("guitar", guitar)), used = listOf(0, 0, 0)))
        assertEquals(listOf("guitar.wav", project), world.names("Jam"))
        assertArrayEquals(guitar.file.readBytes(), world.file("Jam", "guitar.wav").readBytes())
        assertEquals(before, world.snapshot(world.recordings).filterKeys { !it.startsWith("Projects") })
        assertEquals(world.file("Jam", "guitar.wav"), saved.sounds.single().file)
        assertEquals("guitar", saved.sounds.single().name)
        assertEquals(guitar.sizeBytes, saved.sounds.single().sizeBytes)
        assertEquals(guitar.durationMs, saved.sounds.single().durationMs)
        assertEquals(emptyList<String>(), saved.missing)

        val opened = store.open("Jam") as OpenedProject.Read
        val copy = world.file("Jam", "guitar.wav")
        val made = OwnedFile("guitar.wav", copy.length(), copy.lastModified())
        assertEquals(listOf(SoundRef("guitar", "guitar.wav", made = made)), opened.document.sounds)
        assertEquals(List(3) { world.track(0) }, opened.document.tracks)
        assertTrue(opened.document.savedAtMs >= 1_000_000)
        assertEquals(saved.sounds, opened.sounds)
    }

    @Test
    fun aLaterSaveCopiesOnlyWhatIsNew() {
        val first = saveJam("guitar")
        val disk = FakeDisk(SystemDisk())
        val later = world.request(
            "Jam",
            listOf(world.keep(first.sounds[0]), world.copy("drums")),
            isNew = false,
            revision = 2,
        )
        world.save(world.store(disk), later)
        assertEquals(1, disk.operations.count { it.startsWith("copy ") })
        assertEquals(listOf("drums.wav", "guitar.wav", project), world.names("Jam"))
        assertEquals(2, world.read("Jam").revision)
    }

    @Test
    fun soundsGetNamesOfTheirOwn() {
        val sax = world.recording("sax solo")
        val store = world.store()
        world.folder("Jam").mkdirs()
        val saved = world.save(
            store,
            world.request(
                "Jam",
                listOf(
                    world.copy("sax solo", sax),
                    world.copy("sax solo", sax),
                    world.copy("x", sax.copy(name = "a:b\nc")),
                    world.copy("x", sax.copy(name = "con")),
                    world.copy("x", sax.copy(name = "")),
                ),
            ),
        )
        assertEquals(listOf("sax solo", "sax solo (2)", "a:b-c", "con", "sound"), saved.sounds.map { it.name })
        assertEquals(
            listOf("sax solo.wav", "sax solo (2).wav", "a-b-c.wav", "con_.wav", "sound.wav"),
            saved.sounds.map { it.file.name },
        )
    }

    @Test
    fun aNewSoundNeverTakesTheNameOfAFileThatIsThere() {
        val first = saveJam("guitar")
        world.file("Jam", "DRUMS.wav").writeText("my own")
        world.file("Jam", "new-1.wav.saving.txt").writeText("my own")
        val saved = world.save(
            store,
            world.request("Jam", listOf(world.keep(first.sounds[0]), world.copy("drums")), isNew = false),
        )
        assertEquals("drums (2).wav", saved.sounds[1].file.name)
        assertEquals("my own", world.file("Jam", "DRUMS.wav").readText())
        assertEquals("my own", world.file("Jam", "new-1.wav.saving.txt").readText())
    }

    @Test
    fun saveAsSharesNoFile() {
        val first = saveJam()
        val before = world.snapshot(world.folder("Jam"))
        val other = world.save(store, world.request("Jam 2", first.sounds.map { ProjectSound(it, Make.Copy) }))
        assertEquals(before, world.snapshot(world.folder("Jam")))
        assertEquals(listOf("guitar.wav", project, "sax.wav"), world.names("Jam 2"))
        assertTrue(other.sounds.all { it.file.parentFile == world.folder("Jam 2") })
    }

    @Test
    fun aNameThatIsTakenIsRefused() {
        saveJam()
        File(world.projects, "Blues").writeText("a file")
        world.folder("Full").mkdirs()
        world.file("Full", "x").writeText("x")
        val before = world.snapshot(world.projects)
        for (name in listOf("Jam", "JAM", "blues", "Full", "", "..", ".", "a/b", "a\\b", "CON", ".x", "x.", " x")) {
            val outcome = store.save(world.request(name, listOf(world.copy("guitar")))) {}
            assertEquals(name, SaveOutcome.NotSaved, outcome)
        }
        assertEquals(before, world.snapshot(world.projects))
        assertFalse(File(world.recordings, project).exists())
    }

    @Test
    fun anEmptyFolderIsUsed() {
        world.folder("jam").mkdirs()
        saveJam()
        assertEquals(listOf("Jam"), world.projects.list()!!.toList())
        assertEquals(3, world.names("Jam").size)
    }

    @Test
    fun aMissingSourceDoesNotStopTheSave() {
        val guitar = world.recording("guitar")
        val sax = world.recording("sax")
        sax.file.delete()
        val saved = world.save(
            store,
            world.request("Jam", listOf(world.copy("guitar", guitar), world.copy("sax", sax))),
        )
        assertEquals(listOf("sax"), saved.missing)
        assertNull(saved.sounds[1].durationMs)
        assertEquals(world.file("Jam", "sax.wav"), saved.sounds[1].file)
        assertEquals(listOf("guitar.wav", project), world.names("Jam"))
        assertEquals("sax.wav", world.read("Jam").sounds[1].file)

        // Kept while it is missing, and there again with its file.
        val again = world.save(store, world.request("Jam", saved.sounds.map { world.keep(it) }, isNew = false))
        assertEquals(listOf("sax"), again.missing)
        world.file("Jam", "sax.wav").writeText("back")
        val opened = store.open("Jam") as OpenedProject.Read
        assertEquals(4L, opened.sounds[1].durationMs)
    }

    @Test
    fun aSourceThatFailsStopsTheSave() {
        val first = saveJam("guitar")
        val before = world.snapshot(world.folder("Jam"))
        val broken = Recording("sax", File(world.recordings, "sax.wav").apply { mkdirs() }, 0, null)
        val outcome = store.save(
            world.request("Jam", listOf(world.keep(first.sounds[0]), world.copy("sax", broken)), isNew = false),
        ) {}
        assertEquals("sax", (outcome as SaveOutcome.SoundGone).name)
        assertEquals(before, world.snapshot(world.folder("Jam")))
    }

    @Test
    fun aSoundThatCannotBeWorkedOutLeavesTheProject() {
        val first = saveJam("guitar")
        val before = world.snapshot(world.folder("Jam"))
        fun save(made: Made) = store.save(
            world.request("Jam", listOf(world.write("guitar", "edited", made)), isNew = false),
        ) {}
        assertEquals("guitar", (save(Made.SoundGone) as SaveOutcome.SoundGone).name)
        assertEquals(SaveOutcome.TooLoud, save(Made.TooLoud))
        assertEquals(SaveOutcome.NotSaved, save(Made.NotWritten))
        assertEquals(before, world.snapshot(world.folder("Jam")))
        assertEquals(1, first.sounds.size)
    }

    /** *Save this sound* turned down: the level of its track is known once the sound is written. */
    @Test
    fun theTracksOfTheFileAreThoseOfTheDocumentOnceTheSoundsAreWritten() {
        saveJam("guitar")
        var level = -3
        val write = world.write("guitar", "edited")
        val content = write.make as Make.Write
        val sound = ProjectSound(write.recording, Make.Write(content.bytes) { to -> content.to(to).also { level = 1 } })
        val outcome = store.save(
            SaveRequest("Jam", false, listOf(sound)) { refs ->
                ProjectDocument("work", 2, 0, refs, listOf(world.track(0).copy(levelDb = level)))
            },
        ) {}
        assertTrue("$outcome ${world.log}", outcome is SaveOutcome.Saved)
        assertEquals(1, world.read("Jam").tracks.single().levelDb)
    }

    @Test
    fun aSaveWithNothingTurnedDownWritesTheDocumentAsItWasAskedFirst() {
        saveJam("guitar")
        val asked = world.request("Jam", listOf(world.write("guitar", "edited")), isNew = false, revision = 2)
        var first: ProjectDocument? = null
        val outcome = store.save(
            SaveRequest("Jam", false, asked.sounds) { refs ->
                asked.document(refs).also { first = first ?: it }
            },
        ) {}
        assertTrue("$outcome ${world.log}", outcome is SaveOutcome.Saved)
        val written = world.read("Jam")
        // But what the store itself puts in.
        val expected = first!!.copy(
            savedAtMs = written.savedAtMs, sounds = written.sounds, leftovers = written.leftovers, project = null,
        )
        assertArrayEquals(
            ProjectText.write(expected, TextKind.Project), world.file("Jam", ProjectWorld.PROJECT).readBytes(),
        )
    }

    @Test
    fun aWriterThatStopsLeavesNothingAfterTheRecovery() {
        saveJam("guitar")
        val before = world.snapshot(world.folder("Jam"))
        val half = ProjectSound(
            Recording("guitar", File(world.recordings, "nowhere.wav"), 0, null),
            Make.Write(10) { to ->
                to.writeText("half")
                throw Stopped()
            },
        )
        assertThrows(Stopped::class.java) { store.save(world.request("Jam", listOf(half), isNew = false)) {} }
        world.store().recover(null)
        assertEquals(before, world.snapshot(world.folder("Jam")))
    }

    @Test
    fun replaceMakesTheFormerSoundALeftoverAndUndoBringsItBack() {
        val first = saveJam("guitar")
        val saved = world.save(store, world.request("Jam", listOf(world.write("guitar", "edited")), isNew = false))
        assertEquals("guitar (2).wav", saved.sounds[0].file.name)
        assertEquals("guitar", saved.sounds[0].name)
        assertEquals("edited", saved.sounds[0].file.readText())
        assertEquals(6L, saved.sounds[0].durationMs)
        assertEquals(listOf("guitar (2).wav", "guitar.wav", project), world.names("Jam"))
        val former = first.sounds[0].file
        assertEquals(
            listOf(OwnedFile("guitar.wav", former.length(), former.lastModified())),
            world.read("Jam").leftovers,
        )

        // Undo, then Save: the former sound is listed again, and the new one is the leftover.
        world.save(store, world.request("Jam", listOf(world.keep(first.sounds[0])), isNew = false))
        assertEquals("guitar.wav", world.read("Jam").sounds.single().file)
        assertEquals("guitar (2).wav", world.read("Jam").leftovers.single().file)

        store.tidy("Jam")
        assertEquals(listOf("guitar.wav", project), world.names("Jam"))
        assertEquals(emptyList<OwnedFile>(), world.read("Jam").leftovers)
    }

    @Test
    fun aLeftoverThatChangedIsTheUsersNow() {
        saveJam("guitar")
        world.save(store, world.request("Jam", listOf(world.write("guitar", "edited")), isNew = false))
        world.file("Jam", "guitar.wav").writeText("the user's own work")
        store.tidy("Jam")
        assertEquals("the user's own work", world.file("Jam", "guitar.wav").readText())
        assertEquals(emptyList<OwnedFile>(), world.read("Jam").leftovers)
        assertTrue(store.delete("Jam"))
        assertEquals(listOf("guitar.wav"), world.names("Jam"))
    }

    @Test
    fun aSaveWithoutSpaceDoesNothingOnTheDisk() {
        saveJam("guitar")
        val disk = FakeDisk(SystemDisk())
        val huge = world.write("guitar", "x", bytes = Long.MAX_VALUE / 4)
        val outcome = world.store(disk).save(world.request("Jam", listOf(huge), isNew = false)) {}
        assertEquals(SaveOutcome.NotSaved, outcome)
        assertEquals(emptyList<String>(), disk.operations)
        assertTrue(world.log.last().contains("free"))
    }

    @Test
    fun aSaveThatPassesALimitDoesNothingOnTheDisk() {
        val disk = FakeDisk(SystemDisk())
        val sax = world.recording("sax")
        val outcome = world.store(disk).save(world.request("Jam", List(1001) { world.copy("sax", sax) }, used = listOf(0))) {}
        assertEquals(SaveOutcome.NotSaved, outcome)
        assertEquals(emptyList<String>(), disk.operations)
        assertFalse(world.folder("Jam").exists())
    }

    @Test
    fun whatIsReadBackMustBeWhatWasWritten() {
        saveJam("guitar")
        val before = world.snapshot(world.folder("Jam"))
        val real = SystemDisk()
        val lying = object : Disk by real {
            override fun write(file: File, bytes: ByteArray) {
                real.write(file, bytes.decodeToString().replace("revision=7", "revision=8").encodeToByteArray())
            }
        }
        val request = world.request("Jam", listOf(world.copy("drums")), isNew = false, revision = 7)
        assertEquals(SaveOutcome.NotSaved, world.store(lying).save(request) {})
        assertEquals(before, world.snapshot(world.folder("Jam")))
    }

    @Test
    fun aSaveThatFailsAfterTheReplacementIsSaved() {
        val whole = FakeDisk(SystemDisk())
        world.save(world.store(whole), world.request("Whole", listOf(world.copy("guitar"))))
        val replacement = whole.operations.indexOfFirst { it.endsWith(" $project") }
        // The sync of the folder, and the deletion of the journal.
        assertEquals(whole.operations.size, replacement + 3)
        for (at in replacement + 1..replacement + 2) {
            val disk = FakeDisk(SystemDisk()).apply { failAt = at }
            val outcome = world.store(disk).save(world.request("Jam$at", listOf(world.copy("guitar")))) {}
            assertTrue(whole.operations[at], outcome is SaveOutcome.Saved)
            assertTrue(store.open("Jam$at") is OpenedProject.Read)
        }
    }

    @Test
    fun aLongSaveSaysHowFarItIs() {
        val percent = mutableListOf<Int>()
        store.save(world.request("Small", listOf(world.copy("guitar")))) { percent.add(it) }
        assertEquals(emptyList<Int>(), percent)
        // What is said of the size of a sound that is worked out counts.
        val sounds = listOf(
            world.write("one", "x", bytes = 200_000_000),
            world.write("two", "y", bytes = 200_000_000),
        )
        store.save(world.request("Long", sounds)) { percent.add(it) }
        assertEquals(listOf(0, 50, 100), percent)
    }

    @Test
    fun theOrderOfASave() {
        val disk = FakeDisk(SystemDisk())
        world.save(world.store(disk), world.request("Jam", listOf(world.copy("guitar"), world.copy("sax"))))
        val commit = listOf(
            "write save.muffledduck.saving",
            "sync save.muffledduck.saving",
            "replace save.muffledduck.saving save.muffledduck",
            "syncFolder Jam",
            "rename new-1.wav.saving guitar.wav",
            "rename new-2.wav.saving sax.wav",
            "syncFolder Jam",
            "write project.muffledduck.saving",
            "sync project.muffledduck.saving",
            "replace project.muffledduck.saving project.muffledduck",
            "syncFolder Jam",
            "delete save.muffledduck",
        )
        assertEquals(
            listOf(
                "makeFolder Jam",
                "syncFolder Projects",
                "write save.muffledduck",
                "copy guitar.wav new-1.wav.saving",
                "sync new-1.wav.saving",
                "copy sax.wav new-2.wav.saving",
                "sync new-2.wav.saving",
            ) + commit,
            disk.operations,
        )
    }

    @Test
    fun theFolderOfProjectsIsSyncedAfterARenameAndADelete() {
        saveJam("guitar")
        val disk = FakeDisk(SystemDisk())
        val store = world.store(disk)
        assertTrue(store.rename("Jam", "Blues"))
        assertEquals(listOf("rename Jam Blues", "syncFolder Projects"), disk.operations)
        disk.operations.clear()
        assertTrue(store.delete("Blues"))
        assertEquals(
            listOf(
                "rename project.muffledduck project.muffledduck.deleting",
                "syncFolder Blues",
                "delete guitar.wav",
                "delete project.muffledduck.deleting",
                "delete Blues",
                "syncFolder Projects",
            ),
            disk.operations,
        )
    }

    // Files that are not as the app made them

    private val theirs = "the user's own sound, longer than any of ours"

    private class Users(
        val world: ProjectWorld,
        val store: ProjectStore,
        val first: SaveOutcome.Saved,
        val missing: Boolean,
    )

    /**
     * Two projects "Jam", of guitar, used, and sax, unused. The user put a file where sax was missing from the start,
     * and one in place of the sax that the app made.
     */
    private fun users(): List<Users> =
        listOf(true, false).map { missing ->
            val world = ProjectWorld(temporary.newFolder())
            val store = world.store()
            val sax = world.recording("sax")
            if (missing) {
                sax.file.delete()
            }
            val request = world.request(
                "Jam",
                listOf(world.copy("guitar"), world.copy("sax", sax)),
                used = listOf(0),
            )
            val first = world.save(store, request)
            world.file("Jam", "sax.wav").writeText(theirs)
            Users(world, store, first, missing)
        }

    private fun Users.sax() = world.file("Jam", "sax.wav")

    private fun Users.save(vararg sounds: ProjectSound): SaveOutcome.Saved =
        world.save(store, world.request("Jam", sounds.toList(), isNew = false, used = listOf(0)))

    private fun Users.replaceSax() = save(world.keep(first.sounds[0]), world.write("sax", "edited"))

    private fun Users.undo() = save(world.keep(first.sounds[0]), world.keep(first.sounds[1]))

    @Test
    fun aChangedSoundIsOpenedAndASaveKeepsWhatWasRecorded() {
        for (users in users()) {
            val made = users.world.read("Jam").sounds[1].made
            val opened = users.store.open("Jam") as OpenedProject.Read
            assertEquals(theirs.length.toLong(), opened.sounds[1].durationMs)
            users.undo()
            assertEquals(made, users.world.read("Jam").sounds[1].made)
        }
    }

    @Test
    fun replaceAndTidyKeepTheUsersFile() {
        for (users in users()) {
            users.replaceSax()
            users.store.tidy("Jam")
            assertEquals(theirs, users.sax().readText())
            assertEquals(emptyList<OwnedFile>(), users.world.read("Jam").leftovers)
        }
    }

    @Test
    fun undoAndSaveKeepTheUsersFileAndWhatWasRecorded() {
        for (users in users()) {
            val made = users.world.read("Jam").sounds[1].made
            users.replaceSax()
            users.undo()
            assertEquals(made, users.world.read("Jam").sounds[1].made)
            users.store.tidy("Jam")
            assertEquals(theirs, users.sax().readText())
            users.replaceSax()
            users.store.tidy("Jam")
            assertEquals(theirs, users.sax().readText())
        }
    }

    @Test
    fun aFileThatReplacedANewSoundStaysAfterAnUndo() {
        for (users in users()) {
            val replaced = users.replaceSax()
            replaced.sounds[1].file.writeText(theirs)
            users.undo()
            users.store.tidy("Jam")
            assertEquals(theirs, replaced.sounds[1].file.readText())
        }
    }

    // A sound that the app never made is not its file to delete; one that the user changed is named in the question.

    @Test
    fun removeUnusedRemovesTheNamedSoundsThatTheAppMade() {
        for (users in users()) {
            assertTrue(users.store.removeUnused("Jam"))
            assertEquals(users.missing, users.sax().exists())
            assertEquals(listOf("guitar"), users.world.read("Jam").sounds.map { it.name })
            assertEquals(emptyList<OwnedFile>(), users.world.read("Jam").leftovers)
        }
    }

    @Test
    fun deleteRemovesTheNamedSoundsThatTheAppMade() {
        for (users in users()) {
            assertTrue(users.store.delete("Jam"))
            assertFalse(users.world.file("Jam", "guitar.wav").exists())
            assertEquals(if (users.missing) listOf("sax.wav") else emptyList(), users.world.names("Jam"))
        }
    }

    /** "Jam" with guitar and sax, and the user's "Guitar.wav" beside ours: one name on Windows, two here. */
    private fun otherCase(): File {
        assumeFalse(System.getProperty("os.name").startsWith("Windows"))
        saveJam()
        return world.file("Jam", "Guitar.wav").apply { writeText(theirs) }
    }

    private fun resumedDeleteKeeps(stop: FakeDisk.() -> Unit) {
        val users = otherCase()
        val disk = FakeDisk(SystemDisk()).apply(stop)
        try {
            world.store(disk).delete("Jam")
        } catch (e: Stopped) {
            // The app ended.
        }
        world.store().recover(null)
        assertEquals(theirs, users.readText())
        assertEquals(listOf("Guitar.wav"), world.names("Jam"))
    }

    @Test
    fun aDeleteStoppedAfterASoundKeepsTheOtherCase() = resumedDeleteKeeps { stopAfter = 2 }

    @Test
    fun aDeleteStoppedBeforeTheNextSoundKeepsTheOtherCase() = resumedDeleteKeeps { stopBefore = 3 }

    @Test
    fun aDeleteThatFailedKeepsTheOtherCase() = resumedDeleteKeeps { failAt = 3 }

    @Test
    fun anOtherCaseIsDeletedOnlyIfItIsOurFile() {
        assumeFalse(System.getProperty("os.name").startsWith("Windows"))
        saveJam()
        // Ours under another case, and the user's where ours was.
        assertTrue(world.file("Jam", "guitar.wav").renameTo(world.file("Jam", "Guitar.wav")))
        world.file("Jam", "sax.wav").delete()
        world.file("Jam", "SAX.wav").writeText(theirs)
        assertTrue(store.delete("Jam"))
        assertEquals(listOf("SAX.wav"), world.names("Jam"))
    }

    @Test
    fun removeUnusedAndASaveLeaveAnOtherCaseAlone() {
        assumeFalse(System.getProperty("os.name").startsWith("Windows"))
        world.save(
            store,
            world.request("Jam", listOf(world.copy("guitar"), world.copy("sax")), used = listOf(0)),
        )
        world.file("Jam", "sax.wav").delete()
        world.file("Jam", "SAX.wav").writeText(theirs)
        // A save keeps the name under which the project has the sound: another is not taken over.
        val opened = store.open("Jam") as OpenedProject.Read
        val saved = world.save(
            store,
            world.request("Jam", opened.sounds.map { world.keep(it) }, isNew = false, used = listOf(0)),
        )
        assertEquals(world.file("Jam", "SAX.wav"), saved.sounds[1].file)
        assertEquals("sax.wav", world.read("Jam").sounds[1].file)
        assertTrue(store.removeUnused("Jam"))
        assertEquals(theirs, world.file("Jam", "SAX.wav").readText())
    }

    @Test
    fun aResumedDeleteKeepsASoundThatChanged() {
        saveJam()
        world.file("Jam", "sax.wav").writeText(theirs)
        val disk = FakeDisk(SystemDisk()).apply { stopAfter = 1 }
        assertThrows(Stopped::class.java) { world.store(disk).delete("Jam") }
        store.recover(null)
        assertEquals(listOf("sax.wav"), world.names("Jam"))
    }

    @Test
    fun aResumedRemoveOfUnusedKeepsASoundThatChanged() {
        world.save(
            store,
            world.request("Jam", listOf(world.copy("guitar"), world.copy("sax")), used = listOf(0)),
        )
        world.file("Jam", "sax.wav").writeText(theirs)
        val whole = FakeDisk(SystemDisk())
        // Stopped once the project file no longer lists the sound.
        val replaced = 2
        whole.stopAfter = replaced
        assertThrows(Stopped::class.java) { world.store(whole).removeUnused("Jam") }
        store.recover(null)
        assertEquals(theirs, world.file("Jam", "sax.wav").readText())
        assertEquals(listOf("guitar"), world.read("Jam").sounds.map { it.name })
    }

    @Test
    fun anEmptyFileOfTimeZeroIsNoRecordedFile() {
        val users = users().first()
        users.replaceSax()
        users.sax().writeText("")
        assertTrue(users.sax().setLastModified(0))
        users.store.tidy("Jam")
        assertTrue(users.sax().exists())
    }

    @Test
    fun whatNoQuestionNamesStaysThroughRemoveUnusedAndDelete() {
        for (users in users()) {
            users.save(users.world.keep(users.first.sounds[0]), users.world.write("sax", "edited"), users.world.copy("drums"))
            assertTrue(users.store.removeUnused("Jam"))
            assertEquals(theirs, users.sax().readText())
        }
        for (users in users()) {
            users.replaceSax()
            assertTrue(users.store.delete("Jam"))
            assertEquals(theirs, users.sax().readText())
        }
    }

    // Opening and listing

    @Test
    fun aSoundThatIsNotWholeHasNoLength() {
        saveJam("guitar", "sax")
        world.file("Jam", "guitar.wav").delete()
        world.file("Jam", "sax.wav").writeText("bad")
        val opened = store.open("Jam") as OpenedProject.Read
        assertEquals(listOf(null, null), opened.sounds.map { it.durationMs })
        assertEquals(listOf("guitar", "sax"), opened.sounds.map { it.name })
    }

    @Test
    fun aSoundThatIsALinkHasNoLength() {
        saveJam("guitar")
        world.file("Jam", "guitar.wav").delete()
        world.link(world.file("Jam", "guitar.wav"), File(world.recordings, "guitar.wav"))
        assertNull((store.open("Jam") as OpenedProject.Read).sounds.single().durationMs)
    }

    @Test
    fun aNameThatDiffersOnlyByCaseIsFound() {
        saveJam("guitar")
        world.file("Jam", "guitar.wav").renameTo(world.file("Jam", "Guitar.WAV"))
        val opened = store.open("Jam") as OpenedProject.Read
        assertEquals(world.file("Jam", "Guitar.WAV"), opened.sounds.single().file)
        world.save(store, world.request("Jam", listOf(world.keep(opened.sounds[0])), isNew = false))
        assertEquals(emptyList<OwnedFile>(), world.read("Jam").leftovers)
    }

    @Test
    fun whatIsNotThereIsGone() {
        assertEquals(OpenedProject.Gone, store.open("Jam"))
        world.folder("Jam").mkdirs()
        assertEquals(OpenedProject.Gone, store.open("Jam"))
        saveJam()
        assertEquals(OpenedProject.Gone, store.open("../Projects/Jam"))
    }

    @Test
    fun theListHasTheLastSavedFirst() {
        assertEquals(emptyList<ProjectEntry>(), store.list())
        saveJam()
        world.save(store, world.request("Blues", listOf(world.copy("guitar"), world.copy("sax")), used = listOf(1)))
        world.putUsersFiles("Blues")
        world.folder("empty").mkdirs()
        File(world.projects, "file").writeText("x")
        if (!System.getProperty("os.name").startsWith("Windows")) {
            world.writeProject("Jam.", world.read("Jam"))
            world.writeProject("CON", world.read("Jam"))
        }
        val disk = FakeDisk(SystemDisk())
        val listed = world.store(disk).list()
        assertEquals(listOf("Blues", "Jam"), listed.map { it.name })
        assertEquals(emptyList<String>(), disk.operations)

        val blues = listed[0]
        assertEquals(world.folder("Blues"), blues.folder)
        assertEquals(1, blues.tracks)
        assertEquals(listOf("guitar", "sax"), blues.sounds)
        assertEquals(listOf("guitar"), blues.unused.map { it.name })
        assertEquals(world.file("Blues", "guitar.wav"), blues.unused.single().file)
        val own = listOf(project, "guitar.wav", "sax.wav").sumOf { world.file("Blues", it).length() }
        assertEquals(own, blues.sizeBytes)
        assertEquals(world.read("Blues").savedAtMs, blues.savedAtMs)
        assertTrue(blues.canDelete)
    }

    @Test
    fun aProjectCopiedElsewhereOpens() {
        saveJam()
        val other = ProjectWorld(temporary.newFolder("other"))
        world.folder("Jam").copyRecursively(other.folder("Jam"))
        val opened = other.store().open("Jam") as OpenedProject.Read
        assertEquals(listOf("guitar", "sax"), opened.sounds.map { it.name })
        assertTrue(opened.sounds.all { it.durationMs != null })
    }

    @Test
    fun whatIsIgnoredAndWhatIsDamagedIsLoggedWithoutNames() {
        saveJam("guitar")
        val file = world.file("Jam", project)
        file.writeText(file.readText().replace("revision=", "colour=red\nrevision="))
        store.open("Jam")
        assertTrue(world.log.any { it.contains("ignored") })
        file.writeText("MuffledDuck project\nversion=1\nend\n")
        store.open("Jam")
        assertTrue(world.log.last().contains("damaged"))
        assertFalse(world.log.any { it.contains("guitar") || it.contains("Jam") })
    }

    // Damaged and newer

    private fun damage(content: String = "not a project") {
        saveJam("guitar", "sax")
        world.file("Jam", project).writeText(content)
        world.file("Jam", "broken.wav").writeText("bad")
        world.file("Jam", "a.WAV").writeText("a")
        // Also with what a stopped save leaves.
        world.file("Jam", journal).writeBytes(ProjectText.writeJournal(emptyList()))
        world.file("Jam", "new-1.wav.saving").writeText("half")
        world.file("Jam", "project.muffledduck.saving").writeText("half")
    }

    private val newer = "MuffledDuck project\nversion=99\nend\n"

    @Test
    fun aDamagedProjectIsOnlyRead() {
        onlyRead("not a project")
    }

    @Test
    fun aNewerProjectIsOnlyRead() {
        onlyRead(newer)
    }

    private fun onlyRead(content: String) {
        damage(content)
        val before = world.snapshot(world.folder("Jam"))
        store.recover(null)
        val entry = entry()
        assertNull(entry.tracks)
        assertEquals(emptyList<String>(), entry.sounds)
        assertFalse(entry.canDelete)
        assertEquals(world.folder("Jam").listFiles()!!.sumOf { it.length() }, entry.sizeBytes)
        val opened = store.open("Jam")
        if (content == newer) {
            assertEquals(OpenedProject.Newer, opened)
        } else {
            val damaged = opened as OpenedProject.Damaged
            assertEquals(listOf("a", "guitar", "sax"), damaged.sounds.map { it.name })
            assertEquals(listOf("broken"), damaged.unreadable)
            // Save: copies, in a new project.
            world.save(store, world.request("Jam (2)", damaged.sounds.map { ProjectSound(it, Make.Copy) }))
            assertEquals(listOf("a.wav", "guitar.wav", project, "sax.wav"), world.names("Jam (2)"))
        }
        val request = world.request("Jam", listOf(world.copy("drums")), isNew = false)
        assertEquals(SaveOutcome.NotSaved, store.save(request) {})
        store.tidy("Jam")
        assertFalse(store.removeUnused("Jam"))
        assertFalse(store.delete("Jam"))
        store.recover(null)
        assertEquals(before, world.snapshot(world.folder("Jam")))
    }

    @Test
    fun onThePhoneADamagedProjectIsDeletedWhole() {
        damage()
        world.file("Jam", "inner").mkdirs()
        world.file("Jam", "inner/x").writeText("x")
        val outside = temporary.newFolder("outside")
        File(outside, "keep.txt").writeText("keep")
        world.link(world.file("Jam", "away"), outside)
        world.link(world.file("Jam", "also"), File(outside, "keep.txt"))
        val phone = world.store(private = true)
        assertTrue(phone.list().single().canDelete)
        assertTrue(phone.delete("Jam"))
        assertFalse(world.folder("Jam").exists())
        assertEquals("keep", File(outside, "keep.txt").readText())
    }

    @Test
    fun aDeleteOfADamagedProjectThatStoppedGoesOn() {
        damage(newer)
        val disk = FakeDisk(SystemDisk()).apply { stopAfter = 3 }
        assertThrows(Stopped::class.java) { world.store(disk, private = true).delete("Jam") }
        world.store(private = true).recover(null)
        assertFalse(world.folder("Jam").exists())
    }

    @Test
    fun aJournalThatTheAppDidNotWriteStopsEverything() {
        val both = saveJam("guitar", "sax")
        // A leftover, and a sound that no track uses: neither goes.
        val first = world.save(
            store,
            world.request(
                "Jam",
                listOf(world.write("guitar", "edited"), world.keep(both.sounds[1])),
                isNew = false,
                used = listOf(0),
            ),
        )
        world.file("Jam", journal).writeText("my own list")
        world.file("Jam", "new-1.wav.saving").writeText("x")
        val before = world.snapshot(world.folder("Jam"))
        store.recover(null)
        store.tidy("Jam")
        assertFalse(store.removeUnused("Jam"))
        val request = world.request("Jam", listOf(world.keep(first.sounds[0])), isNew = false)
        assertEquals(SaveOutcome.NotSaved, store.save(request) {})
        assertEquals(before, world.snapshot(world.folder("Jam")))
        // In a folder without a project file too.
        world.folder("Other").mkdirs()
        world.file("Other", journal).writeText("my own list")
        store.recover(null)
        assertEquals(listOf(journal), world.names("Other"))
    }

    @Test
    fun aDeleteCleansNothingBesideAJournalThatIsNotOurs() {
        saveJam("guitar")
        world.file("Jam", journal).writeText("my own list")
        world.file("Jam", "new-1.wav.saving").writeText("x")
        assertTrue(store.delete("Jam"))
        assertEquals(listOf("new-1.wav.saving", journal), world.names("Jam"))
    }

    // Links

    @Test
    fun aLinkedProjectFileIsDamagedAndNotWrittenThrough() {
        saveJam("guitar")
        val outside = temporary.newFile("outside")
        world.file("Jam", project).renameTo(outside.also { it.delete() })
        world.link(world.file("Jam", project), outside)
        val before = outside.readText()
        assertTrue(store.open("Jam") is OpenedProject.Damaged)
        assertNull(entry().tracks)
        val request = world.request("Jam", listOf(world.copy("drums")), isNew = false)
        assertEquals(SaveOutcome.NotSaved, store.save(request) {})
        assertFalse(store.delete("Jam"))
        assertEquals(before, outside.readText())
        assertTrue(Files.isSymbolicLink(world.file("Jam", project).toPath()))
    }

    @Test
    fun aLinkAtATemporaryNameIsNotWrittenThrough() {
        val first = saveJam("guitar")
        val outside = temporary.newFile("outside").apply { writeText("keep") }
        for (name in listOf("project.muffledduck.saving", "save.muffledduck.saving", "new-1.wav.saving")) {
            val link = world.link(world.file("Jam", name), outside)
            store.save(
                world.request("Jam", listOf(world.keep(first.sounds[0]), world.copy("drums")), isNew = false),
            ) {}
            store.recover(null)
            assertEquals(name, "keep", outside.readText())
            assertTrue(name, Files.isSymbolicLink(link.toPath()))
            link.delete()
        }
    }

    @Test
    fun aLinkInAProjectIsNotCopied() {
        val first = saveJam("guitar")
        val outside = temporary.newFile("outside").apply { writeText("private") }
        world.file("Jam", "guitar.wav").delete()
        world.link(world.file("Jam", "guitar.wav"), outside)
        val saved = world.save(store, world.request("Other", listOf(ProjectSound(first.sounds[0], Make.Copy))))
        assertEquals(listOf("guitar"), saved.missing)
        assertEquals(listOf(project), world.names("Other"))
    }

    @Test
    fun deleteKeepsALinkAndWhatItLeadsTo() {
        saveJam("guitar")
        val outside = temporary.newFile("outside").apply { writeText("keep") }
        world.file("Jam", "guitar.wav").delete()
        world.link(world.file("Jam", "guitar.wav"), outside)
        assertTrue(store.delete("Jam"))
        assertEquals("keep", outside.readText())
        assertEquals(listOf("guitar.wav"), world.names("Jam"))
    }

    // The user's files

    @Test
    fun theUsersFilesStayThroughEveryAction() {
        val first = saveJam("guitar", "sax")
        world.putUsersFiles("Jam")
        val users = world.usersFiles("Jam")
        fun unchanged(after: String) = assertEquals(after, users, world.usersFiles("Jam"))

        val kept = first.sounds.map { world.keep(it) }
        world.save(store, world.request("Jam", kept + world.copy("drums"), isNew = false, used = listOf(0, 1)))
        unchanged("save")
        val broken = Recording("x", File(world.recordings, "x.wav").apply { mkdirs() }, 0, null)
        store.save(world.request("Jam", kept + world.copy("x", broken), isNew = false)) {}
        unchanged("failed save")
        store.recover(null)
        unchanged("recover")
        assertTrue(store.removeUnused("Jam"))
        unchanged("remove unused")
        store.tidy("Jam")
        unchanged("tidy")
        assertTrue(store.delete("Jam"))
        unchanged("delete")
        assertEquals(listOfNotNull(world.otherCase, "mine.wav", "notes.txt", "takes"), world.names("Jam"))
        assertEquals(emptyList<ProjectEntry>(), store.list())
    }

    // The menus

    @Test
    fun removeUnusedRemovesOnlyThose() {
        world.save(
            store,
            world.request("Jam", listOf("a", "b", "c").map { world.copy(it) }, used = listOf(2, 0, 2)),
        )
        val saved = world.read("Jam")
        assertEquals(listOf("b"), entry().unused.map { it.name })
        assertTrue(store.removeUnused("Jam"))
        assertEquals(listOf("a.wav", "c.wav", project), world.names("Jam"))
        val after = world.read("Jam")
        assertEquals(listOf(saved.sounds[0], saved.sounds[2]), after.sounds)
        assertEquals(listOf(1, 0, 1), after.tracks.map { it.sound })
        assertEquals(saved.tracks.map { it.start }, after.tracks.map { it.start })
        assertEquals(saved.savedAtMs, after.savedAtMs)
        assertEquals(saved.revision, after.revision)
        assertEquals(emptyList<OwnedFile>(), after.leftovers)
    }

    @Test
    fun deleteRemovesTheProjectAndNoRecording() {
        saveJam()
        assertTrue(store.delete("Jam"))
        assertFalse(world.folder("Jam").exists())
        assertEquals(setOf("guitar.wav", "sax.wav", "Projects"), world.recordings.list()!!.toSet())
        assertFalse(store.delete("Jam"))
    }

    @Test
    fun renameMovesTheFolder() {
        saveJam()
        world.save(store, world.request("Blues", listOf(world.copy("guitar"))))
        world.folder("empty").mkdirs()
        for (refused in listOf("Blues", "blues", "", "a/b", "..", "CON", "x.")) {
            assertFalse(refused, store.rename("Jam", refused))
        }
        assertFalse(store.rename("None", "Other"))
        assertTrue(store.rename("Jam", "Jam"))
        assertTrue(store.rename("Jam", "JAM"))
        assertEquals("JAM", entry("JAM").name)
        assertTrue(store.rename("JAM", " Empty "))
        assertEquals(setOf("Empty", "Blues"), world.projects.list()!!.toSet())
        assertEquals(3, world.names("Empty").size)
    }

    @Test
    fun aDamagedProjectCanBeRenamedAndALinkedFolderCannot() {
        damage()
        assertTrue(store.rename("Jam", "Old"))
        world.save(store, world.request("Real", listOf(world.copy("guitar"))))
        val outside = File(temporary.root, "moved")
        assertTrue(world.folder("Real").renameTo(outside))
        world.link(world.folder("Real"), outside)
        assertFalse(store.rename("Real", "Other"))
        assertTrue(store.open("Real") is OpenedProject.Read)
    }

    @Test
    fun aProjectWithAFileOfAnOldDeleteCanBeDeleted() {
        saveJam("guitar")
        world.file("Jam", project).copyTo(world.file("Jam", ProjectWorld.DELETING))
        assertTrue(store.delete("Jam"))
        assertFalse(world.folder("Jam").exists())
    }

    @Test
    fun aFileOfThatNameThatIsNoProjectFileStays() {
        saveJam("guitar")
        world.file("Jam", ProjectWorld.DELETING).writeText("my own")
        val before = world.snapshot(world.folder("Jam"))
        assertFalse(store.delete("Jam"))
        assertEquals(before, world.snapshot(world.folder("Jam")))
    }

    @Test
    fun aRenameThatFailsPutsTheEmptyFolderBack() {
        saveJam("guitar")
        world.folder("blues").mkdirs()
        val disk = FakeDisk(SystemDisk()).apply { failAt = 1 }
        assertFalse(world.store(disk).rename("Jam", "Blues"))
        assertEquals(setOf("Jam", "blues"), world.projects.list()!!.toSet())
    }

    // The start of the app

    @Test
    fun aLinkToAnotherProjectDoesNotGetRoundTheWaitingWork() {
        saveJam("guitar")
        world.save(store, world.request("Jam", listOf(world.write("guitar", "edited")), isNew = false))
        world.link(world.folder("Zed"), world.folder("Jam"))
        val before = world.snapshot(world.folder("Jam"))
        store.recover(ProjectDocument("w", 1, 0, emptyList(), emptyList(), project = "Jam"))
        store.tidy("Zed")
        assertEquals(before, world.snapshot(world.folder("Jam")))
    }

    @Test
    fun theStartAndTidyDeleteNothingThroughALinkedFolder() {
        saveJam("guitar")
        world.save(store, world.request("Jam", listOf(world.write("guitar", "edited")), isNew = false))
        val outside = File(temporary.root, "moved")
        assertTrue(world.folder("Jam").renameTo(outside))
        world.link(world.folder("Jam"), outside)
        File(outside, "new-1.wav.saving").writeText("half")
        fun unchanged() {
            val before = world.snapshot(outside)
            store.recover(null)
            store.tidy("Jam")
            assertEquals(before, world.snapshot(outside))
        }
        unchanged()
        File(outside, journal).writeBytes(ProjectText.writeJournal(emptyList()))
        unchanged()
        assertTrue(File(outside, project).renameTo(File(outside, ProjectWorld.DELETING)))
        unchanged()
    }

    @Test
    fun theStartTidiesAllButWhatWaitingWorkNames() {
        for (name in listOf("Jam", "Blues", "Third")) {
            world.save(store, world.request(name, listOf(world.copy("guitar"))))
            world.save(store, world.request(name, listOf(world.write("guitar", "edited")), isNew = false))
        }
        val waiting = ProjectDocument(
            "w",
            1,
            0,
            listOf(SoundRef("guitar", "guitar.wav", Place.Project("blues"))),
            listOf(world.track(0)),
            project = "jam",
        )
        store.recover(waiting)
        assertEquals(3, world.names("Jam").size)
        assertEquals(3, world.names("Blues").size)
        assertEquals(listOf("guitar (2).wav", project), world.names("Third"))
    }

    @Test
    fun theStartFinishesADelete() {
        saveJam()
        world.file("Jam", project).renameTo(world.file("Jam", ProjectWorld.DELETING))
        assertEquals(emptyList<ProjectEntry>(), store.list())
        store.recover(null)
        assertFalse(world.folder("Jam").exists())
    }

    @Test
    fun theFilesOfWaitingWork() {
        saveJam("guitar")
        val document = ProjectDocument(
            "w",
            1,
            0,
            listOf(
                SoundRef("sax", "sax.wav", Place.Recordings),
                SoundRef("guitar", "guitar.wav", Place.Project("Jam")),
            ),
            listOf(world.track(0)),
        )
        assertEquals(
            listOf(File(world.recordings, "sax.wav"), world.file("Jam", "guitar.wav")),
            store.files(document),
        )
    }

    @Test
    fun aSavedRevisionMakesTheSafetyCopyOutOfDate() {
        world.save(store, world.request("Jam", listOf(world.copy("guitar")), revision = 5, work = "abc"))
        fun waiting(work: String, revision: Long) =
            ProjectDocument(work, revision, 0, emptyList(), emptyList())
        assertTrue(store.isOutdated(waiting("abc", 4)))
        assertTrue(store.isOutdated(waiting("abc", 5)))
        assertFalse(store.isOutdated(waiting("abc", 6)))
        assertFalse(store.isOutdated(waiting("other", 1)))
    }

    @Test
    fun noLineOfTheLogHasAName() {
        saveJam("guitar")
        val failing = FakeDisk(SystemDisk()).apply {
            failAt = 2
            failure = { java.nio.file.AccessDeniedException(world.file("Jam", "guitar.wav").path) }
        }
        world.store(failing).save(world.request("Jam", listOf(world.copy("drums")), isNew = false)) {}
        store.delete("Jam")
        assertTrue(world.log.any { it.contains("not saved") })
        assertFalse(world.log.any { it.contains("Jam") || it.contains("guitar") || it.contains("drums") })
    }

    // Which project it is (the time of its last save)

    @Test
    fun aSaveIntoAProjectWithAnotherTimeWritesNothing() {
        val first = saveJam()
        val folder = world.folder("Jam")
        assertEquals(world.read("Jam").savedAtMs, first.savedAtMs)
        // What a stopped save left, which a save cleans up first.
        File(folder, "new-1.wav.saving").writeText("cut")
        File(folder, journal).writeBytes(ProjectText.writeJournal(emptyList()))
        val before = world.snapshot(folder)
        val sounds = first.sounds.map(world::keep)
        fun into(savedAtMs: Long?) = SaveRequest("Jam", false, sounds, savedAtMs) { refs ->
            ProjectDocument("work", 2, 0, refs, listOf(world.track(0)))
        }

        for (other in listOf(0L, first.savedAtMs - 1, first.savedAtMs + 1)) {
            assertEquals(SaveOutcome.NotSaved, world.store().save(into(other)) {})
            assertEquals(before, world.snapshot(folder))
        }
        val again = world.save(world.store(), into(first.savedAtMs))
        assertEquals(world.read("Jam").savedAtMs, again.savedAtMs)
    }
}

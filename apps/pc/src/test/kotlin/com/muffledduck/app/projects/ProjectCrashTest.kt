package com.muffledduck.app.projects

import com.muffledduck.app.fakes.FakeDisk
import com.muffledduck.app.fakes.Stopped
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The app ended before, during and after every operation of each action, and of the recovery that follows (AC15);
 * each operation failing once (AC16). A project is then as before or as after, never otherwise.
 */
class ProjectCrashTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val project = ProjectWorld.PROJECT

    private class Scenario(
        /** Makes what is there before, and answers the action. */
        val prepare: (ProjectWorld) -> (ProjectStore) -> Unit,
        val private: Boolean = false,
        /** A file of "Jam" that the user wrote, and that stays whatever happens. */
        val theirs: String? = null,
        /** A changed sound that the question names: gone, or, after a stop, still there as the user wrote it. */
        val mayStay: String? = null,
        /** The safety copy that waits at the start. It names "Jam". */
        val waiting: ProjectDocument? = null,
    )

    private fun jam(world: ProjectWorld): SaveOutcome.Saved {
        val saved = world.save(
            world.store(unflushed),
            world.request("Jam", listOf(world.copy("guitar"), world.copy("sax")), used = listOf(0)),
        )
        world.putUsersFiles("Jam")
        return saved
    }

    private fun replaced(world: ProjectWorld): Pair<SaveOutcome.Saved, SaveOutcome.Saved> {
        val first = jam(world)
        val second = world.save(
            world.store(unflushed),
            world.request(
                "Jam",
                listOf(world.write("guitar", "edited"), world.keep(first.sounds[1])),
                isNew = false,
                revision = 2,
            ),
        )
        return first to second
    }

    private fun saving(request: SaveRequest): (ProjectStore) -> Unit = { store -> store.save(request) {} }

    private val firstSave = Scenario({ world ->
        saving(world.request("Jam", listOf(world.copy("guitar"), world.copy("sax"))))
    })
    private val laterSave = Scenario({ world ->
        val first = jam(world)
        saving(
            world.request(
                "Jam",
                first.sounds.map { world.keep(it) } + world.copy("drums"),
                isNew = false,
                revision = 2,
            ),
        )
    })
    private val replace = Scenario({ world ->
        val first = jam(world)
        saving(
            world.request(
                "Jam",
                listOf(world.write("guitar", "edited"), world.keep(first.sounds[1])),
                isNew = false,
                revision = 2,
            ),
        )
    })
    /** *Save this sound* turned down: the level of the track is raised once the sound is written. */
    private val replaceTurnedDown = Scenario({ world ->
        val first = jam(world)
        var raised = 0
        val edited = world.write("guitar", "turned down")
        val write = edited.make as Make.Write
        val sound = ProjectSound(edited.recording, Make.Write(write.bytes) { to -> write.to(to).also { raised = 4 } })
        saving(
            SaveRequest("Jam", false, listOf(sound, world.keep(first.sounds[1]))) { refs ->
                val guitar = world.track(0)
                ProjectDocument("work", 2, 0, refs, listOf(guitar.copy(levelDb = guitar.levelDb + raised)))
            },
        )
    })
    private val saveAs = Scenario({ world ->
        val first = jam(world)
        saving(world.request("Other", first.sounds.map { ProjectSound(it, Make.Copy) }, revision = 2))
    })
    private val undoThenSave = Scenario({ world ->
        val (first, _) = replaced(world)
        saving(world.request("Jam", first.sounds.map { world.keep(it) }, isNew = false, revision = 3))
    })
    private val tidy = Scenario({ world ->
        replaced(world)
        val action: (ProjectStore) -> Unit = { it.tidy("Jam") }
        action
    })
    private val delete = Scenario({ world ->
        replaced(world)
        val action: (ProjectStore) -> Unit = { it.delete("Jam") }
        action
    })
    private val removeUnused = Scenario({ world ->
        jam(world)
        val action: (ProjectStore) -> Unit = { it.removeUnused("Jam") }
        action
    })
    private val deleteDamaged = Scenario({ world ->
        jam(world)
        world.file("Jam", project).writeText("damaged")
        val action: (ProjectStore) -> Unit = { it.delete("Jam") }
        action
    }, private = true)

    /**
     * The real disk without its flushes: no test here can see one, as a power cut is not simulated, and Windows takes
     * minutes for the tens of thousands of them. They stay in the list of operations, and can be stopped or fail.
     */
    private val unflushed: Disk = object : Disk by SystemDisk() {
        override fun sync(file: File) = Unit

        override fun syncFolder(folder: File) = Unit
    }

    private val usersSound = "the user's own sound, longer than any of ours"

    /** Guitar, used, and sax, unused; the user's file where sax was [missing] or in place of the one the app made. */
    private fun users(world: ProjectWorld, missing: Boolean): SaveOutcome.Saved {
        val sax = world.recording("sax")
        if (missing) {
            sax.file.delete()
        }
        val saved = world.save(
            world.store(unflushed),
            world.request("Jam", listOf(world.copy("guitar"), world.copy("sax", sax)), used = listOf(0)),
        )
        world.file("Jam", "sax.wav").writeText(usersSound)
        return saved
    }

    private fun replacingSax(world: ProjectWorld, first: SaveOutcome.Saved) = world.request(
        "Jam",
        listOf(world.keep(first.sounds[0]), world.write("sax", "edited")),
        isNew = false,
        used = listOf(0),
        revision = 2,
    )

    private fun replaceAndTidy(missing: Boolean) = Scenario({ world ->
        val request = replacingSax(world, users(world, missing))
        val action: (ProjectStore) -> Unit = { store ->
            store.save(request) {}
            store.tidy("Jam")
        }
        action
    }, theirs = "sax.wav")

    private fun undoOfTheirs(missing: Boolean) = Scenario({ world ->
        val first = users(world, missing)
        world.save(world.store(unflushed), replacingSax(world, first))
        saving(
            world.request(
                "Jam",
                first.sounds.map { world.keep(it) },
                isNew = false,
                used = listOf(0),
                revision = 3,
            ),
        )
    }, theirs = "sax.wav")

    private fun removeOfTheirs(missing: Boolean) = Scenario({ world ->
        users(world, missing)
        val action: (ProjectStore) -> Unit = { it.removeUnused("Jam") }
        action
    }, theirs = "sax.wav".takeIf { missing }, mayStay = "sax.wav".takeUnless { missing })

    private fun deleteOfTheirs(missing: Boolean) = Scenario({ world ->
        users(world, missing)
        val action: (ProjectStore) -> Unit = { it.delete("Jam") }
        action
    }, theirs = "sax.wav".takeIf { missing }, mayStay = "sax.wav".takeUnless { missing })

    private val rename = Scenario({ world ->
        jam(world)
        val action: (ProjectStore) -> Unit = { it.rename("Jam", "Blues") }
        action
    })
    private val intoAnEmptyFolder = Scenario({ world ->
        world.folder("jam").mkdirs()
        saving(world.request("Jam", listOf(world.copy("guitar"), world.copy("sax"))))
    })
    private val replaceWhileWorkWaits = Scenario(
        replace.prepare,
        waiting = ProjectDocument("w", 1, 0, emptyList(), emptyList(), project = "Jam"),
    )

    private val deleteAsSaved = Scenario({ world ->
        jam(world)
        val action: (ProjectStore) -> Unit = { it.delete("Jam") }
        action
    })

    private var worlds = 0

    private fun world() = ProjectWorld(temporary.newFolder("world${worlds++}"))

    /**
     * What opens: for each project, its document but the times, which differ from one world to the next, and the
     * leftovers; and what its sounds hold.
     */
    private fun view(world: ProjectWorld, private: Boolean): Map<String, String> {
        val store = world.store(unflushed, private)
        return store.list().associate { entry ->
            entry.name to when (val opened = store.open(entry.name)) {
                is OpenedProject.Read -> {
                    val document = opened.document.copy(
                        savedAtMs = 0,
                        leftovers = emptyList(),
                        sounds = opened.document.sounds.map { it.copy(made = it.made?.copy(modifiedMs = 0)) },
                    )
                    val sounds = opened.sounds.map { if (it.file.isFile) it.file.readText() else "missing" }
                    "$document $sounds"
                }
                else -> opened.javaClass.simpleName
            }
        }
    }

    /** After a recovery: nothing of the app is left that no project lists, and no leftover. */
    private fun checkClean(world: ProjectWorld, scenario: Scenario, at: String) {
        val private = scenario.private
        val theirs = scenario.theirs
        val mayStay = scenario.mayStay
        if (mayStay != null && world.file("Jam", mayStay).exists()) {
            assertEquals("$at: the user's sound", usersSound, world.file("Jam", mayStay).readText())
        }
        val users = setOf("mine.wav", "notes.txt", "takes") + listOfNotNull(world.otherCase, theirs, mayStay)
        if (theirs != null) {
            assertEquals("$at: the user's sound", usersSound, world.file("Jam", theirs).readText())
        }
        for (folder in world.projects.listFiles().orEmpty()) {
            val names = folder.list()!!.toSet() - users
            if (File(folder, "notes.txt").exists()) {
                val expected = if (world.otherCase == null) 4 else 5
                assertEquals("$at: the user's files", expected, world.usersFiles(folder.name).size)
                assertEquals("$at: the user's files", "my own sound", File(folder, "mine.wav").readText())
                assertEquals("$at: the user's files", "my own take", File(folder, "takes/one.wav").readText())
                world.otherCase?.let {
                    assertEquals("$at: the user's files", "my own other case", File(folder, it).readText())
                }
            }
            if (File(folder, project).isFile) {
                val read = ProjectText.read(File(folder, project).readBytes(), TextKind.Project)
                if (read is ReadText.Read) {
                    assertEquals("$at: leftovers", emptyList<OwnedFile>(), read.document.leftovers)
                    val listed = read.document.sounds.map { it.file }.toSet() + project - listOfNotNull(theirs, mayStay).toSet()
                    assertEquals("$at: files", listed, names)
                } else {
                    assertTrue("$at: a damaged project of the phone", private)
                }
            } else {
                assertEquals("$at: a folder without a project", emptySet<String>(), names)
            }
        }
    }

    private enum class When { Before, During, After }

    private fun FakeDisk.stop(moment: When, at: Int) {
        when (moment) {
            When.Before -> stopBefore = at
            When.During -> stopDuring = at
            When.After -> stopAfter = at
        }
    }

    /** True if the app was ended. */
    private fun ended(action: () -> Unit): Boolean =
        try {
            action()
            false
        } catch (e: Stopped) {
            true
        }

    private fun everyStop(scenario: Scenario) {
        val whole = world()
        val wholeDisk = FakeDisk(unflushed)
        val action = scenario.prepare(whole)
        val before = view(whole, scenario.private)
        action(whole.store(wholeDisk, scenario.private))
        val after = view(whole, scenario.private)
        val count = wholeDisk.operations.size
        assertTrue(count > 0)
        for (at in 0 until count) {
            for (moment in When.entries) {
                val name = "$moment ${wholeDisk.operations[at]} ($at)"
                // The operations of the recovery, and then each of them stopped.
                val recovery = recoverAfter(scenario, at, moment, null, 0, before, after, name)
                for (second in 0 until recovery) {
                    for (again in When.entries) {
                        recoverAfter(scenario, at, moment, again, second, before, after, "$name, recovery $again $second")
                    }
                }
            }
        }
    }

    private fun recoverAfter(
        scenario: Scenario,
        at: Int,
        moment: When,
        again: When?,
        second: Int,
        before: Map<String, String>,
        after: Map<String, String>,
        name: String,
    ): Int {
        val world = world()
        val action = scenario.prepare(world)
        val disk = FakeDisk(unflushed).apply { stop(moment, at) }
        assertTrue(name, ended { action(world.store(disk, scenario.private)) })
        if (again != null) {
            val stopping = FakeDisk(unflushed).apply { stop(again, second) }
            ended { world.store(stopping, scenario.private).recover(scenario.waiting) }
        }
        val recovery = FakeDisk(unflushed)
        world.store(recovery, scenario.private).recover(scenario.waiting)
        if (scenario.waiting != null) {
            // What the waiting work may need stays until it is answered.
            assertTrue("$name: a leftover of the waiting work", world.file("Jam", "guitar.wav").isFile)
            world.store(unflushed, scenario.private).recover(null)
        }
        val now = view(world, scenario.private)
        assertTrue("$name: neither before nor after: $now", now == before || now == after)
        checkClean(world, scenario, name)
        world.root.deleteRecursively()
        return recovery.operations.size
    }

    @Test
    fun aFirstSave() = everyStop(firstSave)

    @Test
    fun aLaterSaveWithANewSound() = everyStop(laterSave)

    @Test
    fun aReplace() = everyStop(replace)

    @Test
    fun aReplaceTurnedDown() = everyStop(replaceTurnedDown)

    @Test
    fun aSaveAs() = everyStop(saveAs)

    @Test
    fun anUndoThenASave() = everyStop(undoThenSave)

    @Test
    fun aTidy() = everyStop(tidy)

    @Test
    fun aDelete() = everyStop(delete)

    @Test
    fun aRemoveOfUnusedSounds() = everyStop(removeUnused)

    @Test
    fun aDeleteOfADamagedProjectOnThePhone() = everyStop(deleteDamaged)

    private fun everyFailure(scenario: Scenario) {
        val whole = world()
        val wholeDisk = FakeDisk(unflushed)
        val action = scenario.prepare(whole)
        val before = view(whole, scenario.private)
        action(whole.store(wholeDisk, scenario.private))
        val after = view(whole, scenario.private)
        for (at in wholeDisk.operations.indices) {
            val name = "failing ${wholeDisk.operations[at]} ($at)"
            val world = world()
            val again = scenario.prepare(world)
            again(world.store(FakeDisk(unflushed).apply { failAt = at }, scenario.private))
            val failed = view(world, scenario.private)
            assertTrue("$name: $failed", failed == before || failed == after)
            if (failed == before) {
                // Once there is space again, the same works.
                again(world.store(unflushed, scenario.private))
                assertEquals(name, after, view(world, scenario.private))
            }
            world.store(unflushed, scenario.private).recover(null)
            assertEquals(name, after, view(world, scenario.private))
            checkClean(world, scenario, name)
            world.root.deleteRecursively()
        }
    }

    @Test
    fun aReplaceAndTidyWithAUsersFileWhereASoundWasMissing() = everyStop(replaceAndTidy(true))

    @Test
    fun aReplaceAndTidyWithAUsersFileInPlaceOfASound() = everyStop(replaceAndTidy(false))

    @Test
    fun anUndoWithAUsersFileWhereASoundWasMissing() = everyStop(undoOfTheirs(true))

    @Test
    fun anUndoWithAUsersFileInPlaceOfASound() = everyStop(undoOfTheirs(false))

    @Test
    fun aRemoveOfUnusedWithAUsersFileWhereASoundWasMissing() = everyStop(removeOfTheirs(true))

    @Test
    fun aRemoveOfUnusedWithAUsersFileInPlaceOfASound() = everyStop(removeOfTheirs(false))

    @Test
    fun aDeleteWithAUsersFileWhereASoundWasMissing() = everyStop(deleteOfTheirs(true))

    @Test
    fun aDeleteWithAUsersFileInPlaceOfASound() = everyStop(deleteOfTheirs(false))

    @Test
    fun aRename() = everyStop(rename)

    @Test
    fun aFirstSaveIntoAnEmptyFolderOfAnotherCase() = everyStop(intoAnEmptyFolder)

    @Test
    fun aReplaceWhileWorkWaits() = everyStop(replaceWhileWorkWaits)

    @Test
    fun aFailureInARename() = everyFailure(rename)

    @Test
    fun aFailureInAFirstSaveIntoAnEmptyFolderOfAnotherCase() = everyFailure(intoAnEmptyFolder)

    @Test
    fun aDeleteBesideAnotherCase() = everyStop(deleteAsSaved)

    @Test
    fun aFailureInADeleteBesideAnotherCase() = everyFailure(deleteAsSaved)

    @Test
    fun aFailureInAFirstSave() = everyFailure(firstSave)

    @Test
    fun aFailureInALaterSave() = everyFailure(laterSave)

    @Test
    fun aFailureInAReplace() = everyFailure(replace)

    @Test
    fun aFailureInAReplaceTurnedDown() = everyFailure(replaceTurnedDown)

    @Test
    fun aFailureInASaveAs() = everyFailure(saveAs)

    @Test
    fun aFailureInAnUndoThenASave() = everyFailure(undoThenSave)

    @Test
    fun aFailureInATidy() = everyFailure(tidy)

    @Test
    fun aFailureInADelete() = everyFailure(delete)

    @Test
    fun aFailureInARemoveOfUnusedSounds() = everyFailure(removeUnused)

    @Test
    fun aFailureInADeleteOfADamagedProject() = everyFailure(deleteDamaged)

    @Test
    fun aFailedSaveIsUndoneAtOnce() {
        for (scenario in listOf(firstSave, laterSave, replace)) {
            val whole = world()
            val disk = FakeDisk(unflushed)
            scenario.prepare(whole)(whole.store(disk))
            val replaced = disk.operations.indexOfFirst { it.endsWith(" project.muffledduck") }
            for (at in 0..replaced) {
                val world = world()
                val action = scenario.prepare(world)
                val before = world.snapshot(world.projects)
                action(world.store(FakeDisk(unflushed).apply { failAt = at }))
                assertEquals("failing ${disk.operations[at]}", before, world.snapshot(world.projects))
                world.root.deleteRecursively()
            }
        }
    }
}

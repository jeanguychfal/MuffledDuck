package com.muffledduck.app.pc

import com.muffledduck.app.projects.ProjectText
import com.muffledduck.app.projects.ReadText
import com.muffledduck.app.projects.SystemDisk
import com.muffledduck.app.projects.TextKind
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities
import kotlin.system.exitProcess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val SAMPLE_RATE = 48_000
private const val TWO_MINUTES_OF_FRAMES = 2 * 60 * SAMPLE_RATE

/** The status of a child that ends itself without a word, as a killed process does. */
private const val ENDED_AT_ONCE = 3

private fun projectFile(recordings: File, name: String) = File(recordings, "Projects/$name/project.muffledduck")

private fun safetyFile(data: File) = File(data, "unsaved.muffledduck")

/** The levels of the tracks of the safety copy, or null if there is none. */
private fun levelsOfSafetyCopy(data: File): List<Int>? {
    val bytes = runCatching { safetyFile(data).readBytes() }.getOrNull() ?: return null
    val read = ProjectText.read(bytes, TextKind.Unsaved) as? ReadText.Read ?: return null
    return read.document.tracks.map { it.levelDb }
}

/** The app as PcApp wires it, driven from a thread that is not Swing's. */
private class Running(val data: File, val recordings: File) {
    val app = PcApp(PcOptions(), PcDirectories(data, recordings), LogFile(data))
    val controllers = app.context.controllers
    val record = controllers.record
    val tracks get() = controllers.tracks

    fun <T> onMain(work: () -> T): T {
        var result: T? = null
        SwingUtilities.invokeAndWait { result = work() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    /** Milliseconds it took. */
    fun waitFor(what: String, limitMs: Long = 30_000, condition: () -> Boolean): Long {
        val begin = System.nanoTime()
        while (!onMain(condition)) {
            check(System.nanoTime() - begin < limitMs * 1_000_000) {
                "not within $limitMs ms: $what (${tracks.state.value}, ${controllers.projects.state.value})"
            }
            Thread.sleep(5)
        }
        return (System.nanoTime() - begin) / 1_000_000
    }

    fun start(): Running {
        onMain { controllers.start() }
        waitFor("the lists") { record.recordings.value != null && controllers.projects.state.value.projects != null }
        return this
    }

    /** The first recording as a tap on it, and the others added. */
    fun openTracks(names: List<String>) {
        onMain { controllers.edit(record.recordings.value!!.single { it.name == names.first() }) }
        waitFor("the track") { tracks.state.value.tracks.size == 1 }
        if (names.size > 1) {
            onMain {
                tracks.openPicker()
                names.drop(1).forEach { name -> tracks.toggle(record.recordings.value!!.single { it.name == name }) }
                tracks.addPicked()
            }
            waitFor("the tracks") { tracks.state.value.tracks.size == names.size && !tracks.state.value.busy }
        }
    }

    /** As Save, the name [name] and Save. Milliseconds from the last tap to the line "Saved in". */
    fun saveAsProject(name: String): Long {
        onMain { tracks.save() }
        waitFor("the dialog of the name") { tracks.state.value.naming != null }
        onMain { tracks.saveNamed(name) }
        return waitFor("saved", limitMs = 60_000) { !tracks.state.value.saving && tracks.state.value.savedAs == name }
    }

    fun setLevel(levelDb: Int) = onMain { tracks.setLevel(tracks.state.value.tracks[0].id, levelDb) }

    fun openProject(name: String): Long {
        onMain { tracks.openProject(name) }
        return waitFor("$name opened", limitMs = 60_000) { tracks.state.value.project == name }
    }

    fun levels(): List<Int> = tracks.state.value.tracks.map { it.levelDb }
}

/**
 * The app in a process of its own, which ends as the app does or as a killed one: the arguments are what to do, the
 * data folder, the folder of recordings and the recordings to open.
 */
internal object ProjectsChild {
    @JvmStatic
    fun main(args: Array<String>) {
        val (how, data, recordings) = args.toList()
        val names = args.drop(3)
        val running = Running(File(data), File(recordings)).start()
        running.openTracks(names)
        running.saveAsProject("Jam")
        when (how) {
            // Ended by the system, after the time that the safety copy is allowed.
            "change, killed" -> {
                running.setLevel(-6)
                val ms = running.waitFor("the safety copy", limitMs = 2_000) {
                    levelsOfSafetyCopy(File(data))?.first() == -6
                }
                println("safety copy written $ms ms after the change")
                System.out.flush()
                Runtime.getRuntime().halt(ENDED_AT_ONCE)
            }
            // The window is closed in the same turn as the change: before the second of the copy.
            "change, closed" -> SwingUtilities.invokeLater {
                running.tracks.setLevel(running.tracks.state.value.tracks[0].id, -6)
                running.app.close()
            }
            "change, export, closed" -> SwingUtilities.invokeLater {
                running.tracks.setLevel(running.tracks.state.value.tracks[0].id, -6)
                running.tracks.export("Mix", only = false)
                running.app.close()
            }
            // Save this sound writes a sound of 2 minutes: the window is closed while it does.
            "save, closed" -> SwingUtilities.invokeLater {
                running.tracks.setLevel(running.tracks.state.value.tracks[0].id, -6)
                running.tracks.select(com.muffledduck.app.model.FrameRange(0, SAMPLE_RATE.toLong()))
                running.tracks.apply(com.muffledduck.app.model.EditKind.FadeIn)
                waitForTheEditThen(running) {
                    running.tracks.saveSound(replace = true, copyName = "")
                    check(running.tracks.state.value.saving)
                    running.app.close()
                }
            }
            "save, killed" -> {
                running.setLevel(-6)
                running.onMain {
                    running.tracks.select(com.muffledduck.app.model.FrameRange(0, SAMPLE_RATE.toLong()))
                    running.tracks.apply(com.muffledduck.app.model.EditKind.FadeIn)
                }
                running.waitFor("the edit") { running.tracks.state.value.current?.edits?.size == 1 }
                // The work is on the disk before the save begins: what is tested is the end during the save.
                check(running.controllers.awaitSafetyCopy(5_000))
                running.onMain { running.tracks.saveSound(replace = true, copyName = "") }
                val folder = projectFile(File(recordings), "Jam").parentFile
                while (folder.listFiles().orEmpty().none { it.name.endsWith(".saving") && it.length() > 100_000 }) {
                    check(running.tracks.state.value.saving) { "the save ended before it was seen" }
                    Thread.onSpinWait()
                }
                Runtime.getRuntime().halt(ENDED_AT_ONCE)
            }
        }
        Thread.sleep(60_000)
        exitProcess(1)
    }

    /** On Swing's thread: an edit is worked out on the audio-control thread first. */
    private fun waitForTheEditThen(running: Running, then: () -> Unit) {
        if (running.tracks.state.value.current?.edits?.size == 1 && !running.tracks.state.value.busy) {
            then()
        } else {
            SwingUtilities.invokeLater { waitForTheEditThen(running, then) }
        }
    }
}

/** Projects through the whole PC app: its folders, its closing and what a next start finds (ADR 0015, "Tests"). */
class PcProjectsTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val data by lazy { temporary.newFolder("data") }
    private val recordings by lazy { temporary.newFolder("recordings") }

    private val windows = System.getProperty("os.name").startsWith("Windows")

    /** A mono 24-bit recording of a square wave. */
    private fun recording(name: String, frames: Int, folder: File = recordings) {
        val dataSize = frames * 3
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVE".toByteArray())
        header.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(SAMPLE_RATE)
        header.putInt(SAMPLE_RATE * 3).putShort(3).putShort(24)
        header.put("data".toByteArray()).putInt(dataSize)
        val samples = ByteArray(dataSize)
        for (i in 0 until frames) {
            samples[3 * i + 2] = if (i / 120 % 2 == 0) 0x10 else 0xf0.toByte()
        }
        RandomAccessFile(File(folder, "$name.wav"), "rw").use {
            it.write(header.array())
            it.write(samples)
        }
    }

    /** Runs [ProjectsChild] to its end. What it printed. */
    private fun child(how: String, expectedStatus: Int, vararg names: String): String {
        val output = File(temporary.root, "child.txt")
        val child = ProcessBuilder(
            listOf(
                File(System.getProperty("java.home"), "bin/java").path,
                "-Dmd.native.dir=" + System.getProperty("md.native.dir"),
                "-cp",
                System.getProperty("java.class.path"),
                ProjectsChild::class.java.name,
                how,
                data.path,
                recordings.path,
            ) + names,
        ).redirectErrorStream(true).redirectOutput(output).start()
        try {
            assertTrue("the app did not end: ${output.readText()}", child.waitFor(90, TimeUnit.SECONDS))
        } finally {
            child.destroyForcibly()
        }
        val said = output.readText()
        assertEquals(said, expectedStatus, child.exitValue())
        return said
    }

    private fun log(): String = File(data, "muffledduck.log").readText()

    /** The next start offers the work of "Jam", and Continue gives it back with [levels]. */
    private fun continued(levels: List<Int>): Running {
        val next = Running(data, recordings).start()
        val waiting = next.controllers.projects.state.value.waiting
        assertNotNull("nothing offered", waiting)
        assertEquals("Jam", waiting!!.name)
        next.onMain { next.tracks.continueWork() }
        next.waitFor("the work back") { next.tracks.state.value.tracks.size == levels.size }
        assertEquals(levels, next.levels())
        assertEquals("Jam", next.tracks.state.value.project)
        assertTrue("changes not saved", next.tracks.state.value.unsaved)
        return next
    }

    @Test
    fun anExistingInstallationKeepsItsRecordingsAndHasNoProject() {
        recording("old take", SAMPLE_RATE)
        recording("other", SAMPLE_RATE)
        File(data, "settings.properties").writeText("theme=Light\n")
        val before = recordings.listFiles()!!.associate { it.name to it.readBytes() }

        val running = Running(data, recordings).start()

        assertEquals(emptyList<Any>(), running.controllers.projects.state.value.projects)
        assertNull(running.controllers.projects.state.value.waiting)
        assertNotNull("Show in folder", running.controllers.projects.showFolder)
        assertEquals(listOf("old take", "other"), running.record.recordings.value!!.map { it.name }.sorted())
        assertEquals(before.keys, recordings.list()!!.toSet())
        assertTrue("no safety copy", !safetyFile(data).exists())
        before.forEach { (name, bytes) -> assertArrayEquals(bytes, File(recordings, name).readBytes()) }
        assertTrue("the settings", File(data, "settings.properties").readText().contains("theme=Light"))
    }

    @Test
    fun aProjectIsAFolderInTheRecordingsFolderAndOpensAtTheNextStart() {
        val music = File(temporary.newFolder("Musique été"), "MuffledDuck").apply { mkdirs() }
        recording("guitare", SAMPLE_RATE, music)
        recording("sax", SAMPLE_RATE, music)
        val first = Running(data, music).start()
        first.openTracks(listOf("guitare", "sax"))
        first.saveAsProject("Été")

        assertTrue(projectFile(music, "Été").isFile)
        assertEquals(
            listOf("guitare.wav", "project.muffledduck", "sax.wav"),
            projectFile(music, "Été").parentFile.list()!!.sorted(),
        )
        first.waitFor("the list") { first.controllers.projects.state.value.projects?.size == 1 }

        val next = Running(data, music).start()
        assertEquals(listOf("Été"), next.controllers.projects.state.value.projects!!.map { it.name })
        assertNull("nothing was left to lose", next.controllers.projects.state.value.waiting)
        next.openProject("Été")
        assertEquals(2, next.tracks.state.value.tracks.size)
    }

    @Test
    fun killedAfterAChangeTheNextStartGivesTheWorkBack() {
        recording("guitar", SAMPLE_RATE)
        recording("sax", SAMPLE_RATE)

        println(child("change, killed", ENDED_AT_ONCE, "guitar", "sax").trim().lines().last())

        continued(listOf(-6, 0))
    }

    @Test
    fun closedRightAfterAChangeTheNextStartGivesTheWorkBack() {
        recording("guitar", SAMPLE_RATE)

        child("change, closed", 0, "guitar")

        assertTrue(log(), "gave up" !in log())
        continued(listOf(-6))
    }

    @Test
    fun closedDuringAnExportTheChangeBeforeItIsKept() {
        recording("guitar", TWO_MINUTES_OF_FRAMES)

        child("change, export, closed", 0, "guitar")

        assertEquals(44 + TWO_MINUTES_OF_FRAMES * 3L, File(recordings, "Mix.wav").length())
        continued(listOf(-6))
    }

    @Test
    fun closedDuringASaveTheSaveEndsFirst() {
        recording("guitar", TWO_MINUTES_OF_FRAMES)

        child("save, closed", 0, "guitar")

        assertTrue(log(), "gave up" !in log())
        val next = Running(data, recordings).start()
        assertNull("saved: nothing to offer", next.controllers.projects.state.value.waiting)
        next.openProject("Jam")
        assertEquals(listOf(-6), next.levels())
        assertTrue("the sound has the fade", next.tracks.state.value.tracks[0].edits.isEmpty())
        assertEquals(1, projectFile(recordings, "Jam").parentFile.list()!!.count { it.endsWith(".wav") })
    }

    @Test
    fun killedDuringASaveTheLastSaveOpensAndTheWorkIsOffered() {
        recording("guitar", TWO_MINUTES_OF_FRAMES)

        child("save, killed", ENDED_AT_ONCE, "guitar")

        val next = continued(listOf(-6))
        assertEquals("the edit is still to be saved", 1, next.tracks.state.value.tracks[0].edits.size)
        assertEquals(
            listOf("guitar.wav", "project.muffledduck"),
            projectFile(recordings, "Jam").parentFile.list()!!.sorted(),
        )
    }

    @Test
    fun showInFolderOpensTheFolderOfTheProjectOrSaysSoInTheLog() {
        val opened = mutableListOf<File>()
        val lines = mutableListOf<String>()
        var works = true
        val show = projectFolderOpener(
            { folder -> opened.add(folder) && works }, CoroutineScope(Dispatchers.Unconfined), lines::add,
            Dispatchers.Unconfined,
        )
        val folder = File(recordings, "Projects/Private name")

        show(folder)
        assertEquals(listOf(folder), opened)
        assertEquals(emptyList<String>(), lines)

        works = false
        show(folder)
        assertEquals(listOf("show in folder: nothing opened, folder there: false"), lines)
    }

    // Another program, an antivirus or OneDrive, holds a file (AC16 on Windows).

    @Test
    fun aFileThatIsHeldForAMomentIsReplacedAllTheSame() {
        val source = File(data, "new").apply { writeText("new") }
        val target = File(data, "held").apply { writeText("old") }
        val held = FileInputStream(target)
        // Let go at the first pause: Windows refuses the first try, the second works.
        SystemDisk(windows, SystemDisk::atomicMove) { held.close() }.replace(source, target)
        held.close()
        assertEquals("new", target.readText())
    }

    @Test
    fun aSaveOverAProjectFileThatStaysHeldChangesNothing() {
        recording("guitar", SAMPLE_RATE)
        val running = Running(data, recordings).start()
        running.openTracks(listOf("guitar"))
        running.saveAsProject("Jam")
        val file = projectFile(recordings, "Jam")
        val before = file.readBytes()
        running.setLevel(-6)

        FileInputStream(file).use {
            running.onMain { running.tracks.save() }
            running.waitFor("the save over") { !running.tracks.state.value.saving }
        }

        // Only Windows refuses.
        if (windows) {
            assertArrayEquals(before, file.readBytes())
            assertNotNull(running.tracks.state.value.problem)
            running.onMain { running.tracks.save() }
            running.waitFor("saved at the next try") { running.tracks.state.value.savedAs == "Jam" }
        }
        assertEquals("Jam", running.tracks.state.value.savedAs)
        assertTrue(String(file.readBytes()).contains("level=-6"))
    }

    @Test
    fun aProjectWithAnOpenFileIsRenamedOnceItIsLetGo() {
        recording("guitar", SAMPLE_RATE)
        val running = Running(data, recordings).start()
        running.openTracks(listOf("guitar"))
        running.saveAsProject("Jam")
        running.onMain { running.tracks.leave() }
        val projects = running.controllers.projects
        running.waitFor("the list") { projects.state.value.projects?.size == 1 && !projects.state.value.changing }

        FileInputStream(File(recordings, "Projects/Jam/guitar.wav")).use {
            running.onMain { projects.rename(projects.state.value.projects!!.single(), "Blues") }
            running.waitFor("the rename over") { !projects.state.value.changing }
        }

        // Windows does not rename a folder with an open file: nothing is half done.
        if (windows) {
            assertEquals(listOf("Jam"), projects.state.value.projects!!.map { it.name })
            assertNotNull(projects.state.value.problem)
            running.onMain { projects.rename(projects.state.value.projects!!.single(), "Blues") }
            running.waitFor("renamed") { !projects.state.value.changing }
        }
        assertEquals(listOf("Blues"), projects.state.value.projects!!.map { it.name })
    }

    /** Printed for the dev log: the times of this computer, CI's Windows among them. */
    @Test
    fun eightTracksOfTwoMinutesAreSavedOpenedAndFollowedByTheSafetyCopy() {
        val names = (1..8).map { "sound $it" }
        names.forEach { recording(it, TWO_MINUTES_OF_FRAMES) }
        val first = Running(data, recordings).start()
        first.openTracks(names)
        val saveMs = first.saveAsProject("Jam")

        val next = Running(data, recordings).start()
        val openMs = next.openProject("Jam")
        next.setLevel(-6)
        val copyMs = next.waitFor("the safety copy", limitMs = 5_000) { levelsOfSafetyCopy(data)?.first() == -6 }
        next.setLevel(-7)
        val flushBegin = System.nanoTime()
        assertTrue(next.controllers.awaitSafetyCopy(5_000))
        val flushMs = (System.nanoTime() - flushBegin) / 1_000_000
        assertEquals(-7, levelsOfSafetyCopy(data)!!.first())

        println(
            "projects, 8 tracks of 2 minutes: first save $saveMs ms, open $openMs ms, " +
                "safety copy $copyMs ms after a change, $flushMs ms when asked for at once",
        )
    }
}

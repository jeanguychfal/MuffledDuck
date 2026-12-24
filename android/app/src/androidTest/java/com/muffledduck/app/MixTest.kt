package com.muffledduck.app

import android.Manifest
import android.content.pm.ActivityInfo
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.UiDevice
import com.muffledduck.app.record.TakePhase
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val RATE = 48_000

/**
 * The mix through the whole app, on a device: the real library, files, player and microphone. The sounds are files
 * written by the test.
 */
@RunWith(AndroidJUnit4::class)
class MixTest {
    @get:Rule
    val permission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    @get:Rule
    val compose = deviceComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app: MuffledDuckApplication = ApplicationProvider.getApplicationContext()
    private val audio get() = app.toolContext.audio
    private val record get() = app.toolContext.record
    private val mixer get() = record.mixer
    private val device: UiDevice = UiDevice.getInstance(instrumentation)
    private val folder = File(app.filesDir, "recordings")

    /** What is heard. */
    private val preview = File(app.cacheDir, "mix.wav")

    /** What was in the folder before the test: the app is one for all the tests, and so are its files. */
    private var filesBefore = emptySet<String>()

    private fun onMain(work: () -> Unit) = instrumentation.runOnMainSync(work)

    private fun files(): Set<String> = folder.list().orEmpty().toSet()

    private fun newFiles(): Set<String> = files() - filesBefore

    @Before
    fun setUp() {
        onMain { record.dismissNotice() }
        emptyTheMix()
        folder.mkdirs()
        filesBefore = files()
    }

    @After
    fun tearDown() {
        onMain { record.stop() }
        poll("the take is over") { record.state.value.phase == TakePhase.Idle }
        emptyTheMix()
        onMain {
            record.recordings.value.orEmpty().filter { it.file.name !in filesBefore }.forEach { record.delete(it) }
            record.dismissNotice()
        }
        poll("the added recordings deleted") { newFiles().none { it.endsWith(".wav") } }
    }

    /** The mix lasts as long as the app, which is one for all the tests. */
    private fun emptyTheMix() {
        poll("the mix at rest") { !mixer.state.value.saving && !mixer.state.value.adding }
        onMain {
            mixer.state.value.sounds.forEach { mixer.remove(it.id) }
            // From the list of an empty mix to the first screen.
            mixer.back()
        }
    }

    /** Without waiting for Compose: while the mix plays, the line moves and a slow emulator is never idle. */
    private fun poll(what: String, timeoutMs: Long = 20_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) {
                "timed out waiting for: $what (mix ${mixer.state.value} at ${mixer.positionMs.value}, " +
                    "take ${record.state.value}, playback ${record.playback.state.value}, " +
                    "audio ${audio.status.value}, files ${newFiles()}, in front ${device.currentPackageName})"
            }
            compose.drawFrame()
            Thread.sleep(50)
        }
    }

    /** As [poll], with the screen at rest before each look. */
    private fun waitUntil(what: String, condition: () -> Boolean) {
        poll(what) {
            compose.settle()
            condition()
        }
    }

    /** False too while the screen is being recreated. */
    private fun exists(tag: String): Boolean =
        compose.onAllNodesWithTag(tag).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()

    private fun tap(tag: String, what: String, done: () -> Boolean) {
        compose.tapOn(tag)
        waitUntil("$what, after a tap on $tag", done)
    }

    /** A mono 24-bit recording of a square wave of about 200 Hz, or of silence, with the header of the library. */
    private fun recording(name: String, frames: Int, level: Int) {
        val dataSize = frames * 3
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVE".toByteArray())
        header.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(RATE)
        header.putInt(RATE * 3).putShort(3).putShort(24)
        header.put("data".toByteArray()).putInt(dataSize)
        RandomAccessFile(File(folder, "$name.wav"), "rw").use {
            it.write(header.array())
            if (level == 0) {
                it.setLength(44L + dataSize)
            } else {
                val samples = ByteArray(dataSize)
                for (i in 0 until frames) {
                    val value = if (i / 120 % 2 == 0) level else -level
                    samples[3 * i] = value.toByte()
                    samples[3 * i + 1] = (value shr 8).toByte()
                    samples[3 * i + 2] = (value shr 16).toByte()
                }
                it.write(samples)
            }
        }
    }

    private fun openEditTab(): ActivityScenario<MainActivity> {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        waitUntil("the window in front") {
            var focused = false
            scenario.onActivity { focused = it.hasWindowFocus() }
            focused
        }
        // The list is read again, with the files of the test, as at the start of the app.
        onMain { record.start() }
        waitUntil("the files in the list") {
            val names = record.recordings.value.orEmpty().map { it.file.name }
            (files() - filesBefore).all { it in names }
        }
        tap("nav_edit", "the Edit tab") { exists("edit_home") }
        return scenario
    }

    private fun add(name: String) {
        val sounds = mixer.state.value.sounds.size
        waitUntil("$name to tap") { exists("mix_add_$name") }
        tap("mix_add_$name", "the mix with $name") { mixer.state.value.sounds.size == sounds + 1 && exists("mix") }
    }

    private fun rotate(scenario: ActivityScenario<MainActivity>, orientation: Int, layout: String) {
        scenario.onActivity { it.requestedOrientation = orientation }
        waitUntil("$layout with the mix") { exists(layout) && exists("mix") }
    }

    @Test
    fun aMixIsMadeHeardAndSavedAndStaysAcrossARotationTheTabsAndATake() {
        recording("mix low", 3 * RATE, 1_000_000)
        recording("mix high", RATE, 2_000_000)
        val sources = listOf("mix low", "mix high").map { File(folder, "$it.wav") }
        val originals = sources.map { it.readBytes() }
        filesBefore = files() - sources.map { it.name }.toSet()

        openEditTab().use { scenario ->
            tap("mix_sounds", "the list to choose from") { exists("mix_choose") }
            add("mix low")
            tap("mix_add", "the list again") { exists("mix_choose") }
            add("mix high")
            tap("mix_later", "a start 0.01 s later") { mixer.state.value.sounds[1].startCs == 1L }
            onMain { mixer.setLevel(mixer.state.value.sounds[1].id, -6) }

            val made = mixer.state.value
            rotate(scenario, ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, "layout_landscape")
            assertEquals(made, mixer.state.value)
            rotate(scenario, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, "layout_portrait")
            tap("nav_record", "the Record tab") { exists("tool_record") }
            tap("nav_edit", "the mix in its tab") { exists("mix") }
            assertEquals(made, mixer.state.value)

            // What happens while it plays is collected, as it may be over when Compose lets the test go on.
            val positions = Collections.synchronizedSet(mutableSetOf<Long>())
            val watching = CoroutineScope(Dispatchers.Unconfined)
            watching.launch { mixer.positionMs.collect { positions.add(it) } }
            compose.tapOn("play_Mix")
            poll("the mix heard to its end") { positions.any { it > 0 } && !mixer.state.value.playing }
            watching.cancel()
            assertNull(mixer.state.value.problem)
            assertEquals(0L, mixer.positionMs.value)
            assertTrue("the line did not follow: $positions", positions.size > 3)
            val heard = preview.readBytes()

            tap("mix_save", "the new recording") { mixer.state.value.savedAs != null }
            val saved = record.recordings.value!!.first()
            assertEquals(mixer.state.value.savedAs, saved.name)
            assertArrayEquals("what was heard is what is saved", heard, saved.file.readBytes())
            sources.zip(originals).forEach { (file, bytes) -> assertArrayEquals(bytes, file.readBytes()) }

            onMain { mixer.seekTo(1000) }
            val before = mixer.state.value
            onMain { record.record() }
            poll("1 s of the take") {
                record.state.value.phase == TakePhase.Recording && record.state.value.elapsedSeconds >= 1
            }
            waitUntil("the strip of the take") { exists("record_strip") }
            compose.onNodeWithTag("mix_info").assertTextEquals("Stop recording to edit.")
            assertEquals(before.copy(blocked = true), mixer.state.value)
            tap("record_strip_stop", "the take saved") { record.state.value.phase == TakePhase.Idle }

            assertEquals(before, mixer.state.value)
            assertEquals(1000L, mixer.positionMs.value)
            assertEquals("the mix and the take: ${newFiles()}", 4, newFiles().size)
        }
    }

    @Test
    fun leavingTheAppPausesTheMixAndRecordDuringASaveGivesBoth() {
        recording("mix long", 120 * RATE, 0)
        filesBefore = files() - "mix long.wav"

        openEditTab().use {
            tap("mix_sounds", "the list to choose from") { exists("mix_choose") }
            add("mix long")

            onMain { mixer.play() }
            poll("the mix playing", timeoutMs = 60_000) { mixer.state.value.playing && mixer.positionMs.value > 500 }
            device.pressHome()
            poll("the pause") { device.currentPackageName != app.packageName && !mixer.state.value.playing }
            val position = mixer.positionMs.value

            device.executeShellCommand(
                "am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n ${app.packageName}/.MainActivity",
            )
            waitUntil("the mix in front again") { device.currentPackageName == app.packageName && exists("mix") }
            compose.letRun(1000)
            assertFalse("playing again by itself", mixer.state.value.playing)
            assertEquals(position, mixer.positionMs.value)

            onMain {
                mixer.setLevel(mixer.state.value.sounds[0].id, -3)
                mixer.save()
                record.record()
            }
            poll("the mix saved and 1 s of the take", timeoutMs = 60_000) {
                !mixer.state.value.saving && record.state.value.elapsedSeconds >= 1
            }
            assertNull(mixer.state.value.problem)
            val savedAs = mixer.state.value.savedAs!!
            tap("record_strip_stop", "the take saved") { record.state.value.phase == TakePhase.Idle }

            assertEquals("the sound, the mix and the take: ${newFiles()}", 3, newFiles().size)
            assertTrue(newFiles().toString(), newFiles().all { it.endsWith(".wav") })
            assertEquals(44 + 120L * RATE * 3, File(folder, "$savedAs.wav").length())
        }
    }
}

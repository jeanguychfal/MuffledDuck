package com.muffledduck.app

import android.Manifest
import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.view.WindowManager
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.UiDevice
import com.muffledduck.app.edit.ImportPhase
import com.muffledduck.app.edit.ImportProblem
import com.muffledduck.app.edit.ImportState
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.tracks.Answer
import com.muffledduck.app.tracks.Track
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.log2
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val CLOUD = "content://com.muffledduck.app.test.cloud"

/**
 * The import through the whole app, on a device: the real launcher, resolver, library and window. The system's picker
 * is answered in its place (but for the test that closes it), with a file of [CloudProvider], another app.
 */
@RunWith(AndroidJUnit4::class)
class ImportTest {
    @get:Rule
    val permission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    @get:Rule
    val compose = deviceComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app: MuffledDuckApplication = ApplicationProvider.getApplicationContext()
    private val controllers get() = app.toolContext.controllers
    private val record get() = app.toolContext.record
    private val tracks get() = controllers.tracks

    /** The track of the window; null: no window. */
    private fun track(): Track? = tracks.state.value.current
    private val importer get() = controllers.importer
    private val device: UiDevice = UiDevice.getInstance(instrumentation)
    private val folder = File(app.filesDir, "recordings")
    private val copies = File(app.cacheDir, "import")

    /** What the next opening of the picker answers. */
    private var chosen: Uri? = null
    private var asked: Intent? = null
    private val picker = object : Instrumentation.ActivityMonitor() {
        override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
            if (intent.action != Intent.ACTION_OPEN_DOCUMENT) {
                return null
            }
            asked = intent
            return Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(chosen))
        }
    }

    /** What was in the folder before the test: the app is one for all the tests, and so are its files. */
    private var filesBefore = emptySet<String>()

    private fun onMain(work: () -> Unit) = instrumentation.runOnMainSync(work)

    private fun files(): Set<String> = folder.list().orEmpty().toSet()

    private fun added(): Set<String> = files() - filesBefore

    private fun cloud(method: String) {
        app.contentResolver.call(Uri.parse(CLOUD), method, null, null)
    }

    @Before
    fun setUp() {
        folder.mkdirs()
        filesBefore = files()
        instrumentation.addMonitor(picker)
    }

    @After
    fun tearDown() {
        instrumentation.removeMonitor(picker)
        onMain {
            importer.cancel()
            tracks.leave()
            tracks.answer(Answer.Close)
            importer.clearMessage()
        }
        onMain {
            record.recordings.value.orEmpty().filter { it.file.name !in filesBefore }.forEach { record.delete(it) }
        }
        poll("the added recordings deleted") { added().none { it.endsWith(".wav") } }
    }

    private fun poll(what: String, timeoutMs: Long = 20_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) {
                "timed out waiting for: $what (import ${importer.state.value}, window ${tracks.state.value}, " +
                    "files ${added()}, copies ${copies.list()?.toList()}, in front ${device.currentPackageName})"
            }
            compose.drawFrame()
            Thread.sleep(50)
        }
    }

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

    private fun openEditTab(): ActivityScenario<MainActivity> {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        waitUntil("the window in front") {
            var focused = false
            scenario.onActivity { focused = it.hasWindowFocus() }
            focused
        }
        tap("nav_edit", "the Edit tab") { exists("edit_home") }
        waitUntil("the list") { record.recordings.value != null }
        return scenario
    }

    /** Taps Browse; the picker answers with [sound], which behaves as [behaviour] says. */
    private fun choose(behaviour: String, sound: String = "long.flac") {
        chosen = Uri.parse("$CLOUD/$behaviour/$sound")
        // The message of an earlier import would pass for this one's.
        onMain { importer.clearMessage() }
        compose.tapOn("import_button")
        poll("the answer of the picker") { importer.state.value != ImportState() || track() != null }
    }

    private fun waitForTheWindow(name: String) {
        waitUntil("the window on $name") { track()?.recording?.name == name && exists("waveform") }
        assertEquals(ImportState(), importer.state.value)
    }

    private fun closeTheWindow() {
        tap("tracks_back", "the first screen") { exists("edit_home") }
    }

    private fun screenStaysOn(scenario: ActivityScenario<MainActivity>): Boolean {
        var on = false
        scenario.onActivity {
            on = it.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0
        }
        return on
    }

    /** Of the 440 Hz tone in a mono 24-bit WAV at 44.1 kHz that the app wrote, checked to be so. */
    private fun assertTone(file: File) {
        val bytes = file.readBytes()
        val header = ByteBuffer.wrap(bytes, 0, 44).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(listOf(1, 44_100, 24), listOf(header.getShort(22).toInt(), header.getInt(24), header.getShort(34).toInt()))
        val samples = IntArray(header.getInt(40) / 3) { i ->
            val at = 44 + 3 * i
            (bytes[at].toInt() and 0xff) or ((bytes[at + 1].toInt() and 0xff) shl 8) or (bytes[at + 2].toInt() shl 16)
        }
        // 1 s within 0.1 s.
        assertTrue("${samples.size} frames", samples.size in 39_690..48_510)
        // Away from the ends, where an MP3 pads.
        val crossings = (samples.size / 5 until samples.size * 4 / 5).mapNotNull {
            if (samples[it - 1] < 0 && samples[it] >= 0) {
                it - 1 + samples[it - 1].toDouble() / (samples[it - 1] - samples[it])
            } else {
                null
            }
        }
        val hertz = (crossings.size - 1) * 44_100 / (crossings.last() - crossings.first())
        assertTrue("$hertz Hz", abs(1200 * log2(hertz / 440)) <= 1)
    }

    // AC14, AC16, AC24

    @Test
    fun anMp3AndAFlacOfAnotherAppAreImportedEditedAndExported() {
        openEditTab().use {
            for (ending in listOf("mp3", "flac")) {
                choose("slow", "tone.$ending")
                waitForTheWindow(if (ending == "mp3") "tone" else "tone (2)")
                // Every type of file: the picker hides nothing.
                assertEquals("*/*", asked!!.type)
                val copy = track()!!.recording
                assertTone(copy.file)
                assertEquals(copy.file, record.recordings.value!!.first().file)
                assertTrue(copies.list().orEmpty().isEmpty())

                val frames = track()!!.numFrames
                onMain { tracks.select(FrameRange(0, frames / 2)) }
                tap("tracks_trim", "the trim") { track()?.edits?.size == 1 }
                tap("tracks_more", "the menu of the window") { exists("more_export") }
                tap("more_export", "the export dialog") { exists("export_dialog") }
                tap("export_confirm", "the new recording") { tracks.state.value.exportedAs != null }
                closeTheWindow()
                assertEquals("${copy.name} edited", record.recordings.value!!.first().name)
                assertEquals(frames / 2, (record.recordings.value!!.first().file.length() - 44) / 3)
            }
            assertEquals(
                setOf("tone.wav", "tone edited.wav", "tone (2).wav", "tone (2) edited.wav"),
                added(),
            )
        }
    }

    // AC20, AC29

    @Test
    fun aSlowImportGoesOnAcrossARotationAndAnotherTabWithTheScreenOn() {
        cloud("close-gate")
        openEditTab().use { scenario ->
            choose("gate")
            waitUntil("the progress, without a value") { exists("import_progress") && importer.state.value.name == "long" }
            waitUntil("the screen kept on") { screenStaysOn(scenario) }

            scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            waitUntil("the import in landscape") { exists("layout_landscape") && exists("import_progress") }
            tap("nav_record", "the Record tab") { exists("tool_record") }
            assertEquals(ImportPhase.Importing, importer.state.value.phase)

            cloud("release")
            poll("the import over") { track() != null }

            compose.settle()
            assertTrue("the user was taken to another tab", exists("tool_record"))
            tap("nav_edit", "the window in its tab") { exists("waveform") }
            assertEquals("long", track()?.recording?.name)
            waitUntil("the screen free to time out") { !screenStaysOn(scenario) }
            scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
        }
    }

    // AC19

    @Test
    fun cancelAnswersAtOnceWhetherTheOtherAppAnswersOrNot() {
        openEditTab().use {
            for (behaviour in listOf("hang", "silent")) {
                choose(behaviour)
                waitUntil("Cancel") { exists("import_cancel") }
                if (behaviour == "hang") {
                    poll("a part of the copy") { copies.listFiles().orEmpty().any { it.length() > 0 } }
                }

                val tapped = System.currentTimeMillis()
                tap("import_cancel", "the first screen") { exists("import_button") }

                assertTrue(System.currentTimeMillis() - tapped < 1000)
                assertEquals(ImportState(), importer.state.value)
                // The read that waited for the other app has ended: its copy is gone.
                poll("no copy and no partial file") { copies.list().orEmpty().isEmpty() && added().isEmpty() }
            }
            // While the other app still says nothing to the last one.
            choose("slow", "tone.mp3")
            waitForTheWindow("tone")
            assertEquals(setOf("tone.wav"), added())
        }
    }

    // AC18

    @Test
    fun everyErrorOfTheOtherAppEndsInTheMessageAndTheAppGoesOn() {
        openEditTab().use {
            for (behaviour in listOf("refused", "gone", "crash", "no-file", "broken", "dies")) {
                choose(behaviour)
                waitUntil("the message for $behaviour") { exists("import_error") }

                assertEquals(behaviour, ImportState(problem = ImportProblem.NotASound), importer.state.value)
                assertEquals(behaviour, app.packageName, device.currentPackageName)
                poll("nothing left of $behaviour") { copies.list().orEmpty().isEmpty() && added().isEmpty() }
            }
            choose("slow", "tone.flac")
            waitForTheWindow("tone")
        }
    }

    // AC14

    @Test
    fun aFileWrittenByAnAppThatDetachedItsDescriptorIsImportedWhole() {
        openEditTab().use {
            choose("detached", "tone.flac")

            waitForTheWindow("tone")
            assertTone(track()!!.recording.file)
        }
    }

    @Test
    fun aNameThatCannotBeHadDoesNotStopTheImportNorTheDeathOfTheOtherAppTheApp() {
        openEditTab().use {
            choose("no-name", "tone.mp3")
            waitForTheWindow("Imported sound")
            closeTheWindow()

            choose("dies-on-name", "tone.flac")
            // The other app is started again to give the file, if the system does it in time.
            poll("the end of the import") {
                importer.state.value.problem == ImportProblem.NotASound || track() != null
            }
            compose.settle()
            assertEquals(app.packageName, device.currentPackageName)
        }
    }

    // AC24

    @Test
    fun theSystemsPickerOpensAndClosingItChangesNothing() {
        instrumentation.removeMonitor(picker)
        openEditTab().use {
            val before = record.recordings.value
            repeat(2) {
                compose.tapOn("import_button")
                poll("the system's picker") {
                    device.currentPackageName.let { front -> front != null && front != app.packageName }
                }
                // The first back may only close a panel of the picker.
                var tries = 0
                while (device.currentPackageName != app.packageName && tries < 5) {
                    device.pressBack()
                    device.waitForIdle()
                    tries++
                }
                waitUntil("the app again") { device.currentPackageName == app.packageName && exists("import_button") }
                assertEquals(ImportState(), importer.state.value)
                assertEquals(before, record.recordings.value)
                assertTrue(added().isEmpty())
            }
        }
    }
}

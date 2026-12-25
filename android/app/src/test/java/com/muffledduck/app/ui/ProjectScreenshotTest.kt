package com.muffledduck.app.ui

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.muffledduck.app.createRecordController
import com.muffledduck.app.edit.EditKind
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.fakes.FakeTrackEngine
import com.muffledduck.app.projects.OwnedFile
import com.muffledduck.app.projects.Place
import com.muffledduck.app.projects.ProjectDocument
import com.muffledduck.app.projects.ProjectText
import com.muffledduck.app.projects.SavedTrack
import com.muffledduck.app.projects.SoundRef
import com.muffledduck.app.projects.TextKind
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.settings.Settings
import com.muffledduck.app.settings.ThemeMode
import com.muffledduck.app.tracks.Edit
import com.muffledduck.app.tracks.SoundShape
import com.muffledduck.app.tracks.TICKS_PER_SECOND
import com.muffledduck.app.tracks.TrackEngine
import java.io.File
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val RATE = 48_000
private const val SAVED_AT = 1_798_000_000_000L

/** Bytes of 1 s of a mono sound at 48 kHz and 24 bits: the files take the room that real ones would. */
private const val BYTES_PER_SECOND = RATE * 3

/**
 * The screenshots of projects (006, AC29), with AC9: the phone at 360 × 640 and 640 × 360. The dialogs with a text
 * field are at 320 dp only, as those of the recordings: under Robolectric they never become idle on a wider screen.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class ProjectScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = TestApp(Settings(theme = ThemeMode.Dark))

    private val soundNames = listOf("guitar_E2", "sax solo", "drums", "voice")

    /** Like the fake, but with shapes that look like takes. */
    private val engine = object : TrackEngine by app.tracking {
        override fun read(file: File, edits: List<Edit>): SoundShape? = app.tracking.read(file, edits)?.let { shape ->
            val pace = 1.4f + soundNames.indexOf(file.nameWithoutExtension) * 0.7f
            val peaks = FloatArray(shape.peaks.size) { i ->
                val inNote = (i * 64f / RATE + 0.4f) % pace
                maxOf(0.006f, 0.6f * exp(-inNote * 1.8f) * (0.75f + 0.25f * abs(sin(i / 5f))))
            }
            SoundShape(shape.sampleRate, shape.recordedFrames, shape.numFrames, shape.minFrames, peaks)
        }
    }

    private val record: RecordController by lazy {
        createRecordController(
            app.audio, app.recorder, app.folder, app.calls, app.player, FakeRecordingSharer(),
            CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, postToMain = { it() },
            previewFile = app.preview, trackEngine = engine,
            importDispatcher = Dispatchers.Unconfined, pitchEngine = app.pitch,
            projectsFolder = app.projects, safetyFile = app.safety,
        )
    }

    /** A file of the fake recorder, which reads its length, of the size of [seconds] of sound. */
    private fun sound(file: File, seconds: Int) {
        file.parentFile.mkdirs()
        file.writeText("${seconds * 1000}".padStart(seconds * BYTES_PER_SECOND, '0'))
        file.setLastModified(SAVED_AT)
        app.tracking.formats[file] = FakeTrackEngine.Format(RATE, RATE.toLong() * seconds)
    }

    private fun track(sound: Int, seconds: Int, start: Long = 0, levelDb: Int = 0) = SavedTrack(
        sound, RATE, RATE.toLong() * seconds, 1400, emptyList(), start * TICKS_PER_SECOND, levelDb, muted = false,
    )

    /** A project of [sounds], by their names and seconds; the first [tracks] of them are tracks. */
    private fun project(name: String, age: Int, tracks: Int, vararg sounds: Pair<String, Int>): ProjectDocument {
        val folder = File(app.projects, name)
        val refs = sounds.map { (soundName, seconds) ->
            val file = File(folder, "$soundName.wav")
            sound(file, seconds)
            SoundRef(soundName, file.name, made = OwnedFile(file.name, file.length(), SAVED_AT))
        }
        val document = ProjectDocument(
            "work of $name", 1, SAVED_AT - age * 100_000L, refs,
            (0 until tracks).map { track(it, sounds[it].second, start = it * 4L) },
        )
        File(folder, "project.muffledduck").writeBytes(ProjectText.write(document, TextKind.Project))
        return document
    }

    private fun recordings() {
        listOf("sax solo" to 38, "guitar_E2" to 12).forEachIndexed { age, (name, seconds) ->
            val file = File(app.folder, "$name.wav")
            sound(file, seconds)
            file.setLastModified(1_700_000_000_000L - age * 100_000L)
        }
    }

    /** Four projects, and two recordings. "Jam" has two sounds that no track uses. */
    private fun projects(): ProjectDocument {
        recordings()
        val jam = project(
            "Jam", age = 0, tracks = 3,
            "guitar_E2" to 42, "sax solo" to 30, "drums" to 36, "voice" to 12, "sax solo edited" to 26,
        )
        project("Blues in E", age = 1, tracks = 2, "guitar_E2" to 90, "voice" to 60)
        project("Lesson 4", age = 2, tracks = 1, "voice" to 40)
        project("Old riff", age = 3, tracks = 1, "guitar_E2" to 20)
        return jam
    }

    /** The work of "Jam" with the sax turned down, as the safety copy has it. */
    private fun unsaved(jam: ProjectDocument) {
        val work = jam.copy(
            revision = jam.revision + 1,
            sounds = jam.sounds.map { SoundRef(it.name, it.file, Place.Project("Jam")) },
            tracks = jam.tracks.mapIndexed { i, saved -> if (i == 1) saved.copy(levelDb = -3) else saved },
            project = "Jam",
        )
        app.safety.writeBytes(ProjectText.write(work, TextKind.Unsaved))
    }

    private fun ui(work: () -> Unit) {
        compose.runOnUiThread(work)
        compose.waitForIdle()
    }

    private fun show(largeText: Boolean = false) {
        record.start()
        compose.setContent {
            val screen = @Composable {
                MuffledDuckApp(ToolContext(app.audio, app.store, record), onRequestMicPermission = {}, initialToolId = "edit")
            }
            if (largeText) {
                LargeText(screen)
            } else {
                screen()
            }
        }
        compose.waitForIdle()
    }

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
    }

    /** Nothing of the node of [tag] is cut off. */
    private fun assertWhole(tag: String) {
        compose.onNodeWithTag(tag).assertIsDisplayed()
        val node = compose.onNodeWithTag(tag).fetchSemanticsNode()
        assertEquals("$tag is cut off", node.size.height.toFloat(), node.boundsInRoot.height, 1f)
        assertEquals("$tag is cut off", node.size.width.toFloat(), node.boundsInRoot.width, 1f)
    }

    private fun page(file: String) {
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$file.png")
    }

    /** A menu or a dialog is a window of its own: captured with the screen. */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun screen(file: String) {
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/$file.png")
    }

    // The first screen.

    private fun home(size: String) {
        projects()
        show()
        for (tag in listOf("import_button", "projects_title", "project_Jam")) {
            assertWhole(tag)
        }
        page("projects_list_$size")
    }

    private fun homeUnsaved(size: String) {
        unsaved(projects())
        show()
        for (tag in listOf("unsaved_text", "unsaved_discard", "unsaved_continue")) {
            assertWhole(tag)
        }
        page("projects_unsaved_$size")
    }

    private fun homeLargeText(size: String) {
        projects()
        show(largeText = true)
        assertWhole("import_button")
        page("projects_large_text_$size")
    }

    private fun projectMenu(size: String) {
        projects()
        show()
        tap("project_menu_Jam")
        compose.onNodeWithTag("project_delete").assertIsDisplayed()
        screen("projects_menu_$size")
    }

    private fun projectQuestion(item: String, file: String) {
        projects()
        show()
        tap("project_menu_Jam")
        tap(item)
        screen(file)
    }

    private fun discardQuestion(size: String) {
        unsaved(projects())
        show()
        tap("unsaved_discard")
        screen("projects_discard_$size")
    }

    private fun workWaits(size: String) {
        unsaved(projects())
        show()
        ui { record.tracks.openProject("Blues in E") }
        screen("projects_work_waits_$size")
    }

    private fun damaged(size: String) {
        recordings()
        sound(File(app.projects, "Jam/guitar_E2.wav"), 12)
        File(app.projects, "Jam/project.muffledduck").writeText("damaged")
        show()
        ui { record.tracks.openProject("Jam") }
        screen("projects_damaged_$size")
    }

    // The window.

    private fun window(largeText: Boolean = false) {
        projects()
        show(largeText)
        ui {
            record.tracks.openProject("Jam")
            record.tracks.choose(record.tracks.state.value.tracks[1].id)
            record.tracks.tap(9L * TICKS_PER_SECOND)
        }
    }

    private fun change() = ui { record.tracks.setLevel(record.tracks.state.value.currentId!!, -3) }

    private fun height(tag: String): Float {
        val node = compose.onNodeWithTag(tag).fetchSemanticsNode()
        return node.boundsInRoot.height / node.layoutInfo.density.density
    }

    private fun top(tag: String): Float = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.top

    private fun windowSaved(size: String) {
        window()
        page("project_window_$size")
    }

    /** AC9: the bar with ⋮ is on one line, nothing is cut off, and the large view keeps the height of 005. */
    private fun windowChanges(size: String) {
        window()
        change()
        for (tag in listOf("tracks_back", "tracks_add", "tracks_undo", "tracks_save", "tracks_more", "tracks_info", "navigator")) {
            assertWhole(tag)
        }
        for (tag in listOf("tracks_undo", "tracks_save")) {
            assertEquals("$tag on a line of its own", top("tracks_add"), top(tag), 1f)
        }
        val least = if (size == "small_portrait") 140f else 120f
        assertTrue("waveform only ${height("waveform")} dp high", height("waveform") >= least)
        page("project_changes_$size")
    }

    /** 006 with 007: a track of a project whose autotune was turned on and not saved yet. */
    private fun windowAutotune(size: String) {
        window()
        ui {
            record.tracks.openAutotune(440f)
            record.tracks.closeAutotune()
        }
        for (tag in listOf("tracks_save", "tracks_info", "tracks_autotune")) {
            assertWhole(tag)
        }
        page("project_autotune_$size")
    }

    private fun windowLargeText(size: String) {
        window(largeText = true)
        change()
        for (tag in listOf("tracks_back", "tracks_add", "tracks_save", "tracks_more")) {
            assertWhole(tag)
        }
        page("project_large_text_$size")
    }

    private fun windowMenu(size: String) {
        window()
        change()
        tap("tracks_more")
        compose.onNodeWithTag("more_save_as").assertIsDisplayed()
        screen("project_window_menu_$size")
    }

    private fun windowPicker(size: String) {
        window()
        ui {
            record.tracks.openPicker()
            record.tracks.toggle(record.recordings.value!!.first())
        }
        for (tag in listOf("picker_browse", "picker_cancel", "picker_add")) {
            assertWhole(tag)
        }
        page("project_picker_$size")
    }

    private fun leaveProject(size: String) {
        window()
        change()
        ui { record.tracks.leave() }
        screen("project_leave_$size")
    }

    private fun openAnother(size: String) {
        window()
        change()
        ui { record.tracks.open(record.recordings.value!!.first()) }
        screen("project_open_another_$size")
    }

    private fun leaveWithoutProject(size: String) {
        recordings()
        show()
        ui {
            record.edit(record.recordings.value!!.first())
            record.tracks.setLevel(record.tracks.state.value.currentId!!, -3)
            record.tracks.leave()
        }
        screen("project_first_leave_$size")
    }

    // The dialogs with a text field.

    private fun nameDialog() {
        recordings()
        show()
        ui { record.edit(record.recordings.value!!.first()) }
        tap("tracks_save")
        compose.onNodeWithTag("save_confirm").assertIsDisplayed()
        screen("project_name_narrow_portrait")
    }

    private fun soundDialog() {
        window()
        ui {
            record.tracks.select(FrameRange(0, RATE.toLong()))
            record.tracks.apply(EditKind.FadeIn)
        }
        tap("tracks_more")
        tap("more_save_sound")
        compose.onNodeWithTag("sound_confirm").assertIsDisplayed()
        compose.onNodeWithTag("sound_replace").performScrollTo()
        screen("project_save_sound_narrow_portrait")
    }

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun listSmallPortrait() = home("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun listSmallLandscape() = home("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun unsavedSmallPortrait() = homeUnsaved("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun unsavedSmallLandscape() = homeUnsaved("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun listLargeTextSmallPortrait() = homeLargeText("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun listLargeTextSmallLandscape() = homeLargeText("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun projectMenuSmallPortrait() = projectMenu("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun projectMenuSmallLandscape() = projectMenu("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun deleteSmallPortrait() = projectQuestion("project_delete", "projects_delete_small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun deleteSmallLandscape() = projectQuestion("project_delete", "projects_delete_small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun removeUnusedSmallPortrait() = projectQuestion("project_remove_unused", "projects_unused_small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun removeUnusedSmallLandscape() = projectQuestion("project_remove_unused", "projects_unused_small_landscape")
    @Test @Config(qualifiers = RecordingDialogsTest.NARROW)
    fun renameNarrowPortrait() = projectQuestion("project_rename", "projects_rename_narrow_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun discardSmallPortrait() = discardQuestion("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun discardSmallLandscape() = discardQuestion("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun workWaitsSmallPortrait() = workWaits("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun workWaitsSmallLandscape() = workWaits("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun damagedSmallPortrait() = damaged("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun damagedSmallLandscape() = damaged("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun windowSmallPortrait() = windowSaved("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun windowSmallLandscape() = windowSaved("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun windowChangesSmallPortrait() = windowChanges("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun windowChangesSmallLandscape() = windowChanges("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun windowAutotuneSmallPortrait() = windowAutotune("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun windowLargeTextSmallPortrait() = windowLargeText("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun windowLargeTextSmallLandscape() = windowLargeText("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun windowMenuSmallPortrait() = windowMenu("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun windowMenuSmallLandscape() = windowMenu("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun pickerSmallPortrait() = windowPicker("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun pickerSmallLandscape() = windowPicker("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun leaveProjectSmallPortrait() = leaveProject("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun leaveProjectSmallLandscape() = leaveProject("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun openAnotherSmallPortrait() = openAnother("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun openAnotherSmallLandscape() = openAnother("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun leaveWithoutProjectSmallPortrait() = leaveWithoutProject("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun leaveWithoutProjectSmallLandscape() = leaveWithoutProject("small_landscape")
    @Test @Config(qualifiers = RecordingDialogsTest.NARROW)
    fun nameDialogNarrowPortrait() = nameDialog()
    @Test @Config(qualifiers = RecordingDialogsTest.NARROW)
    fun soundDialogNarrowPortrait() = soundDialog()
}

package com.muffledduck.app.ui

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.muffledduck.app.Note
import com.muffledduck.app.PianoLayout
import com.muffledduck.app.audio.InputSource
import com.muffledduck.app.createRecordController
import com.muffledduck.app.edit.EditController
import com.muffledduck.app.edit.EditEngine
import com.muffledduck.app.edit.EditKind
import com.muffledduck.app.edit.EditPhase
import com.muffledduck.app.edit.EditSession
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.edit.ImportPhase
import com.muffledduck.app.edit.PartlyRead
import com.muffledduck.app.fakes.FakePickedSound
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.model.Instrument
import com.muffledduck.app.tracks.TrackEngine
import com.muffledduck.app.tracks.TICKS_PER_SECOND
import com.muffledduck.app.tracks.SoundShape
import com.muffledduck.app.tracks.Edit
import com.muffledduck.app.fakes.FakeTrackEngine
import com.muffledduck.app.settings.Settings
import com.muffledduck.app.settings.ThemeMode
import java.io.File
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Every tool in portrait and landscape, rendered on the JVM. Images go to
 * app/build/outputs/roborazzi (CI uploads them as the "android-screenshots" artifact).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class ScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun capture(
        tool: String,
        landscape: Boolean,
        settings: Settings,
        reading: com.muffledduck.app.model.TunerReading,
        theme: ThemeMode = ThemeMode.Dark,
    ) {
        val app = TestApp(settings.copy(theme = theme))
        compose.setContent { MuffledDuckApp(app.context, onRequestMicPermission = {}, initialToolId = tool) }
        compose.waitForIdle()
        app.feed(reading)
        compose.waitForIdle()
        val variant = if (theme == ThemeMode.Light) "light_" else ""
        val orientation = if (landscape) "landscape" else "portrait"
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/${tool}_$variant$orientation.png")
    }

    private val sax = Settings(instrument = Instrument.TenorSax)
    private val guitar = Settings(instrument = Instrument.Guitar)

    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun tunerPortrait() = capture("tuner", false, sax, TestApp.SaxReading)
    @Test @Config(qualifiers = AppShellTest.LANDSCAPE)
    fun tunerLandscape() = capture("tuner", true, guitar, TestApp.GuitarReading)
    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun spectrumPortrait() = capture("spectrum", false, guitar, TestApp.GuitarReading)
    @Test @Config(qualifiers = AppShellTest.LANDSCAPE)
    fun spectrumLandscape() = capture("spectrum", true, sax, TestApp.SaxReading)
    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun pianoPortrait() = capture("piano", false, guitar, TestApp.GuitarReading)
    @Test @Config(qualifiers = AppShellTest.LANDSCAPE)
    fun pianoLandscape() = capture("piano", true, guitar, TestApp.GuitarReading)
    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun settingsPortrait() = capture("settings", false, sax, TestApp.SaxReading)
    @Test @Config(qualifiers = AppShellTest.LANDSCAPE)
    fun settingsLandscape() = capture("settings", true, guitar, TestApp.GuitarReading)

    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun tunerLightPortrait() = capture("tuner", false, sax, TestApp.SaxReading, ThemeMode.Light)
    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun spectrumLightPortrait() = capture("spectrum", false, guitar, TestApp.GuitarReading, ThemeMode.Light)
    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun pianoLightPortrait() = capture("piano", false, guitar, TestApp.GuitarReading, ThemeMode.Light)

    /** Two fingers stay on the keyboard: one white key and one black key. */
    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun pianoPressedPortrait() {
        val app = TestApp(guitar.copy(theme = ThemeMode.Dark))
        show(app, "piano")
        compose.onNodeWithTag("piano_keyboard").performTouchInput {
            val keys = PianoLayout(width.toFloat(), height.toFloat())
            // Near the lower end, where no other key is on top.
            for ((finger, note) in listOf(Note.G, Note.C_SHARP).withIndex()) {
                val key = keys.bounds(note)
                down(finger, Offset((key.left + key.right) / 2, key.bottom * 0.9f))
            }
        }
        compose.waitForIdle()
        assertEquals(Note.C_SHARP.frequencyHz, app.tone.sounding)
        captureRoot("piano_pressed_portrait")
    }

    // The settings sheet, the lower part of Settings, the notices above the tool and a decimal comma.

    private fun show(app: TestApp, tool: String) {
        compose.setContent { MuffledDuckApp(app.context, onRequestMicPermission = {}, initialToolId = tool) }
        compose.waitForIdle()
    }

    private fun captureRoot(file: String) {
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$file.png")
    }

    @OptIn(ExperimentalRoborazziApi::class)
    @Test @Config(qualifiers = AppShellTest.LANDSCAPE)
    fun tunerSettingsSheetLandscape() {
        val app = TestApp(sax.copy(theme = ThemeMode.Dark))
        show(app, "tuner")
        app.feed(TestApp.SaxReading)
        compose.onNodeWithTag("open_settings_sheet").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("settings_sheet").assertIsDisplayed()
        // A window of its own.
        captureScreenRoboImage("build/outputs/roborazzi/tuner_settings_sheet_landscape.png")
    }

    // The version differs from one build to the next, so it stays out of the pictures. The help texts of the
    // tuner response are in settings_portrait.

    private fun showSettingsWithTestTone(): TestApp {
        val app = TestApp(sax.copy(theme = ThemeMode.Dark))
        app.audio.setInput(InputSource.TestTone(440f))
        show(app, "settings")
        return app
    }

    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun settingsTestTonePortrait() {
        showSettingsWithTestTone()
        compose.onNodeWithText("A built-in sax-like tone", substring = true).performScrollTo()
        compose.waitForIdle()
        compose.onNodeWithText("Version", substring = true).assertIsNotDisplayed()
        captureRoot("settings_test_tone_portrait")
    }

    /** Below the version line, so the two texts are captured alone. */
    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun settingsAboutTexts() {
        showSettingsWithTestTone()
        for ((file, text) in listOf("status" to "Input: stopped", "help" to "Settings are saved")) {
            val node = compose.onNodeWithText(text, substring = true)
            node.performScrollTo()
            compose.waitForIdle()
            node.captureRoboImage("build/outputs/roborazzi/settings_about_$file.png")
        }
    }

    /** A take keeps the input running on the Settings tab. */
    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun settingsAboutRunningInput() {
        val app = TestApp(sax.copy(theme = ThemeMode.Dark))
        show(app, "settings")
        app.record.record()
        compose.waitForIdle()
        val node = compose.onNodeWithTag("status_line")
        node.performScrollTo()
        compose.waitForIdle()
        node.assertTextEquals("Input: 48000 Hz · dropped samples 0 · input starts 1")
        node.captureRoboImage("build/outputs/roborazzi/settings_about_status_running.png")
    }

    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun recordStripPortrait() {
        val app = TestApp(sax.copy(theme = ThemeMode.Dark))
        show(app, "tuner")
        app.feed(TestApp.SaxReading)
        app.record.record()
        app.recorder.hear(42_000)
        app.record.pollOnce(0)
        compose.waitForIdle()
        compose.onNodeWithTag("record_strip").assertIsDisplayed()
        captureRoot("record_strip_portrait")
    }

    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun noticeStoppedEarlyPortrait() {
        val app = TestApp(sax.copy(theme = ThemeMode.Dark))
        // A recovered take keeps its name. A take made now would be named after the time of the run.
        FakeRecorderEngine.writeWav(File(app.folder, "sax solo.wav.part"), 3000)
        app.record.start()
        show(app, "tuner")
        compose.onNodeWithText("Recording stopped early. Saved as sax solo.").assertIsDisplayed()
        captureRoot("notice_stopped_early_portrait")
    }

    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun noticeCouldNotStartPortrait() {
        val app = TestApp(sax.copy(theme = ThemeMode.Dark))
        show(app, "tuner")
        app.calls.active = true
        app.record.record()
        compose.waitForIdle()
        compose.onNodeWithText("Recording could not start.", substring = true).assertIsDisplayed()
        captureRoot("notice_could_not_start_portrait")
    }

    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun micBannerPortrait() {
        val app = TestApp(sax.copy(theme = ThemeMode.Dark))
        app.audio.setMicPermission(false)
        show(app, "tuner")
        compose.onNodeWithTag("mic_banner").assertIsDisplayed()
        captureRoot("mic_banner_portrait")
    }

    @Test @Config(qualifiers = "fr-rFR-" + AppShellTest.PORTRAIT)
    fun tunerFrenchPortrait() {
        val app = TestApp(sax.copy(theme = ThemeMode.Dark))
        show(app, "tuner")
        app.feed(TestApp.SaxReading)
        compose.waitForIdle()
        compose.onNodeWithText("234,10 Hz", substring = true).assertIsDisplayed()
        captureRoot("tuner_french_portrait")
    }

    // The Record tab in its states.

    private enum class Record { Empty, Ready, Playing, Starting, Recording, Failed, NoPermission }

    private fun captureRecord(
        state: Record,
        size: String,
        theme: ThemeMode = ThemeMode.Dark,
        newest: String = "2026-12-22 14.30.05",
        largeText: Boolean = false,
    ) {
        val app = TestApp(Settings(theme = theme))
        if (state != Record.Empty) {
            val takes = listOf("sax solo" to 31_000L, "guitar_E2" to 3000L, newest to 42_000L)
            takes.forEachIndexed { age, (name, durationMs) ->
                val file = File(app.folder, "$name.wav")
                // Padded to the size of a real take of this length: 24-bit, 48 kHz, mono.
                file.writeText(durationMs.toString().padStart((durationMs * 144).toInt(), '0'))
                file.setLastModified(1_700_000_000_000 + age * 1000L)
            }
        }
        app.record.start()
        if (state == Record.NoPermission) {
            app.audio.setMicPermission(false)
        }
        compose.setContent {
            val screen = @Composable { MuffledDuckApp(app.context, onRequestMicPermission = {}, initialToolId = "record") }
            if (largeText) {
                LargeText(screen)
            } else {
                screen()
            }
        }
        compose.waitForIdle()
        app.recorder.peak = if (state == Record.Recording) 1f else 0.126f
        app.record.pollOnce(0)
        when (state) {
            Record.Playing, Record.Failed -> {
                app.player.canOpen = state != Record.Failed
                app.record.playback.play(app.record.recordings.value!![1])
                app.record.playback.seekTo(1000)
                app.record.pollOnce(1)
            }
            Record.Starting -> app.record.record()
            Record.Recording -> {
                app.record.record()
                app.recorder.hear(42_000)
                app.recorder.peak = 1f
                app.record.pollOnce(2)
            }
            else -> Unit
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/record_${state.name.lowercase()}_$size.png")
        app.record.playback.pause()
    }

    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun recordReadyPortrait() = captureRecord(Record.Ready, "portrait")
    @Test @Config(qualifiers = AppShellTest.LANDSCAPE)
    fun recordReadyLandscape() = captureRecord(Record.Ready, "landscape")
    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun recordRecordingPortrait() = captureRecord(Record.Recording, "portrait")
    @Test @Config(qualifiers = AppShellTest.LANDSCAPE)
    fun recordRecordingLandscape() = captureRecord(Record.Recording, "landscape")
    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun recordPlayingLightPortrait() = captureRecord(Record.Playing, "light_portrait", ThemeMode.Light)
    @Test @Config(qualifiers = AppShellTest.LANDSCAPE)
    fun recordRecordingLightLandscape() = captureRecord(Record.Recording, "light_landscape", ThemeMode.Light)

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun recordEmptySmallPortrait() = captureRecord(Record.Empty, "small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun recordPlayingSmallPortrait() = captureRecord(Record.Playing, "small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun recordStartingSmallPortrait() = captureRecord(Record.Starting, "small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun recordRecordingSmallPortrait() = captureRecord(Record.Recording, "small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun recordNoPermissionSmallPortrait() = captureRecord(Record.NoPermission, "small_portrait", ThemeMode.Light)
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun recordPlayingSmallLandscape() = captureRecord(Record.Playing, "small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun recordRecordingSmallLandscape() = captureRecord(Record.Recording, "small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun recordFailedSmallLandscape() = captureRecord(Record.Failed, "small_landscape", ThemeMode.Light)
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun recordNoPermissionSmallLandscape() = captureRecord(Record.NoPermission, "small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun recordLongNameSmallPortrait() =
        captureRecord(Record.Ready, "long_name_portrait", newest = RecordToolTest.LONG_NAME)
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun recordLongNameSmallLandscape() =
        captureRecord(Record.Ready, "long_name_landscape", newest = RecordToolTest.LONG_NAME)
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun recordLargeTextSmallPortrait() = captureRecord(Record.Recording, "large_text_portrait", largeText = true)

    // The menu of a recording and its dialogs: windows of their own, so the whole screen is captured. Rename only
    // on a narrow screen (see RecordingDialogsTest); the emulator screenshots show it wider and in landscape.

    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureDialog(file: String, item: String?, typed: String? = null) {
        val app = TestApp(Settings(theme = ThemeMode.Dark))
        for (name in listOf("guitar_E2", "sax solo")) {
            File(app.folder, "$name.wav").writeText("3000")
        }
        app.record.start()
        compose.setContent { MuffledDuckApp(app.context, onRequestMicPermission = {}, initialToolId = "record") }
        compose.onNodeWithTag("menu_guitar_E2").performClick()
        if (item != null) {
            compose.onNodeWithTag("menu_$item").performClick()
        }
        if (typed != null) {
            compose.onNodeWithTag("rename_field").performTextReplacement(typed)
        }
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/$file.png")
    }

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun recordMenuSmallPortrait() = captureDialog("record_menu_portrait", null)
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun recordMenuSmallLandscape() = captureDialog("record_menu_landscape", null)
    @Test @Config(qualifiers = RecordingDialogsTest.NARROW)
    fun recordRenameNarrowPortrait() = captureDialog("record_rename_portrait", "rename")
    @Test @Config(qualifiers = RecordingDialogsTest.NARROW)
    fun recordRenameRefusedNarrowPortrait() = captureDialog("record_rename_refused_portrait", "rename", "what?")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun recordDeleteSmallPortrait() = captureDialog("record_delete_portrait", "delete")

    // The editor. The times of a take of 0:42.10, as in the sketches of the design.

    /** The work of the editor waits while true, so that the states in between can be captured. */
    private var held = false

    private val engineThread = object : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            if (!held) {
                block.run()
            }
        }
    }

    /** Like the fake, but with a shape that looks like a take: notes that die away. */
    private fun shaped(peaks: FloatArray?): FloatArray? = peaks?.let {
        FloatArray(it.size) { i ->
            val seconds = i * 64f / 48_000
            val inNote = (seconds + 1.6f) % 2.3f
            val level = if (seconds < 1.5f || seconds > 40f) 0f else 0.6f * exp(-inNote * 1.8f)
            maxOf(0.006f, level * (0.75f + 0.25f * abs(sin(i / 5f))))
        }
    }

    private fun editingApp(theme: ThemeMode, name: String): Pair<TestApp, RecordController> {
        val app = TestApp(Settings(theme = theme))
        app.editing.numFrames = 2_020_800
        val engine = EditEngine { file ->
            app.editing.open(file)?.let { session ->
                object : EditSession by session {
                    override fun peaks(): FloatArray? = shaped(session.peaks())
                    override fun apply(kind: EditKind, range: FrameRange): FloatArray? = shaped(session.apply(kind, range))
                }
            }
        }
        FakeRecorderEngine.writeWav(File(app.folder, "$name.wav"), 42_100)
        val record = createRecordController(
            app.audio, app.recorder, app.folder, app.calls, app.player, FakeRecordingSharer(),
            CoroutineScope(Dispatchers.Unconfined), engineThread, postToMain = { it() },
            editEngine = engine, previewFile = app.preview,
        )
        record.start()
        return app to record
    }

    /**
     * Opens the editor on a recording and captures it after [prepare]. At the normal text size the waveform keeps
     * 120 dp of height.
     */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureEditor(
        file: String,
        theme: ThemeMode = ThemeMode.Dark,
        name: String = "guitar_E2",
        largeText: Boolean = false,
        wholeScreen: Boolean = false,
        writeFails: Boolean = false,
        prepare: EditController.() -> Unit = {},
    ) {
        val (app, record) = editingApp(theme, name)
        app.editing.writeSucceeds = !writeFails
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
        compose.runOnUiThread { record.editor.open(record.recordings.value!!.first()) }
        compose.waitForIdle()
        compose.runOnUiThread { record.editor.prepare() }
        compose.waitForIdle()
        compose.onNodeWithTag("editor_back").assertIsDisplayed()
        val phase = record.editor.state.value!!.phase
        if (phase == EditPhase.Ready || phase == EditPhase.Saving) {
            for (tag in listOf("editor_save", "editor_info", "waveform", "overview", "zoom_in", "edit_undo", "edit_fade_out")) {
                compose.onNodeWithTag(tag).assertIsDisplayed()
            }
            if (!largeText) {
                val waveform = compose.onNodeWithTag("waveform").fetchSemanticsNode()
                val height = waveform.boundsInRoot.height / waveform.layoutInfo.density.density
                assertTrue("waveform only $height dp high", height >= 120f)
            }
        }
        if (wholeScreen) {
            // The question is a window of its own.
            captureScreenRoboImage("build/outputs/roborazzi/$file.png")
        } else {
            captureRoot(file)
        }
    }

    /** 0:12.34 to 0:15.10, zoomed in to 0:11.00 to 0:17.00. */
    private fun EditController.selectAPart() {
        select(FrameRange(592_320, 724_800))
        show(FrameRange(528_000, 816_000))
    }

    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun editorPortrait() = captureEditor("editor_portrait")
    @Test @Config(qualifiers = AppShellTest.LANDSCAPE)
    fun editorLandscape() = captureEditor("editor_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun editorSmallPortrait() = captureEditor("editor_small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun editorSmallLandscape() = captureEditor("editor_small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun editorSelectionSmallPortrait() = captureEditor("editor_selection_small_portrait") { selectAPart() }
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun editorSelectionSmallLandscape() = captureEditor("editor_selection_small_landscape") { selectAPart() }
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun editorLongNameSmallPortrait() =
        captureEditor("editor_long_name_small_portrait", name = RecordToolTest.LONG_NAME) { selectAPart() }
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun editorLongNameSmallLandscape() =
        captureEditor("editor_long_name_small_landscape", name = RecordToolTest.LONG_NAME) { selectAPart() }
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun editorLargeTextSmallPortrait() =
        captureEditor("editor_large_text_small_portrait", largeText = true) { selectAPart() }
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun editorLargeTextSmallLandscape() =
        captureEditor("editor_large_text_small_landscape", largeText = true) { selectAPart() }
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun editorLightSmallPortrait() =
        captureEditor("editor_light_small_portrait", ThemeMode.Light) { selectAPart() }
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun editorLightSmallLandscape() = captureEditor("editor_light_small_landscape", ThemeMode.Light)

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun editorOpeningSmallPortrait() {
        // Before the editor opens: nothing of it is worked out.
        val (app, record) = editingApp(ThemeMode.Dark, "guitar_E2")
        show(ToolContext(app.audio, app.store, record))
        held = true
        compose.runOnUiThread { record.editor.open(record.recordings.value!!.first()) }
        compose.onNodeWithTag("editor_opening").assertIsDisplayed()
        captureRoot("editor_opening_small_portrait")
    }

    private fun show(context: ToolContext) {
        compose.setContent { MuffledDuckApp(context, onRequestMicPermission = {}, initialToolId = "edit") }
        compose.waitForIdle()
    }

    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun editorUnavailableSmallLandscape() {
        val (app, record) = editingApp(ThemeMode.Dark, "guitar_E2")
        app.editing.canOpen = false
        show(ToolContext(app.audio, app.store, record))
        compose.runOnUiThread { record.editor.open(record.recordings.value!!.first()) }
        compose.onNodeWithTag("editor_unavailable").assertIsDisplayed()
        captureRoot("editor_unavailable_small_landscape")
    }

    private fun EditController.askToDiscard() {
        selectAPart()
        apply(EditKind.FadeOut)
        leave()
    }

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun editorDiscardSmallPortrait() =
        captureEditor("editor_discard_small_portrait", wholeScreen = true) { askToDiscard() }
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun editorDiscardSmallLandscape() = captureEditor(
        "editor_discard_small_landscape", name = RecordToolTest.LONG_NAME, wholeScreen = true,
    ) { askToDiscard() }

    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun editorSavingSmallLandscape() = captureEditor("editor_saving_small_landscape") {
        selectAPart()
        apply(EditKind.FadeOut)
        held = true
        save()
    }

    private fun EditController.failToSave() {
        selectAPart()
        apply(EditKind.FadeOut)
        save()
    }

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun editorNotSavedSmallPortrait() =
        captureEditor("editor_not_saved_small_portrait", writeFails = true) { failToSave() }
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun editorNotSavedSmallLandscape() =
        captureEditor("editor_not_saved_small_landscape", writeFails = true) { failToSave() }

    // The first screen of the Edit tab in its states, and the menu of the Record tab with its new cases.

    private enum class Home { Ready, Empty, Importing, Failed, PartlyRead, Take }

    /** Held in the middle of its steps, so that an import can be seen. */
    private val letGo = CountDownLatch(1)

    @After
    fun releaseTheImport() {
        letGo.countDown()
    }

    /** As [captureRecord]'s takes, with the imports on a thread of their own. */
    private fun importingApp(empty: Boolean = false): Pair<TestApp, RecordController> {
        val app = TestApp(Settings(theme = ThemeMode.Dark))
        if (!empty) {
            val takes = listOf("sax solo" to 31_000L, "guitar_E2" to 3000L, "2026-12-22 14.30.05" to 42_000L)
            takes.forEachIndexed { age, (name, durationMs) ->
                val file = File(app.folder, "$name.wav")
                file.writeText(durationMs.toString().padStart((durationMs * 144).toInt(), '0'))
                file.setLastModified(1_700_000_000_000 + age * 1000L)
            }
        }
        val record = createRecordController(
            app.audio, app.recorder, app.folder, app.calls, app.player, FakeRecordingSharer(),
            CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, postToMain = { it() },
            editEngine = app.editing, previewFile = app.preview,
            importEngine = app.importing, importCopies = app.importCopies, importDispatcher = Dispatchers.IO,
        )
        record.start()
        return app to record
    }

    /** At 40 percent, until the test ends. */
    private fun importToTheMiddle(app: TestApp, record: RecordController) {
        app.importing.steps = 10
        app.importing.onStep = { step ->
            if (step == 5) {
                letGo.await(30, TimeUnit.SECONDS)
            }
        }
        record.importer.start(FakePickedSound())
        compose.waitUntil(5000) { record.importer.state.value.progress == 0.4f }
    }

    private fun importToItsEnd(record: RecordController) {
        record.importer.start(FakePickedSound())
        compose.waitUntil(5000) { record.importer.state.value.phase == ImportPhase.Idle }
    }

    private fun assertWhole(tag: String) {
        val node = compose.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode()
        assertEquals("$tag is cut off", node.size.height.toFloat(), node.boundsInRoot.height, 1f)
        assertEquals("$tag is cut off", node.size.width.toFloat(), node.boundsInRoot.width, 1f)
    }

    /** Nothing of the screen is cut off, and the list keeps at least its first row. */
    private fun captureHome(state: Home, size: String, largeText: Boolean = false) {
        val (app, record) = importingApp(empty = state == Home.Empty)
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
        var first = "2026-12-22 14.30.05"
        val shown = mutableListOf("edit_footer")
        when (state) {
            Home.Ready, Home.Empty -> shown += listOf("import_button", "import_hint")
            Home.Importing -> {
                importToTheMiddle(app, record)
                shown += listOf("import_name", "import_progress", "import_cancel")
            }
            Home.Failed -> {
                app.importing.isSound = false
                importToItsEnd(record)
                shown += listOf("import_button", "import_hint", "import_error")
            }
            Home.PartlyRead -> {
                app.importing.durationMs = 41_000
                app.importing.partlyRead = PartlyRead(1_968_000, 2_040_000, 48_000)
                // The size of a real file of this length.
                app.importing.onClose = { app.importing.targets.last().writeText("41000".padStart(41_000 * 144, '0')) }
                importToItsEnd(record)
                first = "sax solo (2)"
                shown += listOf("import_button", "import_hint", "import_error")
            }
            Home.Take -> {
                record.record()
                app.recorder.hear(42_000)
                record.pollOnce(0)
                shown += listOf("import_button", "import_hint", "edit_blocked", "record_strip")
            }
        }
        compose.waitForIdle()
        for (tag in shown) {
            assertWhole(tag)
        }
        if (state == Home.Empty) {
            compose.onNodeWithText("No recordings yet.").assertIsDisplayed()
        } else {
            assertWhole("edit_row_$first")
        }
        captureRoot("edit_${state.name.lowercase()}_$size")
    }

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun editReadySmallPortrait() = captureHome(Home.Ready, "small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun editReadySmallLandscape() = captureHome(Home.Ready, "small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun editEmptySmallPortrait() = captureHome(Home.Empty, "small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun editEmptySmallLandscape() = captureHome(Home.Empty, "small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun editImportingSmallPortrait() = captureHome(Home.Importing, "small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun editImportingSmallLandscape() = captureHome(Home.Importing, "small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun editFailedSmallPortrait() = captureHome(Home.Failed, "small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun editFailedSmallLandscape() = captureHome(Home.Failed, "small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun editPartlyReadSmallPortrait() = captureHome(Home.PartlyRead, "small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun editPartlyReadSmallLandscape() = captureHome(Home.PartlyRead, "small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun editTakeSmallPortrait() = captureHome(Home.Take, "small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun editTakeSmallLandscape() = captureHome(Home.Take, "small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun editLargeTextSmallPortrait() = captureHome(Home.Ready, "large_text_small_portrait", largeText = true)
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun editLargeTextSmallLandscape() = captureHome(Home.Ready, "large_text_small_landscape", largeText = true)

    /** The menu of a row of the Record tab, after [prepare]: a window of its own. */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureMenu(file: String, prepare: (TestApp, RecordController) -> Unit) {
        val (app, record) = importingApp()
        compose.setContent {
            MuffledDuckApp(ToolContext(app.audio, app.store, record), onRequestMicPermission = {}, initialToolId = "record")
        }
        compose.waitForIdle()
        prepare(app, record)
        compose.waitForIdle()
        compose.onNodeWithTag("menu_guitar_E2").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("menu_delete").assertIsDisplayed()
        captureScreenRoboImage("build/outputs/roborazzi/$file.png")
    }

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun recordMenuOpenInEditorSmallPortrait() = captureMenu("record_menu_open_portrait") { _, record ->
        record.editor.open(record.recordings.value!!.first { it.name == "guitar_E2" })
    }

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun recordMenuDuringImportSmallPortrait() = captureMenu("record_menu_importing_portrait") { app, record ->
        importToTheMiddle(app, record)
    }

    // The editor while a take runs.

    private fun captureEditorDuringATake(file: String) {
        val (app, record) = editingApp(ThemeMode.Dark, "guitar_E2")
        show(ToolContext(app.audio, app.store, record))
        compose.runOnUiThread { record.editor.open(record.recordings.value!!.first()) }
        compose.waitForIdle()
        compose.runOnUiThread {
            record.editor.selectAPart()
            record.record()
            app.recorder.hear(42_000)
            record.pollOnce(0)
        }
        compose.waitForIdle()
        compose.onNodeWithTag("editor_info").assertTextEquals("Stop recording to edit.")
        for (tag in listOf("record_strip", "editor_info", "waveform", "edit_fade_out")) {
            assertWhole(tag)
        }
        captureRoot(file)
    }

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun editorTakeSmallPortrait() = captureEditorDuringATake("editor_take_small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun editorTakeSmallLandscape() = captureEditorDuringATake("editor_take_small_landscape")

    // The mix: the list, the sounds in their states and the menu of a recording that is used in it (AC27).

    private enum class Mix { List, One, Four, Muted, TooLoud, Take }

    /** Four takes of these lengths, the newest last, with a shape that looks like a take. */
    private val mixTakes = listOf("voice" to 12_000L, "drums" to 20_000L, "sax solo" to 38_000L, "guitar_E2" to 42_000L)

    private fun mixApp(): Pair<TestApp, RecordController> {
        val app = TestApp(Settings(theme = ThemeMode.Dark))
        val engine = EditEngine { file ->
            app.editing.open(file)?.let { session ->
                object : EditSession by session {
                    override fun peaks(): FloatArray? = shaped(session.peaks())
                }
            }
        }
        mixTakes.forEachIndexed { age, (name, durationMs) ->
            val file = File(app.folder, "$name.wav")
            file.writeText(durationMs.toString().padStart((durationMs * 144).toInt(), '0'))
            file.setLastModified(1_700_000_000_000 + age * 1000L)
        }
        val record = createRecordController(
            app.audio, app.recorder, app.folder, app.calls, app.player, FakeRecordingSharer(),
            CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, postToMain = { it() },
            editEngine = engine, previewFile = app.preview, mixEngine = app.mixing,
        )
        record.start()
        // Longer than any mix here.
        app.player.durationMs = 120_000
        return app to record
    }

    private fun addToMix(app: TestApp, record: RecordController, vararg names: String) {
        for (name in names) {
            app.editing.numFrames = mixTakes.first { it.first == name }.second * 48
            record.mixer.add(record.recordings.value!!.first { it.name == name })
        }
    }

    /** Four sounds, placed as in the sketches, the sax chosen. */
    private fun addFour(app: TestApp, record: RecordController) {
        addToMix(app, record, "guitar_E2", "sax solo", "drums", "voice")
        val mixer = record.mixer
        val ids = mixer.state.value.sounds.map { it.id }
        mixer.moveTo(ids[1], 1235)
        mixer.moveTo(ids[2], 400)
        mixer.moveTo(ids[3], 2500)
        mixer.setLevel(ids[1], -3)
        mixer.select(ids[1])
    }

    /**
     * The mix in [state]. At the normal text size, everything is visible without scrolling, but for the lanes during a
     * take; with large text, everything is reached by scrolling.
     */
    private fun captureMix(state: Mix, size: String, largeText: Boolean = false) {
        val (app, record) = mixApp()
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
        val mixer = record.mixer
        compose.runOnUiThread {
            mixer.show()
            when (state) {
                Mix.List -> Unit
                Mix.One -> addToMix(app, record, "guitar_E2")
                Mix.Four -> addFour(app, record)
                Mix.Muted -> {
                    addToMix(app, record, "guitar_E2", "drums")
                    mixer.setMuted(mixer.state.value.sounds[1].id, true)
                }
                Mix.TooLoud -> {
                    addFour(app, record)
                    app.mixing.turnedDownDb = 4f
                    mixer.seekTo(12_340)
                    mixer.play()
                }
                Mix.Take -> {
                    addFour(app, record)
                    record.record()
                    app.recorder.hear(42_000)
                    record.pollOnce(0)
                }
            }
        }
        compose.waitForIdle()
        val name = if (largeText) "large_text" else state.name.lowercase()
        if (state != Mix.List) {
            val lanes = mixer.state.value.sounds.map { "mix_lane_${it.id}" }
            val fixed = listOf("mix_back", "mix_save", "play_Mix", "mix_position")
            val rows = listOf("mix_name", "mix_mute", "mix_remove", "mix_earlier", "mix_start", "mix_later", "mix_level")
            val add = if (lanes.size < 4) listOf("mix_add") else emptyList()
            for (tag in fixed) {
                assertWhole(tag)
            }
            if (largeText) {
                for (tag in rows + lanes + "mix_info" + add) {
                    compose.onNodeWithTag(tag).performScrollTo()
                    compose.waitForIdle()
                    assertWhole(tag)
                }
                // The picture shows the screen as it opens.
                compose.onNodeWithTag("mix_info").performScrollTo()
                compose.onNodeWithTag("mix_name").performScrollTo()
            } else {
                val visible = if (state == Mix.Take) emptyList() else lanes + add
                for (tag in rows + visible + "mix_info") {
                    assertWhole(tag)
                }
            }
        } else {
            for (tag in listOf("mix_back", "mix_add_guitar_E2", "mix_import_first")) {
                assertWhole(tag)
            }
        }
        captureRoot("mix_${name}_$size")
    }

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun mixListSmallPortrait() = captureMix(Mix.List, "small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun mixListSmallLandscape() = captureMix(Mix.List, "small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun mixOneSmallPortrait() = captureMix(Mix.One, "small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun mixOneSmallLandscape() = captureMix(Mix.One, "small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun mixFourSmallPortrait() = captureMix(Mix.Four, "small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun mixFourSmallLandscape() = captureMix(Mix.Four, "small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun mixMutedSmallPortrait() = captureMix(Mix.Muted, "small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun mixMutedSmallLandscape() = captureMix(Mix.Muted, "small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun mixTooLoudSmallPortrait() = captureMix(Mix.TooLoud, "small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun mixTooLoudSmallLandscape() = captureMix(Mix.TooLoud, "small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun mixTakeSmallPortrait() = captureMix(Mix.Take, "small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun mixTakeSmallLandscape() = captureMix(Mix.Take, "small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun mixLargeTextSmallPortrait() = captureMix(Mix.Four, "small_portrait", largeText = true)
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun mixLargeTextSmallLandscape() = captureMix(Mix.Four, "small_landscape", largeText = true)

    private fun captureUsedMenu(file: String) {
        val (app, record) = mixApp()
        compose.setContent {
            MuffledDuckApp(ToolContext(app.audio, app.store, record), onRequestMicPermission = {}, initialToolId = "record")
        }
        compose.waitForIdle()
        compose.runOnUiThread {
            record.mixer.show()
            addToMix(app, record, "guitar_E2")
        }
        compose.waitForIdle()
        openMenuAndCapture(file)
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun openMenuAndCapture(file: String) {
        compose.onNodeWithTag("menu_guitar_E2").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("menu_delete").assertIsDisplayed()
        compose.onNodeWithText("Used in the mix").assertIsDisplayed()
        captureScreenRoboImage("build/outputs/roborazzi/$file.png")
    }

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun recordMenuUsedInMixSmallPortrait() = captureUsedMenu("record_menu_used_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun recordMenuUsedInMixSmallLandscape() = captureUsedMenu("record_menu_used_landscape")

    // The names of the tabs: one line each, and not cut.

    private fun assertTabLabels(fontScale: Float) {
        for ((id, title) in listOf("tuner" to "Tuner", "spectrum" to "Spectrum", "record" to "Record", "edit" to "Edit", "piano" to "Piano", "settings" to "Settings")) {
            val results = mutableListOf<TextLayoutResult>()
            compose.onNode(hasText(title) and hasAnyAncestor(hasTestTag("nav_$id")), useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
            val layout = results.single()
            assertEquals("$title is on several lines", 1, layout.lineCount)
            assertFalse("$title is cut", layout.hasVisualOverflow)
            val size = layout.layoutInput.style.fontSize.value * fontScale
            assertTrue("$title is too small to read: $size sp", size >= 11f)
        }
    }

    private fun showTabs(largeText: Boolean) {
        val app = TestApp()
        compose.setContent {
            val screen = @Composable { MuffledDuckApp(app.context, onRequestMicPermission = {}, initialToolId = "record") }
            if (largeText) {
                LargeText(screen)
            } else {
                screen()
            }
        }
        compose.waitForIdle()
    }

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tabLabelsStayOnOneLineWithLargeText() {
        showTabs(largeText = true)
        assertTabLabels(1.5f)
    }

    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tabLabelsStayOnOneLineWithLargeTextInLandscape() {
        showTabs(largeText = true)
        assertTabLabels(1.5f)
    }

    // A window so narrow that "Spectrum" does not fit even at the smallest size.
    @Test @Config(qualifiers = "w200dp-h640dp-port-xhdpi")
    fun tabLabelsStopShrinkingAt10Dp() {
        val app = TestApp()
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 4f)) {
                MuffledDuckApp(app.context, onRequestMicPermission = {}, initialToolId = "record")
            }
        }
        compose.waitForIdle()
        val results = mutableListOf<TextLayoutResult>()
        compose.onNode(hasText("Spectrum") and hasAnyAncestor(hasTestTag("nav_spectrum")), useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        // 10 dp with a font four times as large: 2.5 sp.
        assertEquals(2.5f, results.single().layoutInput.style.fontSize.value, 0.01f)
    }

    @Test @Config(qualifiers = AppShellTest.PORTRAIT)
    fun tabLabelsKeepTheirSizeWhereThereIsRoom() {
        showTabs(largeText = false)
        assertTabLabels(1f)
        val results = mutableListOf<TextLayoutResult>()
        compose.onNode(hasText("Tuner") and hasAnyAncestor(hasTestTag("nav_tuner")), useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        assertEquals(12f, results.single().layoutInput.style.fontSize.value, 0.01f)
    }

    // The window of the tracks (005). The first screen is not part of it: see the edit_* pictures.

    private val tracksNames = listOf("guitar_E2", "sax solo", "drums", "voice")

    /** Like the fake, but with shapes that look like takes: notes that die away, each sound at its own pace. */
    private fun tracksApp(): Pair<TestApp, RecordController> {
        val app = TestApp(Settings(theme = ThemeMode.Dark))
        tracksNames.forEachIndexed { age, name ->
            val file = File(app.folder, "$name.wav")
            FakeRecorderEngine.writeWav(file, 10_000)
            file.setLastModified(1_700_000_000_000L - age * 100_000L)
            app.tracking.formats[file] = FakeTrackEngine.Format(48_000, 48_000L * listOf(42, 30, 36, 12)[age])
        }
        val engine = object : TrackEngine by app.tracking {
            override fun read(file: File, edits: List<Edit>): SoundShape? = app.tracking.read(file, edits)?.let { shape ->
                val pace = 1.4f + tracksNames.indexOf(file.nameWithoutExtension) * 0.7f
                val peaks = FloatArray(shape.peaks.size) { i ->
                    val inNote = (i * 64f / 48_000 + 0.4f) % pace
                    maxOf(0.006f, 0.6f * exp(-inNote * 1.8f) * (0.75f + 0.25f * abs(sin(i / 5f))))
                }
                SoundShape(shape.sampleRate, shape.recordedFrames, shape.numFrames, shape.minFrames, peaks)
            }
        }
        val record = createRecordController(
            app.audio, app.recorder, app.folder, app.calls, app.player, FakeRecordingSharer(),
            CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, postToMain = { it() },
            editEngine = app.editing, previewFile = app.preview,
            importEngine = app.importing, importCopies = app.importCopies, importDispatcher = Dispatchers.IO,
            trackEngine = engine,
        )
        record.start()
        return app to record
    }

    private fun RecordController.named(name: String) = recordings.value!!.single { it.name == name }

    /** The guitar, and then [others], each placed a little later than the one before. */
    private fun RecordController.openTracks(vararg others: String) {
        tracks.open(named("guitar_E2"))
        if (others.isEmpty()) {
            return
        }
        tracks.openPicker()
        others.forEach { tracks.toggle(named(it)) }
        tracks.addPicked()
        tracks.state.value.tracks.drop(1).forEachIndexed { index, track ->
            tracks.moveTo(track.id, (index + 1) * 4L * TICKS_PER_SECOND)
        }
        tracks.choose(tracks.state.value.tracks[1].id)
        tracks.tap(9L * TICKS_PER_SECOND)
    }

    /**
     * Shows the window, does [prepare], and captures it. Nothing of [whole] is cut off, and at the normal text size the
     * waveform keeps [waveform] dp.
     */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureTracks(
        file: String,
        waveform: Float? = 120f,
        largeText: Boolean = false,
        dialog: Boolean = false,
        whole: List<String> = listOf("tracks_back", "tracks_add", "tracks_export", "tracks_info", "navigator"),
        prepare: (TestApp, RecordController) -> Unit,
    ) {
        val (app, record) = tracksApp()
        compose.setContent {
            val screen = @Composable {
                MuffledDuckApp(
                    ToolContext(app.audio, app.store, record), onRequestMicPermission = {}, initialToolId = "edit",
                    tools = TRACKS_TOOLS,
                )
            }
            if (largeText) {
                LargeText(screen)
            } else {
                screen()
            }
        }
        compose.waitForIdle()
        compose.runOnUiThread { prepare(app, record) }
        compose.waitForIdle()
        for (tag in whole) {
            assertWhole(tag)
        }
        if (waveform != null) {
            val node = compose.onNodeWithTag("waveform").fetchSemanticsNode()
            val height = node.boundsInRoot.height / node.layoutInfo.density.density
            assertTrue("waveform only $height dp high", height >= waveform)
        }
        if (dialog) {
            captureScreenRoboImage("build/outputs/roborazzi/$file.png")
        } else {
            captureRoot(file)
        }
    }

    private fun tracksOne(size: String) = captureTracks(
        "tracks_one_$size", waveform = if (size == "small_portrait") 200f else 120f,
    ) { _, record -> record.openTracks() }

    private fun tracksSelection(size: String) = captureTracks("tracks_selection_$size") { _, record ->
        record.openTracks("sax solo")
        record.tracks.select(FrameRange(4L * 48_000, 9L * 48_000))
    }

    private fun tracksEight(size: String) =
        captureTracks("tracks_eight_$size", waveform = if (size == "small_portrait") 140f else 120f) { _, record ->
            record.openTracks("sax solo", "drums", "voice")
            record.tracks.openPicker()
            tracksNames.forEach { record.tracks.toggle(record.named(it)) }
            record.tracks.addPicked()
            assertEquals(8, record.tracks.state.value.tracks.size)
        }

    private fun tracksMuted(size: String) = captureTracks("tracks_muted_$size") { _, record ->
        record.openTracks("sax solo", "drums")
        record.tracks.setMuted(record.tracks.state.value.currentId!!, true)
        record.tracks.setLevel(record.tracks.state.value.currentId!!, -3)
    }

    private fun tracksOnly(size: String) = captureTracks("tracks_only_$size") { _, record ->
        record.openTracks("sax solo", "drums")
        record.tracks.setOnly(true)
    }

    private fun tracksTooLoud(size: String) = captureTracks("tracks_tooloud_$size") { app, record ->
        record.openTracks("sax solo", "drums")
        app.tracking.turnedDownDb = 4f
        app.player.durationMs = 60_000
        record.tracks.play()
    }

    private fun tracksTake(size: String) =
        captureTracks("tracks_take_$size", waveform = null, whole = listOf("tracks_back", "tracks_info", "record_strip")) {
                app, record ->
            record.openTracks("sax solo", "drums")
            record.record()
            app.recorder.hear(42_000)
            record.pollOnce(0)
        }

    private fun tracksLargeText(size: String) =
        captureTracks("tracks_large_text_$size", waveform = null, largeText = true) { _, record ->
            record.openTracks("sax solo", "drums")
        }

    private fun tracksPicker(size: String) = captureTracks(
        "tracks_picker_$size", waveform = null, whole = listOf("picker_browse", "picker_cancel", "picker_add"),
    ) { _, record ->
        record.openTracks()
        record.tracks.openPicker()
        record.tracks.toggle(record.named("sax solo"))
        record.tracks.toggle(record.named("drums"))
    }

    private fun tracksImporting(size: String) {
        val (app, record) = tracksApp()
        compose.setContent {
            MuffledDuckApp(
                ToolContext(app.audio, app.store, record), onRequestMicPermission = {}, initialToolId = "edit",
                tools = TRACKS_TOOLS,
            )
        }
        compose.waitForIdle()
        compose.runOnUiThread {
            record.openTracks()
            record.tracks.openPicker()
            record.tracks.toggle(record.named("sax solo"))
        }
        importToTheMiddle(app, record)
        compose.waitForIdle()
        for (tag in listOf("import_progress", "import_cancel", "picker_cancel", "picker_add")) {
            assertWhole(tag)
        }
        captureRoot("tracks_importing_$size")
    }

    /**
     * The dialog is a window of its own: it is opened by a tap, and captured with the screen. It has a text field, so
     * only at 320 dp: under Robolectric it never becomes idle on a wider screen (RecordingDialogsTest).
     */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureExport(size: String) {
        val (app, record) = tracksApp()
        compose.setContent {
            MuffledDuckApp(
                ToolContext(app.audio, app.store, record), onRequestMicPermission = {}, initialToolId = "edit",
                tools = TRACKS_TOOLS,
            )
        }
        compose.waitForIdle()
        compose.runOnUiThread { record.openTracks("sax solo", "drums") }
        compose.waitForIdle()
        compose.onNodeWithTag("tracks_export").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("export_confirm").assertIsDisplayed()
        captureScreenRoboImage("build/outputs/roborazzi/tracks_export_$size.png")
    }

    private fun tracksLeave(size: String) =
        captureTracks("tracks_leave_$size", waveform = null, dialog = true, whole = emptyList()) { _, record ->
            record.openTracks("sax solo", "drums")
            record.tracks.leave()
        }

    private fun tracksOpen(size: String) =
        captureTracks("tracks_open_$size", waveform = null, dialog = true, whole = emptyList()) { _, record ->
            record.openTracks("sax solo", "drums")
            record.tracks.open(record.named("voice"))
        }

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksOneSmallPortrait() = tracksOne("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksOneSmallLandscape() = tracksOne("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksSelectionSmallPortrait() = tracksSelection("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksSelectionSmallLandscape() = tracksSelection("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksEightSmallPortrait() = tracksEight("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksEightSmallLandscape() = tracksEight("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksMutedSmallPortrait() = tracksMuted("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksMutedSmallLandscape() = tracksMuted("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksOnlySmallPortrait() = tracksOnly("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksOnlySmallLandscape() = tracksOnly("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksTooLoudSmallPortrait() = tracksTooLoud("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksTooLoudSmallLandscape() = tracksTooLoud("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksTakeSmallPortrait() = tracksTake("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksTakeSmallLandscape() = tracksTake("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksLargeTextSmallPortrait() = tracksLargeText("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksLargeTextSmallLandscape() = tracksLargeText("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksPickerSmallPortrait() = tracksPicker("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksPickerSmallLandscape() = tracksPicker("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksImportingSmallPortrait() = tracksImporting("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksImportingSmallLandscape() = tracksImporting("small_landscape")
    @Test @Config(qualifiers = RecordingDialogsTest.NARROW)
    fun tracksExportNarrowPortrait() = captureExport("narrow_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksLeaveSmallPortrait() = tracksLeave("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksLeaveSmallLandscape() = tracksLeave("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksOpenSmallPortrait() = tracksOpen("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksOpenSmallLandscape() = tracksOpen("small_landscape")
}

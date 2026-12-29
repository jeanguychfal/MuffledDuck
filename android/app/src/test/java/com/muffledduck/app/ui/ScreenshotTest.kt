package com.muffledduck.app.ui

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.test.onAllNodesWithTag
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
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.muffledduck.app.Note
import com.muffledduck.app.PianoLayout
import com.muffledduck.app.audio.InputSource
import com.muffledduck.app.edit.ImportPhase
import com.muffledduck.app.edit.PartlyRead
import com.muffledduck.app.fakes.FakeBeatEngine
import com.muffledduck.app.fakes.FakePickedSound
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeTrackEngine
import com.muffledduck.app.fakes.beatLines
import com.muffledduck.app.fakes.pitchMap
import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.Instrument
import com.muffledduck.app.model.MusicalKey
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.record.Recording
import com.muffledduck.app.settings.Settings
import com.muffledduck.app.settings.ThemeMode
import com.muffledduck.app.tracks.FoundBeats
import com.muffledduck.app.tracks.FoundNote
import com.muffledduck.app.tracks.MatchSaid
import com.muffledduck.app.tracks.MatchState
import com.muffledduck.app.tracks.PartId
import com.muffledduck.app.tracks.PitchMap
import com.muffledduck.app.tracks.SoundShape
import com.muffledduck.app.tracks.Tool
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TrackEngine
import com.muffledduck.app.tracks.TracksController
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.ui.tracks.SecondLine
import com.muffledduck.app.wiring.AppControllers
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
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
        app.controllers.start()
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
        app.controllers.start()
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
        app.controllers.start()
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

    // The first screen of the Edit tab in its states, and the menu of the Record tab with its new cases.

    private enum class Home { Ready, Empty, Importing, Failed, PartlyRead, Take }

    /** Held in the middle of its steps, so that an import can be seen. */
    private val letGo = CountDownLatch(1)

    @After
    fun releaseTheImport() {
        letGo.countDown()
    }

    /** As [captureRecord]'s takes, with the imports on a thread of their own. */
    private fun importingApp(empty: Boolean = false): Pair<TestApp, AppControllers> {
        val app = TestApp(Settings(theme = ThemeMode.Dark))
        if (!empty) {
            val takes = listOf("sax solo" to 31_000L, "guitar_E2" to 3000L, "2026-12-22 14.30.05" to 42_000L)
            takes.forEachIndexed { age, (name, durationMs) ->
                val file = File(app.folder, "$name.wav")
                file.writeText(durationMs.toString().padStart((durationMs * 144).toInt(), '0'))
                file.setLastModified(1_700_000_000_000 + age * 1000L)
            }
        }
        val controllers = app.rig.create(importDispatcher = Dispatchers.IO)
        controllers.start()
        return app to controllers
    }

    /** At 40 percent, until the test ends. */
    private fun importToTheMiddle(app: TestApp, controllers: AppControllers) {
        app.importing.steps = 10
        app.importing.onStep = { step ->
            if (step == 5) {
                letGo.await(30, TimeUnit.SECONDS)
            }
        }
        controllers.importer.start(FakePickedSound())
        compose.waitUntil(5000) { controllers.importer.state.value.progress == 0.4f }
    }

    private fun importToItsEnd(controllers: AppControllers) {
        controllers.importer.start(FakePickedSound())
        compose.waitUntil(5000) { controllers.importer.state.value.phase == ImportPhase.Idle }
    }

    private fun assertWhole(tag: String) {
        val node = compose.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode()
        assertEquals("$tag is cut off", node.size.height.toFloat(), node.boundsInRoot.height, 1f)
        assertEquals("$tag is cut off", node.size.width.toFloat(), node.boundsInRoot.width, 1f)
    }

    /** Nothing of the screen is cut off, and the list keeps at least its first row. */
    private fun captureHome(state: Home, size: String, largeText: Boolean = false) {
        val (app, controllers) = importingApp(empty = state == Home.Empty)
        compose.setContent {
            val screen = @Composable {
                MuffledDuckApp(ToolContext(app.audio, app.store, controllers), onRequestMicPermission = {}, initialToolId = "edit")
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
                importToTheMiddle(app, controllers)
                shown += listOf("import_name", "import_progress", "import_cancel")
            }
            Home.Failed -> {
                app.importing.isSound = false
                importToItsEnd(controllers)
                shown += listOf("import_button", "import_hint", "import_error")
            }
            Home.PartlyRead -> {
                app.importing.durationMs = 41_000
                app.importing.partlyRead = PartlyRead(1_968_000, 2_040_000, 48_000)
                // The size of a real file of this length.
                app.importing.onClose = { app.importing.targets.last().writeText("41000".padStart(41_000 * 144, '0')) }
                importToItsEnd(controllers)
                first = "sax solo (2)"
                shown += listOf("import_button", "import_hint", "import_error")
            }
            Home.Take -> {
                controllers.record.record()
                app.recorder.hear(42_000)
                controllers.record.pollOnce(0)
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
    private fun captureMenu(file: String, prepare: (TestApp, AppControllers) -> Unit) {
        val (app, controllers) = importingApp()
        compose.setContent {
            MuffledDuckApp(ToolContext(app.audio, app.store, controllers), onRequestMicPermission = {}, initialToolId = "record")
        }
        compose.waitForIdle()
        prepare(app, controllers)
        compose.waitForIdle()
        compose.onNodeWithTag("menu_guitar_E2").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("menu_delete").assertIsDisplayed()
        captureScreenRoboImage("build/outputs/roborazzi/$file.png")
    }

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun recordMenuOpenInTheEditTabSmallPortrait() = captureMenu("record_menu_open_portrait") { _, controllers ->
        controllers.edit(controllers.record.recordings.value!!.first { it.name == "guitar_E2" })
    }

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun recordMenuDuringImportSmallPortrait() = captureMenu("record_menu_importing_portrait") { app, controllers ->
        importToTheMiddle(app, controllers)
    }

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

    /** The guitar is then five phrases with pauses between them, for the Volume tool. */
    private var phrases = false

    /** Seconds of the guitar, and how loud: from 2 to 7 s at 0.3, and so on. */
    private val fivePhrases = listOf(
        Triple(2, 7, 0.3f), Triple(10, 14, 0.6f), Triple(18, 22, 0.15f), Triple(27, 33, 0.45f), Triple(36, 40, 0.22f),
    )

    private fun phraseAt(second: Float): Float =
        fivePhrases.firstOrNull { second >= it.first && second < it.second }?.third ?: 0f

    /** Finds the same beats in every recording, until a test says otherwise. */
    private val beats = FakeBeatEngine()

    /** Where the recordings are read and searched: at once for the Tempo pictures, so that Match is done when asked. */
    private var work: CoroutineDispatcher = Dispatchers.IO

    private var trackTheme = ThemeMode.Dark

    /** Like the fake, but with shapes that look like takes: notes that die away, each sound at its own pace. */
    private fun tracksApp(names: List<String> = tracksNames): Pair<TestApp, AppControllers> {
        val app = TestApp(Settings(theme = trackTheme))
        names.forEachIndexed { age, name ->
            val file = File(app.folder, "$name.wav")
            FakeRecorderEngine.writeWav(file, 10_000)
            file.setLastModified(1_700_000_000_000L - age * 100_000L)
            app.tracking.formats[file] = FakeTrackEngine.Format(48_000, 48_000L * listOf(42, 30, 36, 12)[age])
        }
        val engine = object : TrackEngine by app.tracking {
            override fun read(file: File, edits: List<Edit>): SoundShape? = app.tracking.read(file, edits)?.let { shape ->
                val pace = 1.4f + tracksNames.indexOf(file.nameWithoutExtension) * 0.7f
                val peaks = FloatArray(shape.peaks.size) { i ->
                    val second = i * 64f / 48_000
                    val inNote = (second + 0.4f) % pace
                    val loud = if (phrases) phraseAt(second) else 0.6f * exp(-inNote * 1.8f)
                    maxOf(0.006f, loud * (0.75f + 0.25f * abs(sin(i / 5f))))
                }
                SoundShape(shape.sampleRate, shape.recordedFrames, shape.numFrames, shape.minFrames, peaks)
            }
        }
        val controllers = app.rig.create(importDispatcher = work, trackEngine = engine, beatEngine = beats)
        controllers.start()
        return app to controllers
    }

    private fun AppControllers.named(name: String) = record.recordings.value!!.single { it.name == name }

    /** The guitar, and then [others], each placed a little later than the one before. */
    private fun AppControllers.openTracks(vararg others: String) {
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
     * waveform keeps [waveform] dp. [drawing] is what the large view draws with: the waveform, or the notes. [after]
     * is what needs the notes that [prepare] asked to be found, and [opened] what is touched then. With [tuned],
     * [prepare] asked for an autotune whose notes are found: it is waited for.
     */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureTracks(
        file: String,
        waveform: Float? = 120f,
        largeText: Boolean = false,
        dialog: Boolean = false,
        whole: List<String> = listOf("tracks_back", "tracks_add", "tracks_export", "tracks_info", "navigator"),
        drawing: String = "waveform",
        tuned: Boolean = false,
        after: (AppControllers) -> Unit = {},
        opened: () -> Unit = {},
        names: List<String> = tracksNames,
        prepare: (TestApp, AppControllers) -> Unit,
    ) {
        val (app, controllers) = tracksApp(names)
        compose.setContent {
            val screen = @Composable {
                MuffledDuckApp(
                    ToolContext(app.audio, app.store, controllers), onRequestMicPermission = {}, initialToolId = "edit",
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
        compose.runOnUiThread { prepare(app, controllers) }
        // The notes are found on a thread of their own.
        compose.waitUntil(5000) {
            val state = controllers.tracks.state.value
            // The search is over a moment before the autotune is turned on: what [after] did then would be lost.
            state.finding == null && (!tuned || state.current?.autotune != null)
        }
        compose.runOnUiThread { after(controllers) }
        compose.waitForIdle()
        opened()
        for (tag in whole) {
            assertWhole(tag)
        }
        if (waveform != null) {
            val node = compose.onNodeWithTag(drawing).fetchSemanticsNode()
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
    ) { _, controllers -> controllers.openTracks() }

    private fun tracksSelection(size: String) = captureTracks(
        "tracks_selection_$size",
        whole = listOf(
            "tracks_back", "tracks_add", "tracks_export", "tracks_info", "navigator", "tracks_unselect",
            "tracks_repeat", "tracks_volume",
        ),
    ) { _, controllers ->
        controllers.openTracks("sax solo")
        controllers.tracks.select(FrameRange(4L * 48_000, 9L * 48_000))
    }

    // Tools and Repeat (008, AC12).

    private val panelOfRepeat = listOf(
        "repeat_copies_minus", "repeat_copies", "repeat_copies_plus", "repeat_every_minus", "repeat_every",
        "repeat_every_plus", "repeat_done",
    )

    /** The menu is a window of its own. */
    private fun tracksToolsMenu(size: String) = captureTracks(
        "tracks_tools_menu_$size", dialog = true, whole = emptyList(), waveform = null,
        opened = {
            // In landscape, the column of the panel scrolls to it.
            compose.onNodeWithTag("tracks_tools").performScrollTo().performClick()
            compose.waitForIdle()
            for (tag in listOf("tools_repeat", "tools_volume", "tools_tempo", "tools_autotune")) {
                compose.onNodeWithTag(tag).assertIsDisplayed()
            }
        },
    ) { _, controllers -> controllers.openTracks("sax solo") }

    /** Three copies of a part of the second track. */
    private fun repeat(controllers: AppControllers) {
        controllers.openTracks("sax solo")
        controllers.tracks.select(FrameRange(4L * 48_000, 9L * 48_000))
        controllers.tracks.openRepeat()
        controllers.tracks.setCopies(3)
    }

    private fun tracksRepeat(size: String) = captureTracks(
        "tracks_repeat_$size", whole = listOf("tracks_back", "tracks_info", "navigator") + panelOfRepeat,
    ) { _, controllers -> repeat(controllers) }

    private fun tracksRepeatLargeText(size: String) =
        captureTracks("tracks_repeat_large_text_$size", waveform = null, largeText = true, whole = emptyList()) {
                _, controllers ->
            repeat(controllers)
        }

    // Tempo (008, AC35).

    private val panelOfTempo = listOf(
        "tempo_mark", "tempo_minus", "tempo_value", "tempo_plus", "tempo_match", "tempo_more", "tracks_reference",
        "tempo_done",
    )

    /** A name that a lane cannot hold with what follows it. */
    private val longName = "the saxophone solo of the second chorus"

    /** The second track, with a long name, with its autotune and then a tempo: both are said in its lane. */
    private fun tracksTempo(
        file: String,
        largeText: Boolean = false,
        done: List<String> = emptyList(),
        noBeat: Boolean = false,
    ) = captureTracks(
        file.also { work = Dispatchers.Unconfined },
        waveform = if (largeText) null else 120f,
        largeText = largeText,
        // With large text the panel scrolls: in portrait Done is whole before it does.
        whole = if (largeText) done else listOf("tracks_back", "tracks_info", "navigator") + panelOfTempo,
        tuned = true,
        names = tracksNames.map { if (it == "sax solo") longName else it },
        after = { controllers ->
            controllers.tracks.closeTool()
            controllers.tracks.openTempo()
            controllers.tracks.setTempo(10_420)
        },
    ) { app, controllers ->
        if (noBeat) {
            beats.noBeat.add(File(app.folder, "$longName.wav"))
        }
        sing(app)
        controllers.openTracks(longName)
        controllers.tracks.openAutotune(440f)
    }

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksTempoSmallPortrait() = tracksTempo("tracks_tempo_small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksTempoSmallLandscape() = tracksTempo("tracks_tempo_small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksTempoLargeTextSmallPortrait() = tracksTempo(
        "tracks_tempo_large_text_small_portrait", largeText = true, done = listOf("tempo_done"),
    )
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksTempoLargeTextSmallLandscape() = tracksTempo("tracks_tempo_large_text_small_landscape", largeText = true)

    /** All that a lane can say after a name: the name stays readable, and nothing goes onto the waveform. */
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksTempoNoBeatLargeTextSmallPortrait() = tracksTempo(
        "tracks_tempo_no_beat_large_text_small_portrait", largeText = true, done = listOf("tempo_done"), noBeat = true,
    )

    // Match (008, AC51). The large text is that of the Tempo pictures above.

    /**
     * The guitar at 100.4 BPM and the sax, which is current, at 96.35: the sax is matched at 104.2 %. [said] changes
     * what the fake finds, [after] is done with the Tempo tool open.
     */
    private fun captureMatch(
        file: String,
        said: (sax: File) -> Unit = {},
        dialog: Boolean = false,
        opened: () -> Unit = {},
        largeText: Boolean = false,
        after: (AppControllers) -> Unit = {},
    ) = captureTracks(
        file.also { work = Dispatchers.Unconfined },
        waveform = if (largeText) null else 120f,
        largeText = largeText,
        // With large text the panel scrolls: the button that marks and Done are whole before it does.
        whole = if (largeText) listOf("tempo_mark", "tempo_done") else {
            listOf("tracks_back", "tracks_info", "navigator") + panelOfTempo
        },
        dialog = dialog,
        opened = opened,
    ) { app, controllers ->
        controllers.openTracks("sax solo")
        val recordings = listOf("guitar_E2" to 100.4f, "sax solo" to 96.35f)
        for ((name, bpm) in recordings) {
            val recorded = File(app.folder, "$name.wav")
            beats.lines[recorded] = beatLines(bpm, recordedFrames = app.tracking.formats.getValue(recorded).numFrames)
        }
        said(File(app.folder, "sax solo.wav"))
        controllers.tracks.openTempo()
        after(controllers)
    }

    /** The sax, without a clear beat, marked on three beats: the next place is named, and the cursor is on a mark. */
    private fun tracksMarks(size: String, largeText: Boolean = false) = captureMatch(
        "tracks_marks_$size", said = { beats.noBeat.add(it) }, largeText = largeText, after = ::markThree,
    )

    private fun markThree(controllers: AppControllers) {
        val marks = listOf(6.0, 7.2, 8.4).map { (it * TICKS_PER_SECOND).toLong() }
        for (at in marks) {
            controllers.tracks.tap(at)
            controllers.tracks.markBeat(0)
        }
        controllers.tracks.tap(marks.last())
        controllers.tracks.show(FrameRange(4L * TICKS_PER_SECOND, 16L * TICKS_PER_SECOND))
    }

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksMarksSmallPortrait() = tracksMarks("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksMarksLightSmallPortrait() {
        trackTheme = ThemeMode.Light
        tracksMarks("light_small_portrait")
    }
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksMarksLargeTextSmallPortrait() = tracksMarks("large_text_small_portrait", largeText = true)
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksMarksSmallLandscape() = tracksMarks("small_landscape")

    /** The last mark of [tracksMarks] held and dragged: the dotted line. A drag that is cut off puts the mark back. */
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksMarkHeldSmallPortrait() {
        lateinit var app: AppControllers
        fun marks() = app.tracks.state.value.current!!.marks
        var before = emptyList<Long>()
        captureMatch(
            "tracks_mark_held_small_portrait", said = { beats.noBeat.add(it) },
            opened = {
                before = marks()
                compose.onNodeWithTag("waveform").performTouchInput {
                    // 8.4 s in a view from 4 to 16 s, with 24 dp on both sides.
                    val margin = 24.dp.toPx()
                    down(Offset(margin + 4.4f / 12 * (width - 2 * margin), height / 3f))
                    moveBy(Offset(60.dp.toPx(), 0f))
                }
                compose.waitForIdle()
            },
        ) { controllers ->
            app = controllers
            markThree(controllers)
        }
        assertEquals("not moved before the release", before, marks())
        compose.onNodeWithTag("waveform").performTouchInput { cancel() }
        compose.waitForIdle()
        assertEquals(before, marks())
    }

    // Even out (design 010, slice 7). The sax, without a clear beat, marked unevenly, and matched to the guitar.

    private fun unevenlyMarked(controllers: AppControllers, seconds: List<Double>) {
        for (at in seconds) {
            controllers.tracks.tap((at * TICKS_PER_SECOND).toLong())
            controllers.tracks.markBeat(0)
        }
        controllers.tracks.show(FrameRange(4L * TICKS_PER_SECOND, 16L * TICKS_PER_SECOND))
        controllers.tracks.match()
    }

    private fun captureEven(
        file: String,
        seconds: List<Double> = listOf(6.0, 7.2, 8.5, 9.6),
        largeText: Boolean = false,
        dialog: Boolean = false,
        opened: () -> Unit = {},
        after: (AppControllers) -> Unit = {},
    ) = captureMatch(
        "tracks_even_$file", said = { beats.noBeat.add(it) }, largeText = largeText, dialog = dialog, opened = opened,
    ) {
        unevenlyMarked(it, seconds)
        after(it)
    }

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksEvenBeforeSmallPortrait() = captureEven("before_small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksEvenDoneSmallPortrait() = captureEven("done_small_portrait") { it.tracks.evenBeats() }
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksEvenLargeChangeLargeTextSmallPortrait() = captureEven(
        "large_change_large_text_small_portrait", listOf(6.0, 7.2, 8.65, 9.6), largeText = true,
    ) { it.tracks.evenBeats() }
    /** ⋮ once a mark was added to the evened sax: both ways are offered. */
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksEvenMenuSmallPortrait() = captureEven(
        "menu_small_portrait", dialog = true,
        opened = {
            compose.onNodeWithTag("tempo_more").performClick()
            compose.waitForIdle()
        },
    ) { controllers ->
        controllers.tracks.evenBeats()
        controllers.tracks.tap(12L * TICKS_PER_SECOND)
        controllers.tracks.markBeat(0)
    }

    // Sections (design 010, slice 9). The sax, without a clear beat, split twice; the cursor is in the second section.

    private fun captureSections(
        file: String,
        largeText: Boolean = false,
        dialog: Boolean = false,
        sax: String = "sax solo",
        cursor: Double = 11.4,
        opened: () -> Unit = {},
    ) = captureTracks(
        "tracks_sections_$file".also { work = Dispatchers.Unconfined },
        waveform = if (largeText) null else 120f,
        largeText = largeText,
        // The menu is a window of its own, and the panel is scrolled to it.
        whole = if (dialog) {
            emptyList()
        } else if (largeText) {
            listOf("tempo_mark", "tempo_done")
        } else {
            listOf("tracks_back", "tracks_info", "navigator", "current_name") + panelOfTempo
        },
        dialog = dialog,
        opened = opened,
        names = tracksNames.map { if (it == "sax solo") sax else it },
    ) { app, controllers ->
        beats.noBeat.add(File(app.folder, "$sax.wav"))
        controllers.openTracks(sax)
        controllers.tracks.openTempo()
        fun tap(seconds: Double) = controllers.tracks.tap((seconds * TICKS_PER_SECOND).toLong())
        for (at in listOf(6.6, 7.8, 10.4)) {
            tap(at)
            controllers.tracks.markBeat(0)
        }
        for (at in listOf(9.2, 12.8)) {
            tap(at)
            controllers.tracks.splitHere()
        }
        tap(cursor)
        controllers.tracks.setTempo(11_000)
        // Faster, the section is shorter: the cursor stays at its sound.
        if (cursor == 9.2) {
            tap(cursor)
        }
        controllers.tracks.show(FrameRange(5L * TICKS_PER_SECOND, 15L * TICKS_PER_SECOND))
    }

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksSectionsSmallPortrait() = captureSections("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksSectionsLargeTextSmallPortrait() =
        captureSections("large_text_small_portrait", largeText = true, sax = longName)
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksSectionsSmallLandscape() = captureSections("small_landscape")
    /** ⋮ on the start of the second section. */
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksSectionsMenuLargeTextSmallPortrait() = captureSections(
        "menu_large_text_small_portrait", largeText = true, dialog = true, cursor = 9.2,
        opened = {
            compose.onNodeWithTag("tempo_more").performScrollTo().performClick()
            compose.waitForIdle()
        },
    )

    private fun tracksMatchBefore(size: String) = captureMatch("tracks_match_before_$size")

    private fun tracksMatchMenu(size: String) = captureMatch(
        "tracks_match_menu_$size", dialog = true,
        opened = {
            compose.onNodeWithTag("tracks_reference").performClick()
            compose.waitForIdle()
        },
    )

    private fun tracksMatchDone(size: String) =
        captureMatch("tracks_match_done_$size") { it.tracks.match() }

    private fun tracksMatchCorrected(size: String) = captureMatch("tracks_match_corrected_$size") {
        it.tracks.match()
        it.tracks.setTempo(it.tracks.state.value.current!!.tempo + 30)
    }

    private fun tracksMatchAverage(size: String) = captureMatch(
        "tracks_match_average_$size",
        said = { beats.answer = { _, _, match -> match.copy(apart = 0.12f) } },
    ) { it.tracks.match() }

    private fun tracksMatchNoBeat(size: String) =
        captureMatch("tracks_match_no_beat_$size", said = { beats.noBeat.add(it) }) { it.tracks.match() }

    // What Match says of a large change, and of a single mark without a clear beat (design 010).

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksMatchLargeChangeSmallPortrait() = captureMatch(
        "tracks_match_large_change_small_portrait",
        said = { beats.answer = { _, _, match -> match.copy(tempo = 7_530) } },
    ) { it.tracks.match() }

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksMatchOnBeatSmallPortrait() = captureMatch(
        "tracks_match_on_beat_small_portrait", said = { beats.noBeat.add(it) },
    ) { controllers ->
        controllers.tracks.tap(6L * TICKS_PER_SECOND)
        controllers.tracks.markBeat(0)
        controllers.tracks.match()
    }

    /**
     * Zoomed in on 6 s: the beat lines of both tracks, far enough apart to be held (AC49). The sax starts seven beats of
     * the guitar after it: matched, the two halves make one line.
     */
    private fun tracksMatchLines(size: String) = captureMatch("tracks_match_lines_$size") {
        it.tracks.moveTo(it.tracks.state.value.tracks[1].id, (7 * 60 / 100.4 * TICKS_PER_SECOND).toLong())
        it.tracks.match()
        it.tracks.show(FrameRange(9L * TICKS_PER_SECOND, 15L * TICKS_PER_SECOND))
    }

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksMatchLinesLightSmallPortrait() {
        trackTheme = ThemeMode.Light
        tracksMatchLines("light_small_portrait")
    }
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksMatchLinesSmallPortrait() = tracksMatchLines("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksMatchLinesSmallLandscape() = tracksMatchLines("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksMatchBeforeSmallPortrait() = tracksMatchBefore("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksMatchBeforeSmallLandscape() = tracksMatchBefore("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksMatchMenuSmallPortrait() = tracksMatchMenu("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksMatchMenuSmallLandscape() = tracksMatchMenu("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksMatchDoneSmallPortrait() = tracksMatchDone("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksMatchDoneSmallLandscape() = tracksMatchDone("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksMatchCorrectedSmallPortrait() = tracksMatchCorrected("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksMatchCorrectedSmallLandscape() = tracksMatchCorrected("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksMatchAverageSmallPortrait() = tracksMatchAverage("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksMatchAverageSmallLandscape() = tracksMatchAverage("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksMatchNoBeatSmallPortrait() = tracksMatchNoBeat("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksMatchNoBeatSmallLandscape() = tracksMatchNoBeat("small_landscape")

    /**
     * Every message of Match on a screen 360 dp wide, with the phone's font, under the hint of the tool: none is higher
     * than it, so none moves the waveform. A screen reader says the full form of one that is shortened.
     */
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksMatchMessagesSmallPortrait() {
        val tracks = listOf("guitar_E2", "sax solo", "drums", "voice", "keys", "bass").mapIndexed { index, name ->
            Track(index + 1, Recording(name, File("$name.wav"), 1, 4_000), 48_000, 480_000, 0, 1f)
        }
        fun found(bpm: Float) = FoundBeats(DoubleArray(0), beatLines(bpm))
        val match = MatchState(reference = 1, found = mapOf(PartId(1) to found(100.4f), PartId(2) to found(96.35f)))
        val base = TracksState(tracks = tracks, currentId = 2, tool = Tool.Tempo, match = match)
        fun said(said: MatchSaid) = base.copy(match = match.copy(said = said))
        fun done(
            matched: List<Int> = emptyList(),
            apart: Float? = null,
            noBeat: List<Int> = emptyList(),
            byHand: List<Int> = emptyList(),
            noRoom: List<Int> = emptyList(),
        ) = said(MatchSaid.Done(matched, apart, noBeat, byHand, noRoom))
        val states = listOf(
            base.copy(match = MatchState()),
            base,
            base.copy(match = match.copy(percent = 40)),
            said(MatchSaid.NoBeat),
            said(MatchSaid.NoBeatInReference(1)),
            done(noBeat = listOf(2)),
            done(matched = listOf(2), apart = 0.12f),
            done(matched = listOf(2, 3, 4)),
            done(matched = listOf(2, 3, 4, 5)),
            done(noRoom = listOf(3)),
            done(matched = listOf(2), byHand = listOf(3, 4, 5, 6)),
            done(matched = listOf(2), noBeat = listOf(3, 4, 5, 6)),
            done(matched = listOf(2, 3, 4), apart = 0.3f, noBeat = listOf(5), byHand = listOf(6)),
        )
        compose.setContent {
            MuffledDuckTheme(ThemeMode.Dark) {
                Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    states.forEach {
                        SecondLine(it)
                        HorizontalDivider()
                    }
                }
            }
        }
        compose.waitForIdle()
        val heights = compose.onAllNodesWithTag("tracks_info").fetchSemanticsNodes().map { it.size.height }
        assertEquals(states.size, heights.size)
        assertEquals("none is higher than the hint", List(states.size) { heights.first() }, heights)
        captureRoot("tracks_match_messages_small_portrait")
    }

    // Volume (008, AC24).

    private val panelOfVolume = listOf("volume_even_out_all", "volume_done", "volume_pauses")

    private val panelOfChosen = listOf(
        "volume_minus", "volume_value", "volume_plus", "volume_even_out", "volume_done", "tracks_unselect",
    )

    /** The tool open on the guitar, with its five sounds, or without any with [silent]; then [then]. */
    private fun volume(app: TestApp, controllers: AppControllers, silent: Boolean, then: (TracksController) -> Unit) {
        phrases = !silent
        app.tracking.powers = { _, length ->
            FloatArray((length / 480).toInt()) { block ->
                val loud = if (silent) 0f else phraseAt(block / 100f) * 0.6f
                loud * loud
            }
        }
        controllers.openTracks()
        controllers.tracks.openVolume()
        then(controllers.tracks)
    }

    private fun captureVolume(
        file: String,
        panel: List<String>,
        silent: Boolean = false,
        largeText: Boolean = false,
        then: (TracksController) -> Unit = {},
    ) = captureTracks(
        file,
        waveform = if (largeText) null else 120f,
        largeText = largeText,
        whole = if (largeText) emptyList() else listOf("tracks_back", "tracks_info", "navigator") + panel,
    ) { app, controllers -> volume(app, controllers, silent, then) }

    private fun choose(tracks: TracksController) {
        tracks.select(checkNotNull(tracks.state.value.volume).sounds[2])
        tracks.changeVolume(4)
    }

    private fun tracksVolume(size: String) = captureVolume("tracks_volume_$size", panelOfVolume)

    private fun tracksVolumeChosen(size: String) =
        captureVolume("tracks_volume_chosen_$size", panelOfChosen, then = ::choose)

    private fun tracksVolumeEven(size: String) =
        captureVolume("tracks_volume_even_$size", panelOfVolume) { it.evenOutAll() }

    private fun tracksVolumeNone(size: String) = captureVolume("tracks_volume_none_$size", panelOfVolume, silent = true)

    private fun tracksVolumeLargeText(size: String) =
        captureVolume("tracks_volume_large_text_$size", emptyList(), largeText = true, then = ::choose)

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksVolumeSmallPortrait() = tracksVolume("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksVolumeSmallLandscape() = tracksVolume("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksVolumeChosenSmallPortrait() = tracksVolumeChosen("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksVolumeChosenSmallLandscape() = tracksVolumeChosen("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksVolumeEvenSmallPortrait() = tracksVolumeEven("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksVolumeEvenSmallLandscape() = tracksVolumeEven("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksVolumeNoneSmallPortrait() = tracksVolumeNone("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksVolumeNoneSmallLandscape() = tracksVolumeNone("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksVolumeLargeTextSmallPortrait() = tracksVolumeLargeText("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksVolumeLargeTextSmallLandscape() = tracksVolumeLargeText("small_landscape")

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksToolsMenuSmallPortrait() = tracksToolsMenu("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksToolsMenuSmallLandscape() = tracksToolsMenu("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksRepeatSmallPortrait() = tracksRepeat("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksRepeatSmallLandscape() = tracksRepeat("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksRepeatLargeTextSmallPortrait() = tracksRepeatLargeText("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksRepeatLargeTextSmallLandscape() = tracksRepeatLargeText("small_landscape")

    private fun tracksEight(size: String) =
        captureTracks("tracks_eight_$size", waveform = if (size == "small_portrait") 140f else 120f) { _, controllers ->
            controllers.openTracks("sax solo", "drums", "voice")
            controllers.tracks.openPicker()
            tracksNames.forEach { controllers.tracks.toggle(controllers.named(it)) }
            controllers.tracks.addPicked()
            assertEquals(8, controllers.tracks.state.value.tracks.size)
        }

    private fun tracksMuted(size: String) = captureTracks("tracks_muted_$size") { _, controllers ->
        controllers.openTracks("sax solo", "drums")
        controllers.tracks.setMuted(controllers.tracks.state.value.currentId!!, true)
        controllers.tracks.setLevel(controllers.tracks.state.value.currentId!!, -3)
    }

    private fun tracksOnly(size: String) = captureTracks("tracks_only_$size") { _, controllers ->
        controllers.openTracks("sax solo", "drums")
        controllers.tracks.setOnly(true)
    }

    private fun tracksTooLoud(size: String) = captureTracks("tracks_tooloud_$size") { app, controllers ->
        controllers.openTracks("sax solo", "drums")
        app.tracking.turnedDownDb = 4f
        app.player.durationMs = 60_000
        controllers.tracks.play()
    }

    private fun tracksTake(size: String) =
        captureTracks("tracks_take_$size", waveform = null, whole = listOf("tracks_back", "tracks_info", "record_strip")) {
                app, controllers ->
            controllers.openTracks("sax solo", "drums")
            controllers.record.record()
            app.recorder.hear(42_000)
            controllers.record.pollOnce(0)
        }

    private fun tracksLargeText(size: String) =
        captureTracks("tracks_large_text_$size", waveform = null, largeText = true) { _, controllers ->
            controllers.openTracks("sax solo", "drums")
        }

    private fun tracksPicker(size: String) = captureTracks(
        "tracks_picker_$size", waveform = null, whole = listOf("picker_browse", "picker_cancel", "picker_add"),
    ) { _, controllers ->
        controllers.openTracks()
        controllers.tracks.openPicker()
        controllers.tracks.toggle(controllers.named("sax solo"))
        controllers.tracks.toggle(controllers.named("drums"))
    }

    private fun tracksImporting(size: String) {
        val (app, controllers) = tracksApp()
        compose.setContent {
            MuffledDuckApp(
                ToolContext(app.audio, app.store, controllers), onRequestMicPermission = {}, initialToolId = "edit",
                tools = TRACKS_TOOLS,
            )
        }
        compose.waitForIdle()
        compose.runOnUiThread {
            controllers.openTracks()
            controllers.tracks.openPicker()
            controllers.tracks.toggle(controllers.named("sax solo"))
        }
        importToTheMiddle(app, controllers)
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
        val (app, controllers) = tracksApp()
        compose.setContent {
            MuffledDuckApp(
                ToolContext(app.audio, app.store, controllers), onRequestMicPermission = {}, initialToolId = "edit",
                tools = TRACKS_TOOLS,
            )
        }
        compose.waitForIdle()
        compose.runOnUiThread { controllers.openTracks("sax solo", "drums") }
        compose.waitForIdle()
        compose.onNodeWithTag("tracks_export").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("export_confirm").assertIsDisplayed()
        captureScreenRoboImage("build/outputs/roborazzi/tracks_export_$size.png")
    }

    private fun tracksLeave(size: String) =
        captureTracks("tracks_leave_$size", waveform = null, dialog = true, whole = emptyList()) { _, controllers ->
            controllers.openTracks("sax solo", "drums")
            controllers.tracks.leave()
        }

    private fun tracksOpen(size: String) =
        captureTracks("tracks_open_$size", waveform = null, dialog = true, whole = emptyList()) { _, controllers ->
            controllers.openTracks("sax solo", "drums")
            controllers.tracks.open(controllers.named("voice"))
        }

    // Autotune (007, AC20).

    private val panelOfAutotune = listOf("autotune_switch", "autotune_key", "autotune_done", "autotune_strength")

    /** C major, sung with vibrato: where each note begins and ends, in parts of the recording, and its pitch. */
    private val phrase = listOf(
        Sung(0.02, 0.16, 60.3, 0.3), Sung(0.18, 0.34, 62.4, 0.4), Sung(0.37, 0.50, 59.2, 0.2),
        Sung(0.52, 0.68, 64.3, 0.4), Sung(0.69, 0.82, 61.3, 0.3), Sung(0.85, 0.97, 62.1, 0.2),
    )

    private class Sung(val from: Double, val to: Double, val midi: Double, val vibrato: Double)

    private fun phraseOf(frames: Long): PitchMap {
        val marks = mutableListOf<Double>()
        val pitches = mutableListOf<Float>()
        val notes = phrase.map { note ->
            val first = marks.size
            // A mark every 10 ms, a vibrato of 5 a second.
            var frame = (note.from * frames).toLong()
            while (frame < (note.to * frames).toLong()) {
                marks.add(frame.toDouble())
                pitches.add((note.midi + note.vibrato * sin(2 * PI * marks.size / 20)).toFloat())
                frame += 480
            }
            FoundNote(first, marks.size, note.midi, joined = false)
        }
        val seconds = frames / 48_000.0
        return PitchMap(48_000, frames, marks.toDoubleArray(), pitches.toFloatArray(), notes, seconds, seconds)
    }

    private fun sing(app: TestApp) {
        app.tracking.formats.forEach { (file, format) -> app.pitch.maps[file] = phraseOf(format.numFrames) }
    }

    private fun tracksAutotune(size: String) = captureTracks(
        "tracks_autotune_$size",
        whole = listOf("tracks_back", "tracks_info", "navigator") + panelOfAutotune,
        drawing = "notes",
        tuned = true,
    ) { app, controllers ->
        sing(app)
        controllers.openTracks("sax solo")
        controllers.tracks.openAutotune(440f)
    }

    private fun tracksNoNote(size: String) = captureTracks(
        "tracks_no_note_$size", whole = listOf("tracks_back", "tracks_info", "navigator") + panelOfAutotune,
    ) { app, controllers ->
        // 42 s at 48 kHz, as the guitar.
        app.tracking.formats.keys.forEach {
            app.pitch.maps[it] = pitchMap(recordedFrames = app.tracking.formats.getValue(it).numFrames, midis = emptyList())
        }
        controllers.openTracks()
        controllers.tracks.openAutotune(440f)
    }

    private fun tracksFinding(size: String) {
        val (app, controllers) = tracksApp()
        compose.setContent {
            MuffledDuckApp(
                ToolContext(app.audio, app.store, controllers), onRequestMicPermission = {}, initialToolId = "edit",
                tools = TRACKS_TOOLS,
            )
        }
        compose.waitForIdle()
        app.pitch.steps = 10
        app.pitch.onStep = { step ->
            if (step == 4) {
                letGo.await(30, TimeUnit.SECONDS)
            }
        }
        compose.runOnUiThread {
            controllers.openTracks()
            controllers.tracks.openAutotune(440f)
        }
        compose.waitUntil(5000) { controllers.tracks.state.value.finding == 40 }
        compose.waitForIdle()
        for (tag in listOf("tracks_info", "autotune_done", "navigator")) {
            assertWhole(tag)
        }
        captureRoot("tracks_finding_$size")
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun tracksKey(size: String) {
        val (app, controllers) = tracksApp()
        sing(app)
        app.store.update { it.copy(instrument = Instrument.TenorSax) }
        compose.setContent {
            MuffledDuckApp(
                ToolContext(app.audio, app.store, controllers), onRequestMicPermission = {}, initialToolId = "edit",
                tools = TRACKS_TOOLS,
            )
        }
        compose.waitForIdle()
        compose.runOnUiThread { controllers.openTracks() }
        compose.runOnUiThread { controllers.tracks.openAutotune(440f) }
        compose.waitUntil(5000) {
            val state = controllers.tracks.state.value
            state.finding == null && state.current?.autotune != null
        }
        compose.runOnUiThread { controllers.tracks.setKey(MusicalKey(0, minor = false), 440f) }
        compose.onNodeWithTag("autotune_key").performClick()
        compose.waitForIdle()
        for (tag in listOf("key_ok", "key_cancel")) {
            compose.onNodeWithTag(tag).assertIsDisplayed()
        }
        captureScreenRoboImage("build/outputs/roborazzi/tracks_key_$size.png")
    }

    private fun tracksAutotuneLargeText(size: String) =
        captureTracks("tracks_autotune_large_text_$size", waveform = null, largeText = true, tuned = true) { app, controllers ->
            sing(app)
            controllers.openTracks("sax solo")
            controllers.tracks.openAutotune(440f)
        }

    // The notes (007, part 2, AC32).

    private val panelOfNotes = listOf(
        "notes_lower", "notes_name", "notes_higher", "notes_automatic", "notes_original", "tracks_unselect",
        "autotune_done",
    )

    /** Of note [index] of [phrase], in frames of the voice, of 12 s. */
    private fun rangeOf(index: Int) =
        FrameRange((phrase[index].from * 576_000).toLong(), (phrase[index].to * 576_000).toLong())

    /**
     * The voice with its notes in C major: the second placed by hand, a semitone up, the third left as played, the
     * others automatic. Then [then].
     */
    private fun captureNotes(
        file: String,
        panel: List<String> = panelOfAutotune,
        largeText: Boolean = false,
        then: (TracksController) -> Unit = {},
    ) = captureTracks(
        file,
        waveform = if (largeText) null else 120f,
        largeText = largeText,
        whole = if (largeText) emptyList() else listOf("tracks_back", "tracks_info", "navigator") + panel,
        drawing = "notes",
        tuned = true,
        after = { controllers ->
            val tracks = controllers.tracks
            tracks.setKey(MusicalKey(0, minor = false), 440f)
            tracks.select(rangeOf(1))
            tracks.moveNotes(1)
            tracks.select(rangeOf(2))
            tracks.originalNotes()
            tracks.removeSelection()
            tracks.tap(TICKS_PER_SECOND.toLong())
            then(tracks)
        },
    ) { app, controllers ->
        sing(app)
        controllers.tracks.open(controllers.named("voice"))
        controllers.tracks.openAutotune(440f)
    }

    private fun tracksNotes(size: String) = captureNotes("tracks_notes_$size")

    private fun tracksNotesOne(size: String) =
        captureNotes("tracks_notes_one_$size", panelOfNotes) { it.select(rangeOf(1)) }

    private fun tracksNotesSeveral(size: String) = captureNotes("tracks_notes_several_$size", panelOfNotes) {
        it.select(FrameRange(rangeOf(1).first, rangeOf(3).end))
    }

    private fun tracksNotesZoomed(size: String) = captureNotes("tracks_notes_zoomed_$size", panelOfNotes) {
        it.select(rangeOf(1))
        it.show(FrameRange(2L * TICKS_PER_SECOND, 6L * TICKS_PER_SECOND))
    }

    private fun tracksNotesOff(size: String) = captureNotes("tracks_notes_off_$size") { it.setAutotune(false, 440f) }

    private fun tracksNotesLargeText(size: String) =
        captureNotes("tracks_notes_large_text_$size", largeText = true) { it.select(rangeOf(1)) }

    /** The button of a track whose autotune is on is filled, with the controls closed. */
    private fun tracksAutotuneOn(size: String) =
        captureTracks("tracks_autotune_on_$size", tuned = true, after = { it.tracks.closeAutotune() }) { app, controllers ->
            sing(app)
            controllers.tracks.open(controllers.named("voice"))
            controllers.tracks.openAutotune(440f)
        }

    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksNotesSmallPortrait() = tracksNotes("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksNotesSmallLandscape() = tracksNotes("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksNotesOneSmallPortrait() = tracksNotesOne("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksNotesOneSmallLandscape() = tracksNotesOne("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksNotesSeveralSmallPortrait() = tracksNotesSeveral("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksNotesSeveralSmallLandscape() = tracksNotesSeveral("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksNotesZoomedSmallPortrait() = tracksNotesZoomed("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksNotesZoomedSmallLandscape() = tracksNotesZoomed("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksNotesOffSmallPortrait() = tracksNotesOff("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksNotesOffSmallLandscape() = tracksNotesOff("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksNotesLargeTextSmallPortrait() = tracksNotesLargeText("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksNotesLargeTextSmallLandscape() = tracksNotesLargeText("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksAutotuneOnSmallPortrait() = tracksAutotuneOn("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksAutotuneOnSmallLandscape() = tracksAutotuneOn("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksAutotuneSmallPortrait() = tracksAutotune("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksAutotuneSmallLandscape() = tracksAutotune("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksNoNoteSmallPortrait() = tracksNoNote("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksNoNoteSmallLandscape() = tracksNoNote("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksFindingSmallPortrait() = tracksFinding("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksFindingSmallLandscape() = tracksFinding("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksKeySmallPortrait() = tracksKey("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksKeySmallLandscape() = tracksKey("small_landscape")
    @Test @Config(qualifiers = RecordToolTest.SMALL_PORTRAIT)
    fun tracksAutotuneLargeTextSmallPortrait() = tracksAutotuneLargeText("small_portrait")
    @Test @Config(qualifiers = RecordToolTest.SMALL_LANDSCAPE)
    fun tracksAutotuneLargeTextSmallLandscape() = tracksAutotuneLargeText("small_landscape")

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

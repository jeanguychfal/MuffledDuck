package com.muffledduck.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.muffledduck.app.createRecordController
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.edit.ImportPhase
import com.muffledduck.app.edit.ImportStep
import com.muffledduck.app.edit.PartlyRead
import com.muffledduck.app.pc.KeepStateAcrossLayouts
import com.muffledduck.app.fakes.FakePickedSound
import com.muffledduck.app.fakes.HandDispatcher
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.settings.Settings
import com.muffledduck.app.settings.ThemeMode
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.ui.edit.LocalPickSound
import com.muffledduck.app.ui.edit.projectDetails
import com.muffledduck.app.edit.EditKind
import com.muffledduck.app.projects.ProjectEntry
import com.muffledduck.app.tracks.Question
import com.muffledduck.app.tracks.Answer
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertArrayEquals
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val RATE = 48_000

/** The Edit tab in the whole app: its first screen in its states, and what leads to and from the window. */
@OptIn(ExperimentalTestApi::class)
class EditTabTest {
    private val app = TestApp(Settings(theme = ThemeMode.Dark))

    /** The work of the engine waits while true. */
    private var held = false
    private val waiting = mutableListOf<Runnable>()

    private val engineThread = object : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            if (held) {
                waiting.add(block)
            } else {
                block.run()
            }
        }
    }

    /** Where the import is decoded: at once, unless a test holds it in the middle on a thread of its own. */
    private var importThread: CoroutineDispatcher = Dispatchers.Unconfined

    private val importDispatcher = object : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            if (importThread === Dispatchers.Unconfined) {
                block.run()
            } else {
                importThread.dispatch(context, block)
            }
        }
    }

    private val record: RecordController = createRecordController(
        app.audio, app.recorder, app.folder, app.calls, app.player, FakeRecordingSharer(),
        CoroutineScope(Dispatchers.Unconfined), engineThread, postToMain = { it() },
        previewFile = app.preview,
        importEngine = app.importing, importCopies = app.importCopies, importDispatcher = importDispatcher,
        trackEngine = app.tracking,
    )
    private val tracks = record.tracks
    private val state: TracksState get() = tracks.state.value
    private val context = ToolContext(app.audio, app.store, record)

    private var width by mutableStateOf(1000)
    private var height by mutableStateOf(640)
    private var picks = 0
    private val keptOn = mutableListOf<Boolean>()

    private val letGo = CountDownLatch(1)

    @After
    fun release() {
        letGo.countDown()
    }

    /** A recording; the later, the newer. */
    private fun add(name: String, age: Int = 0, durationMs: Long? = 3000) {
        val file = File(app.folder, "$name.wav")
        FakeRecorderEngine.writeWav(file, durationMs)
        file.setLastModified(1_700_000_000_000 + age * 1000L)
    }

    private fun onTheApp(
        windowWidth: Int = 1000,
        windowHeight: Int = 640,
        tool: String = "edit",
        takes: List<String> = listOf("take", "guitar_E2"),
        fontScale: Float = 1f,
        block: DesktopComposeUiTest.() -> Unit,
    ) = runDesktopComposeUiTest(windowWidth, windowHeight) {
        width = windowWidth
        height = windowHeight
        takes.forEachIndexed { age, name -> add(name, age) }
        record.start()
        setContent {
            val density = Density(LocalDensity.current.density, fontScale)
            CompositionLocalProvider(LocalPickSound provides { picks++ }, LocalDensity provides density) {
                AppShell(
                    context, width, height, onRequestMicPermission = {}, initialToolId = tool,
                    onKeepScreenOn = { keptOn.add(it) },
                )
            }
        }
        waitForIdle()
        block()
    }

    private fun releaseTheEngine() {
        held = false
        while (waiting.isNotEmpty()) {
            waiting.removeAt(0).run()
        }
    }

    private fun DesktopComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    private fun DesktopComposeUiTest.gone(vararg tags: String) {
        for (tag in tags) {
            onNodeWithTag(tag).assertDoesNotExist()
        }
    }

    private fun DesktopComposeUiTest.enabled(vararg tags: String) {
        for (tag in tags) {
            onNodeWithTag(tag).assertIsEnabled()
        }
    }

    private fun DesktopComposeUiTest.disabled(vararg tags: String) {
        for (tag in tags) {
            onNodeWithTag(tag).assertIsNotEnabled()
        }
    }

    private fun DesktopComposeUiTest.text(tag: String, text: String) {
        onNodeWithTag(tag).assertTextEquals(text)
    }

    private fun DesktopComposeUiTest.top(tag: String) = onNodeWithTag(tag).getBoundsInRoot().top

    private fun names() = record.recordings.value!!.map { it.name }

    /** A selection and an edit on the current track, so that there is something to lose. */
    private fun DesktopComposeUiTest.fadeIn() {
        tracks.select(FrameRange(96_000, 240_000))
        waitForIdle()
        click("tracks_fade_in")
    }

    private fun DesktopComposeUiTest.takeStarts() {
        record.record()
        app.recorder.hear(1000)
        record.pollOnce(0)
        waitForIdle()
    }

    private fun recording(name: String) = record.recordings.value!!.single { it.name == name }

    private fun openNames() = state.tracks.map { it.recording.name }

    /** An import that stays at step 5 of 10, on a thread of its own, until [letGo]. */
    private fun DesktopComposeUiTest.importToTheMiddle() {
        app.importing.steps = 10
        app.importing.onStep = { step ->
            if (step == 5) {
                letGo.await(10, TimeUnit.SECONDS)
            }
        }
        importThread = Dispatchers.IO
        record.importer.start(FakePickedSound())
        waitFor("the import is not at 40%") { record.importer.state.value.progress == 0.4f }
        waitForIdle()
    }

    private fun DesktopComposeUiTest.finishTheImport() {
        letGo.countDown()
        waitFor("the import does not end") { record.importer.state.value.phase == ImportPhase.Idle }
        waitForIdle()
    }

    // The first screen

    @Test
    fun theFirstScreenHasTheImportAndTheRecordingsInTheOrderOfTheRecordTab() = onTheApp {
        onNodeWithTag("import_button").assertTextEquals("Browse…")
        text("import_hint", "WAV, MP3 or FLAC, up to 31 minutes. A mono copy is added to your recordings.")
        text("edit_footer", "Play, rename or delete them in the Record tab.")
        enabled("import_button", "edit_row_take", "edit_row_guitar_E2")
        gone("tracks", "mix_sounds", "import_error", "edit_blocked", "import_progress", "edit_cannot_open")
        assertEquals(listOf("guitar_E2", "take"), names())
        assertTrue(top("edit_row_guitar_E2") < top("edit_row_take"))
        click("import_button")
        assertEquals(1, picks)
    }

    @Test
    fun withoutRecordingsItSaysSo() = onTheApp(takes = emptyList()) {
        onNodeWithTag("edit_list").assertIsDisplayed()
        onNodeWithTag("edit_list").performScrollToNode(hasText("No recordings yet."))
        enabled("import_button")
    }

    @Test
    fun aRowSaysWhatATapDoes() = onTheApp {
        onNodeWithTag("edit_row_take").assertContentDescriptionEquals("Edit take, 0:03")
        // Said once: the texts of the row are not read again.
        assertFalse(SemanticsProperties.Text in onNodeWithTag("edit_row_take").fetchSemanticsNode().config)
    }

    @Test
    fun aRowWithoutALengthSaysItsNameOnly() = onTheApp(takes = emptyList()) {
        add("broken", durationMs = null)
        record.start()
        waitForIdle()
        onNodeWithTag("edit_row_broken").assertContentDescriptionEquals("Edit broken")
    }

    // AC2

    @Test
    fun aTapOnARowOpensTheWindowAndBackReturns() = onTheApp {
        click("edit_row_take")
        onNodeWithTag("tracks").assertIsDisplayed()
        text("current_name", "take")
        gone("edit_list", "import_button")
        click("tracks_back")
        onNodeWithTag("edit_list").assertIsDisplayed()
        click("edit_row_take")
        fadeIn()
        click("tracks_back")
        click("question_close")
        onNodeWithTag("edit_list").assertIsDisplayed()
        assertEquals(listOf("guitar_E2", "take"), names())
    }

    @Test
    fun aRecordingThatCannotBeOpenedIsNamedInRedOnTheFirstScreen() = onTheApp {
        app.tracking.unreadable.add(recording("take").file)
        click("edit_row_take")
        gone("tracks")
        text("edit_cannot_open", "take cannot be opened.")
        click("edit_row_guitar_E2")
        text("current_name", "guitar_E2")
        click("tracks_back")
        gone("edit_cannot_open")
    }

    // Import

    @Test
    fun anImportShowsItsNameItsProgressAndCancel() = onTheApp {
        importToTheMiddle()
        text("import_name", "Importing sax solo…")
        onNodeWithTag("import_progress").assertContentDescriptionEquals("Importing sax solo, 40 percent")
        enabled("import_cancel")
        disabled("edit_row_take", "edit_row_guitar_E2")
        gone("import_button", "import_hint", "import_error")
        click("import_cancel")
        enabled("import_button", "edit_row_take")
        gone("import_name", "import_progress", "import_cancel", "import_error")
        assertEquals(listOf("guitar_E2", "take"), names())
    }

    @Test
    fun beforeTheNameAndTheLengthAreKnownTheBarHasNeither() = onTheApp {
        importThread = HandDispatcher()
        record.importer.start(FakePickedSound())
        waitForIdle()
        text("import_name", "Importing…")
        onNodeWithTag("import_progress").assertContentDescriptionEquals("Importing")
    }

    @Test
    fun aFileWhoseLengthIsNotKnownHasABarWithItsNameOnly() = onTheApp {
        app.importing.progressKnown = false
        app.importing.steps = 10
        app.importing.onStep = { step ->
            if (step == 5) {
                letGo.await(10, TimeUnit.SECONDS)
            }
        }
        importThread = Dispatchers.IO
        record.importer.start(FakePickedSound())
        waitFor("the import does not start") {
            record.importer.state.value.name != null && app.importing.stepped == 5
        }
        waitForIdle()
        text("import_name", "Importing sax solo…")
        onNodeWithTag("import_progress").assertContentDescriptionEquals("Importing sax solo")
    }

    @Test
    fun cancelIsDisabledWhileTheCopyIsAdded() = onTheApp {
        app.importing.onClose = { held = true }
        record.importer.start(FakePickedSound())
        waitForIdle()
        assertEquals(ImportPhase.Adding, record.importer.state.value.phase)
        disabled("import_cancel", "edit_row_take")
    }

    // AC22

    @Test
    fun aCompleteImportOpensTheWindowAndItsCopyIsFirstInBothLists() = onTheApp {
        record.importer.start(FakePickedSound())
        waitForIdle()
        text("current_name", "sax solo")
        click("tracks_back")
        assertEquals("sax solo", names().first())
        assertTrue(top("edit_row_sax solo") < top("edit_row_guitar_E2"))
        click("nav_record")
        onNodeWithTag("recording_sax solo").assertIsDisplayed()
    }

    @Test
    fun anImportFromThePickerIsTickedThere() = onTheApp {
        click("edit_row_take")
        click("tracks_add")
        record.importer.start(FakePickedSound())
        waitForIdle()
        onNodeWithTag("pick_sax solo").assertIsOn()
        assertEquals(listOf("take"), openNames())
        click("picker_add")
        assertEquals(listOf("take", "sax solo"), openNames())
    }

    @Test
    fun anImportThatEndsWithTracksOpenAndNoPickerOnlyAddsToTheRecordings() = onTheApp {
        click("edit_row_take")
        fadeIn()
        record.importer.start(FakePickedSound())
        waitForIdle()
        assertEquals("sax solo", names().first())
        assertEquals(listOf("take"), openNames())
        gone("question_open", "picker")
    }

    // AC20

    @Test
    fun anImportGoesOnInAnotherTabAndASmallerWindowAndTheUserStaysThere() = onTheApp {
        importToTheMiddle()
        click("nav_tuner")
        width = 360
        height = 480
        waitForIdle()
        finishTheImport()
        onNodeWithTag("tool_tuner").assertIsDisplayed()
        click("nav_edit")
        text("current_name", "sax solo")
    }

    // AC18

    @Test
    fun eachProblemHasItsTextAndStaysUntilARecordingIsOpened() = onTheApp {
        val problems = listOf(
            ImportStep.NotASound to "This file cannot be imported. Choose a WAV, MP3 or FLAC sound.",
            ImportStep.TooLong to "This sound is too long. The limit is 31 minutes.",
            ImportStep.NotSaved to "Could not be saved. Check the free space.",
        )
        for ((end, message) in problems) {
            app.importing.end = end
            record.importer.start(FakePickedSound())
            waitForIdle()
            text("import_error", message)
            enabled("import_button")
        }
        click("nav_tuner")
        click("nav_edit")
        onNodeWithTag("import_error").assertIsDisplayed()
        click("edit_row_take")
        click("tracks_back")
        gone("import_error")
        assertEquals(listOf("guitar_E2", "take"), names())
    }

    // AC28

    @Test
    fun aPartlyReadFileSaysWhatCouldBeReadAndItsCopyIsFirst() = onTheApp(360, 480, takes = (1..12).map { "take $it" }) {
        // The list is at its end: it goes back to the top to show the copy.
        onNodeWithTag("edit_list").performScrollToNode(hasTestTag("edit_row_take 1"))
        app.importing.partlyRead = PartlyRead(11_241_600, 11_520_000, RATE)
        record.importer.start(FakePickedSound())
        waitForIdle()
        text("import_error", "Only a part of this file could be read: 3:54.20 of 4:00.00. It is in your recordings.")
        gone("tracks")
        onNodeWithTag("edit_row_sax solo").assertIsDisplayed()
        click("edit_row_sax solo")
        text("current_name", "sax solo")
        click("tracks_back")
        gone("import_error")
    }

    // AC11, AC12

    @Test
    fun recordDuringAnImportStopsItAndTheFirstScreenWaitsForTheTake() = onTheApp {
        importToTheMiddle()
        click("nav_record")
        click("record_button")
        click("nav_edit")
        text("import_error", "The import stopped because a recording started.")
        text("edit_blocked", "Stop recording to edit.")
        disabled("import_button", "edit_row_take", "edit_row_guitar_E2")
        onNodeWithTag("record_strip").assertIsDisplayed()
        record.interrupt()
        waitForIdle()
        gone("edit_blocked")
        enabled("import_button", "edit_row_take")
        assertEquals(listOf("guitar_E2", "take"), names())
    }

    // Very large text on a small phone: the import takes half of the height at most, and the list keeps the rest.

    private fun partlyReadInLargeText(block: DesktopComposeUiTest.() -> Unit) = onTheApp(360, 640, fontScale = 2f) {
        app.importing.partlyRead = PartlyRead(11_241_600, 11_520_000, RATE)
        record.importer.start(FakePickedSound())
        waitForIdle()
        block()
    }

    private fun DesktopComposeUiTest.assertTheListHasHalf() {
        val tab = onNodeWithTag("edit_home").getBoundsInRoot()
        val list = onNodeWithTag("edit_list").getBoundsInRoot()
        assertTrue("$list in $tab", list.bottom - list.top >= 40.dp)
        // Above the list: the import's half at most, and the list's title, on two lines in this text size.
        assertTrue("$list in $tab", list.top - tab.top <= (tab.bottom - tab.top) / 2 + 100.dp)
        onNodeWithTag("edit_row_sax solo").assertIsDisplayed()
        onNodeWithTag("import_error").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun withVeryLargeTextTheCopyThatWasPartlyReadCanStillBeTapped() = partlyReadInLargeText {
        assertTheListHasHalf()
        click("edit_row_sax solo")
        text("current_name", "sax solo")
    }

    @Test
    fun withVeryLargeTextTheListKeepsItsHalfDuringATake() = partlyReadInLargeText {
        record.record()
        app.recorder.hear(1000)
        record.pollOnce(0)
        waitForIdle()
        assertTheListHasHalf()
        onNodeWithTag("edit_blocked").performScrollTo().assertIsDisplayed()
    }

    // AC29

    @Test
    fun theScreenStaysOnDuringAnImport() = onTheApp {
        assertEquals(listOf(false), keptOn)
        importToTheMiddle()
        assertEquals(listOf(false, true), keptOn)
        finishTheImport()
        assertEquals(listOf(false, true, false), keptOn)
    }

    @Test
    fun theScreenStaysOnFromPlayThroughThePreparationUntilAPause() = onTheApp {
        click("edit_row_take")
        fadeIn()
        assertEquals(listOf(false), keptOn)
        held = true
        click("play_take")
        assertFalse("still being written", app.player.playing)
        assertEquals(listOf(false, true), keptOn)
        releaseTheEngine()
        waitForIdle()
        assertTrue(app.player.playing)
        assertEquals("on all along", listOf(false, true), keptOn)
        click("play_take")
        assertEquals(listOf(false, true, false), keptOn)
    }

    // AC5

    @Test
    fun theEditTabUsesNoMicrophoneAndShowsNoBanner() = onTheApp(tool = "tuner") {
        assertTrue(app.tuner.running)
        click("nav_edit")
        assertFalse(app.tuner.running)
        app.audio.setMicPermission(false)
        waitForIdle()
        gone("mic_banner")
        click("edit_row_take")
        gone("mic_banner")
        assertFalse(app.tuner.running)
        click("nav_tuner")
        onNodeWithTag("mic_banner").assertIsDisplayed()
    }

    @Test
    fun aRecordingOpensWithoutTheMicrophoneStartingAlsoDuringAPlaybackOfTheList() = onTheApp(tool = "record") {
        click("play_take")
        assertTrue(app.player.playing)
        val starts = app.tuner.startCount
        click("menu_take")
        click("menu_edit")
        assertFalse(app.tuner.running)
        assertEquals(starts, app.tuner.startCount)
    }

    @Test
    fun leavingTheTabPausesTheTracksAndGivesUpAPreparation() = onTheApp {
        click("edit_row_take")
        click("play_take")
        assertTrue(app.player.playing)
        click("nav_tuner")
        assertFalse(app.player.playing)
        assertFalse(state.playing)
        click("nav_edit")
        assertFalse("it never restarts by itself", app.player.playing)
        fadeIn()
        held = true
        click("play_take")
        assertTrue(state.playing)
        click("nav_record")
        assertFalse(state.playing)
        releaseTheEngine()
        waitForIdle()
        assertFalse(app.player.playing)
    }

    // The menu of the Record tab: AC7, AC8, AC30 to AC32.

    private fun DesktopComposeUiTest.editFromTheList(name: String) {
        click("menu_$name")
        click("menu_edit")
    }

    @Test
    fun editOnARecordingThatIsATrackOnlyChangesTheTab() = onTheApp(tool = "record") {
        editFromTheList("take")
        fadeIn()
        click("zoom_in")
        val before = state
        click("nav_record")
        editFromTheList("take")
        onNodeWithTag("tool_edit").assertIsDisplayed()
        gone("question_open")
        assertEquals(before, state)
    }

    @Test
    fun editReplacesOneTrackWithNothingToLose() = onTheApp(tool = "record") {
        editFromTheList("take")
        click("nav_record")
        editFromTheList("guitar_E2")
        gone("question_open")
        assertEquals(listOf("guitar_E2"), openNames())
    }

    @Test
    fun editOfAnotherRecordingAsksInTheEditTabAndTheQuestionSurvivesAResize() = onTheApp(tool = "record") {
        editFromTheList("take")
        fadeIn()
        click("nav_record")
        editFromTheList("guitar_E2")
        onNodeWithTag("tool_edit").assertIsDisplayed()
        val question = "Tracks are open. Add guitar_E2 to them, or close them? What was not exported is lost."
        onNode(hasText(question)).assertIsDisplayed()
        width = 360
        height = 480
        waitForIdle()
        onNodeWithTag("layout_portrait").assertExists()
        click("question_cancel")
        assertEquals(listOf("take"), openNames())

        click("nav_record")
        editFromTheList("guitar_E2")
        width = 1000
        height = 640
        waitForIdle()
        click("question_add")
        assertEquals(listOf("take", "guitar_E2"), openNames())
        click("tracks_back")
        click("question_close")
        onNodeWithTag("edit_list").assertIsDisplayed()
    }

    // AC29

    @Test
    fun theMenuOfATrackCannotRenameOrDeleteItAlsoWhileUndoCanBringItBack() = onTheApp(tool = "record") {
        fun assertKept() {
            click("nav_record")
            click("menu_guitar_E2")
            text("menu_open_note", "Open in the Edit tab")
            enabled("menu_edit", "menu_share")
            disabled("menu_rename", "menu_delete")
            assertTrue("Edit is first", top("menu_edit") < top("menu_open_note"))
            assertTrue(top("menu_open_note") < top("menu_rename"))
        }
        editFromTheList("take")
        tracks.openPicker()
        tracks.toggle(recording("guitar_E2"))
        tracks.addPicked()
        waitForIdle()
        assertKept()
        // Edit leads back to it.
        click("menu_edit")
        click("tracks_remove")
        assertKept()
        // It is no track now, and Undo would be lost: Edit asks first.
        click("menu_edit")
        click("question_cancel")
        click("tracks_back")
        click("question_close")
        click("nav_record")
        click("menu_guitar_E2")
        gone("menu_open_note")
        enabled("menu_rename", "menu_delete")
    }

    @Test
    fun editIsDisabledDuringAnImportAlsoWhileTheMenuIsOpen() = onTheApp(tool = "record") {
        click("menu_take")
        enabled("menu_edit")
        importToTheMiddle()
        disabled("menu_edit")
        enabled("menu_rename", "menu_delete")
        click("menu_edit")
        onNodeWithTag("tool_record").assertIsDisplayed()
        assertEquals(emptyList<String>(), openNames())
        assertTrue("refused, the microphone runs as before", app.tuner.running)
        finishTheImport()
        // The window has the copy; the user stays here.
        assertEquals(listOf("sax solo"), openNames())
        onNodeWithTag("tool_record").assertIsDisplayed()
    }

    /** A tap that reaches the item before the menu is drawn disabled: what Edit does is checked again. */
    @Test
    fun aTapOnEditIsCheckedAgain() = onTheApp(tool = "record") {
        click("menu_take")
        val tap = onNodeWithTag("menu_edit").fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        importThread = HandDispatcher()
        record.importer.start(FakePickedSound())
        runOnIdle { tap() }
        waitForIdle()
        onNodeWithTag("tool_record").assertIsDisplayed()
        assertEquals(emptyList<String>(), openNames())
    }

    @Test
    fun editIsDisabledWhileTheTracksAreExported() = onTheApp(tool = "record") {
        editFromTheList("take")
        held = true
        click("tracks_export")
        click("export_confirm")
        click("nav_record")
        click("menu_guitar_E2")
        disabled("menu_edit")
        // The item follows, with the menu open.
        releaseTheEngine()
        waitForIdle()
        enabled("menu_edit")
    }

    // AC4

    private fun allShownAt(windowWidth: Int, windowHeight: Int) = onTheApp(windowWidth, windowHeight) {
        for (tag in listOf("nav_tuner", "nav_spectrum", "nav_record", "nav_edit", "nav_piano", "nav_settings")) {
            onNodeWithTag(tag).assertIsDisplayed()
        }
        val controls = listOf(
            "import_button", "import_hint", "edit_list", "edit_row_guitar_E2", "edit_row_take", "edit_footer",
        )
        for (tag in controls) {
            onNodeWithTag(tag).assertIsDisplayed()
            val node = onNodeWithTag(tag).fetchSemanticsNode()
            assertEquals("$tag is cut off", node.size.height.toFloat(), node.boundsInRoot.height, 1f)
        }
    }

    @Test
    fun theTabsAndTheFirstScreenAreShownInTheWindowAsItStarts() = allShownAt(1000, 640)

    @Test
    fun theTabsAndTheFirstScreenAreShownInTheSmallestWindow() = allShownAt(360, 480)

    // Pictures

    /** Printed as in ScreensTest, to be looked at in the log. */
    private fun DesktopComposeUiTest.print(name: String) {
        waitForIdle()
        val bytes = ByteArrayOutputStream()
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", bytes)
        println("SCREENSHOT edit_$name ${Base64.getEncoder().encodeToString(bytes.toByteArray())}")
    }

    private fun picturesAt(windowWidth: Int, windowHeight: Int) = onTheApp(windowWidth, windowHeight) {
        val size = "${windowWidth}x$windowHeight"
        print("first_$size")
        app.tracking.unreadable.add(recording("take").file)
        click("edit_row_take")
        print("cannot_open_$size")
        app.importing.partlyRead = PartlyRead(11_241_600, 11_520_000, RATE)
        record.importer.start(FakePickedSound())
        print("partly_read_$size")
        app.importing.partlyRead = null
        importToTheMiddle()
        print("importing_$size")
    }

    @Test
    fun picturesInTheWindowAsItStarts() = picturesAt(1000, 640)

    @Test
    fun picturesInTheSmallestWindow() = picturesAt(360, 480)
}

private const val MB = 1_000_000L

/** The first screen with projects and unsaved work (006): what is saved is made by the real controller and store. */
@OptIn(ExperimentalTestApi::class)
class EditTabProjectsTest {
    private val shown = mutableListOf<File>()

    private class Setup(val pc: Boolean, shown: MutableList<File>) {
        val app = TestApp(
            Settings(theme = ThemeMode.Dark), withProjects = true,
            showFolder = if (pc) ({ folder: File -> shown.add(folder) }) else null,
        )
    }

    private var width by mutableStateOf(360)
    private var height by mutableStateOf(640)
    private lateinit var app: TestApp
    private lateinit var record: RecordController
    private val tracks get() = record.tracks
    private val state: TracksState get() = tracks.state.value

    private val importThread = HandDispatcher()

    /** The work of the engine waits while true. */
    private var held = false
    private val queued = mutableListOf<Runnable>()
    private val engineThread = object : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            if (held) {
                queued.add(block)
            } else {
                block.run()
            }
        }
    }

    private fun DesktopComposeUiTest.releaseTheEngine() {
        held = false
        while (queued.isNotEmpty()) {
            queued.removeAt(0).run()
        }
        waitForIdle()
    }

    /** [bytes]: the size of the file, in zeros before its length in ms, which the fake still reads. */
    private fun addRecording(name: String, age: Int = 0, bytes: Int = 0) {
        val file = File(app.folder, "$name.wav")
        file.writeText("38000".padStart(bytes, '0'))
        file.setLastModified(1_700_000_000_000 - age * 1000L)
    }

    /** The same recordings, each of [bytes]. */
    private fun recordingsOf(bytes: Int) {
        listOf("sax solo", "guitar_E2", "drums").forEachIndexed { age, name -> addRecording(name, age, bytes) }
        app.record.start()
    }

    private fun recording(of: RecordController, name: String) = of.recordings.value!!.single { it.name == name }

    /** Saves the project [name] with the sounds [sounds], as a user would, and closes it. */
    private fun save(name: String, vararg sounds: String) {
        Thread.sleep(3) // the list is in the order of the saves
        val seeding = app.record.tracks
        open(sounds.toList())
        seeding.save()
        seeding.saveNamed(name)
        assertEquals(name, seeding.state.value.project)
        seeding.leave()
        assertTrue(seeding.state.value.tracks.isEmpty())
    }

    private fun open(sounds: List<String>) {
        val seeding = app.record.tracks
        seeding.open(recording(app.record, sounds.first()))
        if (sounds.size > 1) {
            seeding.openPicker()
            sounds.drop(1).forEach { seeding.toggle(recording(app.record, it)) }
            seeding.addPicked()
        }
    }

    /** A fade that is not saved, written in the safety copy, as when the app is left. The window stays with [app]. */
    private fun leaveUnsaved(project: String? = null, vararg sounds: String) {
        val seeding = app.record.tracks
        if (project != null) {
            seeding.openProject(project)
        } else {
            open(sounds.toList())
        }
        seeding.select(FrameRange(0, 96_000))
        seeding.apply(EditKind.FadeIn)
        app.record.setForeground(false)
        assertTrue(app.record.awaitSafetyCopy(5000))
        assertTrue(app.safety.length() > 0)
    }

    private fun projectFile(name: String) = File(File(app.projects, name), "project.muffledduck")

    /** The recordings, newest first: sax solo, guitar_E2, drums. [seed] saves what the screen is to find. */
    private fun onTheFirstScreen(
        windowWidth: Int = 360,
        windowHeight: Int = 640,
        pc: Boolean = false,
        fontScale: Float = 1f,
        recordings: List<String> = listOf("sax solo", "guitar_E2", "drums"),
        seed: () -> Unit = {},
        block: DesktopComposeUiTest.() -> Unit,
    ) = runDesktopComposeUiTest(windowWidth, windowHeight) {
        width = windowWidth
        height = windowHeight
        app = Setup(pc, shown).app
        recordings.forEachIndexed { age, name -> addRecording(name, age) }
        app.record.start()
        seed()
        record = createRecordController(
            app.audio, app.recorder, app.folder, app.calls, app.player, FakeRecordingSharer(),
            CoroutineScope(Dispatchers.Unconfined), engineThread, postToMain = { it() },
            previewFile = app.preview,
            importEngine = app.importing, importCopies = app.importCopies, importDispatcher = importThread,
            trackEngine = app.tracking,
            projectsFolder = app.projects, safetyFile = app.safety,
            showFolder = if (pc) ({ folder: File -> shown.add(folder) }) else null,
        )
        record.start()
        show(ToolContext(app.audio, app.store, record), fontScale)
        block()
    }

    private fun DesktopComposeUiTest.show(context: ToolContext, fontScale: Float) {
        setContent {
            val density = Density(LocalDensity.current.density, fontScale)
            CompositionLocalProvider(LocalDensity provides density) {
                // As the PC app and, by recreating it, the phone: only what is saved survives a change of layout.
                KeepStateAcrossLayouts(toolLayoutFor(width, height)) {
                    AppShell(context, width, height, onRequestMicPermission = {}, initialToolId = "edit")
                }
            }
        }
        waitForIdle()
    }

    private fun DesktopComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    private fun DesktopComposeUiTest.gone(vararg tags: String) {
        tags.forEach { onNodeWithTag(it).assertDoesNotExist() }
    }

    private fun DesktopComposeUiTest.enabled(vararg tags: String) {
        tags.forEach { onNodeWithTag(it).assertIsEnabled() }
    }

    private fun DesktopComposeUiTest.disabled(vararg tags: String) {
        tags.forEach { onNodeWithTag(it).assertIsNotEnabled() }
    }

    /** The text of the node [tag], or of the texts in it. */
    private fun DesktopComposeUiTest.says(text: String) {
        onNode(hasText(text)).assertIsDisplayed()
    }

    private fun DesktopComposeUiTest.spoken(tag: String, label: String) {
        onNodeWithTag(tag).assertContentDescriptionEquals(label)
    }

    private fun DesktopComposeUiTest.scrollTo(tag: String) {
        onNodeWithTag("edit_list").performScrollToNode(hasTestTag(tag))
        waitForIdle()
    }

    private fun DesktopComposeUiTest.top(tag: String) = onNodeWithTag(tag).getBoundsInRoot().top

    private fun projectNames() = record.projects.state.value.projects!!.map { it.name }

    private fun DesktopComposeUiTest.menu(project: String) {
        click("project_menu_$project")
    }

    private fun DesktopComposeUiTest.takeStarts() {
        record.record()
        app.recorder.hear(1000)
        record.pollOnce(0)
        waitForIdle()
    }

    private fun DesktopComposeUiTest.pixels(): IntArray {
        val map = onRoot().captureToImage().toPixelMap()
        return IntArray(map.width * map.height) { map[it % map.width, it / map.width].hashCode() }
    }

    // AC1

    @Test
    fun withoutAProjectOrUnsavedWorkTheScreenIsThatOfToday() {
        for ((w, h) in listOf(360 to 640, 640 to 360)) {
            var today = IntArray(0)
            runDesktopComposeUiTest(w, h) {
                width = w
                height = h
                val plain = TestApp(Settings(theme = ThemeMode.Dark))
                app = plain
                listOf("sax solo", "guitar_E2", "drums").forEachIndexed { age, name -> addRecording(name, age) }
                record = plain.record
                record.start()
                show(plain.context, 1f)
                today = pixels()
            }
            for (pc in listOf(false, true)) {
                onTheFirstScreen(w, h, pc) {
                    gone("unsaved_card", "projects_title", "projects_footer", "projects_show_all", "projects_problem")
                    assertArrayEquals("$w x $h", today, pixels())
                }
            }
        }
    }

    // AC26

    private val four = {
        save("Lesson 4", "drums")
        save("Old", "drums")
        save("Blues in E", "guitar_E2")
        save("Jam", "guitar_E2", "sax solo", "drums")
    }

    @Test
    fun theThreeProjectsSavedLastAreAboveTheRecordingsAndShowAllGivesTheOthers() = onTheFirstScreen(seed = four) {
        says("Projects")
        spoken("project_Jam", "Open project Jam, 3 tracks")
        spoken("project_Blues in E", "Open project Blues in E, 1 track")
        assertTrue(top("project_Jam") < top("project_Blues in E"))
        assertTrue(top("project_Blues in E") < top("project_Old"))
        gone("project_Lesson 4")
        onNodeWithTag("projects_show_all").assertTextEquals("Show all 4")
        scrollTo("edit_row_sax solo")
        assertTrue(top("projects_show_all") < top("edit_row_sax solo"))
        says("Recordings: tap one to edit")
        click("projects_show_all")
        scrollTo("project_Lesson 4")
        onNodeWithTag("project_Lesson 4").assertIsDisplayed()
        gone("projects_show_all")
        width = 640
        height = 360
        waitForIdle()
        scrollTo("project_Lesson 4")
        onNodeWithTag("project_Lesson 4").assertIsDisplayed()
    }

    @Test
    fun aRowShowsItsTracksAndTheSizeOfItsFiles() = onTheFirstScreen(seed = {
        recordingsOf(12 * MB.toInt())
        save("Jam", "guitar_E2", "sax solo")
    }) {
        assertEquals("2 tracks · 24.0 MB", projectDetails(record.projects.state.value.projects!!.single()))
    }

    @Test
    fun withThreeProjectsThereIsNoShowAll() = onTheFirstScreen(seed = {
        save("A", "drums")
        save("B", "drums")
        save("C", "drums")
    }) {
        gone("projects_show_all")
    }

    @Test
    fun projectsThatComeWhileTheListIsAtItsTopAreSeen() = onTheFirstScreen {
        gone("projects_title")
        val entry = ProjectEntry("Jam", File(app.projects, "Jam"), MB, 1, 1, listOf("drums"), emptyList(), true)
        record.projects.changed(listOf(entry))
        waitForIdle()
        onNodeWithTag("projects_title").assertIsDisplayed()
        onNodeWithTag("project_Jam").assertIsDisplayed()
    }

    @Test
    fun aTapOnAProjectOpensIt() = onTheFirstScreen(seed = { save("Jam", "guitar_E2", "sax solo") }) {
        click("project_Jam")
        onNodeWithTag("tracks").assertIsDisplayed()
        assertEquals("Jam", state.project)
        // The four edit tools and the panel are those of every window.
        onNodeWithTag("tracks_panel").assertExists()
        tracks.select(FrameRange(0, 96_000))
        waitForIdle()
        for (tag in listOf("tracks_trim", "tracks_cut", "tracks_fade_in", "tracks_fade_out")) {
            onNodeWithTag(tag).assertExists()
        }
        click("tracks_back")
        onNodeWithTag("project_Jam").assertIsDisplayed()
    }

    @Test
    fun underTheListItSaysWhereProjectsStayOnThePhone() = onTheFirstScreen(seed = { save("Jam", "drums") }) {
        // At the end of the list: kept in sight, the two lines would leave a low screen no list.
        scrollTo("projects_footer")
        onNodeWithTag("projects_footer").assertTextEquals("Uninstalling the app deletes projects and recordings.")
        onNodeWithTag("edit_footer").assertIsDisplayed()
    }

    @Test
    fun underTheListItSaysTheFolderOnThePc() = onTheFirstScreen(1000, 640, pc = true, seed = { save("Jam", "drums") }) {
        scrollTo("projects_footer")
        onNodeWithTag("projects_footer").assertTextEquals("Projects are in ${app.projects.path}.")
    }

    // The menu of a project

    @Test
    fun theMenuOfAProjectOnThePhone() = onTheFirstScreen(seed = { save("Jam", "guitar_E2") }) {
        spoken("project_menu_Jam", "More actions for Jam")
        menu("Jam")
        enabled("project_rename", "project_delete")
        // Every sound is used.
        disabled("project_remove_unused")
        gone("project_show_folder", "project_menu_note", "project_delete_note")
    }

    @Test
    fun showInFolderOpensTheFolderOnThePc() = onTheFirstScreen(1000, 640, pc = true, seed = { save("Jam", "drums") }) {
        menu("Jam")
        click("project_show_folder")
        assertEquals(listOf(File(app.projects, "Jam")), shown)
        gone("project_rename")
    }

    @Test
    fun renameRefusesAUsedOrReservedNameAndKeepsTheTypedOneAcrossARotation() = onTheFirstScreen(seed = {
        save("Blues", "drums")
        save("Jam", "guitar_E2")
    }) {
        menu("Jam")
        click("project_rename")
        onNodeWithTag("rename_field").performTextClearance()
        onNodeWithTag("rename_field").performTextInput("blues")
        waitForIdle()
        onNodeWithTag("rename_problem", useUnmergedTree = true).assertTextEquals("Another project has this name.")
        disabled("rename_save")
        onNodeWithTag("rename_field").performTextClearance()
        onNodeWithTag("rename_field").performTextInput("CON")
        waitForIdle()
        onNodeWithTag("rename_problem", useUnmergedTree = true)
            .assertTextEquals("Windows reserves this name. Choose another.")
        disabled("rename_save")
        onNodeWithTag("rename_field").performTextClearance()
        onNodeWithTag("rename_field").performTextInput("Jam 2")
        width = 640
        height = 360
        waitForIdle()
        onNodeWithTag("layout_landscape").assertExists()
        onNodeWithTag("rename_field").assertTextEquals("Jam 2")
        click("rename_save")
        gone("rename_dialog")
        assertEquals(listOf("Jam 2", "Blues"), projectNames())
        onNodeWithTag("project_Jam 2").assertIsDisplayed()
    }

    @Test
    fun aRenameThatFailsIsSaidUnderTheList() = onTheFirstScreen(seed = {
        save("Jam", "drums")
        File(app.projects, "Taken").mkdirs()
        File(File(app.projects, "Taken"), "something").writeText("x")
    }) {
        menu("Jam")
        click("project_rename")
        onNodeWithTag("rename_field").performTextClearance()
        onNodeWithTag("rename_field").performTextInput("Taken")
        click("rename_save")
        onNodeWithTag("projects_problem")
            .assertTextEquals("The project could not be changed. Another program may be using its files.")
        assertEquals(listOf("Jam"), projectNames())
    }

    // AC23

    @Test
    fun deleteNamesTheSoundsAndRemovesNoRecording() = onTheFirstScreen(seed = { save("Jam", "guitar_E2", "sax solo") }) {
        menu("Jam")
        click("project_delete")
        onNodeWithTag("project_delete_text").assertTextEquals(
            "Delete Jam and its 2 sounds? guitar_E2, sax solo. This frees 0.0 MB. Your recordings stay. " +
                "This cannot be undone.",
        )
        width = 640
        height = 360
        waitForIdle()
        click("project_delete_cancel")
        gone("project_delete_dialog")
        assertEquals(listOf("Jam"), projectNames())
        menu("Jam")
        click("project_delete")
        click("project_delete_confirm")
        gone("project_delete_dialog", "project_Jam", "projects_title", "projects_footer")
        assertEquals(3, record.recordings.value!!.size)
    }

    @Test
    fun onThePcDeleteSaysThatOtherFilesStay() = onTheFirstScreen(pc = true, seed = { save("Jam", "drums") }) {
        menu("Jam")
        click("project_delete")
        onNodeWithTag("project_delete_text").assertTextEquals(
            "Delete Jam and its sound? drums. This frees 0.0 MB. Your recordings stay. This cannot be undone. " +
                "Other files in its folder stay.",
        )
    }

    private val damaged = {
        save("Jam", "drums")
        projectFile("Jam").writeText("not a project")
    }

    @Test
    fun aDamagedProjectShowsItsSizeOnlyAndOnThePhoneDeletesAll() = onTheFirstScreen(seed = damaged) {
        assertEquals("0.0 MB", projectDetails(record.projects.state.value.projects!!.single()))
        menu("Jam")
        disabled("project_remove_unused")
        enabled("project_rename", "project_delete")
        click("project_delete")
        onNodeWithTag("project_delete_text").assertTextEquals(
            "Delete Jam and everything in it? This frees 0.0 MB. Your recordings stay. This cannot be undone.",
        )
    }

    @Test
    fun aDamagedProjectCannotBeDeletedOnThePcAndSaysWhatToDo() = onTheFirstScreen(pc = true, seed = damaged) {
        menu("Jam")
        disabled("project_delete", "project_remove_unused")
        enabled("project_show_folder")
        onNodeWithTag("project_delete_note", useUnmergedTree = true).assertTextEquals("Delete its folder in Windows.")
    }

    // AC22

    @Test
    fun removeUnusedSoundsNamesThemAndRemovesThem() = onTheFirstScreen(seed = {
        save("Jam", "guitar_E2", "sax solo", "drums")
        val seeding = app.record.tracks
        seeding.openProject("Jam")
        seeding.remove(seeding.state.value.tracks[2].id)
        seeding.remove(seeding.state.value.tracks[1].id)
        seeding.save()
        seeding.leave()
    }) {
        menu("Jam")
        click("project_remove_unused")
        onNodeWithTag("remove_unused_text").assertTextEquals(
            "Remove 2 sounds that no track uses? sax solo, drums. This frees 0.0 MB and cannot be undone.",
        )
        click("remove_unused_confirm")
        gone("remove_unused_dialog")
        assertEquals(listOf("guitar_E2"), record.projects.state.value.projects!!.single().sounds)
        menu("Jam")
        disabled("project_remove_unused")
    }

    // Unsaved work

    private val unsaved = {
        save("Jam", "guitar_E2", "sax solo")
        save("Blues", "drums")
        leaveUnsaved("Jam")
    }

    @Test
    fun unsavedWorkIsFirstAndContinueOpensItAsItWas() = onTheFirstScreen(seed = unsaved) {
        onNodeWithTag("unsaved_text").assertTextEquals("Not saved: Jam, 2 tracks")
        assertTrue(top("unsaved_card") < top("projects_title"))
        click("unsaved_continue")
        onNodeWithTag("tracks").assertIsDisplayed()
        assertEquals("Jam", state.project)
        assertTrue(state.unsaved)
    }

    @Test
    fun continueForgetsWhatTheLastImportSaid() = onTheFirstScreen(seed = unsaved) {
        app.importing.end = ImportStep.NotASound
        record.importer.start(FakePickedSound())
        importThread.runNext()
        waitForIdle()
        onNodeWithTag("import_error").assertExists()
        click("unsaved_continue")
        assertEquals(null, record.importer.state.value.problem)
    }

    @Test
    fun workWithoutAProjectHasTheNameOfItsFirstTrack() = onTheFirstScreen(seed = { leaveUnsaved(null, "guitar_E2") }) {
        onNodeWithTag("unsaved_text").assertTextEquals("Not saved: guitar_E2, 1 track")
        gone("projects_title", "projects_footer")
        says("Recordings: tap one to edit")
    }

    @Test
    fun discardAsksFirstAndKeepsTheLastSave() = onTheFirstScreen(seed = unsaved) {
        click("unsaved_discard")
        says("Discard the unsaved work? This cannot be undone.")
        width = 640
        height = 360
        waitForIdle()
        click("discard_cancel")
        onNodeWithTag("unsaved_card").assertIsDisplayed()
        click("unsaved_discard")
        click("discard_confirm")
        gone("unsaved_card", "discard_dialog")
        onNodeWithTag("project_Jam").assertIsDisplayed()
    }

    @Test
    fun aProjectThatTheWorkNeedsCannotBeChangedAndSaysWhy() = onTheFirstScreen(seed = unsaved) {
        menu("Jam")
        onNodeWithTag("project_menu_note", useUnmergedTree = true)
            .assertTextEquals("Continue or discard its unsaved work first.")
        disabled("project_rename", "project_delete", "project_remove_unused")
    }

    @Test
    fun openingSomethingElseAsksAndCancelKeepsTheWork() = onTheFirstScreen(seed = unsaved) {
        click("project_Blues")
        says("Unsaved work is waiting. Continue it, or discard it and open Blues?")
        width = 640
        height = 360
        waitForIdle()
        click("question_cancel")
        gone("question_open", "tracks")
        onNodeWithTag("unsaved_card").assertIsDisplayed()
        scrollTo("edit_row_drums")
        click("edit_row_drums")
        says("Unsaved work is waiting. Continue it, or discard it and open drums?")
        click("question_discard")
        onNodeWithTag("tracks").assertIsDisplayed()
        assertEquals(listOf("drums"), state.tracks.map { it.recording.name })
    }

    @Test
    fun anImportWhileWorkWaitsAsksOnTheFirstScreen() = onTheFirstScreen(seed = unsaved) {
        tracks.imported(recording(record, "drums"))
        waitForIdle()
        says("Unsaved work is waiting. Continue it, or discard it and open drums?")
        click("question_continue")
        assertEquals("Jam", state.project)
    }

    @Test
    fun theMenuOfARecordingThatTheWorkNeedsSaysSo() = onTheFirstScreen(seed = { leaveUnsaved(null, "guitar_E2") }) {
        click("nav_record")
        click("menu_guitar_E2")
        onNodeWithTag("menu_open_note").assertTextEquals("Unsaved work needs it.")
        disabled("menu_rename", "menu_delete")
    }

    // The other questions and messages without a window

    @Test
    fun aDamagedProjectOffersItsSounds() = onTheFirstScreen(seed = damaged) {
        click("project_Jam")
        says(
            "Jam is damaged. Open all the sound files of its folder, without their places and edits? Jam does not " +
                "change. Save makes a new project.",
        )
        click("question_cancel")
        gone("tracks", "question_open")
        click("project_Jam")
        click("question_sounds")
        onNodeWithTag("tracks").assertIsDisplayed()
    }

    @Test
    fun aNewerProjectAndAProjectThatIsGoneSaySo() = onTheFirstScreen(seed = {
        save("New", "drums")
        save("Gone", "drums")
        val file = projectFile("New")
        file.writeText(file.readText().replaceFirst("version=1", "version=99"))
    }) {
        click("project_New")
        onNodeWithTag("edit_problem")
            .assertTextEquals("New was saved by a newer version of the app. Update the app to open it.")
        File(app.projects, "Gone").deleteRecursively()
        click("project_Gone")
        onNodeWithTag("edit_cannot_open").assertTextEquals("Gone cannot be opened.")
    }

    /** Saves, then closes, with a sound of the project gone: the window that would say so is closed. */
    private fun DesktopComposeUiTest.saveAndCloseWithASoundGone() {
        assertTrue(File(File(app.projects, "Jam"), "drums.wav").delete())
        click("project_Jam")
        tracks.select(FrameRange(0, 96_000))
        tracks.apply(EditKind.FadeIn)
        tracks.leave()
        tracks.answer(Answer.Save)
        waitForIdle()
    }

    @Test
    fun whatASaveBeforeAClosingSaidIsOnTheFirstScreen() =
        onTheFirstScreen(seed = { save("Jam", "guitar_E2", "drums") }) {
            saveAndCloseWithASoundGone()
            gone("tracks")
            onNodeWithTag("edit_saved").assertTextEquals("Saved in Jam.")
            onNodeWithTag("edit_problem").assertTextEquals("drums can no longer be read. Remove it.")
            onNodeWithTag("project_Jam").assertIsDisplayed()
            menu("Jam")
            click("project_rename")
            onNodeWithTag("rename_field").performTextClearance()
            onNodeWithTag("rename_field").performTextInput("Jam 2")
            click("rename_save")
            gone("edit_saved", "edit_problem")
        }

    @Test
    fun theMessageOfASaveGoesAtARemovalAndAtADelete() {
        for (remove in listOf(true, false)) {
            onTheFirstScreen(seed = {
                save("Jam", "guitar_E2", "sax solo", "drums")
                val seeding = app.record.tracks
                seeding.openProject("Jam")
                seeding.remove(seeding.state.value.tracks[1].id)
                seeding.save()
                seeding.leave()
            }) {
                saveAndCloseWithASoundGone()
                onNodeWithTag("edit_saved").assertIsDisplayed()
                menu("Jam")
                click(if (remove) "project_remove_unused" else "project_delete")
                click(if (remove) "remove_unused_confirm" else "project_delete_confirm")
                gone("edit_saved", "edit_problem")
            }
        }
    }

    @Test
    fun rowsAndMenusWaitWhileTheListIsChanged() = onTheFirstScreen(seed = {
        save("Blues", "drums")
        save("Jam", "guitar_E2")
    }) {
        held = true
        record.projects.rename(record.projects.state.value.projects!!.single { it.name == "Blues" }, "Rock")
        waitForIdle()
        disabled("project_Jam", "project_menu_Jam", "project_Blues", "project_menu_Blues")
        releaseTheEngine()
        enabled("project_Jam", "project_menu_Jam", "project_Rock", "project_menu_Rock")
    }

    // 005: Edit in the menu of a recording

    @Test
    fun editInAMenuLeftOpenAcrossASaveIsEnabledAgain() = onTheFirstScreen(seed = { save("Jam", "guitar_E2") }) {
        click("project_Jam")
        tracks.select(FrameRange(0, 96_000))
        tracks.apply(EditKind.FadeIn)
        held = true
        tracks.save()
        waitForIdle()
        assertTrue(state.saving)
        click("nav_record")
        click("menu_drums")
        disabled("menu_edit")
        releaseTheEngine()
        enabled("menu_edit")
    }

    // A take and an import

    @Test
    fun duringATakeAllWaitsAndTheDialogsClose() = onTheFirstScreen(seed = unsaved) {
        menu("Blues")
        click("project_delete")
        takeStarts()
        gone("project_delete_dialog")
        disabled("project_Blues", "project_menu_Blues", "unsaved_continue", "unsaved_discard")
        record.interrupt()
        waitForIdle()
        gone("project_delete_dialog")
        // The take is new: the list went to the recordings, to show it.
        scrollTo("project_menu_Blues")
        enabled("project_Blues", "project_menu_Blues")
        scrollTo("unsaved_card")
        enabled("unsaved_continue", "unsaved_discard")
        click("unsaved_discard")
        takeStarts()
        gone("discard_dialog")
    }

    @Test
    fun duringAnImportTheProjectsWait() = onTheFirstScreen(seed = unsaved) {
        record.importer.start(FakePickedSound())
        waitForIdle()
        disabled("project_Blues", "project_menu_Blues", "unsaved_continue", "unsaved_discard")
    }

    // Sizes

    private fun DesktopComposeUiTest.target(tag: String) {
        // The whole of the layout, where Material leaves the room around a lower button that takes the touch too. At
        // density 1, a pixel is a dp.
        val layout = onNodeWithTag(tag).fetchSemanticsNode().layoutInfo
        if (layout.width < 48 || layout.height < 48) {
            println("TARGET $tag ${layout.width} x ${layout.height}")
        }
        assertTrue(tag, layout.width >= 48 && layout.height >= 48)
    }

    private val long = "A very long name of a project that goes on and on 2026"

    @Test
    fun targetsAre48dpAndALongNameLeavesTheMenuInSight() = onTheFirstScreen(seed = {
        save(long, "guitar_E2")
        save("B", "drums")
        save("C", "drums")
        save("D", "drums")
        leaveUnsaved(long)
    }) {
        for ((w, h) in listOf(360 to 640, 640 to 360)) {
            width = w
            height = h
            waitForIdle()
            for (tag in listOf("unsaved_continue", "unsaved_discard")) {
                scrollTo("unsaved_card")
                target(tag)
            }
            for (tag in listOf("project_B", "project_menu_B", "projects_show_all")) {
                scrollTo(tag)
                target(tag)
            }
        }
        click("projects_show_all")
        scrollTo("project_menu_$long")
        onNodeWithTag("project_menu_$long").assertIsDisplayed()
        target("project_menu_$long")
    }

    @Test
    fun withVeryLargeTextEverythingCanStillBeReached() = onTheFirstScreen(fontScale = 2f, seed = unsaved) {
        for (tag in listOf("unsaved_continue", "unsaved_discard", "project_menu_Jam", "edit_row_drums")) {
            scrollTo(tag)
            onNodeWithTag(tag).assertIsDisplayed()
        }
    }

    private fun DesktopComposeUiTest.part(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).getBoundsInRoot()

    private fun DesktopComposeUiTest.assertDetailsUnderTheName(name: String, under: Boolean) {
        scrollTo("project_$name")
        val title = part("project_name_$name")
        val details = part("project_details_$name")
        assertEquals("$name $title $details", under, details.top >= title.bottom - 1.dp)
    }

    @Test
    fun inLandscapeAShortNameHasItsDetailsBeside() =
        onTheFirstScreen(640, 360, seed = { save("Jam", "guitar_E2") }) { assertDetailsUnderTheName("Jam", false) }

    @Test
    fun inLandscapeWithVeryLargeTextANameKeepsAReadableWidth() = onTheFirstScreen(640, 360, fontScale = 2f, seed = {
        save(long, "drums")
        save("Blues in E", "guitar_E2", "sax solo", "drums")
    }) {
        for (name in listOf("Blues in E", long)) {
            assertDetailsUnderTheName(name, true)
            val title = part("project_name_$name")
            assertTrue("$name $title", title.right - title.left >= 100.dp)
        }
        // On lines, as a long name of a recording.
        val title = part("project_name_$long")
        assertTrue("$title", title.bottom - title.top >= 60.dp)
    }

    @Test
    fun discardAndContinueDoNotTouchWhenTheyWrap() = onTheFirstScreen(fontScale = 2f, seed = unsaved) {
        scrollTo("unsaved_card")
        val discard = onNodeWithTag("unsaved_discard").getBoundsInRoot()
        val goOn = onNodeWithTag("unsaved_continue").getBoundsInRoot()
        assertTrue("$discard $goOn", goOn.top - discard.bottom >= 4.dp)
    }

    // Pictures

    private fun DesktopComposeUiTest.print(name: String) {
        waitForIdle()
        val bytes = ByteArrayOutputStream()
        val dialog = onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty()
        val popup = onAllNodes(isPopup()).fetchSemanticsNodes().isNotEmpty()
        val node = when {
            dialog -> onNode(isDialog())
            popup -> onNode(isPopup())
            else -> onRoot()
        }
        ImageIO.write(node.captureToImage().toAwtImage(), "png", bytes)
        println("SCREENSHOT edit_$name ${Base64.getEncoder().encodeToString(bytes.toByteArray())}")
    }

    private val pictured = {
        recordingsOf(5_500_000)
        save("Lesson 4", "drums")
        save("Old", "drums")
        save("Blues in E", "guitar_E2", "sax solo")
        save("Jam", "guitar_E2", "sax solo", "drums")
    }

    private fun picturesAt(windowWidth: Int, windowHeight: Int, pc: Boolean = false, fontScale: Float = 1f) {
        val size = "${windowWidth}x$windowHeight" + if (fontScale > 1f) "_large" else ""
        onTheFirstScreen(windowWidth, windowHeight, pc, fontScale, seed = pictured) {
            print("projects_$size")
            menu("Jam")
            print("project_menu_$size")
            click("project_delete")
            print("delete_project_$size")
            click("project_delete_cancel")
        }
        onTheFirstScreen(windowWidth, windowHeight, pc, fontScale, seed = { pictured(); leaveUnsaved("Jam") }) {
            print("unsaved_$size")
            menu("Jam")
            print("locked_menu_$size")
        }
    }

    @Test
    fun picturesOfThePhone() = picturesAt(360, 640)

    @Test
    fun picturesInLandscape() = picturesAt(640, 360)

    @Test
    fun picturesInTheWindowOfThePc() = picturesAt(1000, 640, pc = true)

    @Test
    fun picturesWithLargeText() = picturesAt(360, 640, fontScale = 2f)

    @Test
    fun picturesInLandscapeWithLargeText() = onTheFirstScreen(640, 360, fontScale = 2f, seed = pictured) {
        print("projects_640x360_large")
        scrollTo("project_Blues in E")
        print("projects_640x360_large_next")
    }

    @Test
    fun picturesOfTheMessagesAndOfWhatWaits() {
        onTheFirstScreen(seed = { save("Jam", "guitar_E2", "drums") }) {
            saveAndCloseWithASoundGone()
            print("saved_and_missing")
        }
        onTheFirstScreen(seed = pictured) {
            val file = projectFile("Jam")
            file.writeText(file.readText().replaceFirst("version=1", "version=99"))
            click("project_Jam")
            print("newer")
            File(app.projects, "Blues in E").deleteRecursively()
            click("project_Blues in E")
            print("cannot_open")
        }
        onTheFirstScreen(seed = { pictured(); leaveUnsaved("Jam") }) {
            takeStarts()
            print("take")
        }
        onTheFirstScreen(seed = pictured) {
            click("projects_show_all")
            print("show_all")
        }
        onTheFirstScreen(seed = { leaveUnsaved(null, "guitar_E2") }) {
            print("unsaved_without_project")
            click("nav_record")
            click("menu_guitar_E2")
            print("recording_needed")
        }
    }

    @Test
    fun picturesOfTheQuestions() {
        onTheFirstScreen(seed = { pictured(); leaveUnsaved("Jam") }) {
            scrollTo("project_Blues in E")
            click("project_Blues in E")
            print("work_waits")
            click("question_cancel")
            scrollTo("unsaved_card")
            click("unsaved_discard")
            print("discard")
        }
        onTheFirstScreen(seed = {
            pictured()
            projectFile("Jam").writeText("not a project")
        }) {
            print("damaged_row")
            click("project_Jam")
            print("damaged_question")
        }
        onTheFirstScreen(pc = true, seed = damaged) {
            menu("Jam")
            print("damaged_menu_pc")
        }
        onTheFirstScreen(seed = {
            save("Jam", "guitar_E2", "sax solo", "drums")
            val seeding = app.record.tracks
            seeding.openProject("Jam")
            seeding.remove(seeding.state.value.tracks[2].id)
            seeding.save()
            seeding.leave()
        }) {
            menu("Jam")
            click("project_remove_unused")
            print("remove_unused")
            click("remove_unused_cancel")
            menu("Jam")
            click("project_rename")
            print("rename")
        }
    }
}

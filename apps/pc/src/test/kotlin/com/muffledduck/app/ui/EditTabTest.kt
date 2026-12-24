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
import com.muffledduck.app.fakes.FakePickedSound
import com.muffledduck.app.fakes.HandDispatcher
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.record.RecordController
import com.muffledduck.app.record.TakePhase
import com.muffledduck.app.settings.Settings
import com.muffledduck.app.settings.ThemeMode
import com.muffledduck.app.ui.edit.LocalPickSound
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val RATE = 48_000

/** The Edit tab in the whole app: its first screen in its states, and what leads to and from the editor. */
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
        editEngine = app.editing, previewFile = app.preview,
        importEngine = app.importing, importCopies = app.importCopies, importDispatcher = importDispatcher,
    )
    private val editor = record.editor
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

    private fun DesktopComposeUiTest.select(first: Long, end: Long) {
        editor.select(FrameRange(first, end))
        waitForIdle()
    }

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
        waitUntil(timeoutMillis = 5000) { record.importer.state.value.progress == 0.4f }
        waitForIdle()
    }

    private fun DesktopComposeUiTest.finishTheImport() {
        letGo.countDown()
        waitUntil(timeoutMillis = 5000) { record.importer.state.value.phase == ImportPhase.Idle }
        waitForIdle()
    }

    // The first screen

    @Test
    fun theFirstScreenHasTheImportAndTheRecordingsInTheOrderOfTheRecordTab() = onTheApp {
        onNodeWithTag("import_button").assertTextEquals("Import a sound")
        text("import_hint", "WAV, MP3 or FLAC, up to 31 minutes. A mono copy is added to your recordings.")
        text("edit_footer", "Play, rename or delete them in the Record tab.")
        onNodeWithTag("mix_sounds").assertTextEquals("Mix sounds")
        enabled("import_button", "mix_sounds", "edit_row_take", "edit_row_guitar_E2")
        gone("editor", "import_error", "edit_blocked", "import_progress")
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

    // AC6

    @Test
    fun aTapOnARowOpensTheEditorAndBackReturns() = onTheApp {
        click("edit_row_take")
        text("editor_name", "take")
        gone("edit_list", "import_button")
        click("editor_back")
        onNodeWithTag("edit_list").assertIsDisplayed()
        click("edit_row_take")
        select(96_000, 240_000)
        click("edit_trim")
        click("editor_back")
        click("discard_confirm")
        onNodeWithTag("edit_list").assertIsDisplayed()
        assertEquals(listOf("guitar_E2", "take"), names())
    }

    // Import

    @Test
    fun anImportShowsItsNameItsProgressAndCancel() = onTheApp {
        importToTheMiddle()
        text("import_name", "Importing sax solo…")
        onNodeWithTag("import_progress").assertContentDescriptionEquals("Importing sax solo, 40 percent")
        enabled("import_cancel")
        disabled("edit_row_take", "edit_row_guitar_E2")
        gone("import_button", "mix_sounds", "import_hint", "import_error")
        click("import_cancel")
        enabled("import_button", "mix_sounds", "edit_row_take")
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
        waitUntil(timeoutMillis = 5000) { record.importer.state.value.name != null && app.importing.stepped == 5 }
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

    // AC16

    @Test
    fun aCompleteImportOpensTheEditorAndItsCopyIsFirstInBothLists() = onTheApp {
        record.importer.start(FakePickedSound())
        waitForIdle()
        text("editor_name", "sax solo")
        click("editor_back")
        assertEquals("sax solo", names().first())
        assertTrue(top("edit_row_sax solo") < top("edit_row_guitar_E2"))
        click("nav_record")
        onNodeWithTag("recording_sax solo").assertIsDisplayed()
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
        text("editor_name", "sax solo")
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
        click("editor_back")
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
        gone("editor")
        onNodeWithTag("edit_row_sax solo").assertIsDisplayed()
        click("edit_row_sax solo")
        text("editor_name", "sax solo")
        click("editor_back")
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
        disabled("import_button", "mix_sounds", "edit_row_take", "edit_row_guitar_E2")
        onNodeWithTag("record_strip").assertIsDisplayed()
        record.interrupt()
        waitForIdle()
        gone("edit_blocked")
        enabled("import_button", "edit_row_take")
        assertEquals(listOf("guitar_E2", "take"), names())
    }

    @Test
    fun duringATakeTheEditorCanOnlyBeLookedAt() = onTheApp {
        click("edit_row_take")
        select(96_000, 240_000)
        click("edit_trim")
        select(48_000, 96_000)
        click("zoom_in")
        record.record()
        app.recorder.hear(1000)
        record.pollOnce(0)
        waitForIdle()
        assertEquals(TakePhase.Recording, record.state.value.phase)
        text("editor_info", "Stop recording to edit.")
        disabled(
            "waveform", "overview", "editor_back", "editor_save", "play_take", "zoom_in", "zoom_out", "edit_undo", "edit_trim",
            "edit_cut",            "edit_fade_in", "edit_fade_out",
        )
        onNodeWithTag("waveform").assertIsDisplayed()
        val before = editor.state.value
        click("record_strip_stop")
        waitForIdle()
        enabled("waveform", "overview", "editor_back", "editor_save", "play_take", "zoom_out", "edit_undo", "edit_trim")
        text("editor_info", "Selected 0:01.00 to 0:02.00")
        assertEquals(before!!.copy(blocked = false), editor.state.value)
    }

    @Test
    fun theWaveformsAreDisabledWhileAnEditIsWorkedOut() = onTheApp {
        click("edit_row_take")
        select(96_000, 240_000)
        enabled("waveform", "overview")
        held = true
        click("edit_trim")
        disabled("waveform", "overview")
        releaseTheEngine()
        waitForIdle()
        enabled("waveform", "overview")
    }

    @Test
    fun anEditorThatIsOpeningSaysThatTheTakeMustBeStopped() = onTheApp {
        // The opening stays where it is; the take, asked for later, does not wait for it.
        held = true
        click("edit_row_take")
        held = false
        gone("editor_info")
        record.record()
        app.recorder.hear(1000)
        record.pollOnce(0)
        waitForIdle()
        onNodeWithTag("editor_opening").assertIsDisplayed()
        text("editor_info", "Stop recording to edit.")
    }

    @Test
    fun anUnavailableEditorSaysThatTheTakeMustBeStopped() = onTheApp {
        app.editing.canOpen = false
        click("edit_row_take")
        onNodeWithTag("editor_unavailable").assertIsDisplayed()
        gone("editor_info")
        record.record()
        app.recorder.hear(1000)
        record.pollOnce(0)
        waitForIdle()
        text("editor_info", "Stop recording to edit.")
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
        text("editor_name", "sax solo")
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
    fun leavingTheTabPausesTheEditor() = onTheApp {
        click("edit_row_take")
        click("play_take")
        assertTrue(app.player.playing)
        click("nav_tuner")
        assertFalse(app.player.playing)
        assertFalse(editor.state.value!!.playing)
    }

    // The menu of the Record tab: AC7, AC8, AC30 to AC32.

    private fun DesktopComposeUiTest.editFromTheList(name: String) {
        click("menu_$name")
        click("menu_edit")
    }

    @Test
    fun editOnTheOpenRecordingOnlyChangesTheTab() = onTheApp(tool = "record") {
        editFromTheList("take")
        select(96_000, 240_000)
        click("edit_fade_in")
        click("zoom_in")
        val before = editor.state.value
        click("nav_record")
        editFromTheList("take")
        onNodeWithTag("tool_edit").assertIsDisplayed()
        gone("discard_dialog")
        assertEquals(before, editor.state.value)
    }

    @Test
    fun editOfAnotherRecordingAsksInTheEditTabAndTheQuestionSurvivesAResize() = onTheApp(tool = "record") {
        editFromTheList("take")
        select(96_000, 240_000)
        click("edit_fade_in")
        val before = editor.state.value
        click("nav_record")
        editFromTheList("guitar_E2")
        onNodeWithTag("tool_edit").assertIsDisplayed()
        onNodeWithTag("discard_dialog").assertIsDisplayed()
        onNode(hasText("Discard the changes to take?")).assertIsDisplayed()
        width = 360
        height = 480
        waitForIdle()
        onNodeWithTag("layout_portrait").assertExists()
        click("discard_cancel")
        assertEquals(before, editor.state.value)
        // Forgotten: leaving now leads to the first screen.
        click("editor_back")
        click("discard_confirm")
        onNodeWithTag("edit_list").assertIsDisplayed()

        click("edit_row_take")
        select(96_000, 240_000)
        click("edit_fade_in")
        click("nav_record")
        editFromTheList("guitar_E2")
        width = 1000
        height = 640
        waitForIdle()
        click("discard_confirm")
        text("editor_name", "guitar_E2")
    }

    @Test
    fun theMenuOfTheOpenRecordingCannotRenameOrDeleteIt() = onTheApp(tool = "record") {
        editFromTheList("take")
        click("nav_record")
        click("menu_take")
        text("menu_open_note", "Open in the Edit tab")
        enabled("menu_edit", "menu_share")
        disabled("menu_rename", "menu_delete")
        assertTrue("Edit is first", top("menu_edit") < top("menu_open_note"))
        assertTrue(top("menu_open_note") < top("menu_rename"))
        // Edit leads back to it.
        click("menu_edit")
        click("editor_back")
        click("nav_record")
        click("menu_take")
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
        assertNull(editor.state.value)
        assertTrue("refused, the microphone runs as before", app.tuner.running)
        finishTheImport()
        // The editor opened with the copy; the user stays here.
        assertNotNull(editor.state.value)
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
        assertNull(editor.state.value)
    }

    @Test
    fun editIsDisabledWhileTheEditorSaves() = onTheApp(tool = "record") {
        editFromTheList("take")
        select(96_000, 240_000)
        click("edit_fade_out")
        held = true
        click("editor_save")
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
            "import_button", "mix_sounds", "import_hint", "edit_list", "edit_row_guitar_E2", "edit_row_take", "edit_footer",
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

package com.muffledduck.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.muffledduck.app.fakes.FakeBeatEngine
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeTrackEngine
import com.muffledduck.app.fakes.pitchMap
import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.NoteFix
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.model.TimeLine
import com.muffledduck.app.pc.KeepStateAcrossLayouts
import com.muffledduck.app.projects.Disk
import com.muffledduck.app.projects.Place
import com.muffledduck.app.projects.ProjectDocument
import com.muffledduck.app.projects.ProjectText
import com.muffledduck.app.projects.ReadText
import com.muffledduck.app.projects.SavedSection
import com.muffledduck.app.projects.SavedTrack
import com.muffledduck.app.projects.SoundRef
import com.muffledduck.app.projects.SystemDisk
import com.muffledduck.app.projects.TextKind
import com.muffledduck.app.record.Recording
import com.muffledduck.app.settings.Settings
import com.muffledduck.app.settings.ThemeMode
import com.muffledduck.app.tracks.Question
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.ui.edit.EditTool
import com.muffledduck.app.ui.edit.LocalPickSound
import com.muffledduck.app.ui.tracks.Questions
import com.muffledduck.app.ui.tracks.TracksScreen
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sign

private const val RATE = 48_000L
private const val SECOND = TICKS_PER_SECOND.toLong()
private const val HINT_ONE = "Drag on the waveform to trim, cut or fade."
private const val LONG_EXPORT = "guitar_E2 edited with its autotune"
private const val HINT_SEVERAL = "Waveform: drag to select. Track: drag to move."
private const val NOTES_HINT = "Tap a note. \u25b6 to hear, switch off to compare."
private const val OFF_HINT = "Switched off: the original is heard."
private const val NO_CLEAR_NOTE = "No clear note found: one note at a time only."
private const val FEW_CLEAR_NOTES = "Few clear notes: chords cannot be tuned."

/** The Edit tab as the window of the tracks: what task 14 will make of it, without the first screen. */
internal val TRACKS_TOOLS: List<Tool> = ToolRegistry.tools.map { tool ->
    if (tool.id == EditTool.id) {
        Tool(
            tool.id, tool.title, tool.icon, tool.needs, tool.hasSettingsSheet,
            portrait = { TracksScreen(it, landscape = false) },
            landscape = { TracksScreen(it, landscape = true) },
        )
    } else {
        tool
    }
}

/** A dispatcher that waits while [held], so that the states in between can be seen. */
internal class Gate : CoroutineDispatcher() {
    var held = false
    private val waiting = mutableListOf<Runnable>()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        if (held) {
            waiting.add(block)
        } else {
            block.run()
        }
    }

    fun release() {
        held = false
        while (waiting.isNotEmpty()) {
            waiting.removeAt(0).run()
        }
    }
}

/** The real disk. [onCopy], while set, takes the place of a copy: to see a save while it runs, or to fail it. */
internal class HookDisk(private val real: Disk = SystemDisk()) : Disk by real {
    var onCopy: (((Long) -> Unit) -> Unit)? = null

    override fun copy(from: File, to: File, onBytes: (Long) -> Unit) {
        val hook = onCopy
        if (hook == null) {
            real.copy(from, to, onBytes)
        } else {
            hook(onBytes)
        }
    }
}

/**
 * Draws frames until [condition] holds, and fails with [what] after [within] ms. In place of `waitUntil` of Compose
 * 1.7.3, which never times out on the PC.
 */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.waitFor(what: String, within: Long = 5000, condition: () -> Boolean) {
    val end = System.nanoTime() + within * 1_000_000
    waitUntil {
        check(System.nanoTime() < end) { what }
        condition()
    }
}

/**
 * The window in the whole app, with the real controllers. The gestures on its drawings have tests of their own.
 * [withProjects]: there is a folder of projects, without which the window saves nothing.
 */
@OptIn(ExperimentalTestApi::class)
internal class TracksApp(withProjects: Boolean = false) {
    val app = TestApp(Settings(theme = ThemeMode.Dark))
    val disk = HookDisk()
    val engine = Gate()
    val importThread = Gate()
    val beats = FakeBeatEngine()

    val controllers = app.rig.create(
        engineDispatcher = engine, importDispatcher = importThread, withProjects = withProjects, disk = disk,
        beatEngine = beats,
    )
    val record = controllers.record
    val tracks = controllers.tracks
    private val context = ToolContext(app.audio, app.store, controllers)

    var width by mutableStateOf(1000)
    var height by mutableStateOf(640)
    var fontScale = 1f
    var picks = 0

    /** What the shell last asked of the screen: to stay on, or not. */
    var keptOn = false

    val state: TracksState get() = tracks.state.value
    val current: Track get() = checkNotNull(state.current)

    fun write(name: String, age: Int = 0, durationMs: Long = 10_000) {
        val file = File(app.folder, "$name.wav")
        FakeRecorderEngine.writeWav(file, durationMs)
        file.setLastModified(1_700_000_000_000 - age * 1000L)
    }

    fun recording(name: String): Recording = record.recordings.value!!.single { it.name == name }

    fun run(
        windowWidth: Int = 1000,
        windowHeight: Int = 640,
        names: List<String> = listOf("guitar_E2", "sax solo", "drums", "voice"),
        open: List<String> = listOf("guitar_E2"),
        block: DesktopComposeUiTest.() -> Unit,
    ) = runDesktopComposeUiTest(windowWidth, windowHeight) {
        width = windowWidth
        height = windowHeight
        names.forEachIndexed { age, name -> write(name, age) }
        controllers.start()
        app.player.durationMs = 60_000
        setContent {
            val density = Density(LocalDensity.current.density, fontScale)
            CompositionLocalProvider(LocalDensity provides density, LocalPickSound provides { picks++ }) {
                KeepStateAcrossLayouts(toolLayoutFor(width, height)) {
                    AppShell(
                        context, width, height, onRequestMicPermission = {}, initialToolId = EditTool.id,
                        tools = TRACKS_TOOLS, onKeepScreenOn = { keptOn = it },
                    )
                }
            }
        }
        waitForIdle()
        openAll(open)
        block()
    }

    /** The first opens the window, the others are added with the picker's commands. */
    fun DesktopComposeUiTest.openAll(names: List<String>) {
        if (names.isEmpty()) {
            return
        }
        tracks.open(recording(names.first()))
        if (names.size > 1) {
            tracks.openPicker()
            names.drop(1).forEach { tracks.toggle(recording(it)) }
            tracks.addPicked()
        }
        waitForIdle()
    }

    fun DesktopComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    /** Tools, then Autotune. */
    fun DesktopComposeUiTest.openAutotune() {
        click("tracks_tools")
        click("tools_autotune")
    }

    fun DesktopComposeUiTest.text(tag: String, text: String) {
        onNodeWithTag(tag).assertTextEquals(text)
    }

    fun DesktopComposeUiTest.gone(vararg tags: String) {
        for (tag in tags) {
            onNodeWithTag(tag).assertDoesNotExist()
        }
    }

    fun DesktopComposeUiTest.enabled(vararg tags: String) {
        for (tag in tags) {
            onNodeWithTag(tag).assertIsEnabled()
        }
    }

    fun DesktopComposeUiTest.disabled(vararg tags: String) {
        for (tag in tags) {
            onNodeWithTag(tag).assertIsNotEnabled()
        }
    }

    fun DesktopComposeUiTest.takeStarts(within: Long = 5000) {
        record.record()
        // After a playback, the recorder starts a moment later.
        waitFor("no take started", within) { app.recorder.taking }
        app.recorder.hear(1000)
        record.pollOnce(0)
        waitForIdle()
    }

    /** With the clock stopped: [ms] go by, with the screen redrawn meanwhile. */
    fun DesktopComposeUiTest.passes(ms: Int) {
        repeat(ms / 100) {
            mainClock.advanceTimeBy(100)
            waitForIdle()
        }
    }

    /** A dialog is on a root of its own, the last one. */
    fun DesktopComposeUiTest.picture(name: String) {
        waitForIdle()
        val bytes = ByteArrayOutputStream()
        ImageIO.write(onAllNodes(isRoot()).onLast().captureToImage().toAwtImage(), "png", bytes)
        println("SCREENSHOT $name ${Base64.getEncoder().encodeToString(bytes.toByteArray())}")
    }
}

@OptIn(ExperimentalTestApi::class)
class TracksScreenTest {
    private fun onTheWindow(
        windowWidth: Int = 1000,
        windowHeight: Int = 640,
        open: List<String> = listOf("guitar_E2"),
        fontScale: Float = 1f,
        block: TracksApp.(DesktopComposeUiTest) -> Unit,
    ) {
        val window = TracksApp()
        window.fontScale = fontScale
        window.run(windowWidth, windowHeight, open = open) { window.block(this) }
    }

    private fun ticks(hundredths: Long): Long = hundredths * SECOND / 100

    // One track, several tracks

    @Test
    fun oneTrackShowsItsWholeWaveformAndNoSwitch() = onTheWindow { ui ->
        with(ui) {
            text("tracks_info", HINT_ONE)
            text("tracks_time", "0:00.00 / 0:10.00")
            text("view_start", "0:00.00")
            text("view_end", "0:10.00")
            text("current_name", "guitar_E2")
            text("tracks_level_value", "0 dB")
            gone("tracks_only", "tracks_trim", "picker")
            enabled("tracks_back", "tracks_add", "tracks_export", "tracks_start_here", "tracks_mute", "tracks_remove")
            disabled("tracks_undo", "zoom_out")
            enabled("zoom_in")
            onNodeWithTag("tracks_start").assertContentDescriptionEquals("Start of guitar_E2, 0:00.00, change")
            onNodeWithTag("tracks_back").assertIsDisplayed()
        }
    }

    @Test
    fun severalTracksHaveTheSwitchAndTheOtherHint() = onTheWindow(open = listOf("guitar_E2", "sax solo")) { ui ->
        with(ui) {
            text("tracks_info", HINT_SEVERAL)
            enabled("tracks_only", "tracks_undo")
            click("tracks_only")
            assertTrue(state.only)
            click("tracks_only")
            assertFalse(state.only)
            click("tracks_remove")
            gone("tracks_only")
            text("tracks_info", HINT_ONE)
        }
    }

    // The selection

    @Test
    fun aSelectionPutsTheEditsInThePlaceOfTheStartAndTheLevel() = onTheWindow { ui ->
        with(ui) {
            tracks.select(FrameRange(2 * RATE, 5 * RATE))
            waitForIdle()
            text("tracks_info", "Selected 0:02.00 to 0:05.00")
            gone("tracks_start", "tracks_level", "tracks_mute", "tracks_remove")
            enabled("tracks_trim", "tracks_cut", "tracks_fade_in", "tracks_fade_out", "tracks_unselect")
            tracks.select(FrameRange(0, 10 * RATE))
            waitForIdle()
            enabled("tracks_fade_in", "tracks_fade_out")
            disabled("tracks_trim", "tracks_cut")
            click("tracks_unselect")
            gone("tracks_trim")
            text("tracks_info", HINT_ONE)
        }
    }

    @Test
    fun theFourEditsChangeTheTrackAndUndoTakesThemBack() = onTheWindow { ui ->
        with(ui) {
            for (tag in listOf("tracks_fade_in", "tracks_fade_out", "tracks_cut", "tracks_trim")) {
                tracks.select(FrameRange(RATE, 5 * RATE))
                waitForIdle()
                click(tag)
            }
            assertEquals(
                listOf(EditKind.FadeIn, EditKind.FadeOut, EditKind.Cut, EditKind.Trim),
                current.edits.map { it.kind },
            )
            repeat(4) { click("tracks_undo") }
            disabled("tracks_undo")
            assertEquals(emptyList<Any>(), current.edits)
        }
    }

    @Test
    fun thePanelHasTheSameHeightWithAndWithoutASelection() {
        for ((width, fontScale) in listOf(360 to 1f, 360 to 1.5f, 480 to 1f)) {
            onTheWindow(width, 800, fontScale = fontScale) { ui ->
                with(ui) {
                    fun height() = onNodeWithTag("tracks_panel").fetchSemanticsNode().size.height
                    val without = height()
                    tracks.select(FrameRange(RATE, 5 * RATE))
                    waitForIdle()
                    assertEquals("$width dp, text x$fontScale", without, height())
                }
            }
        }
    }

    // Placing

    @Test
    fun aTimeIsTypedInThreeForms() = onTheWindow { ui ->
        with(ui) {
            for ((typed, start) in listOf("12.5" to 1250L, "1:02.35" to 6235L, " 2:03,45 " to 12345L)) {
                click("tracks_start")
                onNodeWithTag("time_field").performTextReplacement(typed)
                click("time_ok")
                gone("time_dialog")
                assertEquals(typed, ticks(start), current.start)
                text("tracks_start", TimeLine.text(ticks(start)))
            }
        }
    }

    @Test
    fun anUnreadableTimeSaysSoAndMovesNothing() = onTheWindow { ui ->
        with(ui) {
            click("tracks_start")
            onNodeWithTag("time_field").performTextReplacement("one minute")
            click("time_ok")
            text("time_problem", "Type a time such as 1:02.35.")
            assertEquals(0L, current.start)
            disabled("tracks_undo")
            onNodeWithTag("time_field").performTextReplacement("3")
            gone("time_problem")
            click("time_cancel")
            gone("time_dialog")
            assertEquals(0L, current.start)
        }
    }

    @Test
    fun confirmingTheTimeAsItWasShownMovesNothing() = onTheWindow { ui ->
        with(ui) {
            val start = 4 * SECOND + SECOND / 1000
            tracks.moveTo(current.id, start)
            waitForIdle()
            click("tracks_start")
            click("time_ok")
            gone("time_dialog")
            assertEquals(start, current.start)
            // The move is the only step: nothing was added to undo.
            click("tracks_undo")
            assertEquals(0L, current.start)
            disabled("tracks_undo")
        }
    }

    @Test
    fun aDialogAskedForDoesNotComeBackWithTheNextSound() = onTheWindow { ui ->
        with(ui) {
            for ((button, dialog) in listOf("tracks_export" to "export_dialog", "tracks_start" to "time_dialog")) {
                click(button)
                onNodeWithTag(dialog).assertExists()
                // Closed from outside, as when the tracks are gone and only what was saved of the screen is left.
                tracks.leave()
                waitForIdle()
                assertEquals(TracksState(), state)
                tracks.open(recording("guitar_E2"))
                waitForIdle()
                gone(dialog)
            }
        }
    }

    @Test
    fun aTakeThatStartsWhilePlusIsHeldStopsTheSteps() = onTheWindow { ui ->
        with(ui) {
            mainClock.autoAdvance = false
            onNodeWithTag("tracks_start_plus").performMouseInput {
                moveTo(center)
                press()
            }
            passes(1000)
            val before = current.start
            assertTrue("$before ticks", before > 0)
            record.record()
            passes(1000)
            assertTrue(app.recorder.taking)
            assertEquals(before, current.start)
            onNodeWithTag("tracks_start_plus").performMouseInput { release() }
            passes(500)
            mainClock.autoAdvance = true
            app.recorder.hear(1000)
            record.pollOnce(0)
            record.stop()
            waitForIdle()
            assertEquals(before, current.start)
        }
    }

    @Test
    fun aTakeThatStartsWhileTheLevelSliderIsHeldSetsNothing() = onTheWindow { ui ->
        with(ui) {
            onNodeWithTag("tracks_level").performMouseInput {
                moveTo(center)
                press()
                moveTo(centerRight)
            }
            waitForIdle()
            text("tracks_level_value", "12 dB")
            takeStarts()
            text("tracks_level_value", "0 dB")
            onNodeWithTag("tracks_level").performMouseInput { release() }
            waitForIdle()
            assertEquals(0, current.levelDb)
            click("record_strip_stop")
            assertEquals(0, current.levelDb)
        }
    }

    @Test
    fun theStartInThePanelFollowsADragInTheList() = onTheWindow { ui ->
        with(ui) {
            val lane = "lane_${current.id}"
            onNodeWithTag(lane).performTouchInput {
                down(center)
                moveTo(Offset(center.x + 200f, center.y))
            }
            waitForIdle()
            assertEquals(0L, current.start)
            val shown = onNodeWithTag("tracks_start").fetchSemanticsNode()
                .config[SemanticsProperties.Text].single().text
            assertFalse(shown, shown == "0:00.00")
            onNodeWithTag(lane).performTouchInput { up() }
            waitForIdle()
            assertTrue(current.start > 0)
            text("tracks_start", shown)
        }
    }

    @Test
    fun theIconButtonsSayWhatTheyDo() = onTheWindow { ui ->
        with(ui) {
            val labels = mapOf(
                "tracks_back" to "Close the tracks",
                "tracks_start_minus" to "Start earlier",
                "tracks_start_plus" to "Start later",
                "zoom_in" to "Zoom in",
                "zoom_out" to "Zoom out",
                "play_guitar_E2" to "Play guitar_E2",
                "tracks_remove" to "Remove guitar_E2",
            )
            for ((tag, label) in labels) {
                onNodeWithTag(tag).assertContentDescriptionEquals(label)
            }
        }
    }

    @Test
    fun aLongNameLeavesEveryControlWhereItIs() {
        val name = "a long name of sixty characters, the most a recording can get"
            .take(60)
        val window = TracksApp()
        window.run(360, 640, names = listOf(name), open = listOf(name)) {
            for (tag in listOf("tracks_back", "tracks_add", "tracks_export", "play_$name", "tracks_time", "zoom_in")) {
                onNodeWithTag(tag).assertIsDisplayed()
            }
            for (tag in listOf("tracks_start_here", "tracks_mute", "tracks_remove")) {
                onNodeWithTag(tag).assertIsDisplayed()
            }
            with(window) { picture("window_long_name_360x640") }
        }
    }

    @Test
    fun minusAndPlusMoveByOneHundredthOfASecondAndNotBeforeZero() = onTheWindow { ui ->
        with(ui) {
            click("tracks_start_minus")
            assertEquals(0L, current.start)
            repeat(3) { click("tracks_start_plus") }
            click("tracks_start_minus")
            assertEquals(ticks(2), current.start)
            text("tracks_start", "0:00.02")
        }
    }

    @Test
    fun aHeldPlusRepeatsAndIsOneStep() = onTheWindow { ui ->
        with(ui) {
            mainClock.autoAdvance = false
            onNodeWithTag("tracks_start_plus").performMouseInput {
                moveTo(center)
                press()
            }
            passes(300)
            assertEquals("a short press moves nothing before the release", 0L, current.start)
            passes(1100)
            val after = current.start / ticks(1)
            assertTrue("$after steps", after in 8L..12L)
            onNodeWithTag("tracks_start_plus").performMouseInput { release() }
            mainClock.advanceTimeByFrame()
            val released = current.start
            passes(1000)
            assertEquals(released, current.start)
            mainClock.autoAdvance = true
            click("tracks_undo")
            assertEquals(0L, current.start)
            disabled("tracks_undo")
        }
    }

    @Test
    fun startHerePutsTheTrackOnTheCursor() = onTheWindow { ui ->
        with(ui) {
            tracks.tap(4 * SECOND)
            waitForIdle()
            onNodeWithTag("tracks_start_here").assertContentDescriptionEquals("Start guitar_E2 at 0:04.00")
            text("tracks_time", "0:04.00 / 0:10.00")
            click("tracks_start_here")
            assertEquals(4 * SECOND, current.start)
            text("tracks_start", "0:04.00")
        }
    }

    // Level, mute, remove

    @Test
    fun theLevelChangesAtTheReleaseInOneStep() = onTheWindow { ui ->
        with(ui) {
            onNodeWithTag("tracks_level").performMouseInput {
                moveTo(center)
                press()
                moveTo(centerRight)
            }
            waitForIdle()
            text("tracks_level_value", "12 dB")
            assertEquals(0, current.levelDb)
            onNodeWithTag("tracks_level").performMouseInput { release() }
            waitForIdle()
            assertEquals(12, current.levelDb)
            onNodeWithTag("tracks_level").assertContentDescriptionEquals("Level of guitar_E2, 12 dB")
            click("tracks_undo")
            text("tracks_level_value", "0 dB")
            disabled("tracks_undo")
        }
    }

    @Test
    fun muteIsFilledAndWithEveryTrackMutedThereIsNothingToExportOrPlay() = onTheWindow { ui ->
        with(ui) {
            fun muteState() = onNodeWithTag("tracks_mute").fetchSemanticsNode().config[SemanticsProperties.ToggleableState]
            assertEquals(ToggleableState.Off, muteState())
            click("tracks_mute")
            assertEquals(ToggleableState.On, muteState())
            assertTrue(current.muted)
            disabled("tracks_export", "play_guitar_E2")
            click("tracks_mute")
            enabled("tracks_export", "play_guitar_E2")
        }
    }

    @Test
    fun removingSpeaksTheNameAndUndoBringsTheTrackBack() = onTheWindow(open = listOf("guitar_E2", "sax solo")) { ui ->
        with(ui) {
            onNodeWithContentDescription("Remove sax solo", useUnmergedTree = true).assertExists()
            click("tracks_remove")
            assertEquals(listOf("guitar_E2"), state.tracks.map { it.recording.name })
            click("tracks_undo")
            assertEquals(2, state.tracks.size)
        }
    }

    // Zoom

    @Test
    fun theZoomButtonsStopAtTheWholeAndAtOneSecondAndGoOnWhileHeld() = onTheWindow { ui ->
        with(ui) {
            disabled("zoom_out")
            click("zoom_in")
            assertEquals(5 * SECOND, state.view.end - state.view.first)
            enabled("zoom_out")
            mainClock.autoAdvance = false
            onNodeWithTag("zoom_in").performMouseInput {
                moveTo(center)
                press()
            }
            passes(1500)
            assertEquals(SECOND, state.view.end - state.view.first)
            onNodeWithTag("zoom_in").performMouseInput { release() }
            mainClock.autoAdvance = true
            waitForIdle()
            disabled("zoom_in")
            repeat(4) { click("zoom_out") }
            assertEquals(10 * SECOND, state.view.end - state.view.first)
        }
    }

    // Playing and the second line

    @Test
    fun playTurnsIntoPauseAndIsNamedAfterWhatIsHeard() = onTheWindow(open = listOf("guitar_E2", "sax solo")) { ui ->
        with(ui) {
            click("play_Mix")
            assertTrue(state.playing)
            click("play_Mix")
            assertFalse(state.playing)
            click("tracks_only")
            enabled("play_sax solo")
        }
    }

    @Test
    fun aPlaybackThatCannotStartSaysSo() = onTheWindow { ui ->
        with(ui) {
            app.player.canOpen = false
            click("play_guitar_E2")
            text("tracks_info", "Cannot be played now.")
        }
    }

    @Test
    fun aRecordingThatCannotBeOpenedIsNamedOnTheSecondLine() = onTheWindow { ui ->
        with(ui) {
            app.tracking.unreadable.add(recording("drums").file)
            tracks.openPicker()
            tracks.toggle(recording("drums"))
            tracks.addPicked()
            waitForIdle()
            text("tracks_info", "drums cannot be opened.")
        }
    }

    @Test
    fun severalThatCannotBeOpenedAreNamedInOneSentence() = onTheWindow { ui ->
        with(ui) {
            tracks.openPicker()
            for (name in listOf("drums", "voice")) {
                app.tracking.unreadable.add(recording(name).file)
                tracks.toggle(recording(name))
            }
            tracks.addPicked()
            waitForIdle()
            text("tracks_info", "drums, voice cannot be opened.")
        }
    }

    @Test
    fun theSecondLineShowsATakeOverAnErrorAndAnExportOverASelection() = onTheWindow { ui ->
        with(ui) {
            app.player.canOpen = false
            click("play_guitar_E2")
            text("tracks_info", "Cannot be played now.")
            takeStarts()
            text("tracks_info", "Stop recording to edit.")
            click("record_strip_stop")
            tracks.select(FrameRange(RATE, 5 * RATE))
            waitForIdle()
            text("tracks_info", "Selected 0:01.00 to 0:05.00")
            click("tracks_export")
            click("export_confirm")
            assertTrue(state.selection != null)
            text("tracks_info", "Exported as guitar_E2 edited. It is in the Record tab.")
        }
    }

    @Test
    fun aSoundThatIsGoneIsNamedOnTheSecondLine() = onTheWindow { ui ->
        with(ui) {
            recording("guitar_E2").file.delete()
            tracks.select(FrameRange(RATE, 5 * RATE))
            waitForIdle()
            click("tracks_fade_in")
            text("tracks_info", "guitar_E2 can no longer be read. Remove it.")
        }
    }

    // Autotune on the second line

    /** Each case against the next one (ADR 0014): a take, opening and errors are above, as without autotune. */
    @Test
    fun whatIsSaidOfTheNotesHasItsPlaceOnTheSecondLine() = onTheWindow { ui ->
        with(ui) {
            app.pitch.maps[current.recording.file] = pitchMap(midis = emptyList())
            openAutotune()
            text("tracks_info", NO_CLEAR_NOTE)
            // An error comes before it.
            app.player.canOpen = false
            click("play_guitar_E2")
            text("tracks_info", "Cannot be played now.")
            app.player.canOpen = true
            // It comes before what an export says, and before a selection.
            app.tracking.turnedDownDb = 3.2f
            click("tracks_export")
            click("export_confirm")
            assertEquals("guitar_E2 edited", state.exportedAs)
            text("tracks_info", NO_CLEAR_NOTE)
            tracks.select(FrameRange(RATE, 5 * RATE))
            waitForIdle()
            text("tracks_info", NO_CLEAR_NOTE)
            // Only while the controls are open.
            click("autotune_done")
            text("tracks_info", "Selected 0:01.00 to 0:05.00")
        }
    }

    @Test
    fun fewClearNotesComeAfterAnExportAndASelectionAndBeforeTheHint() = onTheWindow { ui ->
        with(ui) {
            app.pitch.maps[current.recording.file] = pitchMap(clearSeconds = 1.0)
            openAutotune()
            text("tracks_info", FEW_CLEAR_NOTES)
            tracks.select(FrameRange(RATE, 5 * RATE))
            waitForIdle()
            text("tracks_info", "Selected 0:01.00 to 0:05.00")
            app.tracking.turnedDownDb = 3.2f
            click("tracks_export")
            click("export_confirm")
            text("tracks_info", "Exported as guitar_E2 edited. It is in the Record tab. Too loud: turned down by 4 dB.")
            tracks.removeSelection()
            tracks.setStrength(75)
            waitForIdle()
            text("tracks_info", FEW_CLEAR_NOTES)
            click("autotune_done")
            text("tracks_info", HINT_ONE)
        }
    }

    @Test
    fun theSearchComesBeforeASelection() = onTheWindow(open = listOf("guitar_E2", "sax solo")) { ui ->
        with(ui) {
            openAutotune()
            text("tracks_info", NOTES_HINT)
            click("lane_${state.tracks.first().id}")
            tracks.select(FrameRange(RATE, 5 * RATE))
            waitForIdle()
            importThread.held = true
            click("autotune_switch")
            assertTrue(state.selection != null)
            text("tracks_info", "Finding the notes\u2026 0%")
            takeStarts()
            text("tracks_info", "Stop recording to edit.")
        }
    }

    // The large view: the waveform or the notes (the table of ADR 0014)

    /** C4, D4 and E4, over 80 000 frames from 40 000, 200 000 and 360 000. */
    @Test
    fun whileTheBeatsAreSearchedTheSecondLineSaysHowFarAndOnlyThenALaneSaysThatThereIsNone() =
        onTheWindow(open = listOf("guitar_E2", "sax solo")) { ui ->
            with(ui) {
                beats.noBeat.add(recording("sax solo").file)
                importThread.held = true
                tracks.openTempo()
                waitForIdle()
                val (guitar, sax) = state.tracks.map { onNodeWithTag("lane_${it.id}") }
                fun SemanticsNodeInteraction.saysNone() = fetchSemanticsNode()
                    .config[SemanticsProperties.ContentDescription].single().contains("mark two beats")
                text("tracks_info", "Finding the beats\u2026 0%")
                assertFalse(sax.saysNone())
                disabled("tempo_plus")
                enabled("tempo_match", "tempo_done")
                assertTrue(state.canPlay)

                importThread.release()
                waitForIdle()
                // The sax, which is current, says what to do.
                text("tracks_info", "No clear beat in sax solo. Mark two beats.")
                assertTrue(sax.saysNone())
                assertFalse(guitar.saysNone())
            }
        }

    private fun TracksApp.threeNotes() {
        app.pitch.maps[current.recording.file] = pitchMap(midis = listOf(60.0, 62.0, 64.0))
    }

    private fun TracksApp.select(ui: DesktopComposeUiTest, range: FrameRange) = with(ui) {
        tracks.select(range)
        waitForIdle()
    }

    private fun TracksApp.largeViewIsTheWaveform(ui: DesktopComposeUiTest) = with(ui) {
        onNodeWithTag("waveform").assertExists()
        gone("notes", "notes_drawing", "notes_lower")
    }

    private fun TracksApp.largeViewIsTheNotes(ui: DesktopComposeUiTest) = with(ui) {
        onNodeWithTag("notes").assertExists()
        gone("waveform")
    }

    private val part = FrameRange(RATE, 5 * RATE)
    private val selected = "Selected 0:01.00 to 0:05.00"

    @Test
    fun withoutAnAutotuneTheWaveformStays() = onTheWindow(open = listOf("guitar_E2", "sax solo")) { ui ->
        with(ui) {
            threeNotes()
            largeViewIsTheWaveform(this)
            openAutotune()
            largeViewIsTheNotes(this)
            // The other track never had one.
            click("lane_${state.tracks.first().id}")
            largeViewIsTheWaveform(this)
            enabled("autotune_switch")
            text("tracks_info", OFF_HINT)
            select(this, part)
            largeViewIsTheWaveform(this)
            enabled("autotune_switch")
            text("tracks_info", selected)
        }
    }

    @Test
    fun withoutAClearNoteTheWaveformStays() = onTheWindow { ui ->
        with(ui) {
            app.pitch.maps[current.recording.file] = pitchMap(midis = emptyList())
            openAutotune()
            for (selecting in listOf(false, true)) {
                if (selecting) {
                    select(this, part)
                }
                largeViewIsTheWaveform(this)
                onNodeWithTag("autotune_switch").assertExists()
                text("tracks_info", NO_CLEAR_NOTE)
            }
        }
    }

    private fun theWaveformStaysWhileTheNotesAreFound(selecting: Boolean) =
        onTheWindow(open = listOf("guitar_E2", "sax solo")) { ui ->
            with(ui) {
                // The controls are opened on one track, and the other one is turned on from them.
                openAutotune()
                click("lane_${state.tracks.first().id}")
                if (selecting) {
                    select(this, part)
                }
                importThread.held = true
                click("autotune_switch")
                largeViewIsTheWaveform(this)
                onNodeWithTag("autotune_switch").assertExists()
                text("tracks_info", "Finding the notes\u2026 0%")
            }
        }

    @Test
    fun whileTheNotesAreFoundTheWaveformStays() = theWaveformStaysWhileTheNotesAreFound(selecting = false)

    @Test
    fun whileTheNotesAreFoundTheWaveformStaysAlsoWithASelection() = theWaveformStaysWhileTheNotesAreFound(selecting = true)

    /** AC25: with the switch off, the switch stays, and a selection is only said. */
    @Test
    fun withTheSwitchOffTheNotesAreShownWithThePanelOfTheSwitch() = onTheWindow { ui ->
        with(ui) {
            threeNotes()
            openAutotune()
            click("autotune_switch")
            largeViewIsTheNotes(this)
            text("tracks_info", OFF_HINT)
            select(this, part)
            largeViewIsTheNotes(this)
            onNodeWithTag("autotune_switch").assertIsOff()
            gone("notes_lower", "notes_original")
            text("tracks_info", selected)
            tracks.removeSelection()
            waitForIdle()
            text("tracks_info", OFF_HINT)
            // Only while the controls are open.
            click("autotune_done")
            text("tracks_info", HINT_ONE)
        }
    }

    @Test
    fun withTheSwitchOnTheNotesAreShownAndTheChosenOnesTakeThePanel() = onTheWindow { ui ->
        with(ui) {
            threeNotes()
            openAutotune()
            largeViewIsTheNotes(this)
            onNodeWithTag("autotune_switch").assertIsOn()
            text("tracks_info", NOTES_HINT)
            // A selection without the middle of a note.
            select(this, FrameRange(0, 30_000))
            onNodeWithTag("autotune_switch").assertExists()
            gone("notes_lower")
            text("tracks_info", "Selected 0:00.00 to 0:00.63")
            select(this, FrameRange(200_000, 280_001))
            largeViewIsTheNotes(this)
            gone("autotune_switch")
            text("notes_name", "D4")
            text("tracks_info", "D4, played D4 +0 cents")
            click("autotune_done")
            largeViewIsTheWaveform(this)
            gone("notes_name")
            text("tracks_info", "Selected 0:04.17 to 0:05.83")
        }
    }

    // Drags on the notes, in the window: the view is fed from the controller as it is (007-12)

    /** Where [frame] of the 10 s of the track is across the drawing of the notes. */
    private fun DesktopComposeUiTest.across(frame: Long): Float {
        val width = onNodeWithTag("notes_drawing").fetchSemanticsNode().size.width
        return 24f + frame / 480_000f * (width - 48f)
    }

    private fun DesktopComposeUiTest.onNotes(block: TouchInjectionScope.() -> Unit) {
        onNodeWithTag("notes_drawing").performTouchInput(block)
        waitForIdle()
    }

    private fun aLongSidewaysDragGoesOnToItsEnd(width: Int, height: Int) = onTheWindow(width, height) { ui ->
        with(ui) {
            threeNotes()
            openAutotune()
            val from = across(20_000)
            val to = across(450_000)
            onNotes { down(Offset(from, 2f)) }
            // Redrawn after each step, and then many steps before it is.
            for (step in 1..30) {
                onNotes { moveTo(Offset(from + (to - from) * step / 40, 2f)) }
            }
            text("notes_name", "2 notes")
            onNotes {
                for (step in 31..40) {
                    moveTo(Offset(from + (to - from) * step / 40, 2f))
                }
            }
            onNotes { up() }
            val selection = checkNotNull(state.selection)
            assertEquals(20_000f, selection.first.toFloat(), 3_000f)
            assertEquals(450_000f, selection.end.toFloat(), 3_000f)
            text("notes_name", "3 notes")
            text("tracks_info", "3 notes")
        }
    }

    @Test
    fun aLongSidewaysDragOnTheNotesGoesOnToItsEndInLandscape() = aLongSidewaysDragGoesOnToItsEnd(1000, 640)

    @Test
    fun aLongSidewaysDragOnTheNotesGoesOnToItsEndInPortrait() = aLongSidewaysDragGoesOnToItsEnd(360, 640)

    /** AC26, AC30. */
    private fun aNoteIsDraggedToItsRelease(width: Int, height: Int) = onTheWindow(width, height) { ui ->
        with(ui) {
            threeNotes()
            openAutotune()
            val node = onNodeWithTag("notes_drawing").fetchSemanticsNode()
            // Rows of A#3 to F#4: D4 is the fifth from the top.
            val row = node.size.height / 9f
            val slop = node.layoutInfo.viewConfiguration.touchSlop
            val semitone = maxOf(row, with(node.layoutInfo.density) { 16.dp.toPx() })
            val from = Offset(across(240_000), 4.5f * row)
            val whole = slop + 2 * semitone
            onNotes { down(from) }
            for (step in 1..10) {
                onNotes { moveTo(from - Offset(0f, whole * step / 10)) }
            }
            // The note under the finger is chosen, and named where it is dragged to.
            assertEquals(FrameRange(200_000, 280_001), state.selection)
            text("tracks_info", "E4, played D4 +0 cents")
            text("notes_name", "D4")
            assertEquals(emptyList<NoteFix>(), current.autotune!!.fixes)
            onNotes { up() }
            assertEquals(listOf(NoteFix(240_000, 64)), current.autotune!!.fixes)
            text("notes_name", "E4")
            text("tracks_info", "E4, played D4 +0 cents")
            click("tracks_undo")
            assertEquals(emptyList<NoteFix>(), current.autotune!!.fixes)
            assertEquals(FrameRange(200_000, 280_001), state.selection)
            text("tracks_info", "D4, played D4 +0 cents")
        }
    }

    @Test
    fun aNoteIsDraggedToItsReleaseInLandscape() = aNoteIsDraggedToItsRelease(1000, 640)

    @Test
    fun aNoteIsDraggedToItsReleaseInPortrait() = aNoteIsDraggedToItsRelease(360, 640)

    // The second line after a drag that moved nothing, and after Undo

    /** A finger on the screen: it stays where it is when the view under it moves. */
    private fun DesktopComposeUiTest.finger(block: TouchInjectionScope.() -> Unit) {
        onRoot().performTouchInput(block)
        waitForIdle()
    }

    private fun DesktopComposeUiTest.drawing(tag: String): Rect = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    /**
     * On the screen: the bar of D4, of [threeNotes], and as far as a drag of [semitones] goes from it. [shown] is how
     * many frames the view shows: with several tracks, a quarter more than the longest.
     */
    private fun DesktopComposeUiTest.onD4(semitones: Int = 0, shown: Long = 480_000): Offset {
        val node = onNodeWithTag("notes_drawing").fetchSemanticsNode()
        // Rows of A#3 to F#4: D4 is the fifth from the top.
        val row = node.size.height / 9f
        val slop = node.layoutInfo.viewConfiguration.touchSlop
        val semitone = maxOf(row, with(node.layoutInfo.density) { 16.dp.toPx() })
        val x = across(240_000L * 480_000 / shown)
        val bar = Offset(node.boundsInRoot.left + x, node.boundsInRoot.top + 4.5f * row)
        return bar - Offset(0f, semitones * semitone + semitones.sign * slop)
    }

    private fun DesktopComposeUiTest.notesDrawn(): List<Int> {
        val image = onNodeWithTag("notes_drawing").captureToImage().toPixelMap()
        return (0 until image.height).flatMap { y -> (0 until image.width).map { x -> image[x, y].toArgb() } }
    }

    /**
     * After a drag that was given up, its finger still down: what is chosen is named where it is, and the drawing is
     * the one that the release leaves, which clears whatever a preview still showed.
     */
    private fun TracksApp.nothingIsLeftOfTheDrag(ui: DesktopComposeUiTest) = with(ui) {
        select(this, FrameRange(200_000, 280_001))
        text("tracks_info", "D4, played D4 +0 cents")
        text("notes_name", "D4")
        val held = notesDrawn()
        finger { up(0) }
        assertTrue("a note is still drawn as moved", held == notesDrawn())
        assertEquals(emptyList<NoteFix>(), current.autotune!!.fixes)
    }

    @Test
    fun theSecondLineAfterADragGivenUpIsThatOfBefore() = onTheWindow { ui ->
        with(ui) {
            threeNotes()
            openAutotune()
            select(this, FrameRange(200_000, 280_001))
            val from = onD4()
            val up = onD4(2)
            // By a second finger: the chosen note is named where it is.
            finger { down(0, from) }
            finger { moveTo(0, up) }
            text("tracks_info", "E4, played D4 +0 cents")
            finger { down(1, from + Offset(80f, 0f)) }
            text("tracks_info", "D4, played D4 +0 cents")
            finger {
                up(1)
                up(0)
            }
            assertEquals(emptyList<NoteFix>(), current.autotune!!.fixes)
            // By a selection that is removed beside the drag: the hint.
            finger { down(0, from) }
            finger { moveTo(0, up) }
            tracks.removeSelection()
            waitForIdle()
            text("tracks_info", NOTES_HINT)
            nothingIsLeftOfTheDrag(this)
        }
    }

    @Test
    fun theSecondLineAfterAChangeOfTrackDuringADragNamesNoDraggedNote() =
        onTheWindow(open = listOf("guitar_E2", "sax solo")) { ui ->
            with(ui) {
                threeNotes()
                openAutotune()
                val tuned = current.id
                val from = onD4(shown = 600_000)
                val up = onD4(2, shown = 600_000)
                finger { down(from) }
                finger { moveTo(up) }
                text("tracks_info", "E4, played D4 +0 cents")
                tracks.choose(state.tracks.first { it.id != tuned }.id)
                waitForIdle()
                text("tracks_info", OFF_HINT)
                tracks.choose(tuned)
                waitForIdle()
                nothingIsLeftOfTheDrag(this)
            }
        }

    /** The drawing of the notes stays: only the drag itself takes its preview back. */
    @Test
    fun aDragGivenUpByAChangeToATrackWithNotesLeavesNothing() =
        onTheWindow(open = listOf("guitar_E2", "sax solo")) { ui ->
            with(ui) {
                threeNotes()
                openAutotune()
                val first = current.id
                val second = state.tracks.first { it.id != first }.id
                tracks.choose(second)
                waitForIdle()
                threeNotes()
                click("autotune_switch")
                largeViewIsTheNotes(this)
                tracks.choose(first)
                waitForIdle()
                val from = onD4(shown = 600_000)
                val up = onD4(2, shown = 600_000)
                finger { down(from) }
                finger { moveTo(up) }
                text("tracks_info", "E4, played D4 +0 cents")
                tracks.choose(second)
                waitForIdle()
                text("tracks_info", NOTES_HINT)
                nothingIsLeftOfTheDrag(this)
            }
        }

    @Test
    fun undoCanRemoveTheAutotuneWhileItsControlsAreOpen() = onTheWindow { ui ->
        with(ui) {
            threeNotes()
            openAutotune()
            select(this, FrameRange(200_000, 280_001))
            text("notes_name", "D4")
            click("tracks_undo")
            assertNull(current.autotune)
            largeViewIsTheWaveform(this)
            onNodeWithTag("autotune_switch").assertIsOff()
            gone("notes_name")
            text("tracks_info", OFF_HINT)
        }
    }

    // A drag while the second line changes its height: the large view moves under the finger

    /** A note that is not chosen, dragged by [by] semitones; choosing it makes the second line shorter. */
    private fun aNoteNotChosenIsDragged(width: Int, height: Int, by: Int, exported: Boolean = false) =
        onTheWindow(width, height, fontScale = if (exported) 1f else 1.5f) { ui ->
            with(ui) {
                threeNotes()
                onNodeWithTag("tracks_tools").performScrollTo()
                openAutotune()
                waitForIdle()
                if (exported) {
                    click("tracks_export")
                    // What is said of it takes two lines with the fonts of every system: with the proposed name, it
                    // takes one with those of Windows, and the view would not move.
                    onNodeWithTag("export_name").performTextReplacement(LONG_EXPORT)
                    click("export_confirm")
                    assertEquals(LONG_EXPORT, state.exportedAs)
                }
                val before = drawing("notes_drawing")
                val to = onD4(by)
                finger { down(onD4()) }
                finger { moveTo(to) }
                assertNotEquals("the view has moved under the finger", before.top, drawing("notes_drawing").top)
                finger { up() }
                assertEquals(listOf(NoteFix(240_000, 62 + by)), current.autotune!!.fixes)
            }
        }

    @Test
    fun aNoteNotChosenIsDraggedUpWithLargeTextInPortrait() = aNoteNotChosenIsDragged(360, 640, 1)

    @Test
    fun aNoteNotChosenIsDraggedDownWithLargeTextInPortrait() = aNoteNotChosenIsDragged(360, 640, -1)

    @Test
    fun aNoteNotChosenIsDraggedUpWithLargeTextInLandscape() = aNoteNotChosenIsDragged(640, 360, 1)

    @Test
    fun aNoteNotChosenIsDraggedDownWithLargeTextInLandscape() = aNoteNotChosenIsDragged(640, 360, -1)

    @Test
    fun aNoteNotChosenIsDraggedUpAfterAnExportInPortrait() = aNoteNotChosenIsDragged(360, 640, 1, exported = true)

    @Test
    fun aNoteNotChosenIsDraggedDownAfterAnExportInPortrait() = aNoteNotChosenIsDragged(360, 640, -1, exported = true)

    @Test
    fun aNoteNotChosenIsDraggedUpAfterAnExportInLandscape() = aNoteNotChosenIsDragged(640, 360, 1, exported = true)

    @Test
    fun aNoteNotChosenIsDraggedDownAfterAnExportInLandscape() = aNoteNotChosenIsDragged(640, 360, -1, exported = true)

    /** A selection dragged sideways on the large view, which [tag] is, while its second line gets shorter. */
    private fun aSelectionIsDraggedWhileTheViewMoves(width: Int, height: Int, tag: String) =
        onTheWindow(width, height, fontScale = 1.5f) { ui ->
            with(ui) {
                if (tag == "notes_drawing") {
                    threeNotes()
                    onNodeWithTag("tracks_tools").performScrollTo()
                    openAutotune()
                    waitForIdle()
                }
                val before = drawing(tag)
                fun at(frame: Long) =
                    Offset(before.left + 24f + frame / 480_000f * (before.width - 48f), before.top + 4f)
                finger { down(at(20_000)) }
                finger { moveTo(at(200_000)) }
                assertNotEquals("the view has moved under the finger", before.top, drawing(tag).top)
                finger { moveTo(at(450_000)) }
                finger { up() }
                val selection = checkNotNull(state.selection)
                assertEquals(20_000f, selection.first.toFloat(), 3_000f)
                assertEquals(450_000f, selection.end.toFloat(), 3_000f)
            }
        }

    @Test
    fun aSelectionOnTheNotesIsDraggedWhileTheViewMovesInPortrait() =
        aSelectionIsDraggedWhileTheViewMoves(360, 640, "notes_drawing")

    @Test
    fun aSelectionOnTheNotesIsDraggedWhileTheViewMovesInLandscape() =
        aSelectionIsDraggedWhileTheViewMoves(640, 360, "notes_drawing")

    @Test
    fun aSelectionOnTheWaveformIsDraggedWhileTheViewMovesInPortrait() =
        aSelectionIsDraggedWhileTheViewMoves(360, 640, "waveform")

    @Test
    fun aSelectionOnTheWaveformIsDraggedWhileTheViewMovesInLandscape() =
        aSelectionIsDraggedWhileTheViewMoves(640, 360, "waveform")

    // Export

    @Test
    fun theProposedNameFollowsTheChoiceUntilOneIsTyped() = onTheWindow(open = listOf("guitar_E2", "sax solo")) { ui ->
        with(ui) {
            click("tracks_export")
            onNodeWithTag("export_name").assertTextContains("Mix")
            click("export_only")
            onNodeWithTag("export_name").assertTextContains("sax solo edited")
            click("export_everything")
            onNodeWithTag("export_name").assertTextContains("Mix")
            onNodeWithTag("export_name").performTextReplacement("Evening")
            click("export_only")
            onNodeWithTag("export_name").assertTextContains("Evening")
            click("export_cancel")
            gone("export_dialog")
            click("tracks_export")
            onNodeWithTag("export_name").assertTextContains("Mix")
        }
    }

    @Test
    fun oneTrackHasNoChoiceAndItsOwnName() = onTheWindow { ui ->
        with(ui) {
            click("tracks_export")
            onNodeWithTag("export_name").assertTextContains("guitar_E2 edited")
            gone("export_everything", "export_only")
            onNodeWithText(
                "Makes one audio file, in your recordings. Tracks and edits are not saved: closing the app loses them.",
            ).assertExists()
        }
    }

    @Test
    fun aUsedOrForbiddenNameCannotBeExportedAndTheFieldStopsAt60() = onTheWindow { ui ->
        with(ui) {
            click("tracks_export")
            onNodeWithTag("export_name").performTextReplacement("sax solo")
            text("export_problem", "Another recording has this name.")
            disabled("export_confirm")
            onNodeWithTag("export_name").performTextReplacement("a?b")
            text("export_problem", "A name cannot contain / \\ : * ? \" < > | or start or end with a dot.")
            disabled("export_confirm")
            onNodeWithTag("export_name").performTextReplacement("   ")
            disabled("export_confirm")
            onNodeWithTag("export_name").performTextReplacement("a".repeat(70))
            onNodeWithTag("export_name").assertTextContains("a".repeat(60))
            enabled("export_confirm")
        }
    }

    @Test
    fun exportingIsShownAndThenWhatItDidWithTheDecibels() = onTheWindow { ui ->
        with(ui) {
            app.tracking.turnedDownDb = 3.2f
            click("tracks_export")
            engine.held = true
            click("export_confirm")
            gone("export_dialog")
            onNodeWithTag("tracks_export").assertTextEquals("Exporting…")
            disabled("tracks_export", "tracks_add", "tracks_back", "tracks_start_here", "tracks_level")
            engine.release()
            waitForIdle()
            text(
                "tracks_info",
                "Exported as guitar_E2 edited. It is in the Record tab. Too loud: turned down by 4 dB.",
            )
            enabled("tracks_add", "tracks_back", "tracks_start_here", "tracks_level")
            assertEquals("guitar_E2 edited", record.recordings.value!!.first().name)
            onNodeWithTag("tracks_export").assertTextEquals("Export")
        }
    }

    @Test
    fun anExportThatFailsSaysSo() = onTheWindow { ui ->
        with(ui) {
            app.tracking.writeSucceeds = false
            click("tracks_export")
            click("export_confirm")
            text("tracks_info", "Could not be saved. Check the free space.")
            enabled("tracks_export")
        }
    }

    @Test
    fun theExportDialogKeepsItsNameAndChoiceWhenTheLayoutChanges() =
        onTheWindow(open = listOf("guitar_E2", "sax solo")) { ui ->
            with(ui) {
                click("tracks_export")
                click("export_only")
                onNodeWithTag("export_name").performTextReplacement("Evening")
                width = 360
                height = 640
                waitForIdle()
                onNodeWithTag("export_name").assertTextContains("Evening")
                click("export_confirm")
                assertEquals("Evening", state.exportedAs)
                assertEquals(listOf("sax solo"), app.tracking.writes.last().program.parts.map { it.file.nameWithoutExtension })
            }
        }

    // The questions

    @Test
    fun leavingAsksWhenSomethingWouldBeLost() = onTheWindow(open = listOf("guitar_E2", "sax solo")) { ui ->
        with(ui) {
            click("tracks_back")
            onNodeWithText("Close the tracks? What was not exported is lost.").assertExists()
            click("question_cancel")
            gone("question_leave")
            assertEquals(2, state.tracks.size)
            click("tracks_back")
            click("question_close")
            assertEquals(TracksState(), state)
        }
    }

    @Test
    fun removingTheOnlyTrackClosesTheWindow() = onTheWindow { ui ->
        with(ui) {
            click("tracks_remove")
            assertEquals(TracksState(), state)
        }
    }

    @Test
    fun anotherSoundAsksToAddItOrToCloseTheTracks() = onTheWindow(open = listOf("guitar_E2", "sax solo")) { ui ->
        with(ui) {
            val question = "Tracks are open. Add drums to them, or close them? What was not exported is lost."
            tracks.open(recording("drums"))
            waitForIdle()
            onNodeWithText(question).assertExists()
            click("question_cancel")
            assertEquals(2, state.tracks.size)
            tracks.open(recording("drums"))
            waitForIdle()
            width = 360
            waitForIdle()
            onNodeWithText(question).assertExists()
            click("question_add")
            assertEquals(3, state.tracks.size)
            tracks.open(recording("voice"))
            waitForIdle()
            click("question_close")
            assertEquals(listOf("voice"), state.tracks.map { it.recording.name })
        }
    }

    @Test
    fun withEightTracksNothingCanBeAdded() = onTheWindow { ui ->
        with(ui) {
            tracks.openPicker()
            for (name in listOf("sax solo", "drums", "voice")) {
                tracks.toggle(recording(name))
            }
            tracks.addPicked()
            tracks.openPicker()
            for (name in listOf("guitar_E2", "sax solo", "drums", "voice")) {
                tracks.toggle(recording(name))
            }
            tracks.addPicked()
            waitForIdle()
            assertEquals(8, state.tracks.size)
            disabled("tracks_add")
            write("ninth")
            controllers.start()
            waitForIdle()
            tracks.open(recording("ninth"))
            waitForIdle()
            disabled("question_add")
            enabled("question_close", "question_cancel")
        }
    }

    // A take, the opening

    @Test
    fun duringATakeNothingWorksAndTheLineSaysSo() = onTheWindow(open = listOf("guitar_E2", "sax solo")) { ui ->
        with(ui) {
            takeStarts()
            text("tracks_info", "Stop recording to edit.")
            disabled(
                "tracks_back", "tracks_add", "tracks_undo", "tracks_export", "play_Mix", "tracks_only", "zoom_in",
                "tracks_start_minus", "tracks_start_plus", "tracks_start", "tracks_start_here", "tracks_level",
                "tracks_mute", "tracks_remove",
            )
            onNodeWithTag("record_strip_stop").assertIsDisplayed()
            click("record_strip_stop")
            enabled("tracks_back", "tracks_add", "tracks_export")
        }
    }

    @Test
    fun whileOpeningThereIsOnlyBack() = onTheWindow(open = emptyList()) { ui ->
        with(ui) {
            engine.held = true
            tracks.open(recording("guitar_E2"))
            waitForIdle()
            text("tracks_info", "Opening…")
            enabled("tracks_back")
            gone("tracks_add", "tracks_export", "waveform")
            engine.release()
            waitForIdle()
            onNodeWithTag("waveform").assertIsDisplayed()
        }
    }

    // AC6, AC7

    private fun TracksApp.fill(ui: DesktopComposeUiTest) = with(ui) {
        while (state.tracks.size < 8) {
            tracks.openPicker()
            tracks.toggle(recording("sax solo"))
            tracks.addPicked()
        }
        waitForIdle()
    }

    private fun DesktopComposeUiTest.heightOf(tag: String): Int =
        onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.height.toInt()

    @Test
    fun theNavigatorIsAboveTheLargeViewInPortraitAndUnderItInLandscape() {
        for ((width, height) in listOf(360 to 640, 640 to 360)) {
            onTheWindow(width, height) { ui ->
                fun top(tag: String) = ui.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.top
                assertEquals("$width x $height", width > height, top("navigator") > top("waveform"))
            }
        }
    }

    @Test
    fun theWaveformHasItsHeightAt360x640() = onTheWindow(360, 640) { ui ->
        with(ui) {
            assertTrue("${heightOf("waveform")} dp with 1 track", heightOf("waveform") >= 200)
            fill(ui)
            assertTrue("${heightOf("waveform")} dp with 8 tracks", heightOf("waveform") >= 140)
            for (tag in listOf("tracks_start_here", "tracks_mute", "tracks_remove", "navigator")) {
                onNodeWithTag(tag).assertIsDisplayed()
            }
        }
    }

    @Test
    fun theWaveformHasItsHeightAt640x360() = onTheWindow(640, 360) { ui ->
        with(ui) {
            fill(ui)
            assertTrue("${heightOf("waveform")} dp", heightOf("waveform") >= 120)
            onNodeWithTag("navigator").assertIsDisplayed()
        }
    }

    /** The bar, ▶ and the large view never scroll; the rest is shown or reached by scrolling. */
    private fun allReachedAt(width: Int, height: Int, fontScale: Float = 1f) =
        onTheWindow(width, height, open = listOf("guitar_E2", "sax solo", "drums"), fontScale = fontScale) { ui ->
            with(ui) {
                val fixed = listOf(
                    "tracks_back", "tracks_add", "tracks_undo", "tracks_export", "play_Mix", "tracks_time",
                    "tracks_info", "waveform", "navigator", "zoom_in", "zoom_out",
                )
                for (tag in fixed) {
                    onNodeWithTag(tag).assertIsDisplayed()
                }
                val panel = listOf(
                    "tracks_start_minus", "tracks_start", "tracks_start_plus", "tracks_start_here", "tracks_level",
                    "tracks_mute", "tracks_remove",
                )
                for (tag in panel) {
                    onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
                }
                for (track in state.tracks) {
                    onNodeWithTag("lane_${track.id}").performScrollTo().assertIsDisplayed()
                }
                tracks.select(FrameRange(RATE, 5 * RATE))
                waitForIdle()
                for (tag in listOf("tracks_trim", "tracks_cut", "tracks_fade_in", "tracks_fade_out", "tracks_unselect")) {
                    onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
                }
                onNodeWithTag("tracks_only").assertExists()
            }
        }

    @Test
    fun everyControlIsReachedAt1000x640() = allReachedAt(1000, 640)

    @Test
    fun everyControlIsReachedAt360x480() = allReachedAt(360, 480)

    @Test
    fun everyControlIsReachedWithLargeText() = allReachedAt(360, 640, 1.5f)

    @Test
    fun everyControlIsReachedWithLargeTextInLandscape() = allReachedAt(640, 360, 1.5f)

    @Test
    fun theLevelHasALineOfItsOwnWithVeryLargeText() = onTheWindow(360, 800, fontScale = 2f) { ui ->
        with(ui) {
            onNodeWithTag("tracks_level").performScrollTo().assertIsDisplayed()
            onNodeWithTag("tracks_level").performSemanticsAction(SemanticsActions.SetProgress) { it(-6f) }
            waitForIdle()
        }
    }

    // Pictures, to look at

    private fun pictures(width: Int, height: Int) {
        val size = "${width}x$height"
        onTheWindow(width, height, open = listOf("guitar_E2", "sax solo", "drums")) { ui ->
            with(ui) {
                tracks.moveTo(state.tracks[1].id, 4 * SECOND)
                tracks.setMuted(state.tracks[2].id, true)
                tracks.tap(3 * SECOND)
                picture("window_$size")
                tracks.select(FrameRange(RATE, 5 * RATE))
                picture("window_selection_$size")
                tracks.openPicker()
                picture("picker_$size")
                tracks.closePicker()
                click("tracks_export")
                picture("export_$size")
                click("export_cancel")
                // Autotune is not offered with a selection (008).
                tracks.removeSelection()
                waitForIdle()
                onNodeWithTag("tracks_tools").performScrollTo()
                openAutotune()
                picture("window_autotune_$size")
                tracks.select(FrameRange(0, 9 * RATE))
                picture("window_note_$size")
                tracks.removeSelection()
                waitForIdle()
                onNodeWithTag("autotune_key").performScrollTo()
                click("autotune_key")
                picture("window_key_$size")
            }
        }
    }

    @Test
    fun picturesInTheWindowAsItStarts() = pictures(1000, 640)

    @Test
    fun picturesInTheSmallestWindow() = pictures(360, 480)
}

/** The window where there are projects (006): Save and ⋮ in the bar, the second line, and the dialogs. */
@OptIn(ExperimentalTestApi::class)
class TracksProjectScreenTest {
    private fun onTheWindow(
        windowWidth: Int = 1000,
        windowHeight: Int = 640,
        open: List<String> = listOf("guitar_E2"),
        fontScale: Float = 1f,
        names: List<String> = listOf("guitar_E2", "sax solo", "drums", "voice"),
        block: TracksApp.(DesktopComposeUiTest) -> Unit,
    ) {
        val window = TracksApp(withProjects = true)
        window.fontScale = fontScale
        window.run(windowWidth, windowHeight, names = names, open = open) { window.block(this) }
    }

    /** Saves the window as the new project [name], by its controller. */
    private fun TracksApp.saved(ui: DesktopComposeUiTest, name: String = "Jam") = with(ui) {
        tracks.save()
        waitForIdle()
        tracks.saveNamed(name)
        waitForIdle()
        assertEquals(name, state.project)
    }

    private fun TracksApp.fade(ui: DesktopComposeUiTest) = with(ui) {
        tracks.select(FrameRange(RATE, 5 * RATE))
        tracks.apply(EditKind.FadeIn)
        tracks.removeSelection()
        waitForIdle()
    }

    private fun DesktopComposeUiTest.bounds(tag: String) = onNodeWithTag(tag).getBoundsInRoot()

    private fun TracksApp.onOneLine(ui: DesktopComposeUiTest, what: String) = with(ui) {
        val tags = listOf("tracks_back", "tracks_add", "tracks_undo", "tracks_save", "tracks_more")
        val middles = tags.map { (bounds(it).top + bounds(it).bottom) / 2 }
        assertTrue("$what: $middles", middles.all { (it - middles.first()).value in -2f..2f })
        val across = tags.map { bounds(it) }
        for ((before, after) in across.zipWithNext()) {
            assertTrue("$what: $before then $after", before.right <= after.left + 1.dp)
        }
        tags.forEach { onNodeWithTag(it).assertIsDisplayed() }
        assertTrue("$what: ${across.last().right}", across.last().right <= bounds("tracks").right)
        // Nothing is squeezed: a button keeps its size, and its word one line.
        for (tag in tags) {
            // A Material icon button is 40 dp, with 48 dp of layout around it.
            assertTrue("$what: $tag ${bounds(tag)}", (bounds(tag).right - bounds(tag).left) >= 40.dp)
            assertTrue("$what: $tag ${bounds(tag)}", (bounds(tag).bottom - bounds(tag).top) < 56.dp)
        }
    }

    // AC9

    @Test
    fun at360DpTheBarIsOnOneLineAndTheLargeViewKeepsItsHeight() = onTheWindow(360, 640) { ui ->
        with(ui) {
            onOneLine(ui, "one track")
            assertTrue("${bounds("waveform")}", bounds("waveform").bottom - bounds("waveform").top >= 200.dp)
            while (state.tracks.size < 8) {
                tracks.openPicker()
                tracks.toggle(recording("sax solo"))
                tracks.addPicked()
            }
            waitForIdle()
            assertTrue("${bounds("waveform")}", bounds("waveform").bottom - bounds("waveform").top >= 140.dp)
            onOneLine(ui, "eight tracks")
        }
    }

    @Test
    fun theBarStaysOnOneLineWhileItSaysSavingOrExporting() = onTheWindow(360, 640) { ui ->
        with(ui) {
            tracks.save()
            waitForIdle()
            engine.held = true
            click("save_confirm")
            text("tracks_save", "Saving…")
            onOneLine(ui, "saving")
            engine.release()
            waitForIdle()
            click("tracks_more")
            click("more_export")
            engine.held = true
            click("export_confirm")
            // Export is in ⋮: the second line says that it runs, and the bar keeps its words.
            text("tracks_info", "Exporting…")
            text("tracks_save", "Save")
            disabled("tracks_save", "tracks_more", "tracks_back", "tracks_add")
            onOneLine(ui, "exporting")
            engine.release()
            waitForIdle()
            text("tracks_save", "Save")
        }
    }

    @Test
    fun withLargeTextNothingOfTheBarIsCutOff() {
        for ((width, height) in listOf(360 to 640, 640 to 360)) {
            for (scale in listOf(1.5f, 2f)) {
                onTheWindow(width, height, fontScale = scale) { ui ->
                    with(ui) {
                        val window = bounds("tracks")
                        for (tag in listOf("tracks_back", "tracks_add", "tracks_undo", "tracks_save", "tracks_more")) {
                            onNodeWithTag(tag).assertIsDisplayed()
                            val of = bounds(tag)
                            assertTrue("$tag $of at $width x$scale", of.left >= window.left && of.right <= window.right)
                            assertTrue("$tag $of at $width x$scale", of.bottom - of.top >= 40.dp)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun withoutProjectsTheBarIsThatOfToday() {
        val window = TracksApp()
        window.run(360, 640) {
            with(window) {
                gone("tracks_save", "tracks_more")
                onNodeWithTag("tracks_export").assertTextEquals("Export")
                text("tracks_info", HINT_ONE)
            }
        }
    }

    // AC7 and the second line

    @Test
    fun saveIsEnabledWhereThereIsSomethingToSaveAndTheSecondLineNamesTheProject() = onTheWindow { ui ->
        with(ui) {
            text("tracks_save", "Save")
            gone("tracks_export")
            enabled("tracks_save", "tracks_more")
            text("tracks_info", HINT_ONE)
            click("tracks_save")
            click("save_confirm")
            text("tracks_info", "Saved in guitar_E2.")
            disabled("tracks_save")
            tracks.select(FrameRange(RATE, 5 * RATE))
            waitForIdle()
            text("tracks_info", "Selected 0:01.00 to 0:05.00")
            tracks.removeSelection()
            waitForIdle()
            text("tracks_info", "guitar_E2")
            fade(ui)
            text("tracks_info", "guitar_E2 · changes not saved")
            enabled("tracks_save")
            click("tracks_undo")
            // Undo gives the selection back.
            tracks.removeSelection()
            waitForIdle()
            text("tracks_info", "guitar_E2")
            disabled("tracks_save")
            fade(ui)
            click("tracks_save")
            gone("save_dialog")
            text("tracks_info", "Saved in guitar_E2.")
            takeStarts()
            text("tracks_info", "Stop recording to edit.")
            disabled("tracks_save", "tracks_more")
        }
    }

    /** 007 in a project: its hints take the place of the project's name, never of "changes not saved". */
    @Test
    fun theHintOfTheAutotuneNeverHidesThatAProjectHasChanges() = onTheWindow { ui ->
        with(ui) {
            saved(ui)
            tracks.openAutotune(440f)
            tracks.select(FrameRange(RATE, 5 * RATE))
            waitForIdle()
            text("tracks_info", "Selected 0:01.00 to 0:05.00")
            tracks.removeSelection()
            waitForIdle()
            text("tracks_info", "Jam · changes not saved")
            click("tracks_save")
            tracks.select(FrameRange(RATE, 5 * RATE))
            tracks.removeSelection()
            waitForIdle()
            text("tracks_info", "Tap a note. ▶ to hear, switch off to compare.")
            tracks.setAutotune(false, 440f)
            waitForIdle()
            text("tracks_info", "Jam · changes not saved")
            click("tracks_save")
            tracks.select(FrameRange(RATE, 5 * RATE))
            tracks.removeSelection()
            waitForIdle()
            text("tracks_info", "Switched off: the original is heard.")
            tracks.closeAutotune()
            waitForIdle()
            text("tracks_info", "Jam")
        }
    }

    @Test
    fun aProjectCanBeLeftWhileItsNotesAreSearchedAndASoundWithAutotuneAloneCanBeSaved() = onTheWindow { ui ->
        with(ui) {
            tracks.openAutotune(440f)
            tracks.closeAutotune()
            saved(ui)
            click("tracks_more")
            enabled("more_save_sound")
            click("more_save_sound")
            click("sound_cancel")
            tracks.leave()
            waitForIdle()
            importThread.held = true
            tracks.openProject("Jam")
            waitForIdle()
            text("tracks_info", "Finding the notes… 0%")
            enabled("tracks_back")
            disabled("tracks_save", "tracks_add", "tracks_undo", "tracks_more")
            click("tracks_back")
            assertTrue(state.tracks.isEmpty())
            importThread.release()
        }
    }

    /** 006 with 007: what *Save this sound* cannot keep of an autotune is said. */
    @Test
    fun theSoundDialogSaysThatCorrectedNotesAreRemovedAndFitsASmallScreenWithLargeText() {
        for ((scale, off) in listOf(1f to true, 2f to true, 2f to false)) {
            onTheWindow(320, 640, fontScale = scale) { ui ->
                with(ui) {
                    tracks.openAutotune(440f)
                    waitForIdle()
                    tracks.select(FrameRange(0, state.current!!.numFrames))
                    if (off) {
                        tracks.moveNotes(1)
                        tracks.setAutotune(false, 440f)
                    } else {
                        tracks.originalNotes()
                    }
                    tracks.closeAutotune()
                    tracks.removeSelection()
                    fade(ui)
                    saved(ui)
                    click("tracks_more")
                    click("more_save_sound")
                    val said = "Removes the notes you corrected in Autotune" + if (off) ", which is off." else "."
                    onNodeWithTag("sound_fixes").performScrollTo().assertIsDisplayed().assertTextEquals(said)
                    onNodeWithTag("sound_confirm").assertIsDisplayed()
                    onNodeWithTag("sound_cancel").assertIsDisplayed()
                    click("sound_cancel")
                }
            }
        }
    }

    @Test
    fun aMissingSoundIsSaidAfterWhereItWasSaved() = onTheWindow(open = listOf("guitar_E2", "sax solo")) { ui ->
        with(ui) {
            recording("sax solo").file.delete()
            saved(ui)
            text("tracks_info", "Saved in Jam. sax solo can no longer be read. Remove it.")
        }
    }

    // The save, and a save that fails

    @Test
    fun whileSavingTheButtonSaysSoAndTheRestWaits() = onTheWindow(open = listOf("guitar_E2", "sax solo")) { ui ->
        with(ui) {
            click("tracks_save")
            engine.held = true
            click("save_confirm")
            gone("save_dialog")
            text("tracks_save", "Saving…")
            disabled("tracks_save", "tracks_add", "tracks_undo", "tracks_more", "tracks_back", "tracks_level")
            engine.release()
            waitForIdle()
            text("tracks_save", "Save")
            enabled("tracks_add", "tracks_more", "tracks_back")
        }
    }

    @Test
    fun aLongSaveSaysHowFarItIs() {
        for ((width, height) in listOf(1000 to 640, 360 to 640)) {
            longSave(width, height)
        }
    }

    private fun longSave(width: Int, height: Int) = onTheWindow(width, height) { ui ->
        with(ui) {
            click("tracks_save")
            // Larger than a save that shows nothing, without being written.
            RandomAccessFile(current.recording.file, "rw").use { it.setLength(400_000_000) }
            var seen = false
            disk.onCopy = { onBytes ->
                onBytes(160_000_000)
                waitForIdle()
                text("tracks_info", "Saving… 40 %")
                text("tracks_save", "Saving…")
                picture("save_percent_${width}x$height")
                seen = true
                throw IOException("enough")
            }
            click("save_confirm")
            assertTrue(seen)
        }
    }

    @Test
    fun aFailedSaveSaysSoAndKeepsEverything() = onTheWindow(open = listOf("guitar_E2", "sax solo")) { ui ->
        with(ui) {
            disk.onCopy = { throw IOException("No space left on device") }
            click("tracks_save")
            click("save_confirm")
            gone("save_dialog")
            text("tracks_info", "Could not be saved. Check the free space.")
            assertEquals(2, state.tracks.size)
            enabled("tracks_save", "tracks_add", "tracks_back")
            picture("save_failed_1000x640")
            disk.onCopy = null
            click("tracks_save")
            click("save_confirm")
            text("tracks_info", "Saved in guitar_E2.")
        }
    }

    @Test
    fun aSoundTooLoudForItsFileIsRefusedAndKeepsItsEdits() = onTheWindow { ui ->
        with(ui) {
            saved(ui)
            fade(ui)
            app.tracking.turnedDownDb = 2f
            click("tracks_more")
            click("more_save_sound")
            click("sound_confirm")
            text("tracks_info", "This sound is too loud to be saved with its edits. Use Export.")
            assertEquals(1, current.edits.size)
            enabled("tracks_save", "tracks_more")
        }
    }

    // ⋮

    @Test
    fun theMenuBeforeTheFirstSaveSaysWhyItsItemsWait() = onTheWindow { ui ->
        with(ui) {
            onNodeWithTag("tracks_more").assertIsDisplayed()
            onNodeWithContentDescription("More actions for the tracks", useUnmergedTree = true).assertExists()
            click("tracks_more")
            onNodeWithTag("more_export").assertTextContains("Export…")
            onNodeWithTag("more_save_sound").assertTextContains("Save this sound…")
            onNodeWithTag("more_save_as").assertTextContains("Save as…")
            enabled("more_export")
            disabled("more_save_sound", "more_save_as")
            text("more_save_note", "Save the project first.")
            assertTrue(bounds("more_export").top < bounds("more_save_sound").top)
            assertTrue(bounds("more_save_sound").top < bounds("more_save_as").top)
        }
    }

    @Test
    fun theMenuOfAProjectAllowsSaveAsAndSaveThisSoundOnlyWithEdits() = onTheWindow { ui ->
        with(ui) {
            saved(ui)
            click("tracks_more")
            gone("more_save_note")
            enabled("more_export", "more_save_as")
            disabled("more_save_sound")
            click("more_save_as")
            gone("more_export")
            onNodeWithTag("save_name").assertTextContains("guitar_E2")
            click("save_cancel")
            fade(ui)
            click("tracks_more")
            enabled("more_save_sound")
        }
    }

    @Test
    fun exportIsInTheMenuAndSaysNothingOfWhatIsNotSaved() = onTheWindow { ui ->
        with(ui) {
            click("tracks_more")
            click("more_export")
            onNodeWithText("Makes one audio file, in your recordings.").assertExists()
            click("export_confirm")
            text("tracks_info", "Exported as guitar_E2 edited. It is in the Record tab.")
        }
    }

    // The dialog of the name (AC6)

    @Test
    fun theFirstSaveAsksTheNameAndSaysWhatItKeeps() = onTheWindow(open = listOf("guitar_E2", "sax solo")) { ui ->
        with(ui) {
            click("tracks_save")
            onNodeWithText("Save as a project").assertExists()
            onNodeWithTag("save_name").assertTextContains("guitar_E2")
            text(
                "save_note",
                "Keeps your tracks and edits, with a copy of 2 sounds: 0.0 MB. For an audio file to share, use Export.",
            )
            click("save_cancel")
            gone("save_dialog")
            assertNull(state.project)
            tracks.remove(state.tracks[1].id)
            waitForIdle()
            click("tracks_save")
            text(
                "save_note",
                "Keeps your tracks and edits, with a copy of 1 sound: 0.0 MB. For an audio file to share, use Export.",
            )
        }
    }

    @Test
    fun aUsedForbiddenOrReservedNameSaysWhyAndCannotBeSaved() = onTheWindow { ui ->
        with(ui) {
            saved(ui)
            click("tracks_more")
            click("more_save_as")
            onNodeWithTag("save_name").assertTextContains("guitar_E2")
            onNodeWithTag("save_name").performTextReplacement("jam")
            text("save_problem", "Another project has this name.")
            disabled("save_confirm")
            onNodeWithTag("save_name").performImeAction()
            waitForIdle()
            onNodeWithTag("save_dialog").assertExists()
            onNodeWithTag("save_name").performTextReplacement("a?b")
            text("save_problem", "A name cannot contain / \\ : * ? \" < > | or start or end with a dot.")
            disabled("save_confirm")
            onNodeWithTag("save_name").performTextReplacement("con")
            text("save_problem", "Windows reserves this name. Choose another.")
            disabled("save_confirm")
            onNodeWithTag("save_name").performTextReplacement(" ")
            disabled("save_confirm")
            onNodeWithTag("save_name").performTextReplacement("a".repeat(70))
            onNodeWithTag("save_name").assertTextContains("a".repeat(60))
            onNodeWithTag("save_name").performTextReplacement("Blues")
            gone("save_problem")
            onNodeWithTag("save_name").performImeAction()
            waitForIdle()
            gone("save_dialog")
            assertEquals("Blues", state.project)
        }
    }

    @Test
    fun theTypedNameSurvivesARotationAndATakeClosesTheDialog() = onTheWindow { ui ->
        with(ui) {
            click("tracks_save")
            onNodeWithTag("save_name").performTextReplacement("Evening")
            width = 360
            height = 640
            waitForIdle()
            onNodeWithTag("save_name").assertTextContains("Evening")
            width = 640
            height = 360
            waitForIdle()
            onNodeWithTag("save_name").assertTextContains("Evening")
            takeStarts()
            gone("save_dialog")
            click("record_strip_stop")
            gone("save_dialog")
            // Asked again, the name is proposed again.
            click("tracks_save")
            onNodeWithTag("save_name").assertTextContains("guitar_E2")
        }
    }

    // Closing and opening (AC10)

    @Test
    fun leavingWorkWithoutAProjectAsksToSaveItAndSaveAsksTheName() =
        onTheWindow(open = listOf("guitar_E2", "sax solo")) { ui ->
            with(ui) {
                click("tracks_back")
                onNodeWithText("Save the tracks as a project?").assertExists()
                onNodeWithTag("question_save").assertTextEquals("Save")
                onNodeWithTag("question_dont_save").assertTextEquals("Don't save")
                onNodeWithTag("question_cancel").assertTextEquals("Cancel")
                gone("question_close")
                click("question_cancel")
                assertEquals(2, state.tracks.size)
                click("tracks_back")
                click("question_save")
                onNodeWithTag("save_name").assertTextContains("guitar_E2")
                click("save_cancel")
                assertEquals(2, state.tracks.size)
                click("tracks_back")
                click("question_save")
                click("save_confirm")
                assertEquals(TracksState(hasProjects = true), state)
            }
        }

    @Test
    fun leavingAProjectWithChangesAsksToSaveThem() = onTheWindow { ui ->
        with(ui) {
            saved(ui)
            fade(ui)
            click("tracks_back")
            onNodeWithText("Save the changes to Jam?").assertExists()
            width = 360
            height = 640
            waitForIdle()
            onNodeWithText("Save the changes to Jam?").assertExists()
            click("question_dont_save")
            assertTrue(state.tracks.isEmpty())
        }
    }

    @Test
    fun aTakeClosesTheQuestion() = onTheWindow(open = listOf("guitar_E2", "sax solo")) { ui ->
        with(ui) {
            click("tracks_back")
            takeStarts()
            gone("question_leave")
            assertEquals(2, state.tracks.size)
        }
    }

    @Test
    fun anotherSoundSaysNothingOfExportAndCloseThemAsksWhatToSave() =
        onTheWindow(open = listOf("guitar_E2", "sax solo")) { ui ->
            with(ui) {
                tracks.open(recording("drums"))
                waitForIdle()
                onNodeWithText("Tracks are open. Add drums to them, or close them?").assertExists()
                click("question_close")
                onNodeWithText("Save the tracks as a project?").assertExists()
                click("question_dont_save")
                assertEquals(listOf("drums"), state.tracks.map { it.recording.name })
            }
        }

    // Save this sound (AC18, AC20)

    private fun TracksApp.soundDialog(ui: DesktopComposeUiTest) = with(ui) {
        click("tracks_more")
        click("more_save_sound")
        onNodeWithTag("sound_dialog").assertExists()
    }

    @Test
    fun saveThisSoundProposesACopyAndSavesTheProject() = onTheWindow { ui ->
        with(ui) {
            saved(ui)
            fade(ui)
            soundDialog(ui)
            onNodeWithText("Save guitar_E2 with its edits").assertExists()
            onNodeWithTag("sound_copy").assertIsSelected()
            onNodeWithTag("sound_replace").assertIsNotSelected()
            onNodeWithTag("sound_copy").assertTextContains("Save a copy")
            onNodeWithTag("sound_replace").assertTextContains("Replace it in this project")
            onNodeWithTag("sound_name").assertTextContains("guitar_E2 edited")
            text("sound_note", "Your recordings do not change. This also saves the project.")
            gone("sound_shared")
            enabled("sound_replace", "sound_confirm")
            click("sound_confirm")
            gone("sound_dialog")
            assertEquals("guitar_E2 edited", current.recording.name)
            assertEquals(emptyList<Any>(), current.edits)
            text("tracks_info", "Saved in Jam.")
        }
    }

    @Test
    fun replaceTakesNoNameAndAUsedNameSaysWhy() = onTheWindow { ui ->
        with(ui) {
            saved(ui)
            fade(ui)
            soundDialog(ui)
            onNodeWithTag("sound_name").performTextReplacement("guitar_E2")
            text("sound_problem", "Another sound has this name.")
            disabled("sound_confirm")
            click("sound_replace")
            onNodeWithTag("sound_replace").assertIsSelected()
            disabled("sound_name")
            gone("sound_problem")
            click("sound_confirm")
            assertEquals("guitar_E2", current.recording.name)
            assertEquals(emptyList<Any>(), current.edits)
        }
    }

    @Test
    fun aSoundOver31MinutesSaysSoAndCannotBeSaved() = onTheWindow { ui ->
        with(ui) {
            // 20 minutes at 8 kHz, all at 70% once the second at 150%, from 10:00, is cut away: see ProjectWindowTest.
            val format = FakeTrackEngine.Format(8_000, 1_200 * 8_000L)
            app.tracking.formats[recording("guitar_E2").file] = format
            tracks.leave()
            tracks.open(recording("guitar_E2"))
            waitForIdle()
            saved(ui)
            tracks.leave()
            val file = File(File(app.projects, "Jam"), "project.muffledduck")
            val document = (ProjectText.read(file.readBytes(), TextKind.Project) as ReadText.Read).document
            val edits = listOf(
                Edit(EditKind.Repeat, FrameRange(600 * 8_000L, 601 * 8_000L), copies = 1, every = 660 * 8_000L),
                Edit(EditKind.Cut, FrameRange(600 * 8_000L, 601 * 8_000L)),
            )
            val track = document.tracks.single().copy(
                tempo = 7_000, sections = listOf(SavedSection(600 * 8_000L, 15_000)), edits = edits,
            )
            file.writeBytes(ProjectText.write(document.copy(tracks = listOf(track)), TextKind.Project))
            app.tracking.formats[File(File(app.projects, "Jam"), "guitar_E2.wav")] = format
            tracks.openProject("Jam")
            waitForIdle()
            soundDialog(ui)
            text("sound_too_long", "This sound is too long. The limit is 31 minutes.")
            disabled("sound_confirm")
            click("sound_replace")
            disabled("sound_confirm")
        }
    }

    @Test
    fun replaceIsDisabledWhereAnotherTrackUsesTheSound() = onTheWindow { ui ->
        with(ui) {
            tracks.openPicker()
            tracks.toggle(recording("guitar_E2"))
            tracks.addPicked()
            waitForIdle()
            saved(ui)
            tracks.choose(state.tracks.first().id)
            fade(ui)
            soundDialog(ui)
            disabled("sound_replace")
            text("sound_shared", "Another track uses this sound.")
            enabled("sound_confirm")
        }
    }

    @Test
    fun theChoiceAndTheNameSurviveARotationAndATakeClosesTheDialog() = onTheWindow { ui ->
        with(ui) {
            saved(ui)
            fade(ui)
            soundDialog(ui)
            onNodeWithTag("sound_name").performTextReplacement("short")
            width = 360
            height = 640
            waitForIdle()
            onNodeWithTag("sound_name").assertTextContains("short")
            click("sound_replace")
            width = 640
            height = 360
            waitForIdle()
            onNodeWithTag("sound_replace").assertIsSelected()
            takeStarts()
            gone("sound_dialog")
            click("record_strip_stop")
            gone("sound_dialog")
            soundDialog(ui)
            onNodeWithTag("sound_copy").assertIsSelected()
            onNodeWithTag("sound_name").assertTextContains("guitar_E2 edited")
        }
    }

    @Test
    fun aTakeClosesTheMenuAndTheExportDialog() = onTheWindow { ui ->
        with(ui) {
            click("tracks_more")
            takeStarts()
            gone("more_export")
            click("record_strip_stop")
            click("tracks_more")
            click("more_export")
            takeStarts()
            gone("export_dialog")
            click("record_strip_stop")
            gone("export_dialog", "more_export")
        }
    }

    // The project's line (AC9)

    @Test
    fun theLineOfALongProjectNameIsOneLineAndKeepsThatItHasChanges() =
        onTheWindow(360, 640, names = listOf("guitar_E2", "sax solo", long), open = listOf("guitar_E2")) { ui ->
            with(ui) {
                while (state.tracks.size < 8) {
                    tracks.openPicker()
                    tracks.toggle(recording("sax solo"))
                    tracks.addPicked()
                }
                saved(ui)
                fun height(tag: String) = bounds(tag).bottom - bounds(tag).top
                fun width(tag: String) = bounds(tag).right - bounds(tag).left
                // "Saved in" goes with the next selection, which leaves the project's line.
                fun settle() {
                    tracks.select(FrameRange(RATE, 5 * RATE))
                    tracks.removeSelection()
                    waitForIdle()
                }
                settle()
                fade(ui)
                val line = height("tracks_info")
                val changes = width("tracks_info_changes")
                tracks.saveAs()
                waitForIdle()
                tracks.saveNamed(long)
                waitForIdle()
                settle()
                text("tracks_info", long)
                assertEquals("without changes", line, height("tracks_info"))
                assertTrue("${height("waveform")}", height("waveform") >= 140.dp)
                fade(ui)
                // The whole name is what is read.
                text("tracks_info", "$long · changes not saved")
                assertEquals("one line", line, height("tracks_info"))
                assertEquals("on that line", bounds("tracks_info").top, bounds("tracks_info_changes").top)
                assertEquals("whole", changes, width("tracks_info_changes"))
                assertEquals("whole", line, height("tracks_info_changes"))
                assertTrue(bounds("tracks_info_changes").right <= bounds("tracks").right)
                assertTrue("${height("waveform")}", height("waveform") >= 140.dp)
                picture("long_line_8_tracks_360x640")
            }
        }

    @Test
    fun withLargeTextThatItHasChangesGoesUnderTheNameOnlyWhereTheyDoNotFit() {
        for ((width, height) in listOf(360 to 640, 640 to 360, 1200 to 700)) {
            for (scale in listOf(1.5f, 2f)) {
                onTheWindow(width, height, names = listOf("guitar_E2", long), fontScale = scale) { ui ->
                    with(ui) {
                        saved(ui, long)
                        fade(ui)
                        val name = bounds("tracks_info")
                        val changes = bounds("tracks_info_changes")
                        val window = bounds("tracks")
                        assertTrue("$changes in $window at x$scale", changes.right <= window.right)
                        if (width == 1200) {
                            assertEquals("beside, x$scale", name.top, changes.top)
                        }
                        if (width == 360 && scale == 2f) {
                            assertTrue("under: $name, $changes", changes.top >= name.bottom)
                        }
                        picture("long_line_${width}x${height}_x${(scale * 100).toInt()}")
                    }
                }
            }
        }
    }

    // Back and Escape, which close and change nothing

    private fun DesktopComposeUiTest.escape(tag: String) {
        onNodeWithTag(tag).performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
    }

    @Test
    fun escapeClosesTheMenuAndTheDialogsAndChangesNothing() = onTheWindow(open = listOf("guitar_E2", "sax solo")) { ui ->
        with(ui) {
            click("tracks_more")
            var before = state
            escape("more_export")
            gone("more_export")
            assertEquals(before, state)
            click("tracks_save")
            onNodeWithTag("save_name").performTextReplacement("Evening")
            escape("save_name")
            gone("save_dialog")
            assertEquals(before, state)
            saved(ui)
            fade(ui)
            soundDialog(ui)
            before = state
            escape("sound_name")
            gone("sound_dialog")
            assertEquals(before, state)
        }
    }

    @Test
    fun escapeAnswersCancelToTheQuestionsOfLeavingAndOfAnotherSound() =
        onTheWindow(open = listOf("guitar_E2", "sax solo")) { ui ->
            with(ui) {
                val before = state
                click("tracks_back")
                escape("question_leave")
                gone("question_leave")
                assertEquals(before, state)
                tracks.open(recording("drums"))
                waitForIdle()
                escape("question_open")
                gone("question_open")
                assertEquals(before, state)
            }
        }

    @Test
    fun escapeAnswersCancelToTheQuestionOfADamagedProject() = onTheWindow { ui ->
        with(ui) {
            saved(ui)
            tracks.leave()
            File(File(app.projects, "Jam"), "project.muffledduck").writeText("broken")
            tracks.openProject("Jam")
            waitForIdle()
            onNodeWithTag("question_sounds").assertExists()
            escape("question_open")
            gone("question_open")
            assertTrue(state.tracks.isEmpty())
        }
    }

    @Test
    fun escapeAnswersCancelToTheQuestionOfWaitingWork() {
        val window = TracksApp(withProjects = true)
        val sound = SoundRef("sax solo", "sax solo.wav", Place.Recordings)
        val track = SavedTrack(0, 48_000, 480_000, 1000, emptyList(), 0, 0, false)
        val work = ProjectDocument("w", 1, 0, listOf(sound), listOf(track))
        window.app.safety.writeBytes(ProjectText.write(work, TextKind.Unsaved))
        window.run(1000, 640, open = emptyList()) {
            with(window) {
                tracks.open(recording("guitar_E2"))
                waitForIdle()
                onNodeWithTag("question_continue").assertExists()
                escape("question_open")
                gone("question_open")
                assertTrue(state.tracks.isEmpty())
                assertTrue(app.safety.length() > 0)
            }
        }
    }

    // What waits in the question of leaving

    @Test
    fun saveOfTheQuestionWaitsWhileSomethingIsWorkedOut() = onTheWindow(open = listOf("guitar_E2", "sax solo")) { ui ->
        with(ui) {
            tracks.select(FrameRange(RATE, 5 * RATE))
            engine.held = true
            tracks.apply(EditKind.FadeIn)
            tracks.leave()
            waitForIdle()
            assertTrue(state.busy)
            disabled("question_save")
            enabled("question_dont_save", "question_cancel")
            engine.release()
            waitForIdle()
            enabled("question_save")
        }
    }

    /** No command of the controller asks to leave while something opens: the question is drawn by itself. */
    @Test
    fun saveOfTheQuestionWaitsWhileSomethingIsOpened() = runDesktopComposeUiTest {
        val tracks = TracksApp(withProjects = true).tracks
        val state = TracksState(question = Question.Leave(), opening = true, hasProjects = true)
        setContent { Questions(tracks, state) }
        onNodeWithTag("question_save").assertIsNotEnabled()
        onNodeWithTag("question_dont_save").assertIsEnabled()
    }

    // Long names, small windows

    private val long = "a long name of sixty characters, the most a recording can get".take(60)

    @Test
    fun aLongNameKeepsTheBarAndSaysThatItIsNotSaved() = onTheWindow(360, 640, open = emptyList()) { ui ->
        with(ui) {
            write(long)
            controllers.start()
            waitForIdle()
            openAll(listOf(long))
            saved(ui, long)
            fade(ui)
            onOneLine(ui, "a long name")
            text("tracks_info", "$long · changes not saved")
            onNodeWithTag("waveform").assertIsDisplayed()
            picture("long_name_360x640")
        }
    }

    @Test
    fun theButtonsOfTheDialogsAreReachedWithLargeTextInBothDirections() {
        for ((width, height) in listOf(360 to 640, 640 to 360)) {
            onTheWindow(width, height, open = listOf("guitar_E2", "sax solo"), fontScale = 2f) { ui ->
                with(ui) {
                    val size = "${width}x$height"
                    picture("large_window_$size")
                    click("tracks_more")
                    picture("large_menu_$size")
                    onNodeWithTag("more_save_as").performScrollTo().assertIsDisplayed()
                    tracks.choose(state.tracks.first().id)
                    onNodeWithTag("more_export").performScrollTo().performClick()
                    waitForIdle()
                    onNodeWithTag("export_confirm").assertIsDisplayed()
                    click("export_cancel")
                    click("tracks_save")
                    onNodeWithTag("save_confirm").assertIsDisplayed()
                    onNodeWithTag("save_cancel").assertIsDisplayed()
                    onNodeWithTag("save_name").assertIsDisplayed()
                    picture("large_name_$size")
                    click("save_confirm")
                    fade(ui)
                    picture("large_changes_$size")
                    click("tracks_back")
                    for (tag in listOf("question_save", "question_dont_save", "question_cancel")) {
                        onNodeWithTag(tag).assertIsDisplayed()
                    }
                    picture("large_leave_$size")
                    click("question_cancel")
                    soundDialog(ui)
                    onNodeWithTag("sound_confirm").assertIsDisplayed()
                    onNodeWithTag("sound_cancel").assertIsDisplayed()
                    onNodeWithTag("sound_note").performScrollTo().assertIsDisplayed()
                    picture("large_sound_$size")
                }
            }
        }
    }

    /** As far as the window of today keeps them with that text (005). */
    @Test
    fun theLargeViewIsStillThereWithLargeTextInBothDirections() {
        for ((width, height) in listOf(360 to 640, 640 to 360)) {
            onTheWindow(width, height, open = listOf("guitar_E2", "sax solo", "drums"), fontScale = 1.5f) { ui ->
                with(ui) {
                    saved(ui)
                    fade(ui)
                    for (tag in listOf("tracks_save", "tracks_more", "tracks_info", "waveform", "navigator")) {
                        onNodeWithTag(tag).assertIsDisplayed()
                    }
                    picture("text150_${width}x$height")
                }
            }
        }
    }

    /** To compare with the large pictures: the window where nothing is saved. */
    @Test
    fun picturesOfTodaysWindowWithLargeText() {
        for ((width, height) in listOf(360 to 640, 640 to 360)) {
            val window = TracksApp()
            window.fontScale = 2f
            window.run(width, height, open = listOf("guitar_E2", "sax solo")) {
                with(window) {
                    picture("today_large_window_${width}x$height")
                    onNodeWithTag("tracks_start_plus").performScrollTo()
                    println("today's + at ${width}x$height: ${onNodeWithTag("tracks_start_plus").getBoundsInRoot()}")
                    picture("today_large_start_${width}x$height")
                }
            }
        }
    }

    // Pictures, to look at

    private fun pictures(width: Int, height: Int) {
        val size = "${width}x$height"
        onTheWindow(width, height, open = listOf("guitar_E2", "sax solo", "drums")) { ui ->
            with(ui) {
                tracks.moveTo(state.tracks[1].id, 4 * SECOND)
                tracks.tap(3 * SECOND)
                picture("new_$size")
                click("tracks_more")
                picture("menu_first_$size")
                click("more_export")
                picture("export_$size")
                click("export_cancel")
                click("tracks_back")
                picture("leave_first_$size")
                click("question_cancel")
                disk.onCopy = { throw IOException("No space left on device") }
                click("tracks_save")
                click("save_confirm")
                picture("failed_$size")
                disk.onCopy = null
                click("tracks_save")
                picture("name_$size")
                engine.held = true
                click("save_confirm")
                picture("saving_$size")
                engine.release()
                waitForIdle()
                picture("saved_$size")
                tracks.leave()
                tracks.openProject("guitar_E2")
                waitForIdle()
                picture("opened_$size")
                tracks.choose(state.tracks[1].id)
                fade(ui)
                picture("changes_$size")
                click("tracks_more")
                picture("menu_$size")
                click("more_save_as")
                onNodeWithTag("save_name").performTextReplacement("guitar_E2")
                picture("name_taken_$size")
                click("save_cancel")
                click("tracks_back")
                picture("leave_$size")
                click("question_cancel")
                soundDialog(ui)
                picture("sound_$size")
                click("sound_replace")
                picture("sound_replace_$size")
                click("sound_cancel")
                tracks.openPicker()
                tracks.toggle(recording("voice"))
                waitForIdle()
                picture("picker_$size")
                tracks.closePicker()
                tracks.openPicker()
                tracks.toggle(state.projectSounds[0])
                tracks.addPicked()
                waitForIdle()
                tracks.choose(state.tracks.last().id)
                fade(ui)
                tracks.choose(state.tracks.first().id)
                fade(ui)
                soundDialog(ui)
                picture("sound_shared_$size")
            }
        }
    }

    @Test
    fun picturesAt360x640() = pictures(360, 640)

    @Test
    fun picturesInLandscape() = pictures(640, 360)

    @Test
    fun picturesInAWideWindow() = pictures(1200, 700)
}

package com.muffledduck.app.ui

import android.app.Application
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.width
import com.muffledduck.app.createRecordController
import com.muffledduck.app.fakes.FakeRecorderEngine
import com.muffledduck.app.fakes.FakeRecordingSharer
import com.muffledduck.app.record.TakePhase
import com.muffledduck.app.ui.record.meterColor
import java.io.File
import kotlin.math.pow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Record tab: its states, what is disabled in them, its spoken labels and its two layouts. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = AppShellTest.PORTRAIT)
class RecordToolTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = TestApp()
    private val warning = "Uninstalling the app deletes recordings. Share to keep one."
    private val blocked = "Stop recording to play or manage recordings."

    private fun show(context: ToolContext = app.context) {
        compose.setContent { MuffledDuckApp(context, onRequestMicPermission = {}, initialToolId = "record") }
        compose.waitForIdle()
    }

    /** A recording in the folder. The later [age] is, the newer the file. */
    private fun add(name: String, durationMs: Long? = 3000, age: Int = 0) {
        val file = File(app.folder, "$name.wav")
        FakeRecorderEngine.writeWav(file, durationMs)
        file.setLastModified(1_700_000_000_000 + age * 1000L)
    }

    private fun showWith(vararg names: String) {
        names.forEachIndexed { index, name -> add(name, age = names.size - index) }
        app.record.start()
        show()
    }

    private fun poll(nowNanos: Long = 0) {
        app.record.pollOnce(nowNanos)
        compose.waitForIdle()
    }

    private fun hear(totalMs: Long) {
        app.recorder.hear(totalMs)
        poll()
    }

    private fun click(tag: String) {
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
    }

    private fun bounds(tag: String): DpRect = compose.onNodeWithTag(tag).getBoundsInRootDp()

    private fun SemanticsNodeInteraction.getBoundsInRootDp(): DpRect =
        with(compose.density) {
            val rect = fetchSemanticsNode().boundsInRoot
            DpRect(rect.left.toDp(), rect.top.toDp(), rect.right.toDp(), rect.bottom.toDp())
        }

    private fun levelShare(): Float = bounds("level_fill").width / bounds("level_track").width

    @Test
    fun withoutARecordingItSaysSoAndCanRecord() {
        showWith()
        compose.onNodeWithTag("record_time").assertTextEquals("0:00")
        compose.onNodeWithTag("record_dot").assertDoesNotExist()
        compose.onNodeWithTag("record_button").assertIsEnabled().assertTextContains("Record")
        compose.onNodeWithText("Recordings").assertIsDisplayed()
        compose.onNodeWithText("No recordings yet.").assertIsDisplayed()
        compose.onNodeWithText(warning).assertIsDisplayed()
        compose.onNodeWithText(blocked).assertDoesNotExist()
    }

    @Test
    fun nothingIsSaidToBeEmptyBeforeTheFolderIsRead() {
        show()
        compose.onNodeWithText("No recordings yet.").assertDoesNotExist()
        compose.onNodeWithText(warning).assertIsDisplayed()
        app.record.start()
        compose.waitForIdle()
        compose.onNodeWithText("No recordings yet.").assertIsDisplayed()
    }

    // The meter.

    @Test
    fun theMeterMovesBeforeAnyRecording() {
        show()
        app.recorder.peak = 10f.pow(-18f / 20f)
        poll()
        compose.onNodeWithTag("level_db").assertTextEquals("-18 dB")
        assertEquals(0.7f, levelShare(), 0.01f)
        app.recorder.peak = 10f.pow(-6f / 20f)
        poll()
        compose.onNodeWithTag("level_db").assertTextEquals("-6 dB")
        assertEquals(0.9f, levelShare(), 0.01f)
    }

    @Test
    fun theMeterIsEmptyWhileTheMicrophoneIsOff() {
        showWith("old")
        app.recorder.peak = 0.5f
        poll()
        click("play_old")
        poll()
        compose.onNodeWithTag("level_db").assertTextEquals("– dB")
        compose.onNodeWithTag("level_fill").assertDoesNotExist()
        app.record.playback.pause()
    }

    @Test
    fun theMeterHasTheColorsOfTheTuner() {
        assertEquals(TunerColors.InTune, meterColor(-60f))
        assertEquals(TunerColors.InTune, meterColor(-12f))
        assertEquals(TunerColors.Close, meterColor(-11.9f))
        assertEquals(TunerColors.Close, meterColor(-3f))
        assertEquals(TunerColors.Off, meterColor(-2.9f))
    }

    @Test
    fun aSoundAtTheMaximumIsToldInTextUntilTheNextTake() {
        show()
        compose.onNodeWithTag("level_message").assertTextEquals("")
        app.record.record()
        compose.waitForIdle()
        val top = bounds("record_button").top
        app.recorder.peak = 1f
        hear(1000)
        compose.onNodeWithText("Too loud: move the phone away").assertIsDisplayed()
        assertEquals("Stop does not move under the finger", top, bounds("record_button").top)
        click("record_button")
        poll(10_000_000_000)
        compose.onNodeWithText("Too loud: move the phone away").assertIsDisplayed()
        click("record_button")
        compose.onNodeWithTag("level_message").assertTextEquals("")
    }

    // The take.

    @Test
    fun aTakeGoesFromRecordToStartingToStopToTheList() {
        showWith()
        click("record_button")
        compose.onNodeWithTag("record_button").assertTextContains("Starting…").assertIsNotEnabled()
        compose.onNodeWithTag("record_dot").assertDoesNotExist()
        compose.onNodeWithText(blocked).assertDoesNotExist()
        click("record_button")
        assertEquals(TakePhase.Starting, app.record.state.value.phase)
        assertEquals(1, app.recorder.starts)

        hear(42_500)
        compose.onNodeWithTag("record_button").assertTextContains("Stop").assertIsEnabled()
        compose.onNodeWithTag("record_time").assertTextEquals("0:42")
        compose.onNodeWithTag("record_dot").assertContentDescriptionEquals("Recording")
        compose.onNodeWithText(blocked).assertIsDisplayed()
        compose.onNodeWithTag("record_strip").assertDoesNotExist()

        click("record_button")
        compose.onNodeWithTag("record_button").assertTextContains("Record").assertIsEnabled()
        compose.onNodeWithTag("record_time").assertTextEquals("0:00")
        compose.onNodeWithText(blocked).assertDoesNotExist()
        compose.onNodeWithText("No recordings yet.").assertDoesNotExist()
        assertEquals(1, app.recorder.finishes)
        val name = app.record.recordings.value!!.single().name
        compose.onNodeWithTag("play_$name").assertIsEnabled()
    }

    @Test
    fun whileTheTakeIsSavedNothingCanBeTapped() {
        add("old")
        val engineThread = TestCoroutineScheduler()
        val record = createRecordController(
            app.audio, app.recorder, app.folder, app.calls, app.player, FakeRecordingSharer(),
            CoroutineScope(Dispatchers.Unconfined), StandardTestDispatcher(engineThread), postToMain = { it() },
        )
        record.start()
        engineThread.runCurrent()
        show(ToolContext(app.audio, app.store, record))
        record.record()
        engineThread.runCurrent()
        app.recorder.hear(1000)
        record.pollOnce(0)
        compose.waitForIdle()

        click("record_button")
        assertEquals(TakePhase.Saving, record.state.value.phase)
        compose.onNodeWithTag("record_button").assertTextContains("Stop").assertIsNotEnabled()
        compose.onNodeWithTag("record_time").assertTextEquals("0:01")
        compose.onNodeWithTag("record_dot").assertIsDisplayed()
        compose.onNodeWithText(blocked).assertIsDisplayed()
        compose.onNodeWithTag("play_old").assertIsNotEnabled()

        engineThread.runCurrent()
        compose.waitForIdle()
        compose.onNodeWithTag("record_button").assertTextContains("Record").assertIsEnabled()
        compose.onNodeWithTag("play_old").assertIsEnabled()
    }

    @Test
    fun nothingCanBePlayedFromTheTapOnRecordToTheEndOfTheTake() {
        showWith("old")
        click("record_button")
        compose.onNodeWithTag("play_old").assertIsNotEnabled()
        click("play_old")
        hear(1000)
        compose.onNodeWithTag("play_old").assertIsNotEnabled()
        click("play_old")
        assertEquals(0, app.player.opens)
        assertTrue("the take keeps its microphone", app.tuner.running)
        click("record_button")
        compose.onNodeWithTag("play_old").assertIsEnabled()
    }

    @Test
    fun recordStopsThePlayback() {
        showWith("old")
        click("play_old")
        assertTrue(app.player.playing)
        click("record_button")
        assertNull(app.player.file)
        compose.onNodeWithTag("playback_slider").assertDoesNotExist()
        compose.onNodeWithTag("play_old").assertContentDescriptionEquals("Play old")
    }

    @Test
    fun recordNeedsThePermissionButPlayingDoesNot() {
        app.audio.setMicPermission(false)
        showWith("old")
        compose.onNodeWithText("Recording needs the microphone.").assertIsDisplayed()
        compose.onNodeWithTag("record_button").assertIsNotEnabled()
        click("record_button")
        assertEquals(TakePhase.Idle, app.record.state.value.phase)
        compose.onNodeWithTag("play_old").assertIsEnabled()
        click("play_old")
        assertTrue(app.player.playing)
        app.record.playback.pause()
    }

    @Test
    fun aMicrophoneErrorDisablesRecordOnly() {
        app.tuner.micAvailable = false
        showWith("old")
        compose.onNodeWithText("could not open the microphone").assertIsDisplayed()
        compose.onNodeWithTag("record_button").assertIsNotEnabled()
        compose.onNodeWithTag("play_old").assertIsEnabled()
    }

    // Playback.

    @Test
    fun aRecordingIsPlayedMovedAndPaused() {
        showWith("old")
        compose.onNodeWithTag("playback_slider").assertDoesNotExist()
        compose.onNodeWithTag("play_old").assertContentDescriptionEquals("Play old")
        click("play_old")
        assertTrue(app.player.playing)
        compose.onNodeWithTag("play_old").assertContentDescriptionEquals("Pause old")
        compose.onNodeWithContentDescription("Position").assertIsDisplayed()
        compose.onNodeWithTag("playback_time").assertTextEquals("0:00")
        compose.onNodeWithTag("playback_total").assertTextEquals("0:03")

        compose.onNodeWithTag("playback_slider").performSemanticsAction(SemanticsActions.SetProgress) { it(2000f) }
        compose.waitForIdle()
        assertEquals(2000L, app.player.positionMs)
        compose.onNodeWithTag("playback_time").assertTextEquals("0:02")

        click("play_old")
        assertFalse(app.player.playing)
        compose.onNodeWithTag("play_old").assertContentDescriptionEquals("Play old")
        compose.onNodeWithTag("playback_time").assertTextEquals("0:02")

        click("play_old")
        app.player.finish()
        compose.waitForIdle()
        compose.onNodeWithTag("play_old").assertContentDescriptionEquals("Play old")
        compose.onNodeWithTag("playback_time").assertTextEquals("0:00")
    }

    @Test
    fun playingASecondRecordingStopsTheFirst() {
        showWith("one", "two")
        click("play_one")
        click("play_two")
        assertEquals("two.wav", app.player.file?.name)
        compose.onNodeWithTag("play_one").assertContentDescriptionEquals("Play one")
        compose.onNodeWithTag("play_two").assertContentDescriptionEquals("Pause two")
        assertEquals(1, compose.onAllNodesWithTag("playback_slider").fetchSemanticsNodes().size)
        app.record.playback.pause()
    }

    @Test
    fun aRecordingThatCannotBePlayedSaysSo() {
        app.player.canOpen = false
        showWith("old")
        compose.onNodeWithText("Cannot be played now.").assertDoesNotExist()
        click("play_old")
        compose.onNodeWithText("Cannot be played now.").assertIsDisplayed()
        compose.onNodeWithTag("playback_slider").assertDoesNotExist()
        compose.onNodeWithTag("play_old").assertIsEnabled().assertContentDescriptionEquals("Play old")
    }

    // The list.

    @Test
    fun aRowTellsTheLengthAndTheSize() {
        val file = File(app.folder, "long.wav")
        file.writeText("42000".padStart(6_000_000, '0'))
        add("damaged", durationMs = null)
        app.record.start()
        show()
        compose.onNodeWithText("0:42 · 6.0 MB").assertIsDisplayed()
        // Listed without a length.
        compose.onNodeWithText("damaged").assertIsDisplayed()
        compose.onNodeWithText("0.0 MB").assertIsDisplayed()
    }

    @Test
    fun onlyTheListScrolls() {
        showWith(*Array(30) { "take $it" })
        val button = bounds("record_button")
        compose.onNodeWithTag("recording_list").performScrollToNode(hasTestTag("recording_take 29"))
        compose.onNodeWithTag("recording_take 29").assertIsDisplayed()
        compose.onNodeWithTag("recording_take 0").assertDoesNotExist()
        compose.onNodeWithTag("record_button").assertIsDisplayed()
        assertEquals(button, bounds("record_button"))
        compose.onNodeWithText(warning).assertIsDisplayed()
    }

    // Where the list stands. It keeps its first visible row in place when rows are added above it.

    private val thirty = Array(30) { "take $it" }

    private fun scrollTo(name: String) {
        compose.onNodeWithTag("recording_list").performScrollToNode(hasTestTag("recording_$name"))
        compose.waitForIdle()
    }

    private fun takeOneSecond(): String {
        click("record_button")
        hear(1000)
        click("record_button")
        return app.record.recordings.value!!.first().name
    }

    private fun recording(name: String) = app.record.recordings.value!!.single { it.name == name }

    private fun assertStillAtTheBottom() {
        compose.waitForIdle()
        compose.onNodeWithTag("recording_take 29").assertIsDisplayed()
    }

    @Test
    fun theNewTakeIsShownAboveTheOneThatWasFirst() {
        showWith("guitar_E2")
        val name = takeOneSecond()
        compose.onNodeWithTag("recording_$name").assertIsDisplayed()
    }

    @Test
    fun theNewTakeIsShownFromTheBottomOfTheList() {
        showWith(*thirty)
        scrollTo("take 29")
        val name = takeOneSecond()
        compose.onNodeWithTag("recording_$name").assertIsDisplayed()
    }

    @Test
    fun theListStaysWhereItIsWhenItChangesOtherwise() {
        showWith(*thirty)
        scrollTo("take 29")
        // The first one goes, then the new first one gets another name.
        app.record.delete(recording("take 0"))
        assertStillAtTheBottom()
        app.record.rename(recording("take 1"), "renamed")
        assertStillAtTheBottom()
        // One more in the list, but not a newer one.
        add("older", age = -1)
        app.record.rename(recording("take 2"), "two")
        assertStillAtTheBottom()
    }

    @Test
    fun theListStaysWhereItIsWhenTheScreenIsRecreated() {
        thirty.forEachIndexed { index, name -> add(name, age = thirty.size - index) }
        app.record.start()
        val restoration = StateRestorationTester(compose)
        restoration.setContent { MuffledDuckApp(app.context, onRequestMicPermission = {}, initialToolId = "record") }
        scrollTo("take 29")
        restoration.emulateSavedInstanceStateRestore()
        assertStillAtTheBottom()
    }

    @Test
    fun aTakeThatAppearsWhileTheScreenIsRecreatedIsShown() {
        thirty.forEachIndexed { index, name -> add(name, age = thirty.size - index) }
        app.record.start()
        var whileGone = {}
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            DisposableEffect(Unit) { onDispose { whileGone() } }
            MuffledDuckApp(app.context, onRequestMicPermission = {}, initialToolId = "record")
        }
        scrollTo("take 29")
        // After the state was saved: the list is read again with one more, newer than all.
        whileGone = {
            whileGone = {} // the content is disposed again at the end of the test
            add("new", age = 100)
            app.record.rename(recording("take 5"), "five")
        }
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        compose.onNodeWithTag("recording_new").assertIsDisplayed()
    }

    @Test
    fun theSliderOfTheLowestRowIsBroughtIntoView() {
        showWith(*thirty)
        // The rows touch each other, so the lowest one that can be seen reaches the edge: its slider opens below.
        val lowest = thirty.last { name ->
            compose.onAllNodesWithTag("recording_$name").fetchSemanticsNodes().any { it.boundsInRoot.height > 0f }
        }
        compose.onNodeWithTag("play_$lowest").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertOnScreen("playback_slider")
        assertTrue(bounds("playback_slider").bottom <= bounds("recording_list").bottom)
        app.record.playback.pause()
    }

    // The position.

    private fun moveThePlayerTo(positionMs: Long) {
        app.player.positionMs = positionMs
        compose.waitUntil(5000) { app.record.playback.state.value.positionMs == positionMs }
        compose.waitForIdle()
    }

    private fun sliderValue(): Float =
        compose.onNodeWithTag("playback_slider").fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current

    @Test
    fun theShownPositionAdvancesWhilePlaying() {
        showWith("old")
        click("play_old")
        moveThePlayerTo(2000)
        compose.onNodeWithTag("playback_time").assertTextEquals("0:02")
        assertEquals(2000f, sliderValue(), 0f)
        assertEquals(0, app.player.seeks)
        app.record.playback.pause()
    }

    @Test
    fun theSliderStaysUnderTheFingerUntilItIsLifted() {
        showWith("old")
        click("play_old")
        val slider = compose.onNodeWithTag("playback_slider")
        slider.performTouchInput { down(Offset(width * 0.2f, height / 2f)) }
        compose.waitForIdle()
        repeat(4) {
            slider.performTouchInput { moveBy(Offset(width * 0.15f, 0f)) }
            compose.waitForIdle()
        }
        assertTrue("the drag moved nothing", app.player.seeks > 0)
        val held = sliderValue()
        assertTrue("dragged to $held", held > 500f)
        moveThePlayerTo(100)
        assertEquals(held, sliderValue(), 0f)
        compose.onNodeWithTag("playback_time").assertTextEquals("0:0${(held / 1000).toInt()}")
        compose.onNodeWithTag("playback_slider").performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(100f, sliderValue(), 0f)
        compose.onNodeWithTag("playback_time").assertTextEquals("0:00")
        app.record.playback.pause()
    }

    @Test
    @Config(qualifiers = SMALL_LANDSCAPE)
    fun anUnreadableRecordingHasNoLengthInLandscape() {
        add("damaged", durationMs = null)
        app.record.start()
        show()
        compose.onNodeWithText("damaged").assertIsDisplayed()
        compose.onNodeWithText("0:00", substring = true).assertExists() // the time above the meter, and no other
        compose.onNodeWithText("MB", substring = true).assertDoesNotExist()
        compose.onNodeWithTag("play_damaged").assertIsEnabled()
    }

    // Long names and large text.

    @Test
    @Config(qualifiers = SMALL_PORTRAIT)
    fun aLongNameLeavesItsPlayButtonInPortrait() {
        showWith(LONG_NAME)
        assertOnScreen("recording_$LONG_NAME", "play_$LONG_NAME")
    }

    @Test
    @Config(qualifiers = SMALL_LANDSCAPE)
    fun aLongNameLeavesItsPlayButtonInLandscape() {
        showWith(LONG_NAME)
        assertOnScreen("recording_$LONG_NAME", "play_$LONG_NAME")
    }

    @Test
    @Config(qualifiers = SMALL_PORTRAIT)
    fun withLargeTextStopCanBeUsedAndTheListKeepsSomeHeight() {
        add("old")
        app.record.start()
        compose.setContent {
            LargeText { MuffledDuckApp(app.context, onRequestMicPermission = {}, initialToolId = "record") }
        }
        app.record.record()
        compose.waitForIdle()
        app.recorder.peak = 1f
        hear(42_000)
        assertOnScreen("record_button", "uninstall_warning")
        val list = bounds("recording_list")
        assertTrue("the list: $list", (list.bottom - list.top).value >= 72f)
        click("record_button")
        assertEquals(TakePhase.Idle, app.record.state.value.phase)
    }

    // Recreation, as at a rotation.

    private fun recreatedDuring(begin: () -> Unit, check: () -> Unit) {
        add("old")
        app.record.start()
        val keepOn = mutableListOf<Boolean>()
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            MuffledDuckApp(app.context, onRequestMicPermission = {}, onKeepScreenOn = { keepOn.add(it) })
        }
        click("nav_record")
        begin()
        compose.waitForIdle()
        assertTrue(keepOn.last())
        val starts = app.tuner.startCount
        val told = keepOn.size
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        assertEquals(starts, app.tuner.startCount)
        assertEquals("told again, and only to stay on", listOf(true), keepOn.drop(told))
        compose.onNodeWithTag("tool_record").assertIsDisplayed()
        check()
    }

    @Test
    fun aTakeGoesOnWhenTheScreenIsRecreated() = recreatedDuring(
        begin = {
            app.record.record()
            hear(5000)
        },
        check = {
            compose.onNodeWithTag("record_time").assertTextEquals("0:05")
            compose.onNodeWithTag("record_button").assertTextContains("Stop").assertIsEnabled()
            assertEquals(1, app.recorder.starts)
            assertEquals(0, app.recorder.finishes)
        },
    )

    @Test
    fun playbackGoesOnWhenTheScreenIsRecreated() = recreatedDuring(
        begin = { click("play_old") },
        check = {
            assertTrue(app.player.playing)
            assertEquals(1, app.player.opens)
            compose.onNodeWithTag("play_old").assertContentDescriptionEquals("Pause old")
            app.record.playback.pause()
        },
    )

    // The layouts.

    private fun assertOnScreen(vararg tags: String) {
        val screen = compose.onRoot().getBoundsInRootDp()
        for (tag in tags) {
            compose.onNodeWithTag(tag).assertIsDisplayed()
            val node = compose.onNodeWithTag(tag).fetchSemanticsNode()
            val rect = bounds(tag)
            // boundsInRoot is clipped: a node that is cut off is smaller than its own size.
            with(compose.density) {
                assertEquals("$tag is cut off", node.size.width.toDp().value, rect.width.value, 1f)
                assertEquals("$tag is cut off", node.size.height.toDp().value, (rect.bottom - rect.top).value, 1f)
            }
            assertTrue("$tag: $rect in $screen", rect.right <= screen.right && rect.bottom <= screen.bottom)
        }
    }

    private fun showTooLoudTake() {
        showWith("2026-12-22 14.30.05", "guitar_E2")
        app.record.record()
        compose.waitForIdle()
        app.recorder.peak = 1f
        hear(42_000)
    }

    private val controls = arrayOf("record_time", "level_track", "level_db", "level_message", "record_button")

    @Test
    @Config(qualifiers = SMALL_PORTRAIT)
    fun nothingIsCutOffOnASmallScreenInPortrait() {
        showTooLoudTake()
        assertOnScreen(*controls, "recording_2026-12-22 14.30.05", "play_guitar_E2", "uninstall_warning")
        assertTrue(bounds("recording_list").top >= bounds("record_button").bottom)
    }

    @Test
    @Config(qualifiers = SMALL_LANDSCAPE)
    fun nothingIsCutOffOnASmallScreenInLandscape() {
        showTooLoudTake()
        compose.onNodeWithTag("layout_landscape").assertExists()
        compose.onNodeWithTag("open_settings_sheet").assertDoesNotExist()
        assertOnScreen(*controls, "recording_2026-12-22 14.30.05", "play_guitar_E2", "uninstall_warning", "nav_settings")
        assertTrue("the list is beside the controls", bounds("recording_list").left >= bounds("record_button").right)
        // Short rows: the length, without the size.
        compose.onNodeWithText("0:03 · 0.0 MB").assertDoesNotExist()
    }

    companion object {
        const val LONG_NAME = "sax and guitar, second movement, slower, with the new reed 2"
        const val SMALL_PORTRAIT = "w360dp-h640dp-port-xhdpi"
        const val SMALL_LANDSCAPE = "w640dp-h360dp-land-xhdpi"
    }
}

/** The content with the phone's font size set to 1.5. */
@Composable
internal fun LargeText(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 1.5f), content = content)
}

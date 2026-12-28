package com.muffledduck.app.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.record.Recording
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.tracks.VolumeState
import com.muffledduck.app.ui.tracks.volumeText
import com.muffledduck.app.tracks.Shapes
import com.muffledduck.app.tracks.Tool
import com.muffledduck.app.tracks.ticksAt
import java.io.File
import kotlin.math.abs
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private const val RATE = 48_000L
private const val SECOND = TICKS_PER_SECOND.toLong()

/** Frames of a block of 10 ms at [RATE]. */
private const val BLOCK = 480L

private const val PAUSES = "Pauses are not changed."
private const val NO_SOUND = "No sound found: select a part to change it."
private const val ONE_SOUND = "One sound, without a pause. Select a part to change it."
private const val GONE = "guitar_E2 can no longer be read. Remove it."
private const val AT_SHARED = "At the shared volume"

/** Sounds of one second each, the first at 1 s, a second of exact silence between. In dB. */
private val THREE = listOf(-10.0, -16.0, -22.0)

/** The window with the panel of the Volume tool and what is drawn and dragged on the waveform (design 008, part 2). */
@OptIn(ExperimentalTestApi::class)
class VolumePanelTest {
    private fun onTheWindow(
        windowWidth: Int = 1000,
        windowHeight: Int = 640,
        sounds: List<Double> = THREE,
        fontScale: Float = 1f,
        open: List<String> = listOf("guitar_E2"),
        block: TracksApp.(DesktopComposeUiTest) -> Unit,
    ) {
        val window = TracksApp()
        window.fontScale = fontScale
        window.app.tracking.powers = { read, length ->
            val powers = FloatArray(((length + BLOCK - 1) / BLOCK).toInt())
            sounds.forEachIndexed { index, db ->
                val first = 100 + index * 200
                for (at in first until minOf(first + 100, powers.size)) {
                    powers[at] = 10.0.pow((db + 0.691) / 10).toFloat()
                }
            }
            for (gain in read.edits.flatMap { it.gains }) {
                for (at in (gain.range.first / BLOCK).toInt() until (gain.range.end / BLOCK).toInt()) {
                    powers[at] *= 10f.pow(gain.centibels / 1000f)
                }
            }
            powers
        }
        window.run(windowWidth, windowHeight, open = open) { window.block(this) }
    }

    private fun TracksApp.volumeFromTools(ui: DesktopComposeUiTest) = with(ui) {
        onNodeWithTag("tracks_tools").performScrollTo()
        click("tracks_tools")
        click("tools_volume")
    }

    /** The hundredths of dB of the volume edits, in the order of the edits. */
    private val TracksApp.gains: List<Int>
        get() = current.edits.filter { it.kind == EditKind.Volume }.flatMap { edit -> edit.gains.map { it.centibels } }

    private val TracksApp.sounds: List<FrameRange> get() = checkNotNull(state.volume).sounds

    private fun TracksApp.choose(ui: DesktopComposeUiTest, index: Int) = with(ui) {
        tracks.select(sounds[index])
        waitForIdle()
    }

    private fun TracksApp.tapOn(ui: DesktopComposeUiTest, tag: String) = with(ui) {
        onNodeWithTag(tag).performScrollTo().performClick()
        waitForIdle()
    }

    // The buttons (AC1, AC24)

    @Test
    fun volumeIsBesideUnselectAndRepeatAndKeepsTheSelection() {
        for ((width, height) in listOf(1000 to 640, 360 to 640, 640 to 360)) {
            onTheWindow(width, height) { ui ->
                with(ui) {
                    val part = FrameRange(RATE, 3 * RATE)
                    tracks.select(part)
                    waitForIdle()
                    for (tag in listOf("tracks_unselect", "tracks_repeat", "tracks_volume")) {
                        onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
                        enabled(tag)
                    }
                    tapOn(this, "tracks_volume")
                    assertEquals(Tool.Volume, state.tool)
                    assertEquals(part, state.selection)
                    tapOn(this, "volume_done")
                    assertNull(state.tool)
                    assertEquals("Done keeps the selection", part, state.selection)
                    onNodeWithTag("tracks_volume").assertExists()
                }
            }
        }
    }

    @Test
    fun toolsHasVolumeAndTheNothingChosenPanelFollows() = onTheWindow { ui ->
        with(ui) {
            volumeFromTools(this)
            assertEquals(Tool.Volume, state.tool)
            onNodeWithTag("volume_even_out_all").assertTextContains("Even out all")
            onNodeWithTag("volume_done").assertTextContains("Done")
            text("volume_pauses", PAUSES)
            text("tracks_info", "3 sounds. Tap one, or even out all.")
            enabled("volume_even_out_all", "volume_done")
            gone("volume_minus", "volume_plus", "volume_value", "volume_even_out", "tracks_unselect", "tracks_tools")
        }
    }

    // A chosen sound (AC17)

    @Test
    fun aTapOnASoundSelectsItAndSaysHowFarItIsFromTheSharedVolume() = onTheWindow { ui ->
        with(ui) {
            volumeFromTools(this)
            for ((index, line) in listOf(
                "6 dB louder than the shared volume",
                AT_SHARED,
                "6 dB softer than the shared volume",
            ).withIndex()) {
                onNodeWithTag("waveform").performTouchInput {
                    down(Offset(across((3 + 4 * index) * SECOND / 2, state.view), height / 2f))
                    up()
                }
                waitForIdle()
                assertEquals(sounds[index], state.selection)
                text("tracks_info", line)
            }
            text("volume_value", "0 dB")
            onNodeWithTag("volume_even_out").assertTextContains("Even out")
            enabled("volume_minus", "volume_plus", "volume_even_out", "tracks_unselect", "volume_done")
            gone("volume_even_out_all", "volume_pauses")
            tapOn(this, "tracks_unselect")
            assertEquals(Tool.Volume, state.tool)
            assertNull(state.selection)
            gone("volume_minus")
        }
    }

    @Test
    fun aPartChosenByHandIsComparedWithTheSharedVolume() = onTheWindow { ui ->
        with(ui) {
            volumeFromTools(this)
            // The second half of the soft sound.
            tracks.select(FrameRange(11 * RATE / 2, 6 * RATE))
            waitForIdle()
            text("tracks_info", "6 dB softer than the shared volume")
            // Silence cannot be measured: there is nothing to compare.
            tracks.select(FrameRange(7 * RATE, 8 * RATE))
            waitForIdle()
            text("tracks_info", "3 sounds. Tap one, or even out all.")
        }
    }

    @Test
    fun minusAndPlusChangeTheSelectionByOneDecibel() = onTheWindow { ui ->
        with(ui) {
            volumeFromTools(this)
            choose(this, 1)
            tapOn(this, "volume_plus")
            tapOn(this, "volume_plus")
            text("volume_value", "+2 dB")
            assertEquals(listOf(200), gains)
            text("tracks_info", "2 dB louder than the shared volume")
            repeat(3) { tapOn(this, "volume_minus") }
            text("volume_value", "-1 dB")
            assertEquals(listOf(-100), gains)
            tapOn(this, "volume_done")
            click("tracks_undo")
            assertEquals(emptyList<Int>(), gains)
        }
    }

    @Test
    fun evenOutChangesTheSelectionOnlyAndEvenOutAllEverySound() = onTheWindow { ui ->
        with(ui) {
            volumeFromTools(this)
            choose(this, 2)
            tapOn(this, "volume_even_out")
            assertEquals(listOf(600), gains)
            text("tracks_info", AT_SHARED)
            tapOn(this, "tracks_unselect")
            tapOn(this, "volume_even_out_all")
            assertEquals(listOf(600, -600), gains)
        }
    }

    @Test
    fun soundsThatCannotGoAllTheWayAreSaid() {
        for ((sounds, line) in listOf(
            listOf(-10.0, -10.0, -40.0) to "1 sound could not be brought all the way.",
            listOf(-10.0, -10.0, -10.0, -40.0, -40.0) to "2 sounds could not be brought all the way.",
        )) {
            onTheWindow(sounds = sounds) { ui ->
                with(ui) {
                    volumeFromTools(this)
                    tapOn(this, "volume_even_out_all")
                    text("tracks_info", line)
                }
            }
        }
    }

    // The states (AC22)

    private fun handOnlyWorks(sounds: List<Double>, line: String) = onTheWindow(sounds = sounds) { ui ->
        with(ui) {
            volumeFromTools(this)
            text("tracks_info", line)
            disabled("volume_even_out_all")
            enabled("volume_done")
            tracks.select(FrameRange(7 * RATE, 8 * RATE))
            waitForIdle()
            tapOn(this, "volume_plus")
            assertEquals(listOf(100), gains)
            tapOn(this, "volume_minus")
            tapOn(this, "volume_minus")
            assertEquals(listOf(-100), gains)
        }
    }

    @Test
    fun withoutASoundItSaysSoAndAPartIsChangedByHand() = handOnlyWorks(emptyList(), NO_SOUND)

    @Test
    fun withOneSoundItSaysSoAndAPartIsChangedByHand() = handOnlyWorks(listOf(-10.0), ONE_SOUND)

    @Test
    fun whileTheSoundsAreFoundOnlyDoneWorks() = onTheWindow { ui ->
        with(ui) {
            engine.held = true
            volumeFromTools(this)
            text("tracks_info", "Finding the sounds\u2026")
            disabled("volume_even_out_all")
            enabled("volume_done")
            tapOn(this, "volume_done")
            assertNull(state.tool)
            engine.release()
        }
    }

    @Test
    fun aFileThatCannotBeReadIsNeverSaidToHaveNoSound() = onTheWindow { ui ->
        with(ui) {
            app.tracking.unreadable.add(recording("guitar_E2").file)
            volumeFromTools(this)
            text("tracks_info", GONE)
            // A selection and its end clear the errors of the window.
            tracks.select(FrameRange(RATE, 2 * RATE))
            waitForIdle()
            text("tracks_info", GONE)
            disabled("volume_minus", "volume_plus", "volume_even_out", "tracks_unselect")
            tracks.removeSelection()
            waitForIdle()
            text("tracks_info", GONE)
            disabled("volume_even_out_all")
            enabled("volume_done")
        }
    }

    @Test
    fun aTakeDisablesTheControlsAndDoneStillCloses() = onTheWindow { ui ->
        with(ui) {
            volumeFromTools(this)
            choose(this, 0)
            takeStarts()
            disabled("volume_minus", "volume_plus", "volume_even_out", "tracks_unselect")
            enabled("volume_done")
            tapOn(this, "volume_done")
            assertNull(state.tool)
        }
    }

    @Test
    fun minusAndPlusStopAtTheLimitsOfOneChange() = onTheWindow { ui ->
        with(ui) {
            volumeFromTools(this)
            choose(this, 1)
            repeat(18) { tracks.changeVolume(1) }
            waitForIdle()
            disabled("volume_plus")
            enabled("volume_minus")
            repeat(48) { tracks.changeVolume(-1) }
            waitForIdle()
            disabled("volume_minus")
            enabled("volume_plus")
            assertEquals(listOf(-3000), gains)
        }
    }

    /** The second line of a tool that has no sounds to tell of. */
    private fun textWithoutSounds(unreadable: Boolean, givenUp: Boolean): String {
        val volume = VolumeState(false, emptyList(), emptyList(), null, 0, 0, unreadable, givenUp)
        val track = Track(1, Recording("s", File("s.wav"), 1, 1000), 48_000, 4 * RATE, 2_400, 1f)
        return volumeText(TracksState(tracks = listOf(track), currentId = 1, volume = volume), volume)
    }

    @Test
    fun anUnreadableSoundIsNotSaidToHaveNoSound() {
        assertEquals("s can no longer be read. Remove it.", textWithoutSounds(unreadable = true, givenUp = false))
    }

    @Test
    fun aSearchGivenUpIsNotSaidToHaveFoundNoSound() {
        assertEquals("Stop recording to edit.", textWithoutSounds(unreadable = false, givenUp = true))
    }

    @Test
    fun aSilentPartCanBeChangedButNotEvenedOut() = onTheWindow { ui ->
        with(ui) {
            volumeFromTools(this)
            tracks.select(FrameRange(7 * RATE, 8 * RATE))
            waitForIdle()
            disabled("volume_even_out")
            enabled("volume_minus", "volume_plus", "tracks_unselect", "volume_done")
            text("tracks_info", "3 sounds. Tap one, or even out all.")
            drag({ Offset(across(15 * SECOND / 2, state.view), height / 2f) }, Offset(0f, -60f))
            assertEquals(listOf(1000), gains)
        }
    }

    @Test
    fun whatCouldNotGoAllTheWayIsNoLongerSaidOnceADragStarts() = onTheWindow(sounds = listOf(-10.0, -10.0, -40.0)) {
        with(it) {
            volumeFromTools(this)
            choose(this, 2)
            tapOn(this, "volume_even_out")
            text("tracks_info", "1 sound could not be brought all the way.")
            drag(inTheThird(), Offset(0f, -30f), then = {})
            text("tracks_info", "7 dB softer than the shared volume")
            onNodeWithTag("waveform").performTouchInput { up() }
        }
    }

    @Test
    fun theWaveformFollowsTheDrag() = onTheWindow { ui ->
        with(ui) {
            val plain = image("waveform")
            val color = plain[plain.across(8 * SECOND, state.view).toInt(), plain.height / 2]
            volumeFromTools(this)
            choose(this, 2)
            fun tall() = image("waveform").let { it.tall(it.across(17 * SECOND / 2, state.view).toInt(), color) }
            val before = tall()
            drag(inTheThird(), Offset(0f, -60f), then = {})
            val during = tall()
            // The raised part no longer fits: the whole track is drawn smaller, also what is not raised.
            assertTrue("the waveform follows the finger: $before $during", during < before / 2)
            onNodeWithTag("waveform").performTouchInput { up() }
            waitForIdle()
            assertEquals("and is as shown at the release", during, tall())
        }
    }

    /** In the middle of the third sound, from 5 s to 6 s. */
    private fun TracksApp.inTheThird(): TouchInjectionScope.() -> Offset =
        { Offset(across(11 * SECOND / 2, state.view), height / 2f) }

    // What a drag must not do

    @Test
    fun aTapInsideTheSelectionIsStillATap() = onTheWindow { ui ->
        with(ui) {
            volumeFromTools(this)
            tracks.select(FrameRange(RATE, 6 * RATE))
            waitForIdle()
            onNodeWithTag("waveform").performTouchInput {
                down(Offset(across(7 * SECOND / 2, state.view), height / 2f))
                up()
            }
            waitForIdle()
            assertEquals(sounds[1], state.selection)
        }
    }

    @Test
    fun anUpwardDragThatStartsOnAGripMovesTheGripAndNotTheVolume() = onTheWindow { ui ->
        with(ui) {
            volumeFromTools(this)
            choose(this, 1)
            val part = checkNotNull(state.selection)
            val end = current.ticksAt(part.end)
            // The grip is the half disc at the bottom, outside the selection; its inner edge is in it.
            drag({ Offset(across(end, state.view), height - 16.dp.toPx()) }, Offset(40f, -100f))
            assertEquals(emptyList<Int>(), gains)
            assertEquals(part.first, state.selection?.first)
            assertTrue(checkNotNull(state.selection).end > part.end)
        }
    }

    @Test
    fun closingTheToolDuringADragChangesNothing() = onTheWindow { ui ->
        with(ui) {
            volumeFromTools(this)
            choose(this, 1)
            drag(inTheSecond(), Offset(0f, -60f), then = {})
            tracks.closeTool()
            waitForIdle()
            onNodeWithTag("waveform").performTouchInput { up() }
            waitForIdle()
            assertEquals(emptyList<Int>(), gains)
        }
    }

    @Test
    fun aRotationDuringADragChangesNothing() = onTheWindow { ui ->
        with(ui) {
            volumeFromTools(this)
            choose(this, 1)
            drag(inTheSecond(), Offset(0f, -60f), then = {})
            width = 360
            waitForIdle()
            assertEquals(emptyList<Int>(), gains)
            text("volume_value", "0 dB")
        }
    }

    // Save this sound turned down (AC21)

    @Test
    fun theSecondLineSaysByHowMuchTheLevelWasRaised() {
        val window = TracksApp(withProjects = true)
        window.run {
            window.tracks.save()
            waitForIdle()
            window.tracks.saveNamed("Jam")
            waitForIdle()
            window.tracks.select(FrameRange(0, 5 * RATE))
            window.tracks.apply(EditKind.Trim)
            waitForIdle()
            window.app.tracking.onStep = {
                val parts = window.app.tracking.writes.last().program.parts
                window.app.tracking.turnedDownDb = if (parts.first().levelDb == 0) 3.2f else 0f
            }
            window.tracks.saveSound(true, "")
            waitForIdle()
            onNodeWithTag("tracks_info").assertTextEquals("Saved in Jam. Level raised by 4 dB, to sound the same.")
        }
    }

    // A take during the search (AC22)

    @Test
    fun aTakeDuringTheSearchNeverSaysThatNoSoundWasFound() = onTheWindow { ui ->
        with(ui) {
            engine.held = true
            volumeFromTools(this)
            // No take starts while the engine is held: frames of this state are drawn for a second, then it says so.
            val failure = assertThrows(IllegalStateException::class.java) { takeStarts(within = 1_000) }
            assertEquals("no take started", failure.message)
            waitForIdle()
            text("tracks_info", "Stop recording to edit.")
            disabled("volume_even_out_all")
            enabled("volume_done")
            engine.release()
            waitForIdle()
            text("tracks_info", "Stop recording to edit.")
        }
    }

    // A sound out of view (AC24)

    @Test
    fun aSoundChosenWithAnActionIsBroughtIntoView() = onTheWindow { ui ->
        with(ui) {
            volumeFromTools(this)
            tracks.show(FrameRange(0, 2 * SECOND))
            waitForIdle()
            act("Choose the next sound")
            act("Choose the next sound")
            val part = checkNotNull(state.selection)
            assertEquals(sounds[1], part)
            assertTrue(state.view.first <= current.ticksAt(part.first))
            assertTrue(state.view.end >= current.ticksAt(part.end))
            act("Choose the sound before")
            assertTrue(state.view.first <= current.ticksAt(checkNotNull(state.selection).first))
        }
    }

    // Without dragging, with spoken labels alone (AC24)

    private fun DesktopComposeUiTest.actions() =
        onNodeWithTag("waveform").fetchSemanticsNode().config[SemanticsActions.CustomActions]

    private fun DesktopComposeUiTest.act(label: String) {
        val actions = actions()
        runOnIdle { actions.single { it.label == label }.action() }
        waitForIdle()
    }

    @Test
    fun aSoundIsChosenWithTheActionsOfTheWaveform() = onTheWindow { ui ->
        with(ui) {
            volumeFromTools(this)
            act("Choose the next sound")
            assertEquals(sounds[0], state.selection)
            act("Choose the next sound")
            act("Choose the next sound")
            assertEquals(sounds[2], state.selection)
            act("Choose the next sound")
            assertEquals("there is none after the last", sounds[2], state.selection)
            act("Choose the sound before")
            assertEquals(sounds[1], state.selection)
            tapOn(this, "tracks_unselect")
            tracks.tap(8 * SECOND)
            waitForIdle()
            act("Choose the sound before")
            assertEquals(sounds[2], state.selection)
            tapOn(this, "volume_done")
            assertTrue(actions().none { it.label.startsWith("Choose") })
        }
    }

    @Test
    fun theControlsHaveTheirSpokenLabels() = onTheWindow { ui ->
        with(ui) {
            volumeFromTools(this)
            choose(this, 0)
            repeat(4) { tapOn(this, "volume_plus") }
            onNodeWithTag("volume_minus").assertContentDescriptionEquals("Softer")
            onNodeWithTag("volume_plus").assertContentDescriptionEquals("Louder")
            onNodeWithTag("volume_even_out").assertContentDescriptionEquals("Even out the selected part")
            onNodeWithTag("volume_value").assertContentDescriptionEquals("Volume of the selected part, +4 dB")
            val value = onNodeWithTag("volume_value").fetchSemanticsNode().config
            assertEquals(LiveRegionMode.Polite, value[SemanticsProperties.LiveRegion])
        }
    }

    private fun allReachedAt(width: Int, height: Int, fontScale: Float = 1f) =
        onTheWindow(width, height, fontScale = fontScale, open = listOf("guitar_E2", "sax solo", "drums")) { ui ->
            with(ui) {
                val before = onNodeWithTag("tracks_panel").fetchSemanticsNode().size.height
                volumeFromTools(this)
                for (tag in listOf("volume_even_out_all", "volume_done", "volume_pauses")) {
                    onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
                }
                choose(this, 0)
                val chosen = listOf(
                    "volume_minus", "volume_value", "volume_plus", "volume_even_out", "volume_done", "tracks_unselect",
                )
                for (tag in chosen) {
                    onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
                }
                // In portrait the panel keeps its height (design 008).
                if (width < height) {
                    assertEquals(before, onNodeWithTag("tracks_panel").fetchSemanticsNode().size.height)
                }
            }
        }

    @Test
    fun everyControlIsReachedAt360x640() = allReachedAt(360, 640)

    @Test
    fun everyControlIsReachedInLandscape() = allReachedAt(640, 360)

    @Test
    fun everyControlIsReachedWithLargeText() = allReachedAt(360, 640, 1.5f)

    // The drag (AC18)

    /** One finger from [start] by [by], in two moves, then [then]. */
    private fun DesktopComposeUiTest.drag(
        start: TouchInjectionScope.() -> Offset,
        by: Offset,
        then: TouchInjectionScope.() -> Unit = { up() },
    ) {
        onNodeWithTag("waveform").performTouchInput {
            val from = start()
            down(from)
            moveTo(from + by / 2f)
            moveTo(from + by)
            then()
        }
        waitForIdle()
    }

    /** In the middle of the second sound, from 3 s to 4 s. */
    private fun TracksApp.inTheSecond(): TouchInjectionScope.() -> Offset =
        { Offset(across(7 * SECOND / 2, state.view), height / 2f) }

    @Test
    fun aDragUpOrDownInsideTheSelectionChangesItsVolume() = onTheWindow { ui ->
        with(ui) {
            volumeFromTools(this)
            choose(this, 1)
            val part = state.selection
            drag(inTheSecond(), Offset(3f, -60f))
            assertEquals(listOf(1000), gains)
            assertEquals(part, state.selection)
            text("volume_value", "+10 dB")
            drag(inTheSecond(), Offset(-3f, 72f))
            assertEquals(listOf(-200), gains)
            assertEquals(part, state.selection)
            click("tracks_undo")
            assertEquals("the two drags of one part are one step", emptyList<Int>(), gains)
        }
    }

    @Test
    fun theDragIsShownBeforeTheReleaseAndTheTrackChangesAtTheRelease() = onTheWindow { ui ->
        with(ui) {
            volumeFromTools(this)
            choose(this, 1)
            drag(inTheSecond(), Offset(0f, -300f), then = {})
            text("volume_value", "+18 dB")
            text("tracks_info", "18 dB louder than the shared volume")
            assertEquals(emptyList<Int>(), gains)
            onNodeWithTag("waveform").performTouchInput { up() }
            waitForIdle()
            assertEquals(listOf(1800), gains)
        }
    }

    @Test
    fun aSecondFingerChangesNothing() = onTheWindow { ui ->
        with(ui) {
            volumeFromTools(this)
            choose(this, 1)
            drag(inTheSecond(), Offset(0f, -60f), then = {
                down(1, Offset(width * 0.8f, height / 2f))
                up(1)
                up(0)
            })
            assertEquals(emptyList<Int>(), gains)
            text("volume_value", "0 dB")
        }
    }

    @Test
    fun aSidewaysDragSelectsAndChangesNoVolume() = onTheWindow { ui ->
        with(ui) {
            volumeFromTools(this)
            choose(this, 1)
            val part = state.selection
            drag(inTheSecond(), Offset(200f, -40f))
            assertEquals(emptyList<Int>(), gains)
            assertTrue(state.selection != part)
        }
    }

    @Test
    fun aDragUpOutsideTheSelectionOrWithoutOneDoesNothing() = onTheWindow { ui ->
        with(ui) {
            volumeFromTools(this)
            drag(inTheSecond(), Offset(0f, -60f))
            assertNull(state.selection)
            choose(this, 0)
            drag(inTheSecond(), Offset(0f, -60f))
            assertEquals(sounds[0], state.selection)
            assertEquals(emptyList<Int>(), gains)
        }
    }

    // What is drawn (AC16, AC20)

    private fun DesktopComposeUiTest.image(tag: String): PixelMap = onNodeWithTag(tag).captureToImage().toPixelMap()

    /** The rows of the upper half that differ between this image and [other] within 8 px of [x]. */
    private fun PixelMap.marks(other: PixelMap, x: Int): List<Int> =
        (0 until height / 2).filter { y -> (x - 8..x + 8).any { this[it, y] != other[it, y] } }

    @Test
    fun eachSoundHasALineAtItsVolumeAndADashedLineShowsTheSharedOne() = onTheWindow { ui ->
        with(ui) {
            val plain = image("waveform")
            volumeFromTools(this)
            val view = state.view
            fun rows(against: PixelMap, vararg halfSeconds: Int): List<Int> {
                val drawn = image("waveform")
                return halfSeconds.map { drawn.marks(against, drawn.across(it * SECOND / 2, view).toInt()).first() }
            }
            // At 8 s there is no sound: only the dashed line.
            val (loud, middle, soft, shared) = rows(plain, 3, 7, 11, 16)
            assertTrue("$loud $middle $soft", loud < middle && middle < soft)
            assertTrue("$shared $middle", abs(shared - middle) <= 1)
            tapOn(this, "volume_even_out_all")
            tapOn(this, "volume_done")
            val evened = image("waveform")
            volumeFromTools(this)
            val even = rows(evened, 3, 7, 11)
            assertTrue("$even", even.max() - even.min() <= 1)
        }
    }

    /** The longest run of [color] in the column [x]: how high the waveform is there. */
    private fun PixelMap.tall(x: Int, color: Color): Int {
        var best = 0
        var run = 0
        for (y in 0 until height) {
            run = if (this[x, y] == color) run + 1 else 0
            best = maxOf(best, run)
        }
        return best
    }

    /** At 4.5 s, the part that is raised, and at 8.5 s, one that is not. */
    private fun DesktopComposeUiTest.heights(tag: String, view: FrameRange, color: Color): Pair<Int, Int> {
        val drawn = image(tag)
        return drawn.tall(drawn.across(9 * SECOND / 2, view).toInt(), color) to
            drawn.tall(drawn.across(17 * SECOND / 2, view).toInt(), color)
    }

    private fun TracksApp.raiseFromFourToFiveSeconds() {
        tracks.select(FrameRange(4 * RATE, 5 * RATE))
        tracks.openVolume()
        repeat(18) { tracks.changeVolume(1) }
        tracks.removeSelection()
        tracks.closeTool()
    }

    /** 18 dB is nearly 8 times: what is not raised is drawn that much smaller, so that the rest fits. */
    private fun assertRaised(before: Pair<Int, Int>, after: Pair<Int, Int>) {
        assertTrue("$before $after", after.first >= before.first - 1)
        assertTrue("$before $after", after.second * 4 < before.second)
    }

    @Test
    fun theWaveformShowsTheNewHeightsAndARaisedSoundIsNotCutOff() = onTheWindow { ui ->
        with(ui) {
            val plain = image("waveform")
            val view = state.view
            val color = plain[plain.across(8 * SECOND, view).toInt(), plain.height / 2]
            fun heights(tag: String) = heights(tag, view, color)
            val waveform = heights("waveform")
            tracks.setLevel(current.id, -20)
            waitForIdle()
            assertEquals("the level changes nothing", waveform, heights("waveform"))
            raiseFromFourToFiveSeconds()
            waitForIdle()
            assertRaised(waveform, heights("waveform"))
        }
    }

    @Test
    fun theLaneShowsTheNewHeightsAndOneWithoutAVolumeIsDrawnAtItsOwnScale() = onTheWindow { ui ->
        with(ui) {
            val waveform = image("waveform")
            val view = state.view
            val color = waveform[waveform.across(8 * SECOND, view).toInt(), waveform.height / 2]
            val lane = "lane_${current.id}"
            val before = heights(lane, view, color)
            assertEquals(current.scale, Shapes.scale(current, state.shapes.getValue(current.id)), 0f)
            raiseFromFourToFiveSeconds()
            waitForIdle()
            assertRaised(before, heights(lane, view, color))
        }
    }
}

/** Where [ticks] of [view] is across a node that is [width] px wide, with the margins of 24 dp. */
private fun across(width: Int, ticks: Long, view: FrameRange): Float =
    24 + (ticks - view.first).toFloat() / (view.end - view.first) * (width - 48)

private fun TouchInjectionScope.across(ticks: Long, view: FrameRange): Float = across(width, ticks, view)

private fun PixelMap.across(ticks: Long, view: FrameRange): Float = across(width, ticks, view)

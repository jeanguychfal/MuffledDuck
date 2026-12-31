package com.muffledduck.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.muffledduck.app.fakes.beatLines
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.record.Recording
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.split
import com.muffledduck.app.tracks.tempoBpm
import com.muffledduck.app.tracks.withTempo
import com.muffledduck.app.ui.tracks.nextPlace
import com.muffledduck.app.ui.tracks.shownSound
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SECOND = TICKS_PER_SECOND.toLong()
private const val RATE = 48_000L

/** The margin of the large view and of the lanes, in px. */
private const val SIDE = 24f

/** The sections of a track on the screen (design 010, slice 9). */
@OptIn(ExperimentalTestApi::class)
class SectionScreenTest {
    /**
     * A guitar at 120 BPM, the reference, and a sax without a clear beat, current, both from 0 s and 10 s long. The view
     * is all of it, and the Tempo tool is open.
     */
    private fun onTheSax(withProjects: Boolean = false, block: TracksApp.(DesktopComposeUiTest) -> Unit) {
        val window = TracksApp(withProjects)
        window.run(open = listOf("guitar_E2", "sax solo")) {
            with(window) {
                beats.lines[recording("guitar_E2").file] = beatLines(120f)
                beats.noBeat.add(recording("sax solo").file)
                state.tracks.forEach { tracks.moveTo(it.id, 0) }
                tracks.choose(state.tracks[1].id)
                opened(this@run)
                block(this@run)
            }
        }
    }

    /** The Tempo tool on the sax, with all of it in view. */
    private fun TracksApp.opened(ui: DesktopComposeUiTest) = with(ui) {
        tracks.show(FrameRange(0, 10 * SECOND))
        tracks.openTempo()
        waitFor("searched") { state.match?.finding == null }
        waitForIdle()
    }

    private fun TracksApp.tap(ui: DesktopComposeUiTest, seconds: Double) {
        tracks.tap((seconds * SECOND).toLong())
        ui.waitForIdle()
    }

    private fun TracksApp.mark(ui: DesktopComposeUiTest, vararg seconds: Double) {
        for (second in seconds) {
            tap(ui, second)
            tracks.markBeat(0)
            ui.waitForIdle()
        }
    }

    private fun DesktopComposeUiTest.more() = click("tempo_more")

    private fun DesktopComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    private fun DesktopComposeUiTest.said(tag: String): String =
        onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()

    /** All the texts of the node, as the name above the large view has two. */
    private fun DesktopComposeUiTest.texts(tag: String): String =
        onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("") { it.text }

    private fun DesktopComposeUiTest.image(tag: String = "waveform"): PixelMap =
        onNodeWithTag(tag).captureToImage().toPixelMap()

    private fun across(width: Int, seconds: Double): Float = SIDE + seconds.toFloat() / 10 * (width - 2 * SIDE)

    // AC26, AC29.
    @Test
    fun theMenuSplitsAtTheCursorAndJoinsOnAStart() = onTheSax { ui ->
        with(ui) {
            tap(ui, 1.0)
            more()
            onNodeWithTag("tempo_split").assertTextEquals("Split here").assertIsNotEnabled()
            onNodeWithTag("tempo_split").performKeyInput { pressKey(Key.Escape) }
            waitForIdle()
            tap(ui, 4.0)
            more()
            onNodeWithTag("tempo_split").assertIsEnabled()
            click("tempo_split")
            assertEquals(listOf(4 * RATE), current.sections.map { it.start })
            assertEquals("sax solo, section 2/2", texts("current_name"))
            val lane = "lane_${current.id}"
            assertTrue(said(lane), ", 2 sections" in said(lane))
            more()
            onNodeWithTag("tempo_join").assertTextEquals("Join with section 1").assertIsEnabled()
            // The new section has no mark but that of its start.
            onNodeWithTag("tempo_even").assertTextEquals("Even out \u00B7 needs 3 marks").assertIsNotEnabled()
            tracks.play()
            waitForIdle()
            onNodeWithTag("tempo_split").assertIsNotEnabled()
            tracks.pause()
            tap(ui, 4.0)
            click("tempo_join")
            assertEquals(emptyList<Long>(), current.sections.map { it.start })
            assertEquals("sax solo", texts("current_name"))
            assertTrue(said(lane), "section" !in said(lane))

            // A track with sections can be matched, and be the reference.
            onNodeWithTag("tempo_match").assertIsEnabled()
            tap(ui, 4.0)
            more()
            click("tempo_split")
            click("tracks_reference")
            onNodeWithTag("reference_${current.id}").assertIsEnabled()
        }
    }

    @Test
    fun onASmallPortraitScreenTheLineSaysInFullWhatToDoAboutTheSectionsLeftOut() = onTheSax { ui ->
        with(ui) {
            width = 360
            height = 640
            waitForIdle()
            mark(ui, 0.5, 1.0, 3.5, 4.0, 6.5, 7.0, 9.5)
            for (at in listOf(3.5, 6.5)) {
                tap(ui, at)
                tracks.splitHere()
                waitForIdle()
            }
            tracks.closeTool()
            waitForIdle()
            tracks.select(FrameRange(5 * RATE / 2, 9 * RATE / 2))
            tracks.openRepeat()
            waitForIdle()
            tracks.setCopies(1)
            waitForIdle()
            tracks.closeTool()
            opened(ui)
            tap(ui, 1.0)
            tracks.match()
            waitForIdle()
            assertTrue(texts("tracks_info"), texts("tracks_info").endsWith("Not all matched. Save this sound, then Match all."))
        }
    }

    // AC29: the BPM, the percentage, the name, Original tempo and the next place.
    @Test
    fun thePanelAndTheMenuAreOfTheSectionAtTheCursor() = onTheSax { ui ->
        with(ui) {
            mark(ui, 0.6, 1.2, 5.6, 6.4)
            tap(ui, 4.8)
            tracks.splitHere()
            tap(ui, 7.0)
            tracks.setTempo(8_000)
            waitForIdle()
            assertEquals("Tempo of sax solo, 120 BPM, 80%, change", said("tempo_value"))
            val place = checkNotNull(nextPlace(state))
            assertEquals("two beats of 120 BPM", 1.0, (place.end - place.first).toDouble() / SECOND, 0.02)
            tap(ui, 1.0)
            // 8 beats of the guitar's up to the mark of the split.
            assertEquals("Tempo of sax solo, 114.3 BPM, 100%, change", said("tempo_value"))
            assertEquals("sax solo, section 1/2", texts("current_name"))
            more()
            onNodeWithTag("tempo_original").assertIsNotEnabled()
            click("tempo_half")
            tap(ui, 7.0)
            more()
            onNodeWithTag("tempo_original").assertIsEnabled()
            click("tempo_original")
            assertEquals(listOf(10_000), current.sections.map { it.tempo })
        }
    }

    @Test
    fun evenOutAndAsPlayedAreOfTheSectionAtTheCursor() = onTheSax { ui ->
        with(ui) {
            mark(ui, 1.0, 2.1, 3.0, 4.0)
            tap(ui, 5.0)
            tracks.splitHere()
            waitForIdle()
            mark(ui, 6.0, 7.0)
            more()
            // Two marks, and the one at its start: three.
            onNodeWithTag("tempo_even").assertTextEquals("Even out").assertIsEnabled()
            onNodeWithTag("tempo_even").performKeyInput { pressKey(Key.Escape) }
            waitForIdle()
            tap(ui, 1.0)
            more()
            click("tempo_even")
            assertTrue(state.evened)
            tap(ui, 7.0)
            more()
            onNodeWithTag("tempo_even").assertIsEnabled()
            assertTrue("not of this section", onAllNodes(hasTestTag("tempo_as_played")).fetchSemanticsNodes().isEmpty())
            onNodeWithTag("tempo_even").performKeyInput { pressKey(Key.Escape) }
            waitForIdle()
            tap(ui, 1.0)
            more()
            click("tempo_as_played")
            assertFalse(state.evened)
        }
    }

    @Test
    fun aHeldPlusShowsItsSectionAndGoesOnWhereTheCursorHasNoBpm() = onTheSax { ui ->
        with(ui) {
            mark(ui, 0.6, 1.2)
            tap(ui, 4.0)
            tracks.splitHere()
            tap(ui, 1.0)
            mainClock.autoAdvance = false
            onNodeWithTag("tempo_plus").performTouchInput { down(center) }
            passes(1000)
            val before = current.tempo
            assertTrue("$before", before > 10_000)
            // As a playback does: into the second section, which has no BPM.
            tracks.tap(9 * SECOND)
            passes(1000)
            assertEquals(1, state.section)
            assertEquals(null, state.tempoBpm)
            onNodeWithTag("tempo_plus").assertIsEnabled()
            onNodeWithTag("tempo_minus").assertIsEnabled()
            assertTrue("it goes on", current.tempo > before)
            val shown = said("tempo_value")
            assertTrue(shown, "BPM" in shown && "\u2013 BPM" !in shown)
            assertEquals("the name too", "sax solo, section 1/2", texts("current_name"))
            onNodeWithTag("tempo_plus").performTouchInput { up() }
            passes(1000)
            assertEquals("sax solo, section 2/2", texts("current_name"))
            onNodeWithTag("tempo_plus").assertIsNotEnabled()
        }
    }

    // The flag at the top of a start, also one whose mark a cut has taken away: it can be tapped, then joined.
    @Test
    fun aStartHasAFlagAndATapNearItGoesOntoItAlsoWithoutItsMark() = onTheSax { ui ->
        with(ui) {
            tap(ui, 9.0)
            val plain = image()
            tap(ui, 4.0)
            tracks.splitHere()
            tap(ui, 9.0)
            // At the top, a flag is wider than any line.
            fun flagged(now: PixelMap, before: PixelMap, from: Double, to: Double): Boolean {
                val columns = across(now.width, from).toInt() - 4..across(now.width, to).toInt() + 20
                return columns.count { now[it, 2] != before[it, 2] } >= 10
            }
            assertTrue("a flag at the start", flagged(image(), plain, 4.0, 4.0))

            // The finger takes it along.
            onNodeWithTag("waveform").performTouchInput {
                down(Offset(across(width, 4.0), height * 3 / 4f))
                moveBy(Offset(across(width, 6.0) - across(width, 4.0), 0f))
            }
            waitForIdle()
            val held = image()
            // A little short of 6 s, by the slop.
            assertTrue("the flag follows", flagged(held, plain, 5.5, 6.0))
            assertTrue("and has left its place", !flagged(held, plain, 4.0, 4.0))
            // A second finger puts it back.
            onNodeWithTag("waveform").performTouchInput {
                down(1, Offset(width / 4f, height / 4f))
                up(1)
                up(0)
            }
            waitForIdle()
            assertEquals(listOf(4 * RATE), current.sections.map { it.start })

            // The mark is cut away: the start is at the cut, without a mark.
            tracks.closeTool()
            tracks.select(FrameRange(3 * RATE, 5 * RATE))
            tracks.apply(EditKind.Cut)
            waitFor("cut") { state.ready && current.numFrames == 8 * RATE }
            opened(this)
            tap(ui, 9.0)
            onNodeWithTag("waveform").performTouchInput {
                down(Offset(across(width, 3.0) + 10, height * 3 / 4f))
                up()
            }
            waitForIdle()
            assertEquals(3 * SECOND, tracks.cursor.value)
            onNodeWithTag("tempo_mark").assertTextEquals("Mark a beat")
            more()
            onNodeWithTag("tempo_join").assertTextEquals("Join with section 1")
            onNodeWithTag("tempo_join").performClick()
            waitForIdle()
            assertEquals(1, state.section + 1)

            // Spoken: the next mark is also the next start.
            tracks.undo()
            tap(ui, 1.0)
            val next = onNodeWithTag("waveform").fetchSemanticsNode().config[SemanticsActions.CustomActions]
                .single { it.label == "Next mark" }
            runOnIdle { next.action() }
            waitForIdle()
            assertEquals(3 * SECOND, tracks.cursor.value)
        }
    }

    // The whole app: split, two BPM, saved and opened again.
    @Test
    fun twoSectionsWithTheirBpmAreThereAfterTheProjectIsOpenedAgain() = onTheSax(withProjects = true) { ui ->
        with(ui) {
            mark(ui, 0.6, 1.2, 5.6, 6.4)
            tap(ui, 4.8)
            more()
            click("tempo_split")
            fun type(seconds: Double, bpm: String) {
                tap(ui, seconds)
                click("tempo_value")
                onNodeWithTag("tempo_field").performTextReplacement(bpm)
                click("tempo_ok")
            }
            // The second one is counted towards the guitar: 150 BPM as it is.
            type(1.0, "120")
            type(7.0, "135")
            val tempos = current.tempo to current.sections.map { it.tempo }
            tracks.save()
            waitForIdle()
            tracks.saveNamed("Jam")
            waitForIdle()
            tracks.leave()
            waitForIdle()
            assertTrue(state.tracks.isEmpty())

            tracks.openProject("Jam")
            waitFor("open") { state.tracks.size == 2 && state.ready }
            tracks.choose(state.tracks[1].id)
            opened(this)
            assertEquals(tempos, current.tempo to current.sections.map { it.tempo })
            tap(ui, 1.0)
            assertEquals("Tempo of sax solo, 120 BPM, 105%, change", said("tempo_value"))
            tap(ui, 7.0)
            assertEquals("Tempo of sax solo, 135 BPM, 90%, change", said("tempo_value"))
            assertEquals("sax solo, section 2/2", texts("current_name"))

            // Tools says of the whole track what the lane does.
            tracks.closeTool()
            waitForIdle()
            onNodeWithTag("tracks_tools").assertIsOn()
            click("tracks_tools")
            onNodeWithTag("tools_tempo").assertTextEquals("Tempo \u00b7 2 sections")
        }
    }

    // The map of the shape is remembered: a section's tempo is part of what it was made for.
    @Test
    fun theShapeIsMadeAgainWhenOnlyTheTempoOfASectionChanges() = runDesktopComposeUiTest {
        fun sax(second: Int) = Track(
            1, Recording("s", File("s.wav"), 1, 10_000), RATE.toInt(), 10 * RATE, 2_400, 1f,
        ).split(5 * RATE).withTempo(1, second)
        var track by mutableStateOf(sax(9_000))
        var heard = 0L
        setContent { heard = shownSound(track, 0, 10 * SECOND).length }
        waitForIdle()
        val before = heard
        track = sax(8_000)
        waitForIdle()
        assertTrue("$before, then $heard", heard > before)
    }
}

package com.muffledduck.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.muffledduck.app.fakes.beatLines
import com.muffledduck.app.record.Recording
import com.muffledduck.app.tracks.BeatLines
import com.muffledduck.app.tracks.BeatMatch
import com.muffledduck.app.tracks.FoundBeats
import com.muffledduck.app.tracks.MatchSaid
import com.muffledduck.app.tracks.MatchState
import com.muffledduck.app.tracks.TICKS_PER_SECOND
import com.muffledduck.app.tracks.Tool
import com.muffledduck.app.tracks.Track
import com.muffledduck.app.tracks.TracksProblem
import com.muffledduck.app.tracks.TracksState
import com.muffledduck.app.ui.tracks.SecondLine
import com.muffledduck.app.ui.tracks.TempoRows
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SECOND = TICKS_PER_SECOND.toLong()
private const val HINT = "Drag a beat under the same beat of another track."
private const val GUITAR = "guitar_E2"
private const val SAX = "sax solo"

/** Times 96 BPM of the sax, 104.2 %. */
private const val REFERENCE_BPM = 100.032f

/**
 * The window of **Match** (008, AC38, AC41, AC45, AC48, AC51): the button, the choice of the reference and the second
 * line, with a fake that finds 100 BPM in the guitar, 96 in the sax, 120 in the drums and 80 in the voice.
 */
@OptIn(ExperimentalTestApi::class)
class MatchRowTest {
    /** The tracks of [open], the second one current, with the Tempo tool open. */
    private fun onTracks(
        open: List<String> = listOf(GUITAR, SAX),
        windowWidth: Int = 1000,
        windowHeight: Int = 640,
        tool: Boolean = true,
        block: TracksApp.(DesktopComposeUiTest) -> Unit,
    ) {
        val window = TracksApp()
        window.run(windowWidth, windowHeight, open = open) {
            with(window) {
                for ((name, bpm) in listOf(GUITAR to REFERENCE_BPM, SAX to 96f, "drums" to 120f, "voice" to 80f)) {
                    beats.lines[recording(name).file] = beatLines(bpm)
                }
                if (open.size > 1) {
                    tracks.choose(state.tracks[1].id)
                }
                if (tool) {
                    tracks.openTempo()
                }
                waitForIdle()
                block(this@run)
            }
        }
    }

    private fun DesktopComposeUiTest.tap(tag: String) {
        onNodeWithTag(tag).performScrollTo().performClick()
        waitForIdle()
    }

    private fun DesktopComposeUiTest.says(text: String) {
        onNodeWithTag("tracks_info").assertTextEquals(text)
    }

    private val TracksApp.guitar: Track get() = state.tracks[0]
    private val TracksApp.sax: Track get() = state.tracks[1]

    @Test
    fun oneTrackHasNothingToMatchAndNoChoice() = onTracks(listOf(GUITAR)) { ui ->
        with(ui) {
            onNodeWithTag("tempo_match").assertTextEquals("Match").assertIsNotEnabled()
            gone("tracks_reference")
        }
    }

    // AC38: one tap, from a tool that was just opened.
    @Test
    fun oneTapOnMatchMatchesWithoutAnyOtherStep() = onTracks { ui ->
        with(ui) {
            assertEquals("nothing before the tap", 10_000, sax.tempo)
            says(HINT)
            enabled("tempo_match", "tracks_reference")
            tap("tempo_match")
            assertEquals(10_420, sax.tempo)
            assertEquals(10_000, guitar.tempo)
            assertEquals(Tool.Tempo, state.tool)
            gone("tempo_dialog", "reference_${guitar.id}")
            onNodeWithTag("tempo_value").assertTextEquals("104.2%")
            says("100.0 BPM, as $GUITAR")
            click("tracks_undo")
            assertEquals("one tap is one step", 10_000, sax.tempo)
        }
    }

    // AC51: with the spoken labels alone.
    @Test
    fun matchingAndCorrectingWorkByTheSpokenLabels() = onTracks { ui ->
        with(ui) {
            onNodeWithTag("tempo_match").assertContentDescriptionEquals("Match the tracks to $GUITAR")
            onNodeWithTag("tracks_reference").assertContentDescriptionEquals("Match to $GUITAR, change")
            onNodeWithTag("tracks_reference").assertTextEquals("to $GUITAR")
            onNodeWithContentDescription("Match the tracks to $GUITAR").performScrollTo().performClick()
            waitForIdle()
            assertEquals(10_420, sax.tempo)
            onNodeWithContentDescription("Faster").performScrollTo().performClick()
            waitForIdle()
            assertEquals(10_430, sax.tempo)
        }
    }

    // The choice of the reference (AC41)

    @Test
    fun theMenuMarksTheReferenceAndAChosenOneIsUsedWithoutChangingATempo() =
        onTracks(listOf(GUITAR, SAX, "drums")) { ui ->
            with(ui) {
                val (first, second, third) = state.tracks.map { it.id }
                fun marked(id: Int) = onNodeWithTag("reference_$id").fetchSemanticsNode()
                    .config[SemanticsProperties.Selected]
                onNodeWithTag("tracks_reference").assertTextEquals("to $GUITAR")
                tap("tracks_reference")
                onNodeWithTag("reference_$first").assertTextEquals(GUITAR)
                onNodeWithTag("reference_$second").assertTextEquals(SAX)
                assertEquals(listOf(true, false, false), listOf(first, second, third).map(::marked))
                click("reference_$third")
                gone("reference_$third")
                onNodeWithTag("tracks_reference").assertTextEquals("to drums")
                assertEquals(listOf(10_000, 10_000, 10_000), state.tracks.map { it.tempo })
                tap("tracks_reference")
                assertEquals(listOf(false, false, true), listOf(first, second, third).map(::marked))
                click("reference_$third")
                tap("tempo_match")
                assertEquals("the chosen one keeps its tempo", 10_000, state.tracks[2].tempo)
                assertEquals("and the sax takes it", 12_500, state.tracks[1].tempo)
                onNodeWithTag("tracks_reference").assertTextEquals("to drums")
            }
        }

    @Test
    fun aTrackWithoutItsSoundCannotBeChosen() {
        val tracks = listOf(1, 2, 3).map {
            Track(it, Recording("s$it", File("s$it.wav"), 1, 4_000), 48_000, 192_000, 2_400, 1f)
        }
        val state = TracksState(
            tracks = tracks, currentId = 1, tool = Tool.Tempo, match = MatchState(reference = 2),
            unopened = setOf(tracks[2].recording.file),
            shapes = tracks.associate { it.id to FloatArray(0) },
        )
        val window = TracksApp()
        runDesktopComposeUiTest {
            setContent { MaterialTheme { TempoRows(window.tracks, state, tracks[0]) {} } }
            onNodeWithTag("tracks_reference").performClick()
            waitForIdle()
            onNodeWithTag("reference_3").assertIsNotEnabled()
            onNodeWithTag("reference_1").assertIsDisplayed()
        }
    }

    @Test
    fun aTakeClosesTheMenu() = onTracks { ui ->
        with(ui) {
            tap("tracks_reference")
            onNodeWithTag("reference_${guitar.id}").assertIsDisplayed()
            takeStarts()
            gone("reference_${guitar.id}")
        }
    }

    // The wait, Done and a take (AC51)

    private fun TracksApp.tappedWhileSearching(ui: DesktopComposeUiTest) = with(ui) {
        importThread.held = true
        tracks.openTempo()
        waitForIdle()
        tap("tempo_match")
        says("Finding the beats… 0%")
        disabled("tempo_match", "tracks_reference", "tempo_value", "tempo_plus", "tempo_slider", "tracks_add")
        enabled("tempo_done")
    }

    private fun TracksApp.nothingChanged(ui: DesktopComposeUiTest, before: List<Track>) = with(ui) {
        importThread.release()
        waitForIdle()
        assertEquals(before, state.tracks)
        assertNull(state.match?.percent)
        assertNull(state.match?.said)
    }

    @Test
    fun doneDuringTheSearchLeavesEverything() = onTracks(tool = false) { ui ->
        with(ui) {
            val before = state.tracks
            val undoable = state.undoable
            tappedWhileSearching(this)
            tap("tempo_done")
            assertNull(state.tool)
            nothingChanged(this, before)
            assertEquals(undoable, state.undoable)
        }
    }

    @Test
    fun aTakeDuringTheSearchLeavesEverything() = onTracks(tool = false) { ui ->
        with(ui) {
            val before = state.tracks
            tappedWhileSearching(this)
            takeStarts()
            says("Stop recording to edit.")
            disabled("tempo_match", "tracks_reference")
            nothingChanged(this, before)
        }
    }

    // Correcting by hand (AC45, AC48)

    @Test
    fun rightAfterMatchEveryWayOfSettingTheTempoStartsFromTheMatchedOne() = onTracks { ui ->
        with(ui) {
            fun matched() {
                tap("tempo_match")
                assertEquals(10_420, sax.tempo)
            }
            fun back() {
                click("tracks_undo")
                click("tracks_undo")
                assertEquals("the matched one, then the one before", 10_000, sax.tempo)
            }
            matched()
            tap("tempo_plus")
            assertEquals(10_430, sax.tempo)
            back()
            matched()
            tap("tempo_minus")
            assertEquals(10_410, sax.tempo)
            back()
            matched()
            val range = onNodeWithTag("tempo_slider").fetchSemanticsNode()
                .config[SemanticsProperties.ProgressBarRangeInfo]
            // The matched value, on the whole percent that the slider goes by.
            assertEquals(104f, range.current, 0.25f)
            onNodeWithTag("tempo_slider").performSemanticsAction(SemanticsActions.SetProgress) { it(108f) }
            waitForIdle()
            assertEquals(10_800, sax.tempo)
            back()
            matched()
            tap("tempo_value")
            onNodeWithTag("tempo_field").assertTextEquals("104.2")
            onNodeWithTag("tempo_field").performTextReplacement("103")
            click("tempo_ok")
            assertEquals(10_300, sax.tempo)
            back()
            matched()
            // A drag that holds the sax and takes it to the right: slower, from the matched tempo.
            val width = onNodeWithTag("waveform").fetchSemanticsNode().size.width.toFloat()
            val view = state.view
            val start = sax.start
            // How far after the start of the sax a place across the view is, which has margins of 24 px.
            fun into(x: Float): Float = view.first + (x - 24) / (width - 48) * (view.end - view.first) - start
            val from = width * 0.5f
            val to = width * 0.6f
            onNodeWithTag("waveform").performTouchInput {
                down(Offset(from, centerY))
                moveTo(Offset(width * 0.55f, centerY))
                moveTo(Offset(to, centerY))
                up()
            }
            waitForIdle()
            val expected = 10_420 * into(from) / into(to)
            assertEquals("width $width, view $view, start $start", expected, sax.tempo.toFloat(), 30f)
        }
    }

    @Test
    fun theSecondLineFollowsEachCorrection() = onTracks { ui ->
        with(ui) {
            tap("tempo_match")
            says("100.0 BPM, as $GUITAR")
            tap("tempo_plus")
            says("100.1 BPM, as $GUITAR")
            tap("tempo_plus")
            says("100.2 BPM, $GUITAR 100.0")
            tap("tempo_minus")
            says("100.1 BPM, as $GUITAR")
        }
    }

    // The same, with tracks that are counted at 60 and at 120.
    @Test
    fun theSecondLineCountsAsTheReference() = onTracks { ui ->
        with(ui) {
            beats.lines[recording(GUITAR).file] = beatLines(120f)
            beats.lines[recording(SAX).file] = beatLines(60f)
            tap("tempo_match")
            assertEquals(10_000, sax.tempo)
            says("120.0 BPM, as $GUITAR")
            tap("tempo_plus")
            says("120.1 BPM, $GUITAR 120.0")
        }
    }

    // While a beat is dragged, what the last tap said of the tracks is no more true of what is shown.
    @Test
    fun aDragShowsTheBeatsOfWhatIsShownAndNotWhatMatchSaid() = onTracks(listOf(GUITAR, SAX, "drums")) { ui ->
        with(ui) {
            tap("tempo_match")
            says("$SAX, drums matched.")
            onNodeWithTag("waveform").performTouchInput {
                down(Offset(width * 0.5f, centerY))
                moveTo(Offset(width * 0.7f, centerY))
            }
            waitForIdle()
            assertTrue(spoken(), spoken().endsWith("$GUITAR 100.0"))
            onNodeWithTag("waveform").performTouchInput { up() }
            waitForIdle()
        }
    }

    private fun DesktopComposeUiTest.spoken(): String = onNodeWithTag("tracks_info").fetchSemanticsNode()
        .config[SemanticsProperties.Text].joinToString()

    // Every text of the second line (AC42, AC48)

    private val lineTracks = listOf("guitar", "sax", "drums", "voice", "a very long name of a bass track", "keys")
        .mapIndexed { index, name ->
            Track(index + 1, Recording(name, File("$name.wav"), 1, 4_000), 48_000, 480_000, 0, 1f)
        }

    private fun found(bpm: Float) = FoundBeats(DoubleArray(0), beatLines(bpm))

    private val noLines = FoundBeats(DoubleArray(0), BeatLines(LongArray(0), 0f))

    private fun done(
        matched: List<Int> = emptyList(),
        apart: Float? = null,
        noBeat: List<Int> = emptyList(),
        byHand: List<Int> = emptyList(),
        noRoom: List<Int> = emptyList(),
    ) = MatchSaid.Done(matched, apart, noBeat, byHand, noRoom)

    @Test
    fun theSecondLineSaysWhatMatchDidAndTheBeatsOfTheCurrentTrack() = runDesktopComposeUiTest {
        // The sax is current, the guitar is the reference.
        val base = TracksState(
            tracks = lineTracks, currentId = 2, tool = Tool.Tempo,
            match = MatchState(reference = 1, found = mapOf(1 to found(100f), 2 to found(96f))),
        )
        var shown by mutableStateOf(base)
        setContent { MaterialTheme { SecondLine(shown) } }
        fun line(expected: String, state: TracksState) {
            shown = state
            waitForIdle()
            onNodeWithTag("tracks_info").assertTextEquals(expected)
        }
        fun with(change: MatchState.() -> MatchState) = base.copy(match = checkNotNull(base.match).change())
        fun said(said: MatchSaid) = with { copy(said = said) }

        line("96.0 BPM, guitar 100.0", base)
        // Not matched, counted half: in the count of the reference.
        line("96.0 BPM, guitar 100.0", with { copy(found = mapOf(1 to found(100f), 2 to found(48f))) })
        line("96.0 BPM", with { copy(found = mapOf(1 to noLines, 2 to found(96f))) })
        line("100.0 BPM", base.copy(currentId = 1))
        line("No clear beat in sax. Set the tempo by hand.", with { copy(found = mapOf(1 to found(100f), 2 to noLines)) })
        line("No clear beat in sax. Set the tempo by hand.", with { copy(unsure = setOf(2)) })
        // Before a tap, or for a track that was not searched: as in part 3.
        line(HINT, with { copy(found = emptyMap()) })
        line(HINT, base.copy(currentId = 3))
        // After Save this sound, or its Undo, nothing is known of that track; without that of the reference, one figure.
        line(HINT, with { copy(found = mapOf(1 to found(100f))) })
        line("96.0 BPM", with { copy(found = mapOf(2 to found(96f))) })
        line(
            "100.0 BPM, as guitar",
            with { copy(matched = mapOf(2 to BeatMatch(10_400, 0.0, 0f, beatLines(100f), beatLines(100f)))) },
        )

        line("Finding the beats… 40%", with { copy(percent = 40, said = MatchSaid.NoBeat) })
        val finding = with { copy(percent = 40) }
        line("Preparing the sound… 7%", finding.copy(preparing = 7))
        line("Finding the beats… 40%", finding.copy(savedAs = "a"))
        line("Cannot be played now.", finding.copy(problem = TracksProblem.CannotPlay))

        line("No clear beat in guitar. Match to another track.", said(MatchSaid.NoBeatInReference(1)))
        line("No clear beat found. Set the tempo by hand.", said(MatchSaid.NoBeat))
        // The current track alone, matched: its beats say it.
        line("96.0 BPM, guitar 100.0", said(done(matched = listOf(2))))
        line("drums matched.", said(done(matched = listOf(3))))
        line("sax, drums, voice matched.", said(done(matched = listOf(2, 3, 4))))
        line("4 tracks matched.", said(done(matched = listOf(2, 3, 4, 6))))
        line("Matched on average: beats up to 0.12 s apart.", said(done(matched = listOf(2), apart = 0.12f)))
        line(
            "sax, drums matched. Matched on average: beats up to 0.30 s apart.",
            said(done(matched = listOf(2, 3), apart = 0.3f)),
        )
        line("No clear beat in sax. Set the tempo by hand.", said(done(noBeat = listOf(2))))
        line(
            "drums matched. No clear beat in voice. keys was set by hand.",
            said(done(matched = listOf(3), noBeat = listOf(4), byHand = listOf(6))),
        )
        line("sax matched. keys was set by hand.", said(done(matched = listOf(2), byHand = listOf(6))))
        line("drums was set by hand. voice was set by hand.", said(done(byHand = listOf(3, 4))))
        line(
            "No clear beat in voice, keys. drums was set by hand.",
            said(done(noBeat = listOf(4, 6), byHand = listOf(3))),
        )
        line("No room: a track ends at 31 minutes at the latest.", said(done(noRoom = listOf(3))))
        line("a very long name of… matched.", said(done(matched = listOf(5))))
        // Nothing to say, as with a reference that cannot be read once its error is gone.
        line("96.0 BPM, guitar 100.0", said(done()))
        line("Waveform: drag to select. Track: drag to move.", said(MatchSaid.NoBeat).copy(tool = null))
    }

    // Both layouts, with a long name (AC51)

    private fun reached(width: Int, height: Int) {
        val long = "the saxophone solo of the second chorus"
        val window = TracksApp()
        window.run(width, height, names = listOf(long, SAX), open = listOf(long, SAX)) {
            with(window) {
                tracks.choose(state.tracks[1].id)
                tracks.openTempo()
                waitForIdle()
                for (tag in listOf("tempo_match", "tracks_reference", "tempo_done")) {
                    onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
                    val bounds = onNodeWithTag(tag).getBoundsInRoot()
                    assertTrue("$tag is cut: $bounds", bounds.left >= 0.dp && bounds.right <= width.dp)
                }
                val match = onNodeWithTag("tempo_match").performScrollTo().getBoundsInRoot()
                val choice = onNodeWithTag("tracks_reference").getBoundsInRoot()
                val done = onNodeWithTag("tempo_done").getBoundsInRoot()
                if (width < height) {
                    // Match beside Done, the choice on the line of the slider, which has no words here.
                    assertTrue("$match $done", match.top < done.bottom && match.bottom > done.top)
                    val slider = onNodeWithTag("tempo_slider").getBoundsInRoot()
                    assertTrue("$slider is too short", slider.right - slider.left >= 100.dp)
                    assertTrue("$slider $choice", choice.top < slider.bottom && choice.bottom > slider.top)
                    onNodeWithText("Slower").assertDoesNotExist()
                    onNodeWithText("Faster").assertDoesNotExist()
                } else {
                    // Above Done in the column.
                    assertTrue("$match $choice $done", match.bottom <= done.top && choice.bottom <= done.top)
                    onNodeWithText("Slower").assertExists()
                }
                picture("match_${width}x$height")
            }
        }
    }

    @Test
    fun theRowFitsAt360x640() = reached(360, 640)

    @Test
    fun theRowFitsInLandscape() = reached(640, 360)
}

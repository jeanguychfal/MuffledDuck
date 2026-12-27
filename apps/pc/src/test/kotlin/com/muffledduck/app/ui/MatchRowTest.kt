package com.muffledduck.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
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
import com.muffledduck.app.ui.tracks.matchForms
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

    @Test
    fun aTrackThatCouldNotBePlacedHasTheOrdinaryLineOnceSetByHand() = onTracks { ui ->
        with(ui) {
            beats.noBeat.add(recording(SAX).file)
            tap("tempo_match")
            says("No clear beat in $SAX. Set the tempo by hand.")
            tap("tempo_plus")
            says("0:09.99 long instead of 0:10.00")
        }
    }

    // Eight tracks, of which most are left as they were: the line stays short, and takes nothing from the drawings.

    private val shortNames = listOf("bass", "drums", "voice", "keys", "sax", "oboe", "flute", "horn")

    /** With these, the sentences are far longer than the hint: they wrap on any font. */
    private val longNames = listOf("bass", "drums", "voice", "keys", "sax", "oboe", "flute", "horn")
        .map { "the $it of the second take" }

    private fun drawingsKeepTheirHeight(said: String, names: List<String>, leftOut: TracksApp.(List<String>) -> Unit) {
        val window = TracksApp()
        window.run(360, 640, names = names, open = names) {
            with(window) {
                for (name in names) {
                    beats.lines[recording(name).file] = beatLines(100f)
                }
                tracks.choose(state.tracks[1].id)
                tracks.openTempo()
                waitForIdle()
                leftOut(names)
                tracks.choose(state.tracks[1].id)
                waitForIdle()
                fun heights() = listOf("waveform", "navigator").map { onNodeWithTag(it).getBoundsInRoot() }
                    .let { (waveform, navigator) -> (waveform.bottom - waveform.top) to navigator.top }
                val before = heights()
                tap("tempo_match")
                // What is read aloud is the full sentence, also where a shorter one is shown.
                assertEquals(said, readAloud())
                assertEquals("the waveform, and where the lanes end, at all", before, heights())
                picture("match_eight_${said.length}")
            }
        }
    }

    private fun setByHand(names: List<String>, said: String) = drawingsKeepTheirHeight(said, names) {
        for (track in state.tracks.drop(2)) {
            tracks.choose(track.id)
            tracks.setTempo(10_010)
        }
    }

    private fun withoutABeat(names: List<String>, said: String) = drawingsKeepTheirHeight(said, names) {
        for (name in names.drop(2)) {
            beats.noBeat.add(recording(name).file)
        }
        // What was searched before is searched again.
        tracks.closeTool()
        tracks.openTempo()
    }

    @Test
    fun withManyTracksSetByHandTheDrawingsKeepTheirHeight() =
        setByHand(shortNames, "drums matched. voice, keys and 4 more were set by hand.")

    @Test
    fun withManyTracksOfLongNamesSetByHandTheDrawingsKeepTheirHeight() = setByHand(
        longNames,
        "the drums of the se… matched. the voice of the se…, the keys of the sec… and 4 more were set by hand.",
    )

    @Test
    fun withManyTracksWithoutABeatTheDrawingsKeepTheirHeight() =
        withoutABeat(shortNames, "drums matched. No clear beat in voice, keys and 4 more.")

    @Test
    fun withManyTracksOfLongNamesWithoutABeatTheDrawingsKeepTheirHeight() = withoutABeat(
        longNames,
        "the drums of the se… matched. No clear beat in the voice of the se…, the keys of the sec… and 4 more.",
    )

    /** What a screen reader says of the second line: its description where it has one, else its text. */
    private fun DesktopComposeUiTest.readAloud(): String {
        val config = onNodeWithTag("tracks_info").fetchSemanticsNode().config
        return config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
            ?: config[SemanticsProperties.Text].joinToString()
    }

    private fun DesktopComposeUiTest.written(): String = onNodeWithTag("tracks_info").fetchSemanticsNode()
        .config[SemanticsProperties.Text].joinToString()

    // Every message of part 4 on a screen 360 dp wide: none is higher than the hint, so the drawings never move.

    private fun everyMessageIsAsHighAsTheHint(fontScale: Float) = runDesktopComposeUiTest(360, 640) {
        val match = MatchState(reference = 1, found = mapOf(1 to found(100f), 2 to found(96f)))
        val base = TracksState(tracks = lineTracks, currentId = 2, tool = Tool.Tempo, match = match)
        val hint = base.copy(match = MatchState())
        var shown by mutableStateOf(hint)
        setContent {
            val density = Density(LocalDensity.current.density, fontScale)
            CompositionLocalProvider(LocalDensity provides density) { MaterialTheme { SecondLine(shown) } }
        }
        fun height(state: TracksState): Dp {
            shown = state
            waitForIdle()
            return onNodeWithTag("tracks_info").getBoundsInRoot().let { it.bottom - it.top }
        }
        val asHint = height(hint)
        fun said(said: MatchSaid) = base.copy(match = match.copy(said = said))
        val long = 5
        val messages = listOf(
            base,
            base.copy(match = match.copy(found = mapOf(1 to found(100f), 2 to found(96f)), percent = 40)),
            base.copy(match = match.copy(found = mapOf(1 to found(100f), 2 to noLines))),
            base.copy(currentId = 1),
            said(MatchSaid.NoBeat),
            said(MatchSaid.NoBeatInReference(long)),
            said(done(matched = listOf(2, 3, 4))),
            said(done(matched = listOf(2, 3, 4, 6))),
            said(done(matched = listOf(2), apart = 0.12f)),
            said(done(noBeat = listOf(long))),
            said(done(matched = listOf(2, 3, 4), apart = 0.3f, noBeat = listOf(long, 6), byHand = listOf(1, 3))),
            said(done(matched = listOf(2), byHand = listOf(1, 3, 4, long, 6))),
            said(done(noRoom = listOf(3))),
            base.copy(currentId = long, match = match.copy(reference = 1, found = mapOf(long to noLines))),
        )
        for (state in messages) {
            val high = height(state)
            println("LINE $fontScale: $high for $asHint: ${written()} | ${readAloud()}")
            assertEquals(written(), asHint.value, high.value, 0.5f)
        }
    }

    @Test
    fun everyMessageIsAsHighAsTheHint() = everyMessageIsAsHighAsTheHint(1f)

    @Test
    fun everyMessageIsAsHighAsTheHintWithLargeText() = everyMessageIsAsHighAsTheHint(1.5f)

    // The longest form that fits: two names, one name, the count.

    private fun DesktopComposeUiTest.formsAt(widths: List<Int>): List<String> {
        val match = MatchState(reference = 1, said = done(matched = listOf(2, 3, 4, 5, 6, 1, 2), byHand = listOf(1, 3, 4, 5, 6, 2)))
        val state = TracksState(tracks = lineTracks, currentId = 2, tool = Tool.Tempo, match = match)
        var width by mutableStateOf(widths.first())
        setContent { MaterialTheme { Box(Modifier.width(width.dp)) { SecondLine(state) } } }
        return widths.map {
            width = it
            waitForIdle()
            assertEquals("7 tracks matched. guitar, drums and 4 more were set by hand.", readAloud())
            written()
        }
    }

    @Test
    fun aNarrowerLineNamesFewerTracks() = runDesktopComposeUiTest(1000, 640) {
        val shown = formsAt((1000 downTo 120 step 4).toList()).toSet()
        assertEquals(
            setOf(
                "7 tracks matched. guitar, drums and 4 more were set by hand.",
                "7 tracks matched. guitar and 5 more were set by hand.",
                "7 tracks matched. 6 were set by hand.",
            ),
            shown,
        )
    }

    // One track without a beat, after a tap: its name is shortened more before it gives way to the count.

    /**
     * **Match** has found no beat in the first of [names]. Its forms are [forms], and an ever narrower line writes them
     * in that order, from the first to the last. One in between may never be written: it is skipped where the font makes
     * the next one no narrower, as "a very…" and "1 track" on Windows. [shortened]: at least one of them is.
     */
    private fun DesktopComposeUiTest.withoutABeatIn(vararg names: String, forms: List<String>, shortened: Boolean) {
        val tracks = names.mapIndexed { index, name ->
            Track(index + 1, Recording(name, File("$index.wav"), 1, 4_000), 48_000, 480_000, 0, 1f)
        }
        val match = MatchState(reference = names.size, said = done(noBeat = listOf(1)))
        val state = TracksState(tracks = tracks, currentId = 1, tool = Tool.Tempo, match = match)
        var width by mutableStateOf(1000)
        assertEquals(forms, matchForms(state, tracks.first()))
        setContent { MaterialTheme { Box(Modifier.width(width.dp)) { SecondLine(state) } } }
        val shown = (1000 downTo 120 step 2).map {
            width = it
            waitForIdle()
            assertEquals("No clear beat in ${names.first().shownWhole()}. Set the tempo by hand.", readAloud())
            written()
        }
        // Each change of the text is to a later form, never back.
        val steps = shown.filterIndexed { index, text -> index == 0 || text != shown[index - 1] }
        assertEquals(forms.filter { it in steps }, steps)
        assertEquals(forms.first(), steps.first())
        assertEquals(forms.last(), steps.last())
        assertEquals("$steps", shortened, steps.size > 2)
    }

    private fun String.shownWhole() = if (length <= 20) this else take(19).trimEnd() + "…"

    private fun noBeatIn(name: String) = "No clear beat in $name. Set the tempo by hand."

    private val counted = "No clear beat in 1 track. Set the tempo by hand."

    @Test
    fun aLongNameIsShortenedMoreBeforeTheCount() = runDesktopComposeUiTest(1000, 640) {
        withoutABeatIn(
            "a very long name of a bass track", "guitar",
            forms = listOf(noBeatIn("a very long name of…"), noBeatIn("a very long…"), noBeatIn("a very…"), counted),
            shortened = true,
        )
    }

    @Test
    fun aDatedNameIsShortenedMoreBeforeTheCount() = runDesktopComposeUiTest(1000, 640) {
        withoutABeatIn(
            "2026-12-26 14.30.05", "guitar",
            forms = listOf(noBeatIn("2026-12-26 14.30.05"), noBeatIn("2026-12-26…"), noBeatIn("2026-12…"), counted),
            shortened = true,
        )
    }

    @Test
    fun twoTakesOfADayThatWouldReadTheSameAreCounted() = runDesktopComposeUiTest(1000, 640) {
        withoutABeatIn(
            "2026-12-26 14.30.05", "2026-12-26 14.45.10",
            forms = listOf(noBeatIn("2026-12-26 14.30.05"), counted),
            shortened = false,
        )
    }

    // Large text: every control is reached, and Done is whole on the first line in portrait (AC51).

    private fun largeText(width: Int, height: Int, scale: Float) {
        val window = TracksApp()
        window.fontScale = scale
        window.run(width, height, open = listOf(GUITAR, SAX)) {
            with(window) {
                tracks.openTempo()
                waitForIdle()
                if (width < height) {
                    val value = onNodeWithTag("tempo_value").getBoundsInRoot()
                    val done = onNodeWithTag("tempo_done").getBoundsInRoot()
                    assertTrue("$value $done", done.top < value.bottom && done.bottom > value.top)
                }
                for (tag in listOf("tempo_match", "tempo_done", "tracks_reference")) {
                    onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
                }
                tap("tracks_reference")
                onNodeWithTag("reference_${guitar.id}").assertIsDisplayed()
                onNodeWithTag("reference_${sax.id}").assertIsDisplayed()
            }
        }
    }

    @Test
    fun largeTextInPortrait() = largeText(360, 640, 1.5f)

    @Test
    fun largestTextInPortrait() = largeText(360, 640, 2f)

    @Test
    fun largeTextInLandscape() = largeText(640, 360, 1.5f)

    @Test
    fun largestTextInLandscape() = largeText(640, 360, 2f)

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
        // Once its tempo is set by hand, the line of any track: its beats if some were found, else its length.
        val unplaced = with { copy(unsure = setOf(2)) }
        line("96.0 BPM, guitar 100.0", unplaced.copy(byHand = setOf(2)))
        line(
            "100.0 BPM, as guitar",
            with { copy(found = mapOf(1 to found(100f), 2 to found(100f)), unsure = setOf(2)) }.copy(byHand = setOf(2)),
        )
        line(
            "0:12.50 long instead of 0:10.00",
            with { copy(found = mapOf(1 to found(100f), 2 to noLines), unsure = setOf(2)) }.copy(
                byHand = setOf(2),
                tracks = lineTracks.map { if (it.id == 2) it.copy(tempo = 8_000) else it },
            ),
        )
        // Right after a tap that could not place it, it is said, without the advice that was followed.
        line("No clear beat in sax.", said(done(noBeat = listOf(2))).copy(byHand = setOf(2)))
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
        // Of the tracks left as they were, two are named at most.
        line("drums, voice and 2 more were set by hand.", said(done(byHand = listOf(3, 4, 5, 6))))
        line("drums, voice and 1 more were set by hand.", said(done(byHand = listOf(3, 4, 6))))
        line("No clear beat in drums, voice and 1 more. Set the tempo by hand.", said(done(noBeat = listOf(3, 4, 6))))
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

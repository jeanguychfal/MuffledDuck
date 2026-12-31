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
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.record.Recording
import com.muffledduck.app.tracks.PartId
import com.muffledduck.app.tracks.BeatLines
import com.muffledduck.app.tracks.BeatMatch
import com.muffledduck.app.tracks.FoundBeats
import com.muffledduck.app.tracks.LaneState
import com.muffledduck.app.tracks.MatchSaid
import com.muffledduck.app.tracks.MatchState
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
/** Before a tap on Match and without a mark, the line has nothing to say. */
private const val NOTHING = " "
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
            onNodeWithTag("tempo_match").assertTextEquals("Match all").assertIsNotEnabled()
            gone("tracks_reference")
        }
    }

    // AC38: one tap, from a tool that was just opened.
    @Test
    fun oneTapOnMatchMatchesWithoutAnyOtherStep() = onTracks { ui ->
        with(ui) {
            assertEquals("nothing before the tap", 10_000, sax.tempo)
            says("Match all: 1 track goes onto $GUITAR.")
            enabled("tempo_match", "tracks_reference")
            tap("tempo_match")
            assertEquals(10_420, sax.tempo)
            assertEquals(10_000, guitar.tempo)
            assertEquals(Tool.Tempo, state.tool)
            gone("tempo_dialog", "reference_${guitar.id}")
            onNodeWithTag("tempo_value").assertTextEquals("100 BPM", "104.2%")
            says("All together with $GUITAR.")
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
            assertEquals(10_521, sax.tempo)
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
    fun aTrackWithoutABeatIsToldWhatToMarkAlsoOnceItsTempoIsSet() = onTracks(tool = false) { ui ->
        with(ui) {
            // Before the search: the lines of the tool have none either.
            beats.noBeat.add(recording(SAX).file)
            tracks.openTempo()
            waitForIdle()
            tap("tempo_match")
            says("0 of 1 together with $GUITAR.")
            tracks.setTempo(10_010)
            waitForIdle()
            says("No clear beat in $SAX. Mark two beats.")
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
                // Before the search, so that the lanes and the tap hear the same beats.
                leftOut(names)
                tracks.choose(state.tracks[1].id)
                tracks.openTempo()
                waitForIdle()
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

    private fun withoutABeat(names: List<String>, said: String) = drawingsKeepTheirHeight(said, names) {
        for (name in names.drop(2)) {
            beats.noBeat.add(recording(name).file)
        }
    }

    @Test
    fun withManyTracksWithoutABeatTheDrawingsKeepTheirHeight() =
        withoutABeat(shortNames, "1 of 7 together with bass.")

    @Test
    fun withManyTracksOfLongNamesWithoutABeatTheDrawingsKeepTheirHeight() = withoutABeat(
        longNames,
        "1 of 7 together with the bass of the sec….",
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
        val match = MatchState(reference = 1, found = mapOf(PartId(1) to found(100f), PartId(2) to found(96f)))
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
            base.copy(match = match.copy(found = mapOf(PartId(1) to found(100f), PartId(2) to found(96f)), percent = 40)),
            base.copy(match = match.copy(found = mapOf(PartId(1) to found(100f), PartId(2) to noLines))),
            base.copy(currentId = 1),
            said(MatchSaid.NoBeat),
            said(MatchSaid.NoBeatInReference(long)),
            said(done(matched = listOf(2, 3, 4))),
            said(done(matched = listOf(2, 3, 4, 6))),
            said(done(noBeat = listOf(long))),
            together(base, long, LaneState.Apart, LaneState.Apart),
            together(base, long, LaneState.Together, LaneState.Apart),
            together(base, long, LaneState.Together, LaneState.Together),
            said(done(noRoom = listOf(3))),
            base.copy(currentId = long, match = match.copy(reference = 1, found = mapOf(PartId(long) to noLines))),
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

    // A long name is shortened before the sentence is cut.

    /** The second line with [reference] leading, and these lanes for the tracks after it, in the order of [lineTracks]. */
    private fun together(base: TracksState, reference: Int, vararg lanes: LaneState): TracksState {
        val others = base.tracks.map { it.id }.filter { it != reference }
        val of = others.mapIndexed { i, id -> id to lanes[minOf(i, lanes.lastIndex)] }.toMap()
        return base.copy(match = MatchState(reference = reference, lanes = of + (reference to LaneState.Leads)))
    }

    @Test
    fun aLongNameOfTheLeaderIsShortened() = runDesktopComposeUiTest(1000, 640) {
        val tracks = listOf("a very long name of a bass track", "guitar").mapIndexed { index, name ->
            Track(index + 1, Recording(name, File("$index.wav"), 1, 4_000), 48_000, 480_000, 0, 1f)
        }
        val state = together(TracksState(tracks = tracks, currentId = 2, tool = Tool.Tempo), 1, LaneState.Together)
        val forms = listOf("a very long name of…", "a very long…", "a very…").map { "All together with $it." }
        assertEquals(forms, matchForms(state, tracks.first()))
        var width by mutableStateOf(1000)
        setContent { MaterialTheme { Box(Modifier.width(width.dp)) { SecondLine(state) } } }
        val shown = (1000 downTo 120 step 2).map {
            width = it
            waitForIdle()
            assertEquals(forms.first(), readAloud())
            written()
        }.toSet()
        assertTrue("$shown", forms.containsAll(shown))
    }

    // The lanes and the second line at 360 dp, with names of 6 letters (AC10)

    @Test
    fun theLanesAndTheSecondLineSayWhoIsTogetherAt360dp() {
        val names = listOf("guitar", "violin", "voices")
        val window = TracksApp()
        window.run(360, 640, names = names, open = names) {
            with(window) {
                for (name in names) {
                    beats.lines[recording(name).file] = beatLines(if (name == "violin") 96f else 100f)
                }
                beats.noBeat.add(recording("voices").file)
                tracks.openTempo()
                waitForIdle()
                fun lane(place: Int) = onNodeWithTag("lane_${state.tracks[place].id}").fetchSemanticsNode()
                    .config[SemanticsProperties.ContentDescription].joinToString()
                fun lanes(vararg words: String) = words.forEachIndexed { place, word ->
                    assertTrue(lane(place), word in lane(place))
                }
                // "Together" is spoken without its mark.
                lanes("leads", "apart", "mark two beats")
                assertEquals("Match all: 1 track goes onto guitar.", written())
                picture("lanes_before")
                tap("tempo_match")
                lanes("leads", "together", "mark two beats")
                assertEquals("1 of 2 together with guitar.", written())
                picture("lanes_after")
            }
        }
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
                    val mark = onNodeWithTag("tempo_mark").getBoundsInRoot()
                    val done = onNodeWithTag("tempo_done").getBoundsInRoot()
                    assertTrue("$mark $done", done.top < mark.bottom && done.bottom > mark.top)
                }
                for (tag in listOf("tempo_mark", "tempo_match", "tempo_done", "tracks_reference")) {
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
        disabled("tempo_match", "tracks_reference", "tempo_value", "tempo_plus", "tempo_mark", "tracks_add")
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
            assertEquals(10_521, sax.tempo)
            back()
            matched()
            tap("tempo_minus")
            assertEquals(10_313, sax.tempo)
            back()
            matched()
            tap("tempo_value")
            onNodeWithTag("tempo_field").assertTextEquals("100")
            onNodeWithTag("tempo_field").performTextReplacement("103")
            click("tempo_ok")
            assertEquals(10_729, sax.tempo)
        }
    }

    @Test
    fun theSecondLineFollowsEachCorrection() = onTracks { ui ->
        with(ui) {
            tap("tempo_match")
            says("All together with $GUITAR.")
            tap("tempo_plus")
            says("Match all: 1 track goes onto $GUITAR.")
            tap("tempo_minus")
            says("All together with $GUITAR.")
        }
    }

    // The same, with tracks that are counted at 60 and at 120.
    @Test
    fun theSecondLineCountsAsTheReference() = onTracks(tool = false) { ui ->
        with(ui) {
            beats.lines[recording(GUITAR).file] = beatLines(120f)
            beats.lines[recording(SAX).file] = beatLines(60f)
            tracks.openTempo()
            waitForIdle()
            tap("tempo_match")
            assertEquals(10_000, sax.tempo)
            println("COUNTS " + onNodeWithTag("tracks_info").fetchSemanticsNode().config[SemanticsProperties.Text])
            says("All together with $GUITAR.")
            println("COUNTS " + onNodeWithTag("tempo_value").fetchSemanticsNode().config[SemanticsProperties.Text])
            onNodeWithTag("tempo_value").assertTextEquals("120 BPM", "100%")
            tap("tempo_plus")
            println("COUNTS " + onNodeWithTag("tracks_info").fetchSemanticsNode().config[SemanticsProperties.Text])
            says("Match all: 1 track goes onto $GUITAR.")
            onNodeWithTag("tempo_value").assertTextEquals("121 BPM", "100.8%")
        }
    }

    // Every text of the second line (AC42, AC48)

    private val lineTracks = listOf("guitar", "sax", "drums", "voice", "a very long name of a bass track", "keys")
        .mapIndexed { index, name ->
            Track(index + 1, Recording(name, File("$name.wav"), 1, 4_000), 48_000, 480_000, 0, 1f)
        }

    private fun found(bpm: Float) = FoundBeats(DoubleArray(0), beatLines(bpm))

    private val noLines = FoundBeats(DoubleArray(0), BeatLines(LongArray(0), 0f))

    private fun done(
        matched: List<Int> = emptyList(),
        noBeat: List<Int> = emptyList(),
        noRoom: List<Int> = emptyList(),
    ) = MatchSaid.Done(matched, noBeat, noRoom)

    @Test
    fun theSecondLineSaysWhatMatchDidAndTheBeatsOfTheCurrentTrack() = runDesktopComposeUiTest {
        // The sax is current, the guitar is the reference.
        val base = TracksState(
            tracks = lineTracks, currentId = 2, tool = Tool.Tempo,
            match = MatchState(reference = 1, found = mapOf(PartId(1) to found(100f), PartId(2) to found(96f))),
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
        line("96.0 BPM, guitar 100.0", with { copy(found = mapOf(PartId(1) to found(100f), PartId(2) to found(48f))) })
        line("96.0 BPM", with { copy(found = mapOf(PartId(1) to noLines, PartId(2) to found(96f))) })
        line("100.0 BPM", base.copy(currentId = 1))
        line("No clear beat in sax. Mark two beats.", with { copy(found = mapOf(PartId(1) to found(100f), PartId(2) to noLines)) })
        line("No clear beat in sax. Mark two beats.", with { copy(unsure = setOf(PartId(2))) })
        // Before a tap, or for a track that was not searched: as in part 3.
        line(NOTHING, with { copy(found = emptyMap()) })
        line(NOTHING, base.copy(currentId = 3))
        // After Save this sound, or its Undo, nothing is known of that track; without that of the reference, one figure.
        line(NOTHING, with { copy(found = mapOf(PartId(1) to found(100f))) })
        line("96.0 BPM", with { copy(found = mapOf(PartId(2) to found(96f))) })
        line(
            "100.0 BPM, as guitar",
            with { copy(matched = mapOf(PartId(2) to BeatMatch(10_400, 0.0, 0f, beatLines(100f), beatLines(100f)))) },
        )

        line("Finding the beats… 40%", with { copy(percent = 40, said = MatchSaid.NoBeat) })
        val finding = with { copy(percent = 40) }
        line("Preparing the sound… 7%", finding.copy(preparing = 7))
        line("Finding the beats… 40%", finding.copy(savedAs = "a"))
        line("Cannot be played now.", finding.copy(problem = TracksProblem.CannotPlay))

        line("No clear beat in guitar. Mark two beats in it.", said(MatchSaid.NoBeatInReference(1)))
        // No beat anywhere.
        line("No clear beat found. Mark two beats in each track.", with { copy(found = mapOf(PartId(2) to noLines), said = MatchSaid.NoBeat) })
        // The current track alone, matched: its beats say it.
        line("96.0 BPM, guitar 100.0", said(done(matched = listOf(2))))
        // A large change is rounded away from 100%, so that the number is one that is told.
        fun at(id: Int, tempo: Int) = said(done(matched = listOf(id)))
            .copy(tracks = lineTracks.map { if (it.id == id) it.copy(tempo = tempo) else it })
        line("Large change: 89.9%. Check the marks, or Undo.", at(2, 8_999))
        line("Large change: 110.1%. Check the marks, or Undo.", at(2, 11_001))
        line("Large change: drums 89%. Check it, or Undo.", at(3, 8_999))
        line("Large change: drums 111%. Check it, or Undo.", at(3, 11_040))
        // The lanes say what each track needs: the line is about all of them.
        line("Match all: 4 tracks go onto guitar.", together(base, 1, LaneState.Apart, LaneState.Apart, LaneState.MarkTwoBeats, LaneState.Apart))
        line("Match all: 1 track goes onto guitar.", together(base, 1, LaneState.MarkTwoBeats, LaneState.Apart, LaneState.MarkTwoBeats))
        line("2 of 5 together with guitar.", together(base, 1, LaneState.Together, LaneState.Together, LaneState.Apart))
        line("All together with guitar.", together(base, 1, LaneState.Together))
        line(
            "0 of 5 together with guitar.",
            together(base, 1, LaneState.Apart).let { it.copy(match = it.match!!.copy(said = done(matched = listOf(2)))) },
        )
        line("No room: a track ends at 31 minutes at the latest.", said(done(noRoom = listOf(3))))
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
                for (tag in listOf("tempo_mark", "tempo_match", "tracks_reference", "tempo_done")) {
                    onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
                    val bounds = onNodeWithTag(tag).getBoundsInRoot()
                    assertTrue("$tag is cut: $bounds", bounds.left >= 0.dp && bounds.right <= width.dp)
                }
                val match = onNodeWithTag("tempo_match").performScrollTo().getBoundsInRoot()
                val choice = onNodeWithTag("tracks_reference").getBoundsInRoot()
                val done = onNodeWithTag("tempo_done").getBoundsInRoot()
                if (width < height) {
                    // Two rows: Mark, Match and Done, then the tempo and the choice of the reference.
                    val mark = onNodeWithTag("tempo_mark").getBoundsInRoot()
                    val value = onNodeWithTag("tempo_value").getBoundsInRoot()
                    assertTrue("$mark $match $done", match.top < done.bottom && match.bottom > done.top)
                    assertTrue("$mark $match", mark.top < match.bottom && mark.right <= match.left)
                    assertTrue("$value $choice", choice.top < value.bottom && choice.bottom > value.top)
                    assertTrue("$value $mark", value.top >= mark.bottom)
                } else {
                    // Above Done in the column.
                    assertTrue("$match $choice $done", match.bottom <= done.top && choice.bottom <= done.top)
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

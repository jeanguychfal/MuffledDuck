package com.muffledduck.app.tracks

import com.muffledduck.app.fakes.pitchMap
import com.muffledduck.app.model.Autotune
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.record.Recording
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val SECOND = TICKS_PER_SECOND.toLong()

class TracksStateTest {
    private fun track(id: Int, muted: Boolean = false) = Track(
        id, Recording("s$id", File("s$id.wav"), 1, 1000), 48_000, 48_000, 2_400, 1f, muted = muted,
    )

    private val state = TracksState(
        listOf(track(1), track(2)), currentId = 2, selection = FrameRange(100, 9_000), undoable = true,
    )

    /** Trim, cut, fade, undo, play, export, add. */
    private fun can(state: TracksState): List<Boolean> = with(state) {
        listOf(canTrim, canCut, canFade, canUndo, canPlay, canExport, canAdd)
    }

    private val nothing = List(7) { false }

    @Test
    fun theCurrentTrackAndTheWhole() {
        assertEquals(track(2), state.current)
        assertNull(state.copy(currentId = null).current)
        assertEquals(SECOND * 5 / 4, state.whole)
        assertEquals(8, MAX_TRACKS)
    }

    @Test
    fun allIsPossibleWithAPartSelected() {
        assertEquals(true, state.ready)
        assertEquals(List(7) { true }, can(state))
    }

    @Test
    fun withoutTracksOrWhileBusyExportingBlockedOrAskingNothingIsPossible() {
        val off = listOf(
            state.copy(tracks = emptyList(), currentId = null),
            state.copy(busy = true),
            state.copy(opening = true),
            state.copy(exporting = true),
            state.copy(blocked = true),
            state.copy(question = Question.Leave()),
            state.copy(finding = 0),
        )
        for (other in off) {
            assertEquals(false, other.ready)
            assertEquals(nothing, can(other))
        }
        assertEquals(true, state.copy(playing = true).ready)
    }

    @Test
    fun theEditsNeedASelectionAndTheRulesOfTheEditor() {
        assertEquals(listOf(false, false, false), can(state.copy(selection = null)).take(3))
        assertEquals("all of it", listOf(false, false, true), can(state.copy(selection = FrameRange(0, 48_000))).take(3))
        assertEquals("too little left", false, state.copy(selection = FrameRange(0, 45_601)).canCut)
        assertEquals("just enough left", true, state.copy(selection = FrameRange(0, 45_600)).canCut)
        assertEquals(listOf(false, false, false), can(state.copy(currentId = null)).take(3))
    }

    @Test
    fun undoNeedsAStep() {
        assertEquals(false, state.copy(undoable = false).canUndo)
    }

    @Test
    fun playAndExportNeedATrackThatIsHeard() {
        val muted = state.copy(tracks = listOf(track(1, muted = true), track(2, muted = true)), selection = null)
        assertEquals(false, muted.canPlay)
        assertEquals(false, muted.canExport)
        assertEquals("this track only is heard", true, muted.copy(only = true).canPlay)
        assertEquals(false, muted.copy(only = true).canExport)
        val one = muted.copy(tracks = listOf(track(2, muted = true)), only = true)
        assertEquals("the switch is absent", false, one.canPlay)
    }

    @Test
    fun theClarityIsThatOfTheRecordingOfTheCurrentTrack() {
        assertNull("not searched", state.clarity)
        val ofAnotherFile = mapOf(File("s1.wav") to pitchMap(recordedFrames = 48_000))
        assertNull(state.copy(pitchMaps = ofAnotherFile).clarity)
        fun clarity(map: PitchMap) = state.copy(pitchMaps = mapOf(File("s2.wav") to map)).clarity
        fun map(clearSeconds: Double) =
            pitchMap(recordedFrames = 48_000, soundSeconds = 10.0, clearSeconds = clearSeconds)
        assertEquals(Clarity.None, clarity(pitchMap(recordedFrames = 48_000, midis = emptyList())))
        assertEquals(Clarity.Few, clarity(map(4.9)))
        assertEquals(Clarity.Good, clarity(map(5.0)))
        assertNull("of what the file held before", clarity(pitchMap(recordedFrames = 47_999)))
        assertNull("of another rate", clarity(pitchMap(sampleRate = 44_100, recordedFrames = 48_000)))
        assertNull(state.copy(currentId = null).clarity)
    }

    /** The panel open on a track with its autotune and its notes. */
    private fun withNotes(autotune: Autotune? = Autotune(), map: PitchMap = pitchMap(recordedFrames = 48_000)) =
        state.copy(
            tracks = listOf(track(1), track(2).copy(autotune = autotune)),
            pitchMaps = mapOf(File("s2.wav") to map),
            tool = Tool.Autotune,
        )

    /** Shown, can change. */
    private fun notes(state: TracksState) = listOf(state.notesShown, state.notesCanChange)

    private val absent = listOf(false, false)
    private val dimmed = listOf(true, false)

    @Test
    fun theNotesAreShownAndCanChangeWithTheSwitchOn() {
        assertEquals(listOf(true, true), notes(withNotes()))
        assertEquals("no selection", listOf(true, true), notes(withNotes().copy(selection = null)))
        assertEquals(listOf(true, true), notes(withNotes().copy(playing = true)))
        val few = pitchMap(recordedFrames = 48_000, soundSeconds = 10.0, clearSeconds = 1.0)
        assertEquals("few clear notes", listOf(true, true), notes(withNotes(map = few)))
    }

    @Test
    fun withTheSwitchOffTheNotesAreShownButCannotChange() {
        assertEquals(dimmed, notes(withNotes(Autotune(on = false))))
    }

    @Test
    fun withoutAnAutotuneAClearNoteOrTheSearchDoneTheNotesAreNotShown() {
        assertEquals("no autotune yet", absent, notes(withNotes(autotune = null)))
        val noNote = pitchMap(recordedFrames = 48_000, midis = emptyList())
        assertEquals("no clear note", absent, notes(withNotes(map = noNote)))
        val finding = withNotes(autotune = null).copy(pitchMaps = emptyMap(), finding = 40)
        assertEquals("finding the notes", absent, notes(finding))
        // The file has another length than when it was searched: it is searched again.
        assertEquals("of what the file held before", absent, notes(withNotes(map = pitchMap(recordedFrames = 47_999))))
        assertEquals("not searched", absent, notes(withNotes().copy(pitchMaps = emptyMap())))
    }

    @Test
    fun theNotesAreThoseOfTheCurrentTrackWhileThePanelIsOpen() {
        assertEquals(absent, notes(withNotes().copy(tool = null)))
        assertEquals("a track without autotune", absent, notes(withNotes().copy(currentId = 1)))
        assertEquals(absent, notes(withNotes().copy(currentId = null)))
    }

    @Test
    fun theNotesCannotChangeWhileNothingCan() {
        val off = listOf(
            withNotes().copy(busy = true),
            withNotes().copy(opening = true),
            withNotes().copy(exporting = true),
            withNotes().copy(blocked = true),
            withNotes().copy(question = Question.Leave()),
        )
        for (other in off) {
            assertEquals(dimmed, notes(other))
        }
    }

    @Test
    fun atEightTracksNoneCanBeAdded() {
        assertEquals(false, state.copy(tracks = List(MAX_TRACKS) { track(it) }).canAdd)
        assertEquals(true, state.copy(tracks = List(MAX_TRACKS - 1) { track(it) }).canAdd)
    }
}

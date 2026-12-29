package com.muffledduck.app.tracks

import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.model.TimeLine
import com.muffledduck.app.projects.Made
import com.muffledduck.app.projects.Make
import com.muffledduck.app.projects.OpenedProject
import com.muffledduck.app.projects.Place
import com.muffledduck.app.projects.ProjectSound
import com.muffledduck.app.projects.ProjectText
import com.muffledduck.app.projects.ProjectWorld
import com.muffledduck.app.projects.ReadText
import com.muffledduck.app.projects.SaveOutcome
import com.muffledduck.app.projects.SaveRequest
import com.muffledduck.app.projects.SavedPoint
import com.muffledduck.app.projects.SavedSection
import com.muffledduck.app.projects.SoundRef
import com.muffledduck.app.projects.TextKind
import com.muffledduck.app.record.Recording
import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val FRAMES = 48_000L

/** Project work against the real store, with real files. */
class ProjectWorkTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private lateinit var world: ProjectWorld

    @Before
    fun setUp() {
        world = ProjectWorld(temporary.newFolder("app"))
    }

    /** The window's part, as its controller is to do it (ADR 0015). */
    private inner class Window {
        val store = world.store()
        val work = ProjectWork(world.projects)
        val history = TrackHistory()
        var tracks = listOf<Track>()
        private var lastId = 0

        fun track(recording: Recording) = Track(++lastId, recording, 48_000, FRAMES, 2_400, 1.5f)

        fun change(next: List<Track>) {
            history.push(Step(tracks, tracks.firstOrNull()?.id ?: 0, null, sounds = work.sounds))
            tracks = next
        }

        fun add(vararg recordings: Recording) = change(tracks + recordings.map { track(it) })

        fun alter(index: Int, alteration: (Track) -> Track) =
            change(tracks.mapIndexed { i, track -> if (i == index) alteration(track) else track })

        fun trim(index: Int, end: Long = 40_000) = alter(index) {
            val edit = Edit(EditKind.Trim, FrameRange(0, end.coerceAtMost(it.numFrames - 1)))
            it.copy(edits = it.edits + edit, numFrames = edit.range.end)
        }

        fun remove(index: Int) = change(tracks.filterIndexed { i, _ -> i != index })

        fun undo(): Boolean {
            val step = history.pop() ?: return false
            tracks = step.tracks
            work.restore(step.sounds)
            return true
        }

        private fun send(request: SaveRequest): SaveOutcome.Saved {
            val outcome = store.save(request) {}
            assertTrue("$outcome ${world.log}", outcome is SaveOutcome.Saved)
            return outcome as SaveOutcome.Saved
        }

        /** Save; with another name than the project's, Save as; without a project, the first save. */
        fun save(name: String? = null): SaveRequest {
            val request = work.request(name, name != null && name != work.name, tracks)
            val outcome = send(request)
            tracks = work.afterSave(request, outcome, history).tracks
            assertSaved()
            return request
        }

        /** *Save this sound*: what it would hold, for the track at [index]. */
        fun written(index: Int, replace: Boolean, copyName: String = "copy"): ProjectSound {
            val track = tracks[index]
            val recording = if (replace) track.recording else track.recording.copy(name = copyName)
            val content = "sound of ${recording.name} with ${track.edits}"
            return ProjectSound(
                recording,
                Make.Write(content.length.toLong()) { to ->
                    to.writeText(content)
                    Made.Done
                },
            )
        }

        fun saveSound(index: Int, replace: Boolean, copyName: String = "copy"): SaveRequest {
            val track = tracks[index]
            val written = written(index, replace, copyName)
            val request = work.request(null, false, tracks, written, of = track.id, replace = replace)
            val outcome = send(request)
            val step = Step(tracks, track.id, null, sounds = work.sounds)
            tracks = work.afterSave(request, outcome, history, step).tracks
            assertSaved()
            return request
        }

        /** Against the project file as it is on the disk: unsaved exactly when it has other tracks. */
        fun assertUnsavedIsAsTheFileSays() {
            val name = work.name ?: return
            val opened = store.open(name) as OpenedProject.Read
            val saved = opened.document.tracks.map {
                listOf(opened.sounds[it.sound].file, it.edits, it.start, it.levelDb, it.muted)
            }
            val shown = tracks.map { listOf(it.recording.file, it.edits, it.start, it.levelDb, it.muted) }
            assertEquals(shown != saved, work.isUnsaved(tracks))
        }

        /** What was just saved opens as it is shown, and nothing is left to save. */
        fun assertSaved() {
            assertFalse("saved", work.isUnsaved(tracks))
            val name = checkNotNull(work.name)
            val opened = store.open(name) as OpenedProject.Read
            val saved = opened.document.tracks.map {
                listOf(opened.sounds[it.sound].file, it.edits, it.start, it.muted)
            }
            assertEquals(tracks.map { listOf(it.recording.file, it.edits, it.start, it.muted) }, saved)
            assertEquals(work.sounds.map { it.file }, opened.sounds.map { it.file })
            assertEquals(tracks.map { it.recordedFrames }, opened.document.tracks.map { it.recordedFrames })
            val again = ProjectWork(world.projects)
            again.opened(name, opened.sounds, opened.document)
            assertFalse("opened again", again.isUnsaved(tracks))
        }
    }

    private fun recording(name: String) = world.recording(name)

    private fun inProject(name: String, file: String) = world.file(name, file)

    @Test
    fun unsavedIsExactlyWhatSaveWouldWriteAlsoAfterUndo() {
        val window = Window()
        window.add(recording("guitar"), recording("sax"))
        assertTrue("never saved", window.work.isUnsaved(window.tracks))
        window.save("Jam")
        val changes = listOf<Window.() -> Unit>(
            { add(recording("drums")) },
            { remove(1) },
            { trim(0) },
            { alter(0) { it.copy(start = 7) } },
            { alter(1) { it.copy(levelDb = -3) } },
            { alter(1) { it.copy(muted = true) } },
            { alter(1) { it.copy(tempo = 9_700) } },
            { alter(1) { it.copy(marks = listOf(5)) } },
            { alter(1) { it.copy(evening = listOf(EvenPoint(5, 5))) } },
            { change(tracks.reversed()) },
        )
        for (change in changes) {
            window.change()
            assertTrue(window.work.isUnsaved(window.tracks))
            window.undo()
            assertFalse(window.work.isUnsaved(window.tracks))
        }
        // What Save does not write does not count.
        val same = window.tracks.map {
            val recording = it.recording.copy(name = "x", sizeBytes = 1, durationMs = null)
            it.copy(id = it.id + 100, scale = 3f, recording = recording)
        }
        assertFalse(window.work.isUnsaved(same))
    }

    @Test
    fun aRecordingUsedThreeTimesIsCopiedOnce() {
        val window = Window()
        val guitar = recording("guitar")
        window.add(guitar, guitar, guitar)
        val request = window.save("Jam")
        assertEquals(listOf(Make.Copy), request.sounds.map { it.make })
        assertEquals(setOf(inProject("Jam", "guitar.wav")), window.tracks.map { it.recording.file }.toSet())
        assertEquals(listOf("guitar.wav", "project.muffledduck"), world.names("Jam"))
        assertTrue(guitar.file.exists())
    }

    @Test
    fun theRequestAndTheMapAfterASave() {
        val window = Window()
        val guitar = recording("guitar")
        val sax = recording("sax")
        window.add(guitar, sax)
        val first = window.work.request("Jam", true, window.tracks)
        assertEquals("Jam", first.name)
        assertTrue(first.isNew)
        assertEquals(listOf(guitar, sax), first.sounds.map { it.recording })
        assertEquals(listOf(Make.Copy, Make.Copy), first.sounds.map { it.make })
        val outcome = window.store.save(first) {} as SaveOutcome.Saved
        val moved = window.work.afterSave(first, outcome, window.history)
        assertEquals(mapOf(guitar.file to outcome.sounds[0], sax.file to outcome.sounds[1]), moved.files)
        assertEquals(outcome.sounds, moved.tracks.map { it.recording })
        assertEquals(outcome.sounds, window.work.sounds)
        assertEquals("the step before the save", outcome.sounds, window.history.pop()?.sounds)
        assertEquals("Jam", window.work.name)
        assertEquals(setOf("Jam"), window.work.touched)

        // A later save keeps what is there, and copies what is new.
        val tracks = moved.tracks
        val drums = recording("drums")
        val all = tracks + window.track(drums)
        val later = window.work.request(null, false, all)
        assertFalse(later.isNew)
        assertEquals("Jam", later.name)
        assertEquals(listOf(Make.Keep, Make.Keep, Make.Copy), later.sounds.map { it.make })
        val again = window.store.save(later) {} as SaveOutcome.Saved
        val more = window.work.afterSave(later, again, window.history)
        assertEquals(mapOf(drums.file to again.sounds[2]), more.files)
    }

    @Test
    fun theRequestAndTheMapAfterAReplace() {
        val window = Window()
        window.add(recording("guitar"), recording("sax"))
        window.save("Jam")
        window.trim(1)
        val former = window.tracks[1].recording
        val request = window.saveSound(1, replace = true)
        assertEquals(listOf("guitar", "sax"), request.sounds.map { it.recording.name })
        assertEquals(Make.Keep, request.sounds[0].make)
        assertTrue(request.sounds[1].make is Make.Write)
        assertEquals(listOf("guitar", "sax"), window.work.sounds.map { it.name })
        assertEquals(inProject("Jam", "sax (2).wav"), window.tracks[1].recording.file)
        assertEquals(emptyList<Edit>(), window.tracks[1].edits)
        assertEquals(40_000L, window.tracks[1].recordedFrames)
        assertTrue("the former file stays until the window closes", former.file.exists())
    }

    @Test
    fun theLevelOfTheSavedTrackIsRaisedByWhatIsKnownOnceItIsWritten() {
        val window = Window()
        window.add(recording("guitar"))
        window.add(recording("sax"))
        window.save("Jam")
        window.trim(0)
        val written = window.written(0, replace = true)
        var raised = 0
        val tracks = window.tracks
        val request = window.work.request(null, false, tracks, written, of = tracks[0].id, replace = true) { raised }
        val refs = request.sounds.map { SoundRef(it.recording.name, it.recording.file.name) }
        val asked = request.document(refs)
        raised = 4
        val later = request.document(refs)
        assertEquals(asked.tracks.map { it.levelDb + 4 }.take(1), later.tracks.map { it.levelDb }.take(1))
        assertEquals("only that track", asked.tracks.drop(1), later.tracks.drop(1))
        // What the window does meanwhile is not in it.
        window.tracks = window.tracks.map { it.copy(levelDb = 7, muted = true) }
        assertEquals(later, request.document(refs))
    }

    @Test
    fun aReplaceMapsNoFormerFileSoThatUndoFindsIt() {
        val window = Window()
        window.add(recording("guitar"))
        window.save("Jam")
        window.trim(0)
        val written = window.written(0, replace = true)
        val request = window.work.request(null, false, window.tracks, written, of = window.tracks[0].id, replace = true)
        val outcome = window.store.save(request) {} as SaveOutcome.Saved
        val step = Step(window.tracks, window.tracks[0].id, null, sounds = window.work.sounds)
        val moved = window.work.afterSave(request, outcome, window.history, step)
        assertEquals(emptyMap<File, Recording>(), moved.files)
        val track = moved.tracks.single()
        assertEquals(outcome.sounds.single(), track.recording)
        assertEquals(emptyList<Edit>(), track.edits)
        assertEquals(listOf(40_000L, 40_000L), listOf(track.recordedFrames, track.numFrames))
        assertEquals("pushed, with the former sound", window.tracks, window.history.pop()?.tracks)
    }

    @Test
    fun undoOfAReplaceAlsoAcrossALaterSave() {
        val window = Window()
        window.add(recording("guitar"), recording("sax"))
        window.save("Jam")
        window.trim(1)
        val former = window.tracks[1].recording
        val edits = window.tracks[1].edits
        window.saveSound(1, replace = true)
        val replacement = window.tracks[1].recording
        window.alter(0) { it.copy(start = 3) }
        window.save()
        window.undo()
        assertEquals(replacement, window.tracks[1].recording)
        window.undo()
        assertEquals(former, window.tracks[1].recording)
        assertEquals(edits, window.tracks[1].edits)
        assertEquals(listOf("guitar", "sax"), window.work.sounds.map { it.name })
        assertTrue(window.work.isUnsaved(window.tracks))
        window.save()
        assertEquals(former.file, window.tracks[1].recording.file)
        assertTrue(former.file.isFile)
        // Its replacement is a leftover now, deleted at closing.
        window.store.tidy("Jam")
        assertFalse(replacement.file.exists())
        assertTrue(former.file.isFile)
    }

    @Test
    fun aCopyKeepsTheFormerSoundAndTheOtherTracks() {
        val window = Window()
        val sax = recording("sax")
        window.add(sax, sax)
        window.save("Jam")
        window.trim(1)
        window.saveSound(1, replace = false, copyName = "sax edited")
        assertEquals(listOf("sax", "sax edited"), window.work.sounds.map { it.name })
        assertEquals(inProject("Jam", "sax.wav"), window.tracks[0].recording.file)
        assertEquals(inProject("Jam", "sax edited.wav"), window.tracks[1].recording.file)
    }

    @Test
    fun undoOfACopyAlsoAcrossALaterSave() {
        val window = Window()
        window.add(recording("guitar"), recording("sax"))
        window.save("Jam")
        window.trim(1)
        val former = window.tracks[1].recording
        window.saveSound(1, replace = false, copyName = "sax edited")
        val copy = window.tracks[1].recording
        window.alter(0) { it.copy(start = 3) }
        window.save()
        window.undo()
        window.undo()
        assertEquals(former, window.tracks[1].recording)
        assertEquals(listOf("guitar", "sax"), window.work.sounds.map { it.name })
        assertTrue(window.work.isUnsaved(window.tracks))
        window.save()
        assertEquals(listOf("guitar", "sax"), window.work.sounds.map { it.name })
        window.store.tidy("Jam")
        assertFalse(copy.file.exists())
    }

    @Test
    fun theTempoIsSavedAndInTheSafetyCopy() {
        val window = Window()
        window.add(recording("guitar"))
        window.save("Jam")
        window.alter(0) { it.copy(tempo = 10_420) }
        assertEquals(10_420, window.work.unsavedDocument(window.tracks).tracks.single().tempo)
        window.save()
        val opened = window.store.open("Jam") as OpenedProject.Read
        assertEquals(10_420, opened.document.tracks.single().tempo)
        val again = ProjectWork(world.projects)
        again.opened("Jam", opened.sounds, opened.document)
        assertFalse(again.isUnsaved(window.tracks))
        assertTrue(again.isUnsaved(window.tracks.map { it.copy(tempo = SAME_TEMPO) }))
    }

    @Test
    fun theSafetyCopyHasTheMarks() {
        val window = Window()
        window.add(recording("guitar"))
        window.alter(0) { it.copy(marks = listOf(5, 9)) }
        assertEquals(listOf(5L, 9L), window.work.unsavedDocument(window.tracks).tracks.single().marks)
    }

    @Test
    fun theCountIsSavedAndASoundWrittenKeepsIt() {
        val window = Window()
        window.add(recording("guitar"))
        window.save("Jam")
        window.alter(0) { it.copy(count = -1) }
        assertTrue(window.work.isUnsaved(window.tracks))
        assertEquals(-1, window.work.unsavedDocument(window.tracks).tracks.single().count)
        window.trim(0)
        window.saveSound(0, replace = true)
        assertEquals(-1, window.tracks.single().count)
        val opened = window.store.open("Jam") as OpenedProject.Read
        assertEquals(-1, opened.document.tracks.single().count)
    }

    @Test
    fun aSoundWrittenHasTheEveningBuiltIn() {
        val window = Window()
        window.add(recording("guitar"))
        window.save("Jam")
        // The first half lasts a quarter longer, and all at 80%.
        val points = listOf(EvenPoint(0, -100), EvenPoint(24_000, 29_900), EvenPoint(36_000, 41_900))
        window.alter(0) { it.copy(tempo = 8_000, marks = listOf(0, 24_000, 36_000), evening = points) }
        val held = window.work.unsavedDocument(window.tracks).tracks.single().evening
        assertEquals(points.map { SavedPoint(it.frame, it.evened) }, held)
        val former = window.tracks
        window.saveSound(0, replace = true)
        val track = window.tracks.single()
        assertEquals(emptyList<EvenPoint>(), track.evening)
        // 54 000 frames once evened.
        assertEquals(67_500L, track.recordedFrames)
        assertEquals(listOf(0L, 37_500L, 52_500L), track.marks)
        val opened = window.store.open("Jam") as OpenedProject.Read
        assertTrue(opened.document.tracks.single().evening.isEmpty())
        window.undo()
        assertEquals(former, window.tracks)
    }

    @Test
    fun aSoundWrittenHasTheMarksWhereTheyAreHeard() {
        val window = Window()
        window.add(recording("guitar"))
        window.save("Jam")
        // 1000 is cut away, then the first 9600 frames are heard twice, and all at 80%.
        val edits = listOf(
            Edit(EditKind.Cut, FrameRange(0, 4_800)),
            Edit(EditKind.Repeat, FrameRange(0, 9_600), copies = 1, every = 9_600),
        )
        window.alter(0) {
            it.copy(edits = edits, numFrames = 52_800, tempo = 8_000, marks = listOf(1_000, 10_000, 20_000, 45_000))
        }
        window.saveSound(0, replace = true)
        assertEquals(listOf(6_500L, 18_500L, 31_000L, 62_250L), window.tracks.single().marks)
        val opened = window.store.open("Jam") as OpenedProject.Read
        assertEquals(window.tracks.single().marks, opened.document.tracks.single().marks)
    }

    @Test
    fun theMarksOfASoundWrittenStayInItAndWithinTheLimit() {
        val window = Window()
        window.add(recording("guitar"))
        window.save("Jam")
        // At 150%, the last frame of 47999 rounds to the length.
        window.alter(0) {
            val edit = Edit(EditKind.Trim, FrameRange(0, 47_999))
            it.copy(edits = listOf(edit), numFrames = 47_999, tempo = 15_000, marks = listOf(47_998))
        }
        window.saveSound(0, replace = true)
        assertEquals(listOf(31_998L), window.tracks.single().marks)
        // Each mark twice: no more than a file takes.
        window.alter(0) {
            val edit = Edit(EditKind.Repeat, FrameRange(0, 2_400), copies = 1, every = 2_400)
            it.copy(edits = listOf(edit), numFrames = it.numFrames + 2_400, marks = List(MAX_MARKS) { n -> n.toLong() })
        }
        window.saveSound(0, replace = true)
        assertEquals(List(MAX_MARKS) { it.toLong() }, window.tracks.single().marks)
    }

    @Test
    fun aSoundWrittenOfATrackAtATempoHasItBuiltIn() {
        val window = Window()
        window.add(recording("guitar"))
        window.save("Jam")
        window.trim(0)
        window.alter(0) { it.copy(tempo = 8_000) }
        val former = window.tracks
        window.saveSound(0, replace = true)
        val track = window.tracks.single()
        // 40 000 frames at 80%.
        assertEquals(listOf(50_000L, 50_000L), listOf(track.recordedFrames, track.numFrames))
        assertEquals(SAME_TEMPO, track.tempo)
        val opened = window.store.open("Jam") as OpenedProject.Read
        assertEquals(SAME_TEMPO, opened.document.tracks.single().tempo)
        window.undo()
        assertEquals(former, window.tracks)
    }

    @Test
    fun aChangeOfASectionIsUnsavedAndSaved() {
        val window = Window()
        window.add(recording("guitar"))
        window.save("Jam")
        window.alter(0) { it.split(24_000) }
        // Also at one tempo, which sounds as before.
        assertTrue(window.work.isUnsaved(window.tracks))
        window.save()
        window.alter(0) { it.withTempo(1, 9_000) }
        assertTrue(window.work.isUnsaved(window.tracks))
        val safety = window.work.unsavedDocument(window.tracks)
        assertEquals(listOf(SavedSection(24_000, 9_000)), safety.tracks.single().sections)
        window.save()
        val opened = window.store.open("Jam") as OpenedProject.Read
        assertEquals(listOf(SavedSection(24_000, 9_000)), opened.document.tracks.single().sections)
    }

    @Test
    fun aSoundWrittenOfSectionsHasTheirTemposBuiltIn() {
        val window = Window()
        window.add(recording("guitar"))
        window.save("Jam")
        window.alter(0) {
            it.copy(marks = listOf(0, 12_000, 24_000, 36_000)).split(24_000).withTempo(0, 8_000).withTempo(1, 15_000)
        }
        val former = window.tracks
        window.saveSound(0, replace = true)
        val track = window.tracks.single()
        // 24 000 frames at 80%, then as many at 150%.
        assertEquals(46_000L, track.recordedFrames)
        assertEquals(SAME_TEMPO, track.tempo)
        assertEquals(listOf(Section(30_000, SAME_TEMPO)), track.sections)
        assertEquals(listOf(0L, 15_000L, 30_000L, 38_000L), track.marks)
        window.undo()
        assertEquals(former, window.tracks)
    }

    @Test
    fun aSectionHeardTwiceIsTwoInTheWrittenSoundAndOneCutAwayIsGone() {
        val window = Window()
        window.add(recording("guitar"))
        window.save("Jam")
        // The first 6000 frames, with the first section, are cut away; 18 000 to 30 000 of what is left, across the
        // second split, are heard twice.
        val edits = listOf(
            Edit(EditKind.Cut, FrameRange(0, 6_000)),
            Edit(EditKind.Repeat, FrameRange(18_000, 30_000), copies = 1, every = 12_000),
        )
        window.alter(0) {
            it.split(6_000).split(30_000).withTempo(1, 8_000)
                .copy(edits = edits, numFrames = 54_000, marks = listOf(6_000, 30_000))
        }
        window.saveSound(0, replace = true)
        // The second section, 24 000 frames at 80%; then 6000 at 100%, 6000 of the second again at 80%, and the rest.
        val track = window.tracks.single()
        assertEquals(listOf(30_000L, 36_000L, 43_500L), track.sections.map { it.start })
        assertEquals(listOf(SAME_TEMPO), track.sections.map { it.tempo }.distinct())
        assertEquals(listOf(0L, 30_000L, 43_500L), track.marks)
        assertEquals(61_500L, track.recordedFrames)
    }

    @Test
    fun everyStartAndMarkOfAWrittenSoundIsWhereItWasHeard() {
        val window = Window()
        window.add(recording("guitar"))
        window.save("Jam")
        val points = listOf(EvenPoint(0, -100), EvenPoint(17_001, 21_007), EvenPoint(36_000, 41_900))
        window.alter(0) {
            var next = it.copy(marks = listOf(701, 9_973, 23_011, 40_009), evening = points)
            for (mark in next.marks.drop(1)) {
                next = next.split(mark)
            }
            next.withTempo(1, 7_700).withTempo(2, 13_100).withTempo(3, 8_900)
        }
        val track = window.tracks.single()
        val nodes = track.speedMap.nodes.toList().chunked(2)

        // Where the engine plays a frame: evenly from one node to the next.
        fun played(frame: Long): Double {
            val (from, to) = nodes.zipWithNext().first { (_, to) -> frame <= to[0] }
            return from[1] + (frame - from[0]).toDouble() * (to[1] - from[1]) / (to[0] - from[0])
        }
        window.saveSound(0, replace = true)
        val written = window.tracks.single()
        assertEquals(nodes.last()[1], written.recordedFrames)
        assertEquals(track.marks.size, written.marks.size)
        for ((mark, place) in track.marks.zip(written.marks)) {
            assertEquals("mark $mark", played(mark), place.toDouble(), 1.0)
        }
        // Each start is where its mark is.
        assertEquals(written.marks.drop(1), written.sections.map { it.start })
    }

    /** A check that refused what the app makes would lose work (devlog 010-12). */
    @Test
    fun theLongestAndSlowestTrackOfTheMostSectionsReadsBack() {
        val window = Window()
        // At 70% it ends at 31 minutes.
        val frames = 1860L * 48_000 * 7 / 10
        var track = window.track(recording("guitar")).copy(recordedFrames = frames, numFrames = frames)
        for (n in 1..MAX_SECTIONS) {
            track = track.split(n * 48_000L)
        }
        track = track.copy(tempo = 7_000, sections = track.sections.map { it.copy(tempo = 7_000) })
        assertEquals(TimeLine.LONGEST, track.end)
        assertEquals(track, track.withTempo(3, 6_000))
        window.change(listOf(track))
        val document = window.work.unsavedDocument(window.tracks)
        val read = ProjectText.read(ProjectText.write(document, TextKind.Unsaved), TextKind.Unsaved)
        assertEquals(document, (read as ReadText.Read).document)
    }

    /**
     * Without sections, the silence of a Repeat has the one tempo, or in an evened track the speed as recorded, whatever
     * is cut: a cut only takes time away, so no such track gets past 31 minutes and *Save this sound* never refuses it.
     */
    @Test
    fun aCutNeverMakesATrackOfOneSectionLonger() {
        val second = 8_000L
        val repeat = Edit(EditKind.Repeat, FrameRange(600 * second, 601 * second), copies = 1, every = 100 * second)
        val plain = Window().track(recording("guitar")).copy(
            sampleRate = 8_000, recordedFrames = 1_200 * second, numFrames = 1_300 * second, edits = listOf(repeat),
        )
        val evening = listOf(EvenPoint(0, 0), EvenPoint(600 * second, 840 * second))
        for (track in listOf(plain.copy(tempo = 7_000), plain.copy(evening = evening))) {
            var cut = track
            // The sound before the silence, then what is left before it.
            for (range in listOf(FrameRange(600 * second, 601 * second), FrameRange(0, 600 * second))) {
                val edit = Edit(EditKind.Cut, range)
                val next = cut.copy(edits = cut.edits + edit, numFrames = cut.numFrames - (range.end - range.first))
                assertTrue("${next.heardFrames}", next.heardFrames < cut.heardFrames)
                cut = next
            }
        }
    }

    @Test
    fun aReplaceOfASoundThatAnotherTrackUsesIsRefused() {
        val window = Window()
        val sax = recording("sax")
        window.add(sax, sax)
        window.save("Jam")
        window.trim(1)
        val of = window.tracks[1].id
        val written = window.written(1, replace = true)
        assertThrows(IllegalArgumentException::class.java) {
            window.work.request(null, false, window.tracks, written, of = of, replace = true)
        }
        // With the other track gone, it is not shared, whatever a step still holds.
        window.remove(0)
        window.work.request(null, false, window.tracks, written, of = of, replace = true)
    }

    @Test
    fun aWrittenSoundAndItsTrackGoTogether() {
        val window = Window()
        window.add(recording("sax"))
        window.save("Jam")
        val of = window.tracks[0].id
        val written = window.written(0, replace = false)
        val wrong = listOf<() -> Unit>(
            { window.work.request(null, false, window.tracks, written) },
            { window.work.request(null, false, window.tracks, of = of) },
            { window.work.request(null, false, window.tracks, replace = true) },
            { window.work.request(null, false, window.tracks, written, of = of + 9) },
        )
        for (call in wrong) {
            assertThrows(IllegalArgumentException::class.java) { call() }
        }
    }

    @Test
    fun aSoundNotYetInTheProjectIsCopiedWithItsCopyButNotWithItsReplacement() {
        val window = Window()
        window.add(recording("guitar"))
        window.save("Jam")
        window.add(recording("sax"))
        window.trim(1)
        window.saveSound(1, replace = false, copyName = "sax edited")
        assertEquals(listOf("guitar", "sax", "sax edited"), window.work.sounds.map { it.name })
        window.add(recording("drums"))
        window.trim(2)
        val drums = window.tracks[2].recording
        window.saveSound(2, replace = true)
        assertEquals(listOf("guitar", "sax", "sax edited", "drums"), window.work.sounds.map { it.name })
        window.undo()
        assertEquals("Undo brings back the recording", drums, window.tracks[2].recording)
        window.save()
        assertEquals(listOf("guitar", "sax", "sax edited", "drums"), window.work.sounds.map { it.name })
        assertEquals(drums.name, window.tracks[2].recording.name)
    }

    @Test
    fun aRemovedTracksSoundStaysInTheProjectOnceSaved() {
        val window = Window()
        window.add(recording("guitar"), recording("sax"))
        window.save("Jam")
        window.remove(1)
        window.save()
        assertEquals(listOf("guitar", "sax"), window.work.sounds.map { it.name })
        assertEquals(listOf("guitar.wav", "project.muffledduck", "sax.wav"), world.names("Jam"))
        window.undo()
        assertEquals(inProject("Jam", "sax.wav"), window.tracks[1].recording.file)
        window.save()
    }

    @Test
    fun aRecordingRemovedBeforeTheSaveStaysWhereItIsAndIsCopiedAfterUndo() {
        val window = Window()
        val sax = recording("sax")
        window.add(recording("guitar"), sax)
        window.remove(1)
        window.save("Jam")
        window.undo()
        assertEquals(sax, window.tracks[1].recording)
        window.save()
        assertEquals(inProject("Jam", "sax.wav"), window.tracks[1].recording.file)
    }

    @Test
    fun undoToTheFirstStepAcrossTwoSavesAndAReplace() {
        val window = Window()
        window.add(recording("guitar"))
        window.add(recording("sax"))
        window.trim(0)
        window.save("Jam")
        window.alter(1) { it.copy(start = 9) }
        window.add(recording("drums"))
        window.save()
        window.saveSound(0, replace = true)
        var steps = 0
        while (window.undo()) {
            steps++
            for (file in window.tracks.map { it.recording.file } + window.work.sounds.map { it.file }) {
                assertEquals(world.folder("Jam"), file.parentFile)
                assertTrue("$file", file.isFile)
            }
        }
        assertEquals(6, steps)
        assertTrue(window.tracks.isEmpty())
        assertEquals(listOf("guitar", "sax", "drums"), window.work.sounds.map { it.name })
    }

    @Test
    fun saveAsCopiesEverythingAndUndoThenUsesNoFileOfTheFirstProject() {
        val window = Window()
        window.add(recording("guitar"), recording("sax"))
        window.save("Jam")
        window.trim(0)
        window.saveSound(0, replace = true)
        window.remove(1)
        window.save()
        val jam = world.snapshot(world.folder("Jam"))
        val request = window.save("Other")
        assertTrue(request.isNew)
        assertTrue(request.sounds.all { it.make == Make.Copy })
        assertEquals("the unused sound too", listOf("guitar", "sax"), window.work.sounds.map { it.name })
        assertEquals(setOf("Jam", "Other"), window.work.touched)
        assertEquals(jam, world.snapshot(world.folder("Jam")))
        window.undo()
        window.undo()
        assertEquals("before the Replace", 1, window.tracks[0].edits.size)
        assertEquals("not its replacement", listOf("guitar", "sax"), window.work.sounds.map { it.name })
        while (window.undo()) {
            if (window.tracks.isNotEmpty()) {
                window.save()
                assertTrue(window.tracks.all { it.recording.file.parentFile == world.folder("Other") })
                window.undo()
            }
        }
        assertEquals(jam, world.snapshot(world.folder("Jam")))
    }

    @Test
    fun anOpenedProjectIsSavedUntilItChanges() {
        val window = Window()
        window.add(recording("guitar"), recording("sax"))
        window.trim(0)
        window.save("Jam")
        val opened = window.store.open("Jam") as OpenedProject.Read
        val work = ProjectWork(world.projects)
        work.opened("Jam", opened.sounds, opened.document)
        assertEquals("Jam", work.name)
        assertEquals(opened.sounds, work.sounds)
        assertFalse(work.isUnsaved(window.tracks))
        assertTrue(work.isUnsaved(window.tracks.drop(1)))
        assertEquals(emptySet<String>(), work.touched)
        val document = work.unsavedDocument(window.tracks)
        assertTrue("a window of its own", document.work != opened.document.work)
    }

    @Test
    fun aSafetyCopyThatDiffersHasOneMoreRevision() {
        val window = Window()
        window.add(recording("guitar"))
        val first = window.work.unsavedDocument(window.tracks)
        assertEquals(first, window.work.unsavedDocument(window.tracks))
        window.alter(0) { it.copy(start = 1) }
        val second = window.work.unsavedDocument(window.tracks)
        assertEquals(first.work, second.work)
        assertEquals(first.revision + 1, second.revision)
        window.undo()
        assertEquals(first.revision + 2, window.work.unsavedDocument(window.tracks).revision)
        assertTrue(ProjectWork(world.projects).unsavedDocument(window.tracks).work != first.work)
    }

    @Test
    fun whatDiffersFromTheLastSaveIsNeverOutOfDate() {
        val window = Window()
        window.add(recording("guitar"))
        val before = window.work.unsavedDocument(window.tracks)
        window.save("Jam")
        assertTrue(window.store.isOutdated(before))
        assertTrue("as saved", window.store.isOutdated(window.work.unsavedDocument(window.tracks)))
        window.trim(0)
        assertFalse(window.store.isOutdated(window.work.unsavedDocument(window.tracks)))
        // Also if the change that was saved was never given to the safety copy.
        window.alter(0) { it.copy(start = 2) }
        window.save()
        window.undo()
        assertFalse(window.store.isOutdated(window.work.unsavedDocument(window.tracks)))
        // Nor a sound that only has another name.
        window.save()
        val renamed = window.tracks.map { it.copy(recording = it.recording.copy(name = "other")) }
        assertTrue(window.store.isOutdated(window.work.unsavedDocument(window.tracks)))
        window.work.restore(window.work.sounds.map { it.copy(name = "other") })
        assertFalse(window.store.isOutdated(window.work.unsavedDocument(renamed)))
    }

    @Test
    fun afterSaveTakesTheRequestThatWasSavedAndItsStepAsItWas() {
        val window = Window()
        window.add(recording("guitar"))
        val first = window.work.request("Jam", true, window.tracks)
        val outcome = window.store.save(first) {} as SaveOutcome.Saved
        fun refused(call: () -> Unit) {
            assertThrows(IllegalArgumentException::class.java) { call() }
        }
        val other = window.work.request("Jam", true, window.tracks)
        refused { window.work.afterSave(first, outcome, window.history) }
        val step = Step(window.tracks, window.tracks[0].id, null, sounds = window.work.sounds)
        refused { window.work.afterSave(other, outcome, window.history, step) }
        window.work.afterSave(other, outcome, window.history)
        refused { window.work.afterSave(other, outcome, window.history) }

        window.tracks = window.tracks.map { it.copy(recording = outcome.sounds[0]) }
        window.trim(0)
        val of = window.tracks[0].id
        val written = window.written(0, replace = true)
        val request = window.work.request(null, false, window.tracks, written, of = of, replace = true)
        val worked = window.store.save(request) {} as SaveOutcome.Saved
        val sounds = window.work.sounds
        refused { window.work.afterSave(request, worked, window.history) }
        fun after(tracks: List<Track>, had: List<Recording>) =
            window.work.afterSave(request, worked, window.history, Step(tracks, of, null, sounds = had))
        refused { after(window.tracks, emptyList()) }
        refused { after(emptyList(), sounds) }
        after(window.tracks, sounds)
    }

    @Test
    fun namesThatDifferOnlyByCaseAreTheSameFile() {
        val window = Window()
        window.add(recording("guitar"))
        window.save("Jam")
        val opened = window.store.open("Jam") as OpenedProject.Read
        val work = ProjectWork(world.projects)
        work.opened("Jam", opened.sounds, opened.document)
        val other = Recording("guitar", inProject("Jam", "Guitar.WAV"), 1, 1)
        assertFalse(work.isUnsaved(window.tracks.map { it.copy(recording = other) }))
    }

    @Test
    fun aContinuedWindowIsNotOpenedAgain() {
        val window = Window()
        window.add(recording("guitar"))
        window.save("Jam")
        val work = resumed(window, project = true)
        val opened = window.store.open("Jam") as OpenedProject.Read
        assertThrows(IllegalStateException::class.java) { work.opened("Jam", opened.sounds, opened.document) }
    }

    @Test
    fun theSafetyCopyHasTheListedSoundsAndTheOthersWithTheirPlaces() {
        val window = Window()
        window.add(recording("guitar"), recording("sax"))
        window.save("Jam")
        window.remove(1)
        window.add(recording("drums"))
        window.trim(1)
        window.alter(1) { it.copy(start = 5, levelDb = -2, muted = true) }
        val document = window.work.unsavedDocument(window.tracks)
        val text = ProjectText.write(document, TextKind.Unsaved)
        assertEquals(document, (ProjectText.read(text, TextKind.Unsaved) as ReadText.Read).document)
        assertEquals("Jam", document.project)
        assertEquals(
            listOf("guitar" to Place.Project("Jam"), "sax" to Place.Project("Jam"), "drums" to Place.Recordings),
            document.sounds.map { it.name to it.place },
        )
        assertTrue(document.sounds.all { it.made == null })
        assertEquals(listOf(0, 2), document.tracks.map { it.sound })
        val track = document.tracks[1]
        assertEquals(window.tracks[1].edits, track.edits)
        assertEquals(listOf(5L, -2, true, 1_500), listOf(track.start, track.levelDb, track.muted, track.scale))
        assertEquals(
            listOf(inProject("Jam", "guitar.wav"), inProject("Jam", "sax.wav"), File(world.recordings, "drums.wav")),
            window.store.files(document),
        )
    }

    @Test
    fun aShownNameThatAFileCannotHoldIsChangedInTheSafetyCopy() {
        val work = ProjectWork(world.projects)
        val odd = Recording("a\nb" + "c".repeat(300), File(world.recordings, "odd.wav"), 1, 1)
        val document = work.unsavedDocument(listOf(Window().track(odd)))
        val text = ProjectText.write(document, TextKind.Unsaved)
        assertTrue(ProjectText.read(text, TextKind.Unsaved) is ReadText.Read)
    }

    /** The safety copy of [window], and the work that Continue makes of it. */
    private fun resumed(window: Window, project: Boolean): ProjectWork {
        val waiting = window.work.unsavedDocument(window.tracks)
        val work = ProjectWork(world.projects)
        if (project) {
            val opened = window.store.open("Jam") as OpenedProject.Read
            work.opened("Jam", opened.sounds, opened.document)
        }
        val files = window.store.files(waiting)
        work.resumed(waiting, waiting.sounds.mapIndexed { i, it -> Recording(it.name, files[i], 1, 1) })
        assertEquals(waiting.work, work.unsavedDocument(window.tracks).work)
        // Without its project, the safety copy no longer names one: it differs.
        val more = if (project) 0 else 1
        assertEquals(waiting.revision + more, work.unsavedDocument(window.tracks).revision)
        return work
    }

    @Test
    fun continuedWorkIsComparedWithTheProjectAndCopiesOnlyWhatIsNotThere() {
        val window = Window()
        window.add(recording("guitar"))
        window.save("Jam")
        window.add(recording("sax"))
        val work = resumed(window, project = true)
        assertEquals("Jam", work.name)
        assertEquals(listOf("guitar"), work.sounds.map { it.name })
        assertEquals(setOf("Jam"), work.touched)
        assertTrue(work.isUnsaved(window.tracks))
        assertFalse(work.isUnsaved(window.tracks.take(1)))
        val request = work.request(null, false, window.tracks)
        assertEquals(listOf(Make.Keep, Make.Copy), request.sounds.map { it.make })
        assertTrue(window.store.save(request) {} is SaveOutcome.Saved)
    }

    @Test
    fun continuedWorkWhoseProjectIsGoneIsSavedAsANewOne() {
        val window = Window()
        window.add(recording("guitar"), recording("sax"))
        window.save("Jam")
        window.remove(1)
        world.folder("Jam").deleteRecursively()
        val work = resumed(window, project = false)
        assertNull(work.name)
        assertEquals(listOf("guitar", "sax"), work.sounds.map { it.name })
        assertTrue(work.isUnsaved(window.tracks))
        assertEquals("Jam", work.proposedName(window.tracks, emptyList()))
        val request = work.request("Jam", true, window.tracks)
        assertEquals(listOf(Make.Copy, Make.Copy), request.sounds.map { it.make })
        val outcome = window.store.save(request) {} as SaveOutcome.Saved
        assertEquals(listOf("guitar", "sax"), outcome.missing)
    }

    @Test
    fun theSoundsOfADamagedProjectAreAllCopiedAndItsNameIsProposed() {
        val window = Window()
        window.add(recording("guitar"), recording("sax"))
        window.save("Jam")
        inProject("Jam", "project.muffledduck").writeText("broken")
        val damaged = window.store.open("Jam") as OpenedProject.Damaged
        val other = Window()
        other.work.opened(null, damaged.sounds)
        other.tracks = listOf(other.track(damaged.sounds[0]))
        assertNull(other.work.name)
        assertEquals("Jam (2)", other.work.proposedName(other.tracks, listOf("jam")))
        assertEquals("Jam", other.work.proposedName(other.tracks, emptyList()))
        val jam = world.snapshot(world.folder("Jam"))
        other.save("Jam (2)")
        assertEquals(listOf("guitar", "sax"), other.work.sounds.map { it.name })
        assertEquals(setOf("Jam (2)"), other.work.touched)
        assertEquals(jam, world.snapshot(world.folder("Jam")))
    }

    @Test
    fun theProposedNameIsTheFirstTracksUnlessAllSoundsAreOfOneProject() {
        val window = Window()
        window.add(recording("guitar"), recording("sax"))
        assertEquals("guitar", window.work.proposedName(window.tracks, emptyList()))
        assertEquals("guitar (2)", window.work.proposedName(window.tracks, listOf("Guitar")))
        window.save("Jam")
        assertEquals("Save as", "guitar", window.work.proposedName(window.tracks, listOf("Jam")))
        val mixed = Window()
        mixed.work.opened(null, listOf(Recording("sax", inProject("Jam", "sax.wav"), 1, 1)))
        mixed.add(recording("drums"))
        assertEquals("drums", mixed.work.proposedName(mixed.tracks, emptyList()))
    }

    @Test
    fun nothingIsUnsavedAfterASaveOfAMissingSound() {
        val window = Window()
        val guitar = recording("guitar")
        window.add(guitar, recording("sax"))
        guitar.file.delete()
        window.save("Jam")
        window.alter(0) { it.copy(start = 1) }
        window.save()
    }

    /** Whatever is done, every save is accepted, nothing is unsaved after it, and Undo finds its files. */
    @Test
    fun randomWorkIsAlwaysSaveable() {
        repeat(200) { run ->
            world = ProjectWorld(temporary.newFolder("run$run"))
            val random = Random(run)
            val window = Window()
            var names = 0
            val done = mutableListOf<String>()
            try {
                window.add(recording("r0"))
                repeat(30) {
                    val count = window.tracks.size
                    val index = if (count == 0) 0 else random.nextInt(count)
                    val choice = random.nextInt(11)
                    done.add("$choice:$index")
                    when {
                        choice == 0 && count < 8 -> window.add(recording("r${random.nextInt(4)}"))
                        choice == 1 && count < 8 && window.work.sounds.isNotEmpty() ->
                            window.add(window.work.sounds.random(random))
                        choice == 2 && count > 1 -> window.remove(index)
                        choice == 3 && count > 0 && window.tracks[index].numFrames > 10_000 ->
                            window.trim(index, window.tracks[index].numFrames - 100)
                        choice == 4 -> window.undo()
                        choice == 5 && count > 0 -> window.save(if (window.work.name == null) "p${names++}" else null)
                        choice == 6 && count > 0 && window.work.name != null -> window.save("p${names++}")
                        choice == 10 && count > 0 -> window.alter(index) { it.copy(start = random.nextLong(3)) }
                        choice >= 7 && choice < 10 && count > 0 && window.work.name != null &&
                            window.tracks[index].edits.isNotEmpty() -> {
                            val file = window.tracks[index].recording.file
                            val shared = window.tracks.count { it.recording.file == file } > 1
                            window.saveSound(index, replace = choice == 7 && !shared, copyName = "c${names++}")
                        }
                    }
                    for (file in window.tracks.map { it.recording.file } + window.history.files) {
                        assertTrue("gone: $file", file.isFile)
                    }
                    window.assertUnsavedIsAsTheFileSays()
                    if (random.nextBoolean() && window.tracks.isNotEmpty()) {
                        val safety = window.work.unsavedDocument(window.tracks)
                        if (window.work.isUnsaved(window.tracks)) {
                            assertFalse("unsaved work out of date", window.store.isOutdated(safety))
                        }
                    }
                }
            } catch (e: Throwable) {
                throw AssertionError("run $run after $done", e)
            }
        }
    }
}

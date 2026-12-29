package com.muffledduck.app.tracks

import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.model.TimeLine
import com.muffledduck.app.projects.FileNames
import com.muffledduck.app.projects.Made
import com.muffledduck.app.projects.Make
import com.muffledduck.app.projects.ProjectSound
import com.muffledduck.app.projects.SaveOutcome
import com.muffledduck.app.projects.SaveRequest
import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.RecordingNames
import java.io.File
import java.util.Locale
import kotlin.math.pow
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The highest level of a track (006). */
private const val HIGHEST_LEVEL_DB = 12

/** The header of a 24-bit WAV, and the bytes of each of its frames. */
private const val WAV_HEADER_BYTES = 44L
private const val BYTES_PER_FRAME = 3L

/**
 * The project of the window of the tracks (ADR 0015): what would be lost and the safety copy, opening a project, save,
 * Save as, the dialog of the name and what follows a save. [TracksController] is its [Window] and calls it for all
 * that. Threads as there: called on the main thread; [files] are used on [engineDispatcher] and answer with
 * [postToMain]. Null [files]: there are no projects.
 */
internal class ProjectSession(
    private val files: ProjectFiles?,
    private val window: Window,
    private val engine: TrackEngine,
    /** The window's Undo: its steps are moved to the copies of a save. */
    private val history: TrackHistory,
    private val scope: CoroutineScope,
    private val engineDispatcher: CoroutineDispatcher,
    private val postToMain: (() -> Unit) -> Unit,
    private val log: (String) -> Unit,
) {
    /** What this needs of the window of the tracks. */
    interface Window {
        var state: TracksState

        /** Counts the closes, to drop late answers. Also read on the audio-control thread. */
        var number: Int

        /** True if closing a window without a project loses nothing. */
        val disposable: Boolean

        fun pause()

        /** [state] without what a step, a selection or an export says. */
        fun cleared(state: TracksState): TracksState

        fun closeAndGoOn(then: Target)

        /** Closes the window, whatever it holds. */
        fun close()

        /**
         * The window after a save, [next]: the preview and the locks follow the [copies]. [rewritten]: the track of
         * *Save this sound*, whose sound now has its edits.
         */
        fun saved(next: TracksState, copies: Map<File, Recording>, rewritten: Int?)

        /** Replaces the window by [next], a project that was read; [unopened] has the sounds that are never opened. */
        fun show(next: TracksState, unopened: Set<File>)

        /** Searches the notes of the tracks that have an autotune and no notes, one recording after the other. */
        fun searchNotes()
    }

    /** A new one for each window. */
    private var work = ProjectWork(files?.folder)

    /** What a question asked to do once the save that runs has succeeded. */
    private var after: Target? = null

    /** The window holds work from Continue that is not saved. */
    private var resumed = false

    /** The window holds the sounds of a damaged project. */
    private var damaged = false

    /** The sounds of the project that could not be opened: they are never opened. */
    var unopened: Set<File> = emptySet()
        private set

    /** The window's project; null: it has none. */
    val name: String? get() = work.name

    /** The sounds of the project, used or not: for a step of Undo. */
    val sounds: List<Recording> get() = work.sounds

    /** Undo: the sounds as the step has them. */
    fun restore(sounds: List<Recording>) = work.restore(sounds)

    fun nothingToLose(): Boolean =
        when {
            work.name != null -> !work.isUnsaved(window.state.tracks)
            // Not before it is saved or given up.
            resumed -> false
            // The folder of the damaged project still has what was not changed.
            else -> window.disposable || (damaged && history.isEmpty)
        }

    /** Says what is not saved, and lets the safety copy follow it. After each change of what Save would write. */
    fun protect() {
        val files = files ?: return
        val tracks = window.state.tracks
        if (tracks.isEmpty()) {
            files.follow(null)
            return
        }
        window.state = window.state.copy(unsaved = work.isUnsaved(tracks))
        files.follow(if (nothingToLose()) null else work.unsavedDocument(tracks))
    }

    /** True, and asked, if work waits: nothing opens before an answer. [then] is what was to be opened. */
    fun askedAboutWaiting(name: String, then: Target): Boolean {
        if (files?.waiting == null) {
            return false
        }
        window.pause()
        window.state = window.state.copy(question = Question.WorkWaits(name, then), naming = null)
        return true
    }

    /** Reads the project [name] and shows it in place of the window. The caller has checked that nothing is lost. */
    fun open(name: String) {
        if (files == null || askedAboutWaiting(name, Target.Project(name))) {
            return
        }
        if (window.state.tracks.isNotEmpty() && !nothingToLose()) {
            window.pause()
            window.state = window.state.copy(question = Question.Leave(work.name, Target.Project(name)), naming = null)
            return
        }
        read(name, damagedSounds = false)
    }

    /** [Answer.OpenSounds]: the sounds of the damaged project [name], as work without a project. */
    fun openSounds(name: String) {
        if (files == null || window.state.opening) {
            return
        }
        read(name, damagedSounds = true)
    }

    /**
     * Opens the waiting work as it was. It keeps waiting until the window has it: only then is its copy written again.
     */
    fun continueWork() {
        val files = files ?: return
        val waiting = files.waiting ?: return
        val s = window.state
        if (s.blocked || s.exporting || s.saving || s.busy || s.opening || s.tracks.isNotEmpty()) {
            return
        }
        window.pause()
        window.state = window.cleared(s).copy(opening = true, question = null, naming = null)
        val mine = ++window.number
        scope.launch(engineDispatcher) {
            val opened = files.resume(waiting.document, engine) { mine == window.number } ?: return@launch
            // Its project may be gone, damaged or newer: the list shows what there is.
            val lost = waiting.document.project != null && (opened as? ProjectOpening.Ready)?.name == null
            val list = if (lost) files.list() else null
            postToMain {
                list?.let(files.onList)
                if (mine == window.number) {
                    opened(waiting.name, opened)
                }
            }
        }
    }

    /** Gives up the waiting work. The user has said yes. */
    fun discardWork() {
        val files = files ?: return
        val s = window.state
        if (files.waiting == null || s.blocked || s.saving || s.opening) {
            return
        }
        window.state = s.copy(question = s.question.takeUnless { it is Question.WorkWaits })
        files.discard()
    }

    private fun read(name: String, damagedSounds: Boolean) {
        val files = files ?: return
        window.pause()
        window.state = window.cleared(window.state).copy(opening = true, question = null, naming = null)
        val mine = ++window.number
        scope.launch(engineDispatcher) {
            val opened = files.open(name, engine, damagedSounds) { mine == window.number } ?: return@launch
            // A project that does not open may have left the list.
            val list = if (opened is ProjectOpening.Ready) null else files.list()
            postToMain {
                list?.let(files.onList)
                if (mine == window.number) {
                    opened(name, opened)
                }
            }
        }
    }

    /** Writes the project; before the first save it asks its name. */
    fun save() {
        val s = ready()?.takeIf { it.canSave } ?: return
        val name = s.project
        if (name == null) {
            askName(then = null)
        } else {
            write(name, isNew = false, then = null)
        }
    }

    fun saveAs() {
        if (ready()?.canSaveAs == true) {
            askName(then = null)
        }
    }

    fun saveNamed(name: String) {
        val s = window.state
        val naming = s.naming ?: return
        if (s.blocked || s.saving || s.busy || s.opening || FileNames.problem(name, naming.taken) != null) {
            return
        }
        write(RecordingNames.clean(name), isNew = true, naming.then)
    }

    /** The name that *Save a copy* proposes. */
    fun proposedCopyName(): String {
        val current = window.state.current ?: return ""
        return RecordingNames.edited(current.recording.name, soundNames())
    }

    /**
     * *Save this sound*: works out the current track's sound with its edits, saves it in the project, in its place with
     * [replace] and otherwise as [copyName], and saves the project. The track is changed only once that succeeds.
     */
    fun saveSound(replace: Boolean, copyName: String) {
        val s = ready()?.takeIf { it.canSaveSound } ?: return
        val track = s.current ?: return
        val refused = if (replace) s.soundShared else RecordingNames.problem(copyName, soundNames()) != null
        if (refused || s.soundTooLong) {
            return
        }
        val name = work.name ?: return
        val recording = if (replace) {
            track.recording
        } else {
            track.recording.copy(name = RecordingNames.clean(copyName))
        }
        write(name, isNew = false, then = null, Worked(track, recording, replace, s.selection))
    }

    /** The names that the sounds of the project have, or will have. */
    private fun soundNames(): List<String> = (work.sounds + window.state.tracks.map { it.recording }).map { it.name }

    fun cancelNaming() {
        window.state = window.state.copy(naming = null)
    }

    /** [Answer.Save]: saves, and only if that succeeds does [then]. */
    fun saveThen(then: Target) {
        val s = window.state
        if (files == null || s.busy || s.opening) {
            return
        }
        window.state = s.copy(question = null)
        val name = work.name
        if (name == null) {
            askName(then)
        } else if (!work.isUnsaved(s.tracks)) {
            window.closeAndGoOn(then)
        } else {
            write(name, isNew = false, then)
        }
    }

    /** A take came: what was to follow a save does not. */
    fun dropNext() {
        after = null
    }

    /**
     * True, and said, if [program] has a sound that could not be opened with its project: it is not to be opened by
     * the player or an export either. Nor is one whose autotune is on and whose notes could not be found: it would be
     * heard without its correction.
     */
    fun refused(program: Program): Boolean {
        val s = window.state
        val unsearched = s.tracks.filter { it.autotune?.on == true && s.pitchMaps.of(it) == null }
            .mapTo(mutableSetOf()) { it.recording.file }
        val part = program.parts.find { it.file in unopened || it.file in unsearched } ?: return false
        log("tracks: a sound cannot be read")
        window.state = window.state.copy(problem = TracksProblem.SoundGone(part.name), savedAs = null)
        return true
    }

    /** The window closes: gives the projects to [tidy] once the safety copy has followed. */
    fun reset(): Set<String> {
        val touched = work.touched.toSet()
        work = ProjectWork(files?.folder)
        unopened = emptySet()
        after = null
        resumed = false
        damaged = false
        return touched
    }

    /** audio-control thread. */
    fun tidy(touched: Set<String>) {
        val files = files ?: return
        files.tidy(touched)?.let { list -> postToMain { files.onList(list) } }
    }

    private fun ready(): TracksState? = window.state.takeIf { it.ready }

    /** Opens the dialog of the name, with what is taken now. */
    private fun askName(then: Target?) {
        val files = files ?: return
        window.pause()
        val s = window.cleared(window.state).copy(busy = true)
        window.state = s
        val recordings = work.sounds + s.tracks.map { it.recording }
        val mine = window.number
        scope.launch(engineDispatcher) {
            val facts = files.nameFacts(recordings)
            postToMain {
                if (mine == window.number) {
                    named(facts, files.neededNames(), then)
                }
            }
        }
    }

    private fun named(facts: NameFacts, needed: List<String>, then: Target?) {
        val s = window.state.copy(busy = false)
        // A take or a question came meanwhile: the window stays as it is.
        window.state = if (s.blocked || s.question != null) {
            s
        } else {
            val taken = (facts.taken + needed).distinctBy { it.lowercase(Locale.ROOT) }
            val proposed = work.proposedName(s.tracks, taken)
            s.copy(naming = Naming(proposed, facts.soundCount, facts.bytes, then, taken))
        }
    }

    /** The sound of *Save this sound*: that of [track], as [recording]. */
    private class Worked(val track: Track, val recording: Recording, val replace: Boolean, val selection: FrameRange?)

    /** Saves the window into [name], a new project if [isNew], then does [then] if that succeeds. */
    private fun write(name: String, isNew: Boolean, then: Target?, worked: Worked? = null) {
        val files = files ?: return
        window.pause()
        // The copy has what is saved before the save begins: the app can end during it.
        protect()
        files.flush()
        // Set on the audio-control thread, read once the save has answered.
        var gone = false
        // By how many dB the level of the track goes up. Set there too, and read by the document after the sounds.
        var raised = 0
        val written = worked?.let { sound ->
            val program = alone(sound.track)
            val closed = sound.track.recording.file in unopened
            val bytes = writtenBytes(sound.track)
            ProjectSound(
                sound.recording,
                Make.Write(bytes) { target ->
                    val (made, up) = if (closed) Made.SoundGone to 0 else made(program, target, sound.track.levelDb)
                    gone = made == Made.SoundGone
                    raised = up
                    made
                },
            )
        }
        val tracks = window.state.tracks
        val kept = worked?.let { NoteRules.kept(it.track.autotune, window.state.pitchMaps.of(it.track)) }
        val request = work.request(name, isNew, tracks, written, worked?.track?.id, worked?.replace == true, kept) {
            raised
        }
        val step = worked?.let {
            Step(
                tracks, it.track.id, it.selection, sounds = work.sounds, byHand = window.state.byHand,
                sectionsByHand = window.state.sectionsByHand,
            )
        }
        after = then
        window.state = window.cleared(window.state).copy(saving = true, naming = null, question = null)
        val mine = window.number
        scope.launch(engineDispatcher) {
            val result = files.save(request) { percent ->
                postToMain {
                    if (mine == window.number && window.state.saving) {
                        window.state = window.state.copy(savingPercent = percent)
                    }
                }
            }
            // A sound that was turned down is lower than the shape in memory: its own is read.
            val lowered = written?.takeIf { raised > 0 }?.let { sound ->
                (result.outcome as? SaveOutcome.Saved)?.let { saved ->
                    engine.read(saved.sounds[request.sounds.indexOf(sound)].file, emptyList())?.peaks
                }
            }
            // The message names the sound that the user knows, not the copy that was to be.
            val outcome = worked?.takeIf { gone }?.let { SaveOutcome.SoundGone(it.track.recording.name) }
                ?: result.outcome
            postToMain {
                result.projects?.let(files.onList)
                if (mine == window.number) {
                    saved(request, outcome, step, raised, lowered)
                }
            }
        }
    }

    /** The sound of [track] alone, with its edits, at 0 dB, from frame 0, at its own rate. */
    private fun alone(track: Track): Program {
        val part = MixPart(
            track.recording.file, track.sampleRate, track.recordedFrames, track.edits, startFrame = 0, levelDb = 0,
            name = track.recording.name,
            tuning = NoteRules.tuning(track.autotune, window.state.pitchMaps.of(track)),
            tempo = track.tempo, nodes = track.speedMap.nodes.asList(),
        )
        return Program(listOf(part), track.sampleRate, 0, Long.MAX_VALUE)
    }

    /**
     * audio-control thread. A sound that passes the maximum is written again, turned down by the whole number of dB
     * above it, if the level of its track, now [levelDb], can go up by as much to sound the same. Also gives by how
     * many dB.
     */
    private fun made(program: Program, target: File, levelDb: Int): Pair<Made, Int> {
        val first = writeProgram(engine, program, target, durable = true)
        val down = (first as? Written.Done)?.turnedDownDb ?: 0
        if (down == 0 || levelDb + down > HIGHEST_LEVEL_DB) {
            return made(first) to 0
        }
        val lower = program.copy(parts = program.parts.map { it.copy(levelDb = -down) })
        return made(writeProgram(engine, lower, target, durable = true)) to down
    }

    /** A sound that is turned down would not be the same sound. */
    private fun made(written: Written): Made =
        when (written) {
            is Written.Done -> if (written.turnedDownDb > 0) Made.TooLoud else Made.Done
            is Written.Gone -> Made.SoundGone
            Written.NotWritten, Written.Abandoned -> Made.NotWritten
        }

    private fun saved(
        request: SaveRequest,
        outcome: SaveOutcome,
        step: Step?,
        raisedByDb: Int,
        lowered: FloatArray?,
    ) {
        val then = after
        after = null
        val s = window.state.copy(saving = false, savingPercent = null)
        if (outcome !is SaveOutcome.Saved) {
            val problem = when (outcome) {
                is SaveOutcome.SoundGone -> TracksProblem.SoundGone(outcome.name)
                SaveOutcome.TooLoud -> TracksProblem.TooLoud
                else -> TracksProblem.NotSaved
            }
            window.state = s.copy(problem = problem)
            return
        }
        val moved = work.afterSave(request, outcome, history, step)
        resumed = false
        damaged = false
        unopened = unopened + unopened.mapNotNull { moved.files[it]?.file }
        val next = s.copy(
            tracks = moved.tracks,
            project = work.name,
            projectSounds = work.sounds,
            soundsFrom = work.soundsFrom,
            undoable = !history.isEmpty,
            savedAs = work.name,
            raisedByDb = raisedByDb,
            // The sections of a sound that was written are numbered anew (ADR 0023).
            sectionsByHand = s.sectionsByHand.filter { it.track != step?.trackId }.toSet(),
            problem = outcome.missing.takeIf { it.isNotEmpty() }
                ?.let { TracksProblem.SoundGone(it.joinToString(", ")) },
        )
        // The notes found follow the copies, without a new search. A sound that was written has other notes.
        val followed = moved.files.mapNotNull { (from, to) -> s.pitchMaps[from]?.let { to.file to it } }
        val rewritten = step?.let { made -> moved.tracks.first { it.id == made.trackId }.recording.file }
        val maps = s.pitchMaps + followed
        val built = step?.let { builtIn(next, it) } ?: next
        val written = if (step != null && raisedByDb > 0) turnedDown(built, step.trackId, raisedByDb, lowered) else built
        window.saved(
            written.copy(pitchMaps = rewritten?.let { maps - it } ?: maps), moved.files, rewritten = step?.trackId,
        )
        protect()
        if (then != null) {
            window.closeAndGoOn(then)
            // The window that would have said it is gone: a missing sound is still to be said, until the next action.
            if (next.problem != null) {
                window.state = window.state.copy(savedAs = next.savedAs, problem = next.problem)
            }
        }
    }

    /**
     * [next] with the shape of the track [id], whose sound was written [db] lower: that [read] of the file, or if it
     * could not be read, the one in memory made as much lower.
     */
    private fun turnedDown(next: TracksState, id: Int, db: Int, read: FloatArray?): TracksState {
        val factor = 10f.pow(-db / 20f)
        val peaks = read ?: next.shapes[id]?.let { former -> FloatArray(former.size) { former[it] * factor } }
            ?: return next
        return next.copy(shapes = next.shapes + (id to peaks))
    }

    /**
     * [next] after *Save this sound*, whose [step] has the tracks of before. A tempo and an evening are now in the
     * sound: its shape and its selection are those of the frames of the written file. These are whole: the time line
     * may be up to half a frame shorter or longer, and the view follows it.
     */
    private fun builtIn(next: TracksState, step: Step): TracksState {
        val former = step.tracks.first { it.id == step.trackId }
        val map = former.speedMap
        if (former.tempo == SAME_TEMPO && map.nodes.isEmpty()) {
            return next
        }
        val track = next.tracks.first { it.id == step.trackId }
        // Where a frame of the former sound is in the written one.
        fun written(frame: Long) = TimeLine.frames(map.heard(frame), former.sampleRate)
        val peaks = next.shapes[track.id] ?: return next
        val whole = Placing.whole(next.tracks)
        val view = if (next.view == FrameRange(0, Placing.whole(step.tracks))) {
            FrameRange(0, whole)
        } else {
            Viewport.moveTo(next.view, next.view.first, whole)
        }
        val selection = next.selection?.takeIf { next.currentId == track.id }?.let {
            Selections.dragged(written(it.first), written(it.end), track.numFrames, track.minFrames)
        }
        val shape = stretched(peaks, track.numFrames, SAME_TEMPO) {
            map.frame(TimeLine.ticks(it, former.sampleRate))
        }
        return next.copy(
            shapes = next.shapes + (track.id to shape),
            selection = selection ?: next.selection,
            view = view,
        )
    }

    private fun opened(name: String, opened: ProjectOpening) {
        when (opened) {
            is ProjectOpening.Ready -> show(opened)
            ProjectOpening.Newer -> notOpened { it.copy(problem = TracksProblem.ProjectNewer(name)) }
            is ProjectOpening.Failed -> notOpened { it.copy(cannotOpen = opened.names.ifEmpty { listOf(name) }) }
            ProjectOpening.Damaged -> {
                log("tracks: a project is damaged")
                // Asked with no window: what there is has nothing to lose.
                if (window.state.tracks.isNotEmpty()) {
                    window.close()
                }
                val s = window.state.copy(opening = false)
                window.state = s.copy(question = Question.Damaged(name).takeUnless { s.blocked })
            }
        }
    }

    private fun notOpened(said: (TracksState) -> TracksState) {
        log("tracks: a project cannot be opened")
        window.state = said(window.state.copy(opening = false))
    }

    private fun show(opened: ProjectOpening.Ready) {
        val next = TracksState(
            tracks = opened.tracks,
            currentId = opened.tracks.first().id,
            shapes = opened.shapes,
            view = FrameRange(0, Placing.whole(opened.tracks)),
            blocked = window.state.blocked,
            byHand = opened.tracks
                .filter { track -> track.tempo != SAME_TEMPO || track.sections.any { it.tempo != SAME_TEMPO } }
                .map { it.id }.toSet(),
            cannotOpen = opened.cannotOpen,
            hasProjects = true,
            // What a save before this opening said.
            savedAs = window.state.savedAs,
            problem = window.state.problem,
        )
        // Closes the window that there was, and with it its work: what follows is the new one's.
        window.show(next, opened.unopened)
        if (opened.name != null || opened.sounds.isNotEmpty()) {
            work.opened(opened.name, opened.sounds, opened.saved)
        }
        unopened = opened.unopened
        damaged = opened.name == null && opened.waiting == null
        opened.waiting?.let {
            work.resumed(it, opened.waitingSounds)
            resumed = true
            files?.continued()
        }
        window.state = window.state.copy(
            project = work.name,
            projectSounds = work.sounds,
            soundsFrom = work.soundsFrom,
        )
        protect()
        // Before they can be heard with their correction.
        window.searchNotes()
    }
}

/** The bytes of the file that *Save this sound* writes of [track]. */
internal fun writtenBytes(track: Track): Long =
    WAV_HEADER_BYTES + track.heardFrames * BYTES_PER_FRAME

/**
 * The frames of the sound of this track as it is heard, at its tempos and evened: those that are written of it. With
 * nodes, the last one says where the sound ends.
 */
internal val Track.heardFrames: Long
    get() = speedMap.nodes.let { if (it.isEmpty()) TimeLine.heard(numFrames, tempo) else it.last() }

/**
 * The shape of a sound of [numFrames] frames, written at [tempo] from the sound of [peaks]: each group of 64 frames is
 * at least the loudest of the peaks its frames come from. Of a sound whose speed varies, [unevened] gives the frame of
 * that sound that is at a frame at one speed. The next reading of the file gives the exact shape.
 */
internal fun stretched(
    peaks: FloatArray,
    numFrames: Long,
    tempo: Int,
    unevened: (Long) -> Long = { it },
): FloatArray {
    val last = peaks.size - 1L
    return FloatArray(((numFrames + 63) / 64).toInt()) { group ->
        val from = unevened(TimeLine.recorded(group * 64L, tempo)) / 64
        val to = unevened(TimeLine.recorded(minOf(group * 64L + 63, numFrames - 1), tempo)) / 64
        var loudest = 0f
        for (source in minOf(from, last)..minOf(to, last)) {
            loudest = maxOf(loudest, peaks[source.toInt()])
        }
        loudest
    }
}

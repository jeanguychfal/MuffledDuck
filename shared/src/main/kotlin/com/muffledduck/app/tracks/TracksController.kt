package com.muffledduck.app.tracks

import com.muffledduck.app.edit.EditKind
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.edit.Viewport
import com.muffledduck.app.projects.FileNames
import com.muffledduck.app.projects.SaveOutcome
import com.muffledduck.app.projects.SaveRequest
import com.muffledduck.app.record.PlaybackController
import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.RecordingNames
import com.muffledduck.app.record.RecordingStore
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private const val LARGEST_SCALE = 20f
private const val LOWEST_DB = -30
private const val HIGHEST_DB = 12

/**
 * The window of the tracks: up to [MAX_TRACKS] recordings, their edits, places and levels, one Undo, playback and
 * export (ADR 0012, "What happens"). Created by RecordController, once for the app. The recordings are never changed,
 * and nothing is written until an export.
 *
 * Called on the main thread. The sounds and the files are handled on [engineDispatcher] (the audio-control thread,
 * the same instance as [playback], so that its order replaces locks) and the outcome is posted back with [postToMain].
 * [scope] is a main-thread scope. Outcomes for a window closed meanwhile are recognized by a number and ignored.
 * With [projects], the window can be saved as a project and a project opened (ADR 0015): the safety copy follows each
 * change, and closing asks when something would be lost. While it saves, nothing else is accepted.
 * A take blocks the window ([setBlocked]): it keeps everything. [previewFile] holds what is heard; null: only a
 * recording itself can be played. [log] takes one line for each failure and export, never with a name or a path.
 * [names] gives the names of the recordings, [cancelImport] stops the import of the picker, and [onSaved] gets the
 * list with the exported recording.
 */
class TracksController(
    private val engine: TrackEngine,
    private val store: RecordingStore,
    previewFile: File?,
    playback: PlaybackController,
    private val scope: CoroutineScope,
    private val engineDispatcher: CoroutineDispatcher,
    private val postToMain: (() -> Unit) -> Unit,
    private val log: (String) -> Unit,
    private val names: () -> List<String>,
    private val cancelImport: () -> Unit,
    private val onSaved: (List<Recording>) -> Unit,
    /** The files of the projects; null: there are none. */
    private val projects: ProjectFiles? = null,
) {
    /** What was read of a recording; no shape: it cannot be read. */
    private class Reading(val recording: Recording, val shape: SoundShape?)

    private val _state = MutableStateFlow(TracksState(hasProjects = projects != null))
    val state: StateFlow<TracksState> = _state.asStateFlow()

    private val _cursor = MutableStateFlow(0L)

    /** In ticks. Apart from [state]: it changes 30 times a second, and only the line and the time follow it. */
    val cursor: StateFlow<Long> = _cursor.asStateFlow()

    private val _used = MutableStateFlow<Set<File>>(emptySet())

    /** The files of the tracks, of every step of the history, those ticked in the picker and those being read. */
    val used: StateFlow<Set<File>> = _used.asStateFlow()

    private val history = TrackHistory()

    /** The edits from which the shape of each track was computed. */
    private val shapeEdits = mutableMapOf<Int, List<Edit>>()

    /** The files being read: kept from the tap, not from the end of the work. */
    private var reading: List<File> = emptyList()

    /** The tracks as they were at the last export. */
    private var exported: List<Track>? = null

    private var lastId = 0

    /** Counts the closes. Read on the audio-control thread, to stop reading a project that is not wanted any more. */
    @Volatile private var number = 0

    /** The project of the window; a new one for each window. */
    private var work = ProjectWork(projects?.folder)

    /** The sounds of the project that could not be opened: they are never opened. */
    private var unopened: Set<File> = emptySet()

    /** What a question asked to do once the save that runs has succeeded. */
    private var after: Target? = null

    private val player = TrackPlayer(
        engine, previewFile, playback, scope, engineDispatcher, postToMain, log,
        object : TrackPlayer.Listener {
            override fun onPosition(ticks: Long) = follow(ticks)

            override fun onEnded() {
                val s = _state.value
                programOf(s)?.let { _cursor.value = it.startTicks() }
                _state.value = s.copy(playing = false)
            }

            override fun onStopped(problem: TracksProblem?) {
                _state.value = _state.value.copy(playing = false, problem = problem ?: _state.value.problem)
            }

            override fun onTurnedDown(db: Int) {
                // Beside "Exported as", the figure stays that of the exported file.
                if (_state.value.exportedAs == null) {
                    _state.value = _state.value.copy(turnedDownDb = db)
                }
            }
        },
    )

    /**
     * Opens [recording]: as the only track with none open, or in place of one with nothing to lose. A recording that
     * is a track becomes the current one. Otherwise it asks. The picker closes.
     */
    fun open(recording: Recording) {
        val s = _state.value
        if (s.blocked || s.exporting || s.saving || s.busy || s.opening) {
            return
        }
        closePicker()
        val open = _state.value
        val there = open.current?.takeIf { it.recording.file == recording.file }
            ?: open.tracks.find { it.recording.file == recording.file }
        when {
            there != null -> {
                _state.value = open.copy(question = null, naming = null)
                chooseTrack(there)
            }
            // A project is never replaced without a question.
            open.tracks.isEmpty() || (work.name == null && nothingToLose()) -> readFirst(recording)
            else -> {
                pause()
                _state.value = _state.value.copy(
                    question = Question.OpenAnother(recording, canAdd = open.tracks.size < MAX_TRACKS),
                    naming = null,
                )
            }
        }
    }

    /** Closes the window, at once if nothing would be lost; otherwise it asks. */
    fun leave() {
        val s = _state.value
        if (s.blocked || s.exporting || s.saving || s.question != null || s.naming != null ||
            (s.tracks.isEmpty() && !s.opening)
        ) {
            return
        }
        if (s.tracks.isEmpty() || (!s.busy && nothingToLose())) {
            close()
        } else {
            _state.value = s.copy(question = Question.Leave(work.name, Target.Close))
        }
    }

    fun answer(answer: Answer) {
        val s = _state.value
        val question = s.question ?: return
        val other = (question as? Question.OpenAnother)?.recording
        val leave = question as? Question.Leave
        when (answer) {
            Answer.Cancel -> _state.value = s.copy(question = null)
            Answer.Close -> {
                if (leave != null) {
                    closeAndGoOn(leave.then)
                } else if (projects != null && !nothingToLose()) {
                    // "Close them" then asks what becomes of what would be lost.
                    other?.let {
                        _state.value = s.copy(question = Question.Leave(work.name, Target.Sound(it)))
                    }
                } else {
                    close()
                    other?.let { open(it) }
                }
            }
            Answer.DontSave -> leave?.let { closeAndGoOn(it.then) }
            Answer.Save -> leave?.let { saveThen(it.then) }
            Answer.Add -> {
                if ((question as? Question.OpenAnother)?.canAdd == true && !s.busy) {
                    _state.value = s.copy(question = null)
                    addTracks(listOf(question.recording))
                }
            }
        }
    }

    /** Opens the project [name], in place of a window with nothing to lose; otherwise it asks first. */
    fun openProject(name: String) {
        val s = _state.value
        if (projects == null || s.blocked || s.exporting || s.saving || s.busy || s.opening) {
            return
        }
        closePicker()
        val open = _state.value
        if (open.tracks.isNotEmpty() && !nothingToLose()) {
            pause()
            _state.value = _state.value.copy(
                question = Question.Leave(work.name, Target.Project(name)),
                naming = null,
            )
            return
        }
        pause()
        _state.value = cleared(_state.value).copy(opening = true, question = null, naming = null)
        val mine = ++number
        scope.launch(engineDispatcher) {
            val opened = projects.open(name, engine) { mine == number } ?: return@launch
            // A project that does not open may have left the list.
            val list = if (opened is ProjectOpening.Ready) null else projects.list()
            postToMain {
                list?.let(projects.onList)
                if (mine == number) {
                    projectOpened(name, opened)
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

    /** Asks the name of a new project, which gets copies of its own. */
    fun saveAs() {
        if (ready()?.canSaveAs == true) {
            askName(then = null)
        }
    }

    /** The answer of the dialog of the name. A name that cannot be used leaves it open. */
    fun saveNamed(name: String) {
        val s = _state.value
        val naming = s.naming ?: return
        if (s.blocked || s.saving || s.busy || s.opening || FileNames.problem(name, naming.taken) != null) {
            return
        }
        write(RecordingNames.clean(name), isNew = true, naming.then)
    }

    fun cancelNaming() {
        _state.value = _state.value.copy(naming = null)
    }

    fun openPicker() {
        if (ready()?.canAdd != true) {
            return
        }
        pause()
        _state.value = _state.value.copy(picked = emptyList())
    }

    /** Ticks or unticks a recording of the picker. No more can be ticked than there is room for. */
    fun toggle(recording: Recording) {
        val s = ready() ?: return
        val picked = s.picked ?: return
        pause()
        val changed = if (picked.any { it.file == recording.file }) {
            picked.filterNot { it.file == recording.file }
        } else if (s.tracks.size + picked.size < MAX_TRACKS) {
            picked + recording
        } else {
            picked
        }
        _state.value = _state.value.copy(picked = changed)
        updateUsed()
    }

    fun addPicked() {
        val s = ready() ?: return
        val picked = s.picked?.takeIf { it.isNotEmpty() } ?: return
        pause()
        _state.value = _state.value.copy(picked = null)
        addTracks(picked)
    }

    /** Also stops an import in progress. At any time, a take included: Cancel and the back key are never dead. */
    fun closePicker() {
        if (_state.value.picked == null) {
            return
        }
        pause()
        cancelImport()
        _state.value = _state.value.copy(picked = null)
        updateUsed()
    }

    /** A recording was imported: ticked in the picker, opened with nothing open, and otherwise only in the list. */
    fun imported(recording: Recording) {
        val s = _state.value
        val picked = s.picked
        if (picked != null) {
            val ticked = picked.any { it.file == recording.file }
            if (!ticked && s.tracks.size + picked.size < MAX_TRACKS) {
                _state.value = s.copy(picked = picked + recording)
                updateUsed()
            }
        } else if (s.tracks.isEmpty()) {
            open(recording)
        }
    }

    fun choose(id: Int) {
        val track = ready()?.tracks?.find { it.id == id } ?: return
        chooseTrack(track)
    }

    /** The last track: as [leave]. */
    fun remove(id: Int) {
        val s = ready() ?: return
        val index = s.tracks.indexOfFirst { it.id == id }
        if (index < 0) {
            return
        }
        if (s.tracks.size == 1) {
            leave()
            return
        }
        pause()
        val before = _state.value
        val tracks = before.tracks.filterNot { it.id == id }
        val removed = before.currentId == id
        shapeEdits.remove(id)
        publish(
            step(before, tracks, id).copy(
                currentId = if (removed) tracks[maxOf(0, index - 1)].id else before.currentId,
                selection = before.selection.takeUnless { removed },
                shapes = before.shapes - id,
            ),
        )
    }

    fun moveTo(id: Int, start: Long) {
        alter(id) { it.copy(start = Placing.placed(it, start)) }
    }

    /** The current track starts at the cursor. */
    fun startHere() {
        val id = _state.value.currentId ?: return
        moveTo(id, _cursor.value)
    }

    /** [goesOn]: the button is still held, and this joins the step of its first press. */
    fun nudge(id: Int, by: Long, goesOn: Boolean) {
        alter(id, goesOn, held = true) { it.copy(start = Placing.placed(it, it.start + by)) }
    }

    fun setLevel(id: Int, db: Int) {
        alter(id) { it.copy(levelDb = db.coerceIn(LOWEST_DB, HIGHEST_DB)) }
    }

    fun setMuted(id: Int, muted: Boolean) {
        alter(id) { it.copy(muted = muted) }
    }

    /** [range], in frames of the current track, is already within the rules of Selections. */
    fun select(range: FrameRange) {
        val s = ready() ?: return
        val track = s.current ?: return
        if (range.first < 0 || range.end > track.numFrames || range.end - range.first < track.minFrames) {
            return
        }
        pause()
        _state.value = cleared(_state.value).copy(selection = range)
        _cursor.value = timeOf(track, range.first)
    }

    fun removeSelection() {
        if (ready()?.selection == null) {
            return
        }
        pause()
        _state.value = cleared(_state.value).copy(selection = null)
    }

    /** Moves the cursor; outside the selection, it also removes it. Playback goes on from there. */
    fun tap(ticks: Long) {
        val s = ready() ?: return
        val at = ticks.coerceIn(0, s.whole)
        _cursor.value = at
        val track = s.current
        val selection = s.selection
        val removed = track != null && selection != null &&
            (at < timeOf(track, selection.first) || at >= timeOf(track, selection.end))
        if (removed) {
            _state.value = cleared(s).copy(selection = null)
        }
        if (!s.playing) {
            return
        }
        val program = programOf(_state.value)
        if (program == null || refused(program)) {
            pause()
        } else if (removed) {
            player.play(program, at)
        } else {
            player.seekTo(at)
        }
    }

    fun show(view: FrameRange) {
        val s = ready() ?: return
        val whole = s.whole
        val length = (view.end - view.first).coerceIn(minOf(TICKS_PER_SECOND.toLong(), whole), whole)
        _state.value = s.copy(view = Viewport.moveTo(FrameRange(0, length), view.first, whole))
    }

    /** An edit of the selection of the current track. */
    fun apply(kind: EditKind) {
        val s = ready() ?: return
        val track = s.current ?: return
        val selection = s.selection ?: return
        val allowed = when (kind) {
            EditKind.Trim -> s.canTrim
            EditKind.Cut -> s.canCut
            EditKind.FadeIn, EditKind.FadeOut -> s.canFade
        }
        if (!allowed) {
            return
        }
        pause()
        _state.value = _state.value.copy(busy = true)
        val edit = Edit(kind, selection)
        val mine = number
        val closed = unopened
        scope.launch(engineDispatcher) {
            val shape = readSound(track.recording.file, track.edits + edit, closed)?.takeIf { fits(it, track) }
            // Why it failed: the sound is gone if it cannot be read as it was either.
            val gone = shape == null &&
                readSound(track.recording.file, track.edits, closed)?.takeIf { fits(it, track) } == null
            postToMain {
                if (mine == number) {
                    if (shape == null) {
                        failedEdit(track, gone)
                    } else {
                        edited(track, edit, shape)
                    }
                }
            }
        }
    }

    /** Takes back the last step, and makes its track current and visible. */
    fun undo() {
        val s = ready() ?: return
        if (!s.canUndo) {
            return
        }
        pause()
        val step = history.pop() ?: return
        // The shapes that are not there, or are of other edits.
        // A sound that did not open is flat already: only a step that changes its sound, or brings it back, reads it.
        val missing = step.tracks.filter { track ->
            shapeEdits[track.id] != track.edits &&
                (track.recording.file !in unopened || s.tracks.none { it.id == track.id && it.edits == track.edits })
        }
        if (missing.isEmpty()) {
            undone(step, emptyMap())
            return
        }
        reading = missing.map { it.recording.file }
        _state.value = _state.value.copy(busy = true)
        updateUsed()
        val mine = number
        val closed = unopened
        scope.launch(engineDispatcher) {
            val shapes = missing.associate { track ->
                track.id to readSound(track.recording.file, track.edits, closed)?.takeIf { fits(it, track) }
            }
            postToMain {
                if (mine == number) {
                    reading = emptyList()
                    undone(step, shapes)
                }
            }
        }
    }

    fun setOnly(only: Boolean) {
        val s = ready() ?: return
        _state.value = s.copy(only = only)
        playChanged()
    }

    /** From the cursor, or from the start of what is heard if the cursor is outside of it or at its end. */
    fun play() {
        val s = ready() ?: return
        if (s.playing) {
            return
        }
        val program = programOf(s) ?: return
        if (refused(program)) {
            return
        }
        if (_cursor.value < program.startTicks() || _cursor.value >= program.endTicks()) {
            _cursor.value = program.startTicks()
        }
        _state.value = s.copy(
            playing = true, problem = null,
            view = Viewport.showing(s.view, _cursor.value, s.whole),
        )
        player.play(program, _cursor.value)
    }

    /** Also gives up a preparation and a restart. */
    fun pause() {
        if (!_state.value.playing) {
            return
        }
        player.pause()
        _state.value = _state.value.copy(playing = false)
    }

    /** The name an export is offered, free now. */
    fun proposedName(only: Boolean): String {
        val s = _state.value
        val alone = s.current?.takeIf { only || s.tracks.size == 1 }
        return RecordingNames.forExport(alone?.recording?.name, names())
    }

    /** Writes a new recording of everything, or with [only] of the current track. The window stays. */
    fun export(name: String, only: Boolean) {
        val s = ready() ?: return
        val track = s.current ?: return
        if (!s.canExport || RecordingNames.problem(name, names()) != null) {
            return
        }
        val program = programOf(s.tracks, track, only, selection = null) ?: return
        pause()
        if (refused(program)) {
            return
        }
        _state.value = cleared(_state.value).copy(exporting = true)
        val tracks = s.tracks
        val clean = RecordingNames.clean(name)
        scope.launch(engineDispatcher) { writeRecording(clean, program, tracks) }
    }

    /** While blocked, playback is paused and the question is closed. Set by RecordController. */
    internal fun setBlocked(value: Boolean) {
        if (value) {
            pause()
        }
        val s = _state.value
        if (value) {
            after = null
        }
        _state.value = s.copy(
            blocked = value,
            question = s.question.takeUnless { value },
            naming = s.naming.takeUnless { value },
        )
    }

    /** audio-control thread. */
    internal fun deletePreview() {
        player.deletePreview()
    }

    private fun ready(): TracksState? = _state.value.takeIf { it.ready }

    private fun nothingToLose(): Boolean {
        val tracks = _state.value.tracks
        return if (work.name != null) {
            !work.isUnsaved(tracks)
        } else {
            tracks.size == 1 && (history.isEmpty || tracks == exported)
        }
    }

    /** Says what is not saved, and lets the safety copy follow it. After each change of what Save would write. */
    private fun protect() {
        val files = projects ?: return
        val tracks = _state.value.tracks
        if (tracks.isEmpty()) {
            files.follow(null)
            return
        }
        _state.value = _state.value.copy(unsaved = work.isUnsaved(tracks))
        files.follow(if (nothingToLose()) null else work.unsavedDocument(tracks))
    }

    private fun closeAndGoOn(then: Target) {
        close()
        goOn(then)
    }

    /** What was asked before the window had to be closed. */
    private fun goOn(then: Target) {
        when (then) {
            Target.Close -> Unit
            is Target.Sound -> open(then.recording)
            is Target.Project -> openProject(then.name)
        }
    }

    /** [Answer.Save]: saves, and only if that succeeds does [then]. */
    private fun saveThen(then: Target) {
        val s = _state.value
        if (projects == null || s.busy || s.opening) {
            return
        }
        _state.value = s.copy(question = null)
        val name = work.name
        if (name == null) {
            askName(then)
        } else if (!work.isUnsaved(s.tracks)) {
            closeAndGoOn(then)
        } else {
            write(name, isNew = false, then)
        }
    }

    /** Opens the dialog of the name, with what is taken now. */
    private fun askName(then: Target?) {
        val files = projects ?: return
        pause()
        val s = cleared(_state.value).copy(busy = true)
        _state.value = s
        val recordings = work.sounds + s.tracks.map { it.recording }
        val mine = number
        scope.launch(engineDispatcher) {
            val facts = files.nameFacts(recordings)
            postToMain {
                if (mine == number) {
                    named(facts, then)
                }
            }
        }
    }

    private fun named(facts: NameFacts, then: Target?) {
        val s = _state.value.copy(busy = false)
        // A take or a question came meanwhile: the window stays as it is.
        _state.value = if (s.blocked || s.question != null) {
            s
        } else {
            val taken = (facts.taken + files().neededNames()).distinctBy { it.lowercase(Locale.ROOT) }
            val proposed = work.proposedName(s.tracks, taken)
            s.copy(naming = Naming(proposed, facts.soundCount, facts.bytes, then, taken))
        }
    }

    /** Saves the window into [name], a new project if [isNew], then does [then] if that succeeds. */
    private fun write(name: String, isNew: Boolean, then: Target?) {
        val files = projects ?: return
        pause()
        // The copy has what is saved before the save begins: the app can end during it.
        protect()
        files.flush()
        val request = work.request(name, isNew, _state.value.tracks)
        after = then
        _state.value = cleared(_state.value).copy(saving = true, naming = null, question = null)
        val mine = number
        scope.launch(engineDispatcher) {
            val result = files.save(request) { percent ->
                postToMain {
                    if (mine == number && _state.value.saving) {
                        _state.value = _state.value.copy(savingPercent = percent)
                    }
                }
            }
            postToMain {
                result.projects?.let(files.onList)
                if (mine == number) {
                    saved(request, result.outcome)
                }
            }
        }
    }

    private fun saved(request: SaveRequest, outcome: SaveOutcome) {
        val then = after
        after = null
        val s = _state.value.copy(saving = false, savingPercent = null)
        if (outcome !is SaveOutcome.Saved) {
            val problem = when (outcome) {
                is SaveOutcome.SoundGone -> TracksProblem.SoundGone(outcome.name)
                SaveOutcome.TooLoud -> TracksProblem.TooLoud
                else -> TracksProblem.NotSaved
            }
            _state.value = s.copy(problem = problem)
            return
        }
        val moved = work.afterSave(request, outcome, history)
        player.moved(moved.files)
        unopened = unopened + unopened.mapNotNull { moved.files[it]?.file }
        _state.value = s.copy(
            tracks = moved.tracks,
            project = work.name,
            projectSounds = work.sounds,
            savedAs = work.name,
            problem = outcome.missing.takeIf { it.isNotEmpty() }
                ?.let { TracksProblem.SoundGone(it.joinToString(", ")) },
        )
        updateUsed()
        protect()
        then?.let { closeAndGoOn(it) }
    }

    private fun projectOpened(name: String, opened: ProjectOpening) {
        if (opened !is ProjectOpening.Ready) {
            log("tracks: a project cannot be opened")
            val s = _state.value.copy(opening = false)
            _state.value = if (opened == ProjectOpening.Newer) {
                s.copy(problem = TracksProblem.ProjectNewer(name))
            } else {
                s.copy(cannotOpen = listOf(name))
            }
            return
        }
        val blocked = _state.value.blocked
        if (_state.value.tracks.isNotEmpty()) {
            close()
        }
        work.opened(name, opened.sounds, opened.document)
        unopened = opened.unopened
        lastId = opened.tracks.size
        opened.tracks.filterNot { it.recording.file in unopened }.forEach { shapeEdits[it.id] = it.edits }
        _cursor.value = 0
        _state.value = TracksState(
            tracks = opened.tracks,
            currentId = opened.tracks.first().id,
            shapes = opened.shapes,
            view = FrameRange(0, Placing.whole(opened.tracks)),
            blocked = blocked,
            cannotOpen = opened.cannotOpen,
            hasProjects = true,
            project = name,
            projectSounds = opened.sounds,
        )
        updateUsed()
        protect()
    }

    /**
     * True, and said, if [program] has a sound that could not be opened with its project: it is not to be opened by
     * the player or an export either.
     */
    private fun refused(program: Program): Boolean {
        val part = program.parts.find { it.file in unopened } ?: return false
        log("tracks: a sound cannot be read")
        _state.value = _state.value.copy(problem = TracksProblem.SoundGone(part.name))
        return true
    }

    /** As [TrackEngine.read], on the audio-control thread; null for a file that is never opened, [closed]. */
    private fun readSound(file: File, edits: List<Edit>, closed: Set<File>): SoundShape? =
        if (file in closed) null else engine.read(file, edits)

    private fun files(): ProjectFiles = checkNotNull(projects)

    private fun programOf(s: TracksState): Program? =
        s.current?.let { programOf(s.tracks, it, s.only, s.selection) }

    /** The time of a frame of the edited sound of [track]. */
    private fun timeOf(track: Track, frame: Long): Long = track.start + TimeLine.ticks(frame, track.sampleRate)

    /** What a step, a selection or an export says is over. */
    private fun cleared(s: TracksState): TracksState =
        s.copy(exportedAs = null, savedAs = null, turnedDownDb = 0, problem = null, cannotOpen = emptyList())

    /** Keeps the tracks of [s] for Undo, and gives [s] with [tracks]. */
    private fun step(
        s: TracksState,
        tracks: List<Track>,
        trackId: Int,
        goesOn: Boolean = false,
        held: Boolean = false,
    ): TracksState {
        val selection = s.selection.takeIf { trackId == s.currentId }
        history.push(Step(s.tracks, trackId, selection, held, sounds = work.sounds), goesOn)
        return cleared(s).copy(tracks = tracks, undoable = true)
    }

    /** [next] is what is shown and heard from now on. */
    private fun publish(next: TracksState) {
        val whole = next.whole
        _state.value = next.copy(view = Viewport.moveTo(next.view, next.view.first, whole))
        _cursor.value = _cursor.value.coerceIn(0, whole)
        updateUsed()
        protect()
        playChanged()
    }

    /** While playing: what changed is heard after a short silence; nothing left to hear pauses. */
    private fun playChanged() {
        val s = _state.value
        if (!s.playing) {
            return
        }
        val program = programOf(s)
        if (program == null || refused(program)) {
            pause()
        } else {
            player.changeTo(program)
        }
    }

    private fun updateUsed() {
        val s = _state.value
        val shown = s.tracks.map { it.recording } + s.picked.orEmpty()
        _used.value = shown.map { it.file }.toSet() + history.files + reading
    }

    private fun chooseTrack(track: Track) {
        val s = _state.value
        if (s.currentId == track.id) {
            return
        }
        _state.value = s.copy(currentId = track.id, selection = null, view = showing(s.view, track, s.whole))
        playChanged()
    }

    /** [view], or from the start of [track] on if the track is entirely out of it. */
    private fun showing(view: FrameRange, track: Track, whole: Long): FrameRange =
        if (track.end > view.first && track.start < view.end) view else Viewport.moveTo(view, track.start, whole)

    private fun alter(id: Int, goesOn: Boolean = false, held: Boolean = false, alteration: (Track) -> Track) {
        val s = ready() ?: return
        val track = s.tracks.find { it.id == id } ?: return
        val altered = alteration(track)
        if (altered == track) {
            return
        }
        publish(step(s, s.tracks.map { if (it.id == id) altered else it }, id, goesOn, held))
    }

    private fun close() {
        // The picker closes with the window.
        if (_state.value.picked != null) {
            cancelImport()
        }
        player.close()
        number++
        history.clear()
        shapeEdits.clear()
        reading = emptyList()
        exported = null
        val touched = work.touched.toSet()
        work = ProjectWork(projects?.folder)
        unopened = emptySet()
        after = null
        _state.value = TracksState(blocked = _state.value.blocked, hasProjects = projects != null)
        _cursor.value = 0
        updateUsed()
        protect()
        // After whatever was asked of the audio-control thread for this window.
        scope.launch(engineDispatcher) {
            player.deletePreview()
            projects?.tidy(touched)?.let { list -> postToMain { projects.onList(list) } }
        }
    }

    /** Engine thread. */
    private fun read(recordings: List<Recording>, closed: Set<File>): List<Reading> =
        recordings.map { Reading(it, readSound(it.file, emptyList(), closed)) }

    /** A new track of what was read, at 0:00 and 0 dB. */
    private fun track(recording: Recording, shape: SoundShape): Track =
        Track(
            ++lastId, recording, shape.sampleRate, shape.recordedFrames, shape.minFrames, scaleOf(shape.peaks),
            numFrames = shape.numFrames,
        )

    private fun scaleOf(peaks: FloatArray): Float {
        var loudest = 0f
        for (peak in peaks) {
            loudest = maxOf(loudest, peak)
        }
        return minOf(LARGEST_SCALE, 1f / loudest)
    }

    private fun cannotOpen(readings: List<Reading>): List<String> {
        val failed = readings.filter { it.shape == null }.map { it.recording.name }
        repeat(failed.size) { log("tracks: a recording cannot be opened") }
        return failed
    }

    /** Reads [recording] to make it the only track. */
    private fun readFirst(recording: Recording) {
        pause()
        reading = listOf(recording.file)
        _state.value = cleared(_state.value).copy(opening = true, question = null, naming = null)
        updateUsed()
        val mine = ++number
        scope.launch(engineDispatcher) {
            val readings = read(listOf(recording), emptySet())
            postToMain {
                if (mine == number) {
                    opened(readings.single())
                }
            }
        }
    }

    private fun opened(read: Reading) {
        reading = emptyList()
        val shape = read.shape
        if (shape == null) {
            _state.value = _state.value.copy(opening = false, cannotOpen = cannotOpen(listOf(read)))
            updateUsed()
            return
        }
        val blocked = _state.value.blocked
        if (_state.value.tracks.isNotEmpty()) {
            close()
        }
        val track = track(read.recording, shape)
        shapeEdits[track.id] = track.edits
        _cursor.value = 0
        _state.value = TracksState(
            tracks = listOf(track),
            currentId = track.id,
            shapes = mapOf(track.id to shape.peaks),
            view = FrameRange(0, Placing.whole(listOf(track))),
            blocked = blocked,
            hasProjects = projects != null,
        )
        updateUsed()
        protect()
    }

    /** Adds one step of tracks for those of [recordings] that can be read. */
    private fun addTracks(recordings: List<Recording>) {
        reading = recordings.map { it.file }
        _state.value = cleared(_state.value).copy(busy = true)
        updateUsed()
        val mine = number
        val closed = unopened
        scope.launch(engineDispatcher) {
            val readings = read(recordings, closed)
            postToMain {
                if (mine == number) {
                    added(readings)
                }
            }
        }
    }

    private fun added(readings: List<Reading>) {
        reading = emptyList()
        val s = _state.value.copy(busy = false)
        val failed = cannotOpen(readings)
        val added = mutableListOf<Track>()
        val shapes = s.shapes.toMutableMap()
        for (read in readings) {
            val shape = read.shape ?: continue
            val track = track(read.recording, shape)
            added.add(track)
            shapes[track.id] = shape.peaks
            shapeEdits[track.id] = track.edits
        }
        if (added.isEmpty()) {
            _state.value = s.copy(cannotOpen = failed)
            updateUsed()
            return
        }
        val tracks = s.tracks + added
        publish(
            step(s, tracks, checkNotNull(s.currentId)).copy(
                currentId = added.last().id,
                selection = null,
                shapes = shapes,
                view = FrameRange(0, Placing.whole(tracks)),
                cannotOpen = failed,
            ),
        )
    }

    /** True if the file is still what the track was made of. */
    private fun fits(shape: SoundShape, track: Track): Boolean =
        shape.sampleRate == track.sampleRate && shape.recordedFrames == track.recordedFrames

    private fun failedEdit(track: Track, gone: Boolean) {
        log(if (gone) "tracks: a sound cannot be read" else "tracks: an edit failed")
        val s = _state.value.copy(busy = false)
        _state.value = if (gone) s.copy(problem = TracksProblem.SoundGone(track.recording.name)) else s
    }

    private fun edited(track: Track, edit: Edit, shape: SoundShape) {
        val s = _state.value.copy(busy = false)
        val altered = Placing.edited(track, edit, shape.numFrames)
        val tracks = s.tracks.map { if (it.id == track.id) altered else it }
        val whole = Placing.whole(tracks)
        val range = edit.range
        val cursor = when (edit.kind) {
            EditKind.Trim -> altered.start
            // 1 s before the joint, so that play lets the user hear it.
            EditKind.Cut -> timeOf(altered, maxOf(0L, range.first - altered.sampleRate))
            EditKind.FadeIn, EditKind.FadeOut -> timeOf(altered, range.first)
        }.coerceIn(0, whole)
        shapeEdits[track.id] = altered.edits
        _cursor.value = cursor
        publish(
            step(s, tracks, track.id).copy(
                shapes = s.shapes + (track.id to shape.peaks),
                selection = range.takeIf { edit.kind == EditKind.FadeIn || edit.kind == EditKind.FadeOut },
                view = Viewport.showing(viewOf(s, whole), cursor, whole),
            ),
        )
    }

    /** After an edit or its Undo: a whole view stays whole; another keeps its start and length. */
    private fun viewOf(before: TracksState, whole: Long): FrameRange =
        if (before.view == FrameRange(0, before.whole)) {
            FrameRange(0, whole)
        } else {
            Viewport.moveTo(before.view, before.view.first, whole)
        }

    /** [shapes]: those read for [step]; null: it cannot be read, and the step is undone all the same. */
    private fun undone(step: Step, shapes: Map<Int, SoundShape?>) {
        val s = _state.value.copy(busy = false)
        val ids = step.tracks.map { it.id }.toSet()
        val peaks = s.shapes.filterKeys { it in ids }.toMutableMap()
        shapeEdits.keys.retainAll(ids)
        var gone: String? = null
        for (track in step.tracks.filter { it.id in shapes }) {
            val shape = shapes[track.id]
            if (shape != null) {
                peaks[track.id] = shape.peaks
                shapeEdits[track.id] = track.edits
            } else {
                log("tracks: a shape cannot be read")
                // Flat, and read again at the next Undo that needs it.
                peaks[track.id] = FloatArray(((track.numFrames + 63) / 64).toInt())
                shapeEdits.remove(track.id)
                gone = track.recording.name
            }
        }
        val current = step.tracks.find { it.id == step.trackId } ?: step.tracks.last()
        val whole = Placing.whole(step.tracks)
        val anEdit = s.tracks.find { it.id == current.id }?.let { it.edits != current.edits } == true
        var view = if (anEdit) viewOf(s, whole) else Viewport.moveTo(s.view, s.view.first, whole)
        view = showing(view, current, whole)
        step.selection?.let {
            _cursor.value = timeOf(current, it.first)
            view = Viewport.showing(view, _cursor.value, whole)
        }
        work.restore(step.sounds)
        publish(
            cleared(s).copy(
                tracks = step.tracks,
                projectSounds = work.sounds,
                currentId = current.id,
                selection = step.selection,
                shapes = peaks,
                view = view,
                undoable = !history.isEmpty,
                problem = gone?.let { TracksProblem.SoundGone(it) },
            ),
        )
    }

    /** The cursor follows the sound, and the view with it unless it was scrolled away. */
    private fun follow(ticks: Long) {
        val s = _state.value
        val leaves = s.playing && _cursor.value in s.view.first..s.view.end
        _cursor.value = ticks
        if (leaves) {
            val view = Viewport.following(s.view, ticks, s.whole)
            if (view != s.view) {
                _state.value = s.copy(view = view)
            }
        }
    }

    /** Engine thread. Never abandoned. The partial file is removed if it fails. */
    private fun writeRecording(name: String, program: Program, tracks: List<Track>) {
        val startedAtNanos = System.nanoTime()
        val take = store.newExport(name)
        val written = writeProgram(engine, program, take.partFile, durable = true)
        val saved = if (written is Written.Done) store.commit(take) else null
        val turnedDownDb = (written as? Written.Done)?.turnedDownDb ?: 0
        if (saved == null) {
            store.discard(take)
            log("tracks: not exported, free: ${store.freeBytes() / 1_000_000} MB")
        } else {
            val ms = (System.nanoTime() - startedAtNanos) / 1_000_000
            val edits = program.parts.sumOf { it.edits.size }
            log("tracks: exported in $ms ms, tracks: ${program.parts.size}, edits: $edits, turned down: $turnedDownDb dB")
        }
        val gone = (written as? Written.Gone)?.let { program.parts[it.index].soundName() }
        val list = store.list()
        postToMain {
            // The window cannot be closed while exporting.
            val s = _state.value.copy(exporting = false)
            if (saved != null) {
                exported = tracks
                onSaved(list)
                _state.value = s.copy(exportedAs = saved.name, turnedDownDb = turnedDownDb)
                protect()
            } else {
                val problem = gone?.let { TracksProblem.SoundGone(it) } ?: TracksProblem.NotSaved
                _state.value = s.copy(problem = problem)
            }
        }
    }
}

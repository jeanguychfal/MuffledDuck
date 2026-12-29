package com.muffledduck.app.tracks

import com.muffledduck.app.model.Autotune
import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.MAX_FIXES
import com.muffledduck.app.model.MusicalKey
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.model.TICKS_PER_SECOND
import com.muffledduck.app.model.TimeLine
import com.muffledduck.app.record.PlaybackController
import com.muffledduck.app.record.Recording
import com.muffledduck.app.record.RecordingNames
import com.muffledduck.app.record.RecordingStore
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private const val LOWEST_DB = -30
private const val HIGHEST_DB = 12

/**
 * The window of the tracks: up to [MAX_TRACKS] recordings, their edits, places, levels and autotunes, one Undo,
 * playback and export (ADR 0012 and 0014, "What happens"). Created by AppControllers, once for the app. The
 * recordings are never changed, and nothing is written until an export.
 *
 * Called on the main thread. The sounds and the files are handled on [engineDispatcher] (the audio-control thread,
 * the same instance as [playback], so that its order replaces locks) and the outcome is posted back with [postToMain].
 * [scope] is a main-thread scope. Outcomes for a window closed meanwhile are recognized by a number and ignored.
 * With [projects], the window can be saved as a project and a project opened (ADR 0015): the safety copy follows each
 * change, and closing asks when something would be lost. While it saves, nothing else is accepted. [ProjectSession]
 * holds that part. One tool is open at a time; Repeat, Volume and Tempo have each a class of its own, which sees the
 * window as a [ToolWindow] (ADR 0016). A command that the open tool does not go with closes it first, then does its work.
 * A take blocks the window ([setBlocked]): it keeps everything. [previewFile] holds what is heard; null: only a
 * recording itself can be played. [pitchEngine] finds the notes of a recording on [workDispatcher], once for each
 * file that is used; an outcome for a search given up is ignored. [beatEngine] finds the beats, there too, and matches
 * them. [log] takes one line for each failure, export and
 * search, never with a name or a path.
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
    pitchEngine: PitchEngine,
    workDispatcher: CoroutineDispatcher,
    private val log: (String) -> Unit,
    private val names: () -> List<String>,
    private val cancelImport: () -> Unit,
    private val onSaved: (List<Recording>) -> Unit,
    /** The files of the projects; null: there are none. */
    private val projects: ProjectFiles? = null,
    beatEngine: BeatEngine = NoBeatEngine,
) {
    /** What was read of a recording; no shape: it cannot be read. */
    private class Reading(val recording: Recording, val shape: SoundShape?)

    /** The state of the window, whose every change [after] sees before the next line of the caller. */
    private class Seen(
        first: TracksState,
        /** What follows from a change, before it is shown: of the state before and the one asked. */
        private val completed: (TracksState, TracksState) -> TracksState,
        private val after: (TracksState) -> Unit,
    ) {
        val flow = MutableStateFlow(first)

        var value: TracksState
            get() = flow.value
            set(next) {
                val shown = completed(flow.value, next)
                flow.value = shown
                after(shown)
            }
    }

    private val _state = Seen(TracksState(hasProjects = projects != null), ::completed, ::prepare)
    val state: StateFlow<TracksState> = _state.flow.asStateFlow()

    /** The flow of the cursor, which [moved] is told of. */
    private class Followed(private val moved: () -> Unit) {
        val flow = MutableStateFlow(0L)

        var value: Long
            get() = flow.value
            set(next) {
                flow.value = next
                moved()
            }
    }

    private val _cursor = Followed(::cursorMoved)

    /** In ticks. Apart from [state]: it changes 30 times a second, and only the line and the time follow it. */
    val cursor: StateFlow<Long> = _cursor.flow.asStateFlow()

    private val _used = MutableStateFlow<Set<File>>(emptySet())

    /**
     * The files of the tracks, of every step of the history, those ticked in the picker, those being read and those
     * that waiting work names.
     */
    val used: StateFlow<Set<File>> = _used.asStateFlow()

    private val history = TrackHistory()

    /** The edits from which the shape of each track was computed. */
    private val shapeEdits = mutableMapOf<Int, List<Edit>>()

    /** The files being read: kept from the tap, not from the end of the work. */
    private var reading: List<File> = emptyList()

    /** The tracks as they were at the last export. */
    private var exported: List<Track>? = null

    private var lastId = 0

    /** Counts the presses of the buttons that can be held. */
    private var press = 0

    /** Counts the closes. Read on the audio-control thread, to stop reading a project that is not wanted any more. */
    @Volatile private var number = 0

    private val search = NoteSearch(pitchEngine, scope, workDispatcher, postToMain, log)

    private val splices = SpliceSearch(engine, scope, workDispatcher, engineDispatcher, log)

    private val beats = BeatSearch(beatEngine, scope, workDispatcher, engineDispatcher, postToMain, log)

    /** The files whose notes could not be searched for a window opened from a file. */
    private val unsearchable = mutableSetOf<File>()

    /** How many recordings the search of an opened window began with. */
    private var toSearch = 0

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
                val s = _state.value
                // "Saved in" is not said beside what failed afterwards.
                _state.value = s.copy(
                    playing = false, problem = problem ?: s.problem, savedAs = s.savedAs.takeIf { problem == null },
                )
            }

            override fun onPreparing(percent: Int?) {
                if (_state.value.preparing != percent) {
                    _state.value = _state.value.copy(preparing = percent)
                }
            }

            override fun onTurnedDown(db: Int) {
                // Beside "Exported as", the figure stays that of the exported file.
                if (_state.value.exportedAs == null) {
                    _state.value = _state.value.copy(turnedDownDb = db)
                }
            }
        },
    )

    /** What [ProjectSession] needs of the window. */
    private val window = object : ProjectSession.Window {
        override var state: TracksState
            get() = _state.value
            set(value) {
                _state.value = value
            }

        override var number: Int
            get() = this@TracksController.number
            set(value) {
                this@TracksController.number = value
            }

        override val disposable: Boolean
            get() = state.tracks.size == 1 && (history.isEmpty || state.tracks == exported)

        override fun pause() = this@TracksController.pause()

        override fun cleared(state: TracksState): TracksState = this@TracksController.cleared(state)

        override fun closeAndGoOn(then: Target) = this@TracksController.closeAndGoOn(then)

        override fun close() = this@TracksController.close()

        override fun saved(next: TracksState, copies: Map<File, Recording>, rewritten: Int?) {
            player.moved(copies)
            // Its shape now stands for the sound that was written, which has no edits. After a Repeat it was
            // worked out in memory, and is not exact at the joints.
            rewritten?.let { shapeEdits[it] = emptyList() }
            // The track as before the save: what is counted in its frames is not yet at the tempo of 1.
            val former = state.current
            beats.moved(
                copies.mapValues { it.value.file },
                rewritten?.let { id -> next.tracks.find { it.id == id }?.recording?.file },
            )
            // The sounds that are not opened have their copies' files too.
            state = next.copy(unopened = next.unopened + next.unopened.mapNotNull { copies[it]?.file })
            volumeTool.moved(copies)
            if (rewritten != null && state.tool == Tool.Volume) {
                // The sound has its volumes built in: as an opening.
                volumeTool.open()
            }
            val repeat = next.repeat
            if (rewritten != null && repeat != null) {
                // The sound that the tool was opened on is gone: it closes as with Done.
                former?.let { _cursor.value = it.ticksAt(repeat.part.first) }
                repeatTool.close()
            }
            // At a tempo that was built in, the time line may have become shorter by a part of a frame.
            _cursor.value = _cursor.value.coerceIn(0, state.whole)
            updateUsed()
        }

        override fun searchNotes() = this@TracksController.searchNotes()

        override fun show(next: TracksState, unopened: Set<File>) {
            if (state.tracks.isNotEmpty()) {
                close()
            }
            lastId = next.tracks.size
            next.tracks.filterNot { it.recording.file in unopened }.forEach { shapeEdits[it.id] = it.edits }
            _cursor.value = 0
            state = next.copy(unopened = unopened)
            updateUsed()
        }
    }

    /** What a tool needs of the window. */
    private val toolWindow = object : ToolWindow {
        override val state: TracksState get() = _state.value

        override fun change(changed: List<Changed>, selection: FrameRange?, view: FrameRange, use: Any?) =
            this@TracksController.change(changed, selection, view, use)

        override fun show(state: TracksState) {
            _state.value = state
        }

        override fun pause() = this@TracksController.pause()
    }

    private val repeatTool = RepeatTool(toolWindow)

    private val volumeTool = VolumeTool(toolWindow, engine, scope, engineDispatcher, postToMain, log)

    private val tempoTool = TempoTool(toolWindow)

    private val markTool = MarkTool(toolWindow)

    private val matchTool = MatchTool(toolWindow, beats)

    private val sectionTool = SectionTool(toolWindow)

    private val evenTool = EvenTool(toolWindow)

    private val project =
        ProjectSession(projects, window, engine, history, scope, engineDispatcher, postToMain, log)

    init {
        // Shown again, so that the splices, which wait for the search, are also asked for at its end.
        beats.onSearched = { matchTool.searched() }
    }

    /**
     * Opens [recording]: as the only track with none open, or in place of one with nothing to lose. A recording that
     * is a track becomes the current one. Otherwise it asks. The picker closes.
     */
    fun open(recording: Recording) {
        val s = _state.value
        if (s.blocked || s.exporting || s.saving || s.busy || s.opening || s.finding != null || matching(s)) {
            return
        }
        closePicker()
        if (project.askedAboutWaiting(recording.name, Target.Sound(recording))) {
            return
        }
        val open = _state.value
        val there = open.current?.takeIf { it.recording.file == recording.file }
            ?: open.tracks.find { it.recording.file == recording.file }
        when {
            there != null -> {
                _state.value = open.copy(question = null, naming = null)
                chooseTrack(there)
            }
            // A project is never replaced without a question.
            open.tracks.isEmpty() || (project.name == null && nothingToLose()) -> readFirst(recording)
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
        // The search of a window just opened is part of its opening: it can be left.
        val searching = s.finding != null && !s.searchingOpened
        if (s.blocked || s.exporting || s.saving || searching || s.question != null || s.naming != null ||
            (s.tracks.isEmpty() && !s.opening)
        ) {
            return
        }
        // The window is left, not the tool: what Match waits for is given up, also if the user then stays.
        matchTool.giveUp()
        if (s.tracks.isEmpty() || (!s.busy && nothingToLose())) {
            close()
        } else {
            _state.value = _state.value.copy(question = Question.Leave(project.name, Target.Close))
        }
    }

    fun answer(answer: Answer) {
        val s = _state.value
        val question = s.question ?: return
        if (question is Question.WorkWaits || question is Question.Damaged) {
            answerAboutProjects(question, answer)
            return
        }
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
                        _state.value = s.copy(question = Question.Leave(project.name, Target.Sound(it)))
                    }
                } else {
                    close()
                    other?.let { open(it) }
                }
            }
            Answer.DontSave -> leave?.let { closeAndGoOn(it.then) }
            Answer.Save -> leave?.let { project.saveThen(it.then) }
            Answer.Continue, Answer.Discard, Answer.OpenSounds -> Unit
            Answer.Add -> {
                if ((question as? Question.OpenAnother)?.canAdd == true && !s.busy) {
                    _state.value = s.copy(question = null)
                    addTracks(listOf(question.recording))
                }
            }
        }
    }

    private fun answerAboutProjects(question: Question, answer: Answer) {
        when {
            answer == Answer.Cancel -> _state.value = _state.value.copy(question = null)
            question is Question.WorkWaits && answer == Answer.Continue -> continueWork()
            question is Question.WorkWaits && answer == Answer.Discard -> {
                discardWork()
                // Only once it is given up.
                if (projects?.waiting == null) {
                    goOn(question.then)
                }
            }
            question is Question.Damaged && answer == Answer.OpenSounds -> project.openSounds(question.name)
        }
    }

    /** Opens the project [name], in place of a window with nothing to lose; otherwise it asks first. */
    fun openProject(name: String) {
        val s = _state.value
        val searching = s.finding != null && !s.searchingOpened
        if (projects == null || s.blocked || s.exporting || s.saving || s.busy || s.opening || searching ||
            matching(s)
        ) {
            return
        }
        closePicker()
        project.open(name)
    }

    /** Writes the project; before the first save it asks its name. */
    fun save() = project.save()

    /** Asks the name of a new project, which gets copies of its own. */
    fun saveAs() = project.saveAs()

    /** The answer of the dialog of the name. A name that cannot be used leaves it open. */
    fun saveNamed(name: String) = project.saveNamed(name)

    fun cancelNaming() = project.cancelNaming()

    /** Opens the waiting work: see [ProjectSession.continueWork]. */
    fun continueWork() = project.continueWork()

    /** Gives up the waiting work: only once the user has said yes. */
    fun discardWork() {
        project.discardWork()
        updateUsed()
    }

    /** *Save this sound*: see [ProjectSession.saveSound]. */
    fun saveSound(replace: Boolean, copyName: String) = project.saveSound(replace, copyName)

    fun proposedCopyName(): String = project.proposedCopyName()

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
        endToolForEdit()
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
        // The cursor is read before the Repeat tool closes, which moves it.
        moveTo(id, _cursor.value)
    }

    /** [goesOn]: the button is still held, and this joins the step of its first press. */
    fun nudge(id: Int, by: Long, goesOn: Boolean) {
        if (!goesOn) {
            press++
        }
        alter(id, HeldUse(id, press)) { it.copy(start = Placing.placed(it, it.start + by)) }
    }

    fun setLevel(id: Int, db: Int) {
        alter(id) { it.copy(levelDb = db.coerceIn(LOWEST_DB, HIGHEST_DB)) }
    }

    fun setMuted(id: Int, muted: Boolean) {
        alter(id) { it.copy(muted = muted) }
    }

    /** [range], in frames of the current track, is already within the rules of Selections. */
    fun select(range: FrameRange) {
        val s = ready()?.takeUnless { it.tool == Tool.Tempo } ?: return
        val track = s.current ?: return
        if (range.first < 0 || range.end > track.numFrames || range.end - range.first < track.minFrames) {
            return
        }
        endRepeat()
        pause()
        _state.value = cleared(_state.value).copy(selection = range)
        _cursor.value = timeOf(track, range.first)
        selectionChanged()
    }

    fun removeSelection() {
        if (ready()?.selection == null) {
            return
        }
        pause()
        endRepeat()
        _state.value = cleared(_state.value).copy(selection = null)
        selectionChanged()
    }

    /**
     * Moves the cursor; outside the selection, it also removes it, and closes the Repeat tool. Playback goes on from
     * there. With the Volume tool, a tap on a sound selects it instead.
     */
    fun tap(ticks: Long) {
        val s = ready() ?: return
        val at = ticks.coerceIn(0, s.whole)
        val sound = soundAt(s, at)
        if (sound != null) {
            select(sound)
            return
        }
        _cursor.value = at
        val track = s.current
        val selection = s.selection
        val removed = track != null && selection != null &&
            (at < timeOf(track, selection.first) || at >= timeOf(track, selection.end))
        if (removed) {
            if (s.tool == Tool.Repeat) {
                repeatTool.close()
            }
            _state.value = cleared(_state.value).copy(selection = null)
            selectionChanged()
        }
        if (!s.playing) {
            return
        }
        val program = programOf(_state.value)
        if (program == null || project.refused(program)) {
            pause()
        } else if (removed) {
            player.play(program, at)
        } else {
            player.seekTo(at)
        }
    }

    /** Null unless a finger holds the view still; then whether the view was with the cursor when it went down. */
    private var heldWithCursor: Boolean? = null

    /**
     * While a finger drags the waveform with a tool, the view turns no page: the release gives what was shown. After
     * it, a view that was with the cursor follows it again.
     */
    fun holdView(held: Boolean) {
        val s = _state.value
        if (held) {
            heldWithCursor = _cursor.value in s.view.first..s.view.end
            return
        }
        val followed = heldWithCursor == true
        heldWithCursor = null
        if (followed && s.playing) {
            turnPage()
        }
    }

    fun show(view: FrameRange) {
        val s = ready() ?: return
        val whole = s.whole
        val length = (view.end - view.first).coerceIn(minOf(TICKS_PER_SECOND.toLong(), whole), whole)
        _state.value = s.copy(view = Viewport.moveTo(FrameRange(0, length), view.first, whole))
        // Moved while held: it is with the cursor only if the user left it there, as after any scroll.
        if (heldWithCursor != null) {
            heldWithCursor = _cursor.value in _state.value.view.first.._state.value.view.end
        }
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
            // They need more than a selection: their copies, their gains.
            EditKind.Repeat, EditKind.Volume -> false
        }
        if (!allowed) {
            return
        }
        endToolForEdit()
        pause()
        _state.value = _state.value.copy(busy = true)
        val edit = Edit(kind, selection)
        val mine = number
        val closed = project.unopened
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
        val repeat = s.repeat
        if (repeat != null) {
            // With copies, the last step is that of this opening; with none, there is no step of it.
            s.current?.let { _cursor.value = it.ticksAt(repeat.part.first) }
            repeatTool.close(giveBack = repeat.copies == 0)
            if (repeat.copies == 0) {
                return
            }
        }
        val step = history.pop() ?: return
        // The shapes that are not there, or are of other edits.
        // A sound that did not open is flat already: only a step that changes its sound, or brings it back, reads it.
        // A shape of another length or file is of another sound, as after *Save this sound*, at a tempo or turned down.
        val missing = step.tracks.filter { track ->
            (shapeEdits[track.id] != track.edits ||
                s.tracks.any {
                    it.id == track.id &&
                        (it.recordedFrames != track.recordedFrames || it.recording.file != track.recording.file)
                }) &&
                (track.recording.file !in project.unopened ||
                    s.tracks.none { it.id == track.id && it.edits == track.edits })
        }
        if (missing.isEmpty()) {
            undone(step, emptyMap())
            return
        }
        reading = missing.map { it.recording.file }
        _state.value = _state.value.copy(busy = true)
        updateUsed()
        val mine = number
        val closed = project.unopened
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
        if (project.refused(program)) {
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
        val program = programOf(s.tracks, track, only, selection = null, s.pitchMaps) ?: return
        pause()
        if (project.refused(program)) {
            return
        }
        _state.value = cleared(_state.value).copy(exporting = true)
        val tracks = s.tracks
        val clean = RecordingNames.clean(name)
        scope.launch(engineDispatcher) { writeRecording(clean, program, tracks) }
    }

    /** The start has found work that waits. Set by AppControllers. */
    internal fun waitingFound() {
        updateUsed()
    }

    /**
     * Opens the Repeat tool on the selection, or without one on the whole sound of the current track, with one copy
     * if there is room. See [TracksState.canRepeat].
     */
    fun openRepeat() {
        val s = ready()?.takeIf { it.canRepeat } ?: return
        val track = checkNotNull(s.current)
        endVolume()
        _state.value = cleared(_state.value)
        repeatTool.open()
        _state.value.repeat?.let { _cursor.value = timeOf(track, it.part.first) }
    }

    /** The copies of the Repeat tool: 0 to 99, or what fits. */
    fun setCopies(copies: Int) {
        if (ready()?.tool == Tool.Repeat) {
            repeatTool.setCopies(copies)
        }
    }

    /** From the start of one copy to that of the next, in ticks as heard: the length of the part or more. */
    fun setEvery(ticks: Long) {
        val s = ready()?.takeIf { it.tool == Tool.Repeat } ?: return
        // Bounded first: a huge value, as can be typed, would overflow on its way to frames.
        repeatTool.setHeardEvery(ticks.coerceIn(0, TimeLine.LONGEST))
    }

    /** Opens the Volume tool on the current track: its sounds are found. See [TracksState.canVolume]. */
    fun openVolume() {
        val s = ready()?.takeIf { it.canVolume } ?: return
        endRepeat()
        _state.value = cleared(_state.value)
        volumeTool.open()
    }

    /** Opens the Tempo tool on the current track, without a selection. See [TracksState.canTempo]. */
    fun openTempo() {
        if (ready()?.canTempo != true) {
            return
        }
        endToolForEdit()
        _state.value = cleared(_state.value)
        tempoTool.open()
        matchTool.opened()
        // Without the selection, the whole sound is heard.
        playChanged()
    }

    /** The last use of the BPM: a button still held stays on its section, wherever the cursor is by then. */
    private var tempoUse: TempoUse? = null

    /**
     * The tempo of the section of the current track at the cursor, with the Tempo tool, in hundredths of a percent: a
     * typed BPM, − and +, or **Original tempo**. [goesOn]: a button is still held, and this joins the step of its first
     * value, on the section of that one. With sections, while nothing plays, the cursor stays at its place of the
     * sound. See [TempoTool.set].
     */
    fun setTempo(tempo: Int, goesOn: Boolean = false) {
        setTempo(tempoState(goesOn) ?: return, tempo, goesOn)
    }

    /** Minus and plus, with the Tempo tool: the next whole BPM. [goesOn]: as in [setTempo]. */
    fun stepTempo(faster: Boolean, goesOn: Boolean) {
        val s = tempoState(goesOn) ?: return
        setTempo(s, s.steppedTempo(faster) ?: return, goesOn)
    }

    /** The state, at the section of the button that is still held if it [goesOn]; null: nothing can be set now. */
    private fun tempoState(goesOn: Boolean): TracksState? {
        val s = ready() ?: return null
        val held = tempoUse?.takeIf {
            goesOn && it.press == press && it.trackId == s.currentId && it.section <= (s.current?.sections?.size ?: 0)
        }
        return if (held == null) s else s.copy(section = held.section)
    }

    private fun setTempo(s: TracksState, tempo: Int, goesOn: Boolean) {
        val former = s.current ?: return
        if (!goesOn) {
            press++
        }
        val use = TempoUse(former.id, press, s.section)
        tempoUse = use
        keepingTheCursor { tempoTool.set(tempo, use, s.section) }
    }

    /**
     * After [change], which changes how long parts of the current track last, the cursor of a track with sections is at
     * the same place of the sound, unless something played: it then stays in time.
     */
    private fun keepingTheCursor(change: () -> Unit) {
        val playing = _state.value.playing
        val former = _state.value.current
        // Read before the step, which keeps it within the new time line.
        val cursor = _cursor.value
        change()
        val next = _state.value.current
        if (!playing && former != null && next != null && former.sections.isNotEmpty() && next != former) {
            _cursor.value = cursorAfter(former, next, cursor) ?: _cursor.value
        }
    }

    /**
     * **Count double** or, without [double], **Count half**, with the Tempo tool: the lines and the BPM of the current
     * track, never its sound. One step. See [TempoTool.count].
     */
    fun countBeats(double: Boolean) {
        ready() ?: return
        tempoTool.count(if (double) 1 else -1)
    }

    /**
     * With the Tempo tool: a mark in the current track, on a beat (ADR 0022). At the cursor, or while playing at what
     * was heard [touchedMsAgo], when the finger went down; nothing while what plays is not heard yet. One step, which
     * changes no sound. See [MarkTool.add].
     */
    fun markBeat(touchedMsAgo: Long) {
        val s = ready() ?: return
        val at = if (s.playing) {
            val heard = player.heardNow() ?: return
            heard - TimeLine.ofMs(touchedMsAgo.coerceIn(0, TimeLine.ms(TimeLine.LONGEST)))
        } else {
            _cursor.value
        }
        markTool.add(at)
    }

    /** With the Tempo tool: the current track loses its mark at [frame] of its recording, as [markAt] gives it. */
    fun removeMark(frame: Long) {
        markTool.remove(frame)
    }

    /**
     * **Split here**, with the Tempo tool: the current track gets a new section at the cursor, on a mark, which is added
     * first if there is none. One step, which changes no sound. Nothing while something plays, or within 2 s of an end
     * of the track or of a section. See [splitPlace].
     */
    fun splitHere() {
        sectionTool.split(_cursor.value)
    }

    /**
     * **Join with section n**, with the Tempo tool and the cursor on the start of a section: it is joined with the one
     * before, whose tempo goes on. One step. Nothing while something plays. See [joinsWith].
     */
    fun joinHere() {
        sectionTool.join(_cursor.value)
    }

    /**
     * **Even out**, with the Tempo tool: every mark of the section at the cursor goes onto its line, in one step. See
     * [TracksState.canEvenBeats] and [EvenTool].
     */
    fun evenBeats() {
        keepingTheCursor { evenTool.even() }
    }

    /**
     * **As played**: takes the evening of the section at the cursor back, in one step. The first line of a track with one
     * section stays.
     */
    fun playAsPlayed() {
        keepingTheCursor { evenTool.asPlayed() }
    }

    /**
     * With the Tempo tool: moves the mark of the current track at [frame] of its recording towards [to], a frame of it
     * too: one step, which changes no sound. See [MarkTool.move].
     */
    fun moveMark(frame: Long, to: Long) {
        markTool.move(frame, to)
    }

    /**
     * With the Tempo tool: puts the other tracks at the tempo and on the beats of the reference, but those set by hand,
     * the current one excepted. In one step. Playback pauses, and the beats are waited for first; [closeTool] and a
     * take give that up. See [TracksState.canMatch] and [MatchTool].
     */
    fun match() {
        if (ready()?.tool == Tool.Tempo) {
            matchTool.match()
        }
    }

    /** With the Tempo tool: the track [id] is what [match] matches to. No tempo changes. */
    fun setReference(id: Int) {
        matchTool.setReference(id)
    }

    /** [db] more on the selection, with the Volume tool: minus, plus, and the end of a drag. */
    fun changeVolume(db: Int) {
        if (ready()?.tool == Tool.Volume) {
            volumeTool.change(db)
        }
    }

    /** See [VolumeTool.preview]: what [changeVolume] would give, for a drag. */
    fun previewVolume(db: Int): VolumePreview? =
        if (ready()?.tool == Tool.Volume) volumeTool.preview(db) else null

    /** See [VolumeTool.evenOut]. */
    fun evenOut() {
        if (ready()?.tool == Tool.Volume) {
            volumeTool.evenOut()
        }
    }

    /** See [VolumeTool.evenOutAll]. */
    fun evenOutAll() {
        if (ready()?.tool == Tool.Volume) {
            volumeTool.evenOutAll()
        }
    }

    /** *Done* and the back key: closes the open tool and keeps what it did. At any time. */
    fun closeTool() {
        when (_state.value.tool) {
            Tool.Repeat -> {
                pause()
                endRepeat()
            }
            Tool.Autotune -> closeAutotune()
            Tool.Volume -> volumeTool.close()
            Tool.Tempo -> {
                matchTool.giveUp()
                tempoTool.close()
            }
            null -> Unit
        }
    }

    /**
     * Shows the autotune of the current track, without a selection. A track that never had one is turned on, with
     * [a4Hz]: the notes of its recording are searched first, if they are not known.
     */
    fun openAutotune(a4Hz: Float) {
        val s = ready() ?: return
        val track = s.current ?: return
        endToolForEdit()
        _state.value = cleared(_state.value).copy(tool = Tool.Autotune, selection = null)
        // Without the selection, the whole sound is heard.
        playChanged()
        if (track.autotune == null) {
            turnOn(track, a4Hz)
        } else {
            searchAgain(track)
        }
    }

    /** A search for a track is given up; that of a window just opened goes on. At any time. */
    fun closeAutotune() {
        val tool = _state.value.tool.takeUnless { it == Tool.Autotune }
        if (_state.value.searchingOpened) {
            _state.value = _state.value.copy(tool = tool)
            return
        }
        search.cancel()
        _state.value = _state.value.copy(tool = tool, finding = null)
    }

    /** The switch of the current track. [a4Hz] counts only for a track that never had an autotune. */
    fun setAutotune(on: Boolean, a4Hz: Float) {
        if (ready()?.current == null) {
            return
        }
        endToolForEdit()
        val s = _state.value
        val track = checkNotNull(s.current)
        val autotune = track.autotune
        if (autotune == null) {
            if (on) {
                turnOn(track, a4Hz)
            }
            return
        }
        // Not a step: the history would get one that changes nothing.
        if (autotune.on == on) {
            return
        }
        val tracks = s.tracks.map { if (it.id == track.id) it.copy(autotune = autotune.copy(on = on)) else it }
        history.push(
            Step(s.tracks, track.id, s.selection, SwitchUse(track.id), project.sounds, s.byHand, s.sectionsByHand),
            tracks,
        )
        publish(cleared(s).copy(tracks = tracks, undoable = !history.isEmpty))
        if (on) {
            searchAgain(track)
        }
    }

    /** Null: all 12 notes. */
    fun setKey(key: MusicalKey?, a4Hz: Float) {
        tune { it.copy(key = key, a4Hz = a4Hz) }
    }

    /** 0 to 100, by 5. */
    fun setStrength(percent: Int) {
        tune { it.copy(strength = (percent.coerceIn(0, 100) + 2) / 5 * 5) }
    }

    /** The chosen notes go [by] semitones up, or less if one of them reaches its limit. */
    fun moveNotes(by: Int) {
        correctByHand { notes, track, map -> NoteBars.moved(notes, by, track, map) }
    }

    /** The chosen notes are left as they were played. */
    fun originalNotes() {
        correctByHand(NoteBars::original)
    }

    /** The chosen notes go back to the key and the strength. */
    fun automaticNotes() {
        correctByHand(NoteBars::automatic)
    }

    /** While blocked, playback is paused and the question is closed. Set by AppControllers. */
    internal fun setBlocked(value: Boolean) {
        if (value) {
            pause()
            search.cancel()
            matchTool.giveUp()
        }
        val s = _state.value
        if (value) {
            project.dropNext()
        }
        _state.value = s.copy(
            blocked = value,
            question = s.question.takeUnless { value },
            naming = s.naming.takeUnless { value },
            finding = s.finding.takeUnless { value },
            searchingOpened = s.searchingOpened && !value,
        )
        volumeTool.blocked(value)
        if (!value) {
            searchNotes()
        }
    }

    /** audio-control thread. */
    internal fun deletePreview() {
        player.deletePreview()
    }

    private fun ready(): TracksState? = _state.value.takeIf { it.ready }

    private fun matching(s: TracksState): Boolean = s.match?.percent != null

    /** Before [next] is shown: see [MatchTool.shown]. What **Even out** said goes with the next change. */
    private fun completed(previous: TracksState, next: TracksState): TracksState {
        val changed = previous.tracks != next.tracks || previous.currentId != next.currentId ||
            previous.tool != next.tool
        val stale = changed && next.evenSaid === previous.evenSaid
        val shown = matchTool.shown(previous, if (stale) next.copy(evenSaid = null) else next)
        return shown.copy(section = shown.sectionAtCursor(_cursor.value))
    }

    /** The state says which section the cursor is in. */
    private fun cursorMoved() {
        val s = _state.value
        if (s.sectionAtCursor(_cursor.value) != s.section) {
            _state.value = s
        }
    }

    /**
     * After each change of [s]: with the Tempo tool, the beats are searched, also while something plays or is prepared
     * (ADR 0022). While nothing plays either, the splices of what is heard at a tempo are then planned ahead. Anything
     * else gives both up. Before files are replaced or deleted, audio-control waits for both searches to let go.
     */
    private fun prepare(s: TracksState) {
        val idle = !s.blocked && !s.opening && !s.busy && !s.exporting && !s.saving &&
            s.finding == null && s.volume?.finding != true
        beats.follow(if (idle && s.tool == Tool.Tempo) matchTool.wanted(s) else emptyList())
        splices.follow(if (idle && !s.playing && !beats.busy && !matching(s)) toPrepare(s) else null)
        // Not for a take, which needs that thread, nor for play and export, which only read.
        if (s.saving || s.tracks.isEmpty()) {
            splices.release()
            beats.release()
        }
    }

    /** What ▶ would play at a tempo, the current track first; null: nothing. Not a sound that cannot be heard. */
    private fun toPrepare(s: TracksState): Program? {
        val current = s.current ?: return null
        // With "This track only", the current one, muted or not.
        val heard = if (s.only && s.tracks.size > 1) listOf(current) else s.tracks.filterNot { it.muted }
        val stretched = heard
            .filter { (it.tempo != SAME_TEMPO || it.speedMap.nodes.isNotEmpty()) && it.recording.file !in s.unopened }
            // Without its notes it would be heard without its correction: play refuses it.
            .filterNot { it.autotune?.on == true && s.pitchMaps.of(it) == null }
        if (stretched.isEmpty()) {
            return null
        }
        val parts = stretched.sortedBy { it.id != current.id }.map { it.copy(muted = false) }
        return programOf(parts, current, only = false, selection = null, s.pitchMaps)
    }

    private fun nothingToLose(): Boolean = project.nothingToLose()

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

    /** As [TrackEngine.read], on the audio-control thread; null for a file that is never opened, [closed]. */
    private fun readSound(file: File, edits: List<Edit>, closed: Set<File>): SoundShape? =
        if (file in closed) null else engine.read(file, edits)

    private fun programOf(s: TracksState): Program? =
        s.current?.let { programOf(s.tracks, it, s.only, s.selection, s.pitchMaps) }

    /** The time of a frame of the edited sound of [track]. */
    private fun timeOf(track: Track, frame: Long): Long = track.ticksAt(frame)

    /** What a step, a selection or an export says is over. */
    private fun cleared(s: TracksState): TracksState =
        s.copy(exportedAs = null, savedAs = null, turnedDownDb = 0, problem = null, cannotOpen = emptyList())

    /** Keeps the tracks of [s] for Undo, and gives [s] with [tracks]. [use]: see [Step]. */
    private fun step(s: TracksState, tracks: List<Track>, trackId: Int, use: Any? = null): TracksState {
        val selection = s.selection.takeIf { trackId == s.currentId }
        val step = Step(s.tracks, trackId, selection, use, project.sounds, s.byHand, s.sectionsByHand)
        val gone = history.push(step, tracks)
        // A tempo set by hand says so. A held button that went back to where it began has said nothing.
        val (byHand, sectionsByHand) = when {
            use !is TempoUse -> s.byHand to s.sectionsByHand
            gone != null -> gone.byHand to gone.sectionsByHand
            else -> s.byHand + trackId to s.sectionsByHand + PartId(trackId, use.section)
        }
        return cleared(s).copy(
            tracks = tracks,
            undoable = !history.isEmpty,
            byHand = byHand,
            sectionsByHand = sectionsByHand,
        )
    }

    /** See [ToolWindow.change]. */
    private fun change(changed: List<Changed>, selection: FrameRange?, view: FrameRange, use: Any?) {
        val s = _state.value
        val byId = changed.associateBy { it.track.id }
        val tracks = s.tracks.map { byId[it.id]?.track ?: it }
        val trackId = s.currentId?.takeIf { it in byId } ?: changed.first().track.id
        val shapes = s.shapes.toMutableMap()
        for (change in changed) {
            val peaks = change.peaks ?: continue
            shapes[change.track.id] = peaks
            // Worked out in memory: the next reading of the file gives the exact shape.
            shapeEdits[change.track.id] = change.track.edits
        }
        val next = if (tracks == s.tracks) cleared(s) else step(s, tracks, trackId, use)
        // A Match moves what is under the cursor: it stays in its section, as with a BPM.
        val former = s.current
        if (use is MatchUse && former != null && former.sections.isNotEmpty()) {
            val matched = tracks.first { it.id == former.id }
            _cursor.value = cursorAfter(former, matched, _cursor.value) ?: _cursor.value
        }
        publish(next.copy(shapes = shapes, selection = selection, view = view))
    }

    /** For a command that no tool goes with: an edit, an autotune, a track added or removed. */
    private fun endToolForEdit() {
        endRepeat()
        endVolume()
        if (_state.value.tool == Tool.Tempo) {
            tempoTool.close()
        }
    }

    private fun endVolume() {
        if (_state.value.tool == Tool.Volume) {
            volumeTool.close()
        }
    }

    /** With the Volume tool, what was changed of the part before is done with. */
    private fun selectionChanged() {
        if (_state.value.tool == Tool.Volume) {
            volumeTool.selected()
        }
    }

    /** With the Volume tool, the sound of the current track that is heard at [ticks]; null: none. */
    private fun soundAt(s: TracksState, ticks: Long): FrameRange? {
        val track = s.current ?: return null
        val frame = track.frameAt(ticks)
        return s.volume?.sounds?.find { frame >= it.first && frame < it.end }
    }

    /**
     * For a command that the Repeat tool does not go with: it closes as with Done, and playback goes on. Nothing if
     * it is not open.
     */
    private fun endRepeat() {
        val s = _state.value
        val repeat = s.repeat ?: return
        val start = s.current?.ticksAt(repeat.part.first)
        repeatTool.close()
        if (!s.playing && start != null) {
            _cursor.value = start
        }
        playChanged()
    }

    /** [next] is what is shown and heard from now on. */
    private fun publish(next: TracksState) {
        val whole = next.whole
        _state.value = next.copy(view = Viewport.moveTo(next.view, next.view.first, whole))
        _cursor.value = _cursor.value.coerceIn(0, whole)
        updateUsed()
        project.protect()
        playChanged()
    }

    /** While playing: what changed is heard after a short silence; nothing left to hear pauses. */
    private fun playChanged() {
        val s = _state.value
        if (!s.playing) {
            return
        }
        val program = programOf(s)
        if (program == null || project.refused(program)) {
            pause()
        } else {
            player.changeTo(program)
        }
    }

    /** Also forgets the notes of the files that are not used any more. */
    private fun updateUsed() {
        val s = _state.value
        val shown = s.tracks.map { it.recording } + s.picked.orEmpty()
        val used = shown.map { it.file }.toSet() + history.files + reading + projects?.locked.orEmpty()
        _used.value = used
        if (!used.containsAll(s.pitchMaps.keys)) {
            _state.value = s.copy(pitchMaps = s.pitchMaps.filterKeys { it in used })
        }
    }

    private fun chooseTrack(track: Track) {
        val s = _state.value
        if (s.currentId == track.id) {
            return
        }
        endRepeat()
        _state.value = _state.value.copy(currentId = track.id, selection = null, view = showing(s.view, track, s.whole))
        if (_state.value.tool == Tool.Volume) {
            volumeTool.open()
        }
        playChanged()
    }

    /** [view], or from the start of [track] on if the track is entirely out of it. */
    private fun showing(view: FrameRange, track: Track, whole: Long): FrameRange =
        if (track.end > view.first && track.start < view.end) view else Viewport.moveTo(view, track.start, whole)

    private fun alter(id: Int, use: Any? = null, alteration: (Track) -> Track) {
        val track = ready()?.tracks?.find { it.id == id } ?: return
        endRepeat()
        val s = _state.value
        val altered = alteration(track)
        if (altered == track) {
            return
        }
        publish(step(s, s.tracks.map { if (it.id == id) altered else it }, id, use))
    }

    /** The first turning on, of a track that never had an autotune. */
    private fun turnOn(track: Track, a4Hz: Float) {
        val map = _state.value.pitchMaps.of(track)
        if (map != null) {
            correct(track, map, a4Hz)
            return
        }
        pause()
        _state.value = cleared(_state.value).copy(finding = 0)
        search.start(
            track,
            onProgress = { _state.value = _state.value.copy(finding = it) },
            onDone = { found(track, a4Hz, it) },
        )
    }

    /** The end of the search for [track]; no [map]: it failed. */
    private fun found(track: Track, a4Hz: Float, map: PitchMap?) {
        val s = _state.value.copy(finding = null)
        if (map == null) {
            _state.value = s.copy(problem = TracksProblem.SoundGone(track.recording.name))
            return
        }
        _state.value = s.copy(pitchMaps = s.pitchMaps + (track.recording.file to map))
        correct(track, map, a4Hz)
    }

    /** One step that gives [track] an autotune, if there is a note to correct. */
    private fun correct(track: Track, map: PitchMap, a4Hz: Float) {
        if (map.clarity != Clarity.None) {
            alter(track.id) { it.copy(autotune = Autotune(a4Hz = a4Hz)) }
        }
    }

    /** A change of the autotune of the current track, if it has one. */
    private fun tune(change: (Autotune) -> Autotune) {
        val id = _state.value.currentId ?: return
        if (ready() != null) {
            endToolForEdit()
        }
        alter(id) { track -> track.autotune?.let { track.copy(autotune = change(it)) } ?: track }
    }

    /** One step, if [change] of the chosen notes gives another autotune. Nothing if they cannot change. */
    private fun correctByHand(change: (notes: Set<Int>, track: Track, map: PitchMap) -> Autotune?) {
        val s = _state.value
        if (!s.notesCanChange) {
            return
        }
        val track = checkNotNull(s.current)
        val map = checkNotNull(s.pitchMaps.of(track))
        val autotune = change(NoteBars.chosen(NoteBars.of(track, map), s.selection), track, map) ?: return
        // More could not be saved: a file of a project has a limit.
        if (autotune.fixes.size > MAX_FIXES) {
            return
        }
        alter(track.id) { it.copy(autotune = autotune) }
    }

    /** For a track with an autotune whose notes a search could not give. */
    private fun searchAgain(track: Track) {
        unsearchable.remove(track.recording.file)
        searchNotes()
    }

    /**
     * A window opened from a file has autotunes without their notes (ADR 0014: a track whose autotune is on has its
     * map): they are searched, and until then the window is not ready. A take gives the search up, and this is called
     * again when it ends. Nothing while another search runs.
     */
    private fun searchNotes() {
        if (_state.value.finding == null) {
            toSearch = unsearched().size
            searchNext()
        }
    }

    /** One track of each recording to search. Not those of sounds that did not open. */
    private fun unsearched(): List<Track> {
        val s = _state.value
        if (s.blocked) {
            return emptyList()
        }
        return s.tracks
            .filter { it.autotune != null && s.pitchMaps.of(it) == null }
            .filterNot { it.recording.file in project.unopened || it.recording.file in unsearchable }
            .distinctBy { it.recording.file }
    }

    private fun searchNext() {
        val left = unsearched()
        val track = left.firstOrNull()
        if (track == null) {
            _state.value = _state.value.copy(finding = null, searchingOpened = false)
            return
        }
        pause()
        val total = maxOf(toSearch, left.size)
        val done = total - left.size
        _state.value = _state.value.copy(finding = done * 100 / total, searchingOpened = true)
        search.start(
            track,
            onProgress = { _state.value = _state.value.copy(finding = (done * 100 + it) / total) },
            onDone = { map ->
                val s = _state.value
                if (map == null) {
                    unsearchable.add(track.recording.file)
                    _state.value = s.copy(problem = TracksProblem.SoundGone(track.recording.name))
                } else {
                    _state.value = s.copy(pitchMaps = s.pitchMaps + (track.recording.file to map))
                }
                searchNext()
            },
        )
    }

    private fun close() {
        // The picker closes with the window.
        if (_state.value.picked != null) {
            cancelImport()
        }
        search.cancel()
        matchTool.close()
        unsearchable.clear()
        player.close()
        // It keeps the edits and the peaks of the sound it was opened on.
        repeatTool.close()
        volumeTool.close()
        number++
        history.clear()
        shapeEdits.clear()
        reading = emptyList()
        exported = null
        val touched = project.reset()
        _state.value = TracksState(blocked = _state.value.blocked, hasProjects = projects != null)
        _cursor.value = 0
        updateUsed()
        project.protect()
        // After whatever was asked of the audio-control thread for this window.
        scope.launch(engineDispatcher) {
            player.deletePreview()
            project.tidy(touched)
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
        // What a save before this opening said.
        val said = _state.value
        val blocked = said.blocked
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
            savedAs = said.savedAs,
            problem = said.problem,
        )
        updateUsed()
        project.protect()
    }

    /** Adds one step of tracks for those of [recordings] that can be read. */
    private fun addTracks(recordings: List<Recording>) {
        endToolForEdit()
        reading = recordings.map { it.file }
        _state.value = cleared(_state.value).copy(busy = true)
        updateUsed()
        val mine = number
        val closed = project.unopened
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
        _state.value =
            if (gone) s.copy(problem = TracksProblem.SoundGone(track.recording.name), savedAs = null) else s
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
            EditKind.FadeIn, EditKind.FadeOut, EditKind.Repeat, EditKind.Volume -> timeOf(altered, range.first)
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
        // A change of length too: an edit, another tempo, or the sound of before *Save this sound* at a tempo.
        // A Match changes tracks that are not the current one, and may only move them: a whole view stays whole.
        val anEdit = step.use is MatchUse || step.tracks.any { then ->
            s.tracks.find { it.id == then.id }?.let {
                it.edits != then.edits || it.tempo != then.tempo || it.evening != then.evening ||
                    it.sections != then.sections ||
                    it.recordedFrames != then.recordedFrames
            } == true
        }
        var view = if (anEdit) viewOf(s, whole) else Viewport.moveTo(s.view, s.view.first, whole)
        view = showing(view, current, whole)
        // With the Tempo tool there is no selection, also not that of a step.
        val selection = step.selection.takeUnless { s.tool == Tool.Tempo }
        selection?.let {
            _cursor.value = timeOf(current, it.first)
            view = Viewport.showing(view, _cursor.value, whole)
        }
        project.restore(step.sounds)
        publish(
            cleared(s).copy(
                tracks = step.tracks,
                projectSounds = project.sounds,
                byHand = step.byHand,
                sectionsByHand = step.sectionsByHand,
                currentId = current.id,
                selection = selection,
                shapes = peaks,
                view = view,
                undoable = !history.isEmpty,
                problem = gone?.let { TracksProblem.SoundGone(it) },
            ),
        )
        if (_state.value.tool == Tool.Volume) {
            volumeTool.undone()
        }
        searchNotes()
    }

    /** The cursor follows the sound, and the view with it unless it was scrolled away. */
    private fun follow(ticks: Long) {
        val s = _state.value
        val leaves = heldWithCursor == null && s.playing && _cursor.value in s.view.first..s.view.end
        // The sound still heard can be longer than the time line became.
        _cursor.value = ticks.coerceIn(0, s.whole)
        if (leaves) {
            turnPage()
        }
    }

    /** The view goes to the page the cursor is on. */
    private fun turnPage() {
        val s = _state.value
        val view = Viewport.following(s.view, _cursor.value, s.whole)
        if (view != s.view) {
            _state.value = s.copy(view = view)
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
                project.protect()
            } else {
                val problem = gone?.let { TracksProblem.SoundGone(it) } ?: TracksProblem.NotSaved
                _state.value = s.copy(problem = problem)
            }
        }
    }

    /** What the last save said, once the list of the first screen does something else. */
    fun clearMessage() {
        _state.value = _state.value.copy(savedAs = null, problem = null)
    }
}

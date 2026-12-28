package com.muffledduck.app.tracks

import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.Gain
import com.muffledduck.app.model.MAX_EDITS
import com.muffledduck.app.model.MAX_GAINS
import com.muffledduck.app.record.Recording
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** What one change goes from and to, in dB: [VolumeState.changedBy] stays within them. */
const val LOWEST_CHANGE_DB = -30
const val HIGHEST_CHANGE_DB = 18

/** [Gain] counts in hundredths of dB. */
private const val PER_DB = 100

/** In dB: a sound this near the shared volume is left as it is. */
private const val NEAR_ENOUGH = 0.25f

/** In dB: shown for a sound that volume after volume has brought to no volume, down or beyond any number. */
private const val NOTHING = -200f

/**
 * The Volume tool while it is open. [sounds] are frames of the current track's edited sound, [volumes] theirs as they
 * are now, in dB, and [shared] that of the opening, which Even out brings them to; null without any sound.
 * [changedBy]: the dB of minus, plus and drag since the part was selected. [notAllTheWay]: the sounds that the last
 * Even out could not bring to [shared]. [unreadable]: the file cannot be read, so nothing can be changed.
 * [givenUp]: a take stopped the search, which is made after it: the sounds are not known yet. [selected]: the volume of
 * the selection as one sound; null without a selection or a shared volume, or for a part with no volume. [silent]: the
 * selection has no volume, so there is nothing to even out; it can still be changed.
 */
data class VolumeState(
    val finding: Boolean,
    val sounds: List<FrameRange>,
    val volumes: List<Float>,
    val shared: Float?,
    val changedBy: Int,
    val notAllTheWay: Int,
    val unreadable: Boolean = false,
    val givenUp: Boolean = false,
    val selected: Float? = null,
    val silent: Boolean = false,
)

/** What a release of a drag would make of the current track: its [shape], and the [volume] of the tool. */
class VolumePreview(val shape: FloatArray, val volume: VolumeState)

/**
 * Finds the sounds of the current track and changes their volume, or that of the selection (ADR 0017, "The tool"). The
 * sounds are found when it opens, from the energies of the edited sound, and every volume after a change is worked
 * out from those, in memory. Each change is an edit; those of minus, plus and drag on the same part are one edit and
 * one step. It stays open until the controller closes it.
 *
 * Called on the main thread; [scope] is a main-thread scope. The energies are read and the sounds found on
 * [engineDispatcher] (audio-control), and posted back with [postToMain]: what was asked before the tool closed or
 * began anew is recognized by a number and ignored.
 */
internal class VolumeTool(
    private val window: ToolWindow,
    private val engine: TrackEngine,
    private val scope: CoroutineScope,
    private val engineDispatcher: CoroutineDispatcher,
    private val postToMain: (() -> Unit) -> Unit,
    private val log: (String) -> Unit,
) {
    /** The sound when the sounds were found. [file] follows the copy that a save makes of it. */
    private class Opening(
        val trackId: Int,
        var file: File,
        val edits: List<Edit>,
        val loudness: Loudness,
        val sounds: List<FrameRange>,
        val shared: Float?,
    )

    /** What the step of the changes of one part is known by; [number] tells two selections of a range apart. */
    private data class VolumeUse(val trackId: Int, val range: FrameRange, val number: Int)

    /** The edit of minus, plus and drag: [db] on the part of [use], after [edits], whose shape is [peaks]. */
    private class Own(val use: VolumeUse, val edits: List<Edit>, val peaks: FloatArray, var db: Int)

    /** Null: the sounds are not known, so nothing can be changed. */
    private var opening: Opening? = null

    /** Null: the selection has not been changed since it was made. */
    private var own: Own? = null

    private var uses = 0

    /** A take stopped the search: it is made again after it. */
    private var givenUp = false

    /** Counts the searches and what gives them up. */
    @Volatile private var wish = 0

    /** Opens the tool on the current track, or begins it anew: the sounds are found again. Playback pauses. */
    fun open() {
        val s = window.state
        val track = s.current ?: return
        window.pause()
        forget()
        val mine = wish
        val file = track.recording.file
        val closed = file in s.unopened
        if (s.blocked) {
            // No file is read during a take.
            givenUp = true
            show()
            return
        }
        show(finding = true)
        scope.launch(engineDispatcher) {
            if (mine != wish) {
                return@launch
            }
            val found = if (closed) null else find(track)
            postToMain {
                if (mine == wish) {
                    searched(track, found)
                }
            }
        }
    }

    /** The part selected is another one, or none. */
    fun selected() {
        own = null
        if (opening != null) {
            show()
        }
    }

    /** [db] more on the selection, as far as one change goes; at 0 dB its edit goes, with its step. */
    fun change(db: Int) {
        val change = wanted(db) ?: return
        val mine = change.own
        uses = mine.use.number
        mine.db = change.total
        own = mine
        put(change.track, mine.edits, mine.peaks, change.gains, mine.use, notAllTheWay = 0)
    }

    /**
     * What [change] of [db] would give, worked out the same way; only the sounds that the selection touches are
     * measured again. Nothing is changed. Null: it would change nothing.
     */
    fun preview(db: Int): VolumePreview? {
        val change = wanted(db) ?: return null
        val open = opening ?: return null
        val shown = window.state.volume ?: return null
        val part = change.own.use.range
        val after = SoundFinder.changed(now(open, change.track.copy(edits = change.own.edits)), change.gains)
        val volumes = shown.sounds.zip(shown.volumes) { sound, at ->
            if (sound.first < part.end && sound.end > part.first) SoundFinder.volume(after, sound) ?: NOTHING else at
        }
        val shape = if (change.gains.isEmpty()) change.own.peaks else Shapes.louder(change.own.peaks, change.gains)
        val heard = SoundFinder.volume(after, part)
        return VolumePreview(
            shape,
            shown.copy(
                volumes = volumes, changedBy = change.total, notAllTheWay = 0,
                selected = heard.takeIf { open.shared != null }, silent = heard == null,
            ),
        )
    }

    /** A change of the selection: [own] as it is before it, and [total], its dB after it, with their [gains]. */
    private class Change(val track: Track, val own: Own, val total: Int, val gains: List<Gain>)

    /** What [db] more on the selection comes to; null: nothing. */
    private fun wanted(db: Int): Change? {
        val (_, track, s) = usable() ?: return null
        val range = s.selection ?: return null
        val mine = own ?: Own(VolumeUse(track.id, range, uses + 1), track.edits, s.shapes.getValue(track.id), 0)
        // Bounded before it is added: any number can be asked.
        val total = (mine.db + db.coerceIn(LOWEST_CHANGE_DB - HIGHEST_CHANGE_DB, HIGHEST_CHANGE_DB - LOWEST_CHANGE_DB))
            .coerceIn(LOWEST_CHANGE_DB, HIGHEST_CHANGE_DB)
        if (total == mine.db || (total != 0 && !fits(mine.edits, 1))) {
            return null
        }
        val gains = if (total == 0) emptyList() else listOf(Gain(range, total * PER_DB))
        return Change(track, mine, total, gains)
    }

    /**
     * Evens out each sound whose middle is in the selection, if there are two or more; otherwise the selection, as one
     * sound. One step.
     */
    fun evenOut() {
        val (open, _, s) = usable() ?: return
        val selection = s.selection ?: return
        val inside = open.sounds.filter { (it.first + it.end) / 2 in selection.first until selection.end }
        even(if (inside.size >= 2) inside else listOf(selection))
    }

    /** Evens out every sound, if there are two or more. One step. */
    fun evenOutAll() {
        val (open, _, _) = usable() ?: return
        if (open.sounds.size >= 2) {
            even(open.sounds)
        }
    }

    /**
     * After an Undo: if the current track is still that of the opening, with its edits and more volumes only, the
     * volumes are worked out again. Otherwise it is as an opening.
     */
    fun undone() {
        val open = opening
        val track = window.state.current ?: return
        own = null
        if (open != null && open.trackId == track.id && open.file == track.recording.file &&
            track.edits.take(open.edits.size) == open.edits
        ) {
            show()
        } else {
            open()
        }
    }

    /** A save gave the sounds the copies [files]: the sound of the opening is the same in its copy. */
    fun moved(files: Map<File, Recording>) {
        val open = opening ?: return
        files[open.file]?.let { open.file = it.file }
    }

    /** A take gives a search up, and it is made once the take ends. */
    fun blocked(value: Boolean) {
        if (value && window.state.volume?.finding == true) {
            wish++
            givenUp = true
            show()
        } else if (!value && givenUp) {
            open()
        }
    }

    /** Closes the tool; what it did stays. */
    fun close() {
        forget()
        val s = window.state
        window.show(s.copy(tool = s.tool.takeUnless { it == Tool.Volume }, volume = null))
    }

    private fun forget() {
        wish++
        opening = null
        own = null
        givenUp = false
    }

    /** The opening, the track and the state; null until the sounds are found, and while the window is not ready. */
    private fun usable(): Triple<Opening, Track, TracksState>? {
        val s = window.state
        if (!s.ready) {
            return null
        }
        return Triple(opening ?: return null, s.current ?: return null, s)
    }

    /** Engine thread. Null: the file cannot be read, or is not what [track] was made of. */
    private fun find(track: Track): Opening? {
        val loudness = engine.loudness(track.recording.file, track.edits)
            ?.takeIf { it.sampleRate == track.sampleRate && it.powers.size.toLong() == blocks(it, track.numFrames) }
            ?: return null
        val sounds = SoundFinder.sounds(loudness, track.numFrames)
        val shared = SoundFinder.shared(sounds.mapNotNull { SoundFinder.volume(loudness, it) })
        return Opening(track.id, track.recording.file, track.edits, loudness, sounds, shared)
    }

    /** The blocks of a sound of [numFrames] frames; the last one may be shorter. */
    private fun blocks(loudness: Loudness, numFrames: Long): Long =
        (numFrames + loudness.blockFrames - 1) / loudness.blockFrames

    private fun searched(track: Track, found: Opening?) {
        if (found == null) {
            log("tracks: the sounds cannot be found")
            window.show(window.state.copy(problem = TracksProblem.SoundGone(track.recording.name), savedAs = null))
        }
        opening = found
        show()
    }

    /** What the tool shows of the current track: nothing while [finding], or without an opening. */
    private fun show(finding: Boolean = false, notAllTheWay: Int = 0) {
        val s = window.state
        val open = opening
        val track = s.current
        val volume = if (open == null || track == null) {
            val unreadable = !finding && !givenUp
            VolumeState(finding, emptyList(), emptyList(), null, 0, 0, unreadable, givenUp)
        } else {
            val loudness = now(open, track)
            val part = s.selection?.let { SoundFinder.volume(loudness, it) }
            VolumeState(
                false, open.sounds, volumes(loudness, open.sounds), open.shared, own?.db ?: 0, notAllTheWay,
                selected = part.takeIf { open.shared != null },
                silent = s.selection != null && part == null,
            )
        }
        window.show(s.copy(tool = Tool.Volume, volume = volume))
    }

    /** The energies of [track] as it is: those of the opening, and the volumes of the edits made since. */
    private fun now(open: Opening, track: Track): Loudness =
        SoundFinder.changed(open.loudness, track.edits.drop(open.edits.size).flatMap { it.gains })

    private fun volumes(loudness: Loudness, sounds: List<FrameRange>): List<Float> =
        sounds.map { SoundFinder.volume(loudness, it) ?: NOTHING }

    /** One step that brings each of the [ranges] to the shared volume: no edit if all are there or silent. */
    private fun even(ranges: List<FrameRange>) {
        val (open, track, s) = usable() ?: return
        val shared = open.shared ?: return
        val loudness = now(open, track)
        var notAllTheWay = 0
        val gains = ranges.mapNotNull { range ->
            val volume = SoundFinder.volume(loudness, range) ?: return@mapNotNull null
            val by = shared - volume
            if (abs(by) <= NEAR_ENOUGH) {
                return@mapNotNull null
            }
            val wanted = (by * PER_DB).roundToInt()
            val centibels = wanted.coerceIn(LOWEST_CHANGE_DB * PER_DB, HIGHEST_CHANGE_DB * PER_DB)
            if (centibels != wanted) {
                notAllTheWay++
            }
            Gain(range, centibels)
        }
        if (gains.isNotEmpty() && !fits(track.edits, gains.size)) {
            return
        }
        if (gains.isEmpty()) {
            // Nothing is changed: a change of the selection goes on.
            show()
        } else {
            own = null
            put(track, track.edits, s.shapes.getValue(track.id), gains, use = null, notAllTheWay)
        }
    }

    /** One more edit, of [gains] gains, can follow [edits]. */
    private fun fits(edits: List<Edit>, gains: Int): Boolean =
        edits.size < MAX_EDITS && edits.sumOf { it.gains.size } + gains <= MAX_GAINS

    /** The track gets [edits] and, if there are [gains], their edit: [peaks] are the shape after [edits]. */
    private fun put(
        track: Track,
        edits: List<Edit>,
        peaks: FloatArray,
        gains: List<Gain>,
        use: Any?,
        notAllTheWay: Int,
    ) {
        val s = window.state
        val next = if (gains.isEmpty()) {
            track.copy(edits = edits)
        } else {
            val range = FrameRange(gains.first().range.first, gains.last().range.end)
            track.copy(edits = edits + Edit(EditKind.Volume, range, gains = gains))
        }
        val shape = if (gains.isEmpty()) peaks else Shapes.louder(peaks, gains)
        window.change(listOf(Changed(next, shape)), s.selection, s.view, use)
        show(notAllTheWay = notAllTheWay)
    }
}

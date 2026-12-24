package com.muffledduck.app.edit

enum class EditPhase { Opening, Unavailable, Ready, Saving }

enum class EditProblem { CannotPlay, NotSaved }

/** Everything the editor shows. Positions are frames of the edited sound. */
data class EditState(
    val name: String,
    val phase: EditPhase = EditPhase.Opening,
    val sampleRate: Int,
    val numFrames: Long,
    val minFrames: Long,
    /** One value for 64 frames. */
    val peaks: FloatArray,
    /** What the peaks are drawn times: min(20, 1 / loudest), set on opening. */
    val scale: Float,
    val cursor: Long,
    val selection: FrameRange?,
    /** The visible part. */
    val view: FrameRange,
    /** How many edits can be undone. */
    val edits: Int,
    /** An edit, an undo or a save is being worked out. */
    val busy: Boolean,
    /** From the tap on play, the preparation of the sound included. */
    val playing: Boolean,
    val problem: EditProblem?,
    val askingToDiscard: Boolean,
    /** A take runs: nothing can be changed or played. */
    val blocked: Boolean = false,
) {
    private val ready: Boolean get() = phase == EditPhase.Ready && !busy && !blocked

    val canTrim: Boolean
        get() = ready && selection != null && selection != FrameRange(0, numFrames)

    val canCut: Boolean
        get() = ready && selection != null && numFrames - (selection.end - selection.first) >= minFrames

    val canFade: Boolean get() = ready && selection != null
    val canUndo: Boolean get() = ready && edits > 0
    val canSave: Boolean get() = ready && edits > 0
}

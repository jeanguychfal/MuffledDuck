package com.muffledduck.app.tracks

import com.muffledduck.app.model.FrameRange

/** A track as a tool leaves it, and the [peaks] of its sound; null: the same shape. */
internal class Changed(val track: Track, val peaks: FloatArray?)

/** What a tool needs of TracksController (ADR 0016). Main thread. */
internal interface ToolWindow {
    val state: TracksState

    /** One step of [use], for all the [changed] tracks together. The selection and view are those given. */
    fun change(changed: List<Changed>, selection: FrameRange?, view: FrameRange, use: Any?)

    /** [state] is shown from now on: no step. */
    fun show(state: TracksState)

    fun pause()
}

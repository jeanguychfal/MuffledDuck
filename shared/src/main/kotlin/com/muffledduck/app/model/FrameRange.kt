package com.muffledduck.app.model

/** Frames of the edited sound, from [first] up to [end], without [end]. */
data class FrameRange(val first: Long, val end: Long)

/** The same order as edit::EditKind (C++). */
enum class EditKind { Trim, Cut, FadeIn, FadeOut, Repeat, Volume }

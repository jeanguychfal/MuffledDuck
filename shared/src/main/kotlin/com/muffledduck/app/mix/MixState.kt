package com.muffledduck.app.mix

import com.muffledduck.app.record.Recording

const val MAX_MIX_SOUNDS = 4

/** A recording in the mix. [peaks] and [scale] are as in EditState. */
data class MixSound(
    val id: Int,
    val recording: Recording,
    val sampleRate: Int,
    val numFrames: Long,
    val peaks: FloatArray,
    val scale: Float,
    val startCs: Long = 0,
    val levelDb: Int = 0,
    val muted: Boolean = false,
)

sealed interface MixProblem {
    data object CannotPlay : MixProblem

    data object NotSaved : MixProblem

    data class SoundGone(val name: String) : MixProblem
}

/** Everything the mix shows, but the position. */
data class MixState(
    val sounds: List<MixSound> = emptyList(),
    val selectedId: Int? = null,
    /** The list to choose a sound from is shown. */
    val choosing: Boolean = false,
    val adding: Boolean = false,
    /** Cleared by the next add, back or show. */
    val cannotAdd: Recording? = null,
    /** From the tap on play, the preparation of the sound included. */
    val playing: Boolean = false,
    val saving: Boolean = false,
    /** A take runs. */
    val blocked: Boolean = false,
    val unsaved: Boolean = false,
    val savedAs: String? = null,
    /** Rounded up; 0: not turned down. */
    val turnedDownDb: Int = 0,
    val problem: MixProblem? = null,
) {
    val ready: Boolean get() = !blocked && !saving && !adding

    /** The highest of the sounds, muted ones included; 0 without a sound. */
    val sampleRate: Int get() = sounds.maxOfOrNull { it.sampleRate } ?: 0

    /** The end of the last sound that is not muted; 0: none. */
    val lengthMs: Long
        get() = 10 * (
            sounds.filterNot { it.muted }
                .maxOfOrNull { it.startCs + MixTime.lengthCs(it.numFrames, it.sampleRate) } ?: 0
            )

    val canPlay: Boolean get() = ready && lengthMs > 0
    val canSave: Boolean get() = canPlay && unsaved
    val canAdd: Boolean get() = ready && sounds.size < MAX_MIX_SOUNDS
}

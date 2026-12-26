package com.muffledduck.app.tracks

import java.io.File

/** The plans that are kept: enough for eight tracks and another tempo of each. */
private const val KEPT = 16

/**
 * The splices of the sounds that were planned last (ADR 0018): making them is most of the work of a tempo. A plan is
 * `until`, then `at`, `shift` and `match` of each splice, as TrackJni.cpp takes and gives it; it can be incomplete.
 * Only for speed: nothing is saved. Any thread.
 */
internal class SplicePlans {
    /** What a plan depends on: the sound and the tempo. [modified]: a name can be given to another file. */
    private data class Key(
        val file: File,
        val modified: Long,
        val sampleRate: Int,
        val recordedFrames: Long,
        val edits: List<Edit>,
        val tuning: Tuning?,
        val tempo: Int,
    )

    /** The one used longest ago is the first. */
    private val plans = LinkedHashMap<Key, DoubleArray>(KEPT, 0.75f, true)
    private val lock = Any()

    fun of(part: MixPart): DoubleArray? {
        val key = keyOf(part)
        return synchronized(lock) { plans[key] }
    }

    /** The more complete of this plan and the one that is kept stays. */
    fun keep(part: MixPart, plan: DoubleArray) {
        if (plan.isEmpty() || !(plan[0] > 0)) {
            return
        }
        val key = keyOf(part)
        synchronized(lock) {
            val kept = plans[key]
            if (kept == null || plan[0] > kept[0]) {
                plans[key] = plan
            }
            if (plans.size > KEPT) {
                plans.remove(plans.keys.first())
            }
        }
    }

    private fun keyOf(part: MixPart) = Key(
        part.file, part.file.lastModified(), part.sampleRate, part.recordedFrames, part.edits, part.tuning, part.tempo,
    )
}

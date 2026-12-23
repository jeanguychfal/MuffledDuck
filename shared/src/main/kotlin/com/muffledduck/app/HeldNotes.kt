package com.muffledduck.app

/**
 * Which keys each finger holds, for a one-voice instrument: the note that sounds is the one
 * pressed last ("last-note priority"). Releasing it falls back to a key that is still held,
 * and releasing every key gives silence (null).
 */
class HeldNotes {
    // Insertion order = press order: the last entry is the newest press.
    private val byPointer = LinkedHashMap<Int, Note>()

    val held: Set<Note>
        get() = byPointer.values.toSet()

    val sounding: Note?
        get() = byPointer.values.lastOrNull()

    /** A finger touched or slid onto [note] (null: it is now off the keyboard). */
    fun set(pointerId: Int, note: Note?) {
        if (byPointer[pointerId] == note) {
            return
        }
        byPointer.remove(pointerId)
        if (note != null) {
            byPointer[pointerId] = note
        }
    }

    fun release(pointerId: Int) {
        byPointer.remove(pointerId)
    }

    fun releaseAll() {
        byPointer.clear()
    }
}

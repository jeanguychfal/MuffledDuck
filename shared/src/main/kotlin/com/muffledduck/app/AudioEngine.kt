package com.muffledduck.app

/**
 * What the UI needs from an audio engine. The UI depends on this interface,
 * not on the JNI implementation, so it can be tested with a fake.
 */
interface AudioEngine : AutoCloseable {
    /** Opens the audio output, silent until [noteOn]. Returns false if it could not be opened. */
    fun start(): Boolean
    fun stop()

    /** Makes the tone audible (with a short fade in, so no click). */
    fun noteOn()

    /** Silences the tone (with a short fade out). The output stays open. */
    fun noteOff()
    fun setGainDb(db: Float)
    fun setToneHz(hz: Float)
}

package com.muffledduck.app

/**
 * What the UI needs from an audio engine. The UI depends on this interface,
 * not on the JNI implementation, so it can be tested with a fake.
 */
interface AudioEngine : AutoCloseable {
    /** Starts playback. Returns false if the audio output could not be opened. */
    fun start(): Boolean
    fun stop()
    fun setGainDb(db: Float)
    fun setToneHz(hz: Float)
}

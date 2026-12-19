package com.muffledduck.app

/** AudioEngine backed by the C++ engine (Oboe + the MuffledDuck plugin chain). */
class NativeAudioEngine : AudioEngine {
    private var handle: Long = nativeCreate()

    override fun start(): Boolean = handle != 0L && nativeStart(handle)

    override fun stop() {
        if (handle != 0L) nativeStop(handle)
    }

    override fun noteOn() {
        if (handle != 0L) nativeSetToneOn(handle, true)
    }

    override fun noteOff() {
        if (handle != 0L) nativeSetToneOn(handle, false)
    }

    override fun setGainDb(db: Float) {
        if (handle != 0L) nativeSetGainDb(handle, db)
    }

    override fun setToneHz(hz: Float) {
        if (handle != 0L) nativeSetToneHz(handle, hz)
    }

    override fun close() {
        if (handle != 0L) {
            nativeDestroy(handle)
            handle = 0L
        }
    }

    private companion object {
        init {
            System.loadLibrary("muffledduck_jni")
        }

        @JvmStatic external fun nativeCreate(): Long
        @JvmStatic external fun nativeDestroy(handle: Long)
        @JvmStatic external fun nativeStart(handle: Long): Boolean
        @JvmStatic external fun nativeStop(handle: Long)
        @JvmStatic external fun nativeSetGainDb(handle: Long, db: Float)
        @JvmStatic external fun nativeSetToneHz(handle: Long, hz: Float)
        @JvmStatic external fun nativeSetToneOn(handle: Long, on: Boolean)
    }
}

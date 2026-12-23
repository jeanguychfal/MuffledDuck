package com.muffledduck.app.record

/** Android: AndroidCallMonitor. Any thread. */
fun interface CallMonitor {
    fun inCall(): Boolean
}

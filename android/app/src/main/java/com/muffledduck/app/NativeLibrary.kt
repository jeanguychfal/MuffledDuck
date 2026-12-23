package com.muffledduck.app

/** Loads the native library, packaged in the APK. */
internal fun loadNativeLibrary() {
    System.loadLibrary("muffledduck_jni")
}

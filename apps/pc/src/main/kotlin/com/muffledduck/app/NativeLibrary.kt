package com.muffledduck.app

import java.io.File

/**
 * Loads the native library by its full path (ADR 0007), so that no search path is involved. The packaged app has it in
 * its resources folder; tests name its folder in the system property md.native.dir.
 */
internal fun loadNativeLibrary() {
    val folder = checkNotNull(
        System.getProperty("md.native.dir") ?: System.getProperty("compose.application.resources.dir"),
    ) { "no folder for the native library: md.native.dir and compose.application.resources.dir are not set" }
    System.load(File(folder, System.mapLibraryName("muffledduck_jni")).absolutePath)
}

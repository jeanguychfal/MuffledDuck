package com.muffledduck.app.pc

import java.io.File

private const val NAME = "MuffledDuck"

/** Where the app writes: [data] for the settings, the log and the lock, [recordings] for the takes. */
internal data class PcDirectories(val data: File, val recordings: File)

/** The data folder alone (ADR 0007), which needs no native library. [replacement] is `--data`. */
internal fun pcDataFolder(
    replacement: File?,
    windows: Boolean = System.getProperty("os.name").startsWith("Windows"),
    localAppData: String? = System.getenv("LOCALAPPDATA"),
    home: File = File(System.getProperty("user.home")),
): File {
    if (replacement != null) {
        return replacement.absoluteFile
    }
    val appData = if (windows) {
        localAppData?.let { File(it) } ?: File(home, "AppData/Local")
    } else {
        File(home, ".local/share")
    }
    return File(appData, NAME)
}

/**
 * The user's folders, or both inside [replacement]. [musicFolder] is the system's, null on Linux. Neither folder is
 * created here: an access refused shows when a take cannot start.
 */
internal fun pcDirectories(
    replacement: File?,
    windows: Boolean = System.getProperty("os.name").startsWith("Windows"),
    localAppData: String? = System.getenv("LOCALAPPDATA"),
    home: File = File(System.getProperty("user.home")),
    musicFolder: () -> String? = { PcNative.musicFolder()?.toString(Charsets.UTF_8) },
): PcDirectories {
    val data = pcDataFolder(replacement, windows, localAppData, home)
    if (replacement != null) {
        return PcDirectories(data, File(data, "recordings"))
    }
    val music = musicFolder()?.let { File(it) } ?: File(home, "Music")
    return PcDirectories(data, File(music, NAME))
}

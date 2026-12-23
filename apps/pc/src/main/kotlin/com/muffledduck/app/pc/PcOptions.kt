package com.muffledduck.app.pc

import java.io.File

private const val DEFAULT_REPORT_SECONDS = 12

/** The command line, for CI, like the phone's launch extras (ADR 0007). */
internal data class PcOptions(
    /** `--tool <id>`: the tab that opens. */
    val tool: String? = null,
    /** `--test-tone <Hz>`: analyzed instead of the microphone. */
    val testToneHz: Float? = null,
    /** `--data <folder>`: holds the settings, the log and the recordings, instead of the user's folders. */
    val data: File? = null,
    /** `--record`: a take starts with the app. */
    val record: Boolean = false,
    /** `--report <folder>`: writes what it measured there, then closes. */
    val report: File? = null,
    /** `--seconds <n>`: how long the app runs before the report. */
    val seconds: Int = DEFAULT_REPORT_SECONDS,
    /** For the log, which does not exist yet. Never with what was typed: it may be a path. */
    val problems: List<String> = emptyList(),
) {
    companion object {
        fun parse(args: Array<String>): PcOptions {
            var options = PcOptions()
            val problems = mutableListOf<String>()
            var index = 0
            while (index < args.size) {
                val name = args[index++]
                if (name == "--record") {
                    options = options.copy(record = true)
                    continue
                }
                if (name !in listOf("--tool", "--test-tone", "--data", "--report", "--seconds")) {
                    problems.add("unknown argument on the command line")
                    continue
                }
                val value = args.getOrNull(index++)
                if (value == null) {
                    problems.add("no value after $name")
                    continue
                }
                options = when (name) {
                    "--tool" -> options.copy(tool = value)
                    "--data" -> options.copy(data = File(value))
                    "--report" -> options.copy(report = File(value))
                    "--test-tone" -> value.toFloatOrNull()?.takeIf { it > 0f && it.isFinite() }
                        ?.let { options.copy(testToneHz = it) }
                        ?: options.also { problems.add("$name needs a frequency") }
                    else -> value.toIntOrNull()?.takeIf { it > 0 }
                        ?.let { options.copy(seconds = it) }
                        ?: options.also { problems.add("$name needs a whole number") }
                }
            }
            return options.copy(problems = problems)
        }
    }
}

/** Where the app writes: [data] for the settings and the log, [recordings] for the takes. */
internal data class PcDirectories(val data: File, val recordings: File)

/**
 * The user's folders (ADR 0007), or both inside [replacement]. [musicFolder] is the system's, null on Linux.
 */
internal fun pcDirectories(
    replacement: File?,
    windows: Boolean = System.getProperty("os.name").startsWith("Windows"),
    localAppData: String? = System.getenv("LOCALAPPDATA"),
    home: File = File(System.getProperty("user.home")),
    musicFolder: () -> String? = { PcNative.musicFolder()?.toString(Charsets.UTF_8) },
): PcDirectories {
    if (replacement != null) {
        val folder = replacement.absoluteFile
        return PcDirectories(folder, File(folder, "recordings"))
    }
    val appData = if (windows) {
        localAppData?.let { File(it) } ?: File(home, "AppData/Local")
    } else {
        File(home, ".local/share")
    }
    val music = musicFolder()?.let { File(it) } ?: File(home, "Music")
    return PcDirectories(File(appData, "MuffledDuck"), File(music, "MuffledDuck"))
}

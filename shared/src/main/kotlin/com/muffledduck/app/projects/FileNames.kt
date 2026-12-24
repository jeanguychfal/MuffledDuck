package com.muffledduck.app.projects

import com.muffledduck.app.record.NameProblem
import com.muffledduck.app.record.RecordingNames
import java.util.Locale

/** Pure functions: the names of projects and of their files (ADR 0015). */
object FileNames {
    private const val EXTENSION = ".wav"
    private const val LONGEST = 255
    private const val UNNAMED = "sound"

    /** Names that Windows keeps for itself, also with an ending. */
    private val reserved: Set<String> =
        setOf("CON", "PRN", "AUX", "NUL") + (0..9).flatMap { listOf("COM$it", "LPT$it") }

    /** What is wrong with [projectName] once cleaned, or null. [others] are the names that are taken. */
    fun problem(projectName: String, others: Collection<String>): NameProblem? {
        val problem = RecordingNames.problem(projectName, others)
        val name = RecordingNames.clean(projectName)
        return when {
            problem == NameProblem.Empty || problem == NameProblem.Forbidden -> problem
            name.any { it.isISOControl() } -> NameProblem.Forbidden
            isReserved(name) -> NameProblem.Reserved
            else -> problem
        }
    }

    /**
     * The file of the sound shown as [shownName], with ".wav": a plain name that no entry of [taken] has, ignoring
     * case. [taken] are the names of all files of the folder.
     */
    fun forSound(shownName: String, taken: Collection<String>): String {
        val replaced = shownName
            .map { if (it in RecordingNames.FORBIDDEN_CHARACTERS || it.isISOControl()) '-' else it }
            .joinToString("")
        var name = cut(replaced.trimStart(::isBlankOrDot))
        if (isReserved(name)) {
            val end = reservedPart(name).length
            name = cut(name.substring(0, end) + "_" + name.substring(end))
        }
        val names = taken.filter { it.endsWith(EXTENSION, ignoreCase = true) }.map { it.dropLast(EXTENSION.length) }
        return RecordingNames.firstFree(name.ifEmpty { UNNAMED }, names) + EXTENSION
    }

    /** True if [file] names a WAV file of the folder that it is put in, and nothing elsewhere. */
    fun isPlain(file: String): Boolean =
        file.length > EXTENSION.length && file.endsWith(EXTENSION, ignoreCase = true) && isSegment(file) &&
            !isReserved(file)

    /** True if [name] is one entry of a folder, not "." or "..", and not hidden. */
    internal fun isSegment(name: String): Boolean =
        name.length in 1..LONGEST && !name.startsWith('.') &&
            name.none { it == '/' || it == '\\' || it == ':' || it.isISOControl() }

    /** What Windows looks at: the part before the first dot, without the spaces at its end. */
    private fun reservedPart(name: String): String = name.substringBefore('.').trimEnd(' ')

    private fun isReserved(name: String): Boolean = reservedPart(name).uppercase(Locale.ROOT) in reserved

    /** At most as long as the name of a recording, without white space or a dot at the end. */
    private fun cut(name: String): String =
        RecordingNames.shortened(name, RecordingNames.MAX_LENGTH).trimEnd(::isBlankOrDot)

    private fun isBlankOrDot(character: Char): Boolean = character.isWhitespace() || character == '.'
}

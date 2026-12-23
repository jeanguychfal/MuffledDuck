package com.muffledduck.app.record

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Why a typed name cannot be used. */
enum class NameProblem { Empty, Forbidden, AlreadyUsed }

/** Pure functions: the naming rules of the design. */
object RecordingNames {
    const val MAX_LENGTH = 60

    private const val FORBIDDEN_CHARACTERS = "/\\:*?\"<>|"
    private val defaultFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm.ss", Locale.ROOT)

    /** The date and time of [start], with " (2)", " (3)"... if a name of [taken] already has it. */
    fun defaultName(start: LocalDateTime, taken: Collection<String>): String =
        firstFree(defaultFormat.format(start), taken)

    /** [name], or the first of "name (2)", "name (3)"... that no name of [taken] has, ignoring case. */
    internal fun firstFree(name: String, taken: Collection<String>): String {
        var candidate = name
        var number = 1
        while (isUsed(candidate, taken)) {
            number++
            candidate = "$name ($number)"
        }
        return candidate
    }

    /** Removes the spaces at both ends and a typed ".wav". */
    fun clean(typed: String): String {
        val trimmed = typed.trim()
        return if (trimmed.endsWith(".wav", ignoreCase = true)) trimmed.dropLast(4).trim() else trimmed
    }

    /** What is wrong with [typed] once cleaned, or null. [others] are the names of the other recordings. */
    fun problem(typed: String, others: Collection<String>): NameProblem? {
        val name = clean(typed)
        return when {
            name.isEmpty() -> NameProblem.Empty
            name.any { it in FORBIDDEN_CHARACTERS } || name.startsWith('.') || name.endsWith('.') -> NameProblem.Forbidden
            isUsed(name, others) -> NameProblem.AlreadyUsed
            else -> null
        }
    }

    private fun isUsed(name: String, names: Collection<String>): Boolean =
        names.any { it.equals(name, ignoreCase = true) }
}

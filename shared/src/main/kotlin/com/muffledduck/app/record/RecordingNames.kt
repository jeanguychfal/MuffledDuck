package com.muffledduck.app.record

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Why a typed name cannot be used. */
/** [Reserved]: a name that Windows keeps for itself, refused for projects only (ADR 0015). */
enum class NameProblem { Empty, Forbidden, AlreadyUsed, Reserved }

/** Pure functions: the naming rules of the design. */
object RecordingNames {
    const val MAX_LENGTH = 60

    private const val JOINER = 0x200D
    private val VARIATIONS = 0xFE00..0xFE0F
    private val SKIN_TONES = 0x1F3FB..0x1F3FF
    private val TAGS = 0xE0020..0xE007F
    private val FLAG_LETTERS = 0x1F1E6..0x1F1FF

    private const val IMPORTED = "Imported sound"
    private const val LONGEST_ENDING = 5
    internal const val FORBIDDEN_CHARACTERS = "/\\:*?\"<>|"
    private val editedEnding = Regex(""" edited( \(\d+\))?$""")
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

    /**
     * The name of an edited copy of [name]: "name edited", or "name edited (2)", (3)... so that no name of [taken]
     * has it. A copy of a copy does not say "edited" twice, and the first part is shortened to fit [MAX_LENGTH].
     */
    fun edited(name: String, taken: Collection<String>): String {
        val base = name.replace(editedEnding, "")
        var number = 1
        while (true) {
            val ending = if (number == 1) " edited" else " edited ($number)"
            val candidate = (shortened(base, MAX_LENGTH - ending.length).trimEnd() + ending).trimStart()
            if (!isUsed(candidate, taken)) {
                return candidate
            }
            number++
        }
    }

    /**
     * The name proposed for an export: "Mix" for several tracks, which have no [name], and otherwise the edited copy
     * of [name]. No name of [others] has it.
     */
    fun forExport(name: String?, others: Collection<String>): String =
        if (name == null) firstFree("Mix", others) else edited(name, others)

    /**
     * The name of a recording imported from a file called [fileName], which may be taken: without the ending, with "-"
     * for what a name cannot hold, without white space and dots at its ends, cut to [MAX_LENGTH]. "Imported sound" if
     * nothing is left.
     */
    fun imported(fileName: String?): String {
        val named = withoutEnding(fileName.orEmpty())
            .map { if (it in FORBIDDEN_CHARACTERS || it.isISOControl()) '-' else it }
            .joinToString("")
            .trim(::isBlankOrDot)
        // The cut can leave a space or a dot at the end.
        return shortened(named, MAX_LENGTH).trimEnd(::isBlankOrDot).ifEmpty { IMPORTED }
    }

    /** An ending has 1 to 5 letters or digits, with a letter: the seconds of "14.30.05" are none. */
    private fun withoutEnding(fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        val ending = fileName.substring(dot + 1)
        val isEnding = dot >= 0 && ending.length in 1..LONGEST_ENDING &&
            ending.all { it.isLetterOrDigit() } && ending.any { it.isLetter() }
        return if (isEnding) fileName.substring(0, dot) else fileName
    }

    /** Every white space of Unicode: Kotlin's isWhitespace has those that do not break a line too, unlike Java's. */
    private fun isBlankOrDot(character: Char): Boolean = character.isWhitespace() || character == '.'

    /** At most [length] characters of [name], without cutting a character in two, an emoji of several included. */
    internal fun shortened(name: String, length: Int): String {
        if (name.length <= length) {
            return name
        }
        var end = length
        while (end > 0 && joins(name, end)) {
            end--
        }
        return name.substring(0, end)
    }

    /** True if [name] cannot be cut before [index]. Android's and Java's BreakIterator do not agree on emoji. */
    private fun joins(name: String, index: Int): Boolean {
        if (name[index].isLowSurrogate() && name[index - 1].isHighSurrogate()) {
            return true
        }
        val next = name.codePointAt(index)
        val previous = name.codePointBefore(index)
        val type = Character.getType(next)
        return next == JOINER || previous == JOINER ||
            next in VARIATIONS || next in SKIN_TONES || next in TAGS ||
            type == Character.NON_SPACING_MARK.toInt() || type == Character.ENCLOSING_MARK.toInt() ||
            type == Character.COMBINING_SPACING_MARK.toInt() ||
            (next in FLAG_LETTERS && previous in FLAG_LETTERS && flagLettersBefore(name, index) % 2 == 1)
    }

    /** A flag is a pair of these letters: how many stand just before [index]. */
    private fun flagLettersBefore(name: String, index: Int): Int {
        var at = index
        var count = 0
        while (at > 0 && name.codePointBefore(at) in FLAG_LETTERS) {
            at -= Character.charCount(name.codePointBefore(at))
            count++
        }
        return count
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

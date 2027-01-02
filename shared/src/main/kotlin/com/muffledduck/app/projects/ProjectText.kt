package com.muffledduck.app.projects

import com.muffledduck.app.model.Autotune
import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FASTEST_TEMPO
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.Gain
import com.muffledduck.app.model.MAX_COPIES
import com.muffledduck.app.model.MAX_EDITS
import com.muffledduck.app.model.MAX_FIXES
import com.muffledduck.app.model.MAX_GAINS
import com.muffledduck.app.model.MusicalKey
import com.muffledduck.app.model.NoteFix
import com.muffledduck.app.model.SAME_TEMPO
import com.muffledduck.app.model.SLOWEST_TEMPO
import com.muffledduck.app.model.TimeLine
import com.muffledduck.app.settings.Settings
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import kotlin.math.roundToLong

enum class TextKind { Project, Unsaved }

sealed interface ReadText {
    /** [ignored] counts the unknown keys, by line, and the unknown sections: for the log of who reads the file. */
    class Read(val document: ProjectDocument, val ignored: Int = 0) : ReadText

    /** Written by a later version of the app. */
    data object Newer : ReadText

    /** [why] is for the log: it has no name. */
    class Damaged(val why: String) : ReadText
}

/**
 * The text of the project file, of the safety copy and of the journal of a save (ADR 0015): lines of "key=value" in
 * UTF-8, in sections, ended by "end". What is read is untrusted. Pure, any thread. A file is of the lowest version
 * that holds what is in it (ADR 0016): 7 with a track of several sections, else 6 with an evened track, else 5 with a
 * tempo, else 4 with a Volume, else 3 with a Repeat, else 2 with an autotune, else 1. Marks change no sample and need no version of their own (ADR 0022).
 *
 * Writing checks nothing: a document past a limit is written, and read as damaged.
 */
object ProjectText {
    /** Of a file of any version. Before [VOLUMES] a file is at most [EARLIER_MAX_BYTES]. */
    const val MAX_BYTES = 8_000_000
    private const val EARLIER_MAX_BYTES = 4_000_000

    /** A file without any of what follows is of [PLAIN], which a version of the app without them reads. */
    private const val PLAIN = 1L
    private const val TUNED = 2L
    private const val REPEATED = 3L
    private const val VOLUMES = 4L
    private const val STRETCHED = 5L
    private const val EVENED = 6L
    private const val SECTIONED = 7L
    private const val PROJECT = "MuffledDuck project"
    private const val UNSAVED = "MuffledDuck unsaved work"
    private const val JOURNAL = "MuffledDuck journal"
    private const val END = "end"
    private const val SOUND = "[sound]"
    private const val TRACK = "[track]"
    private const val LEFTOVER = "[leftover]"
    private const val RECORDINGS = "recordings"
    private const val IN_PROJECT = "project "
    private const val BYTE_ORDER_MARK = "\uFEFF"

    private const val MAX_DIGITS = 18
    private const val MAX_NUMBER = 999_999_999_999_999_999L
    private const val MAX_TRACKS = 8
    private const val MAX_SOUNDS = 1000
    private const val MAX_LEFTOVERS = 1000
    private const val MAX_TEXT = 255
    private const val MAX_MARKS = 1000
    /** Of one track, after its first one; [MAX_SECTIONS] counts those of the file. */
    private const val MAX_LATER_SECTIONS = 1000

    // What the limits above can ever need. More would only use memory.
    /** The lines before the first section, and each sound, track and leftover. */
    private const val MAX_SECTIONS = 1 + MAX_SOUNDS + MAX_TRACKS + MAX_LEFTOVERS

    private const val TRACK_LINES = 10 + MAX_EDITS
    /** autotune, strength, a4, key and the fixes, of a track of a file of version [TUNED]. */
    private const val AUTOTUNE_LINES = 4 + MAX_FIXES

    /**
     * The first line, 4 keys, the sounds, the tracks with their edits, the leftovers and "end", of a project file: a
     * safety copy needs fewer.
     */
    private const val MAX_LINES = 1 + 4 + MAX_SOUNDS * 5 + MAX_TRACKS * TRACK_LINES + MAX_LEFTOVERS * 4 + 1
    private const val MAX_TUNED_LINES = MAX_LINES + MAX_TRACKS * AUTOTUNE_LINES
    /** With the tempo of each track. */
    private const val MAX_STRETCHED_LINES = MAX_TUNED_LINES + MAX_TRACKS
    /** With the evening of each track. */
    private const val MAX_EVENED_LINES = MAX_STRETCHED_LINES + MAX_TRACKS
    /** With the later sections of each track. */
    private const val MAX_SECTIONED_LINES = MAX_EVENED_LINES + MAX_TRACKS * MAX_LATER_SECTIONS
    private const val ORIGINAL = "original"
    private const val MAJOR = "major"
    private const val MINOR = "minor"
    private val a4Thousandths = (Settings.MIN_A4_HZ * 1000).toLong()..(Settings.MAX_A4_HZ * 1000).toLong()
    private const val MAX_SCALE = 20_000L
    private const val LONGEST_SECONDS = 31 * 60L
    private val rates = 8_000L..192_000L
    private val levels = -30L..12L
    private val counts = -3L..3L
    private val tempos = SLOWEST_TEMPO.toLong()..FASTEST_TEMPO.toLong()
    private val gainLimits = -3000L..1800L

    private val kinds = mapOf(
        EditKind.Trim to "trim",
        EditKind.Cut to "cut",
        EditKind.FadeIn to "fadein",
        EditKind.FadeOut to "fadeout",
        EditKind.Repeat to "repeat",
        EditKind.Volume to "volume",
    )

    /**
     * [Place.Own] and no [ProjectDocument.project] for a project file; a place for each sound of a safety copy, and no
     * [SoundRef.made].
     */
    fun write(document: ProjectDocument, kind: TextKind): ByteArray {
        val unsaved = kind == TextKind.Unsaved
        require(unsaved || document.project == null) { "a project file does not name a project" }
        require(document.sounds.all { (it.place == Place.Own) != unsaved }) { "a sound in the wrong place" }
        require(document.sounds.all { it.made == null || (!unsaved && it.made.file == it.file) }) {
            "what was made is of another file"
        }
        val text = StringBuilder()
        text.line(if (unsaved) UNSAVED else PROJECT)
        text.value("version", version(document))
        text.value("work", document.work)
        text.value("revision", document.revision)
        text.value("saved", document.savedAtMs)
        document.project?.let { text.value("project", it) }
        for (sound in document.sounds) {
            text.line(SOUND)
            text.value("name", sound.name)
            text.value("file", sound.file)
            sound.made?.let { text.made(it) }
            when (val place = sound.place) {
                Place.Own -> {}
                Place.Recordings -> text.value("in", RECORDINGS)
                is Place.Project -> text.value("in", IN_PROJECT + place.name)
            }
        }
        for (track in document.tracks) {
            text.line(TRACK)
            text.value("sound", track.sound + 1)
            text.value("rate", track.sampleRate)
            text.value("frames", track.recordedFrames)
            text.value("scale", track.scale)
            text.value("start", track.start)
            text.value("level", track.levelDb)
            text.value("muted", if (track.muted) "yes" else "no")
            for (edit in track.edits) {
                text.edit(edit)
            }
            if (track.marks.isNotEmpty()) {
                text.value("marks", track.marks.joinToString(" "))
            }
            track.count?.let { text.value("count", it) }
            if (track.tempo != SAME_TEMPO) {
                text.value("tempo", track.tempo)
            }
            for (part in track.sections) {
                text.value("section", "${part.start} ${part.tempo}")
            }
            if (track.evening.isNotEmpty()) {
                text.value("even", track.evening.joinToString(" ") { "${it.frame} ${it.evened}" })
            }
            track.autotune?.let { text.autotune(it) }
        }
        text.files(document.leftovers)
        text.line(END)
        return text.toString().encodeToByteArray()
    }

    fun read(bytes: ByteArray, kind: TextKind): ReadText =
        try {
            val content = sections(bytes, if (kind == TextKind.Unsaved) UNSAVED else PROJECT, SECTIONED)
            if (content == null) {
                ReadText.Newer
            } else {
                val (version, sections) = content
                ReadText.Read(document(sections, kind, version), ignored(sections, kind, version))
            }
        } catch (e: Damage) {
            ReadText.Damaged(e.why)
        }

    /** The files that a save is about to add to a project. */
    fun writeJournal(files: List<OwnedFile>): ByteArray {
        val text = StringBuilder()
        text.line(JOURNAL)
        text.value("version", PLAIN)
        text.files(files)
        text.line(END)
        return text.toString().encodeToByteArray()
    }

    /** Null: not a whole journal, so no file is known to be the app's. */
    fun readJournal(bytes: ByteArray): List<OwnedFile>? =
        try {
            sections(bytes, JOURNAL, PLAIN)?.let { (_, sections) ->
                val files = owned(sections)
                checkDifferent(files.map { Place.Own to it.file })
                files
            }
        } catch (e: Damage) {
            null
        }

    private fun StringBuilder.line(line: String) {
        append(line).append('\n')
    }

    /**
     * A line break in a value would add lines, and half of a character would be written as "?": both become a character
     * that the reading refuses.
     */
    private fun StringBuilder.value(key: String, value: Any) {
        val text = value.toString()
        val kept = String(
            CharArray(text.length) {
                if (text[it] == '\n' || text[it] == '\r' || isHalf(text, it)) '\u0000' else text[it]
            },
        )
        line("$key=$kept")
    }

    /** A surrogate without its other half. */
    private fun isHalf(text: String, at: Int): Boolean {
        val character = text[at]
        return (character.isHighSurrogate() && text.getOrNull(at + 1)?.isLowSurrogate() != true) ||
            (character.isLowSurrogate() && text.getOrNull(at - 1)?.isHighSurrogate() != true)
    }

    private fun version(document: ProjectDocument): Long = when {
        document.tracks.any { it.sections.isNotEmpty() } -> SECTIONED
        document.tracks.any { it.evening.isNotEmpty() } -> EVENED
        document.tracks.any { it.tempo != SAME_TEMPO } -> STRETCHED
        document.has(EditKind.Volume) -> VOLUMES
        document.has(EditKind.Repeat) -> REPEATED
        document.tracks.any { it.autotune != null } -> TUNED
        else -> PLAIN
    }

    private fun ProjectDocument.has(kind: EditKind): Boolean = tracks.any { track -> track.edits.any { it.kind == kind } }

    private fun StringBuilder.edit(edit: Edit) {
        val kind = kinds.getValue(edit.kind)
        val line = "$kind ${edit.range.first} ${edit.range.end}"
        value(
            "edit",
            when (edit.kind) {
                EditKind.Repeat -> "$line ${edit.copies} ${edit.every}"
                // Its range is that of its gains.
                EditKind.Volume ->
                    "$kind " + edit.gains.joinToString(" ") { "${it.range.first} ${it.range.end} ${it.centibels}" }
                EditKind.Trim, EditKind.Cut, EditKind.FadeIn, EditKind.FadeOut -> line
            },
        )
    }

    private fun StringBuilder.autotune(autotune: Autotune) {
        value("autotune", if (autotune.on) "on" else "off")
        autotune.key?.let { value("key", "${it.tonic} ${if (it.minor) MINOR else MAJOR}") }
        value("strength", autotune.strength)
        value("a4", thousandths(autotune.a4Hz))
        for (fix in autotune.fixes) {
            value("fix", "${fix.frame} ${fix.midi ?: ORIGINAL}")
        }
    }

    private fun thousandths(a4Hz: Float): Long = (a4Hz * 1000.0).roundToLong()

    /** [autotune] as a file holds it: what is read back is equal to it. */
    fun held(autotune: Autotune): Autotune = autotune.copy(a4Hz = thousandths(autotune.a4Hz) / 1000f)

    private fun StringBuilder.files(files: List<OwnedFile>) {
        for (file in files) {
            line(LEFTOVER)
            value("file", file.file)
            made(file)
        }
    }

    private fun StringBuilder.made(file: OwnedFile) {
        value("bytes", file.bytes)
        // The format has no sign here.
        value("modified", file.modifiedMs.coerceAtLeast(0))
    }

    private class Damage(val why: String) : Exception(why)

    private fun damaged(why: String): Nothing = throw Damage(why)

    private fun check(holds: Boolean, why: () -> String) {
        if (!holds) {
            damaged(why())
        }
    }

    /** The lines between two section lines. [name] is null before the first one. */
    private class Section(val name: String?) {
        private val values = HashMap<String, MutableList<String>>()

        fun add(key: String, value: String) {
            values.getOrPut(key) { mutableListOf() }.add(value)
        }

        fun all(key: String): List<String> = values[key].orEmpty()

        /** The lines whose key is not one of [known]. */
        fun others(known: Set<String>): Int = values.entries.sumOf { if (it.key in known) 0 else it.value.size }

        fun optional(key: String): String? {
            val found = all(key)
            check(found.size <= 1) { "$key twice" }
            return found.firstOrNull()
        }

        fun one(key: String): String = optional(key) ?: damaged("no $key")

        fun number(key: String, range: LongRange): Long = number(key, one(key), range)

        /** 1 to 255 characters, none a control character. */
        fun text(key: String): String {
            val value = one(key)
            check(value.length in 1..MAX_TEXT && value.none { it.isISOControl() }) { "$key is not a text" }
            return value
        }

        /**
         * A WAV file of one folder. [made] by a project: a name that the app gives. A recording, and a sound read where
         * it is, has the name that it has: any that a folder lists and that leads nowhere else.
         */
        fun file(made: Boolean): String {
            val value = one("file")
            val holds = if (made) {
                FileNames.isPlain(value)
            } else {
                value.length <= MAX_TEXT && value.endsWith(".wav", ignoreCase = true) &&
                    value.none { it == '/' || it == '\\' || it == ':' || it < ' ' }
            }
            check(holds) { "file is not a plain name" }
            return value
        }
    }

    /** ASCII digits, with "-" only where [range] has numbers below zero. */
    private fun number(what: String, value: String, range: LongRange): Long {
        val digits = if (range.first < 0) value.removePrefix("-") else value
        check(digits.length in 1..MAX_DIGITS && digits.all { it in '0'..'9' }) { "$what is not a number" }
        val number = value.toLong()
        check(number in range) { "$what is out of range" }
        return number
    }

    /** Null: a newer version, of which nothing else is looked at. */
    private fun sections(bytes: ByteArray, header: String, newest: Long): Pair<Long, List<Section>>? {
        check(bytes.size <= MAX_BYTES) { "more than $MAX_BYTES bytes" }
        val text = try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            damaged("not UTF-8")
        }
        val content = text.removePrefix(BYTE_ORDER_MARK)
        // One line at a time until their number is known to be small.
        val start = content.splitToSequence('\n').map { it.removeSuffix("\r") }
        check(start.first() == header) { "wrong first line" }
        val preamble = start.drop(1).takeWhile { !it.startsWith('[') }
        val versions = preamble.filter { it.startsWith("version=") }.take(2).toList()
        check(versions.size == 1) { "not one version" }
        val version = number("version", versions[0].substringAfter('='), 1L..MAX_NUMBER)
        if (version > newest) {
            return null
        }
        check(version >= VOLUMES || bytes.size <= EARLIER_MAX_BYTES) { "more than $EARLIER_MAX_BYTES bytes" }
        val most = when {
            version >= SECTIONED -> MAX_SECTIONED_LINES
            version >= EVENED -> MAX_EVENED_LINES
            version >= STRETCHED -> MAX_STRETCHED_LINES
            version >= TUNED -> MAX_TUNED_LINES
            else -> MAX_LINES
        }
        check(content.count { it == '\n' } <= most) { "more than $most lines" }
        val lines = content.split('\n').map { it.removeSuffix("\r") }
        // After the split, a file that ends its last line has one empty string more.
        check(lines.size >= 3 && lines.last().isEmpty() && lines[lines.size - 2] == END) { "no end" }
        val sections = mutableListOf(Section(null))
        for (line in lines.subList(1, lines.size - 2)) {
            val equals = line.indexOf('=')
            if (line.startsWith('[') && line.endsWith(']')) {
                check(sections.size < MAX_SECTIONS) { "more than $MAX_SECTIONS sections" }
                sections.add(Section(line))
            } else {
                check(equals > 0) { "a line without a key" }
                sections.last().add(line.substring(0, equals), line.substring(equals + 1))
            }
        }
        return version to sections
    }

    private fun document(sections: List<Section>, kind: TextKind, version: Long): ProjectDocument {
        val unsaved = kind == TextKind.Unsaved
        val top = sections.first()
        val soundSections = sections.filter { it.name == SOUND }
        check(soundSections.size in 1..MAX_SOUNDS) { "${soundSections.size} sounds" }
        val sounds = soundSections.map { sound(it, unsaved) }
        val trackSections = sections.filter { it.name == TRACK }
        check(trackSections.size in 1..MAX_TRACKS) { "${trackSections.size} tracks" }
        val tracks = trackSections.map { track(it, sounds.size, version) }
        val leftovers = owned(sections)
        checkDifferent(sounds.map { it.place to it.file } + leftovers.map { Place.Own to it.file })
        return ProjectDocument(
            work = top.text("work"),
            revision = top.number("revision", 0L..MAX_NUMBER),
            savedAtMs = top.number("saved", 0L..MAX_NUMBER),
            sounds = sounds,
            tracks = tracks,
            leftovers = leftovers,
            project = if (unsaved) top.optional("project")?.let { projectName(it) } else null,
        )
    }

    /** The unknown lines of the known sections, and the unknown sections. */
    private fun ignored(sections: List<Section>, kind: TextKind, version: Long): Int {
        val unsaved = kind == TextKind.Unsaved
        val top = setOf("version", "work", "revision", "saved")
        val sound = setOf("name", "file")
        val made = setOf("bytes", "modified")
        val known = mapOf(
            null to if (unsaved) top + "project" else top,
            SOUND to if (unsaved) sound + "in" else sound + made,
            TRACK to setOf("sound", "rate", "frames", "scale", "start", "level", "muted", "edit", "marks", "count") +
                (if (version >= TUNED) setOf("autotune", "key", "strength", "a4", "fix") else emptySet()) +
                (if (version >= STRETCHED) setOf("tempo") else emptySet()) +
                (if (version >= EVENED) setOf("even") else emptySet()) +
                if (version >= SECTIONED) setOf("section") else emptySet(),
            LEFTOVER to setOf("file", "bytes", "modified"),
        )
        return sections.sumOf { section -> known[section.name]?.let { section.others(it) } ?: 1 }
    }

    /** It names a folder: it cannot lead elsewhere. */
    private fun projectName(name: String): String {
        check(FileNames.isSegment(name)) { "not the name of a folder" }
        return name
    }

    private fun sound(section: Section, unsaved: Boolean): SoundRef {
        val place = if (unsaved) {
            val value = section.one("in")
            when {
                value == RECORDINGS -> Place.Recordings
                value.startsWith(IN_PROJECT) -> Place.Project(projectName(value.removePrefix(IN_PROJECT)))
                else -> damaged("in is no place")
            }
        } else {
            Place.Own
        }
        val file = section.file(made = place == Place.Own)
        val made = if (!unsaved && (section.all("bytes").isNotEmpty() || section.all("modified").isNotEmpty())) {
            owned(section, file)
        } else {
            null
        }
        return SoundRef(section.text("name"), file, place, made)
    }

    private fun track(section: Section, sounds: Int, version: Long): SavedTrack {
        val rate = section.number("rate", rates)
        val frames = section.number("frames", 1L..LONGEST_SECONDS * rate)
        val muted = section.one("muted")
        check(muted == "yes" || muted == "no") { "muted is neither yes nor no" }
        val lines = section.all("edit")
        check(lines.size <= MAX_EDITS) { "${lines.size} edits" }
        var length = frames
        var gains = 0
        val edits = lines.map { line ->
            val edit = edit(line, length, rate, version)
            length = lengthAfter(length, edit)
            check(length <= LONGEST_SECONDS * rate) { "an edit makes the sound too long" }
            gains += edit.gains.size
            check(gains <= MAX_GAINS) { "more than $MAX_GAINS gains" }
            edit
        }
        val tempo = if (version >= STRETCHED) tempo(section) else SAME_TEMPO
        val evening = if (version >= EVENED) evening(section, frames) else emptyList()
        val later = if (version >= SECTIONED) laterSections(section, frames) else emptyList()
        // How long an evened track is heard, or one of several tempos, only the tracks package can tell (ADR 0021): the
        // app keeps it within the limit. An evened one may well be beyond it at its tempo alone; one that is not
        // evened is nowhere shorter than at its fastest tempo.
        val fastest = maxOf(tempo, later.maxOfOrNull { it.tempo } ?: tempo)
        check(evening.isNotEmpty() || TimeLine.heard(length, fastest) <= LONGEST_SECONDS * rate) {
            "the tempo makes the sound too long"
        }
        return SavedTrack(
            sound = section.number("sound", 1L..sounds).toInt() - 1,
            sampleRate = rate.toInt(),
            recordedFrames = frames,
            scale = section.number("scale", 1L..MAX_SCALE).toInt(),
            edits = edits,
            start = section.number("start", 0L..TimeLine.LONGEST),
            levelDb = section.number("level", levels).toInt(),
            muted = muted == "yes",
            autotune = if (version >= TUNED) autotune(section, frames) else null,
            tempo = tempo,
            marks = marks(section, frames),
            evening = evening,
            count = section.optional("count")?.let { number("count", it, counts).toInt() },
            sections = later,
        )
    }

    /** "frame tempo" lines, each starting after the one before, in the recording of [frames] frames. */
    private fun laterSections(section: Section, frames: Long): List<SavedSection> {
        val lines = section.all("section")
        check(lines.size <= MAX_LATER_SECTIONS) { "more than $MAX_LATER_SECTIONS sections of a track" }
        // The first section starts with the sound: a later one does not.
        var after = 1L
        return lines.map { line ->
            // One word more than allowed is enough to tell, as for the marks.
            val words = line.split(' ', limit = 3)
            check(words.size == 2) { "a section is not two words" }
            val start = number("the start of a section", words[0], after..frames - 1)
            after = start + 1
            SavedSection(start, number("the tempo of a section", words[1], tempos).toInt())
        }
    }

    /** "frame frame …", each after the one before, in the recording of [frames] frames. */
    private fun marks(section: Section, frames: Long): List<Long> {
        val line = section.optional("marks") ?: return emptyList()
        // One word more than allowed is enough to tell: a line of spaces would only use memory.
        val words = line.split(' ', limit = MAX_MARKS + 1)
        check(words.size <= MAX_MARKS) { "more than $MAX_MARKS marks" }
        var after = 0L
        return words.map { word ->
            val mark = number("a mark", word, after..frames - 1)
            after = mark + 1
            mark
        }
    }

    /**
     * "frame evened frame evened …": the frames in order, in the recording of [frames] frames, and from one point to
     * the next a speed of 70 to 150%, with a frame for what was rounded. Where [SavedPoint.evened] is, is not checked:
     * it carries how far the start has moved, and can be below 0 or past the end.
     */
    private fun evening(section: Section, frames: Long): List<SavedPoint> {
        val line = section.optional("even") ?: return emptyList()
        // One word more than allowed is enough to tell, as for the marks.
        val words = line.split(' ', limit = 2 * MAX_MARKS + 1)
        check(words.size <= 2 * MAX_MARKS) { "more than $MAX_MARKS points" }
        check(words.size % 2 == 0) { "a point without its two numbers" }
        var before: SavedPoint? = null
        return (words.indices step 2).map { at ->
            val frame = number("the frame of a point", words[at], (before?.let { it.frame + 1 } ?: 0)..frames - 1)
            val evened = number("the place of a point", words[at + 1], -MAX_NUMBER..MAX_NUMBER)
            before?.let {
                val length = frame - it.frame
                val goes = evened - it.evened
                // The first condition keeps the products small.
                check(
                    goes in 0..2 * length &&
                        (goes + 1) * FASTEST_TEMPO >= length * SAME_TEMPO &&
                        (goes - 1) * SLOWEST_TEMPO <= length * SAME_TEMPO,
                ) { "a speed out of the limits" }
            }
            SavedPoint(frame, evened).also { before = it }
        }
    }

    /** Without the line, that of the recording, which is never written. */
    private fun tempo(section: Section): Int {
        val written = section.optional("tempo") ?: return SAME_TEMPO
        val tempo = number("tempo", written, tempos).toInt()
        check(tempo != SAME_TEMPO) { "a tempo of 100%" }
        return tempo
    }

    /** Null: the track never had one. A fix is in the recording of [frames] frames. */
    private fun autotune(section: Section, frames: Long): Autotune? {
        val on = section.optional("autotune")
        val fixes = section.all("fix")
        if (on == null) {
            check(fixes.isEmpty() && listOf("key", "strength", "a4").all { section.all(it).isEmpty() }) {
                "an autotune without its switch"
            }
            return null
        }
        check(on == "on" || on == "off") { "autotune is neither on nor off" }
        check(fixes.size <= MAX_FIXES) { "${fixes.size} fixes" }
        return Autotune(
            on = on == "on",
            key = section.optional("key")?.let { key(it) },
            strength = section.number("strength", 0L..100L).toInt(),
            a4Hz = section.number("a4", a4Thousandths) / 1000f,
            fixes = fixes.map { fix(it, frames) },
        )
    }

    /** "tonic major|minor". */
    private fun key(line: String): MusicalKey {
        val words = line.split(' ')
        check(words.size == 2 && (words[1] == MAJOR || words[1] == MINOR)) { "not a key" }
        return MusicalKey(number("the tonic", words[0], 0L..11L).toInt(), words[1] == MINOR)
    }

    /** "frame midi|original". */
    private fun fix(line: String, frames: Long): NoteFix {
        val words = line.split(' ')
        check(words.size == 2) { "a fix is not two words" }
        val midi = if (words[1] == ORIGINAL) null else number("the note of a fix", words[1], 0L..127L).toInt()
        return NoteFix(number("the frame of a fix", words[0], 0L..frames), midi)
    }

    /**
     * "kind first end", within a sound of [length] frames at [rate]; "repeat first end copies every", in a file of
     * version [REPEATED] or later; "volume first end gain first end gain …" from [VOLUMES] on.
     */
    private fun edit(line: String, length: Long, rate: Long, version: Long): Edit {
        // No more words than the longest edit has: a line of spaces would only use memory.
        val words = line.split(' ', limit = 3 * MAX_GAINS + 2)
        val kind = kinds.entries.firstOrNull { it.value == words[0] }?.key ?: damaged("an unknown edit")
        if (kind == EditKind.Volume) {
            check(version >= VOLUMES) { "a volume in a file of version $version" }
            return volume(words, length)
        }
        val repeat = kind == EditKind.Repeat
        check(!repeat || version >= REPEATED) { "a repeat in a file of version $version" }
        check(words.size == if (repeat) 5 else 3) { "an edit of ${words.size} words" }
        val end = number("the end of an edit", words[2], 1L..length)
        val first = number("the start of an edit", words[1], 0L..end - 1)
        check(kind != EditKind.Cut || end - first < length) { "a cut leaves nothing" }
        val range = FrameRange(first, end)
        if (!repeat) {
            return Edit(kind, range)
        }
        // 0.05 s, rounded, as the library has it.
        check(end - first >= (rate + 10) / 20) { "a repeated range is too short" }
        val copies = number("the copies of a repeat", words[3], 1L..MAX_COPIES).toInt()
        val every = number("the distance of a repeat", words[4], end - first..LONGEST_SECONDS * rate)
        return Edit(kind, range, copies, every)
    }

    /** The gains of the [words] of a volume, in order within a sound of [length] frames. */
    private fun volume(words: List<String>, length: Long): Edit {
        check(words.size >= 4 && words.size % 3 == 1) { "a volume of ${words.size} words" }
        var after = 0L
        val gains = (1 until words.size step 3).map { at ->
            val first = number("the start of a gain", words[at], after..length - 1)
            val end = number("the end of a gain", words[at + 1], first + 1..length)
            val centibels = number("a gain", words[at + 2], gainLimits).toInt()
            check(centibels != 0) { "a gain of 0 dB" }
            after = end
            Gain(FrameRange(first, end), centibels)
        }
        return Edit(EditKind.Volume, FrameRange(gains.first().range.first, gains.last().range.end), gains = gains)
    }

    private fun lengthAfter(length: Long, edit: Edit): Long {
        val selected = edit.range.end - edit.range.first
        return when (edit.kind) {
            EditKind.Trim -> selected
            EditKind.Cut -> length - selected
            EditKind.FadeIn, EditKind.FadeOut, EditKind.Volume -> length
            EditKind.Repeat -> length + edit.copies * edit.every
        }
    }

    private fun owned(sections: List<Section>): List<OwnedFile> {
        val found = sections.filter { it.name == LEFTOVER }
        check(found.size <= MAX_LEFTOVERS) { "${found.size} leftovers" }
        return found.map { owned(it, it.file(made = true)) }
    }

    private fun owned(section: Section, file: String): OwnedFile =
        OwnedFile(file, section.number("bytes", 0L..MAX_NUMBER), section.number("modified", 0L..MAX_NUMBER))

    /** No two files of one folder are equal ignoring case, as Java compares names. */
    private fun checkDifferent(files: List<Pair<Place, String>>) {
        val folded = files.map { (place, file) ->
            (if (place is Place.Project) Place.Project(folded(place.name)) else place) to folded(file)
        }
        check(folded.toSet().size == folded.size) { "a file twice" }
    }

    private fun folded(name: String): String =
        String(CharArray(name.length) { name[it].uppercaseChar().lowercaseChar() })
}

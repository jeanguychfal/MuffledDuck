package com.muffledduck.app.projects

import com.muffledduck.app.model.Autotune
import com.muffledduck.app.model.Edit
import com.muffledduck.app.model.EditKind
import com.muffledduck.app.model.FrameRange
import com.muffledduck.app.model.Gain
import com.muffledduck.app.model.MAX_FIXES
import com.muffledduck.app.model.MusicalKey
import com.muffledduck.app.model.NoteFix
import com.muffledduck.app.model.TICKS_PER_SECOND
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ProjectTextTest {
    /** The example of ADR 0015. */
    private val example = """
        MuffledDuck project
        version=1
        work=9f3c2a7b51d04e68
        revision=41
        saved=1798135445000
        [sound]
        name=guitar_E2
        file=guitar_E2.wav
        bytes=6048044
        modified=1798050000000
        [sound]
        name=sax solo
        file=sax solo (2).wav
        bytes=4630544
        modified=1798056000000
        [track]
        sound=1
        rate=48000
        frames=2016000
        scale=1333
        start=0
        level=-3
        muted=no
        [track]
        sound=2
        rate=44100
        frames=1543500
        scale=2500
        start=70560000
        level=0
        muted=yes
        edit=trim 4410 1500000
        edit=cut 88200 132300
        edit=fadein 0 22050
        [leftover]
        file=sax solo.wav
        bytes=5027444
        modified=1798056645000
        end
    """.trimIndent() + "\n"

    private val document = ProjectDocument(
        work = "9f3c2a7b51d04e68",
        revision = 41,
        savedAtMs = 1798135445000,
        sounds = listOf(
            SoundRef("guitar_E2", "guitar_E2.wav", made = OwnedFile("guitar_E2.wav", 6048044, 1798050000000)),
            SoundRef("sax solo", "sax solo (2).wav", made = OwnedFile("sax solo (2).wav", 4630544, 1798056000000)),
        ),
        tracks = listOf(
            SavedTrack(0, 48000, 2016000, 1333, emptyList(), 0, -3, false),
            SavedTrack(
                1, 44100, 1543500, 2500,
                listOf(
                    Edit(EditKind.Trim, FrameRange(4410, 1500000)),
                    Edit(EditKind.Cut, FrameRange(88200, 132300)),
                    Edit(EditKind.FadeIn, FrameRange(0, 22050)),
                ),
                70560000, 0, true,
            ),
        ),
        leftovers = listOf(OwnedFile("sax solo.wav", 5027444, 1798056645000)),
    )

    private val unsaved = document.copy(
        project = "Jam",
        leftovers = emptyList(),
        sounds = listOf(
            SoundRef("guitar_E2", "guitar_E2.wav", Place.Recordings),
            SoundRef("sax solo", "sax solo (2).wav", Place.Project("Jam")),
        ),
    )

    private fun read(text: String, kind: TextKind = TextKind.Project): ReadText =
        ProjectText.read(text.encodeToByteArray(), kind)

    private fun document(text: String, kind: TextKind = TextKind.Project): ProjectDocument {
        val read = read(text, kind)
        if (read is ReadText.Damaged) {
            throw AssertionError("damaged: ${read.why}")
        }
        return (read as ReadText.Read).document
    }

    private fun assertDamaged(text: String, kind: TextKind = TextKind.Project) {
        val read = read(text, kind)
        assertTrue("not damaged: $text".take(600), read is ReadText.Damaged)
    }

    private fun assertRead(text: String, kind: TextKind = TextKind.Project) {
        document(text, kind)
    }

    /** The example with its first [line] replaced by [by]; "" removes the line. */
    private fun with(line: String, by: String, text: String = example): String {
        val lines = text.split("\n").toMutableList()
        val at = lines.indexOf(line)
        assertTrue("no line $line", at >= 0)
        if (by.isEmpty()) {
            lines.removeAt(at)
        } else {
            lines[at] = by
        }
        return lines.joinToString("\n")
    }

    @Test
    fun theExampleIsReadAndWritten() {
        assertEquals(document, document(example))
        assertEquals(example, ProjectText.write(document, TextKind.Project).decodeToString())
    }

    @Test
    fun theSafetyCopyKeepsItsProjectAndPlaces() {
        val text = ProjectText.write(unsaved, TextKind.Unsaved).decodeToString()
        assertEquals("MuffledDuck unsaved work", text.substringBefore('\n'))
        assertTrue(text.contains("\nproject=Jam\n"))
        assertTrue(text.contains("\nin=recordings\n"))
        assertTrue(text.contains("\nin=project Jam\n"))
        assertEquals(unsaved, document(text, TextKind.Unsaved))
        val without = unsaved.copy(project = null)
        assertEquals(without, document(ProjectText.write(without, TextKind.Unsaved).decodeToString(), TextKind.Unsaved))
    }

    @Test
    fun aSoundHasBothBytesAndTimeOrNeither() {
        val neither = with("modified=1798050000000", "", with("bytes=6048044", ""))
        assertNull(document(neither).sounds[0].made)
        assertEquals(neither, written(document(neither)))
        assertDamaged(with("bytes=6048044", ""))
        assertDamaged(with("modified=1798050000000", ""))
        assertDamaged(with("bytes=6048044", "bytes=-1"))
        assertDamaged(with("modified=1798050000000", "modified=x"))
    }

    @Test
    fun aSafetyCopyHasNoBytesNorTimesOfSounds() {
        val text = ProjectText.write(unsaved, TextKind.Unsaved).decodeToString()
        assertTrue(!text.contains("bytes=") && !text.contains("modified="))
        val made = unsaved.copy(sounds = unsaved.sounds.map { it.copy(made = OwnedFile(it.file, 1, 2)) })
        assertThrows(IllegalArgumentException::class.java) { ProjectText.write(made, TextKind.Unsaved) }
        val other = document.copy(sounds = listOf(document.sounds[0].copy(made = OwnedFile("x.wav", 1, 2))))
        assertThrows(IllegalArgumentException::class.java) { written(other) }
        val extra = text.replace("in=recordings\n", "in=recordings\nbytes=1\n")
        assertEquals(unsaved, document(extra, TextKind.Unsaved))
    }

    @Test
    fun aFileIsOfOneKindOnly() {
        assertDamaged(example, TextKind.Unsaved)
        assertDamaged(ProjectText.write(unsaved, TextKind.Unsaved).decodeToString(), TextKind.Project)
    }

    @Test
    fun windowsLineEndsAndAByteOrderMarkAreRead() {
        val windows = example.replace("\n", "\r\n")
        assertEquals(document, document(windows))
        assertEquals(document, document("\uFEFF$example"))
        assertEquals(document, document("\uFEFF$windows"))
    }

    @Test
    fun aValueIsTheRestOfItsLine() {
        val text = with("name=sax solo", "name= a=b [c] \u00e9\uD83C\uDFB7 ")
        assertEquals(" a=b [c] \u00e9\uD83C\uDFB7 ", document(text).sounds[1].name)
        assertEquals(document(text), document(ProjectText.write(document(text), TextKind.Project).decodeToString()))
    }

    private val tuned = Autotune(
        on = false, key = MusicalKey(11, minor = true), strength = 85, a4Hz = 441.5f,
        fixes = listOf(NoteFix(500, 62), NoteFix(90_000, null), NoteFix(0, 0)),
    )

    /** [document] with [autotune] on its second track. */
    private fun with(autotune: Autotune): ProjectDocument =
        document.copy(tracks = listOf(document.tracks[0], document.tracks[1].copy(autotune = autotune)))

    private val tunedText: String get() = written(with(tuned))

    @Test
    fun anAutotuneIsWrittenAndReadInAFileOfVersion2() {
        assertTrue(tunedText.startsWith("MuffledDuck project\nversion=2\n"))
        assertTrue(
            tunedText.contains(
                "edit=fadein 0 22050\nautotune=off\nkey=11 minor\nstrength=85\na4=441500\n" +
                    "fix=500 62\nfix=90000 original\nfix=0 0\n",
            ),
        )
        assertEquals(with(tuned), document(tunedText))
        val plain = with(Autotune(key = MusicalKey(0, minor = false)))
        assertEquals(plain, document(written(plain)))
        assertEquals(with(Autotune()), document(written(with(Autotune()))))
        val copy = unsaved.copy(tracks = with(tuned).tracks)
        assertEquals(copy, document(ProjectText.write(copy, TextKind.Unsaved).decodeToString(), TextKind.Unsaved))
    }

    @Test
    fun aFileWithoutAutotuneStaysOfVersion1() {
        assertEquals(example, written(document(example)))
        val copy = ProjectText.write(unsaved, TextKind.Unsaved).decodeToString()
        assertTrue(copy.startsWith("MuffledDuck unsaved work\nversion=1\n"))
    }

    @Test
    fun aFileOfVersion1HasNoAutotune() {
        val text = tunedText.replace("version=2\n", "version=1\n")
        val read = read(text) as ReadText.Read
        assertEquals(document, read.document)
        assertEquals(7, read.ignored)
    }

    @Test
    fun theValuesOfAnAutotuneHaveLimits() {
        val text = tunedText
        for (line in listOf("autotune=off", "strength=85", "a4=441500")) {
            assertDamaged(with(line, "", text))
            assertDamaged(with(line, "$line\n$line", text))
        }
        assertRead(with("key=11 minor", "", text))
        assertDamaged(with("key=11 minor", "key=11 minor\nkey=1 major", text))
        for ((line, others) in mapOf(
            "autotune=off" to listOf("autotune=yes", "autotune="),
            "strength=85" to listOf("strength=-1", "strength=101", "strength=x"),
            "a4=441500" to listOf("a4=429999", "a4=450001", "a4=NaN", "a4=-440000"),
            "key=11 minor" to listOf("key=12 minor", "key=-1 major", "key=3", "key=3 dorian", "key=3 major x"),
            "fix=500 62" to listOf(
                "fix=-1 62", "fix=1543501 62", "fix=500 128", "fix=500 -1", "fix=500", "fix=500 62 1",
                "fix=500 x", "fix=999999999999999999999 1",
            ),
        )) {
            for (other in others) {
                assertDamaged(with(line, other, text))
            }
        }
        // Without an autotune, its other lines mean nothing that can be trusted.
        assertDamaged(with("autotune=off", "", with("strength=85", "", with("a4=441500", "", text))))
    }

    @Test
    fun theFixesOfATrackAreLimited() {
        val most = with(Autotune(fixes = List(MAX_FIXES) { NoteFix(it.toLong(), 60) }))
        assertEquals(most, document(written(most)))
        assertDamaged(written(with(Autotune(fixes = List(MAX_FIXES + 1) { NoteFix(it.toLong(), 60) }))))
        // 8 tracks with all their fixes still are within the size of a file.
        val full = document.copy(
            tracks = List(8) {
                document.tracks[1].copy(autotune = Autotune(fixes = List(MAX_FIXES) { NoteFix(1_500_000, 127) }))
            },
        )
        assertEquals(full, document(written(full)))
    }

    @Test
    fun aNewerVersionIsToldApart() {
        assertEquals(ReadText.Newer, read(with("version=1", "version=8")))
        assertEquals(ReadText.Newer, read(with("version=1", "version=99")))
        // What a newer version holds is not judged.
        assertEquals(ReadText.Newer, read("MuffledDuck project\nversion=8\nsomething\n[new]\nend\n"))
        assertEquals(ReadText.Newer, read("MuffledDuck unsaved work\nversion=8\nend\n", TextKind.Unsaved))
        assertDamaged(with("version=1", "version=0"))
        assertDamaged(with("version=1", "version=1.5"))
        assertDamaged(with("version=1", ""))
        assertDamaged(with("version=1", "version=1\nversion=1"))
    }

    @Test
    fun unknownKeysAndSectionsAreIgnored() {
        var text = with("revision=41", "revision=41\ncolour=red\nproject=Elsewhere")
        text = with("name=guitar_E2", "name=guitar_E2\nin=recordings\nnote=x", text)
        text = with("muted=no", "muted=no\npan=3\n[marker]\nat=5\nname=chorus", text)
        assertEquals(document, document(text))
    }

    @Test
    fun theUnknownKeysAndSectionsAreCounted() {
        fun ignored(text: String, kind: TextKind = TextKind.Project) = (read(text, kind) as ReadText.Read).ignored

        assertEquals(0, ignored(example))
        assertEquals(0, ignored(ProjectText.write(unsaved, TextKind.Unsaved).decodeToString(), TextKind.Unsaved))
        assertEquals(1, ignored(with("revision=41", "revision=41\ncolour=red")))
        // Each line with an unknown key counts, also a key given twice.
        assertEquals(2, ignored(with("muted=no", "muted=no\npan=3\npan=4")))
        // An unknown section counts once, whatever its keys.
        assertEquals(1, ignored(with("muted=no", "muted=no\n[marker]\nat=5\nname=chorus")))
        assertEquals(2, ignored(with("muted=no", "muted=no\n[marker]\n[marker]\nat=5")))
        // Keys of the safety copy are unknown in a project file.
        val elsewhere = with("revision=41", "revision=41\nproject=Jam")
        assertEquals(2, ignored(with("name=guitar_E2", "name=guitar_E2\nin=recordings", elsewhere)))
        // A key of another section is unknown where it stands.
        assertEquals(1, ignored(with("muted=no", "muted=no\nrevision=1")))
    }

    @Test
    fun whatIsNotALineOfTheFormatIsDamaged() {
        assertDamaged("")
        assertDamaged("MuffledDuck project\n")
        assertDamaged(with("MuffledDuck project", "MuffledDuck projects"))
        assertDamaged(with("revision=41", "revision=41\nnothing"))
        assertDamaged(with("revision=41", "revision=41\n"))
        assertDamaged(with("end", ""))
        assertDamaged(example + "\n")
        assertDamaged(example + "name=x\n")
        assertDamaged(example.dropLast(1))
        assertDamaged(with("muted=no", "muted=no\nend"))
    }

    @Test
    fun badUtf8IsDamaged() {
        val bytes = example.encodeToByteArray()
        bytes[example.indexOf("guitar")] = 0xFF.toByte()
        assertTrue(ProjectText.read(bytes, TextKind.Project) is ReadText.Damaged)
    }

    @Test
    fun theFileIsAtMost4MB() {
        val start = example.removeSuffix("end\n") + "[filler]\n"
        val room = 4_000_000 - start.length - "end\n".length
        val atLimit = start + "k=" + "x".repeat(room - 3) + "\nend\n"
        assertEquals(4_000_000, atLimit.length)
        assertEquals(document, document(atLimit))
        assertDamaged(atLimit.replace("k=x", "k=xx"))
    }

    @Test
    fun eachNeededKeyIsThereExactlyOnce() {
        val safety = ProjectText.write(unsaved, TextKind.Unsaved).decodeToString()
        val cases = listOf(
            Triple(example, TextKind.Project, listOf("work", "revision", "saved", "name", "file", "sound", "rate", "frames", "scale", "start", "level", "muted", "bytes", "modified")),
            Triple(safety, TextKind.Unsaved, listOf("in")),
        )
        for ((text, kind, keys) in cases) {
            for (key in keys) {
                val line = text.split("\n").first { it.startsWith("$key=") }
                assertDamaged(with(line, "", text), kind)
                assertDamaged(with(line, "$line\n$line", text), kind)
                assertDamaged(with(line, "$key=", text), kind)
            }
        }
        assertDamaged(with("project=Jam", "project=Jam\nproject=Jam", safety), TextKind.Unsaved)
    }

    @Test
    fun numbersAreAsciiDigits() {
        for (bad in listOf("+1", " 1", "1 ", "0x1", "1e3", "\u0661", "-1", "", "1234567890123456789")) {
            assertDamaged(with("revision=41", "revision=$bad"))
        }
        assertEquals(999999999999999999L, document(with("revision=41", "revision=999999999999999999")).revision)
        assertDamaged(with("saved=1798135445000", "saved=-5"))
        assertDamaged(with("level=-3", "level=-"))
        assertDamaged(with("level=-3", "level=--3"))
    }

    @Test
    fun theNumbersOfATrackHaveLimits() {
        fun check(line: String, key: String, lowest: Long, highest: Long, text: String = example) {
            assertRead(with(line, "$key=$lowest", text))
            assertRead(with(line, "$key=$highest", text))
            assertDamaged(with(line, "$key=${lowest - 1}", text))
            assertDamaged(with(line, "$key=${highest + 1}", text))
        }
        // The first track has no edits, so any length fits it.
        check("rate=48000", "rate", 8000, 192000, with("frames=2016000", "frames=1"))
        check("frames=2016000", "frames", 1, 1860L * 48000)
        check("start=0", "start", 0, 1860L * TICKS_PER_SECOND)
        check("level=-3", "level", -30, 12)
        check("scale=1333", "scale", 1, 20000)
        check("sound=1", "sound", 1, 2)
        assertDamaged(with("muted=no", "muted=No"))
        assertDamaged(with("muted=no", "muted=1"))
    }

    @Test
    fun anEditStaysInTheSoundThatIsLeft() {
        fun second(vararg edits: String): String = with(
            "edit=trim 4410 1500000",
            edits.joinToString("\n") { "edit=$it" },
            with("edit=cut 88200 132300", "", with("edit=fadein 0 22050", "")),
        )
        // The track has 1543500 frames.
        assertRead(second("trim 0 1543500"))
        assertDamaged(second("trim 0 1543501"))
        assertDamaged(second("trim 5 5"))
        assertDamaged(second("trim 6 5"))
        assertDamaged(second("trim -1 5"))
        assertRead(second("cut 0 1543499"))
        assertDamaged(second("cut 0 1543500"))
        assertRead(second("trim 0 100", "fadeout 90 100"))
        assertDamaged(second("trim 0 100", "fadeout 90 101"))
        assertRead(second("cut 0 100", "fadein 0 1543400"))
        assertDamaged(second("cut 0 100", "fadein 0 1543401"))
        assertDamaged(second("Trim 0 100"))
        assertDamaged(second("louder 0 100"))
        assertDamaged(second("trim 0"))
        assertDamaged(second("trim 0 100 200"))
        assertDamaged(second("trim  0 100"))
        for (kind in EditKind.entries) {
            val edit = when (kind) {
                EditKind.Repeat -> repeat(1, 2401, 2, 2500)
                EditKind.Volume -> volumes(Gain(FrameRange(1, 7), 250))
                else -> Edit(kind, FrameRange(1, 7))
            }
            val one = document.copy(tracks = listOf(document.tracks[0].copy(edits = listOf(edit))))
            assertEquals(one, document(ProjectText.write(one, TextKind.Project).decodeToString()))
        }
    }

    private fun repeat(first: Long, end: Long, copies: Int, every: Long): Edit =
        Edit(EditKind.Repeat, FrameRange(first, end), copies, every)

    /** [document] with a Repeat, a silence between its copies, after the edits of its second track. */
    private val repeated: ProjectDocument = document.copy(
        tracks = listOf(
            document.tracks[0],
            document.tracks[1].copy(edits = document.tracks[1].edits + repeat(4410, 8820, 3, 5000)),
        ),
    )

    @Test
    fun aRepeatIsWrittenAndReadInAFileOfVersion3() {
        val text = written(repeated)
        assertTrue(text.startsWith("MuffledDuck project\nversion=3\n"))
        assertTrue(text.contains("edit=fadein 0 22050\nedit=repeat 4410 8820 3 5000\n"))
        val read = read(text) as ReadText.Read
        assertEquals(repeated, read.document)
        assertEquals(0, read.ignored)
        val copy = unsaved.copy(tracks = repeated.tracks)
        val safety = ProjectText.write(copy, TextKind.Unsaved).decodeToString()
        assertTrue(safety.startsWith("MuffledDuck unsaved work\nversion=3\n"))
        assertEquals(copy, document(safety, TextKind.Unsaved))
    }

    @Test
    fun aRepeatAndAnAutotuneAreInOneFileOfVersion3() {
        val both = repeated.copy(tracks = listOf(repeated.tracks[0].copy(autotune = tuned), repeated.tracks[1]))
        val text = written(both)
        assertTrue(text.startsWith("MuffledDuck project\nversion=3\n"))
        assertEquals(both, document(text))
    }

    @Test
    fun aFileOfVersion2IsReadAndWrittenByteForByte() {
        val text = tunedText
        assertTrue(text.startsWith("MuffledDuck project\nversion=2\n"))
        assertEquals(text, written(document(text)))
    }

    @Test
    fun aRepeatInAFileOfAnOlderVersionIsDamaged() {
        val text = written(repeated)
        assertDamaged(with("version=3", "version=1", text))
        assertDamaged(with("version=3", "version=2", text))
    }

    @Test
    fun aRepeatWithoutItsCopiesIsDamaged() {
        val text = written(repeated)
        for (line in listOf(
            "edit=repeat 0 100", "edit=repeat 4410 8820", "edit=repeat 4410 8820 3", "edit=repeat 4410 8820 3 5000 1",
            "edit=repeat 4410 8820  5000", "edit=repeat 4410 8820 x 5000", "edit=repeat 4410 8820 3 x",
        )) {
            assertDamaged(with("edit=repeat 4410 8820 3 5000", line, text))
        }
        // The other kinds have none.
        assertDamaged(with("edit=fadein 0 22050", "edit=fadein 0 22050 3 30000", text))
    }

    /** A project whose only track has [frames] frames at [rate] and the [edits]. */
    private fun edited(rate: Int, frames: Long, vararg edits: Edit): String {
        val track = document.tracks[0].copy(sampleRate = rate, recordedFrames = frames, edits = edits.toList())
        return written(document.copy(tracks = listOf(track)))
    }

    @Test
    fun aRepeatedRangeLasts50MillisecondsOrMoreAndIsInTheSound() {
        for ((rate, shortest) in listOf(48_000 to 2400L, 44_100 to 2205L, 44_110 to 2206L)) {
            assertRead(edited(rate, 10_000, repeat(100, 100 + shortest, 1, shortest)))
            assertDamaged(edited(rate, 10_000, repeat(100, 99 + shortest, 1, shortest)))
        }
        assertRead(edited(48_000, 10_000, repeat(7600, 10_000, 1, 2400)))
        assertDamaged(edited(48_000, 10_000, repeat(7601, 10_001, 1, 2400)))
        assertDamaged(edited(48_000, 10_000, repeat(-1, 2400, 1, 2401)))
    }

    @Test
    fun aRepeatHas1To99Copies() {
        for (copies in listOf(1, 99)) {
            assertRead(edited(48_000, 10_000, repeat(0, 2400, copies, 2400)))
        }
        for (copies in listOf(-1, 0, 100)) {
            assertDamaged(edited(48_000, 10_000, repeat(0, 2400, copies, 2400)))
        }
    }

    @Test
    fun theCopiesDoNotStartCloserThanThePartIsLong() {
        val text = edited(48_000, 10_000, repeat(0, 3000, 2, 3000))
        assertRead(text)
        assertDamaged(edited(48_000, 10_000, repeat(0, 3000, 2, 2999)))
        assertDamaged(edited(48_000, 10_000, repeat(0, 3000, 2, -3000)))
        // Past 31 minutes, and numbers whose product with the copies would not fit.
        for (every in listOf("89280001", "999999999999999999", "9999999999999999999")) {
            assertDamaged(with("edit=repeat 0 3000 2 3000", "edit=repeat 0 3000 2 $every", text))
        }
    }

    @Test
    fun aRepeatedSoundLasts31MinutesAtMost() {
        val longest = 1860L * 48_000
        assertRead(edited(48_000, 2400, repeat(0, 2400, 1, longest - 2400)))
        assertDamaged(edited(48_000, 2400, repeat(0, 2400, 1, longest - 2399)))
        // The sound and 99 times the distance between the copies.
        val rest = longest - 99 * 900_000L
        assertRead(edited(48_000, rest, repeat(0, 2400, 99, 900_000)))
        assertDamaged(edited(48_000, rest + 1, repeat(0, 2400, 99, 900_000)))
    }

    @Test
    fun theLengthIsLimitedAfterEveryEdit() {
        // 100 s, and then 99 copies of them.
        val once = repeat(0, 48_000, 99, 48_000)
        val twice = repeat(0, 4_800_000, 99, 4_800_000)
        assertRead(edited(48_000, 48_000, once))
        assertDamaged(edited(48_000, 48_000, once, twice))
        // Also if a later edit would take most of it away again.
        assertDamaged(edited(48_000, 48_000, once, twice, Edit(EditKind.Trim, FrameRange(0, 10))))
    }

    @Test
    fun theEditsAfterARepeatCountItsCopies() {
        val copies = repeat(0, 2400, 2, 3000)
        assertRead(edited(48_000, 10_000, copies, Edit(EditKind.Trim, FrameRange(15_000, 16_000))))
        assertDamaged(edited(48_000, 10_000, copies, Edit(EditKind.Trim, FrameRange(15_000, 16_001))))
        assertRead(edited(48_000, 10_000, copies, repeat(13_600, 16_000, 1, 2400)))
    }

    private fun volumes(vararg gains: Gain): Edit =
        Edit(EditKind.Volume, FrameRange(gains.first().range.first, gains.last().range.end), gains = gains.toList())

    private fun gain(first: Long, end: Long, centibels: Int = 100) = Gain(FrameRange(first, end), centibels)

    /** [count] gains of one frame, from [from] on, a frame between them. */
    private fun many(count: Int, from: Long = 0): Edit =
        volumes(*Array(count) { gain(from + 2L * it, from + 2L * it + 1, if (it % 2 == 0) -3000 else 1800) })

    /** [document] with volumes after the edits of its second track. */
    private val evened: ProjectDocument = document.copy(
        tracks = listOf(
            document.tracks[0],
            document.tracks[1].copy(
                edits = document.tracks[1].edits +
                    volumes(gain(0, 100, -250), gain(100, 101, 1800), gain(5000, 9000, -3000)),
            ),
        ),
    )

    @Test
    fun aVolumeIsWrittenAndReadInAFileOfVersion4() {
        val text = written(evened)
        assertTrue(text.startsWith("MuffledDuck project\nversion=4\n"))
        assertTrue(text.contains("edit=fadein 0 22050\nedit=volume 0 100 -250 100 101 1800 5000 9000 -3000\n"))
        val read = read(text) as ReadText.Read
        assertEquals(evened, read.document)
        assertEquals(0, read.ignored)
        val copy = unsaved.copy(tracks = evened.tracks)
        val safety = ProjectText.write(copy, TextKind.Unsaved).decodeToString()
        assertTrue(safety.startsWith("MuffledDuck unsaved work\nversion=4\n"))
        assertEquals(copy, document(safety, TextKind.Unsaved))
    }

    @Test
    fun aVolumeWithARepeatAndAnAutotuneIsOfVersion4() {
        val both = document.copy(
            tracks = listOf(
                repeated.tracks[1].copy(sound = 0, autotune = tuned),
                evened.tracks[1],
            ),
        )
        val text = written(both)
        assertTrue(text.startsWith("MuffledDuck project\nversion=4\n"))
        assertEquals(both, document(text))
    }

    /** Files of versions 2 and 3 as the app wrote them before volumes: read, and written byte for byte. */
    @Test
    fun filesOfVersions2And3AreWrittenAsBefore() {
        val track = "[track]\nsound=2\nrate=44100\nframes=1543500\nscale=2500\nstart=70560000\nlevel=0\nmuted=yes\n" +
            "edit=trim 4410 1500000\nedit=cut 88200 132300\nedit=fadein 0 22050\n"
        val tunedLines = "autotune=off\nkey=11 minor\nstrength=85\na4=441500\nfix=500 62\nfix=90000 original\nfix=0 0\n"
        assertTrue(example.contains(track))
        val two = example.replace("version=1", "version=2").replace(track, track + tunedLines)
        val three = example.replace("version=1", "version=3").replace(track, track + "edit=repeat 4410 8820 3 5000\n")
        assertEquals(two, written(with(tuned)))
        assertEquals(two, written(document(two)))
        assertEquals(three, written(repeated))
        assertEquals(three, written(document(three)))
    }

    @Test
    fun aVolumeInAFileOfAnOlderVersionIsDamaged() {
        val text = written(evened)
        for (version in 1..3) {
            assertDamaged(with("version=4", "version=$version", text))
        }
    }

    @Test
    fun aVolumeHasWholeGains() {
        val text = written(evened)
        for (line in listOf(
            "edit=volume", "edit=volume ", "edit=volume 0 100", "edit=volume 0 100 -250 200",
            "edit=volume 0 100 -250 200 300", "edit=volume 0  100 -250", "edit=volume 0 100 -250 ",
            "edit=volume x 100 -250", "edit=volume 0 x -250", "edit=volume 0 100 x", "edit=volume 0 100 -2.5",
            "edit=volume 0 100 +250",
        )) {
            assertDamaged(with("edit=volume 0 100 -250 100 101 1800 5000 9000 -3000", line, text))
        }
    }

    @Test
    fun aGainIsFromMinus30To18dBAndNot0() {
        for (centibels in listOf(-3000, -1, 1, 1800)) {
            assertRead(edited(48_000, 10_000, volumes(gain(0, 100, centibels))))
        }
        for (centibels in listOf(-3001, 0, 1801)) {
            assertDamaged(edited(48_000, 10_000, volumes(gain(0, 100, centibels))))
            assertDamaged(edited(48_000, 10_000, volumes(gain(0, 100), gain(200, 300, centibels))))
        }
    }

    @Test
    fun theRangesOfGainsAreInOrderNotEmptyNotOverlappingAndInsideTheSound() {
        // However short.
        assertRead(edited(48_000, 10_000, volumes(gain(9999, 10_000))))
        assertRead(edited(48_000, 10_000, volumes(gain(0, 100), gain(100, 10_000))))
        assertDamaged(edited(48_000, 10_000, volumes(gain(0, 100), gain(99, 200))))
        assertDamaged(edited(48_000, 10_000, volumes(gain(200, 300), gain(0, 100))))
        assertDamaged(edited(48_000, 10_000, volumes(gain(100, 100))))
        assertDamaged(edited(48_000, 10_000, volumes(gain(101, 100))))
        assertDamaged(edited(48_000, 10_000, volumes(gain(0, 100), gain(200, 200))))
        assertDamaged(edited(48_000, 10_000, volumes(gain(-1, 100))))
        assertDamaged(edited(48_000, 10_000, volumes(gain(0, 10_001))))
    }

    @Test
    fun theGainsAreInsideTheSoundThatTheEditsBeforeLeave() {
        val trim = Edit(EditKind.Trim, FrameRange(0, 5000))
        assertRead(edited(48_000, 10_000, trim, volumes(gain(0, 5000))))
        assertDamaged(edited(48_000, 10_000, trim, volumes(gain(0, 5001))))
        val copies = repeat(0, 2400, 2, 3000)
        assertRead(edited(48_000, 10_000, copies, volumes(gain(15_000, 16_000))))
        assertDamaged(edited(48_000, 10_000, copies, volumes(gain(15_000, 16_001))))
        // And a volume changes no length.
        val volume = volumes(gain(100, 200))
        assertRead(edited(48_000, 10_000, volume, Edit(EditKind.Trim, FrameRange(0, 10_000))))
        assertDamaged(edited(48_000, 10_000, volume, Edit(EditKind.Trim, FrameRange(0, 10_001))))
        assertRead(edited(48_000, 10_000, volume, Edit(EditKind.Cut, FrameRange(0, 9999))))
    }

    @Test
    fun aTrackHasAtMost8000GainsInAllItsEdits() {
        assertRead(edited(48_000, 100_000, many(8000)))
        assertDamaged(edited(48_000, 100_000, many(8001)))
        assertRead(edited(48_000, 100_000, many(4000), many(4000)))
        assertDamaged(edited(48_000, 100_000, many(4000), many(4001)))
        val track = document.tracks[0].copy(recordedFrames = 100_000, edits = listOf(many(8000)))
        assertRead(written(document.copy(tracks = listOf(track, track))))
    }

    @Test
    fun theFullestVolumesAndFixesAreWithinTheSizeOfAFile() {
        // The longest numbers: 31 minutes at the highest rate.
        val frames = 1860L * 192_000
        val track = document.tracks[0].copy(
            sampleRate = 192_000,
            recordedFrames = frames,
            edits = listOf(many(8000, from = frames - 16_000)),
            autotune = Autotune(fixes = List(MAX_FIXES) { NoteFix(frames - it, null) }),
        )
        val full = document.copy(tracks = List(8) { track })
        val text = written(full)
        assertTrue(text.length > 4_000_000)
        assertEquals(full, document(text))
    }

    @Test
    fun aFileOfVersion4IsAtMost8MB() {
        fun filled(version: Int, size: Int): String {
            val start = written(evened).replace("version=4", "version=$version").removeSuffix("end\n") + "[filler]\n"
            return start + "k=" + "x".repeat(size - start.length - 3 - "end\n".length) + "\nend\n"
        }
        assertEquals(8_000_000, ProjectText.MAX_BYTES)
        assertEquals(evened, document(filled(4, 8_000_000)))
        assertDamaged(filled(4, 8_000_001))
        assertDamaged(filled(5, 8_000_001))
        assertEquals(ReadText.Newer, read(filled(8, 8_000_000)))
        // An older version stays at 4 MB.
        val old = example.removeSuffix("end\n") + "[filler]\n"
        for (version in 1..3) {
            val text = old.replace("version=1", "version=$version")
            val atLimit = text + "k=" + "x".repeat(4_000_000 - text.length - 7) + "\nend\n"
            assertRead(atLimit)
            assertDamaged(atLimit.replace("k=x", "k=xx"))
        }
    }

    // Version 5: a tempo (ADR 0016, 0018)

    private val stretched = document.copy(tracks = listOf(document.tracks[0], document.tracks[1].copy(tempo = 10_420)))

    @Test
    fun aFileWithATempoIsOfVersion5AndHasItAfterTheEdits() {
        val text = written(stretched)
        assertTrue(text.startsWith("MuffledDuck project\nversion=5\n"))
        assertTrue(text, "edit=fadein 0 22050\ntempo=10420\n[leftover]\n" in text)
        assertEquals(1, text.split("\n").count { it.startsWith("tempo=") })
        assertEquals(stretched, document(text))
        val safety = ProjectText.write(unsaved.copy(tracks = stretched.tracks), TextKind.Unsaved).decodeToString()
        assertTrue(safety.startsWith("MuffledDuck unsaved work\nversion=5\n"))
        assertEquals(10_420, document(safety, TextKind.Unsaved).tracks[1].tempo)
    }

    @Test
    fun aTempoOf1IsNotWrittenAndFilesWithoutOneStayAsTheyWere() {
        val text = written(document.copy(tracks = document.tracks.map { it.copy(tempo = 10_000) }))
        assertEquals(example, text)
        assertEquals(10_000, document(example).tracks[0].tempo)
        // Each version with what it may hold opens, at a tempo of 1.
        val tunedLines = "autotune=off\nkey=11 minor\nstrength=85\na4=441500\nfix=500 62\n"
        val track = "start=0\nlevel=-3\nmuted=no\n"
        val two = example.replace("version=1", "version=2").replace(track, track + tunedLines)
        val three = example.replace("version=1", "version=3").replace(track, track + "edit=repeat 4410 8820 3 5000\n")
        val four = example.replace("version=1", "version=4").replace(track, track + "edit=volume 0 100 -250\n")
        for (old in listOf(example, two, three, four)) {
            assertEquals(listOf(10_000, 10_000), document(old).tracks.map { it.tempo })
            assertEquals(old, written(document(old)))
        }
    }

    @Test
    fun aTempoIsOnceAtMostAndFrom70To150PercentButNot100() {
        val text = written(stretched)
        for (tempo in listOf(7_000, 9_999, 10_001, 15_000)) {
            assertEquals(tempo, document(with("tempo=10420", "tempo=$tempo", text)).tracks[1].tempo)
        }
        for (bad in listOf("6999", "15001", "10000", "0", "-10420", "1.5", "", "104%", "99999999999999999999")) {
            assertDamaged(with("tempo=10420", "tempo=$bad", text))
        }
        assertDamaged(with("tempo=10420", "tempo=10420\ntempo=10420", text))
    }

    @Test
    fun beforeVersion5ATempoIsAnUnknownLine() {
        val text = written(stretched)
        for (version in 1..4) {
            val old = read(with("version=5", "version=$version", text)) as ReadText.Read
            assertEquals(10_000, old.document.tracks[1].tempo)
            assertEquals(1, old.ignored)
        }
        assertEquals(0, (read(text) as ReadText.Read).ignored)
    }

    @Test
    fun aSoundIsAtMost31MinutesAtItsTempoToo() {
        fun at(frames: Long, tempo: Int, vararg edits: Edit) = written(
            document.copy(
                tracks = listOf(
                    document.tracks[0].copy(recordedFrames = frames, tempo = tempo, edits = edits.toList()),
                ),
            ),
        )
        val longest = 1860L * 48_000
        // round(frames * 10000 / 7000) is 31 minutes, and one frame more.
        val fits = longest * 7 / 10
        assertRead(at(fits, 7_000))
        assertDamaged(at(fits + 1, 7_000))
        assertRead(at(longest, 15_000))
        assertDamaged(at(longest, 9_999))
        // After the edits, those of a Repeat too.
        val twice = Edit(EditKind.Repeat, FrameRange(0, fits / 2), 1, fits / 2)
        assertRead(at(fits / 2, 7_000, twice))
        assertDamaged(at(fits / 2 + 1, 7_000, twice))
        // Only the sound as it ends: an edit before may leave more than fits at the tempo.
        assertRead(at(longest, 7_000, Edit(EditKind.Trim, FrameRange(0, 48_000))))
    }

    @Test
    fun theFullestDocumentWithTemposIsRead() {
        val autotune = Autotune(key = MusicalKey(0, false), fixes = List(MAX_FIXES) { NoteFix(it.toLong(), 60) })
        val full = fullest.copy(tracks = fullest.tracks.map { it.copy(autotune = autotune, tempo = 7_000) })
        val text = written(full)
        // Every line that a track can have: the marks, autotune, key, strength, a4, the fixes and the tempo.
        assertEquals(17_086 + 8 * (4 + MAX_FIXES + 1), text.count { it == '\n' })
        assertEquals(full, document(text))
        assertDamaged(with("revision=41", "revision=41\nk=v", text))
    }

    @Test
    fun manyRandomChangesOfAFileWithATempoAreAnswered() {
        changedAtRandom(ProjectText.write(stretched, TextKind.Project), Random(20261227))
    }

    // Version 7: a track of several sections (ADR 0023)

    private val split = listOf(SavedSection(1, 10_000), SavedSection(22_050, 7_000), SavedSection(2_015_999, 15_000))

    private val sectioned = document.copy(tracks = listOf(document.tracks[0].copy(sections = split), document.tracks[1]))

    @Test
    fun aFileWithSectionsIsOfVersion7AndKeepsThem() {
        val text = written(sectioned)
        assertEquals(
            example.replace("version=1", "version=7")
                .replace("muted=no\n", "muted=no\nsection=1 10000\nsection=22050 7000\nsection=2015999 15000\n"),
            text,
        )
        assertEquals(sectioned, document(text))
        assertEquals(0, (read(text) as ReadText.Read).ignored)
        val safety = ProjectText.write(unsaved.copy(tracks = sectioned.tracks), TextKind.Unsaved).decodeToString()
        assertTrue(safety.startsWith("MuffledDuck unsaved work\nversion=7\n"))
        assertEquals(sectioned.tracks, document(safety, TextKind.Unsaved).tracks)
        // Before version 7 they are unknown lines.
        val old = read(with("version=7", "version=6", text)) as ReadText.Read
        assertEquals(document.tracks, old.document.tracks)
        assertEquals(3, old.ignored)
    }

    @Test
    fun theSectionsOfATrackAreCheckedAsAnEditIs() {
        val text = written(sectioned)
        fun second(value: String) = with("section=22050 7000", "section=$value", text)
        // A start after the one before and inside the recording, then a tempo from 70 to 150%.
        for (value in listOf("2 7000", "2015998 15000", "22050 10000")) {
            assertRead(second(value))
        }
        for (value in listOf("", "2", "2 7000 1", "x 7000", "1 7000", "0 7000", "2015999 7000", "2016000 7000")) {
            assertDamaged(second(value))
        }
        for (tempo in listOf("6999", "15001", "0", "-7000", "1.5")) {
            assertDamaged(second("22050 $tempo"))
        }
        // No section starts where the sound does: a split never makes one there.
        assertDamaged(with("section=1 10000", "section=0 10000", text))
        fun many(count: Int) = written(
            document.copy(
                tracks = listOf(document.tracks[0].copy(sections = List(count) { SavedSection(it + 1L, 10_000) })),
            ),
        )
        assertEquals(1000, document(many(1000)).tracks[0].sections.size)
        assertDamaged(many(1001))
    }

    @Test
    fun aSoundWithSectionsIsAtMost31MinutesAtItsFastestTempo() {
        fun at(frames: Long, tempo: Int, later: Int) = written(
            document.copy(
                tracks = listOf(
                    document.tracks[0].copy(
                        recordedFrames = frames, tempo = tempo, edits = emptyList(),
                        sections = listOf(SavedSection(48_000, later)),
                    ),
                ),
            ),
        )
        val longest = 1860L * 48_000
        // The slowest: all of it at 70%.
        assertRead(at(longest * 7 / 10, 7_000, 7_000))
        assertDamaged(at(longest * 7 / 10 + 1, 7_000, 7_000))
        // The first tempo alone would be too long, and the track is not: all but one second of it is faster.
        assertRead(at(longest, 7_000, 15_000))
    }

    @Test
    fun theFullestDocumentWithSectionsIsRead() {
        val autotune = Autotune(key = MusicalKey(0, false), fixes = List(MAX_FIXES) { NoteFix(it.toLong(), 60) })
        val parts = List(1000) { SavedSection(it + 1L, 15_000) }
        val full = fullest.copy(
            tracks = fullest.tracks.map {
                it.copy(autotune = autotune, tempo = 7_000, evening = listOf(SavedPoint(0, 0)), sections = parts)
            },
        )
        val text = written(full)
        // With the tempo, the evening and the sections of each track, and those of its autotune.
        assertEquals(17_086 + 8 * (4 + MAX_FIXES + 2 + 1000), text.count { it == '\n' })
        assertEquals(full, document(text))
        assertDamaged(with("revision=41", "revision=41\nk=v", text))
    }

    private fun written(changed: ProjectDocument): String =
        ProjectText.write(changed, TextKind.Project).decodeToString()

    @Test
    fun thereAre1To8Tracks() {
        val track = document.tracks[0]
        assertRead(written(document.copy(tracks = List(1) { track })))
        assertRead(written(document.copy(tracks = List(8) { track })))
        assertDamaged(written(document.copy(tracks = emptyList())))
        assertDamaged(written(document.copy(tracks = List(9) { track })))
    }

    @Test
    fun thereAre1To1000Sounds() {
        fun sounds(count: Int) = List(count) { SoundRef("s$it", "s$it.wav") }
        val one = document.copy(tracks = listOf(document.tracks[0]))
        assertRead(written(one.copy(sounds = sounds(1))))
        assertRead(written(one.copy(sounds = sounds(1000))))
        assertDamaged(written(one.copy(sounds = emptyList())))
        assertDamaged(written(one.copy(sounds = sounds(1001))))
    }

    @Test
    fun thereAreAtMost1000Leftovers() {
        fun leftovers(count: Int) = List(count) { OwnedFile("l$it.wav", 1, 2) }
        assertRead(written(document.copy(leftovers = emptyList())))
        assertRead(written(document.copy(leftovers = leftovers(1000))))
        assertDamaged(written(document.copy(leftovers = leftovers(1001))))
    }

    @Test
    fun aTrackHasAtMost1000Edits() {
        fun edits(count: Int) = document.copy(
            tracks = listOf(document.tracks[0].copy(edits = List(count) { Edit(EditKind.FadeIn, FrameRange(0, 5)) })),
        )
        assertRead(written(edits(1000)))
        assertDamaged(written(edits(1001)))
    }

    @Test
    fun aShownNameHas1To255CharactersAndNoControlCharacter() {
        assertRead(with("name=guitar_E2", "name=a"))
        assertRead(with("name=guitar_E2", "name=" + "a".repeat(255)))
        assertDamaged(with("name=guitar_E2", "name=" + "a".repeat(256)))
        assertDamaged(with("name=guitar_E2", "name=a\tb"))
        assertDamaged(with("name=guitar_E2", "name=a\u0000b"))
        assertDamaged(with("name=guitar_E2", "name=a\rb"))
    }

    @Test
    fun aFileNameCannotLeaveTheFolder() {
        for (file in listOf("a.wav", "a".repeat(251) + ".wav", "B.WAV")) {
            assertRead(with("file=guitar_E2.wav", "file=$file"))
            assertRead(with("file=sax solo.wav", "file=$file"))
        }
        val bad = listOf(
            "../x.wav", "C:x.wav", "a\\b.wav", "NUL.wav", "a/b.wav", "/x.wav", ".x.wav", ".wav", "x.mp3", "x.wav ",
            "com1.x.wav", "a\tb.wav", "a".repeat(252) + ".wav", "project.muffledduck",
        )
        for (file in bad) {
            assertDamaged(with("file=guitar_E2.wav", "file=$file"))
            assertDamaged(with("file=sax solo.wav", "file=$file"))
        }
    }

    @Test
    fun noTwoFilesAreEqualIgnoringCase() {
        assertDamaged(with("file=sax solo (2).wav", "file=GUITAR_e2.wav"))
        // A leftover is deleted later: it must not be a sound of the project.
        assertDamaged(with("file=sax solo.wav", "file=Guitar_E2.wav"))
        // In the safety copy, equal names in two folders are two files.
        val two = unsaved.copy(
            sounds = listOf(
                SoundRef("a", "a.wav", Place.Recordings),
                SoundRef("a", "a.wav", Place.Project("Jam")),
                SoundRef("a", "a.wav", Place.Project("Jam (2)")),
            ),
        )
        val text = ProjectText.write(two, TextKind.Unsaved).decodeToString()
        assertEquals(two, document(text, TextKind.Unsaved))
        assertDamaged(with("in=project Jam (2)", "in=project JAM", text), TextKind.Unsaved)
    }

    @Test
    fun aSoundElsewhereKeepsTheNameItHasThere() {
        val places = listOf(Place.Recordings, Place.Project("Jam"))
        // Recordings have their own rules: on the phone one can be called "aux".
        for (name in listOf("aux", "CON", "NUL", "COM1", "con.take 1")) {
            for (place in places) {
                val elsewhere = unsaved.copy(sounds = listOf(SoundRef(name, "$name.wav", place), unsaved.sounds[1]))
                val text = ProjectText.write(elsewhere, TextKind.Unsaved).decodeToString()
                assertEquals(elsewhere, document(text, TextKind.Unsaved))
            }
            // A file that a project makes never has such a name.
            assertDamaged(with("file=guitar_E2.wav", "file=$name.wav"))
            assertDamaged(with("file=sax solo.wav", "file=$name.wav"))
        }
        val bad = listOf(
            "../x.wav", "..\\x.wav", "a/b.wav", "a\\b.wav", "/x.wav", "C:x.wav", "..", "x.mp3",
            "x.wav.", "x.wav ", "a\tb.wav", "a\u0000b.wav", "a\nb.wav", "a\rb.wav", "a\u001fb.wav",
            "a".repeat(252) + ".wav",
        )
        for (place in places) {
            for (file in bad) {
                val elsewhere = unsaved.copy(sounds = listOf(SoundRef("a", file, place), unsaved.sounds[1]))
                assertDamaged(ProjectText.write(elsewhere, TextKind.Unsaved).decodeToString(), TextKind.Unsaved)
            }
        }
    }

    /** What a folder can list is what a recording can be called: the safety copy holds it as it is. */
    @Test
    fun aSoundElsewhereCanHaveANameThatTheAppWouldNotGive() {
        val names = listOf(
            ".beat.wav", ".wav", "..wav", "a\u0080b.wav", "a\u0085b.wav", "a\u009fb.wav", "a\u007fb.wav",
            " x .wav", "a=b.wav", "[x].wav", ".X.WAV", "a".repeat(251) + ".wav",
        )
        for (place in listOf(Place.Recordings, Place.Project("Jam"))) {
            for (file in names) {
                val elsewhere = unsaved.copy(sounds = listOf(SoundRef("a", file, place), unsaved.sounds[1]))
                val text = ProjectText.write(elsewhere, TextKind.Unsaved).decodeToString()
                assertEquals(elsewhere, document(text, TextKind.Unsaved))
            }
        }
        // The files that a project makes keep their rules.
        for (file in listOf(".beat.wav", ".wav", "a\u0085b.wav")) {
            assertDamaged(with("file=guitar_E2.wav", "file=$file"))
            assertDamaged(with("file=sax solo.wav", "file=$file"))
        }
    }

    @Test
    fun aProjectNamedByTheSafetyCopyCannotLeaveTheProjectsFolder() {
        val text = ProjectText.write(unsaved, TextKind.Unsaved).decodeToString()
        for (bad in listOf("..", ".", "../x", "a/b", "a\\b", "C:x", "", "a\tb", "a".repeat(256), "Jam.", "Jam ", "CON")) {
            assertDamaged(with("project=Jam", "project=$bad", text), TextKind.Unsaved)
            assertDamaged(with("in=project Jam", "in=project $bad", text), TextKind.Unsaved)
        }
        assertDamaged(with("in=recordings", "in=own", text), TextKind.Unsaved)
    }

    @Test
    fun aLineBreakInAValueCannotAddALine() {
        val hostile = document.copy(sounds = listOf(document.sounds[0].copy(name = "a\nfile=b.wav"), document.sounds[1]))
        assertDamaged(written(hostile))
        assertEquals(written(document).lines().size, written(hostile).lines().size)
    }

    @Test
    fun halfOfACharacterIsNotWrittenAsAnother() {
        for (half in listOf("a\uD83C", "\uDFB7a", "a\uDFB7\uD83C")) {
            val named = document.copy(sounds = listOf(SoundRef(half, "c.wav"), document.sounds[1]))
            assertDamaged(written(named))
            val filed = document.copy(sounds = listOf(SoundRef("c", "$half.wav"), document.sounds[1]))
            assertDamaged(written(filed))
        }
        // A whole one is.
        val whole = document.copy(sounds = listOf(SoundRef("\uD83C\uDFB7", "\uD83C\uDFB7.wav"), document.sounds[1]))
        assertEquals(whole, document(written(whole)))
    }

    @Test
    fun aTimeBefore1970IsWrittenAs0() {
        val old = document.copy(leftovers = listOf(OwnedFile("a.wav", 1, -5)))
        assertEquals(listOf(OwnedFile("a.wav", 1, 0)), document(written(old)).leftovers)
        assertEquals(
            listOf(OwnedFile("a.wav", 1, 0)),
            ProjectText.readJournal(ProjectText.writeJournal(old.leftovers)),
        )
    }

    /** As much as the limits allow: 17 086 lines in 2 009 sections, with the first and the last. */
    private val fullest = document.copy(
        sounds = List(1000) { SoundRef("s$it", "s$it.wav", made = OwnedFile("s$it.wav", 1, 2)) },
        tracks = List(8) {
            val edits = List(1000) { Edit(EditKind.FadeIn, FrameRange(0, 5)) }
            document.tracks[0].copy(edits = edits, marks = listOf(0), count = -3)
        },
        leftovers = List(1000) { OwnedFile("l$it.wav", 1, 2) },
    )

    @Test
    fun theFullestDocumentIsRead() {
        val text = written(fullest)
        assertEquals(17_086, text.count { it == '\n' })
        assertEquals(fullest, document(text))
    }

    @Test
    fun moreLinesOrSectionsThanTheLimitsNeedAreDamaged() {
        assertDamaged(with("revision=41", "revision=41\nk=v", written(fullest)))
        // 2 009 sections with the lines before the first one.
        val sections = example.removeSuffix("end\n")
        assertRead(sections + "[x]\n".repeat(2008 - 5) + "end\n")
        assertDamaged(sections + "[x]\n".repeat(2008 - 5 + 1) + "end\n")
        for (line in listOf("[]\n", "a=\n", "\n")) {
            val room = 4_000_000 - example.length
            assertDamaged(sections + line.repeat(room / line.length) + "end\n")
        }
        assertDamaged(with("version=1", "version=1\n" + "a=\n".repeat(1_000_000)))
        // A newer version may hold more.
        assertEquals(ReadText.Newer, read("MuffledDuck project\nversion=8\n" + "a=\n".repeat(100_000) + "end\n"))
    }

    @Test
    fun aFileCutAfterAnyByteIsNeverRead() {
        val texts = listOf(
            TextKind.Project to example.encodeToByteArray(),
            TextKind.Project to example.replace("\n", "\r\n").encodeToByteArray(),
            TextKind.Unsaved to ProjectText.write(unsaved, TextKind.Unsaved),
        )
        for ((kind, bytes) in texts) {
            for (length in 0 until bytes.size) {
                assertTrue("cut at $length", ProjectText.read(bytes.copyOf(length), kind) !is ReadText.Read)
            }
        }
    }

    @Test
    fun randomChangesOfBytesGetAnAnswer() {
        changedAtRandom(example.encodeToByteArray(), Random(20261224))
        changedAtRandom(ProjectText.write(repeated, TextKind.Project), Random(20261225))
        changedAtRandom(ProjectText.write(evened, TextKind.Project), Random(20261226))
    }

    private fun changedAtRandom(original: ByteArray, random: Random) {
        repeat(10_000) {
            var bytes = original.copyOf()
            repeat(1 + random.nextInt(6)) {
                val at = random.nextInt(bytes.size)
                bytes = when (random.nextInt(4)) {
                    0 -> bytes.apply { this[at] = random.nextInt(256).toByte() }
                    1 -> bytes.apply { this[at] = "0123456789=[]\n -.\\/:"[random.nextInt(20)].code.toByte() }
                    2 -> bytes.copyOfRange(0, at) + bytes.copyOfRange(at + 1, bytes.size)
                    else -> bytes.copyOfRange(0, at) + bytes.copyOfRange(random.nextInt(at + 1), bytes.size)
                }
            }
            val read = ProjectText.read(bytes, TextKind.Project)
            if (read is ReadText.Read) {
                // What was accepted can be written and read again.
                val again = ProjectText.write(read.document, TextKind.Project)
                assertEquals(read.document, (ProjectText.read(again, TextKind.Project) as ReadText.Read).document)
            }
            ProjectText.readJournal(bytes)
        }
    }

    @Test
    fun theReasonOfADamagedFileHasNoName() {
        for (text in listOf(with("name=sax solo", "name=secret\tname"), with("file=sax solo.wav", "file=secret/.wav"), with("muted=no", "secret"))) {
            val why = (read(text) as ReadText.Damaged).why
            assertTrue(why, why.isNotEmpty() && !why.contains("secret"))
        }
    }

    @Test
    fun theJournalIsReadOnlyWhenWhole() {
        val files = listOf(OwnedFile("a.wav", 44, 5), OwnedFile("sax solo (2).wav", 5027444, 1798056645000))
        val bytes = ProjectText.writeJournal(files)
        assertEquals(files, ProjectText.readJournal(bytes))
        assertEquals(emptyList<OwnedFile>(), ProjectText.readJournal(ProjectText.writeJournal(emptyList())))
        for (length in 0 until bytes.size) {
            assertNull("cut at $length", ProjectText.readJournal(bytes.copyOf(length)))
        }
        assertNull(ProjectText.readJournal(ProjectText.writeJournal(listOf(OwnedFile("../a.wav", 1, 1)))))
        assertNull(ProjectText.readJournal(ProjectText.writeJournal(listOf(files[0], files[0]))))
        assertNull(ProjectText.readJournal(example.encodeToByteArray()))
        assertArrayEquals(bytes, ProjectText.writeJournal(files))
    }

    // Marks (ADR 0022): a key of the versions of today.

    private val marked = document.copy(
        tracks = listOf(document.tracks[0].copy(marks = listOf(0, 24_000, 2_015_999)), document.tracks[1]),
    )

    @Test
    fun marksAreWrittenAndReadInAFileOfTheSameVersion() {
        val text = written(marked)
        assertEquals(example.replace("muted=no\n", "muted=no\nmarks=0 24000 2015999\n"), text)
        assertEquals(marked, document(text))
        assertEquals(0, (read(text) as ReadText.Read).ignored)
        val safety = ProjectText.write(unsaved.copy(tracks = marked.tracks), TextKind.Unsaved).decodeToString()
        assertTrue(safety.startsWith("MuffledDuck unsaved work\nversion=1\n"))
        assertEquals(marked.tracks, document(safety, TextKind.Unsaved).tracks)
        // To the rules of version 5, without marks, it is a key that is not known: the same tracks.
        val before = read(text.replace("marks=", "unknown=")) as ReadText.Read
        assertEquals(document.tracks, before.document.tracks)
        assertEquals(1, before.ignored)
    }

    @Test
    fun marksAreInOrderInsideTheRecordingAndAtMost1000() {
        val text = written(marked)
        fun marks(value: String) = with("marks=0 24000 2015999", "marks=$value", text)
        for (value in listOf("", "-1", "x", "1,2", "1  2", "2016000", "5 5", "6 5", "1\nmarks=2")) {
            assertDamaged(marks(value))
        }
        assertEquals(1000, document(marks((1..1000).joinToString(" "))).tracks[0].marks.size)
        assertDamaged(marks((1..1001).joinToString(" ")))
    }

    @Test
    fun theCountIsAKeyOfTheSameVersionFromMinus3To3() {
        val counted = document.copy(
            tracks = listOf(document.tracks[0].copy(count = -3), document.tracks[1].copy(count = 0)),
        )
        val text = written(counted)
        assertTrue(text.startsWith("MuffledDuck project\nversion=1\n"))
        assertEquals(counted, document(text))
        assertEquals(0, (read(text) as ReadText.Read).ignored)
        for (value in listOf("", "4", "-4", "x", "+1", "1\ncount=1")) {
            assertDamaged(with("count=-3", "count=$value", text))
        }
    }

    // Version 6: an evened track (ADR 0022)

    /** The first point before the recording and the last past its end, as a start that moved leaves them. */
    private val shiftedPoints =
        listOf(SavedPoint(0, -480), SavedPoint(1_000_000, 1_099_520), SavedPoint(2_015_999, 2_200_000))

    private val withEvening = document.copy(
        tracks = listOf(document.tracks[0].copy(evening = shiftedPoints), document.tracks[1]),
    )

    @Test
    fun aFileWithAnEvenedTrackIsOfVersion6AndKeepsItsPoints() {
        val text = written(withEvening)
        assertEquals(
            example.replace("version=1", "version=6")
                .replace("muted=no\n", "muted=no\neven=0 -480 1000000 1099520 2015999 2200000\n"),
            text,
        )
        assertEquals(withEvening, document(text))
        assertEquals(0, (read(text) as ReadText.Read).ignored)
        val safety = ProjectText.write(unsaved.copy(tracks = withEvening.tracks), TextKind.Unsaved).decodeToString()
        assertTrue(safety.startsWith("MuffledDuck unsaved work\nversion=6\n"))
        assertEquals(withEvening.tracks, document(safety, TextKind.Unsaved).tracks)
        // Before version 6 it is an unknown line.
        val old = read(with("version=6", "version=5", text)) as ReadText.Read
        assertEquals(document.tracks, old.document.tracks)
        assertEquals(1, old.ignored)
    }

    @Test
    fun thePointsOfAnEvenedTrackAreCheckedAsAnEditIs() {
        val text = written(withEvening)
        val line = "even=0 -480 1000000 1099520 2015999 2200000"
        fun even(value: String) = with(line, "even=$value", text)
        // Numbers, in pairs, the frames inside the recording and in order, once.
        for (value in listOf("", "0", "0 0 5", "x 0", "-1 0", "0 --1", "0 1.5", "2016000 0", "5 0 5 1", "6 0 5 1")) {
            assertDamaged(even(value))
        }
        assertDamaged(even("0 0\neven=0 0"))
        // From one point to the next, 70 to 150% of the recording, a frame for what was rounded.
        for (goes in listOf(9_999L, 6_666L, 14_286L)) {
            assertRead(even("0 -5000 10000 ${goes - 5000}"))
        }
        for (goes in listOf(-1L, 0L, 6_665L, 14_287L, 999_999_999_999_999_999L)) {
            assertDamaged(even("0 -5000 10000 ${goes - 5000}"))
        }
        fun points(count: Int) = even((0 until count).joinToString(" ") { "$it $it" })
        assertEquals(1000, document(points(1000)).tracks[0].evening.size)
        assertDamaged(points(1001))
    }

    @Test
    fun theLengthOfAnEvenedTrackAtItsTempoIsNotChecked() {
        // Only the tracks package knows how long it is heard: the app keeps it within 31 minutes.
        val frames = 1860L * 48_000
        val long = document.tracks[0].copy(recordedFrames = frames, tempo = 7_000)
        assertDamaged(written(document.copy(tracks = listOf(long))))
        val evening = listOf(SavedPoint(0, 0), SavedPoint(frames - 5, (frames - 5) * 4 / 5))
        assertRead(written(document.copy(tracks = listOf(long.copy(evening = evening)))))
    }
}

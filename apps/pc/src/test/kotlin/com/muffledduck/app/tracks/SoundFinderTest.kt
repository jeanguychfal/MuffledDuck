package com.muffledduck.app.tracks

import com.muffledduck.app.edit.EditKind
import com.muffledduck.app.edit.FrameRange
import com.muffledduck.app.fakes.FakeTrackEngine
import java.io.File
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val RATE = 48_000

/** Frames of a block of 10 ms at [RATE]. */
private const val BLOCK = 480L

class SoundFinderTest {
    /** The energy of a block at [db] as the volume is told. */
    private fun power(db: Double) = 10.0.pow((db + 0.691) / 10).toFloat()

    private fun db(power: Double) = (-0.691 + 10 * log10(power)).toFloat()

    /** Energies, block by block. */
    private class Blocks {
        val powers = mutableListOf<Float>()
    }

    private fun blocks(build: Blocks.() -> Unit): Loudness =
        Loudness(RATE, Blocks().apply(build).powers.toFloatArray())

    /** [count] blocks at [db]; null: exact silence. */
    private fun Blocks.add(count: Int, db: Double? = null) {
        repeat(count) { powers.add(if (db == null) 0f else power(db)) }
    }

    private fun numFrames(loudness: Loudness) = loudness.powers.size * BLOCK

    private fun sounds(loudness: Loudness) = SoundFinder.sounds(loudness, numFrames(loudness))

    /** A range of whole blocks. */
    private fun range(first: Int, end: Int) = FrameRange(first * BLOCK, end * BLOCK)

    private fun volume(loudness: Loudness, first: Int, end: Int) = SoundFinder.volume(loudness, range(first, end))

    @Test
    fun aBlockIs10MillisecondsToTheNearestFrame() {
        for ((rate, frames) in listOf(8_000 to 80, 11_025 to 110, 22_050 to 221, 44_100 to 441, 48_000 to 480, 192_000 to 1920)) {
            assertEquals(frames, Loudness(rate, FloatArray(0)).blockFrames)
        }
    }

    // Finding the sounds: the steps of ADR 0017.

    @Test
    fun fiveSoundsAreFoundInEachOf40Tracks() {
        // AC14: levels 0 to -18 dB, noise 40 dB under the loudest, 0.5 s apart.
        val random = Random(14)
        repeat(40) { run ->
            val real = mutableListOf<IntRange>()
            val levels = List(5) { if (it == 0) -6.0 else -6.0 - 18 * random.nextDouble() }.shuffled(random)
            val track = blocks {
                add(50, -46.0)
                for (level in levels) {
                    val length = 20 + random.nextInt(80)
                    real.add(powers.size until powers.size + length)
                    repeat(length) { add(1, level + random.nextDouble() - 0.5) }
                    add(50, -46.0)
                }
            }
            val found = sounds(track)
            assertEquals("run $run: $found", 5, found.size)
            for ((sound, blocks) in found.zip(real)) {
                assertTrue("run $run: $sound, $blocks", abs(sound.first - blocks.first * BLOCK) <= RATE / 20)
                assertTrue("run $run: $sound, $blocks", abs(sound.end - (blocks.last + 1) * BLOCK) <= RATE / 20)
            }
        }
    }

    @Test
    fun aSoundHas20MillisecondsMoreAtEachEnd() {
        // The average over 3 blocks finds it 1 block early and late.
        val track = blocks {
            add(100)
            add(50, -10.0)
            add(100)
        }
        assertEquals(listOf(range(97, 153)), sounds(track))
    }

    @Test
    fun aSoundStaysWithinTheTrack() {
        val track = blocks { add(30, -10.0) }
        val numFrames = 29 * BLOCK + 7
        assertEquals(listOf(FrameRange(0, numFrames)), SoundFinder.sounds(track, numFrames))
    }

    @Test
    fun soundsLessThan200MillisecondsApartAreOne() {
        // The average over 3 blocks shortens a pause by 2 blocks: 21 leave 19, 22 leave 20.
        fun two(pause: Int) = sounds(
            blocks {
                add(100)
                add(50, -10.0)
                add(pause)
                add(50, -10.0)
                add(100)
            },
        )
        assertEquals(1, two(10).size)
        assertEquals(1, two(21).size)
        assertEquals(2, two(22).size)
        assertEquals(2, two(25).size)
    }

    /** A sound at 0 dB, and after a long silence the blocks of [click], relative to it. */
    private fun clicked(vararg click: Double) = sounds(
        blocks {
            add(100, 0.0)
            add(100)
            for (level in click) {
                add(1, level)
            }
            add(100)
        },
    )

    @Test
    fun aRunUnder30MillisecondsIsDropped() {
        // Over 2 blocks, of which the average only passes where both are in it: a run of 20 ms.
        assertEquals(1, clicked(-32.0, -32.0).size)
        // Loud enough for each alone: 40 ms.
        assertEquals(2, clicked(-29.0, -29.0).size)
        // One block alone is averaged over 3: 30 ms, which stay.
        assertEquals(2, clicked(-29.0).size)
    }

    @Test
    fun shortRunsAreJoinedBeforeTheyAreDropped() {
        val found = sounds(
            blocks {
                add(100, 0.0)
                add(100)
                add(2, -32.0)
                add(10)
                add(2, -32.0)
                add(100)
            },
        )
        assertEquals(2, found.size)
    }

    @Test
    fun aClickInAPauseIsNoSoundWhenItIsWeakAndShort() {
        val found = sounds(
            blocks {
                add(50)
                add(60, -10.0)
                add(40)
                add(2, -42.0)
                add(40)
                add(60, -10.0)
                add(50)
            },
        )
        assertEquals(2, found.size)
    }

    @Test
    fun oneShortSoundInALongSilenceIsFound() {
        // 0.05 s in 2 minutes: the 20th loudest block is silent, and the loudest less 10 counts.
        val track = blocks {
            add(6000)
            add(5, -20.0)
            add(6000)
        }
        assertEquals(listOf(range(5997, 6008)), sounds(track))
    }

    @Test
    fun theLevelIsThatOfThe20thLoudestRatherThanOfOneSpike() {
        // The level is the long sound's, not the spike's: the soft one, 41 dB under the spike, is 33 under the level.
        val track = blocks {
            add(100)
            add(1, 0.0)
            add(100)
            add(100, -8.0)
            add(100)
            add(10, -41.0)
            add(100)
        }
        assertEquals(3, sounds(track).size)
    }

    @Test
    fun aSoundMoreThan35dBUnderTheLevelIsNone() {
        val track = blocks {
            add(100)
            add(100, -10.0)
            add(100)
            add(100, -47.0)
            add(100)
        }
        assertEquals(1, sounds(track).size)
    }

    @Test
    fun aSoundUnderMinus55IsNone() {
        val track = blocks {
            add(100)
            add(100, -40.0)
            add(100)
            add(100, -58.0)
            add(100)
        }
        assertEquals(1, sounds(track).size)
    }

    @Test
    fun aShortSoundWhoseLevelIsUnderMinus55IsNone() {
        // 5 blocks alone: the level is the loudest less 10.
        fun short(db: Double) = sounds(
            blocks {
                add(100)
                add(5, db)
                add(100)
            },
        )
        assertEquals(0, short(-46.0).size)
        assertEquals(1, short(-44.0).size)
    }

    @Test
    fun theNoiseIsNotPartOfASoundAndExactSilenceSaysNothingAboutIt() {
        val track = blocks {
            add(100, -45.0)
            add(100, -20.0)
            add(100, -45.0)
            add(100)
            add(100, -20.0)
            add(100)
        }
        assertEquals(listOf(range(97, 203), range(397, 503)), sounds(track))
    }

    @Test
    fun theNoiseIsThatOf200MillisecondsNotOfOneQuietBlock() {
        val track = blocks {
            add(100, -45.0)
            add(3, -70.0)
            add(100, -45.0)
            add(100, -20.0)
            add(100, -45.0)
        }
        assertEquals(listOf(range(200, 306)), sounds(track))
    }

    @Test
    fun silenceAndSoftNoiseHaveNoSound() {
        assertEquals(emptyList<FrameRange>(), sounds(blocks { add(1000) }))
        assertEquals(emptyList<FrameRange>(), sounds(blocks { add(1000, -60.0) }))
        assertEquals(emptyList<FrameRange>(), sounds(blocks { add(1000, -56.0) }))
        assertEquals(emptyList<FrameRange>(), SoundFinder.sounds(Loudness(RATE, FloatArray(0)), 0))
    }

    @Test
    fun louderSteadyNoiseAndASoundWithoutAPauseAreOne() {
        for (level in listOf(-54.0, -50.0, -10.0)) {
            val track = blocks { add(1000, level) }
            assertEquals("$level", listOf(range(0, 1000)), sounds(track))
        }
        val random = Random(22)
        val band = blocks { repeat(1000) { add(1, -20.0 + 8 * random.nextDouble()) } }
        assertEquals(listOf(range(0, 1000)), sounds(band))
    }

    // The volume of a range.

    @Test
    fun aSteadySoundHasTheVolumeOfItsBlocks() {
        val track = blocks { add(200, -23.0) }
        assertEquals(-23f, volume(track, 0, 200)!!, 0.001f)
        assertEquals(-23f, volume(track, 50, 90)!!, 0.001f)
    }

    @Test
    fun aShortSoundCountsAsItsEnergyOver400Milliseconds() {
        val track = blocks { add(200, -20.0) }
        assertEquals(-20f - 6.0206f, volume(track, 10, 20)!!, 0.001f)
        // 39 blocks.
        assertEquals(-20f + 10 * log10(39f / 40), volume(track, 10, 49)!!, 0.001f)
    }

    @Test
    fun theVolumeIsThatOfTheWindowsWithin10dBOfTheLoudest() {
        // Windows with 40, 39, ... 0 loud blocks: those of 4 and more count, and their mean is 22 of 40.
        val track = Loudness(RATE, FloatArray(80) { if (it < 40) 1f else 0f })
        assertEquals(db(22.0 / 40), volume(track, 0, 80)!!, 0.001f)
        // A block beside the range is not looked at.
        assertEquals(db(1.0), volume(track, 0, 40)!!, 0.001f)
    }

    @Test
    fun aBlockBelongsToTheRangeThatHasItsMiddle() {
        val track = Loudness(RATE, floatArrayOf(1f))
        assertNull(SoundFinder.volume(track, FrameRange(0, 240)))
        assertNotNull(SoundFinder.volume(track, FrameRange(0, 241)))
        assertNotNull(SoundFinder.volume(track, FrameRange(240, 480)))
        assertNull(SoundFinder.volume(track, FrameRange(241, 480)))
        // Half a frame: blocks of 221 frames.
        val odd = Loudness(22_050, floatArrayOf(1f))
        assertNull(SoundFinder.volume(odd, FrameRange(0, 110)))
        assertNotNull(SoundFinder.volume(odd, FrameRange(0, 111)))
        assertNotNull(SoundFinder.volume(odd, FrameRange(110, 221)))
        assertNull(SoundFinder.volume(odd, FrameRange(111, 221)))
    }

    @Test
    fun silenceAndWhatIsOutsideHaveNoVolume() {
        val track = blocks { add(100) }
        assertNull(volume(track, 0, 100))
        assertNull(volume(track, 10, 20))
        assertNull(volume(track, 200, 300))
    }

    @Test
    fun theSharedVolumeIsTheMedian() {
        assertNull(SoundFinder.shared(emptyList()))
        assertEquals(-20f, SoundFinder.shared(listOf(-20f))!!, 0f)
        assertEquals(-18f, SoundFinder.shared(listOf(-10f, -30f, -18f))!!, 0f)
        assertEquals(-19f, SoundFinder.shared(listOf(-10f, -30f, -18f, -20f))!!, 0f)
    }

    // A change of volume in memory.

    @Test
    fun aChangeOfVolumeMultipliesTheEnergiesOfItsRange() {
        val track = blocks { add(100, -20.0) }
        val changed = SoundFinder.changed(track, listOf(Gain(range(10, 20), 600), Gain(range(20, 30), -3000)))
        assertEquals(-14f, volume(changed, 10, 20)!! + 6.0206f, 0.001f)
        assertEquals(-50f, volume(changed, 20, 30)!! + 6.0206f, 0.001f)
        for (block in 0 until 100) {
            val factor = when (block) {
                in 10..19 -> 10f.pow(0.6f)
                in 20..29 -> 0.001f
                else -> 1f
            }
            assertEquals("block $block", track.powers[block] * factor, changed.powers[block], track.powers[block] * 1e-4f)
        }
        assertEquals("the energies given are not changed", power(-20.0), track.powers[15], 0f)
        assertEquals(track.sampleRate, changed.sampleRate)
    }

    @Test
    fun aChangedBlockIsThatWhoseMiddleIsInTheRange() {
        val track = Loudness(RATE, floatArrayOf(1f, 1f, 1f))
        val changed = SoundFinder.changed(track, listOf(Gain(FrameRange(241, 1201), -1000)))
        assertEquals(1f, changed.powers[0], 0f)
        assertEquals(0.1f, changed.powers[1], 1e-6f)
        assertEquals(0.1f, changed.powers[2], 1e-6f)
        val end = SoundFinder.changed(track, listOf(Gain(FrameRange(0, 1200), -1000)))
        assertEquals(1f, end.powers[2], 0f)
    }

    @Test
    fun evenedOutSoundsHaveOneVolumeAndASecondTimeChangesNothing() {
        // AC15, the rules: the gains that the tool makes from these volumes.
        val random = Random(15)
        repeat(20) { run ->
            val track = blocks {
                add(50)
                repeat(6) {
                    val level = -30 + 18 * random.nextDouble()
                    repeat(20 + random.nextInt(100)) { add(1, level - 6 * random.nextDouble()) }
                    add(50)
                }
            }
            val found = sounds(track)
            assertEquals("run $run", 6, found.size)
            val volumes = found.map { SoundFinder.volume(track, it)!! }
            val shared = SoundFinder.shared(volumes)!!
            val gains = found.zip(volumes).map { (sound, volume) -> Gain(sound, ((shared - volume) * 100).roundToInt()) }
            val even = SoundFinder.changed(track, gains)
            for (sound in found) {
                assertEquals("run $run", shared, SoundFinder.volume(even, sound)!!, 0.25f)
            }
        }
    }

    // The new kind of edit.

    private val volume = Edit(EditKind.Volume, FrameRange(100, 5000), gains = listOf(Gain(FrameRange(100, 5000), 300)))

    @Test
    fun aVolumeMovesNoFrame() {
        assertEquals(10_000L, lengthAfter(10_000, listOf(volume)))
        assertNull(lengthAfter(4999, listOf(volume)))
        assertEquals(EditedTime.pieces(10_000, emptyList()), EditedTime.pieces(10_000, listOf(volume)))
    }

    @Test
    fun theFakeRefusesWhatTheLibraryRefusesOfAVolume() {
        val file = File.createTempFile("sound", ".wav").apply { deleteOnExit() }
        val engine = FakeTrackEngine(numFrames = 1_000_000)
        fun edit(vararg gains: Gain) =
            Edit(EditKind.Volume, FrameRange(gains.first().range.first, gains.last().range.end), gains = gains.toList())

        fun taken(vararg edits: Edit) = engine.read(file, edits.toList()) != null

        fun gain(first: Long, end: Long, centibels: Int = 100) = Gain(FrameRange(first, end), centibels)

        assertTrue(taken(edit(gain(5, 6))))
        assertTrue(taken(edit(gain(0, 1), gain(1, 2, -3000), gain(5, 1_000_000, 1800))))
        assertTrue(!taken(Edit(EditKind.Volume, FrameRange(0, 10_000))))
        assertTrue(!taken(edit(gain(0, 10, 0))))
        assertTrue(!taken(edit(gain(0, 10, -3001))))
        assertTrue(!taken(edit(gain(0, 10, 1801))))
        assertTrue(!taken(edit(gain(10, 10))))
        assertTrue(!taken(edit(gain(0, 10), gain(9, 20))))
        assertTrue(!taken(edit(gain(0, 1_000_001))))
        assertTrue(!taken(edit(gain(0, 10)).copy(range = FrameRange(0, 11))))
        val many = edit(*Array(4000) { gain(it * 2L, it * 2L + 1) })
        assertTrue(taken(many, many))
        assertTrue(!taken(many, many, edit(gain(0, 10))))
    }

    @Test
    fun theFakeGivesTheEnergiesOfTheEditedSound() {
        val file = File.createTempFile("sound", ".wav").apply { deleteOnExit() }
        val engine = FakeTrackEngine(numFrames = 1000)
        val loudness = engine.loudness(file, emptyList())!!
        assertEquals(48_000, loudness.sampleRate)
        assertEquals(3, loudness.powers.size)
        engine.unreadable.add(file)
        assertNull(engine.loudness(file, emptyList()))
    }
}
